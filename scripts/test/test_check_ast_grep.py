#!/usr/bin/env python3
"""Stdlib runnable suite for scripts/check_ast_grep.py.

Run:  python3 scripts/test/test_check_ast_grep.py

`checkArchitectureRules` is only a real gate while a verified ast-grep CLI is
the one that runs: an unrelated tool answering `--version` (such as the Unix
`sg` group command), a failed version probe, or a missing binary must fail the
build instead of silently turning the AST guardrails off.

Each case runs the real script with an isolated `PATH` containing only generated
stand-ins, so no developer-installed ast-grep can satisfy the gate by accident.
"""

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
CHECKER = SCRIPTS_DIR / "check_ast_grep.py"
EXPECTED_CONFIG = "tooling/ast-grep/sgconfig.yml"

FAKE_BINARY = """#!{python}
import json, os, sys
argv = sys.argv[1:]
with open(os.environ["FAKE_AST_GREP_RECORD"], "a", encoding="utf-8") as handle:
    handle.write(json.dumps([os.path.basename(sys.argv[0]), *argv]) + "\\n")
if argv and argv[0] == "--version":
    sys.stderr.write({warning!r})
    sys.stdout.write({version!r})
    sys.exit({version_exit})
if argv and argv[0] == "test":
    sys.exit({test_exit})
if argv and argv[0] == "scan":
    sys.exit({scan_exit})
sys.exit(0)
"""


class FakePath:
    """Isolated PATH plus generated ast-grep stand-ins."""

    def __init__(self):
        self.root = Path(tempfile.mkdtemp(prefix="ast-grep-gate-"))
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.record = self.root / "record.jsonl"
        self.record.touch()

    def install(
        self,
        name,
        version="ast-grep 0.45.3\n",
        version_exit=0,
        test_exit=0,
        scan_exit=0,
        warning="",
    ):
        target = self.bin / name
        target.write_text(
            FAKE_BINARY.format(
                python=sys.executable,
                version=version,
                version_exit=version_exit,
                test_exit=test_exit,
                scan_exit=scan_exit,
                warning=warning,
            ),
            encoding="utf-8",
        )
        target.chmod(0o755)
        return target

    def run(self):
        env = dict(os.environ)
        env["PATH"] = str(self.bin)
        env["FAKE_AST_GREP_RECORD"] = str(self.record)
        env.pop("PYTHONPATH", None)
        return subprocess.run(
            [sys.executable, str(CHECKER)],
            capture_output=True,
            text=True,
            env=env,
            cwd=self.root,
            check=False,
        )

    def calls(self):
        text = self.record.read_text(encoding="utf-8").strip()
        return [json.loads(line) for line in text.splitlines()] if text else []

    def cleanup(self):
        import shutil

        shutil.rmtree(self.root, ignore_errors=True)


