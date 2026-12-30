#!/usr/bin/env python3
"""Unit tests for scripts/check_reviewed_artifact_test_wiring.py."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from scripts import check_reviewed_artifact_test_wiring as audit  # noqa: E402


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def _seed_minimal_repo(root: Path) -> None:
    gradle_block = """
tasks.register<Test>("reviewedCubismArtifactTest") {
    useJUnitPlatform {
        includeTags("reviewed-21jar")
    }
    filter {
        isFailOnNoMatchingTests = true
    }
}
"""
    _write(root / "runtime/build.gradle.kts", gradle_block)
    _write(root / "bootstrap/build.gradle.kts", gradle_block)
    _write(
        root / "compatibility/cubism/hook-contributor-21jar-baseline.json",
        json.dumps({"schemaVersion": 1, "uncoveredHookContributors": []}),
    )
    _write(
        root
        / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/SampleHookContributor.java",
        """
package dev.turboism.bootstrap.contributor;
public final class SampleHookContributor implements HookContributor {}
""",
    )
    _write(
        root / "bootstrap/src/test/java/dev/turboism/bootstrap/SampleHookContributorTest.java",
        """
package dev.turboism.bootstrap;
import org.junit.jupiter.api.Assumptions;
@ReviewedCubismArtifactTest
final class SampleHookContributorTest {
    void test() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new SampleHookContributor();
    }
}
""",
    )
    _write(
        root / "runtime/src/test/java/dev/turboism/adapter/cubism/AppLibOnlyTest.java",
        """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
@HostAppLibArtifactTest(reason = "Requires full Cubism app/lib directory")
final class AppLibOnlyTest {
    void test() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("app/lib")));
    }
}
""",
    )


class CheckReviewedArtifactTestWiringTest(unittest.TestCase):
    def test_real_repository_passes(self) -> None:
        violations = audit.run_audit(REPO_ROOT)
        self.assertEqual([], violations, f"Unexpected violations in repo: {violations}")

    def test_minimal_valid_repo_passes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            self.assertEqual([], audit.run_audit(root))

    def test_unclassified_cubism_assumption_test_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "runtime/src/test/java/dev/turboism/adapter/cubism/UnclassifiedArtifactTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
final class UnclassifiedArtifactTest {
    void test() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("UnclassifiedArtifactTest.java" in v for v in violations),
                f"Expected violation naming UnclassifiedArtifactTest.java, got: {violations}",
            )

    def test_blank_host_app_lib_reason_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root / "runtime/src/test/java/dev/turboism/adapter/cubism/BlankReasonTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
@HostAppLibArtifactTest(reason = "   ")
final class BlankReasonTest {
    void test() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("BlankReasonTest.java" in v and "non-blank reason" in v for v in violations),
                f"Expected blank reason violation, got: {violations}",
            )

    def test_manual_include_tests_matching_regression_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root / "runtime/build.gradle.kts",
                """
