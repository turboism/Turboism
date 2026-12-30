#!/usr/bin/env python3
"""Self-tests for scripts/check_python_typecheck.py fail-closed ratchet behavior."""

from __future__ import annotations

import json
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPTS_DIR = ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import check_python_typecheck as typecheck

CHECKER = ROOT / "scripts/check_python_typecheck.py"


def _write(root: Path, relative: str, content: str) -> Path:
    target = root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    return target


def _write_baseline(root: Path, entries: dict[str, dict[str, int]]) -> Path:
    return _write(
        root,
        "scripts/test/python-typecheck-ratchet-allowlist.json",
        json.dumps(
            {
                "description": "Test ratchet baseline",
                "allowedPrefixes": ["scripts/preview/"],
                "entries": entries,
            },
            indent=2,
        )
        + "\n",
    )


def _run_checker(root: Path, *extra_args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(CHECKER), "--root", str(root), *extra_args],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )


class CheckPythonTypecheckTests(unittest.TestCase):
    """Verify fail-closed behavior of check_python_typecheck.py across all ratchet branches."""

    def test_zero_error_directory_regression_fails_closed(self) -> None:
        """Adding a type error in a zero-error directory fails closed."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(
                root,
                "scripts/release/sample_release.py",
                '"""Sample."""\n\ndef add(x: int) -> int:\n    return "bad"\n',
            )
            _write_baseline(root, {})
            res = _run_checker(root)
            self.assertEqual(res.returncode, 1, f"expected failure:\n{res.stdout}\n{res.stderr}")
            self.assertIn(
                "unexempted mypy error(s) in scripts/release/sample_release.py", res.stderr
            )

    def test_ratchet_directory_exact_overflow_and_stale(self) -> None:
        """Ratcheted directory passes at exact count, fails on overflow, and fails when stale."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(
                root,
                "scripts/compat_matrix/clean.py",
                '"""Clean."""\n\ndef ok(x: int) -> int:\n    return x + 1\n',
            )
            _write(
                root,
                "scripts/preview/legacy_tool.py",
                '"""Legacy."""\n\ndef broken(x: int) -> int:\n    return "not-an-int"\n',
            )
            _write_baseline(root, {"scripts/preview/legacy_tool.py": {"maxErrors": 1}})

            exact = _run_checker(root)
            self.assertEqual(
                exact.returncode,
                0,
                f"expected pass at exact ceiling:\n{exact.stdout}\n{exact.stderr}",
            )

            # Overflow: introduce a second error -> must fail closed.
            _write(
                root,
                "scripts/preview/legacy_tool.py",
                '"""Legacy."""\n\n'
                'def broken(x: int) -> int:\n    return "not-an-int"\n\n'
                "def broken2(y: str) -> int:\n    return y\n",
            )
            overflow = _run_checker(root)
            self.assertEqual(
                overflow.returncode,
                1,
                f"expected failure on overflow:\n{overflow.stdout}\n{overflow.stderr}",
            )
            self.assertIn(
                "mypy error count regressed in scripts/preview/legacy_tool.py: 2 > allowed 1",
                overflow.stderr,
            )

            # Stale ceiling: fix the error without lowering baseline -> must fail closed.
            _write(
                root,
                "scripts/preview/legacy_tool.py",
                '"""Legacy."""\n\ndef broken(x: int) -> int:\n    return x\n',
            )
            stale = _run_checker(root)
            self.assertEqual(
                stale.returncode,
                1,
                f"expected failure on stale ceiling:\n{stale.stdout}\n{stale.stderr}",
            )
            self.assertIn("stale ratchet ceiling for scripts/preview/legacy_tool.py", stale.stderr)

            # --tighten-ratchet removes zeroed entry and subsequent run passes.
            tightened = _run_checker(root, "--tighten-ratchet")
            self.assertEqual(
                tightened.returncode,
                0,
                f"expected tighten-ratchet success:\n{tightened.stdout}\n{tightened.stderr}",
            )
            updated = json.loads(
                (root / "scripts/test/python-typecheck-ratchet-allowlist.json").read_text(
                    encoding="utf-8"
                )
            )
            self.assertEqual(updated["entries"], {})
            after = _run_checker(root)
            self.assertEqual(
                after.returncode,
                0,
                f"expected pass after tightening:\n{after.stdout}\n{after.stderr}",
            )

    def test_tighten_ratchet_refuses_to_raise_ceiling(self) -> None:
        """--tighten-ratchet fails closed without modifying baseline when errors increase."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(
                root,
                "scripts/preview/legacy_preview.py",
                '"""Preview."""\n\n'
                'def a() -> int:\n    return "a"\n\n'
                'def b() -> int:\n    return "b"\n',
            )
            baseline = _write_baseline(
                root, {"scripts/preview/legacy_preview.py": {"maxErrors": 1}}
            )
            before_text = baseline.read_text(encoding="utf-8")
            res = _run_checker(root, "--tighten-ratchet")
            self.assertEqual(
                res.returncode,
                1,
                f"expected tighten-ratchet rejection:\n{res.stdout}\n{res.stderr}",
            )
            self.assertEqual(baseline.read_text(encoding="utf-8"), before_text)

    def test_forbidden_directory_and_corrupt_baseline_fail_closed(self) -> None:
        """Baseline entries outside scripts/preview/ or invalid JSON fail closed."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for rel_path in (
                "scripts/release/clean.py",
                "scripts/dev/clean.py",
                "packaging/clean.py",
            ):
                _write(
                    root,
                    rel_path,
                    '"""Clean."""\n\ndef ok() -> int:\n    return 1\n',
                )
                _write_baseline(root, {rel_path: {"maxErrors": 1}})
                forbidden = _run_checker(root)
                self.assertEqual(forbidden.returncode, 1)
                self.assertIn("outside allowed legacy directories", forbidden.stderr)

            _write(root, "scripts/test/python-typecheck-ratchet-allowlist.json", "{not-json")
            corrupt = _run_checker(root)
            self.assertEqual(corrupt.returncode, 1)
            self.assertIn("failed to read ratchet baseline", corrupt.stderr)

    def test_excludes_test_files(self) -> None:
        """Test files under scripts/test/ and test_*.py are excluded from discovery."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(root, "scripts/clean.py", '"""Clean."""\n\ndef ok() -> int:\n    return 1\n')
            _write(root, "scripts/test/test_ignored.py", 'def bad() -> int:\n    return "x"\n')
            _write(root, "scripts/release/test_ignored.py", 'def bad() -> int:\n    return "x"\n')
            _write_baseline(root, {})
            res = _run_checker(root)
            self.assertEqual(res.returncode, 0, f"expected pass:\n{res.stdout}\n{res.stderr}")
            self.assertIn("checked 1 source files", res.stdout)

    def test_discovers_active_dirs_handles_duplicate_stems_and_excludes_validation(self) -> None:
        """Active dirs (scripts, packaging, plugins, testing) are checked while validation is excluded."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(root, "scripts/clean.py", '"""Clean."""\n\ndef ok() -> int:\n    return 1\n')
            _write(
                root,
                "packaging/windows-installer/check.py",
                '"""Check."""\n\ndef ok() -> int:\n    return 1\n',
            )
            _write(
                root,
                "plugins/alpha-plugin/artwork/generate_icons.py",
                '"""Icons."""\n\ndef ok() -> int:\n    return 1\n',
            )
            _write(
                root,
                "plugins/beta-plugin/artwork/generate_icons.py",
                '"""Icons."""\n\ndef ok() -> int:\n    return 1\n',
            )
            _write(
                root,
                "testing/host-validation/sample.py",
                '"""Sample."""\n\ndef ok() -> int:\n    return 1\n',
            )
            _write(
                root,
                "validation/historical_probe.py",
                'def ignored_bad() -> int:\n    return "x"\n',
            )
            _write_baseline(root, {})
            res = _run_checker(root)
            self.assertEqual(res.returncode, 0, f"expected pass:\n{res.stdout}\n{res.stderr}")
            self.assertIn("checked 5 source files", res.stdout)

            # A type error in packaging/ must fail closed immediately.
            _write(
                root,
                "packaging/windows-installer/check.py",
                '"""Check."""\n\ndef bad() -> int:\n    return "bad"\n',
            )
            bad = _run_checker(root)
            self.assertEqual(bad.returncode, 1, f"expected failure:\n{bad.stdout}\n{bad.stderr}")
            self.assertIn(
                "unexempted mypy error(s) in packaging/windows-installer/check.py", bad.stderr
            )

    def test_gradle_inputs_match_active_typecheck_dirs(self) -> None:
        """Gradle checkPythonTypecheck inputs.files must track check_python_lint.py and all ACTIVE_TYPECHECK_DIRS."""
        gradle_text = (ROOT / "gradle/verification/code-quality.gradle.kts").read_text(
            encoding="utf-8"
        )
        match = re.search(
            r'tasks\.register<Exec>\("checkPythonTypecheck"\)\s*\{(?P<body>.*?)\n\}',
            gradle_text,
            re.DOTALL,
        )
        self.assertIsNotNone(
            match, "checkPythonTypecheck task block not found in code-quality.gradle.kts"
        )
        assert match is not None
        body = match.group("body")
        self.assertIn(
            '"scripts/check_python_lint.py"',
            body,
            "checkPythonTypecheck must declare scripts/check_python_lint.py as an input",
        )
        declared_dirs = set(re.findall(r'fileTree\("([^"]+)"\)', body))
        expected_dirs = {rel_dir.rstrip("/") for rel_dir in typecheck.ACTIVE_TYPECHECK_DIRS}
        self.assertEqual(
            declared_dirs,
            expected_dirs,
            "Gradle checkPythonTypecheck fileTree inputs must match ACTIVE_TYPECHECK_DIRS",
        )


if __name__ == "__main__":
    unittest.main()
