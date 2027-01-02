"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import importlib
import importlib.util
import json
import re
import sys
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    ROOT,
    gen,
)
from generate_python_sdk_tests.plugin_cli_base import _PluginCliAndWheelBase


class PluginCliAndWheelPart2Test(_PluginCliAndWheelBase):
    def test_plugin_cli_shared_contract_and_permission_anti_drift(self) -> None:
        import json
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        contract_path = ROOT / "scripts" / "python_sdk_template" / "publish-contract.json"
        perm_ids_path = (
            ROOT
            / "sdk"
            / "src"
            / "main"
            / "resources"
            / "dev"
            / "turboism"
            / "sdk"
            / "permission"
            / "permission-ids.txt"
        )
        contract_doc = json.loads(contract_path.read_text(encoding="utf-8"))
        contract_py = contract_doc["artifacts"]["python"]
        expected_perms = frozenset(
            line.strip()
            for line in perm_ids_path.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")
        )

        # Ensure plugin_cli.py only imports Python stdlib modules (plus optional relative _plugin_cli_data).
        tree = ast.parse(cli_path.read_text(encoding="utf-8"), filename=str(cli_path))
        stdlib = set(sys.stdlib_module_names)
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    top = alias.name.split(".", 1)[0]
                    self.assertIn(top, stdlib, f"Non-stdlib import in plugin_cli.py: {alias.name}")
            elif isinstance(node, ast.ImportFrom) and node.level == 0 and node.module:
                top = node.module.split(".", 1)[0]
                self.assertIn(top, stdlib, f"Non-stdlib import in plugin_cli.py: {node.module}")

        spec = importlib.util.spec_from_file_location("test_plugin_cli_contract_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            gradle_common_path = ROOT / "gradle" / "common-java.gradle.kts"
            framework_version_match = re.search(
                r'turboismFrameworkVersion"\]\s*=\s*"((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))"',
                gradle_common_path.read_text(encoding="utf-8"),
            )
            self.assertIsNotNone(
                framework_version_match,
                f"Expected turboismFrameworkVersion in {gradle_common_path}",
            )
            assert framework_version_match is not None
            expected_framework_version = framework_version_match.group(1)
            self.assertEqual(cli.DEFAULT_SDK_VERSION, expected_framework_version)
            self.assertEqual(cli._load_fallback_sdk_version(), expected_framework_version)
            with tempfile.TemporaryDirectory() as ver_tmp:
                ver_tmp_path = Path(ver_tmp)
                custom_gradle = ver_tmp_path / "common-java.gradle.kts"
                custom_gradle.write_text(
                    'rootProject.extra["turboismFrameworkVersion"] = "1.2.3"\n',
                    encoding="utf-8",
                )
                self.assertEqual(cli._load_fallback_sdk_version(custom_gradle), "1.2.3")

                missing_gradle = ver_tmp_path / "missing.gradle.kts"
                self.assertEqual(
                    cli._load_fallback_sdk_version(missing_gradle), cli._FALLBACK_SDK_VERSION
                )

                malformed_gradle = ver_tmp_path / "malformed.gradle.kts"
                malformed_gradle.write_text(
                    'rootProject.extra["turboismFrameworkVersion"] = "not-a-semver"\n',
                    encoding="utf-8",
                )
                self.assertEqual(
                    cli._load_fallback_sdk_version(malformed_gradle), cli._FALLBACK_SDK_VERSION
                )

                empty_gradle = ver_tmp_path / "empty.gradle.kts"
                empty_gradle.write_text("// no version declared\n", encoding="utf-8")
                self.assertEqual(
                    cli._load_fallback_sdk_version(empty_gradle), cli._FALLBACK_SDK_VERSION
                )

            self.assertEqual(cli.MAX_MANIFEST_BYTES, contract_py["maxDescriptorBytes"])
            self.assertEqual(cli.MAX_PERMISSIONS, contract_py["maxPermissions"])
            self.assertEqual(cli.MAX_PERMISSIONS, 100)
            self.assertEqual(cli.MAX_SIDECAR_VERSIONS, contract_py["maxCubismVersions"])
            self.assertEqual(cli.MAX_SIDECAR_VERSIONS, 256)
            self.assertEqual(cli.MAX_ZIP_BYTES, contract_py["maxCompressedBytes"])
            self.assertEqual(cli.MAX_UNCOMPRESSED_BYTES, contract_py["maxUncompressedBytes"])
            self.assertEqual(cli.MAX_ENTRIES, contract_py["maxEntries"])
            self.assertEqual(cli.MAX_COMPRESSION_RATIO, float(contract_py["maxCompressionRatio"]))
            self.assertEqual(cli.MAX_COMPRESSION_RATIO, 100.0)
            self.assertFalse(hasattr(cli, "CUBISM_SIDECAR_FALLBACK_PATH"))
            # Deprecated DEFAULT_* constants remain exported for Python SDK API backward
            # compatibility, while runtime values come strictly from publish-contract.json.
            self.assertEqual(cli.DEFAULT_MAX_SIDECAR_VERSIONS, 100)
            self.assertEqual(cli.DEFAULT_MAX_COMPRESSION_RATIO, 100.0)
            self.assertEqual(
                cli.DEFAULT_CUBISM_SIDECAR_FALLBACK_PATH,
                "META-INF/turboism/cubism-versions.json",
            )
            self.assertEqual(
                cli.DEFAULT_DISALLOWED_ARCHIVE_EXTENSIONS,
                frozenset({".pyc", ".pyo", ".whl", ".egg"}),
            )
            self.assertEqual(
                cli.DEFAULT_NATIVE_EXTENSION_SUFFIXES,
                (".so", ".pyd", ".dll", ".dylib"),
            )
            self.assertNotEqual(cli.MAX_SIDECAR_VERSIONS, cli.DEFAULT_MAX_SIDECAR_VERSIONS)
            self.assertNotIn("cubismSidecarFallbackPath", contract_py)
            self.assertEqual(
                cli.DISALLOWED_ARCHIVE_EXTENSIONS,
                frozenset(contract_py["disallowedArchiveExtensions"]),
            )
            self.assertEqual(
                cli.EXCLUDED_FILE_SUFFIXES,
                frozenset({".pyc", ".pyo", ".whl", ".egg"}),
            )
            self.assertEqual(
                cli.NATIVE_EXTENSION_SUFFIXES, tuple(contract_py["nativeExtensionSuffixes"])
            )
            self.assertEqual(
                cli.ALLOWED_SCHEMA_VERSIONS, frozenset(contract_py["admittedSchemaVersions"])
            )
            self.assertEqual(cli.ALLOWED_LANGUAGES, frozenset(contract_py["allowedLanguages"]))
            self.assertFalse(hasattr(cli, "_FALLBACK_PYTHON_CONTRACT"))

            # Malformed or incomplete publish-contract.json must fail loudly rather than being swallowed.
            with tempfile.TemporaryDirectory() as bad_tmp:
                bad_json = Path(bad_tmp) / "bad.json"
                bad_json.write_text("{not valid json", encoding="utf-8")
                with self.assertRaises(json.JSONDecodeError):
                    cli._load_python_publish_contract(bad_json)

                incomplete_json = Path(bad_tmp) / "incomplete.json"
                incomplete_json.write_text(
                    json.dumps({"artifacts": {"python": {"maxEntries": 10}}}), encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "missing artifacts.python keys"):
                    cli._load_python_publish_contract(incomplete_json)

                for required_key in (
                    "maxPermissions",
                    "maxCubismVersions",
                    "maxCompressionRatio",
                    "disallowedArchiveExtensions",
                    "nativeExtensionSuffixes",
                ):
                    partial_py = dict(contract_py)
                    partial_py.pop(required_key, None)
                    partial_json = Path(bad_tmp) / f"missing-{required_key}.json"
                    partial_json.write_text(
                        json.dumps({"artifacts": {"python": partial_py}}), encoding="utf-8"
                    )
                    with self.assertRaisesRegex(ValueError, required_key):
                        cli._load_python_publish_contract(partial_json)

            # Fallback permission table and direct-source loader must both match permission-ids.txt 100%.
            self.assertEqual(cli._FALLBACK_PERMISSION_IDS, expected_perms)
            self.assertEqual(cli.KNOWN_PERMISSION_IDS, expected_perms)

            # Fallback retired plugin ID table and direct-source loader must both match retired-plugins.txt 100%.
            expected_retired = frozenset(
                line.strip()
                for line in (ROOT / "packaging" / "retired-plugins.txt")
                .read_text(encoding="utf-8")
                .splitlines()
                if line.strip()
            )
            self.assertEqual(cli._FALLBACK_RETIRED_PLUGIN_IDS, expected_retired)
            self.assertEqual(cli.RETIRED_PLUGIN_IDS, expected_retired)

            from python_sdk_gen import packaging as sdk_packaging

            with tempfile.TemporaryDirectory() as bad_retired_tmp:
                bad_retired_dir = Path(bad_retired_tmp)
                with self.assertRaises(FileNotFoundError):
                    sdk_packaging._load_retired_plugin_ids(bad_retired_dir / "missing.txt")

                empty_retired = bad_retired_dir / "empty.txt"
                empty_retired.write_text("", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "empty"):
                    sdk_packaging._load_retired_plugin_ids(empty_retired)

                invalid_retired = bad_retired_dir / "invalid.txt"
                invalid_retired.write_text("com.example.not-retired\n", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "invalid entry"):
                    sdk_packaging._load_retired_plugin_ids(invalid_retired)

                unsorted_retired = bad_retired_dir / "unsorted.txt"
                unsorted_retired.write_text(
                    "dev.turboism.plugin.zeta\ndev.turboism.plugin.alpha\n", encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "unique and ASCII-sorted"):
                    sdk_packaging._load_retired_plugin_ids(unsorted_retired)

                dup_retired = bad_retired_dir / "dup.txt"
                dup_retired.write_text(
                    "dev.turboism.plugin.alpha\ndev.turboism.plugin.alpha\n", encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "unique and ASCII-sorted"):
                    sdk_packaging._load_retired_plugin_ids(dup_retired)

            runtime_gradle = (ROOT / "runtime" / "build.gradle.kts").read_text(encoding="utf-8")
            gen_task_start = runtime_gradle.index("val generatePythonSdkBindings by")
            gen_task_end = runtime_gradle.index("outputs.cacheIf", gen_task_start)
            self.assertIn(
                'rootProject.file("packaging/retired-plugins.txt")',
                runtime_gradle[gen_task_start:gen_task_end],
            )
            for intercept_perm in (
                "turboism.cubism.project.intercept",
                "turboism.cubism.archive.intercept",
                "turboism.cubism.editor.intercept",
                "turboism.cubism.history.intercept",
                "turboism.cubism.clipboard.intercept",
                "turboism.cubism.texture-atlas.intercept",
                "turboism.cubism.model-image.intercept",
                "turboism.cubism.edit-session.intercept",
                "turboism.cubism.temporary-deform.intercept",
                "turboism.cubism.model-object.intercept",
                "turboism.cubism.art-path.intercept",
                "turboism.cubism.alias.intercept",
                "turboism.cubism.glue.intercept",
                "turboism.cubism.authoring-transaction.intercept",
                "turboism.cubism.physics-settings.intercept",
                "turboism.cubism.physics-simulator.intercept",
                "turboism.cubism.physics-bake.intercept",
                "turboism.cubism.model-template.intercept",
                "turboism.cubism.mesh-edit.intercept",
                "turboism.cubism.psd-replace.intercept",
                "turboism.cubism.animation-resource.intercept",
                "turboism.cubism.parameter-controller.intercept",
                "turboism.cubism.parameter-structure.intercept",
                "turboism.cubism.shape-copy-paste.intercept",
                "turboism.cubism.animation-parameter-bookmark.intercept",
                "turboism.cubism.ow-viewer.intercept",
                "turboism.cubism.mirror-relation.intercept",
                "turboism.cubism.deform-brush.intercept",
                "turboism.cubism.modeling-guide.intercept",
                "turboism.cubism.art-mesh-mirror.intercept",
                "turboism.cubism.temp-snapshot.intercept",
                "turboism.cubism.modeling-solo.intercept",
                "turboism.cubism.modeling-command.intercept",
                "turboism.cubism.backup.intercept",
                "turboism.cubism.export.intercept",
                "turboism.cubism.import.intercept",
                "turboism.cubism.external-app-link.intercept",
                "turboism.action.invocation.intercept",
                "turboism.ui.workspace.intercept",
            ):
                self.assertIn(intercept_perm, cli.KNOWN_PERMISSION_IDS)

            # Verify render_pyproject_dist injects identical metadata into _plugin_cli_data.py.
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                src_pkg = tmp_path / "pkg"
                (src_pkg / "turboism").mkdir(parents=True)
                (src_pkg / "turboism" / "__init__.py").write_text('"""SDK."""\n', encoding="utf-8")
                (src_pkg / "turboism" / "py.typed").write_text("", encoding="utf-8")
                dist_dir = tmp_path / "dist-root"
                gen.render_pyproject_dist(dist_dir, src_pkg, "0.70.19")

                wheel_path = dist_dir / "dist" / "turboism_sdk-0.70.19-py3-none-any.whl"
                with zipfile.ZipFile(wheel_path, "r") as zf:
                    cli_data_src = zf.read("turboism/_plugin_cli_data.py").decode("utf-8")
                ns: dict[str, object] = {}
                exec(compile(cli_data_src, "_plugin_cli_data.py", "exec"), ns)
                self.assertEqual(ns["KNOWN_PERMISSION_IDS"], expected_perms)
                self.assertEqual(ns["RETIRED_PLUGIN_IDS"], expected_retired)
                self.assertEqual(ns["MAX_MANIFEST_BYTES"], contract_py["maxDescriptorBytes"])
                self.assertEqual(ns["MAX_PERMISSIONS"], contract_py["maxPermissions"])
                self.assertEqual(ns["MAX_PERMISSIONS"], 100)
                self.assertEqual(ns["MAX_ZIP_BYTES"], contract_py["maxCompressedBytes"])
                self.assertEqual(ns["MAX_UNCOMPRESSED_BYTES"], contract_py["maxUncompressedBytes"])
                self.assertEqual(ns["MAX_ENTRIES"], contract_py["maxEntries"])
                self.assertEqual(ns["MAX_SIDECAR_VERSIONS"], contract_py["maxCubismVersions"])
                self.assertEqual(
                    ns["MAX_COMPRESSION_RATIO"], float(contract_py["maxCompressionRatio"])
                )
                self.assertEqual(
                    ns["DISALLOWED_ARCHIVE_EXTENSIONS"],
                    tuple(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    ns["NATIVE_EXTENSION_SUFFIXES"], tuple(contract_py["nativeExtensionSuffixes"])
                )
                self.assertNotIn("CUBISM_SIDECAR_FALLBACK_PATH", ns)
                self.assertEqual(
                    ns["ALLOWED_SCHEMA_VERSIONS"], tuple(contract_py["admittedSchemaVersions"])
                )
                self.assertEqual(ns["ALLOWED_LANGUAGES"], tuple(contract_py["allowedLanguages"]))
                # Cross-surface anti-drift: publish-contract.json, Java PythonPluginManifestReader,
                # PluginCatalogVerifier, CLI constant, generated _plugin_cli_data, and MCP guide doc.
                java_reader_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "script"
                    / "host"
                    / "PythonPluginManifestReader.java"
                ).read_text(encoding="utf-8")
                java_reader_match = re.search(
                    r"public static final int MAX_PERMISSIONS\s*=\s*(\d+)\s*;", java_reader_src
                )
                self.assertIsNotNone(
                    java_reader_match,
                    "Expected public static final int MAX_PERMISSIONS in PythonPluginManifestReader.java",
                )
                assert java_reader_match is not None
                java_reader_limit = int(java_reader_match.group(1))

                catalog_verifier_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "pluginmanagement"
                    / "PluginCatalogVerifier.java"
                ).read_text(encoding="utf-8")
                catalog_verifier_match = re.search(
                    r"public static final int MAX_PERMISSIONS\s*=\s*(\d+)\s*;",
                    catalog_verifier_src,
                )
                self.assertIsNotNone(catalog_verifier_match)
                assert catalog_verifier_match is not None
                catalog_verifier_limit = int(catalog_verifier_match.group(1))

                guide_doc_src = (
                    ROOT
                    / "plugins"
                    / "mcp"
                    / "src"
                    / "main"
                    / "resources"
                    / "META-INF"
                    / "turboism"
                    / "guides"
                    / "plugin-development.md"
                ).read_text(encoding="utf-8")
                guide_doc_match = re.search(
                    r"\|\s*`permissions`\s*\|[^|]*\|[^|]*\|\s*Up to (\d+) canonical\b",
                    guide_doc_src,
                )
                self.assertIsNotNone(
                    guide_doc_match,
                    "Expected permissions row documenting 'Up to <N> canonical' in plugin-development.md",
                )
                assert guide_doc_match is not None
                guide_doc_limit = int(guide_doc_match.group(1))

                self.assertEqual(java_reader_limit, contract_py["maxPermissions"])
                self.assertEqual(catalog_verifier_limit, contract_py["maxPermissions"])
                self.assertEqual(cli.MAX_PERMISSIONS, java_reader_limit)
                self.assertEqual(ns["MAX_PERMISSIONS"], java_reader_limit)
                self.assertEqual(guide_doc_limit, java_reader_limit)

                zip_installer_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "pluginmanagement"
                    / "PythonPluginZipInstaller.java"
                ).read_text(encoding="utf-8")
                disallowed_match = re.search(
                    r"DISALLOWED_ARCHIVE_EXTENSIONS\s*=\s*(?:List|Set)\.of\(([^)]+)\)",
                    zip_installer_src,
                    re.DOTALL,
                )
                self.assertIsNotNone(
                    disallowed_match,
                    "Expected DISALLOWED_ARCHIVE_EXTENSIONS constant in PythonPluginZipInstaller.java",
                )
                assert disallowed_match is not None
                java_disallowed_exts = tuple(re.findall(r'"([^"]+)"', disallowed_match.group(1)))

                native_match = re.search(
                    r"NATIVE_EXTENSION_SUFFIXES\s*=\s*(?:List|Set)\.of\(([^)]+)\)",
                    zip_installer_src,
                    re.DOTALL,
                )
                self.assertIsNotNone(
                    native_match,
                    "Expected NATIVE_EXTENSION_SUFFIXES constant in PythonPluginZipInstaller.java",
                )
                assert native_match is not None
                java_native_suffixes = tuple(re.findall(r'"([^"]+)"', native_match.group(1)))

                self.assertEqual(
                    frozenset(java_disallowed_exts),
                    frozenset(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    java_disallowed_exts,
                    tuple(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    frozenset(java_native_suffixes),
                    frozenset(contract_py["nativeExtensionSuffixes"]),
                )
                self.assertEqual(
                    java_native_suffixes,
                    tuple(contract_py["nativeExtensionSuffixes"]),
                )

                # Cross-surface anti-drift for MAX_CUBISM_VERSIONS and lockfile integrity.
                verifier_cubism_match = re.search(
                    r"public static final int MAX_CUBISM_VERSIONS\s*=\s*(\d+)\s*;",
                    catalog_verifier_src,
                )
                self.assertIsNotNone(
                    verifier_cubism_match,
                    "Expected public static final int MAX_CUBISM_VERSIONS in PluginCatalogVerifier.java",
                )
                assert verifier_cubism_match is not None
                verifier_cubism_limit = int(verifier_cubism_match.group(1))

                sidecar_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "core"
                    / "descriptor"
                    / "CubismVersionSidecar.java"
                ).read_text(encoding="utf-8")
                sidecar_cubism_match = re.search(
                    r"(?:(?:public|private|protected)\s+)?static\s+final\s+int\s+MAX_VERSIONS\s*=\s*(\d+)\s*;",
                    sidecar_src,
                )
                self.assertIsNotNone(
                    sidecar_cubism_match,
                    "Expected static final int MAX_VERSIONS in CubismVersionSidecar.java",
                )
                assert sidecar_cubism_match is not None
                sidecar_cubism_limit = int(sidecar_cubism_match.group(1))

                self.assertEqual(verifier_cubism_limit, contract_py["maxCubismVersions"])
                self.assertEqual(sidecar_cubism_limit, contract_py["maxCubismVersions"])
                self.assertEqual(cli.MAX_SIDECAR_VERSIONS, verifier_cubism_limit)
                self.assertEqual(ns["MAX_SIDECAR_VERSIONS"], verifier_cubism_limit)

                cubism_channels = contract_doc.get(
                    "desktopCatalogVerifierMaxCubismVersionsByChannel"
                )
                self.assertIsInstance(cubism_channels, dict)
                assert isinstance(cubism_channels, dict)
                self.assertEqual(cubism_channels["stable"]["maxCubismVersions"], 100)
                self.assertEqual(
                    cubism_channels["beta"]["maxCubismVersions"],
                    contract_py["maxCubismVersions"],
                )

                import scripts.check_publish_contract_sync as contract_sync

                self.assertEqual(contract_sync.check_sync(), [])

                # Verify permission count boundary: 65, 70, and all distinct known IDs pass;
                # duplicate permission IDs fail closed; 100 distinct pass and 101 fail.
                sorted_perms = sorted(expected_perms)
                self.assertGreaterEqual(len(sorted_perms), 70)
                base_manifest = {
                    "format": "turboism.plugin.meta",
                    "schemaVersion": 5,
                    "id": "dev.example.perm-limit",
                    "name": "Permission Limit Test",
                    "version": "1.0.0",
                    "description": "Tests CLI permission count limit.",
                    "language": "py",
                    "entry": "main.py",
                    "turboismApi": "[0.70.19,)",
                    "category": "workflow",
                    "environment": {"requiresCubism": False, "ui": "none"},
                }
                rel_files = {"plugin.json": b"{}", "main.py": b"def init(ctx): pass\n"}
                for count in (65, 70, len(sorted_perms)):
                    perms_list = [
                        {
                            "id": sorted_perms[i],
                            "scope": "application",
                            "reason": f"Needed capability #{i + 1}",
                        }
                        for i in range(count)
                    ]
                    issues = cli._validate_manifest_dict(
                        dict(base_manifest, permissions=perms_list),
                        rel_files,
                        set(),
                    )
                    self.assertEqual(
                        issues,
                        [],
                        f"Expected {count} distinct permissions to pass CLI validation, got {issues}",
                    )

                # Duplicate permission IDs must be rejected fail-closed (v5 object & v2 string).
                dup_v5_issues = cli._validate_manifest_dict(
                    dict(
                        base_manifest,
                        permissions=[
                            {
                                "id": sorted_perms[0],
                                "scope": "application",
                                "reason": "First declaration",
                            },
                            {
                                "id": sorted_perms[0],
                                "scope": "application",
                                "reason": "Duplicate declaration",
                            },
                        ],
                    ),
                    rel_files,
                    set(),
                )
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_DUPLICATE_PERMISSION" for issue in dup_v5_issues
                    ),
                    f"Expected PLUGIN_META_DUPLICATE_PERMISSION for v5 duplicate, got {dup_v5_issues}",
                )
                v2_manifest = {
                    "schemaVersion": 2,
                    "id": "dev.example.perm-dup-v2",
                    "name": "Duplicate V2 Test",
                    "version": "1.0.0",
                    "language": "py",
                    "entry": "main.py",
                    "turboismApi": "[0.70.19,)",
                    "environment": {"requiresCubism": False, "ui": "none"},
                    "permissions": [sorted_perms[0], f" {sorted_perms[0]} "],
                }
                dup_v2_issues = cli._validate_manifest_dict(v2_manifest, rel_files, set())
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_DUPLICATE_PERMISSION" for issue in dup_v2_issues
                    ),
                    f"Expected PLUGIN_META_DUPLICATE_PERMISSION for v2 duplicate, got {dup_v2_issues}",
                )

                # Exact distinct-permission cap: 100 distinct IDs pass, 101 fail with TOO_MANY_PERMISSIONS.
                synthetic_101 = [f"turboism.test.perm-{i:03d}" for i in range(101)]
                orig_known = cli.KNOWN_PERMISSION_IDS
                try:
                    cli.KNOWN_PERMISSION_IDS = frozenset(synthetic_101)
                    exact_100_perms = [
                        {
                            "id": synthetic_101[i],
                            "scope": "application",
                            "reason": f"Needed capability #{i + 1}",
                        }
                        for i in range(100)
                    ]
                    self.assertEqual(
                        cli._validate_manifest_dict(
                            dict(base_manifest, permissions=exact_100_perms),
                            rel_files,
                            set(),
                        ),
                        [],
                    )
                finally:
                    cli.KNOWN_PERMISSION_IDS = orig_known

                over_limit_perms = [
                    {
                        "id": sorted_perms[i % len(sorted_perms)],
                        "scope": "application",
                        "reason": f"Needed capability #{i + 1}",
                    }
                    for i in range(101)
                ]
                over_issues = cli._validate_manifest_dict(
                    dict(base_manifest, permissions=over_limit_perms),
                    rel_files,
                    set(),
                )
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_TOO_MANY_PERMISSIONS" and "100" in issue.message
                        for issue in over_issues
                    ),
                    f"Expected PLUGIN_META_TOO_MANY_PERMISSIONS for 101 entries, got {over_issues}",
                )

                ast_rules_path = ROOT / "scripts" / "python_sdk_template" / "python-ast-rules.json"
                expected_ast_rules = json.loads(ast_rules_path.read_text(encoding="utf-8"))
                self.assertEqual(ns["PYTHON_AST_RULES"], expected_ast_rules)
                self.assertEqual(cli._PYTHON_AST_RULES, expected_ast_rules)

            # Malformed or incomplete python-ast-rules.json must fail loudly.
            with tempfile.TemporaryDirectory() as bad_rules_tmp:
                bad_rules = Path(bad_rules_tmp) / "bad-rules.json"
                bad_rules.write_text("{invalid", encoding="utf-8")
                with self.assertRaises(json.JSONDecodeError):
                    cli._load_python_ast_rules(bad_rules)

                incomplete_rules = Path(bad_rules_tmp) / "incomplete-rules.json"
                incomplete_rules.write_text(
                    json.dumps(
                        {
                            "format": "turboism.python.ast-rules",
                            "schemaVersion": 1,
                            "quotas": {"maxPythonFiles": 10},
                            "capabilities": {},
                            "rules": {},
                        }
                    ),
                    encoding="utf-8",
                )
                with self.assertRaisesRegex(ValueError, "missing quotas keys"):
                    cli._load_python_ast_rules(incomplete_rules)

                for required_rule_key in (
                    "namespaceReflectionBuiltins",
                    "allowedPep263Encodings",
                    "partialSensitiveModules",
                    "asyncioNetworkAttrs",
                    "sysDynamicAttrs",
                    "operatorDynamicAttrs",
                    "sensitiveFrameAttrs",
                ):
                    missing_key_doc = json.loads(ast_rules_path.read_text(encoding="utf-8"))
                    del missing_key_doc["rules"][required_rule_key]
                    missing_key_path = Path(bad_rules_tmp) / f"missing-{required_rule_key}.json"
                    missing_key_path.write_text(json.dumps(missing_key_doc), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, required_rule_key):
                        cli._load_python_ast_rules(missing_key_path)
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_requires_cubism_sidecar_enforcement_and_fallback(self) -> None:
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_req_cubism_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "cubism-req"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(plugin_dir),
                        "--id",
                        "com.example.cubism-req",
                        "--requires-cubism",
                        "true",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                sidecar_bytes = (plugin_dir / "cubism-versions.json").read_bytes()

                # Removing cubism-versions.json must fail validate_directory and validate_zip.
                (plugin_dir / "cubism-versions.json").unlink()
                dir_codes = {i.code for i in cli.validate_directory(plugin_dir)}
                self.assertIn("CUBISM_SIDECAR_MISSING", dir_codes)

                missing_zip = tmp_path / "missing-sidecar.zip"
                with zipfile.ZipFile(missing_zip, "w") as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("vendor/", b"")
                zip_codes = {i.code for i in cli.validate_zip(missing_zip)}
                self.assertIn("CUBISM_SIDECAR_MISSING", zip_codes)

                # Providing META-INF/turboism/cubism-versions.json without root cubism-versions.json
                # must be rejected with an actionable migration error in both dir and zip.
                fallback_path = plugin_dir / "META-INF" / "turboism" / "cubism-versions.json"
                fallback_path.parent.mkdir(parents=True, exist_ok=True)
                fallback_path.write_bytes(sidecar_bytes)
                dir_issues = cli.validate_directory(plugin_dir)
                self.assertIn("CUBISM_SIDECAR_MISPLACED", {i.code for i in dir_issues})
                self.assertTrue(
                    any("cubism-versions.json" in i.message for i in dir_issues),
                    dir_issues,
                )

                fallback_zip = tmp_path / "fallback-sidecar.zip"
                with zipfile.ZipFile(fallback_zip, "w") as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("vendor/", b"")
                    zf.writestr("META-INF/turboism/cubism-versions.json", sidecar_bytes)
                zip_issues = cli.validate_zip(fallback_zip)
                self.assertIn("CUBISM_SIDECAR_MISPLACED", {i.code for i in zip_issues})
                self.assertTrue(
                    any("cubism-versions.json" in i.message for i in zip_issues),
                    zip_issues,
                )

                # Clean up misplaced sidecar and restore root cubism-versions.json for boundary tests.
                fallback_path.unlink()
                root_sidecar = plugin_dir / "cubism-versions.json"

                # Boundary: 256 versions passes, 257 versions fails.
                ok_256 = json.dumps(
                    {
                        "format": "turboism.plugin-cubism-versions/v1",
                        "plugin": "com.example.cubism-req",
                        "supportedVersions": [f"5.{i // 100}.{i % 100:02d}" for i in range(256)],
                    }
                ).encode("utf-8")
                root_sidecar.write_bytes(ok_256)
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                bad_257 = json.dumps(
                    {
                        "format": "turboism.plugin-cubism-versions/v1",
                        "plugin": "com.example.cubism-req",
                        "supportedVersions": [f"5.{i // 100}.{i % 100:02d}" for i in range(257)],
                    }
                ).encode("utf-8")
                root_sidecar.write_bytes(bad_257)
                self.assertIn(
                    "CUBISM_SIDECAR_TOO_MANY_VERSIONS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # Boundary: compression ratio > 100:1 is rejected by validate_zip.
                bomb_zip = tmp_path / "ratio-bomb.zip"
                with zipfile.ZipFile(bomb_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("cubism-versions.json", sidecar_bytes)
                    zf.writestr("bomb.txt", b"A" * (256 * 1024))
                self.assertIn(
                    "ARCHIVE_COMPRESSION_RATIO",
                    {i.code for i in cli.validate_zip(bomb_zip)},
                )
        finally:
            sys.modules.pop(spec.name, None)
