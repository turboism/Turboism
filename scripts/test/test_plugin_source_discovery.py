#!/usr/bin/env python3
"""Unit and cross-gate consistency tests for unified plugin production source discovery."""

from __future__ import annotations

import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPTS_DIR = ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))
if str(SCRIPTS_DIR / "test") not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR / "test"))

from scripts import check_reviewed_releases as reviewed_releases
from scripts.test import check_code_quality
from scripts.test import check_suppress_warnings
from scripts.test import check_throwable_containment
from turboism_dev.plugin_sources import (
    iter_plugin_main_java_files,
    plugin_main_java_roots,
    plugin_main_roots,
)


def _write(root: Path, relative: str, content: str) -> Path:
    target = root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    return target


def _declared_shared_plugin_dirs(repo_root: Path) -> list[str]:
    settings = (repo_root / "settings.gradle.kts").read_text(encoding="utf-8")
    dirs = sorted(
        f"plugins/shared/{match.group(1)}"
        for match in re.finditer(r'"plugins:shared:([A-Za-z0-9_-]+)"', settings)
    )
    return dirs


class PluginSourceDiscoveryUnitTest(unittest.TestCase):
    def test_discovers_single_and_nested_plugin_production_roots_and_prunes_excluded(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _write(root, "plugins/alpha/src/main/java/dev/example/Alpha.java", "class Alpha {}\n")
            _write(
                root,
                "plugins/shared/declarative-mesh/src/main/java/dev/example/Mesh.java",
                "class Mesh {}\n",
            )
            _write(
                root,
                "plugins/category/nested-lib/src/main/java/dev/example/Nested.java",
                "class Nested {}\n",
            )
            _write(
                root,
                "plugins/resources-only/src/main/resources/meta.txt",
                "ok\n",
            )
            # Non-production / excluded trees must never be returned.
            _write(
                root,
                "plugins/alpha/src/test/java/dev/example/AlphaTest.java",
                "class AlphaTest {}\n",
            )
            _write(
                root,
                "plugins/shared/declarative-mesh/src/test/java/dev/example/MeshTest.java",
                "class MeshTest {}\n",
            )
            _write(
                root,
                "plugins/shared/declarative-mesh/build/generated/src/main/java/Gen.java",
                "class Gen {}\n",
            )
            _write(
                root,
                "plugins/shared/declarative-mesh/.gradle/cache/src/main/java/Cached.java",
                "class Cached {}\n",
            )
            _write(
                root,
                "plugins/turbo-mesh/prototypes/exp/src/main/java/Proto.java",
                "class Proto {}\n",
            )
            _write(
                root,
                "plugins/alpha/fixtures/fake/src/main/java/Fixture.java",
                "class Fixture {}\n",
            )
            _write(
                root,
                "plugins/alpha/src/main/resources/nested/src/main/java/ResourceFixture.java",
                "class ResourceFixture {}\n",
            )

            main_roots = [p.relative_to(root).as_posix() for p in plugin_main_roots(root)]
            self.assertEqual(
                main_roots,
                [
                    "plugins/alpha/src/main",
                    "plugins/category/nested-lib/src/main",
                    "plugins/resources-only/src/main",
                    "plugins/shared/declarative-mesh/src/main",
                ],
            )

            java_roots = [p.relative_to(root).as_posix() for p in plugin_main_java_roots(root)]
            self.assertEqual(
                java_roots,
                [
                    "plugins/alpha/src/main/java",
                    "plugins/category/nested-lib/src/main/java",
                    "plugins/shared/declarative-mesh/src/main/java",
                ],
            )

            java_files = [p.relative_to(root).as_posix() for p in iter_plugin_main_java_files(root)]
            self.assertEqual(
                java_files,
                [
                    "plugins/alpha/src/main/java/dev/example/Alpha.java",
                    "plugins/category/nested-lib/src/main/java/dev/example/Nested.java",
                    "plugins/shared/declarative-mesh/src/main/java/dev/example/Mesh.java",
                ],
            )

    def test_empty_or_missing_plugins_dir_returns_empty(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.assertEqual(plugin_main_roots(root), [])
            self.assertEqual(plugin_main_java_roots(root), [])
            self.assertEqual(list(iter_plugin_main_java_files(root)), [])


class DistributionProtocolContractShellTest(unittest.TestCase):
    def _seed_minimal_repo(self, root: Path) -> tuple[Path, Path, Path]:
        script = root / "scripts/test/test_distribution_protocol_contract.sh"
        script.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(ROOT / "scripts/test/test_distribution_protocol_contract.sh", script)

        _write(
            root,
            "runtime/src/main/java/dev/turboism/distribution/record/SampleRecord.java",
            "package dev.turboism.distribution.record;\nrecord SampleRecord(String id) {}\n",
        )
        _write(
            root,
            "runtime/src/test/java/dev/turboism/distribution/record/ProtocolFixtureMatrixTest.java",
            "class ProtocolFixtureMatrixTest {}\n",
        )
        _write(
            root,
            "runtime/src/test/resources/fixtures/schema/distribution-protocol-v1/diagnostic-mapping.tsv",
            "code\tmessage\n",
        )
        for index in range(1, 4):
            _write(
                root,
                f"runtime/src/test/resources/fixtures/schema/distribution-protocol-v1/valid/v{index}.json",
                "{}\n",
            )
            _write(
                root,
                f"runtime/src/test/resources/fixtures/schema/distribution-protocol-v1/invalid/i{index}.json",
                "{}\n",
            )

        sdk_src = _write(
            root,
            "sdk/src/main/java/dev/turboism/sdk/CleanSdk.java",
            "package dev.turboism.sdk;\npublic final class CleanSdk {}\n",
        )
        plugin_src = _write(
            root,
            "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/CleanPsd.java",
            "package dev.turboism.plugin.psd;\npublic final class CleanPsd {}\n",
        )
        sdk_classes = root / "build/sdk-classes"
        plugin_classes = root / "build/shared-psd-classes"
        sdk_classes.mkdir(parents=True, exist_ok=True)
        plugin_classes.mkdir(parents=True, exist_ok=True)
        subprocess.run(
            ["javac", "-d", str(sdk_classes), str(sdk_src)],
            check=True,
            capture_output=True,
            text=True,
        )
        subprocess.run(
            ["javac", "-d", str(plugin_classes), str(plugin_src)],
            check=True,
            capture_output=True,
            text=True,
        )
        return script, sdk_classes, plugin_classes

    def test_distribution_contract_blocks_shared_plugin_import_and_ignores_tests(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            script, sdk_classes, plugin_classes = self._seed_minimal_repo(root)
            env = {
                "PATH": subprocess.os.environ.get("PATH", ""),
                "TURBOISM_SDK_CLASSES_DIR": str(sdk_classes),
                "TURBOISM_PLUGIN_CLASSES_DIRS": str(plugin_classes),
            }

            # Test source under plugins/shared/* is excluded from production source boundary check.
            _write(
                root,
                "plugins/shared/psd/src/test/java/dev/turboism/plugin/psd/PsdTest.java",
                "package dev.turboism.plugin.psd;\n"
                "import dev.turboism.distribution.InternalProtocol;\n"
                "final class PsdTest {}\n",
            )
            clean = subprocess.run(
                ["bash", str(script)],
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(clean.returncode, 0, clean.stdout + clean.stderr)

            # Production source under plugins/shared/<lib>/src/main/java importing distribution must fail.
            _write(
                root,
                "plugins/shared/psd/src/main/java/dev/turboism/plugin/psd/BadPsd.java",
                "package dev.turboism.plugin.psd;\n"
                "import dev.turboism.distribution.InternalProtocol;\n"
                "public final class BadPsd {}\n",
            )
            bad = subprocess.run(
                ["bash", str(script)],
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(bad.returncode, 0, bad.stdout + bad.stderr)
            self.assertIn("plugins/shared/psd/src/main/java", bad.stderr)


class CrossGatePluginCoverageConsistencyTest(unittest.TestCase):
    def test_all_declared_shared_plugin_subprojects_are_covered_by_every_gate(self) -> None:
        shared_dirs = _declared_shared_plugin_dirs(ROOT)
        self.assertGreaterEqual(
            len(shared_dirs),
            3,
            f"expected at least 3 :plugins:shared:* subprojects in settings.gradle.kts, got {shared_dirs}",
        )

        expected_main_roots = {f"{d}/src/main" for d in shared_dirs}
        expected_java_roots = {f"{d}/src/main/java" for d in shared_dirs}
        expected_java_files = {
            path.relative_to(ROOT).as_posix()
            for d in shared_dirs
            for path in sorted((ROOT / d / "src/main/java").rglob("*.java"))
        }
        self.assertTrue(
            expected_java_files,
            f"expected production Java files under {shared_dirs}",
        )

        # 1. Unified discovery module covers every :plugins:shared:* subproject.
        discovered_main = {p.relative_to(ROOT).as_posix() for p in plugin_main_roots(ROOT)}
        discovered_java = {p.relative_to(ROOT).as_posix() for p in plugin_main_java_roots(ROOT)}
        discovered_files = {
            p.relative_to(ROOT).as_posix() for p in iter_plugin_main_java_files(ROOT)
        }
        self.assertTrue(expected_main_roots.issubset(discovered_main))
        self.assertTrue(expected_java_roots.issubset(discovered_java))
        self.assertTrue(expected_java_files.issubset(discovered_files))

        # 2. check_throwable_containment.sources() covers every shared production Java file.
        throwable_files = {
            p.relative_to(ROOT).as_posix() for p in check_throwable_containment.sources(ROOT)
        }
        self.assertTrue(
            expected_java_files.issubset(throwable_files),
            f"check_throwable_containment missed: {sorted(expected_java_files - throwable_files)}",
        )

        # 3. check_code_quality.java_sources() covers every shared production Java file.
        quality_files = {
            p.relative_to(ROOT).as_posix() for p in check_code_quality.java_sources(ROOT, "plugins")
        }
        self.assertTrue(
            expected_java_files.issubset(quality_files),
            f"check_code_quality missed: {sorted(expected_java_files - quality_files)}",
        )

        # 4. check_reviewed_releases R2 roots cover every shared src/main root.
        r2_roots = {p.relative_to(ROOT).as_posix() for p in reviewed_releases.r2_java_roots(ROOT)}
        self.assertTrue(
            expected_main_roots.issubset(r2_roots),
            f"check_reviewed_releases R2 missed: {sorted(expected_main_roots - r2_roots)}",
        )

        # 5. check_suppress_warnings imports shared discovery and uses recursive report bucket.
        self.assertEqual(check_suppress_warnings.PLUGIN_REPORT_BUCKET, "plugins/**/src/main/java")

        # 6. Gradle build inputs, bytecode inspection, and Spotless exclusions stay aligned.
        distribution_preview = (ROOT / "gradle/distribution-preview.gradle.kts").read_text(
            encoding="utf-8"
        )
        self.assertIn('include("**/src/main/java/**/*.java")', distribution_preview)
        self.assertIn("isSharedPluginLibrary", distribution_preview)
        self.assertIn("isProtocolBoundaryPluginProject", distribution_preview)

        cubism_contracts = (ROOT / "gradle/verification/cubism-contracts.gradle.kts").read_text(
            encoding="utf-8"
        )
        self.assertIn('"plugins/**/src/main/**/*.java"', cubism_contracts)

        root_build = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('"plugins/shared/*/src/**",', root_build)


if __name__ == "__main__":
    unittest.main()
