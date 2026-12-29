#!/usr/bin/env python3
"""Self-tests for scripts/check_python_typecheck.py fail-closed ratchet behavior."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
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
                "allowedPrefixes": ["scripts/dev/", "scripts/preview/"],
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
                "scripts/dev/legacy_tool.py",
                '"""Legacy."""\n\ndef broken(x: int) -> int:\n    return "not-an-int"\n',
            )
            _write_baseline(root, {"scripts/dev/legacy_tool.py": {"maxErrors": 1}})

            exact = _run_checker(root)
            self.assertEqual(
                exact.returncode,
                0,
                f"expected pass at exact ceiling:\n{exact.stdout}\n{exact.stderr}",
            )

            # Overflow: introduce a second error -> must fail closed.
            _write(
                root,
                "scripts/dev/legacy_tool.py",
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
                "mypy error count regressed in scripts/dev/legacy_tool.py: 2 > allowed 1",
                overflow.stderr,
            )

            # Stale ceiling: fix the error without lowering baseline -> must fail closed.
            _write(
                root,
                "scripts/dev/legacy_tool.py",
                '"""Legacy."""\n\ndef broken(x: int) -> int:\n    return x\n',
            )
            stale = _run_checker(root)
            self.assertEqual(
                stale.returncode,
                1,
                f"expected failure on stale ceiling:\n{stale.stdout}\n{stale.stderr}",
            )
            self.assertIn("stale ratchet ceiling for scripts/dev/legacy_tool.py", stale.stderr)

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
        """Baseline entries outside scripts/dev/ and scripts/preview/ or invalid JSON fail closed."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(
                root,
                "scripts/release/clean.py",
                '"""Clean."""\n\ndef ok() -> int:\n    return 1\n',
            )
            _write_baseline(root, {"scripts/release/clean.py": {"maxErrors": 1}})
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


if __name__ == "__main__":
    unittest.main()
