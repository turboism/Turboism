#!/usr/bin/env python3
"""Fail-closed fixtures for patch-line version-set monotonicity."""

from __future__ import annotations

import json
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path
from scripts.test.reviewed_releases_fixture import table


ROOT = Path(__file__).resolve().parents[2]
from scripts import check_reviewed_releases as gate

VERSIONS = ("5.2.03", "5.3.02", "5.3.03", "5.3.04")

REVIEWED_HOST_ARTIFACTS = table(["5.2.03", "5.3.02", "5.3.03", "5.3.04"])

JAVA_CONTRACT = """
final class Contract {
    static final java.util.Set<String> SUPPORTED = java.util.Set.of(
            "5.2.03", "5.3.02", "5.3.03", "5.3.04");
}
"""

JAVA_HOST_TASKS = {
    "format": "turboism.host-validation.tasks",
    "tasks": {
        "alpha": {"command": "a.sh", "versions": ["5203", "5302", "5303", "5304"]},
    },
}


def verification_record(version: str, aliases: list[str]) -> str:
    return json.dumps(
        {
            "capabilityIds": ["cubism.demo.read"],
            "selectors": [{"alias": alias, "kind": "method"} for alias in aliases],
        }
    )


def write_tree(root: Path) -> None:
    def put(relative: str, text: str) -> None:
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    put(gate.r2_REVIEWED_HOST_ARTIFACTS.as_posix(), REVIEWED_HOST_ARTIFACTS)
    for version in VERSIONS:
        put(
            (gate.r2_VERIFICATION_DIR / f"cubism-{version}-demo.json").as_posix(),
            verification_record(version, ["cubism.demo.alpha", "cubism.demo.beta"]),
        )
    put(
        (gate.r2_TARGET_CLASSES_DIR / "demo.json").as_posix(),
        json.dumps({version: {} for version in VERSIONS}),
    )
    put(gate.r2_HOST_VALIDATION_TASKS.as_posix(), json.dumps(JAVA_HOST_TASKS))
    put("runtime/src/main/java/dev/turboism/demo/Contract.java", JAVA_CONTRACT)


def live(root: Path) -> list[gate.r2_Finding]:
    _, findings = gate.r2_check(root)
    return findings


def write_exceptions(root: Path, entries: list[dict]) -> None:
    path = root / gate.r2_EXCEPTIONS_FILE
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"exceptions": entries}), encoding="utf-8")


def exception(**overrides) -> dict:
    entry = {
        "kind": "java-set",
        "path": "runtime/src/main/java/dev/turboism/demo/Contract.java",
        "site": "5.2.03,5.3.02,5.3.03",
        "missing": ["5.3.04"],
        "reason": "test fixture",
        "pending": "gap-demo",
    }
    entry.update(overrides)
    return entry


