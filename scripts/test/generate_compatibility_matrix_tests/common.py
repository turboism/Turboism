#!/usr/bin/env python3
"""Synthetic-tree fixtures for the compatibility matrix generator."""

from __future__ import annotations

import importlib.util
import json
import tempfile as tempfile
import textwrap as textwrap
import unittest as unittest
from pathlib import Path

from scripts.test.reviewed_releases_fixture import table

ROOT = Path(__file__).resolve().parents[3]
SCRIPT = ROOT / "scripts/generate_compatibility_matrix.py"
SPEC = importlib.util.spec_from_file_location("generate_compatibility_matrix", SCRIPT)
GEN = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(GEN)

VERSIONS = ("5.0.00", "5.1.00", "5.2.00")

HOST_ARTIFACTS = table(["5.0.00", "5.1.00", "5.2.00"])

CONTRACT = """
package dev.turboism.mesh;
import java.util.Set;
public final class MeshToolSessionSelectorContract {
    public static final String CAPABILITY_ID = "cubism.mesh-tool.session";
    public static final Set<String> SUPPORTED_VERSIONS = Set.of("5.0.00", "5.2.00");
}
"""

SDK_BOUNDARY_CAPABILITIES = json.dumps(
    {
        "format": "turboism.sdk-boundary-capabilities/v1",
        "schemaVersion": 1,
        "requiredCapabilities": {
            "dev.turboism.sdk.cubism.command.EditorCommandService": ["cubism.editor-ui.top-menu"],
            "dev.turboism.sdk.cubism.model.ModelTextures": ["cubism.editor-model.texture.read"],
            "dev.turboism.sdk.cubism.write.WriteService": ["cubism.editor-model.write"],
        },
        "methodCapabilities": [
            {
                "owner": "dev.turboism.sdk.cubism.command.EditorCommandService",
                "method": "execute",
                "parameterTypes": ["dev.turboism.sdk.cubism.command.EditorFileCommandRequest"],
                "capabilities": ["cubism.editor-ui.file-commands"],
            },
            {
                "owner": "dev.turboism.sdk.cubism.command.EditorCommandService",
                "method": "isAvailable",
                "parameterTypes": [],
                "capabilities": [],
            },
        ],
        "textureWrite": {
            "owner": "dev.turboism.sdk.cubism.model.ModelTextures",
            "capability": "cubism.editor-model.texture.write",
            "methods": ["addTextureAtlas", "removeTextureAtlas"],
        },
    },
    indent=2,
)

SDK_FACADE = """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
public interface CubismFacade {
    @CubismEditor(from = "5.1.00")
    default Svc svc() { return null; }
    @CubismEditor({"5.0.00", "5.1.00", "5.2.00"})
    default ReadService reads() { return null; }
}
"""

SDK_SVC = """
package dev.turboism.sdk.cubism;
import dev.turboism.sdk.CubismEditor;
@CubismEditor
public interface Svc {
}
"""

COMMAND_ENUM = """
package dev.turboism.sdk.cubism.command;
import java.util.Set;
public enum EditorCommand {
    EVERYWHERE(Set.of(
            "5.0.00", "5.1.00", "5.2.00")),
    LATE_ONLY(Set.of("5.2.00")),
    DEAD(Set.of());
}
"""

PLUGIN_DESCRIPTOR = json.dumps(
    {
        "format": "turboism.plugin.meta",
        "schemaVersion": 3,
        "id": "dev.turboism.plugin.toy",
        "name": "Toy Plugin",
        "version": "0.1.0",
        "capabilities": ["cubism.clipmask.read", "cubism.mesh.custom-tools"],
        "permissions": [],
        "environment": {"requiresCubism": True, "ui": "swing"},
    }
)

PLUGIN_JAVA = """
package dev.turboism.plugin.toy;
import dev.turboism.sdk.cubism.Svc;
public final class ToyPlugin {
    void run(CubismContext context) {
        context.cubism().svc();
    }
}
"""

README_EN = """---
pluginId: dev.turboism.plugin.toy
---

# Toy Plugin

## What it does

Things.

## Requirements and compatibility

- Turboism API: `[0.67.0,1.0.0)`.

## Install and enable
"""

README_ZH = README_EN.replace("## Requirements and compatibility", "## 要求与兼容性").replace(
    "# Toy Plugin", "# 玩具插件"
)
README_JA = README_EN.replace("## Requirements and compatibility", "## 要件と互換性").replace(
    "# Toy Plugin", "# トイプラグイン"
)


def _verification_record(version: str, family: str, caps: list[str]) -> str:
    return json.dumps(
        {
            "format": "turboism.static.verification.record",
            "schemaVersion": 1,
            "verificationId": f"cubism-{version}.{family}.static",
            "adapterSliceId": f"adapter.{family}",
            "capabilityIds": caps,
            "cubismVersion": version,
            "status": "VERIFIED_STATIC",
            "selectors": [],
        }
    )


