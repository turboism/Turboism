#!/usr/bin/env python3
"""Unit tests for scripts/check_script_ratchets.py."""

from __future__ import annotations

import json
import re
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPTS_DIR = REPO_ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import check_script_ratchets as ratchets


def _write_config(
    root: Path,
    *,
    default_max_file_lines: int = 20,
    default_max_function_lines: int = 10,
    managed_roots: list[str] | None = None,
    legacy_file_limits: dict[str, int] | None = None,
    legacy_function_limits: dict[str, int] | None = None,
    extra: dict[str, Any] | None = None,
) -> Path:
    cfg_path = root / "scripts" / "boundaries" / "script-ratchets.json"
    cfg_path.parent.mkdir(parents=True, exist_ok=True)
    payload: dict[str, Any] = {
        "schemaVersion": 1,
        "defaultMaxFileLines": default_max_file_lines,
        "defaultMaxFunctionLines": default_max_function_lines,
        "managedRoots": managed_roots if managed_roots is not None else ["scripts/"],
        "includedExtensions": [".py", ".sh"],
        "excludedPathPrefixes": ["scripts/test/"],
        "legacyFileLimits": legacy_file_limits or {},
        "legacyFunctionLimits": legacy_function_limits or {},
    }
    if extra:
        payload.update(extra)
    cfg_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
    return cfg_path


def _make_python_func(name: str, body_lines: int) -> str:
    lines = [f"def {name}():"]
    for idx in range(body_lines):
        lines.append(f"    _v{idx} = {idx}")
    return "\n".join(lines) + "\n"


