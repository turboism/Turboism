#!/usr/bin/env python3
"""Offline separation of interactive sessions from validation, including safe coordinator interruption."""

import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RUNNER = ROOT / "scripts/preview/run-cubism-host-validation.sh"


class InteractiveMode(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        (self.root / "agent.jar").write_text("dry-run fixture only")
        (self.root / "model.cmo3").write_text("dry-run fixture only")
        self.env = dict(os.environ, TURBOISM_ENV_FILE=str(self.root / "missing.env"))
        self.base = [
            "bash",
            str(RUNNER),
            "--name",
            "interactive-contract",
            "--version",
            "5302",
            "--transport",
            "local",
            "--bundle-root",
            str(self.root),
            "--agent",
            str(self.root / "agent.jar"),
            "--fixture-local",
            str(self.root / "model.cmo3"),
            "--golden-prefix",
            str(self.root / "golden"),
            "--remote-root",
            str(self.root / "tasks"),
            "--proton-runner",
            str(self.root / "proton"),
            "--dry-run",
        ]

    def tearDown(self):
        self.temporary.cleanup()

    def invoke(self, *arguments):
        return subprocess.run(
            self.base + list(arguments), env=self.env, text=True, capture_output=True
        )

    def test_interactive_needs_no_validation_agent_and_keeps_work(self):
        result = self.invoke("--interactive")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("unknown argument: --interactive", result.stderr)
        self.assertFalse((self.root / "tasks").exists())

    def test_interactive_cannot_masquerade_as_validation(self):
        for args in [
            ("--result-file", "state/result.txt"),
            ("--result-marker", "PASS"),
            ("--trigger", "state/go.flag"),
            ("--aux-agent", str(self.root / "agent.jar")),
        ]:
            with self.subTest(args=args):
                result = self.invoke("--interactive", *args)
                self.assertNotEqual(0, result.returncode)
                self.assertIn("unknown argument: --interactive", result.stderr)

    def test_default_validation_still_requires_probe_and_result(self):
        self.assertNotEqual(0, self.invoke("--result-marker", "PASS").returncode)
        self.assertNotEqual(0, self.invoke("--aux-agent", str(self.root / "agent.jar")).returncode)

    def test_interrupted_interactive_coordinator_does_not_stop_editor(self):
        source = RUNNER.read_text()
        body = "on_exit() {" + source.split("on_exit() {", 1)[1].split("\ntrap on_exit EXIT", 1)[0]
        for interactive in (0, 1):
            with self.subTest(interactive=interactive):
                script = (
                    """
set +e
remote_stop_process_tree() { echo STOP; }
run_remote_hook() { echo HOOK; }
collect_evidence() { :; }
cleanup_prefix() { :; }
launched=1; success=0; wrapper_cleanup_done=0
remote_pre_cleanup=''; task_id=owned-task; task_dir=/unused/task; local_evidence_dir=/unused/evidence
local_tmp="$(mktemp -d)"
"""
                    + f"\ninteractive={interactive}\n"
                    + body
                    + "\nfalse\non_exit\n"
                )
                result = subprocess.run(["bash"], input=script, text=True, capture_output=True)
                self.assertIn("STOP", result.stdout)
                self.assertIn("HOOK", result.stdout)
                self.assertNotIn("SESSION_DETACHED", result.stderr)

    def exit_loop(self, timeout=False, exit_code="0", normal_exit=True, alive_polls=3):
        source = RUNNER.read_text()
        body = (
            "deadline=$((SECONDS + exit_timeout))"
            + source.split("deadline=$((SECONDS + exit_timeout))", 1)[1].split(
                'if [ -n "$cubism_java_console_marker" ]; then', 1
            )[0]
        )
        script = (
            f'''
set -eu
polls=0; wrapper_cleanup_done=0; exit_timeout=1; poll_seconds=0.01
evidence_dir="$(mktemp -d)"
trap 'rm -rf -- "$evidence_dir"' EXIT
printf '%s' "{exit_code}" > "$evidence_dir/wrapper.exit"
log() {{ :; }}
fail() {{ echo "$*" >&2; exit 1; }}
remote_normal_exit_evidence_seen() {{ return {0 if normal_exit else 1}; }}
remote_record_wrapper_cleanup() {{ echo "RECORDED $1"; }}
alive=1
remote_stop_process_tree() {{ echo STOP; alive=0; }}
remote_process_alive() {{
  polls=$((polls + 1))
  if [ "{int(timeout)}" = 1 ]; then return 0; fi
  if [ "$alive" = 0 ] || [ "$polls" -gt {alive_polls} ]; then return 1; fi
  return 0
}}
'''
            + body
        )
        return subprocess.run(["bash"], input=script, text=True, capture_output=True, timeout=5)

    def test_shutdown_log_does_not_terminate_still_exiting_launcher(self):
        for interactive in (0, 1):
            with self.subTest(interactive=interactive):
                result = self.exit_loop(normal_exit=True, alive_polls=2, exit_code="0")
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn("STOP", result.stdout)
                self.assertIn("RECORDED native-exit-evidence-observed", result.stdout)

    def test_forced_cleanup_after_exit_timeout_is_not_validation_pass(self):
        result = self.exit_loop(normal_exit=False, timeout=True, exit_code="2")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("STOP", result.stdout)
        self.assertIn("RECORDED launcher-exit-timeout", result.stdout)
        self.assertIn("unexpected code 2", result.stderr)

    def test_nonzero_launcher_exit_is_never_accepted_by_shutdown_marker(self):
        result = self.exit_loop(normal_exit=True, alive_polls=0, exit_code="1")
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn("STOP", result.stdout)
        self.assertIn("official launcher exited with code 1", result.stderr)


class ExitWitnessBatGeneration(unittest.TestCase):
    """The generated launch.bat keeps byte-identical tails unless the exit
    diagnostic is enabled through --windows-env TURBOISM_MI3D_EXIT_DIAGNOSTIC=1.
    Enabled runs capture ERRORLEVEL immediately, write a single exclusive
    witness file under task evidence, then exit with the saved code."""

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        source = "\n".join(
            [RUNNER.read_text(encoding="utf-8")]
            + [
                p.read_text(encoding="utf-8")
                for p in sorted((RUNNER.parent / "lib").glob("cubism-host-validation-*.sh"))
            ]
        )
        z_start = source.index("z_path() {")
        self.z_path = source[z_start : source.index("\n}\n", z_start) + 3]
        val_start = source.index("windows_environment_names=()")
        val_end = source.index("\n\nfor hook in", val_start)
        self.env_validation = source[val_start:val_end]
        start = source.index('cat >"$local_tmp/launch.bat"')
        end = source.index('run_remote_hook "$remote_pre_launch"')
        self.block = source[start:end]

    def tearDown(self):
        self.temporary.cleanup()

    def generate(self, *, assignments=(), cubism_java=""):
        evidence = self.root / "task dir" / "evidence"
        local_tmp = self.root / "tmp"
        local_tmp.mkdir(exist_ok=True)
        env = dict(os.environ, EVIDENCE_DIR=str(evidence), TMP_OUT=str(local_tmp))
        assignments_literal = " ".join("'{}'".format(a.replace("'", "'\\''")) for a in assignments)
        script = (
            "set -u\n" + self.z_path + "\n" + "fail() { printf '%s\\n' \"$*\" >&2; exit 9; }\n"
            "require_safe_text() { :; }\n"
            'local_tmp="$TMP_OUT"\n'
            'evidence_dir="$EVIDENCE_DIR"\n'
            "task_id=run-42\n"
            "fixture_name=fixture.cmo3\n"
            "windows_environment=(" + assignments_literal + ")\n" + self.env_validation + "\n"
            "java_tool_options='-Dprobe=x'\n"
            "cubism_java='" + cubism_java + "'\n"
            "cubism_win='C:\\CubismTest'\n"
            "win_home='Z:\\task dir\\turboism-home'\n"
            "win_fixture='Z:\\task dir\\fixture.cmo3'\n"
            "win_console='Z:\\task dir\\evidence\\cubism-console.txt'\n" + self.block
        )
        result = subprocess.run(["bash"], input=script, text=True, env=env, capture_output=True)
        bat_path = local_tmp / "launch.bat"
        bat = bat_path.read_bytes() if bat_path.exists() else None
        return result, bat

    def call_line(self, cubism_java=""):
        bat = "CubismEditor5-java-override.bat" if cubism_java else "CubismEditor5.bat"
        return (
            'call "C:\\CubismTest\\'
            + bat
            + '" "Z:\\task dir\\fixture.cmo3" > "Z:\\task dir\\evidence\\cubism-console.txt" 2>&1\n'
        ).encode()

    def test_disabled_bytes_unchanged(self):
        for cubism_java in ("", "Z:\\tools\\java.exe"):
            with self.subTest(cubism_java=cubism_java):
                result, bat = self.generate(assignments=("HOME={HOME}",), cubism_java=cubism_java)
                self.assertEqual(0, result.returncode, result.stderr)
                expected = (
                    b"@echo off\nsetlocal\n"
                    + b'set "HOME=Z:\\task dir\\turboism-home"\r\n'
                    + b'set "JAVA_TOOL_OPTIONS=-Dprobe=x"\r\n'
                    + self.call_line(cubism_java)
                    + b"exit /b %ERRORLEVEL%\n"
                )
                self.assertEqual(expected, bat)

    def test_enabled_inserts_witness_on_both_call_branches(self):
        witness = "Z:" + str(
            self.root / "task dir" / "evidence" / "editor-exit.properties"
        ).replace("/", "\\")
        for cubism_java in ("", "Z:\\tools\\java.exe"):
            with self.subTest(cubism_java=cubism_java):
                result, bat = self.generate(
                    assignments=("TURBOISM_MI3D_EXIT_DIAGNOSTIC=1",), cubism_java=cubism_java
                )
                self.assertEqual(0, result.returncode, result.stderr)
                lines = bat.split(b"\n")
                call_index = lines.index(self.call_line(cubism_java).rstrip(b"\n"))
                self.assertEqual(b'set "TURBOISM_MI3D_EXIT_DIAGNOSTIC=1"\r', lines[2])
                self.assertEqual(
                    b'set "TURBOISM_MI3D_EDITOR_EXIT_CODE=%ERRORLEVEL%"', lines[call_index + 1]
                )
                self.assertEqual(
                    ('if not exist "' + witness + '" (').encode(), lines[call_index + 2]
                )
                self.assertEqual(
                    (
                        "  (echo schemaVersion=1&echo taskId=run-42&echo editorExitCode="
                        '%TURBOISM_MI3D_EDITOR_EXIT_CODE%&echo complete=true)>"' + witness + '"'
                    ).encode(),
                    lines[call_index + 3],
                )
                self.assertEqual(b")", lines[call_index + 4])
                self.assertEqual(b"exit /b %TURBOISM_MI3D_EDITOR_EXIT_CODE%", lines[call_index + 5])
                self.assertNotIn(b"exit /b %ERRORLEVEL%", bat)

    def test_witness_path_uses_quoted_task_evidence(self):
        result, bat = self.generate(assignments=("TURBOISM_MI3D_EXIT_DIAGNOSTIC=1",))
        self.assertEqual(0, result.returncode, result.stderr)
        witness = "Z:" + str(
            self.root / "task dir" / "evidence" / "editor-exit.properties"
        ).replace("/", "\\")
        self.assertIn(('if not exist "' + witness + '"').encode(), bat)
        self.assertIn((')>"' + witness + '"').encode(), bat)

    def test_non_one_value_rejected_before_generation(self):
        for value in ("0", "yes"):
            with self.subTest(value=value):
                result, bat = self.generate(assignments=("TURBOISM_MI3D_EXIT_DIAGNOSTIC=" + value,))
                self.assertNotEqual(0, result.returncode)
                self.assertIn("TURBOISM_MI3D_EXIT_DIAGNOSTIC must be exactly 1", result.stderr)
                self.assertIsNone(bat)


if __name__ == "__main__":
    unittest.main()
