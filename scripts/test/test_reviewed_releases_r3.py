#!/usr/bin/env python3
"""Fail-closed fixtures for the literal version-set registry gate."""
from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path
from scripts.test.reviewed_releases_fixture import table


ROOT = Path(__file__).resolve().parents[2]
from scripts import check_reviewed_releases as gate

def result(args):
    return int(bool(gate.r3_check(Path(args[0]))))

REVIEWED_HOST_ARTIFACTS = table(['5.2.03', '5.3.02', '5.3.03', '5.3.04'])

REGISTERED_CONTRACT = """
package dev.turboism.demo;
import java.util.Set;
final class Contract {
    static final Set<String> SUPPORTED = Set.of(
            "5.2.03", "5.3.02", "5.3.03", "5.3.04");
}
"""

UNREGISTERED_CONTRACT = """
package dev.turboism.demo;
import java.util.Set;
final class OtherContract {
    static final Set<String> SUPPORTED = Set.of("5.3.02", "5.3.03", "5.3.04");
}
"""

RESIDUAL_FILE = """
package dev.turboism.demo;
final class Dispatch {
    static String slice(String version) {
        return switch (version) {
            case "5.3.02", "5.3.03" -> "new";
            default -> "old";
        };
    }
}
"""

CONTRACT_REL = "runtime/src/main/java/dev/turboism/demo/Contract.java"
OTHER_REL = "runtime/src/main/java/dev/turboism/demo/OtherContract.java"
DISPATCH_REL = "runtime/src/main/java/dev/turboism/demo/Dispatch.java"

ALL = ["5.2.03", "5.3.02", "5.3.03", "5.3.04"]
DISPATCH_SET = ["5.3.02", "5.3.03"]
NEWER = ["5.3.02", "5.3.03", "5.3.04"]


def _write(root: Path, rel: str, content: str) -> None:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def _entry(
    kind: str,
    path: str,
    versions: list[str],
    *,
    basis: str = "verification-derived",
    reason: str = "derived from review data",
    **extra: object,
) -> dict:
    return {
        "kind": kind,
        "path": path,
        "versions": versions,
        "basis": basis,
        "evidence": reason if basis else "",
        **extra,
    }


def _registry(root: Path, sites: list[dict]) -> None:
    _write(
        root,
        gate.r3_LITERAL_EXCEPTIONS.as_posix(),
        json.dumps(
            {"format": gate.r3_LITERAL_EXCEPTIONS_FORMAT, "sites": sites}
        ),
    )


class RegistryGateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        _write(
            self.root,
            gate.r2_REVIEWED_HOST_ARTIFACTS.as_posix(),
            REVIEWED_HOST_ARTIFACTS,
        )
        _write(self.root, CONTRACT_REL, REGISTERED_CONTRACT)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_value_table_exception_cannot_admit_bare_version_set(self) -> None:
        _registry(self.root, [{"path": CONTRACT_REL, "evidence": "exact artifact value table"}])
        self.assertEqual(1, result([str(self.root)]))

    def test_unregistered_collection_fails(self) -> None:
        _registry(self.root, [])
        self.assertEqual(1, result([str(self.root)]))

    def test_registered_collection_passes(self) -> None:
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        self.assertEqual(0, result([str(self.root)]))

    def test_new_literal_in_another_file_fails(self) -> None:
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        _write(self.root, OTHER_REL, UNREGISTERED_CONTRACT)
        self.assertEqual(1, result([str(self.root)]))

    def test_unregistered_residual_file_set_fails(self) -> None:
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        _write(self.root, DISPATCH_REL, RESIDUAL_FILE)
        self.assertEqual(1, result([str(self.root)]))

    def test_registered_residual_file_set_passes(self) -> None:
        _registry(
            self.root,
            [
                _entry("collection", CONTRACT_REL, ALL),
                _entry("file", DISPATCH_REL, DISPATCH_SET),
            ],
        )
        _write(self.root, DISPATCH_REL, RESIDUAL_FILE)
        self.assertEqual(0, result([str(self.root)]))

    def test_count_mismatch_fails(self) -> None:
        _write(
            self.root,
            CONTRACT_REL,
            REGISTERED_CONTRACT
            + """
            final class Contract2 {
                static final java.util.Set<String> AGAIN = java.util.Set.of(
                        "5.2.03", "5.3.02", "5.3.03", "5.3.04");
            }
            """,
        )
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        self.assertEqual(1, result([str(self.root)]))
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL, count=2)],
        )
        self.assertEqual(0, result([str(self.root)]))

    def test_stale_registry_entry_fails(self) -> None:
        _registry(
            self.root,
            [
                _entry("collection", CONTRACT_REL, ALL),
                _entry("collection", OTHER_REL, NEWER),
            ],
        )
        self.assertEqual(1, result([str(self.root)]))

    def test_missing_basis_fails(self) -> None:
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL, basis="")],
        )
        self.assertEqual(1, result([str(self.root)]))

    def test_annotation_literal_is_not_a_site(self) -> None:
        _write(
            self.root,
            OTHER_REL,
            """
            package dev.turboism.demo;
            interface Api {
                @dev.turboism.sdk.CubismEditor({"5.3.02", "5.3.03"})
                void work();
            }
            """,
        )
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        self.assertEqual(0, result([str(self.root)]))

    def test_unregistered_wrapper_version_set_fails(self) -> None:
        wrapper_rel = "scripts/preview/run-demo-host-validation.sh"
        _write(
            self.root,
            wrapper_rel,
            '#!/usr/bin/env bash\ncase "$version" in 5203|5302) ;; esac\n',
        )
        _registry(
            self.root,
            [_entry("collection", CONTRACT_REL, ALL)],
        )
        self.assertEqual(1, result([str(self.root)]))
        _registry(
            self.root,
            [
                _entry("collection", CONTRACT_REL, ALL),
                _entry(
                    "file",
                    wrapper_rel,
                    ["5.2.03", "5.3.02"],
                    basis="evidence",
                    reason="documented bytecode boundary",
                ),
            ],
        )
        self.assertEqual(0, result([str(self.root)]))

    def test_cubism_5_constant_guard_rejects_runtime_and_bootstrap_but_exempts_reviewed_host_artifacts(self) -> None:
        from check_reviewed_releases import r3_check_version_branch_guard

        # Generated ReviewedHostArtifacts.java is exempt.
        _write(
            self.root,
            "runtime/src/main/java/dev/turboism/mapping/verification/ReviewedHostArtifacts.java",
            "package dev.turboism.mapping.verification;\npublic final class ReviewedHostArtifacts {\n"
            "    public static final String CUBISM_5_3_03 = \"x\";\n}\n",
        )
        self.assertEqual([], r3_check_version_branch_guard(self.root))

        # Comments mentioning CUBISM_5_* are ignored.
        _write(
            self.root,
            "runtime/src/main/java/dev/turboism/demo/CommentOnly.java",
            "package dev.turboism.demo;\n// Formerly compared CUBISM_5_3_03\nfinal class CommentOnly {}\n",
        )
        self.assertEqual([], r3_check_version_branch_guard(self.root))

        # Hand-written runtime and bootstrap references to CUBISM_5_* must fail.
        _write(
            self.root,
            "runtime/src/main/java/dev/turboism/demo/BadRuntime.java",
            "package dev.turboism.demo;\nfinal class BadRuntime {\n"
            "    static final boolean X = ReviewedHostArtifacts.CUBISM_5_3_03_JOGL.equals(null);\n}\n",
        )
        _write(
            self.root,
            "bootstrap/src/main/java/dev/turboism/bootstrap/BadBootstrap.java",
            "package dev.turboism.bootstrap;\nfinal class BadBootstrap {\n"
            "    static final String CUBISM_5_2_REQUIRED_ALIASES = \"bad\";\n}\n",
        )
        violations = r3_check_version_branch_guard(self.root)
        self.assertEqual(2, len(violations), violations)
        self.assertTrue(any("BadRuntime.java" in v and "CUBISM_5_3_03_JOGL" in v for v in violations))
        self.assertTrue(any("BadBootstrap.java" in v and "CUBISM_5_2_REQUIRED_ALIASES" in v for v in violations))

    def test_host_mapping_inventory_rejects_broken_paths_and_stale_candidates(self) -> None:
        from check_reviewed_releases import r3_check_host_mapping_inventory

        _write(
            self.root,
            "runtime/src/main/java/dev/turboism/adapter/cubism/DemoProfile.java",
            "package dev.turboism.adapter.cubism;\nfinal class DemoProfile {\n"
            "    Object t = TargetClassTable.load(\"demo\");\n}\n",
        )
        _write(
            self.root,
            "compatibility/cubism/host-mapping-inventory.md",
            "| Owner | Source | Classification |\n"
            "| --- | --- | --- |\n"
            "| `bootstrap:MovedProfile` | x | Candidate |\n"
            "| `adapter/cubism/DemoProfile` | x | Candidate |\n",
        )
        violations = r3_check_host_mapping_inventory(self.root)
        self.assertEqual(2, len(violations), violations)
        self.assertTrue(any("broken inventory path" in v and "bootstrap:MovedProfile" in v for v in violations))
        self.assertTrue(any("stale 'Candidate'" in v and "DemoProfile" in v for v in violations))

        # Fixing path and classification makes the guard pass.
        _write(
            self.root,
            "compatibility/cubism/host-mapping-inventory.md",
            "| Owner | Source | Classification |\n"
            "| --- | --- | --- |\n"
            "| `adapter/cubism/DemoProfile` | TargetClassTable | **Migrated (TargetClassTable)** |\n",
        )
        self.assertEqual([], r3_check_host_mapping_inventory(self.root))


if __name__ == "__main__":
    unittest.main()