class VersionMonotonicityTest(unittest.TestCase):
    def setUp(self):
        original = gate.render_records

        def records(root):
            if root == ROOT:
                return original(root)
            return {
                path.name: path.read_bytes()
                for path in (root / gate.r2_VERIFICATION_DIR).glob("*.json")
            }

        self.patch = patch.object(gate, "render_records", side_effect=records)
        self.patch.start()
        self.addCleanup(self.patch.stop)

    def test_live_tree_passes(self):
        suppressed, findings = gate.r2_check(ROOT)
        self.assertEqual([], findings, [f.message() for f in findings])
        self.assertTrue(suppressed)

    def test_consistent_fixture_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            self.assertEqual([], live(root))

    def test_collection_literal_hole_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(JAVA_CONTRACT.replace(', "5.3.04"', ""))
            findings = live(root)
            self.assertTrue(
                any(f.kind == "java-set" and f.missing == ("5.3.04",) for f in findings),
                [f.message() for f in findings],
            )

    def test_exception_suppresses_matching_finding(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(JAVA_CONTRACT.replace(', "5.3.04"', ""))
            write_exceptions(root, [exception()])
            suppressed, findings = gate.r2_check(root)
            self.assertEqual([], findings)
            self.assertEqual(1, len(suppressed))

    def test_exception_missing_coverage_still_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(JAVA_CONTRACT.replace(', "5.3.03", "5.3.04"', ""))
            write_exceptions(root, [exception(missing=["5.3.04"])])
            _, findings = gate.r2_check(root)
            self.assertTrue(
                any("5.3.03" in f.missing for f in findings),
                [f.message() for f in findings],
            )

    def test_stale_exception_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            write_exceptions(root, [exception()])
            findings = live(root)
            self.assertTrue(
                any(f.kind == "stale-exception" for f in findings),
                [f.message() for f in findings],
            )

    def test_exception_without_pending_or_evidence_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            entry = exception()
            del entry["pending"]
            write_exceptions(root, [entry])
            self.assertTrue(live(root))

    def test_exception_with_blank_pending_or_evidence_fails(self):
        for key in ("pending", "evidence"):
            with self.subTest(key=key), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                write_tree(root)
                entry = exception()
                del entry["pending"]
                entry[key] = "   "
                write_exceptions(root, [entry])
                self.assertTrue(live(root))

    def test_verification_record_evidence_must_cite_a_checkable_source(self):
        cases = {
            "prose only": ("not in the observation pack", False),
            "missing file": ("see docs/nowhere.md", False),
            "bare command": (
                "javap -p -cp Live2D_Cubism.jar com.live2d.cubism.doc.model.parts.CPart",
                False,
            ),
            "self reference": ("see " + gate.r2_EXCEPTIONS_FILE.as_posix(), False),
            "existing evidence": ("see evidence.md", True),
        }
        for name, (evidence, expected) in cases.items():
            with self.subTest(name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                write_tree(root)
                (root / "evidence.md").write_text("classfile inspection output", encoding="utf-8")
                entry = exception(kind="verification-record", evidence=evidence)
                del entry["pending"]
                write_exceptions(root, [entry])
                _, problems = gate.r2_load_exceptions(root)
                self.assertEqual(not problems, expected, problems)

    def test_annotation_value_hole_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(
                'class A {\n    @dev.turboism.sdk.CubismEditor({"5.3.02", "5.3.04"})\n'
                "    void m() {}\n}\n"
            )
            findings = live(root)
            self.assertTrue(
                any(f.kind == "java-annotation" and f.missing == ("5.3.03",) for f in findings),
                [f.message() for f in findings],
            )

    def test_annotation_range_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(
                'class A {\n    @dev.turboism.sdk.CubismEditor(from = "5.3.02", to = "5.3.99")\n'
                "    void m() {}\n}\n"
            )
            self.assertEqual([], live(root))

    def test_stray_version_tokens_fold_into_file_set(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text(
                "class A {\n"
                '    static final String A = "5.3.02";\n'
                "    boolean f(String v) {\n"
                "        return ReviewedHostArtifacts.CUBISM_5_3_03_VERSION.equals(v);\n"
                "    }\n}\n"
            )
            findings = live(root)
            self.assertTrue(
                any(f.kind == "java-file" and f.missing == ("5.3.04",) for f in findings),
                [f.message() for f in findings],
            )

    def test_line_max_version_pin_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / "runtime/src/main/java/dev/turboism/demo/Contract.java"
            path.write_text('class A { static final String V = "5.3.04"; }\n')
            self.assertEqual([], live(root))

    def test_verification_record_alias_regression_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_VERIFICATION_DIR / "cubism-5.3.03-demo.json"
            path.write_text(verification_record("5.3.03", ["cubism.demo.alpha"]))
            findings = live(root)
            self.assertTrue(
                any(
                    f.kind == "verification-record"
                    and "aliases" in f.site
                    and "cubism.demo.beta" in f.missing
                    for f in findings
                ),
                [f.message() for f in findings],
            )

    def test_verification_record_added_alias_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            for version in ("5.3.03", "5.3.04"):
                path = root / gate.r2_VERIFICATION_DIR / f"cubism-{version}-demo.json"
                path.write_text(
                    verification_record(
                        version,
                        ["cubism.demo.alpha", "cubism.demo.beta", "cubism.demo.new"],
                    )
                )
            self.assertEqual([], live(root))

    def test_class_pin_hole_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_TARGET_CLASSES_DIR / "demo.json"
            document = json.loads(path.read_text())
            del document["5.3.03"]
            path.write_text(json.dumps(document))
            findings = live(root)
            self.assertTrue(
                any(f.kind == "class-pins" and f.missing == ("5.3.03",) for f in findings),
                [f.message() for f in findings],
            )

    def test_legacy_class_pins_exception_suppresses_target_classes_finding(self):
        """A persisted exception keeps kind 'class-pins' while its path follows the rename."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_TARGET_CLASSES_DIR / "demo.json"
            document = json.loads(path.read_text())
            del document["5.3.03"]
            path.write_text(json.dumps(document))
            write_exceptions(
                root,
                [
                    exception(
                        kind="class-pins",
                        path=f"{gate.r2_TARGET_CLASSES_DIR.as_posix()}/demo.json",
                        site="demo.json",
                        missing=["5.3.03"],
                    )
                ],
            )
            suppressed, findings = gate.r2_check(root)
            self.assertEqual([], findings)
            self.assertEqual(1, len(suppressed))

    def test_class_pin_dropped_lower_patch_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_TARGET_CLASSES_DIR / "demo.json"
            document = json.loads(path.read_text())
            del document["5.2.03"], document["5.3.02"], document["5.3.03"]
            path.write_text(json.dumps(document))
            self.assertEqual([], live(root))

    def test_compact_class_pin_table_has_no_patch_hole(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_TARGET_CLASSES_DIR / "demo.json"
            path.write_text(json.dumps({"default": ["com/example/A"]}))
            self.assertEqual([], live(root))

    def test_compact_class_pin_invalid_override_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_TARGET_CLASSES_DIR / "demo.json"
            path.write_text(
                json.dumps(
                    {"default": ["com/example/A"], "overrides": {"5.4.01": ["com/example/B"]}}
                )
            )
            problems = live(root)
            self.assertTrue(
                any("target-classes" in f.message() for f in problems),
                [f.message() for f in problems],
            )

    def test_host_validation_task_hole_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_HOST_VALIDATION_TASKS
            document = json.loads(path.read_text())
            document["tasks"]["alpha"]["versions"] = ["5302", "5303"]
            path.write_text(json.dumps(document))
            findings = live(root)
            self.assertTrue(
                any(
                    f.kind == "host-validation-task"
                    and f.site == "alpha"
                    and f.missing == ("5.3.04",)
                    for f in findings
                ),
                [f.message() for f in findings],
            )

    def test_mcp_coverage_hole_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            path = root / gate.r2_MCP_SDK_COVERAGE
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(
                json.dumps(
                    {
                        "entries": [
                            {
                                "sdkMethod": "demo.Op#m()V",
                                "supportedVersions": ["5.3.02", "5.3.03"],
                            }
                        ]
                    }
                )
            )
            findings = live(root)
            self.assertTrue(
                any(f.kind == "mcp-coverage" for f in findings),
                [f.message() for f in findings],
            )

    def test_missing_reviewed_artifacts_fails_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            (root / gate.r2_REVIEWED_HOST_ARTIFACTS).unlink()
            with self.assertRaises(gate.r2_MonotonicityError):
                gate.r2_check(root)

    def test_version_branch_guard_rejects_prefix_check_and_new_range_branch(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            prefix_file = root / "runtime/src/main/java/dev/turboism/PrefixLeak.java"
            prefix_file.parent.mkdir(parents=True, exist_ok=True)
            prefix_file.write_text(
                'class PrefixLeak { boolean f(String v) { return v.startsWith("5.3."); } }\n'
            )
            range_file = root / "runtime/src/main/java/dev/turboism/RangeLeak.java"
            range_file.write_text(
                'class RangeLeak { Object f() { return ReviewedVersions.between("5.0.00", "5.2.03"); } }\n'
            )
            violations = gate.r3_check_version_branch_guard(root)
            self.assertTrue(
                any("PrefixLeak.java" in v and "startsWith" in v for v in violations),
                violations,
            )
            self.assertTrue(
                any("RangeLeak.java" in v and "between/line" in v for v in violations),
                violations,
            )

    def test_version_branch_guard_rejects_named_prefix_literal(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            leak_file = root / "runtime/src/main/java/dev/turboism/ConstantPrefixLeak.java"
            leak_file.parent.mkdir(parents=True, exist_ok=True)
            leak_file.write_text(
                "class ConstantPrefixLeak {\n"
                '    private static final String PREFIX = "5.3.";\n'
                "    boolean f(String v) { return v.startsWith(PREFIX); }\n"
                "}\n"
            )
            exact_file = root / "runtime/src/main/java/dev/turboism/ExactVersion.java"
            exact_file.write_text('class ExactVersion { String f() { return "5.3.02"; } }\n')
            violations = gate.r3_check_version_branch_guard(root)
            self.assertTrue(
                any("ConstantPrefixLeak.java" in v and "prefix literal" in v for v in violations),
                violations,
            )
            self.assertFalse(
                any("ExactVersion.java" in v for v in violations),
                violations,
            )

    def test_r2_scans_nested_shared_plugin_sources_and_excludes_tests(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_tree(root)
            clean_shared = (
                root / "plugins/shared/settings-binding/src/main/java/dev/turboism/CleanShared.java"
            )
            clean_shared.parent.mkdir(parents=True, exist_ok=True)
            clean_shared.write_text(JAVA_CONTRACT, encoding="utf-8")
            test_shared = (
                root
                / "plugins/shared/settings-binding/src/test/java/dev/turboism/SharedHoleTest.java"
            )
            test_shared.parent.mkdir(parents=True, exist_ok=True)
            test_shared.write_text(
                'final class SharedHoleTest { static final java.util.Set<String> S = java.util.Set.of("5.2.03", "5.3.02", "5.3.03"); }\n',
                encoding="utf-8",
            )
            self.assertEqual([], live(root))

            bad_shared = (
                root / "plugins/shared/declarative-mesh/src/main/java/dev/turboism/SharedHole.java"
            )
            bad_shared.parent.mkdir(parents=True, exist_ok=True)
            bad_shared.write_text(
                'final class SharedHole { static final java.util.Set<String> S = java.util.Set.of("5.2.03", "5.3.02", "5.3.03"); }\n',
                encoding="utf-8",
            )
            findings = live(root)
            self.assertTrue(
                any(
                    f.path
                    == "plugins/shared/declarative-mesh/src/main/java/dev/turboism/SharedHole.java"
                    and "5.3.04" in f.missing
                    for f in findings
                ),
                [f.message() for f in findings],
            )

    def test_version_branch_guard_scans_nested_shared_plugin_sources(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            clean_shared = root / "plugins/shared/psd/src/main/java/dev/turboism/CleanPsd.java"
            clean_shared.parent.mkdir(parents=True, exist_ok=True)
            clean_shared.write_text('class CleanPsd { String f() { return "5.3.02"; } }\n')
            test_shared = root / "plugins/shared/psd/src/test/java/dev/turboism/PsdTest.java"
            test_shared.parent.mkdir(parents=True, exist_ok=True)
            test_shared.write_text(
                'class PsdTest { boolean f(String v) { return v.startsWith("5."); } }\n'
            )
            self.assertEqual([], gate.r3_check_version_branch_guard(root))

            bad_shared = root / "plugins/shared/psd/src/main/java/dev/turboism/SharedPrefix.java"
            bad_shared.write_text(
                'class SharedPrefix { boolean f(String v) { return v.startsWith("5."); } }\n'
            )
            violations = gate.r3_check_version_branch_guard(root)
            self.assertTrue(
                any(
                    "plugins/shared/psd/src/main/java/dev/turboism/SharedPrefix.java" in v
                    and "startsWith" in v
                    for v in violations
                ),
                violations,
            )


if __name__ == "__main__":
    unittest.main(verbosity=2)
