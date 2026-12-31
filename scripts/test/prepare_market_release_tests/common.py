#!/usr/bin/env python3
"""Unit tests for the selected-plugin market staging CLI and workflow.

Covers the Java .properties subset, manifest/selection fail-closed rules,
staging determinism and atomicity, and static assertions on
.github/workflows/publish-selected-plugins.yml (empty short-circuit before
Java/Gradle/upload/secret/dispatch; no .tplugin, release creation, broad
permissions or Provider contents write).
"""

from __future__ import annotations

import hashlib as hashlib
import importlib.util
import json
import os as os
import shutil as shutil
import subprocess
import sys
import tempfile as tempfile
import unittest as unittest
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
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