class CheckScriptRatchetsTest(unittest.TestCase):
    def test_repo_ratchet_config_passes_on_live_repository(self) -> None:
        config_path = REPO_ROOT / ratchets.DEFAULT_CONFIG_RELPATH
        violations = ratchets.check_script_ratchets(REPO_ROOT, config_path)
        self.assertEqual(violations, [])

    def test_blocks_new_file_exceeding_default_file_limit(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(root, default_max_file_lines=10, default_max_function_lines=10)
            target = root / "scripts" / "new_tool.py"
            target.write_text("\n".join(f"X_{i} = {i}" for i in range(11)) + "\n", encoding="utf-8")

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("scripts/new_tool.py", violations[0])
            self.assertIn("defaultMaxFileLines (10)", violations[0])

    def test_blocks_new_function_exceeding_default_function_limit(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(root, default_max_file_lines=50, default_max_function_lines=6)
            target = root / "scripts" / "helper.py"
            target.write_text(_make_python_func("too_long", 6), encoding="utf-8")

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("scripts/helper.py::too_long", violations[0])
            self.assertIn("defaultMaxFunctionLines (6)", violations[0])

    def test_enforces_legacy_file_and_function_ceilings_and_blocks_growth(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=10,
                default_max_function_lines=5,
                legacy_file_limits={"scripts/legacy.py": 12},
                legacy_function_limits={"scripts/legacy.py::Worker.run": 7},
            )
            target = root / "scripts" / "legacy.py"
            body = [
                "class Worker:",
                "    def run(self):",
                "        a = 1",
                "        b = 2",
                "        c = 3",
                "        d = 4",
                "        e = 5",
                "        return a + b + c + d + e",
                "X = 1",
                "Y = 2",
                "Z = 3",
                "W = 4",
            ]
            target.write_text("\n".join(body) + "\n", encoding="utf-8")
            self.assertEqual(ratchets.check_script_ratchets(root, cfg), [])

            # Growing the legacy file and method by 1 line must fail closed.
            body.insert(7, "        f = 6")
            target.write_text("\n".join(body) + "\n", encoding="utf-8")
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 2)
            self.assertTrue(any("legacy file ceiling (12)" in v for v in violations))
            self.assertTrue(any("legacy function ceiling (7)" in v for v in violations))

    def test_excludes_test_files_and_checks_shell_scripts(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(root, default_max_file_lines=5, default_max_function_lines=5)
            test_dir_file = root / "scripts" / "test" / "huge_fixture.py"
            test_dir_file.parent.mkdir(parents=True, exist_ok=True)
            test_dir_file.write_text(_make_python_func("huge", 20), encoding="utf-8")

            named_test_file = root / "scripts" / "sub" / "test_extra.py"
            named_test_file.parent.mkdir(parents=True, exist_ok=True)
            named_test_file.write_text(_make_python_func("huge", 20), encoding="utf-8")

            shell_file = root / "scripts" / "deploy.sh"
            shell_file.write_text(
                "#!/usr/bin/env bash\n" + "\n".join(f"echo {i}" for i in range(6)) + "\n",
                encoding="utf-8",
            )

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("scripts/deploy.sh", violations[0])

    def test_flags_stale_legacy_entries_once_file_or_function_is_within_default(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=10,
                default_max_function_lines=5,
                legacy_file_limits={"scripts/shrunk.py": 15},
                legacy_function_limits={"scripts/shrunk.py::small": 8},
            )
            target = root / "scripts" / "shrunk.py"
            target.write_text(_make_python_func("small", 2), encoding="utf-8")

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 2)
            self.assertTrue(
                any("remove stale entry from legacyFileLimits" in v for v in violations)
            )
            self.assertTrue(
                any("remove stale entry from legacyFunctionLimits" in v for v in violations)
            )

    def test_fails_closed_on_missing_or_malformed_config(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            missing_cfg = root / "scripts" / "boundaries" / "missing.json"
            self.assertEqual(ratchets.main(["--root", str(root), "--config", str(missing_cfg)]), 1)

            bad_cfg = _write_config(root, extra={"schemaVersion": 999})
            self.assertEqual(ratchets.main(["--root", str(root), "--config", str(bad_cfg)]), 1)

            non_legacy_cfg = _write_config(
                root,
                default_max_file_lines=100,
                legacy_file_limits={"scripts/a.py": 100},
            )
            self.assertEqual(
                ratchets.main(["--root", str(root), "--config", str(non_legacy_cfg)]), 1
            )

    def test_blocks_oversized_shell_function_and_handles_heredocs_and_braces(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(root, default_max_file_lines=100, default_max_function_lines=8)
            shell_file = root / "scripts" / "ops.sh"
            shell_file.write_text(
                "\n".join(
                    [
                        "#!/usr/bin/env bash",
                        "small_ok() {",
                        '  local x="${1:-default}"',
                        "  { printf '%s\\n' \"$x\"; } >/dev/null",
                        "  cat <<'EOF'",
                        "fake_func() {",
                        "}",
                        "EOF",
                        "}",
                        "",
                        "function too_long_sh {",
                        "  echo 1",
                        "  echo 2",
                        "  echo 3",
                        "  echo 4",
                        "  echo 5",
                        "  echo 6",
                        "  echo 7",
                        "}",
                    ]
                )
                + "\n",
                encoding="utf-8",
            )

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("scripts/ops.sh::too_long_sh", violations[0])
            self.assertIn("defaultMaxFunctionLines (8)", violations[0])

    def test_enforces_and_flags_stale_legacy_shell_function_limits(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=100,
                default_max_function_lines=5,
                legacy_function_limits={"scripts/legacy.sh::legacy_worker": 7},
            )
            shell_file = root / "scripts" / "legacy.sh"
            body = [
                "#!/usr/bin/env bash",
                "legacy_worker() {",
                "  echo 1",
                "  echo 2",
                "  echo 3",
                "  echo 4",
                "  echo 5",
                "}",
            ]
            shell_file.write_text("\n".join(body) + "\n", encoding="utf-8")
            self.assertEqual(ratchets.check_script_ratchets(root, cfg), [])

            # Growing by 1 line must fail closed.
            body.insert(6, "  echo 6")
            shell_file.write_text("\n".join(body) + "\n", encoding="utf-8")
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("legacy function ceiling (7)", violations[0])

            # Shrinking within defaultMaxFunctionLines must flag the stale legacy entry.
            shell_file.write_text(
                "#!/usr/bin/env bash\nlegacy_worker() {\n  echo 1\n}\n",
                encoding="utf-8",
            )
            stale_violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(stale_violations), 1)
            self.assertIn("remove stale entry from legacyFunctionLimits", stale_violations[0])

    def test_enforces_multiple_managed_roots_including_packaging(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=10,
                default_max_function_lines=6,
                managed_roots=["scripts/", "packaging/"],
                legacy_file_limits={"packaging/windows-installer/legacy.py": 12},
                legacy_function_limits={"packaging/windows-installer/legacy.py::big_fn": 8},
            )
            pkg_file = root / "packaging" / "windows-installer" / "legacy.py"
            pkg_file.parent.mkdir(parents=True, exist_ok=True)
            lines = [
                "def big_fn():",
                "    a = 1",
                "    b = 2",
                "    c = 3",
                "    d = 4",
                "    e = 5",
                "    f = 6",
                "    return a + b + c + d + e + f",
                "X = 1",
                "Y = 2",
                "Z = 3",
                "W = 4",
            ]
            pkg_file.write_text("\n".join(lines) + "\n", encoding="utf-8")
            self.assertEqual(ratchets.check_script_ratchets(root, cfg), [])

            new_pkg_file = root / "packaging" / "java-installer" / "oversized.py"
            new_pkg_file.parent.mkdir(parents=True, exist_ok=True)
            new_pkg_file.write_text(
                "\n".join(f"V_{i} = {i}" for i in range(11)) + "\n",
                encoding="utf-8",
            )
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("packaging/java-installer/oversized.py", violations[0])

    def test_flags_idle_slack_and_tightens_ratchet_fail_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=10,
                default_max_function_lines=5,
                managed_roots=["scripts/", "packaging/"],
                legacy_file_limits={"packaging/tool.py": 15},
                legacy_function_limits={"packaging/tool.py::worker": 9},
            )
            pkg_file = root / "packaging" / "tool.py"
            pkg_file.parent.mkdir(parents=True, exist_ok=True)
            body = [
                "def worker():",
                "    a = 1",
                "    b = 2",
                "    c = 3",
                "    d = 4",
                "    e = 5",
                "    return a + b + c + d + e",
                "X = 1",
                "Y = 2",
                "Z = 3",
                "W = 4",
                "Q = 5",
            ]
            pkg_file.write_text("\n".join(body) + "\n", encoding="utf-8")

            # File is 12 lines (< 15 ceiling) and worker is 7 lines (< 9 ceiling) -> must fail closed.
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 2)
            self.assertTrue(any("below legacy file ceiling (15)" in v for v in violations))
            self.assertTrue(any("below legacy function ceiling (9)" in v for v in violations))

            # --tighten-ratchet lowers ceilings to exact observed counts and subsequent check passes.
            self.assertEqual(
                ratchets.main(["--root", str(root), "--config", str(cfg), "--tighten-ratchet"]),
                0,
            )
            updated = json.loads(cfg.read_text(encoding="utf-8"))
            self.assertEqual(updated["legacyFileLimits"], {"packaging/tool.py": 12})
            self.assertEqual(updated["legacyFunctionLimits"], {"packaging/tool.py::worker": 7})
            self.assertEqual(ratchets.check_script_ratchets(root, cfg), [])

            # --tighten-ratchet must refuse to modify config when a regression exists.
            body.append("OVERFLOW = 1")
            pkg_file.write_text("\n".join(body) + "\n", encoding="utf-8")
            before_text = cfg.read_text(encoding="utf-8")
            self.assertEqual(
                ratchets.main(["--root", str(root), "--config", str(cfg), "--tighten-ratchet"]),
                1,
            )
            self.assertEqual(cfg.read_text(encoding="utf-8"), before_text)

    def test_gradle_inputs_match_managed_roots(self) -> None:
        config = ratchets.load_ratchet_config(REPO_ROOT / ratchets.DEFAULT_CONFIG_RELPATH)
        gradle_text = (REPO_ROOT / "gradle/verification/code-quality.gradle.kts").read_text(
            encoding="utf-8"
        )
        match = re.search(
            r'tasks\.register<Exec>\("checkScriptRatchets"\)\s*\{(?P<body>.*?)\n\}',
            gradle_text,
            re.DOTALL,
        )
        self.assertIsNotNone(
            match, "checkScriptRatchets task block not found in code-quality.gradle.kts"
        )
        assert match is not None
        declared_dirs = set(re.findall(r'fileTree\("([^"]+)"\)', match.group("body")))
        expected_dirs = {prefix.rstrip("/") for prefix in config.managed_roots}
        self.assertEqual(
            declared_dirs,
            expected_dirs,
            "Gradle checkScriptRatchets fileTree inputs must match script-ratchets.json managedRoots",
        )

    def test_enforces_test_file_ratchet_blocks_growth_and_tightens(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cfg = _write_config(
                root,
                default_max_file_lines=20,
                default_max_function_lines=10,
                extra={
                    "testFileRatchet": {
                        "defaultMaxFileLines": 10,
                        "managedRoots": ["scripts/test/"],
                        "includedExtensions": [".py"],
                        "legacyFileLimits": {"scripts/test/test_legacy.py": 15},
                    }
                },
            )
            new_oversized = root / "scripts" / "test" / "test_new_big.py"
            new_oversized.parent.mkdir(parents=True, exist_ok=True)
            new_oversized.write_text(
                "\n".join(f"X_{i} = {i}" for i in range(11)) + "\n", encoding="utf-8"
            )
            legacy = root / "scripts" / "test" / "test_legacy.py"
            legacy.write_text("\n".join(f"L_{i} = {i}" for i in range(15)) + "\n", encoding="utf-8")

            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("scripts/test/test_new_big.py", violations[0])
            self.assertIn("testFileRatchet.defaultMaxFileLines (10)", violations[0])

            # Remove new oversized file and grow legacy test file by 1 line -> must fail closed.
            new_oversized.unlink()
            legacy.write_text("\n".join(f"L_{i} = {i}" for i in range(16)) + "\n", encoding="utf-8")
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("legacy test file ceiling (15)", violations[0])

            # Shrink legacy test file to 12 lines -> flagged as stale and tightened by --tighten-ratchet.
            legacy.write_text("\n".join(f"L_{i} = {i}" for i in range(12)) + "\n", encoding="utf-8")
            violations = ratchets.check_script_ratchets(root, cfg)
            self.assertEqual(len(violations), 1)
            self.assertIn("below legacy test file ceiling (15)", violations[0])
            self.assertEqual(
                ratchets.main(["--root", str(root), "--config", str(cfg), "--tighten-ratchet"]),
                0,
            )
            updated = json.loads(cfg.read_text(encoding="utf-8"))
            self.assertEqual(
                updated["testFileRatchet"]["legacyFileLimits"],
                {"scripts/test/test_legacy.py": 12},
            )
            self.assertEqual(ratchets.check_script_ratchets(root, cfg), [])


if __name__ == "__main__":
    unittest.main()