class AstGrepGateTest(unittest.TestCase):
    def setUp(self):
        self.path = FakePath()
        self.addCleanup(self.path.cleanup)

    def assert_fails_closed(self, result):
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("ast-grep is required", result.stderr)
        self.assertIn("@ast-grep/cli", result.stderr)

    def test_missing_binary_fails_closed(self):
        self.assert_fails_closed(self.path.run())
        self.assertEqual(self.path.calls(), [])

    def test_newer_semver_version_is_accepted(self):
        self.path.install("ast-grep", version="ast-grep 0.51.0\n")
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            [call[1] for call in self.path.calls()],
            ["--version", "test", "scan"],
        )

    def test_multi_digit_patch_version_is_accepted(self):
        self.path.install("ast-grep", version="ast-grep 0.45.30\n")
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_unrelated_tool_answer_fails_closed(self):
        self.path.install("ast-grep", version="some-other-tool 0.45.3\n")
        self.assert_fails_closed(self.path.run())

    def test_failed_version_probe_fails_closed(self):
        self.path.install("ast-grep", version="ast-grep 0.45.3\n", version_exit=2)
        self.assert_fails_closed(self.path.run())

    def test_valid_version_runs_rule_tests_then_scan(self):
        self.path.install("ast-grep")
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            [call[1:] for call in self.path.calls()],
            [
                ["--version"],
                ["test", "--config", EXPECTED_CONFIG, "--skip-snapshot-tests"],
                ["scan", "--config", EXPECTED_CONFIG, "--error"],
            ],
        )

    def test_sg_alias_is_accepted(self):
        self.path.install("sg", version="sg 0.45.3\n")
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual([call[0] for call in self.path.calls()], ["sg", "sg", "sg"])

    def test_install_warning_on_stderr_still_accepts_the_binary(self):
        # npm blocks lifecycle scripts by default and warns on every invocation;
        # the CLI is still valid, so the probe must read version lines.
        self.path.install(
            "ast-grep",
            warning="[warn] postinstall script did not run; falling back to runtime binary resolution.\n",
        )
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            [call[1] for call in self.path.calls()],
            ["--version", "test", "scan"],
        )

    def test_version_mentioned_inside_a_hint_is_not_accepted(self):
        self.path.install(
            "ast-grep",
            version="",
            warning="hint: install @ast-grep/cli to enable AST rules\n",
        )
        self.assert_fails_closed(self.path.run())

    def test_trailing_text_after_the_version_is_rejected(self):
        self.path.install("ast-grep", version="ast-grep 0.45.3 (release build)\n")
        self.assert_fails_closed(self.path.run())

    def test_ast_grep_is_preferred_over_sg(self):
        self.path.install("ast-grep")
        self.path.install("sg", version="sg 0.44.0\n")
        result = self.path.run()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual({call[0] for call in self.path.calls()}, {"ast-grep"})

    def test_failing_rule_tests_stop_before_the_scan(self):
        self.path.install("ast-grep", test_exit=4)
        result = self.path.run()
        self.assertEqual(result.returncode, 4, result.stderr)
        self.assertEqual([call[1] for call in self.path.calls()], ["--version", "test"])

    def test_scan_failure_propagates(self):
        self.path.install("ast-grep", scan_exit=3)
        result = self.path.run()
        self.assertEqual(result.returncode, 3, result.stderr)
        self.assertEqual([call[1] for call in self.path.calls()], ["--version", "test", "scan"])


class AstGrepIgnoreRatchetTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-ratchet-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_manifest(self, entries: list[dict]) -> None:
        self._write(
            self.mod.IGNORE_ALLOWLIST_PATH,
            json.dumps({"schemaVersion": 1, "entries": entries}, indent=2) + "\n",
        )

    def test_exact_match_and_string_literal_pass(self):
        rel = "plugins/demo/src/main/java/dev/turboism/demo/Demo.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "class Demo {\n"
            '    String literal = "// ast-grep-ignore: fake-rule";\n'
            "    // ast-grep-ignore: no-sleep-polling-loop (bounded wait)\n"
            "    void run() {}\n"
            "}\n",
        )
        self._write_manifest(
            [
                {
                    "file": rel,
                    "rule": "no-sleep-polling-loop",
                    "count": 1,
                    "rationale": "bounded wait",
                }
            ]
        )
        self.assertEqual(self.mod.check_ignore_ratchet(self.tempdir), [])

    def test_unregistered_ignore_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/NewIgnore.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "// ast-grep-ignore: no-sleep-polling-loop (new bypass)\n"
            "class NewIgnore {}\n",
        )
        self._write_manifest([])
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("unregistered ast-grep-ignore", errors[0])
        self.assertIn(rel, errors[0])

    def test_exceeding_registered_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/TwoIgnores.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "// ast-grep-ignore: no-sleep-polling-loop (first)\n"
            "// ast-grep-ignore: no-sleep-polling-loop (second)\n"
            "class TwoIgnores {}\n",
        )
        self._write_manifest(
            [{"file": rel, "rule": "no-sleep-polling-loop", "count": 1, "rationale": "first"}]
        )
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("count exceeded", errors[0])

    def test_dropping_below_registered_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/Cleaned.java"
        self._write(rel, "package dev.turboism.demo;\nclass Cleaned {}\n")
        self._write_manifest(
            [{"file": rel, "rule": "no-sleep-polling-loop", "count": 1, "rationale": "old"}]
        )
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("dropped below ratchet", errors[0])

    def test_missing_or_blank_rationale_or_rule_id_fails(self):
        rel = "sdk/src/main/java/dev/turboism/sdk/Bad.java"
        self._write(
            rel,
            "package dev.turboism.sdk;\n"
            "// ast-grep-ignore\n"
            "// ast-grep-ignore: no-sleep-polling-loop\n"
            "// ast-grep-ignore: no-sleep-polling-loop (   )\n"
            "class Bad {}\n",
        )
        self._write_manifest([])
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 3, errors)
        self.assertTrue(any("malformed" in e for e in errors))
        self.assertTrue(any("non-empty parenthesized rationale" in e for e in errors))

    def test_zero_exemption_timer_rules_reject_source_and_allowlist(self):
        for rule_id in ("no-repeating-swing-timer", "no-java-util-timer"):
            rel = f"runtime/src/main/java/dev/turboism/demo/{rule_id.replace('-', '_')}.java"
            self._write(
                rel,
                "package dev.turboism.demo;\n"
                f"// ast-grep-ignore: {rule_id} (attempting exemption)\n"
                "class TimerBypass {}\n",
            )
            self._write_manifest(
                [
                    {
                        "file": rel,
                        "rule": rule_id,
                        "count": 1,
                        "rationale": "attempting exemption",
                    }
                ]
            )
            errors = self.mod.check_ignore_ratchet(self.tempdir)
            self.assertTrue(
                any(
                    "ast-grep-ignore exemptions are forbidden for rule" in e and rule_id in e
                    for e in errors
                ),
                f"Expected zero-exemption error for {rule_id}, got: {errors}",
            )
            (self.tempdir / rel).unlink()

    def test_multi_directive_block_comment_and_same_line_are_all_counted(self):
        rel = "runtime/src/main/java/dev/turboism/demo/MultiDirective.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "/*\n"
            " * ast-grep-ignore: no-sleep-polling-loop (first in block)\n"
            " * ast-grep-ignore: no-fixed-delay-polling (second in block)\n"
            " */\n"
            "// ast-grep-ignore: no-sleep-polling-loop (third) ast-grep-ignore: no-sleep-polling-loop (fourth)\n"
            "class MultiDirective {}\n",
        )
        self._write_manifest(
            [
                {
                    "file": rel,
                    "rule": "no-sleep-polling-loop",
                    "count": 3,
                    "rationale": "three total",
                },
                {
                    "file": rel,
                    "rule": "no-fixed-delay-polling",
                    "count": 1,
                    "rationale": "one in block",
                },
            ]
        )
        self.assertEqual(self.mod.check_ignore_ratchet(self.tempdir), [])

        # Lowering the allowlist must fail because all 3 directives are counted.
        self._write_manifest(
            [
                {
                    "file": rel,
                    "rule": "no-sleep-polling-loop",
                    "count": 2,
                    "rationale": "undercounted",
                },
                {
                    "file": rel,
                    "rule": "no-fixed-delay-polling",
                    "count": 1,
                    "rationale": "one in block",
                },
            ]
        )
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("observed=3, allowed=2", errors[0])

    def test_multi_line_block_comment_reports_exact_directive_line_numbers(self):
        rel = "runtime/src/main/java/dev/turboism/demo/BlockErrors.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "/*\n"
            " * ast-grep-ignore: no-sleep-polling-loop (valid on line 3)\n"
            " * ast-grep-ignore: no-fixed-delay-polling\n"
            " * ast-grep-ignore: no-repeating-swing-timer (   )\n"
            " */\n"
            "class BlockErrors {}\n",
        )
        self._write_manifest(
            [
                {
                    "file": rel,
                    "rule": "no-sleep-polling-loop",
                    "count": 1,
                    "rationale": "valid on line 3",
                }
            ]
        )
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 2, errors)
        self.assertTrue(
            any("malformed" in e and f"{rel}:4" in e for e in errors),
            errors,
        )
        self.assertTrue(
            any("non-empty parenthesized rationale" in e and f"{rel}:5" in e for e in errors),
            errors,
        )

    def test_stale_missing_file_in_allowlist_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/DeletedFile.java"
        self._write_manifest(
            [
                {
                    "file": rel,
                    "rule": "no-self-rescheduling-timer",
                    "count": 1,
                    "rationale": "stale deleted file",
                }
            ]
        )
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("missing file", errors[0])
        self.assertIn(rel, errors[0])

    def test_unregistered_ignore_in_runtime_tooling_java_fails(self):
        rel = "runtime/src/tooling/java/dev/turboism/tooling/ToolingProbe.java"
        self._write(
            rel,
            "package dev.turboism.tooling;\n"
            "// ast-grep-ignore: no-sleep-polling-loop (unregistered tooling bypass)\n"
            "class ToolingProbe {}\n",
        )
        self._write_manifest([])
        errors = self.mod.check_ignore_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("unregistered ast-grep-ignore", errors[0])
        self.assertIn(rel, errors[0])


class TimerRuleManifestAndConsistencyTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-timer-governance-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_all_valid_timer_rules(self) -> None:
        for rule_id in sorted(self.mod.TIMER_RULE_IDS):
            self._write(
                f"{self.mod.AST_GREP_RULES_DIR}/{rule_id}.yml",
                f"id: {rule_id}\n"
                "language: Java\n"
                "severity: error\n"
                "message: >-\n"
                "  Disallowed timer construct.\n"
                "files:\n"
                "  - core/*/src/main/java/**/*.java\n"
                "  - bootstrap/src/main/java/**/*.java\n"
                "  - runtime/src/main/java/**/*.java\n"
                "  - runtime/src/tooling/java/**/*.java\n"
                "  - plugins/**/src/main/java/**/*.java\n"
                "  - sdk/src/main/java/**/*.java\n"
                "rule:\n"
                "  pattern: Timer\n",
            )

    def _write_ignore_allowlist(self, entries: list[dict]) -> None:
        self._write(
            self.mod.IGNORE_ALLOWLIST_PATH,
            json.dumps({"schemaVersion": 1, "entries": entries}, indent=2) + "\n",
        )

    def _write_timer_guardrail_allowlist(self, entries: dict[str, dict]) -> None:
        self._write(
            self.mod.TIMER_GUARDRAIL_ALLOWLIST_PATH,
            json.dumps({"description": "test", "entries": entries}, indent=2) + "\n",
        )

    def test_valid_timer_rule_manifests_pass(self):
        self._write_all_valid_timer_rules()
        self.assertEqual(self.mod.check_timer_rule_manifests(self.tempdir), [])

    def test_timer_rule_with_whole_file_ignores_fails(self):
        self._write_all_valid_timer_rules()
        self._write(
            f"{self.mod.AST_GREP_RULES_DIR}/no-self-rescheduling-timer.yml",
            "id: no-self-rescheduling-timer\n"
            "language: Java\n"
            "severity: error\n"
            "files:\n"
            "  - core/*/src/main/java/**/*.java\n"
            "  - runtime/src/tooling/java/**/*.java\n"
            "ignores:\n"
            "  - runtime/src/main/java/dev/turboism/demo/Legacy.java\n"
            "rule:\n"
            "  pattern: Timer\n",
        )
        errors = self.mod.check_timer_rule_manifests(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("must not declare whole-file 'ignores:'", errors[0])
        self.assertIn("no-self-rescheduling-timer", errors[0])

    def test_timer_rule_missing_required_production_root_fails(self):
        self._write_all_valid_timer_rules()
        self._write(
            f"{self.mod.AST_GREP_RULES_DIR}/no-java-util-timer.yml",
            "id: no-java-util-timer\n"
            "language: Java\n"
            "severity: error\n"
            "files:\n"
            "  - core/*/src/main/java/**/*.java\n"
            "  - runtime/src/main/java/**/*.java\n"
            "rule:\n"
            "  pattern: Timer\n",
        )
        errors = self.mod.check_timer_rule_manifests(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("runtime/src/tooling/java/**/*.java", errors[0])

    def test_cross_manifest_consistency_passes_for_aligned_and_explicit_exception(self):
        shared_file = "runtime/src/main/java/dev/turboism/demo/Shared.java"
        ast_only_file = "sdk/src/main/java/dev/turboism/sdk/ui/ConditionalCanvasHint.java"
        non_timer_file = "sdk/src/main/java/dev/turboism/sdk/cubism/CubismPlugin.java"
        self._write_ignore_allowlist(
            [
                {
                    "file": shared_file,
                    "rule": "no-self-rescheduling-timer",
                    "count": 1,
                    "rationale": "bounded schedule",
                },
                {
                    "file": ast_only_file,
                    "rule": "no-self-rescheduling-timer",
                    "count": 1,
                    "rationale": "condition-bounded hint",
                },
                {
                    "file": non_timer_file,
                    "rule": "core-no-class-suppress-warnings",
                    "count": 1,
                    "rationale": "non-timer rule",
                },
            ]
        )
        self._write_timer_guardrail_allowlist(
            {
                shared_file: {
                    "category": "runtime-infrastructure",
                    "max_matches": 1,
                    "rationale": "ok",
                }
            }
        )
        self.assertEqual(self.mod.check_timer_allowlist_consistency(self.tempdir), [])

    def test_cross_manifest_consistency_rejects_orphaned_ast_timer_ignore(self):
        orphan = "runtime/src/main/java/dev/turboism/demo/Orphan.java"
        self._write_ignore_allowlist(
            [
                {
                    "file": orphan,
                    "rule": "no-self-rescheduling-timer",
                    "count": 1,
                    "rationale": "orphan",
                }
            ]
        )
        self._write_timer_guardrail_allowlist({})
        errors = self.mod.check_timer_allowlist_consistency(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("orphaned AST timer ignore", errors[0])
        self.assertIn(orphan, errors[0])

    def test_cross_manifest_consistency_fails_closed_on_missing_timer_allowlist(self):
        self._write_ignore_allowlist([])
        errors = self.mod.check_timer_allowlist_consistency(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("missing timer guardrail allowlist", errors[0])


class RuntimeStringAliasDispatchRatchetTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-dispatch-ratchet-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_manifest(self, packages: dict[str, int]) -> None:
        self._write(
            self.mod.STRING_ALIAS_DISPATCH_RATCHET_PATH,
            json.dumps({"schemaVersion": 1, "packages": packages}, indent=2) + "\n",
        )

    def test_exact_match_and_comments_literals_ignored(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/Sample.java",
            "package dev.turboism.demo;\n"
            "class Sample {\n"
            '    String s = "resolver.invoke(\\"a\\", b)";\n'
            '    // resolver.construct("a")\n'
            "    void run() {\n"
            '        resolver.invoke("a", this);\n'
            '        core.resolver.construct("b");\n'
            "    }\n"
            "}\n",
        )
        self._write_manifest({"dev.turboism.demo": 2})
        self.assertEqual(self.mod.check_string_alias_dispatch_ratchet(self.tempdir), [])

    def test_unregistered_package_fails(self):
        self._write(
            "runtime/src/main/java/dev/turboism/migrated/Leak.java",
            "package dev.turboism.migrated;\n"
            'class Leak { void f() { resolver.construct("x"); } }\n',
        )
        self._write_manifest({})
        errors = self.mod.check_string_alias_dispatch_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("unregistered string-alias", errors[0])
        self.assertIn("dev.turboism.migrated", errors[0])

    def test_exceeded_count_fails(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/Grow.java",
            "package dev.turboism.demo;\n"
            'class Grow { void f() { resolver.invoke("a", this); resolver.newInstance("b"); } }\n',
        )
        self._write_manifest({"dev.turboism.demo": 1})
        errors = self.mod.check_string_alias_dispatch_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("observed=2, allowed=1", errors[0])

    def test_dropped_below_ratchet_requires_tightening(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/Clean.java",
            "package dev.turboism.demo;\nclass Clean {}\n",
        )
        self._write_manifest({"dev.turboism.demo": 3})
        errors = self.mod.check_string_alias_dispatch_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("dropped below ratchet", errors[0])

    def test_wrapper_call_sites_string_alias_dispatches_are_counted(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/WrapperUser.java",
            "package dev.turboism.demo;\n"
            "class WrapperUser {\n"
            "    void run() {\n"
            '        callSites.invoke("cubism.foo", this);\n'
            '        handles().construct("cubism.bar.create");\n'
            '        paramHandles().readField("cubism.baz", this);\n'
            "        ReflectHandles.invoke(method, this);\n"
            "        handles().preboundMethod().invoke(this);\n"
            "    }\n"
            "}\n",
        )
        self._write(
            "runtime/src/main/java/dev/turboism/demo/DemoCallSites.java",
            "package dev.turboism.demo;\n"
            "class DemoCallSites {\n"
            "    Object construct(String alias) { return constructors.construct(alias); }\n"
            "}\n",
        )
        self._write_manifest({"dev.turboism.demo": 3})
        self.assertEqual(self.mod.check_string_alias_dispatch_ratchet(self.tempdir), [])

    def test_typed_verified_member_resolver_aliases_and_method_chains_are_counted(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/TypedReceivers.java",
            "package dev.turboism.demo;\n"
            "class TypedReceivers {\n"
            "    private final VerifiedMemberResolver extended;\n"
            "    void run(final VerifiedMemberResolver r) {\n"
            '        extended.invoke("cubism.a", this);\n'
            '        r.readStaticField("cubism.b");\n'
            '        support.resolver().construct("cubism.c");\n'
            "    }\n"
            "}\n",
        )
        self._write_manifest({"dev.turboism.demo": 3})
        self.assertEqual(self.mod.check_string_alias_dispatch_ratchet(self.tempdir), [])

    def test_by_alias_dispatches_are_counted_across_all_six_methods_and_receivers(self):
        self._write(
            "runtime/src/main/java/dev/turboism/demo/ByAliasUser.java",
            "package dev.turboism.demo;\n"
            "class ByAliasUser {\n"
            "    void run(VerifiedMemberResolver resolver) {\n"
            '        handles.methodByAlias("cubism.m1").invoke(this);\n'
            '        bundle.fieldByAlias("cubism.f1").read(this);\n'
            '        sites.staticMethodByAlias("cubism.sm1").invokeStatic();\n'
            '        callSites(resolver).staticFieldByAlias("cubism.sf1").readStatic();\n'
            '        core.handles().animation().constructorByAlias("cubism.c1").construct();\n'
            '        resolver.classByAlias("cubism.cl1").isInstance(this);\n'
            '        // handles.methodByAlias("ignored.comment")\n'
            '        String lit = "handles.fieldByAlias(\\"ignored.literal\\")";\n'
            "    }\n"
            "}\n",
        )
        self._write(
            "runtime/src/main/java/dev/turboism/demo/EditorDynamicCallSiteTable.java",
            "package dev.turboism.demo;\n"
            "class EditorDynamicCallSiteTable {\n"
            "    Object methodByAlias(String alias) { return dynamic.methodByAlias(alias); }\n"
            "}\n",
        )
        self._write_manifest({"dev.turboism.demo": 5})
        errors = self.mod.check_string_alias_dispatch_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("observed=6, allowed=5", errors[0])
        self._write_manifest({"dev.turboism.demo": 6})
        self.assertEqual(self.mod.check_string_alias_dispatch_ratchet(self.tempdir), [])


class NoPerCallBundleConstructionGateTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-bundle-gate-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def test_factory_and_build_call_pass(self):
        self._write(
            self.mod.VERIFIED_CALL_SITE_BUNDLE_FACTORY_FILE,
            "package dev.turboism.mapping.verification;\n"
            "public final class VerifiedCallSiteBundle {\n"
            "    static VerifiedCallSiteBundle make(VerifiedMemberResolver r) {\n"
            "        return new VerifiedCallSiteBundle(r);\n"
            "    }\n"
            "}\n",
        )
        self._write(
            "runtime/src/main/java/dev/turboism/demo/Good.java",
            "package dev.turboism.demo;\n"
            "class Good {\n"
            "    // new VerifiedCallSiteBundle(r) in comment is ignored\n"
            '    String lit = "new VerifiedCallSiteBundle(r)";\n'
            "    Object ok(VerifiedMemberResolver r) { return VerifiedCallSiteBundle.build(r, b -> b); }\n"
            "}\n",
        )
        self.assertEqual(self.mod.check_no_per_call_bundle_construction(self.tempdir), [])

    def test_direct_and_fully_qualified_construction_fail(self):
        rel = "runtime/src/main/java/dev/turboism/demo/Bad.java"
        self._write(
            rel,
            "package dev.turboism.demo;\n"
            "class Bad {\n"
            "    void a(VerifiedMemberResolver r) {\n"
            "        try (var b = new VerifiedCallSiteBundle(r)) {}\n"
            "        try (var b2 = new dev.turboism.mapping.verification.VerifiedCallSiteBundle(r)) {}\n"
            "    }\n"
            "}\n",
        )
        errors = self.mod.check_no_per_call_bundle_construction(self.tempdir)
        self.assertEqual(len(errors), 2, errors)
        self.assertIn(f"{rel}:4", errors[0])
        self.assertIn(f"{rel}:5", errors[1])


class HandwrittenCallSitesRatchetTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-handwritten-ratchet-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_manifest(self, max_files: int, max_lines: int, files: dict[str, int]) -> None:
        self._write(
            self.mod.HANDWRITTEN_CALLSITES_RATCHET_PATH,
            json.dumps(
                {
                    "schemaVersion": 1,
                    "maxFileCount": max_files,
                    "maxTotalLines": max_lines,
                    "files": files,
                },
                indent=2,
            )
            + "\n",
        )

    def test_exact_line_count_passes(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 2, {rel: 2})
        self.assertEqual(self.mod.check_handwritten_callsites_ratchet(self.tempdir), [])

    def test_shrunk_single_file_line_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 2, {rel: 3})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("line count dropped below ratchet", errors[0])
        self.assertIn("observed=2, allowed=3", errors[0])

    def test_shrunk_total_line_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 5, {rel: 2})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("total lines dropped below ratchet", errors[0])
        self.assertIn("observed=2, maxTotalLines=5", errors[0])

    def test_callsite_table_file_is_enforced_by_ratchet(self):
        rel = "runtime/src/main/java/dev/turboism/demo/EditorDynamicCallSiteTable.java"
        self._write(rel, "package dev.turboism.demo;\nclass EditorDynamicCallSiteTable {}\n")
        self._write_manifest(0, 0, {})
        unregistered_errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any(
                "new handwritten *CallSites.java file is forbidden" in e and rel in e
                for e in unregistered_errors
            ),
            unregistered_errors,
        )

        self._write_manifest(1, 2, {rel: 2})
        self.assertEqual(self.mod.check_handwritten_callsites_ratchet(self.tempdir), [])

        self._write(rel, "package dev.turboism.demo;\nclass EditorDynamicCallSiteTable {\n}\n")
        growth_errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("observed=3, allowed=2" in e and rel in e for e in growth_errors),
            growth_errors,
        )

    def test_new_unregistered_callsites_file_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/BrandNewCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass BrandNewCallSites {}\n")
        self._write_manifest(0, 0, {})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("new handwritten *CallSites.java file is forbidden" in e for e in errors), errors
        )

    def test_line_count_growth_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/GrowingCallSites.java"
        self._write(rel, "line1\nline2\nline3\nline4\n")
        self._write_manifest(1, 4, {rel: 3})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("observed=4, allowed=3", errors[0])

    def test_deleted_file_requires_tightening_manifest(self):
        rel = "runtime/src/main/java/dev/turboism/demo/MigratedCallSites.java"
        self._write_manifest(1, 10, {rel: 10})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("stale handwritten *CallSites.java ratchet entry" in e for e in errors), errors
        )
        self.assertTrue(any("file count dropped below ratchet" in e for e in errors), errors)


class DeadAliasConstantsGateTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-dead-alias-"))
        self.addCleanup(lambda: __import__("shutil").rmtree(self.tempdir, ignore_errors=True))

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_rule(self, files: list[str]) -> None:
        body = "id: no-string-alias-dispatch-in-migrated-adapters\nfiles:\n" + "".join(
            f"  - {rel}\n" for rel in files
        )
        self._write(self.mod.MIGRATED_ADAPTERS_RULE_PATH, body)

    def test_referenced_constants_pass_and_dead_alias_or_host_symbol_fail(self):
        live = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Live.java"
        dead = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Dead.java"
        atlas_live = f"{self.mod.OPTIMIZATION_ATLAS_JAVA_ROOT}/LiveAtlas.java"
        atlas_dead = f"{self.mod.OPTIMIZATION_ATLAS_JAVA_ROOT}/DeadAtlas.java"
        self._write_rule([live])
        self._write(
            live,
            "class Live {\n"
            '    private static final String ALIAS_LIVE = "cubism.editor-model.live";\n'
            "    private static final String CONTRACT_LIVE = SampleSelectorContract.LIVE_ALIAS;\n"
            '    private static final String UNRELATED_UNUSED = "not-a-cubism-alias";\n'
            "    String use() { return ALIAS_LIVE + CONTRACT_LIVE; }\n"
            "}\n",
        )
        self._write(
            atlas_live,
            "class LiveAtlas {\n"
            '    private static final String METHOD_LIVE = hostSymbol("model.live");\n'
            "    String use() { return METHOD_LIVE; }\n"
            "}\n",
        )
        self.assertEqual(self.mod.check_dead_alias_constants(self.tempdir), [])

        self._write_rule([live, dead])
        self._write(
            dead,
            "class Dead {\n"
            '    private static final String ALIAS_DEAD = "cubism.editor-model.dead";\n'
            "    private static final String CONTRACT_DEAD =\n"
            "            EditorMocExportSelectorContract.HIT_AREAS_OBJECT_ID_ALIAS;\n"
            "    // ALIAS_DEAD in comment\n"
            '    String lit = "CONTRACT_DEAD";\n'
            "}\n",
        )
        self._write(
            atlas_dead,
            'class DeadAtlas { private static final String METHOD_DEAD = hostSymbol("a.b"); }\n',
        )
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 3, errors)
        self.assertTrue(any("ALIAS_DEAD" in e and f"{dead}:2" in e for e in errors), errors)
        self.assertTrue(any("CONTRACT_DEAD" in e and f"{dead}:3" in e for e in errors), errors)
        self.assertTrue(any("METHOD_DEAD" in e and f"{atlas_dead}:1" in e for e in errors), errors)

    def test_call_site_scope_runtime_files_and_object_context_menu_prefix(self):
        other = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Other.java"
        scoped = "runtime/src/main/java/dev/turboism/ui/context/ScopedMenuAccess.java"
        unscoped = "runtime/src/main/java/dev/turboism/adapter/cubism/warpalt/UnscopedBridge.java"
        self._write_rule([other])
        self._write(other, "class Other {}\n")
        self._write(
            scoped,
            "class ScopedMenuAccess {\n"
            "    private static final CallSiteScope<GeneratedMenuCallSites> SCOPE = null;\n"
            '    private static final String LIVE_MENU = "object-context-menu.menu-item.create";\n'
            "    String use() { return LIVE_MENU; }\n"
            "}\n",
        )
        self._write(
            unscoped,
            "class UnscopedBridge {\n"
            '    private static final String UNSCOPED_DEAD = hostSymbol("bridge.dead");\n'
            "}\n",
        )
        self.assertEqual(self.mod.check_dead_alias_constants(self.tempdir), [])

        self._write(
            scoped,
            "class ScopedMenuAccess {\n"
            "    private static final CallSiteScope<GeneratedMenuCallSites> SCOPE = null;\n"
            '    private static final String LIVE_MENU = "object-context-menu.menu-item.create";\n'
            '    private static final String DEAD_MENU = "object-context-menu.menu.append";\n'
            '    private static final String DEAD_CUBISM = "cubism.ui-top-menu.menu.create";\n'
            "    String use() { return LIVE_MENU; }\n"
            "}\n",
        )
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 2, errors)
        self.assertTrue(any("DEAD_MENU" in e and f"{scoped}:4" in e for e in errors), errors)
        self.assertTrue(any("DEAD_CUBISM" in e and f"{scoped}:5" in e for e in errors), errors)

    def test_missing_migrated_adapters_rule_fails_closed(self):
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("missing migrated-adapters ast-grep rule", errors[0])


if __name__ == "__main__":
    unittest.main(verbosity=2)