tasks.register<Test>("reviewedCubismArtifactTest") {
    useJUnitPlatform {
        includeTags("reviewed-21jar")
    }
    filter {
        includeTestsMatching("dev.turboism.FooTest")
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("includeTestsMatching" in v for v in violations),
                f"Expected includeTestsMatching violation, got: {violations}",
            )

    def test_new_uncovered_hook_contributor_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/NewUncoveredHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class NewUncoveredHookContributor implements HookContributor {}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("NewUncoveredHookContributor" in v for v in violations),
                f"Expected uncovered HookContributor violation, got: {violations}",
            )

    def test_stale_baseline_entry_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root / "compatibility/cubism/hook-contributor-21jar-baseline.json",
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "uncoveredHookContributors": ["SampleHookContributor"],
                    }
                ),
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("stale entry 'SampleHookContributor'" in v for v in violations),
                f"Expected stale baseline violation, got: {violations}",
            )

    def test_import_only_reference_does_not_count_as_coverage(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/ImportedOnlyHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class ImportedOnlyHookContributor implements HookContributor {}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/SampleHookContributorTest.java",
                """
package dev.turboism.bootstrap;
import dev.turboism.bootstrap.contributor.ImportedOnlyHookContributor;
import org.junit.jupiter.api.Assumptions;
@ReviewedCubismArtifactTest
final class SampleHookContributorTest {
    void test() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new SampleHookContributor();
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("ImportedOnlyHookContributor" in v for v in violations),
                f"Expected import-only contributor to be uncovered, got: {violations}",
            )

    def test_string_whitelist_and_comments_do_not_count_as_coverage(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/WhitelistHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class WhitelistHookContributor implements HookContributor {
    void install() { new WhitelistInstaller(); }
}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/SampleHookContributorTest.java",
                """
package dev.turboism.bootstrap;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
@ReviewedCubismArtifactTest
final class SampleHookContributorTest {
    private static final Set<String> APPROVED = Set.of(
        "runtime/src/main/java/dev/turboism/WhitelistInstaller.java",
        "WhitelistHookContributor"
    );
    // WhitelistHookContributor WhitelistInstaller
    /* WhitelistHookContributor */
    void test() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new SampleHookContributor();
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("WhitelistHookContributor" in v for v in violations),
                f"Expected string/comment-only contributor to be uncovered, got: {violations}",
            )

    def test_non_21jar_method_in_same_file_does_not_count_as_coverage(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/SiblingOnlyHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class SiblingOnlyHookContributor implements HookContributor {}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/SampleHookContributorTest.java",
                """
package dev.turboism.bootstrap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
final class SampleHookContributorTest {
    @Test
    void unitOnlyTest() {
        new SiblingOnlyHookContributor();
    }

    @Test
    @ReviewedCubismArtifactTest
    void real21JarTest() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new SampleHookContributor();
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("SiblingOnlyHookContributor" in v for v in violations),
                f"Expected non-21-JAR sibling method reference to be uncovered, got: {violations}",
            )

    def test_bare_transformer_and_shared_installer_tokens_do_not_count_as_coverage(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/GenericBaseHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class GenericBaseHookContributor extends AbstractAccelerationHookContributor {
    void install() {
        PremainTransformerInstaller.install();
        StartupSuppressionInstaller.install();
        Transformer t = null;
    }
}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/SampleHookContributorTest.java",
                """
package dev.turboism.bootstrap;
import org.junit.jupiter.api.Assumptions;
@ReviewedCubismArtifactTest
final class SampleHookContributorTest {
    void test() {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new SampleHookContributor();
        PremainTransformerInstaller.install();
        StartupSuppressionInstaller.install();
        AbstractAccelerationHookContributor base = null;
        Transformer t = null;
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("GenericBaseHookContributor" in v for v in violations),
                f"Expected generic base/Transformer tokens not to satisfy coverage, got: {violations}",
            )

    def test_repacked_host_hook_admission_test_is_excluded_from_coverage(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/MeshMirrorHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class MeshMirrorHookContributor implements HookContributor {}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/RepackedHostHookAdmissionTest.java",
                """
package dev.turboism.bootstrap;
import org.junit.jupiter.api.Assumptions;
@ReviewedCubismArtifactTest
final class RepackedHostHookAdmissionTest {
    void test() {
        Assumptions.assumeTrue(System.getProperty("turboism.test.cubismEditorJar") != null);
        MeshMirrorHookContributor.resolveProfile();
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any("MeshMirrorHookContributor" in v for v in violations),
                f"Expected RepackedHostHookAdmissionTest not to count as 21-JAR coverage, got: {violations}",
            )

    def test_parameterized_reviewed_test_with_array_annotation_extracts_method_body(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "bootstrap/src/main/java/dev/turboism/bootstrap/contributor/ParamHookContributor.java",
                """
package dev.turboism.bootstrap.contributor;
public final class ParamHookContributor implements HookContributor {}
""",
            )
            _write(
                root
                / "bootstrap/src/test/java/dev/turboism/bootstrap/ParamHookContributorTest.java",
                """
package dev.turboism.bootstrap;
import org.junit.jupiter.api.Assumptions;
final class ParamHookContributorTest {
    @ReviewedCubismArtifactTest
    @ValueSource(strings = {"5.0.00", "5.3.05"})
    void verifiesAcrossVersions(final String version) {
        Assumptions.assumeTrue(java.nio.file.Files.isDirectory(java.nio.file.Path.of("cubism-host-artifacts")));
        new ParamHookContributor();
    }
}
""",
            )
            self.assertEqual([], audit.run_audit(root))

    def test_class_level_host_app_lib_combined_with_reviewed_method_fails_and_summary_classifies(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root / "runtime/src/test/java/dev/turboism/adapter/cubism/MixedValidTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
final class MixedValidTest {
    @Test
    @ReviewedCubismArtifactTest
    void staticCheck() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }

    @Test
    @HostAppLibArtifactTest(reason = "Requires jdom from app/lib")
    void liveCheck() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            self.assertEqual([], audit.run_audit(root))
            summary = audit.summarize_test_classification(root)
            self.assertIn(
                "runtime/src/test/java/dev/turboism/adapter/cubism/MixedValidTest.java",
                summary["method_level_mixed"],
            )
            self.assertIn(
                "runtime/src/test/java/dev/turboism/adapter/cubism/AppLibOnlyTest.java",
                summary["class_level_host_app_lib"],
            )

            _write(
                root / "runtime/src/test/java/dev/turboism/adapter/cubism/ContradictoryTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
@HostAppLibArtifactTest(reason = "Should be method-level")
final class ContradictoryTest {
    @Test
    @ReviewedCubismArtifactTest
    void staticCheck() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any(
                    "ContradictoryTest.java" in v and "class-level @HostAppLibArtifactTest" in v
                    for v in violations
                ),
                f"Expected contradictory class-level @HostAppLibArtifactTest violation, got: {violations}",
            )

    def test_class_level_host_app_lib_trapping_pure_test_method_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root / "runtime/src/test/java/dev/turboism/adapter/cubism/TrappedPureTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
@HostAppLibArtifactTest(reason = "Requires host app/lib")
final class TrappedPureTest {
    @Test
    void pureMathTest() {
        int x = 1 + 1;
    }

    @Test
    void hostDependentTest() {
        requireHost();
    }

    private static void requireHost() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            violations = audit.run_audit(root)
            self.assertTrue(
                any(
                    "TrappedPureTest.java" in v
                    and "traps 1 pure @Test method(s)" in v
                    and "pureMathTest" in v
                    for v in violations
                ),
                f"Expected trapped pure test violation, got: {violations}",
            )

    def test_class_level_host_app_lib_with_lifecycle_or_transitive_assumptions_passes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _seed_minimal_repo(root)
            _write(
                root
                / "runtime/src/test/java/dev/turboism/adapter/cubism/LifecycleGuardedHostTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
@HostAppLibArtifactTest(reason = "Requires host app/lib")
final class LifecycleGuardedHostTest {
    @BeforeAll
    static void checkHost() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }

    @Test
    void usesHostViaBeforeAll() {
        int x = 1 + 1;
    }
}
""",
            )
            _write(
                root
                / "runtime/src/test/java/dev/turboism/adapter/cubism/AllTransitiveHostTest.java",
                """
package dev.turboism.adapter.cubism;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
@HostAppLibArtifactTest(reason = "Requires host app/lib")
final class AllTransitiveHostTest {
    @Test
    void hostTestOne() {
        helper();
    }

    private static void helper() {
        Assumptions.assumeTrue(System.getenv("TURBOISM_CUBISM_REF_ROOT") != null);
    }
}
""",
            )
            self.assertEqual([], audit.run_audit(root))


if __name__ == "__main__":
    unittest.main()
