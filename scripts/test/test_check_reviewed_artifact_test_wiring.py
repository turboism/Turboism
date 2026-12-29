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


if __name__ == "__main__":
    unittest.main()