def _write(root: Path, rel: str, content: str) -> None:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def build_tree(root: Path) -> None:
    _write(
        root,
        "compatibility/cubism/reviewed-releases.json",
        HOST_ARTIFACTS,
    )
    records = {
        "clipmask": ["cubism.clipmask.read"],
        "editor-model": [
            "cubism.editor-model.read",
            "cubism.mesh-tool.session",
            "ui.mesh-toolbar.contribute",
        ],
    }
    for version in VERSIONS:
        for family, caps in records.items():
            _write(
                root,
                f"build/generated/verification/cubism-{version}-{family}.json",
                _verification_record(version, family, caps),
            )
    _write(
        root,
        "build/generated/verification/cubism-5.2.00-extra.json",
        _verification_record("5.2.00", "extra", ["cubism.editor-model.write"]),
    )
    for family in ("clipmask", "editor-model"):
        _write(
            root,
            f"scripts/verification-sources/families/{family}.json",
            json.dumps(
                {
                    "format": "turboism.verification-source-family/v1",
                    "family": family,
                    "records": [f"cubism-{v}-{family}.json" for v in VERSIONS],
                }
            ),
        )
    _write(
        root,
        "scripts/verification-sources/templates/dev/turboism/mapping/verification/"
        "selector/MeshToolSessionSelectorContract.java",
        CONTRACT,
    )
    _write(root, GEN.SDK_BOUNDARY_CAPABILITIES.as_posix(), SDK_BOUNDARY_CAPABILITIES)
    _write(
        root,
        "sdk/src/main/java/dev/turboism/sdk/cubism/CubismFacade.java",
        SDK_FACADE,
    )
    _write(root, "sdk/src/main/java/dev/turboism/sdk/cubism/Svc.java", SDK_SVC)
    _write(
        root,
        "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java",
        COMMAND_ENUM,
    )
    module = "plugins/toy"
    _write(root, f"{module}/{GEN.PLUGIN_DESCRIPTOR.as_posix()}", PLUGIN_DESCRIPTOR)
    _write(
        root,
        f"{module}/src/main/java/dev/turboism/plugin/toy/ToyPlugin.java",
        PLUGIN_JAVA,
    )
    _write(root, f"{module}/README.md", README_EN)
    _write(root, f"{module}/README_zh.md", README_ZH)
    _write(root, f"{module}/README_ja.md", README_JA)
    _write(
        root,
        "scripts/version-monotonicity-exceptions.json",
        json.dumps(
            {
                "format": "turboism.version-monotonicity-exceptions/v1",
                "exceptions": [
                    {
                        "kind": "java-set",
                        "path": "runtime/src/main/java/example/Contract.java",
                        "site": "5.0.00,5.2.00",
                        "missing": ["5.1.00"],
                        "reason": "Contract admits only 5.2.00; fix in flight.",
                        "pending": "gap-fixture",
                    }
                ],
            }
        ),
    )
    _write(
        root,
        "compatibility/cubism/official-feature-timeline.json",
        json.dumps(
            {
                "format": "turboism.official-feature-timeline/v1",
                "features": [
                    {
                        "id": "late-feature",
                        "introducedIn": "5.2.00",
                        "nameZh": "晚期功能",
                        "nameEn": "Late feature",
                        "url": "https://example.com/late",
                        "relatedCommands": ["EditorCommand.LATE_ONLY"],
                    }
                ],
            }
        ),
    )
    _write(
        root,
        "compatibility/cubism/version-boundaries.json",
        json.dumps(
            {
                "format": "turboism.version-boundaries/v1",
                "boundaries": [
                    {
                        "id": "command:LATE_ONLY",
                        "absentOn": ["5.0.00", "5.1.00"],
                        "reason": "LATE_ONLY added in 5.2.00",
                        "source": "official timeline",
                        "officialSource": {
                            "version": "5.2.00",
                            "url": "https://example.com/late",
                        },
                    }
                ],
            }
        ),
    )
    _write(
        root,
        "validation/cubism-version-matrix/campaign-jobs.json",
        json.dumps(
            {
                "jobs": [
                    {
                        "task": "toy",
                        "version": "5.0.00",
                        "status": "FINAL",
                        "result": {
                            "terminalState": "succeeded",
                            "validationStatus": "PASS",
                        },
                    },
                    {
                        "task": "toy",
                        "version": "5.10.0",
                        "status": "FINAL",
                        "terminalState": "failed",
                    },
                    {
                        "task": "toy",
                        "version": "5.2.00",
                        "status": "CANCELLED",
                    },
                ]
            }
        ),
    )
    GEN.TASK_PLUGIN_ALIASES.setdefault("toy", "toy")
