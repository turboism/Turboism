#!/usr/bin/env python3
"""Unit tests for the selected-plugin market staging CLI and workflow.

Covers the Java .properties subset, manifest/selection fail-closed rules,
staging determinism and atomicity, and static assertions on
.github/workflows/publish-selected-plugins.yml (empty short-circuit before
Java/Gradle/upload/secret/dispatch; no .tplugin, release creation, broad
permissions or Provider contents write).
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT = REPO_ROOT / "scripts/release/prepare-market-release.py"
WORKFLOW = REPO_ROOT / ".github/workflows/publish-selected-plugins.yml"
GIT_SHA = "0" * 40
DESCRIPTOR_ENTRY = "META-INF/turboism/plugin.json"
I18N = "META-INF/turboism/i18n"
BASE_NAME = f"{I18N}/messages"
CATALOGS = {
    "base": f"{BASE_NAME}.properties",
    "en": f"{BASE_NAME}_en.properties",
    "ja": f"{BASE_NAME}_ja.properties",
    "zh-Hans": f"{BASE_NAME}_zh_Hans.properties",
    "zh-Hant": f"{BASE_NAME}_zh_Hant.properties",
    "ko": f"{BASE_NAME}_ko.properties",
}


def load_script():
    """Load the hyphenated script under a valid module name."""
    spec = importlib.util.spec_from_file_location("prepare_market_release", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run_script(repo_root: Path, *args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(SCRIPT), "--repo-root", str(repo_root), *args],
        capture_output=True,
        text=True,
    )


def write_manifest(
    repo_root: Path, plugins: list, *, default_publication: str = "approved"
) -> Path:
    """Write a manifest, defaulting omitted publication decisions.

    Most fixtures exercise staging, not the approval gate, so they default to approved.
    Tests for the fail-closed default pass ``default_publication=None``.
    """
    entries = []
    for plugin in plugins:
        entry = dict(plugin)
        if default_publication is not None and "publication" not in entry:
            entry["publication"] = default_publication
        entries.append(entry)
    path = repo_root / "packaging" / "market-plugins.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"schemaVersion": 1, "plugins": entries}) + "\n")
    return path


def make_module(
    repo_root: Path,
    name: str,
    plugin_id: str,
    requires_cubism: bool,
    version: str = "0.1.0",
    locales=None,
    en_description=None,
    schema_version: int = 3,
    dependencies=None,
    event_exports=None,
    event_imports=None,
):
    """Create a tracked descriptor plus i18n catalogs for a plugin module."""
    locales = locales or ("en", "ja", "ko", "zh-Hans", "zh-Hant")
    dependencies = list(dependencies or [])
    event_exports = list(event_exports or [])
    event_imports = list(event_imports or [])
    resources = repo_root / "plugins" / name / "src/main/resources"
    i18n_dir = resources / I18N
    i18n_dir.mkdir(parents=True)
    descriptor = {
        "format": "turboism.plugin.meta",
        "schemaVersion": schema_version,
        "id": plugin_id,
        "name": f"{name} plugin",
        "version": version,
        "description": f"{name} description.",
        "entrypoints": [f"dev.turboism.plugin.{name}.Main"],
        "turboismApi": "[0.67.0,1.0.0)",
        "authors": [{"name": "Turboism Contributors"}],
        "license": "Project License",
        "website": "https://turboism.dev",
        "resources": [],
        "i18n": {"baseName": BASE_NAME, "locales": list(locales)},
        "dependencies": dependencies,
        "permissions": [
            {"id": "turboism.cubism.model.read", "scope": "application", "reason": "fixture"}
        ],
        "capabilities": ["cubism.model.objects.read"],
        "environment": {"requiresCubism": requires_cubism, "ui": "none"},
        "tags": ["fixture", "test"],
        "category": "workflow",
    }
    if schema_version == 4:
        descriptor["eventExports"] = event_exports
        descriptor["eventImports"] = event_imports
    descriptor_path = resources / DESCRIPTOR_ENTRY
    descriptor_path.write_text(json.dumps(descriptor, indent=2) + "\n")
    (i18n_dir / "messages.properties").write_text(
        f"plugin.name={name} plugin\nplugin.description={name} description.\n"
    )
    for locale in locales:
        suffix = "_" + locale.replace("-", "_")
        name_value = locale + " "
        description = (
            en_description
            if locale == "en" and en_description
            else (f"{name_value}{name} description.")
        )
        (i18n_dir / f"messages{suffix}.properties").write_text(
            f"plugin.name={name_value}{name} plugin\nplugin.description={description}\n"
        )
    return descriptor_path


def make_jar(
    module_dir: Path, descriptor_bytes: bytes, catalogs: dict, module: str, pad: int = 0
) -> Path:
    libs = module_dir / "libs"
    libs.mkdir(parents=True, exist_ok=True)
    jar = libs / f"{module}-0.42.0-SNAPSHOT-market-publish.jar"
    with zipfile.ZipFile(jar, "w") as archive:
        archive.writestr(DESCRIPTOR_ENTRY, descriptor_bytes)
        archive.writestr("dev/turboism/plugin/fixture/Main.class", b"fixture")
        for name, data in catalogs.items():
            archive.writestr(name, data)
        if pad:
            archive.writestr("pad.bin", b"\0" * pad)
    return jar


class Fixture:
    """Synthetic repository: settings, two selectable modules, built JARs."""

    def __init__(self, root: Path, build_id: str = "market-publish"):
        self.root = root
        self.build_id = build_id
        (root / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\n'
            'include("plugins:mcp", "plugins:webdav-backup", "plugins:metrics", "plugins:core")\n'
        )
        self.mcp_descriptor = make_module(
            root,
            "mcp",
            "dev.turboism.plugin.mcp",
            requires_cubism=True,
            en_description="Loopback MCP server for \\u0054urboism \\\n  automation.",
        )
        self.backup_descriptor = make_module(
            root, "webdav-backup", "dev.turboism.plugin.webdav", requires_cubism=True
        )
        self.metrics_descriptor = make_module(
            root, "metrics", "dev.turboism.plugin.metrics", requires_cubism=False
        )
        self.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "preview",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        self.build_modules(
            [
                ("mcp", self.mcp_descriptor.read_bytes()),
                ("webdav-backup", self.backup_descriptor.read_bytes()),
            ]
        )

    def write_manifest(
        self, plugins: list, *, default_publication: str | None = "approved"
    ) -> Path:
        return write_manifest(self.root, plugins, default_publication=default_publication)

    def build_modules(self, modules) -> None:
        build = self.root / "build" / self.build_id
        for module, descriptor_bytes in modules:
            catalogs = {}
            for _locale, name in CATALOGS.items():
                path = self.root / "plugins" / module / "src/main/resources" / name
                catalogs[name] = path.read_bytes()
            make_jar(build / module, descriptor_bytes, catalogs, module)

    def catalog_text(self, module: str, locale: str) -> str:
        return (
            self.root / "plugins" / module / "src/main/resources" / CATALOGS[locale]
        ).read_text()


class PropertiesTest(unittest.TestCase):
    def test_java_parity_cases(self):
        pmr = load_script()
        cases = {
            "a = b": {"a": "b"},
            "a  b": {"a": "b"},
            "a =b": {"a": "b"},
            "a b=c": {"a": "b=c"},
            "a = b = c": {"a": "b = c"},
            "a=b=c=d": {"a": "b=c=d"},
            "a\\ b=1": {"a b": "1"},
            "a=b ": {"a": "b "},
            "a=x\\ny": {"a": "x\ny"},
            "a=\\u26A0x": {"a": "\u26a0x"},
            "a=\\d": {"a": "d"},
            "  a=b": {"a": "b"},
            "\ta=b": {"a": "b"},
            "# comment\n! other\nk=v": {"k": "v"},
            "a=x\\\n  y=2\nb=3": {"a": "xy=2", "b": "3"},
            "k=v \\\n   tail\nb=3": {"k": "v tail", "b": "3"},
            "a=b\f=c": {"a": "b\f=c"},
            "a=b\r=cc": {"a": "b", "": "cc"},
            "a=b\r\nc=d": {"a": "b", "c": "d"},
        }
        for source, expected in cases.items():
            self.assertEqual(pmr.parse_java_properties(source), expected, source)

    def test_malformed_unicode_escape_rejected(self):
        pmr = load_script()
        with self.assertRaises(ValueError):
            pmr.parse_java_properties("a=\\u12")


class ManifestValidationTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)

    def tearDown(self):
        self._tmp.cleanup()

    def plan(self, plugins: list, expect_ok=True):
        manifest = self.fixture.write_manifest(plugins)
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        if expect_ok:
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), f"selected={len(plugins)}")
        return result

    def test_build_root_cache_jars_are_not_mistaken_for_the_artifact(self):
        # The test runtime unpacks its JaCoCo agent under tmp/.cache/expanded. A build-root
        # scan that recurses past libs/ reads that JAR as a second module artifact.
        pmr = load_script()
        build = self.tmp / "build" / self.fixture.build_id
        cache = build / "mcp" / "tmp" / ".cache" / "expanded" / "zip_fixture"
        cache.mkdir(parents=True, exist_ok=True)
        (cache / "jacocoagent.jar").write_bytes(b"agent")
        jar = pmr.find_jar(build, "mcp")
        self.assertEqual(jar.parent.name, "libs")
        self.assertEqual(jar.name, "mcp-0.42.0-SNAPSHOT-market-publish.jar")

    def test_empty_manifest_accepted(self):
        manifest = self.fixture.write_manifest([])
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        # staging an empty selection also succeeds without output or build root
        result = run_script(
            self.tmp, "--manifest", str(manifest), "--output", str(self.tmp / "out")
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse((self.tmp / "out").exists())

    def test_real_repo_manifest_plan(self):
        manifest = REPO_ROOT / "packaging/market-plugins.json"
        entries = json.loads(manifest.read_text(encoding="utf-8"))["plugins"]
        expected_count = sum(entry.get("publication") == "approved" for entry in entries)
        result = run_script(REPO_ROOT, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), f"selected={expected_count}")
        default_result = run_script(REPO_ROOT, "--plan")
        self.assertEqual(default_result.returncode, 0, default_result.stderr)
        self.assertEqual(default_result.stdout.strip(), f"selected={expected_count}")

    def test_market_roster_prefers_market_plugins_txt(self):
        (self.tmp / "packaging/release-plugins.txt").write_text(
            ":plugins:webdav-backup\n",
            encoding="utf-8",
        )
        (self.tmp / "packaging/market-plugins.txt").write_text(
            ":plugins:mcp\n:plugins:webdav-backup\n",
            encoding="utf-8",
        )
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")

    def test_release_roster_sync_gate_rejects_drift(self):
        (self.tmp / "packaging/release-plugins.txt").write_text(
            ":plugins:mcp\n:plugins:metrics\n:plugins:webdav-backup\n",
            encoding="utf-8",
        )
        result = run_script(self.tmp, "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("does not match", result.stderr)

    def test_duplicate_entries_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_unsorted_entries_rejected(self):
        result = self.plan(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.assertIn("ASCII-sorted", result.stderr)

    def test_unknown_and_non_plugin_projects_rejected(self):
        for project in (":plugins:nope", ":runtime", "plugins:mcp"):
            self.plan(
                [
                    {
                        "project": project,
                        "channel": "stable",
                        "cubismVersions": ["5.3.02"],
                        "repository": "https://example.invalid/a",
                        "support": "https://example.invalid/b",
                    },
                ],
                expect_ok=False,
            )

    def test_core_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:core",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_retired_id_rejected(self):
        make_module(self.tmp, "retired", "dev.turboism.plugin.logfilter", False)
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:retired")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:retired",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_duplicate_descriptor_ids_rejected(self):
        make_module(self.tmp, "mcp2", "dev.turboism.plugin.mcp", True)
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:mcp", "plugins:mcp2")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:mcp2",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_channel_rejected(self):
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "beta",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_urls_rejected(self):
        for url in (
            "http://example.invalid/a",
            "example.invalid/a",
            "https://",
            "https://exa mple.invalid/a",
        ):
            self.plan(
                [
                    {
                        "project": ":plugins:mcp",
                        "channel": "stable",
                        "cubismVersions": ["5.3.02"],
                        "repository": url,
                        "support": "https://example.invalid/b",
                    },
                ],
                expect_ok=False,
            )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "http://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_cubism_versions_policy(self):
        # requiresCubism=true without versions
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        # requiresCubism=false with versions
        self.plan(
            [
                {
                    "project": ":plugins:metrics",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        # non-strict version string
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02.1"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02-SNAPSHOT"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_descriptor_version_strict(self):
        make_module(self.tmp, "loose", "dev.turboism.plugin.loose", True, version="0.1.0-SNAPSHOT")
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:loose")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:loose",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_schema_v2_rejected(self):
        path = self.fixture.mcp_descriptor
        text = path.read_text().replace('"schemaVersion": 3', '"schemaVersion": 2')
        path.write_text(text)
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_schema_v4_event_routes_accepted(self):
        provider = make_module(
            self.tmp,
            "provider",
            "dev.turboism.plugin.provider",
            False,
            schema_version=4,
            event_exports=[
                {
                    "id": "model.ready",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                }
            ],
        )
        consumer = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            dependencies=[{"id": "dev.turboism.plugin.provider", "version": "[0.1.0,0.2.0)"}],
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer", "plugins:provider")\n'
        )
        self.fixture.build_modules(
            [
                ("provider", provider.read_bytes()),
                ("consumer", consumer.read_bytes()),
            ]
        )
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:provider",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_schema_v4_required_provider_may_already_be_published(self):
        path = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            dependencies=[{"id": "dev.turboism.plugin.provider", "version": "[0.1.0,0.2.0)"}],
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer")\n'
        )
        self.fixture.build_modules([("consumer", path.read_bytes())])
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_schema_v4_event_import_requires_dependency(self):
        path = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": False,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer")\n'
        )
        self.fixture.build_modules([("consumer", path.read_bytes())])
        result = self.plan(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.assertIn("declared dependency", result.stderr)

    def test_missing_category_or_tags_rejected(self):
        path = self.fixture.mcp_descriptor
        text = path.read_text().replace('"category": "workflow",', "")
        path.write_text(text)
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])  # reset below
        make_module(self.tmp, "notags", "dev.turboism.plugin.notags", False)
        tagless = self.tmp / "plugins/notags/src/main/resources/META-INF/turboism/plugin.json"
        tagless.write_text(tagless.read_text().replace('"tags": ["fixture", "test"],\n', ""))
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:notags")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:notags",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_missing_required_locale_rejected(self):
        make_module(self.tmp, "noja", "dev.turboism.plugin.noja", False, locales=("en", "zh-Hans"))
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:noja")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:noja",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])
        make_module(
            self.tmp,
            "noko",
            "dev.turboism.plugin.noko",
            False,
            locales=("en", "ja", "zh-Hans", "zh-Hant"),
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:noko")\n'
        )
        self.plan(
            [
                {
                    "project": ":plugins:noko",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_incomplete_i18n_rejected(self):
        (
            self.tmp / "plugins/mcp/src/main/resources/META-INF/turboism/i18n/"
            "messages_zh_Hans.properties"
        ).write_text("plugin.name=仅名称\n")
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )
        self.fixture.write_manifest([])
        (
            self.tmp / "plugins/mcp/src/main/resources/META-INF/turboism/i18n/"
            "messages_ja.properties"
        ).write_text("plugin.description=説明\n")
        self.plan(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ],
            expect_ok=False,
        )

    def test_unknown_manifest_keys_rejected(self):
        path = self.tmp / "packaging/market-plugins.json"
        path.write_text('{"schemaVersion": 1, "plugins": [], "trust": "official"}\n')
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unknown manifest keys", result.stderr)
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "plugins": [
                        {
                            "project": ":plugins:mcp",
                            "channel": "stable",
                            "cubismVersions": ["5.3.02"],
                            "repository": "https://example.invalid/a",
                            "support": "https://example.invalid/b",
                            "trust": "official",
                        }
                    ],
                }
            )
            + "\n"
        )
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unknown entry keys", result.stderr)

    def test_bad_schema_version_rejected(self):
        path = self.tmp / "packaging/market-plugins.json"
        path.write_text('{"schemaVersion": 2, "plugins": []}\n')
        result = run_script(self.tmp, "--manifest", str(path), "--plan")
        self.assertNotEqual(result.returncode, 0)

    def test_publication_decision_selects_only_approved_plugins(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")

    def test_missing_publication_defaults_to_withheld(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ],
            default_publication=None,
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")

    def test_unknown_publication_value_rejected(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "maybe",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = run_script(self.tmp, "--manifest", str(manifest), "--plan")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("publication", result.stderr)

    def test_committed_manifest_declares_every_publication_decision(self):
        document = json.loads(
            (REPO_ROOT / "packaging/market-plugins.json").read_text(encoding="utf-8")
        )
        for entry in document["plugins"]:
            self.assertIn(entry.get("publication"), ("approved", "withheld"), entry["project"])


class StagingTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)
        self.manifest = self.fixture.root / "packaging/market-plugins.json"
        self.output = self.tmp / "release"
        self.build_root = self.tmp / "build" / "market-publish"

    def tearDown(self):
        self._tmp.cleanup()

    def stage(self, expect_ok=True, *extra):
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            *extra,
        )
        if expect_ok:
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "selected=2")
        return result

    def test_stage_skips_withheld_plugins(self):
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "preview",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        result = self.stage(False)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        names = sorted(path.name for path in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual([a["project"] for a in sidecar["artifacts"]], [":plugins:webdav-backup"])
        withheld = self.stage(False, "--project", ":plugins:mcp")
        self.assertNotEqual(withheld.returncode, 0)
        self.assertIn("is not approved for publication", withheld.stderr)

    def test_stage_limits_publication_to_the_requested_project(self):
        project = ":plugins:webdav-backup"
        result = self.stage(False, "--project", project)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual([artifact["project"] for artifact in sidecar["artifacts"]], [project])

    def test_approved_plugin_requiring_withheld_plugin_fails_closed(self):
        dependent = make_module(
            self.tmp,
            "dependent",
            "dev.turboism.plugin.dependent",
            requires_cubism=False,
            dependencies=[
                {
                    "id": "dev.turboism.plugin.mcp",
                    "version": "[0.1.0,1.0.0)",
                    "type": "required",
                    "ordering": "after",
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\n'
            'include("plugins:mcp", "plugins:webdav-backup", "plugins:dependent")\n'
        )
        self.fixture.build_modules([("dependent", dependent.read_bytes())])
        self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:dependent",
                    "channel": "stable",
                    "publication": "approved",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/dependent",
                    "support": "https://example.invalid/dependent/support",
                },
                {
                    "project": ":plugins:mcp",
                    "channel": "preview",
                    "publication": "withheld",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
            ]
        )
        result = self.stage(False)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("withholds", result.stderr)
        self.assertFalse(self.output.exists())

    def test_stage_outputs_and_sidecar(self):
        self.stage()
        names = sorted(path.name for path in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text())
        self.assertEqual(sidecar["schemaVersion"], 1)
        self.assertEqual(sidecar["format"], "turboism.market-release")
        self.assertEqual(sidecar["source"], {"revision": GIT_SHA})
        artifacts = sidecar["artifacts"]
        self.assertEqual(
            [a["project"] for a in artifacts], [":plugins:mcp", ":plugins:webdav-backup"]
        )
        mcp = artifacts[0]
        self.assertEqual(mcp["module"], "mcp")
        self.assertEqual(mcp["asset"], "mcp-0.1.0.jar")
        self.assertEqual(mcp["size"], (self.output / "mcp-0.1.0.jar").stat().st_size)
        self.assertEqual(
            mcp["sha256"], hashlib.sha256((self.output / "mcp-0.1.0.jar").read_bytes()).hexdigest()
        )
        self.assertEqual(
            mcp["descriptorSha256"],
            hashlib.sha256(self.fixture.mcp_descriptor.read_bytes()).hexdigest(),
        )
        self.assertEqual(mcp["policy"]["channel"], "preview")
        self.assertEqual(mcp["policy"]["cubismVersions"], ["5.3.02"])
        self.assertEqual(mcp["descriptor"]["id"], "dev.turboism.plugin.mcp")
        self.assertEqual(mcp["descriptor"]["version"], "0.1.0")
        self.assertEqual(mcp["descriptor"]["category"], "workflow")
        self.assertEqual(mcp["descriptor"]["tags"], ["fixture", "test"])
        self.assertEqual(mcp["descriptor"]["turboismApi"], "[0.67.0,1.0.0)")
        self.assertEqual(mcp["descriptor"]["environment"], {"requiresCubism": True, "ui": "none"})
        self.assertEqual(mcp["descriptor"]["publishedEvents"], [])
        self.assertEqual(mcp["descriptor"]["subscribedEvents"], [])
        self.assertEqual(mcp["descriptor"]["author"], "Turboism Contributors")
        self.assertEqual(mcp["localizations"]["en"]["name"], "en mcp plugin")
        self.assertEqual(
            mcp["localizations"]["en"]["description"],
            "Loopback MCP server for Turboism automation.",
        )
        self.assertEqual(mcp["localizations"]["zh-Hans"]["name"], "zh-Hans mcp plugin")
        self.assertEqual(mcp["localizations"]["zh-Hant"]["name"], "zh-Hant mcp plugin")
        self.assertEqual(mcp["localizations"]["ja"]["name"], "ja mcp plugin")
        self.assertEqual(mcp["localizations"]["ko"]["name"], "ko mcp plugin")
        self.assertEqual(sorted(mcp["localizations"]), ["en", "ja", "ko", "zh-Hans", "zh-Hant"])
        backup = artifacts[1]
        self.assertEqual(backup["policy"]["channel"], "stable")
        self.assertEqual(backup["policy"]["cubismVersions"], ["5.2.03", "5.3.02"])

    def test_schema_v4_sidecar_publishes_event_metadata(self):
        provider = make_module(
            self.tmp,
            "provider",
            "dev.turboism.plugin.provider",
            False,
            schema_version=4,
            event_exports=[
                {
                    "id": "model.ready",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                }
            ],
        )
        consumer = make_module(
            self.tmp,
            "consumer",
            "dev.turboism.plugin.consumer",
            False,
            schema_version=4,
            dependencies=[{"id": "dev.turboism.plugin.provider", "version": "[0.1.0,0.2.0)"}],
            event_imports=[
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )
        (self.tmp / "settings.gradle.kts").write_text(
            'rootProject.name = "fixture"\ninclude("plugins:consumer", "plugins:provider")\n'
        )
        self.manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:consumer",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
                {
                    "project": ":plugins:provider",
                    "channel": "stable",
                    "cubismVersions": [],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        self.fixture.build_modules(
            [
                ("consumer", consumer.read_bytes()),
                ("provider", provider.read_bytes()),
            ]
        )

        self.stage()

        sidecar = json.loads((self.output / "market-release.json").read_text())
        by_id = {item["descriptor"]["id"]: item["descriptor"] for item in sidecar["artifacts"]}
        self.assertEqual(
            by_id["dev.turboism.plugin.provider"]["publishedEvents"],
            [
                {
                    "id": "model.ready",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                }
            ],
        )
        self.assertEqual(
            by_id["dev.turboism.plugin.consumer"]["subscribedEvents"],
            [
                {
                    "provider": "dev.turboism.plugin.provider",
                    "eventId": "model.ready",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.fixture.ModelReadyEvent",
                    "required": True,
                }
            ],
        )

    def test_byte_identical_rerun(self):
        self.stage()
        first = {p.name: p.read_bytes() for p in self.output.iterdir()}
        self.stage()
        second = {p.name: p.read_bytes() for p in self.output.iterdir()}
        self.assertEqual(first, second)
        self.assertEqual(
            sorted(first), ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"]
        )

    def test_deterministic_across_directories(self):
        self.stage()
        other = self.tmp / "release-other"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(other),
            "--source-revision",
            GIT_SHA,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        for name in ("mcp-0.1.0.jar", "market-release.json"):
            self.assertEqual((self.output / name).read_bytes(), (other / name).read_bytes())

    def test_ambiguous_jars_rejected_and_output_untouched(self):
        self.output.mkdir(parents=True)
        marker = self.output / "marker"
        marker.write_text("keep")
        extra = self.tmp / "build/market-publish/mcp/libs/extra.jar"
        shutil.copy(
            self.tmp / "build/market-publish/mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar", extra
        )
        result = self.stage(expect_ok=False)
        self.assertIn("ambiguous", result.stderr)
        self.assertEqual(marker.read_text(), "keep")
        self.assertEqual(sorted(p.name for p in self.output.iterdir()), ["marker"])
        self.assertFalse(any(self.tmp.glob("release.tmp-*")))

    def test_symlink_jar_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        target = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        link = libs / "link.jar"
        os.symlink(target, link)
        target.unlink()
        result = self.stage(expect_ok=False)
        self.assertIn("symlink JAR is not allowed", result.stderr)

    def test_oversized_jar_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        for stale in libs.glob("*.jar"):
            stale.unlink()
        make_jar(
            self.tmp / "build/market-publish/mcp",
            self.fixture.mcp_descriptor.read_bytes(),
            {},
            "mcp",
            pad=17 * 1024 * 1024,
        )
        result = self.stage(expect_ok=False)
        self.assertIn("exceeds", result.stderr)
        self.assertFalse(self.output.exists())

    def test_missing_jar_rejected(self):
        shutil.rmtree(self.tmp / "build/market-publish/webdav-backup")
        result = self.stage(expect_ok=False)
        self.assertIn("webdav-backup", result.stderr)
        self.assertFalse(self.output.exists())
        self.assertFalse(self.output.exists())

    def test_embedded_descriptor_mismatch_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        jar = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        rewritten = self.tmp / "rewritten.jar"
        with zipfile.ZipFile(jar) as source:
            with zipfile.ZipFile(rewritten, "w") as target:
                for info in source.infolist():
                    data = source.read(info.filename)
                    if info.filename == DESCRIPTOR_ENTRY:
                        data = data.replace(b'"version": "0.1.0"', b'"version": "9.9.9"')
                    target.writestr(info, data)
        jar.unlink()
        rewritten.rename(jar)
        result = self.stage(expect_ok=False)
        self.assertIn("does not match tracked descriptor", result.stderr)
        self.assertFalse(self.output.exists())

    def test_embedded_i18n_incomplete_rejected(self):
        libs = self.tmp / "build/market-publish/mcp/libs"
        jar = libs / "mcp-0.42.0-SNAPSHOT-market-publish.jar"
        rewritten = self.tmp / "rewritten.jar"
        with zipfile.ZipFile(jar) as source:
            with zipfile.ZipFile(rewritten, "w") as target:
                for info in source.infolist():
                    data = source.read(info.filename)
                    if info.filename == CATALOGS["ja"]:
                        data = data.replace(b"plugin.description=", b"other.key=")
                    target.writestr(info, data)
        jar.unlink()
        rewritten.rename(jar)
        result = self.stage(expect_ok=False)
        self.assertIn("plugin.description", result.stderr)
        self.assertFalse(self.output.exists())

    def test_missing_conditional_args_rejected(self):
        manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/a",
                    "support": "https://example.invalid/b",
                },
            ]
        )
        for missing, expected in (("--output", "--output"), ("--build-root", "--build-root")):
            args = ["--manifest", str(manifest), "--source-revision", GIT_SHA]
            if missing == "--output":
                args += ["--build-root", str(self.tmp / "build")]
            else:
                args += ["--output", str(self.tmp / "out")]
            result = run_script(self.tmp, *args)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn(f"error: {expected}", result.stderr)
            self.assertNotIn("Traceback", result.stderr)
        # both missing
        result = run_script(self.tmp, "--manifest", str(manifest), "--source-revision", GIT_SHA)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("error: --build-root", result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        self.assertFalse((self.tmp / "out").exists())

    def test_malformed_revision_rejected(self):
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "not-a-sha",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("source-revision", result.stderr)

    def test_failure_leaves_no_partial_output(self):
        shutil.rmtree(self.tmp / "build/market-publish/webdav-backup")
        result = self.stage(expect_ok=False)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.output.exists())
        leftovers = list(self.tmp.glob("release.tmp-*"))
        self.assertEqual(leftovers, [])


class CommittedPluginVersionTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.fixture = Fixture(self.tmp)
        self.manifest = self.fixture.write_manifest(
            [
                {
                    "project": ":plugins:mcp",
                    "channel": "stable",
                    "cubismVersions": ["5.3.02"],
                    "repository": "https://example.invalid/mcp",
                    "support": "https://example.invalid/mcp/support",
                },
                {
                    "project": ":plugins:webdav-backup",
                    "channel": "stable",
                    "cubismVersions": ["5.2.03", "5.3.02"],
                    "repository": "https://example.invalid/webdav-backup",
                    "support": "https://example.invalid/webdav-backup/support",
                },
            ]
        )
        self.build_root = self.tmp / "build" / "market-publish"
        self.output = self.tmp / "release"
        self.catalog_path = self.tmp / "catalog.json"

    def tearDown(self):
        self._tmp.cleanup()

    def write_catalog(self, plugins: list) -> Path:
        doc = {
            "format": "turboism.plugin.catalog",
            "schemaVersion": 2,
            "catalogVersion": 1,
            "publishedAt": "2026-08-16T08:48:40Z",
            "plugins": plugins,
        }
        self.catalog_path.write_text(json.dumps(doc, indent=2) + "\n", encoding="utf-8")
        return self.catalog_path

    def stage_with_dependency(self, version_range):
        descriptor = json.loads(self.fixture.backup_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": version_range,
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        self.write_catalog([])
        return run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )

    def test_incompatible_published_dependency_preserves_previous_output(self):
        self.output.mkdir()
        marker = self.output / "previous.txt"
        marker.write_text("previous release")
        result = self.stage_with_dependency("[0.2.0,0.3.0)")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("publication provides 0.1.0", result.stderr)
        self.assertEqual(marker.read_text(), "previous release")
        self.assertEqual(list(self.output.iterdir()), [marker])
        self.assertEqual(list(self.tmp.glob("release.tmp-*")), [])

    def test_compatible_published_dependency_succeeds(self):
        result = self.stage_with_dependency("[0.1.0,0.2.0)")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue((self.output / "webdav-backup-0.1.0.jar").exists())

    def test_dependency_range_matches_runtime_boundaries(self):
        pmr = load_script()
        self.assertTrue(pmr.dependency_range_contains("0.67.1", "0.67.1"))
        self.assertFalse(pmr.dependency_range_contains("0.67.1", "0.67.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,0.68.0)", "0.1.0"))
        self.assertFalse(pmr.dependency_range_contains("[0.1.0,0.68.0)", "0.68.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,)", "0.1.0"))
        self.assertTrue(pmr.dependency_range_contains("[0.1.0,)", "9.9.9"))
        self.assertFalse(pmr.dependency_range_contains("[0.1.0,)", "0.0.9"))
        for invalid in ("[0.68.0,0.1.0)", "[00.1.0,0.68.0)", ">=0.1.0", "[0.1.0,0.2.0]"):
            with self.subTest(invalid=invalid), self.assertRaises(pmr.MarketError):
                pmr.dependency_range_contains(invalid, "0.67.1")

    def test_first_publish_keeps_tracked_version_independent_of_framework(self):
        self.write_catalog([])
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "stable",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")
        # Source descriptors remain untouched at 0.1.0.
        self.assertEqual(json.loads(self.fixture.mcp_descriptor.read_text())["version"], "0.1.0")
        self.assertEqual(json.loads(self.fixture.backup_descriptor.read_text())["version"], "0.1.0")
        # Staged JARs and sidecar keep the tracked plugin version.
        names = sorted(p.name for p in self.output.iterdir())
        self.assertEqual(names, ["market-release.json", "mcp-0.1.0.jar", "webdav-backup-0.1.0.jar"])
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            self.assertEqual(artifact["descriptor"]["version"], "0.1.0")
            self.assertEqual(artifact["policy"]["channel"], "stable")
            jar_path = self.output / artifact["asset"]
            with zipfile.ZipFile(jar_path) as archive:
                embedded_raw = archive.read(DESCRIPTOR_ENTRY)
            self.assertEqual(hashlib.sha256(embedded_raw).hexdigest(), artifact["descriptorSha256"])
            self.assertEqual(json.loads(embedded_raw)["version"], "0.1.0")

    def test_changed_plugin_requires_a_committed_version_and_preserves_jar_bytes(self):
        descriptor = json.loads(self.fixture.mcp_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.webdav",
                "version": "[0.1.0,0.2.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        # First publish at 0.67.0
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        first_sidecar = json.loads(
            (self.output / "market-release.json").read_text(encoding="utf-8")
        )
        catalog_plugins = []
        for art in first_sidecar["artifacts"]:
            published_jar = self.tmp / f"published-{art['asset']}"
            shutil.copy(self.output / art["asset"], published_jar)
            catalog_plugins.append(
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": "stable",
                            "artifact": {
                                "url": published_jar.as_uri(),
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
            )
        self.write_catalog(catalog_plugins)

        # Modify only mcp's class bytes; leave webdav-backup untouched.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        second_out = self.tmp / "release-2"
        args = (
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(second_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        result = run_script(self.tmp, *args)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("commit a version above 0.1.0", result.stderr)
        self.assertFalse(second_out.exists())

        descriptor["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")
        result = run_script(self.tmp, *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=1")
        self.assertEqual(
            sorted(p.name for p in second_out.iterdir()), ["market-release.json", "mcp-0.1.1.jar"]
        )
        second_sidecar = json.loads(
            (second_out / "market-release.json").read_text(encoding="utf-8")
        )
        self.assertEqual(len(second_sidecar["artifacts"]), 1)
        self.assertEqual(second_sidecar["artifacts"][0]["module"], "mcp")
        self.assertEqual(second_sidecar["artifacts"][0]["descriptor"]["version"], "0.1.1")
        self.assertEqual((second_out / "mcp-0.1.1.jar").read_bytes(), mcp_jar.read_bytes())

    def test_all_unchanged_skips_all_and_removes_output(self):
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        first_sidecar = json.loads(
            (self.output / "market-release.json").read_text(encoding="utf-8")
        )
        self.write_catalog(
            [
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": "stable",
                            "artifact": {
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
                for art in first_sidecar["artifacts"]
            ]
        )
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse(self.output.exists())

    def publish_once_then_catalog(self, channel: str) -> dict:
        """Publish the pristine build on one channel, then return a catalog claiming it."""
        self.write_catalog([])
        run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
        )
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        self.write_catalog(
            [
                {
                    "id": art["descriptor"]["id"],
                    "releases": [
                        {
                            "version": art["descriptor"]["version"],
                            "channel": channel,
                            "artifact": {
                                "sha256": art["sha256"],
                                "size": art["size"],
                                "descriptorSha256": art["descriptorSha256"],
                            },
                        }
                    ],
                }
                for art in sidecar["artifacts"]
            ]
        )
        return sidecar

    def test_unchanged_preview_content_requires_committed_version_for_stable(self):
        self.publish_once_then_catalog("preview")
        promoted_out = self.tmp / "release-promoted"
        args = (
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(promoted_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "stable",
        )
        refused = run_script(self.tmp, *args)
        self.assertNotEqual(refused.returncode, 0)
        self.assertIn("for the channel promotion", refused.stderr)
        descriptors = []
        for module, path in (
            ("mcp", self.fixture.mcp_descriptor),
            ("webdav-backup", self.fixture.backup_descriptor),
        ):
            descriptor = json.loads(path.read_text())
            descriptor["version"] = "0.1.1"
            path.write_text(json.dumps(descriptor) + "\n")
            descriptors.append((module, path.read_bytes()))
        self.fixture.build_modules(descriptors)
        result = run_script(self.tmp, *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=2")
        sidecar = json.loads((promoted_out / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            # A promotion needs a fresh catalog version; the channel is the only intent.
            self.assertEqual(artifact["descriptor"]["version"], "0.1.1")
            self.assertEqual(artifact["policy"]["channel"], "stable")
            self.assertTrue((promoted_out / artifact["asset"]).is_file())

    def test_unchanged_stable_content_is_not_demoted_to_preview(self):
        self.publish_once_then_catalog("stable")
        demoted_out = self.tmp / "release-demoted"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(demoted_out),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "selected=0")
        self.assertFalse(demoted_out.exists())

    def test_normalized_digest_skips_when_zip_order_or_timestamps_differ(self):
        pmr = load_script()
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        reordered = self.tmp / "reordered-mcp.jar"
        with zipfile.ZipFile(mcp_jar, "r") as source:
            infos = list(reversed(source.infolist()))
            with zipfile.ZipFile(reordered, "w") as target:
                for info in infos:
                    data = source.read(info.filename)
                    if info.filename == DESCRIPTOR_ENTRY:
                        data = pmr.rewrite_descriptor_version(data, "0.67.3")
                    zinfo = zipfile.ZipInfo(info.filename, date_time=(2025, 6, 1, 12, 0, 0))
                    target.writestr(zinfo, data)
        reordered_bytes = reordered.read_bytes()
        self.assertEqual(
            pmr.jar_content_digest(mcp_jar.read_bytes()), pmr.jar_content_digest(reordered_bytes)
        )
        release_entry = {
            "version": "0.67.3",
            "artifact": {
                "url": reordered.as_uri(),
                "sha256": hashlib.sha256(reordered_bytes).hexdigest(),
                "size": len(reordered_bytes),
                "descriptorSha256": "0" * 64,
            },
        }
        _, loader = pmr.load_catalog(str(self.write_catalog([])))
        self.assertTrue(
            pmr.jar_matches_catalog_release(
                mcp_jar.read_bytes(),
                self.fixture.mcp_descriptor.read_bytes(),
                release_entry,
                loader,
            )
        )

    def test_beta_maps_to_preview_and_nightly_never_publishes(self):
        self.write_catalog([])
        nightly = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "nightly",
        )
        self.assertEqual(nightly.returncode, 0, nightly.stderr)
        self.assertEqual(nightly.stdout.strip(), "selected=0")
        self.assertFalse(self.output.exists())

        beta = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertEqual(beta.returncode, 0, beta.stderr)
        self.assertEqual(beta.stdout.strip(), "selected=2")
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        for artifact in sidecar["artifacts"]:
            self.assertEqual(artifact["descriptor"]["version"], "0.1.0")
            self.assertEqual(artifact["policy"]["channel"], "preview")

    def test_framework_bundle_rejects_an_older_committed_plugin_version(self):
        pmr = load_script()
        bundled = self.tmp / "bundled"
        bundled.mkdir()
        shutil.copy(
            self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar", bundled / "mcp.jar"
        )
        self.publish_once_then_catalog("stable")
        self.assertEqual(
            pmr.verify_bundled_versions(self.tmp, bundled, str(self.catalog_path), None), 1
        )
        catalog = json.loads(self.catalog_path.read_text())
        published = catalog["plugins"][0]
        published["releases"][0]["version"] = "0.1.1"
        self.catalog_path.write_text(json.dumps(catalog) + "\n")
        with self.assertRaisesRegex(pmr.MarketError, "older than catalog version 0.1.1"):
            pmr.verify_bundled_versions(self.tmp, bundled, str(self.catalog_path), None)

    def test_contaminated_jar_entry_is_rejected_before_staging(self):
        self.write_catalog([])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("native/pi-mcp-extension.mjs", "export default {};\n")
        res = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            GIT_SHA,
            "--catalog",
            str(self.catalog_path),
            "--release-channel",
            "beta",
        )
        self.assertNotEqual(res.returncode, 0)
        self.assertIn("contaminated plugin entry 'native/pi-mcp-extension.mjs'", res.stderr)
        self.assertFalse(self.output.exists())

    def test_check_only_rejects_unbumped_changed_jar_without_output_or_revision(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(
            "dev.turboism.plugin.mcp: commit a version above 0.1.0 for the changed plugin content",
            result.stderr,
        )
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

    def test_check_only_accepts_unchanged_and_bumped_jars_without_writing_files(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        unchanged = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertEqual(unchanged.returncode, 0, unchanged.stderr)
        self.assertEqual(unchanged.stdout.strip(), "selected=0")
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

        descriptor = json.loads(self.fixture.mcp_descriptor.read_text())
        descriptor["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        bumped = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertEqual(bumped.returncode, 0, bumped.stderr)
        self.assertEqual(bumped.stdout.strip(), "selected=1")
        self.assertFalse((self.tmp / "build/market-release").exists())
        self.assertFalse(self.output.exists())

    def test_check_only_requires_build_root_and_enforces_dependencies(self):
        missing_build_root = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--check-only",
        )
        self.assertNotEqual(missing_build_root.returncode, 0)
        self.assertIn("error: --build-root", missing_build_root.stderr)

        descriptor = json.loads(self.fixture.backup_descriptor.read_text())
        descriptor["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": "[0.2.0,0.3.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(descriptor) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        self.write_catalog([])
        incompatible = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
        )
        self.assertNotEqual(incompatible.returncode, 0)
        self.assertIn("publication provides 0.1.0", incompatible.stderr)

    def test_repeatable_project_selection_in_plan_check_only_and_stage(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Empty --project preserves full selection (used by workflow_dispatch blank input).
        blank_plan = run_script(
            self.tmp, "--manifest", str(self.manifest), "--project", "", "--plan"
        )
        self.assertEqual(blank_plan.returncode, 0, blank_plan.stderr)
        self.assertEqual(blank_plan.stdout.strip(), "selected=2")

        # Repeatable --project selects multiple plugins in one invocation.
        multi_plan = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:webdav-backup",
            "--plan",
        )
        self.assertEqual(multi_plan.returncode, 0, multi_plan.stderr)
        self.assertEqual(multi_plan.stdout.strip(), "selected=2")

        # Modify webdav-backup without bumping; checking only mcp passes while checking both fails.
        backup_jar = (
            self.build_root / "webdav-backup/libs/webdav-backup-0.42.0-SNAPSHOT-market-publish.jar"
        )
        with zipfile.ZipFile(backup_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Extra.class", b"changed-bytecode")

        mcp_only = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--project",
            ":plugins:mcp",
        )
        self.assertEqual(mcp_only.returncode, 0, mcp_only.stderr)
        self.assertEqual(mcp_only.stdout.strip(), "selected=0")

        both = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:webdav-backup",
        )
        self.assertNotEqual(both.returncode, 0)
        self.assertIn(
            "dev.turboism.plugin.webdav: commit a version above 0.1.0 for the changed plugin content",
            both.stderr,
        )

        # Any unapproved project in a repeatable --project list fails closed.
        unknown = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--project",
            ":plugins:mcp",
            "--project",
            ":plugins:metrics",
            "--plan",
        )
        self.assertNotEqual(unknown.returncode, 0)
        self.assertIn("':plugins:metrics' is not approved for publication", unknown.stderr)

    def test_check_only_and_verify_bundled_aggregate_multiple_drifted_plugins(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)
        for mod in ("mcp", "webdav-backup"):
            jar = self.build_root / f"{mod}/libs/{mod}-0.42.0-SNAPSHOT-market-publish.jar"
            with zipfile.ZipFile(jar, "a") as archive:
                archive.writestr("dev/turboism/plugin/fixture/Drift.class", b"drifted")

        report_path = self.tmp / "check-report.json"
        result = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("2 plugin(s) failed release validation", result.stderr)
        self.assertIn("dev.turboism.plugin.mcp", result.stderr)
        self.assertIn("dev.turboism.plugin.webdav", result.stderr)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual(len(report["errors"]), 2)
        self.assertEqual({item["module"] for item in report["errors"]}, {"mcp", "webdav-backup"})

        bundled = self.tmp / "bundled-plugins"
        bundled.mkdir()
        for mod in ("mcp", "webdav-backup"):
            shutil.copy2(
                self.build_root / f"{mod}/libs/{mod}-0.42.0-SNAPSHOT-market-publish.jar",
                bundled / f"{mod}.jar",
            )
        verify = run_script(
            self.tmp,
            "--verify-bundled",
            str(bundled),
            "--catalog",
            str(self.catalog_path),
        )
        self.assertNotEqual(verify.returncode, 0)
        self.assertIn("2 plugin(s) failed release validation", verify.stderr)
        self.assertIn("dev.turboism.plugin.mcp", verify.stderr)
        self.assertIn("dev.turboism.plugin.webdav", verify.stderr)

    def test_stage_allow_partial_skips_drifted_and_required_dependents(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Drift mcp without bumping its version; bump webdav-backup and make it require mcp.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/Drift.class", b"drifted")

        backup_desc = json.loads(self.fixture.backup_descriptor.read_text())
        backup_desc["version"] = "0.1.1"
        backup_desc["dependencies"] = [
            {
                "id": "dev.turboism.plugin.mcp",
                "version": "[0.1.0,1.0.0)",
                "type": "required",
                "ordering": "after",
                "reason": "fixture",
            }
        ]
        self.fixture.backup_descriptor.write_text(json.dumps(backup_desc) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])

        report_path = self.tmp / "partial-report.json"
        res = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--allow-partial",
            "--report-json",
            str(report_path),
        )
        self.assertEqual(res.returncode, 0, res.stderr)
        self.assertIn("selected=0", res.stdout)
        self.assertIn("skipped=2", res.stdout)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual(len(report["selected"]), 0)
        self.assertEqual(
            {(item["module"], item["category"]) for item in report["skipped"]},
            {("mcp", "drift"), ("webdav-backup", "dependency")},
        )

        # Now remove the dependency so webdav-backup is healthy and stages while mcp is skipped.
        backup_desc["dependencies"] = []
        self.fixture.backup_descriptor.write_text(json.dumps(backup_desc) + "\n")
        self.fixture.build_modules([("webdav-backup", self.fixture.backup_descriptor.read_bytes())])
        res2 = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--allow-partial",
            "--report-json",
            str(report_path),
        )
        self.assertEqual(res2.returncode, 0, res2.stderr)
        self.assertIn("selected=1", res2.stdout)
        self.assertIn("skipped=1", res2.stdout)
        sidecar = json.loads((self.output / "market-release.json").read_text(encoding="utf-8"))
        self.assertEqual([a["module"] for a in sidecar["artifacts"]], ["webdav-backup"])
        self.assertTrue((self.output / "webdav-backup-0.1.1.jar").is_file())
        self.assertFalse((self.output / "mcp-0.1.0.jar").exists())

        # --allow-partial must be rejected in --check-only mode.
        bad = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--check-only",
            "--allow-partial",
        )
        self.assertNotEqual(bad.returncode, 0)
        self.assertIn("--allow-partial is only supported when staging", bad.stderr)

    def test_check_only_base_build_root_isolates_preexisting_main_drift(self):
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        # Simulate pre-existing drift on main: mcp JAR already differs from catalog in BOTH base and head.
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/PreExisting.class", b"main-drift")
        base_build_root = self.tmp / "base-build-root"
        shutil.copytree(self.build_root, base_build_root)

        report_path = self.tmp / "isolated-report.json"
        isolated = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--base-build-root",
            str(base_build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertEqual(isolated.returncode, 0, isolated.stderr)
        self.assertIn("pre-existing base branch drift", isolated.stderr)
        report = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual([item["module"] for item in report["baselineDrifted"]], ["mcp"])
        self.assertEqual(report["errors"], [])

        # If the PR itself modifies webdav-backup without bumping, it must fail while still isolating mcp.
        backup_jar = (
            self.build_root / "webdav-backup/libs/webdav-backup-0.42.0-SNAPSHOT-market-publish.jar"
        )
        with zipfile.ZipFile(backup_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/PrChange.class", b"pr-drift")
        pr_fail = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--base-build-root",
            str(base_build_root),
            "--catalog",
            str(self.catalog_path),
            "--report-json",
            str(report_path),
            "--check-only",
        )
        self.assertNotEqual(pr_fail.returncode, 0)
        self.assertIn("dev.turboism.plugin.webdav", pr_fail.stderr)
        report2 = json.loads(report_path.read_text(encoding="utf-8"))
        self.assertEqual([item["module"] for item in report2["baselineDrifted"]], ["mcp"])
        self.assertEqual([item["module"] for item in report2["errors"]], ["webdav-backup"])

    def test_dual_baseline_manifest_blocks_async_window_unbumped_and_downgrade(self):
        # Live catalog is still at 0.1.0, while a release candidate for mcp@0.1.1 was staged into baseline.
        self.publish_once_then_catalog("stable")
        shutil.rmtree(self.output)

        mcp_desc = json.loads(self.fixture.mcp_descriptor.read_text())
        mcp_desc["version"] = "0.1.1"
        self.fixture.mcp_descriptor.write_text(json.dumps(mcp_desc) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        mcp_jar = self.build_root / "mcp/libs/mcp-0.42.0-SNAPSHOT-market-publish.jar"
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V1.class", b"candidate-0.1.1")

        baseline_path = self.tmp / "market-release-baseline.json"
        staged = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--output",
            str(self.output),
            "--source-revision",
            "a" * 40,
            "--catalog",
            str(self.catalog_path),
            "--write-baseline",
            str(baseline_path),
        )
        self.assertEqual(staged.returncode, 0, staged.stderr)
        self.assertTrue(baseline_path.is_file())
        sidecar_path = self.output / "market-release.json"

        # 1. Identical 0.1.1 passes against both baseline manifest and sidecar baseline.
        for candidate_baseline in (baseline_path, sidecar_path):
            ok = run_script(
                self.tmp,
                "--manifest",
                str(self.manifest),
                "--build-root",
                str(self.build_root),
                "--catalog",
                str(self.catalog_path),
                "--baseline-manifest",
                str(candidate_baseline),
                "--check-only",
            )
            self.assertEqual(ok.returncode, 0, ok.stderr)

        # 2. Modifying mcp@0.1.1 in the async window without bumping to 0.1.2 is BLOCKED.
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V2.class", b"async-window-change")
        blocked = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--baseline-manifest",
            str(baseline_path),
            "--check-only",
        )
        self.assertNotEqual(blocked.returncode, 0)
        self.assertIn("commit a version above 0.1.1", blocked.stderr)
        self.assertIn("locked release baseline", blocked.stderr)

        # 3. Bumping to 0.1.2 passes.
        mcp_desc["version"] = "0.1.2"
        self.fixture.mcp_descriptor.write_text(json.dumps(mcp_desc) + "\n")
        self.fixture.build_modules([("mcp", self.fixture.mcp_descriptor.read_bytes())])
        with zipfile.ZipFile(mcp_jar, "a") as archive:
            archive.writestr("dev/turboism/plugin/fixture/V2.class", b"async-window-change")
        bumped = run_script(
            self.tmp,
            "--manifest",
            str(self.manifest),
            "--build-root",
            str(self.build_root),
            "--catalog",
            str(self.catalog_path),
            "--baseline-manifest",
            str(baseline_path),
            "--check-only",
        )
        self.assertEqual(bumped.returncode, 0, bumped.stderr)
        self.assertEqual(bumped.stdout.strip(), "selected=1")


class WorkflowStaticTest(unittest.TestCase):
    def test_all_checkouts_drop_persisted_credentials(self):
        for name in (
            "publish-selected-plugins.yml",
            "macos-packaging-verification.yml",
            "windows-managed-launch-verification.yml",
        ):
            text = (REPO_ROOT / ".github/workflows" / name).read_text()
            self.assertIn("persist-credentials: false", text, name)
            self.assertNotIn("persist-credentials: true", text, name)

    def test_publication_serialization_is_non_cancelling(self):
        text = WORKFLOW.read_text()
        self.assertIn("concurrency:", text)
        self.assertIn("${{ github.ref }}", text)
        self.assertNotIn("cancel-in-progress: true", text)
        self.assertIn("cancel-in-progress: false", text)

    def test_workflow_builds_candidate_without_publication_secrets(self):
        text = WORKFLOW.read_text()
        self.assertIn("name: Plugin release candidate", text)
        self.assertIn("push:", text)
        self.assertIn("workflow_dispatch:", text)
        self.assertIn("contents: read", text)
        self.assertNotIn("contents: write", text)
        self.assertIn("python3 scripts/check_remote_hygiene.py --all", text)
        self.assertIn("TURBOISM_WORKTREE_ID: market-publish", text)
        self.assertIn(
            "validatePluginMeta verifyFirstPartyPluginMetadata checkOfficialPluginReadmes",
            text,
        )
        self.assertIn("Stage all eligible plugin candidates", text)
        self.assertIn("turboism-release.py build", text)
        self.assertIn("build/release-orchestrator/candidate.json", text)
        market_name = "turboism-market-release-${{ github.sha }}-${{ github.run_id }}-${{ github.run_attempt }}"
        candidate_name = "turboism-plugin-candidate-${{ github.sha }}-${{ github.run_id }}-${{ github.run_attempt }}"
        self.assertEqual(text.count(market_name), 1)
        self.assertEqual(text.count(candidate_name), 1)
        self.assertIn("Upload release-plan candidate", text)
        self.assertIn("Upload market publication bundle", text)
        self.assertGreaterEqual(text.count("retention-days: 7"), 2)
        self.assertNotIn("secrets.", text)
        self.assertNotIn("Dispatch plugin directory", text)
        self.assertNotIn("publish-plugin-directory-v2.yml/dispatches", text)
        self.assertNotIn("gh release", text)
        self.assertNotIn(".tplugin", text)
        self.assertNotIn("package-plugin.py", text)

    def test_empty_policy_short_circuits_java_but_still_emits_candidate(self):
        text = WORKFLOW.read_text()
        guard = "steps.policy.outputs.eligible != '0'"
        for step in ("Set up Java", "Validate and build eligible", "Stage all eligible"):
            index = text.index(step)
            self.assertIn(guard, text[index : index + 800])
        candidate_index = text.index("Generate deterministic release candidate")
        self.assertGreater(candidate_index, text.index("Validate store eligibility policy"))
        self.assertNotIn(guard, text[candidate_index : candidate_index + 200])

    def test_workflow_does_not_build_extra_gates(self):
        text = WORKFLOW.read_text()
        self.assertNotIn("checkRelease", text)
        self.assertNotIn("checkIntegration", text)

    def test_workflow_attests_staged_plugin_jars_with_scoped_job_permissions(self):
        yaml = __import__("yaml")
        doc = yaml.safe_load(WORKFLOW.read_text(encoding="utf-8"))
        self.assertEqual(doc["permissions"], {"contents": "read"})
        job = doc["jobs"]["build-plugin-candidate"]
        self.assertEqual(
            job["permissions"],
            {
                "contents": "read",
                "attestations": "write",
                "id-token": "write",
            },
        )
        steps = job["steps"]
        stage_idx = next(i for i, step in enumerate(steps) if step.get("id") == "market")
        attest_idx = next(
            i
            for i, step in enumerate(steps)
            if str(step.get("uses", "")).startswith("actions/attest-build-provenance@")
        )
        upload_candidate_idx = next(
            i for i, step in enumerate(steps) if step.get("name") == "Upload release-plan candidate"
        )
        upload_market_idx = next(
            i
            for i, step in enumerate(steps)
            if step.get("name") == "Upload market publication bundle"
        )
        self.assertLess(stage_idx, attest_idx)
        self.assertLess(attest_idx, upload_candidate_idx)
        self.assertLess(attest_idx, upload_market_idx)
        attest_step = steps[attest_idx]
        self.assertRegex(
            attest_step["uses"],
            r"^actions/attest-build-provenance@[0-9a-f]{40}$",
        )
        self.assertEqual(
            attest_step.get("if"),
            "steps.market.outputs.staged != '0' && steps.market.outputs.staged != ''",
        )
        self.assertEqual(
            attest_step["with"]["subject-path"],
            "build/market-release/*.jar",
        )
        stage_run = steps[stage_idx].get("run", "")
        self.assertIn("--allow-partial", stage_run)
        self.assertIn("--report-json build/market-release-report.json", stage_run)
        self.assertIn("skipped=", stage_run)
        self.assertIn("GITHUB_STEP_SUMMARY", stage_run)


if __name__ == "__main__":
    unittest.main()
