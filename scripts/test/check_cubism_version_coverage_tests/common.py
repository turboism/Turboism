#!/usr/bin/env python3
"""Unit tests for scripts/check_cubism_version_coverage.py."""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
SCRIPTS_DIR = REPO_ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from check_cubism_version_coverage import (
    check_cubism_version_coverage as check_cubism_version_coverage,
)


def _write_json(path: Path, data: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def _build_synthetic_jar(
    target_jar: Path, java_source: str, class_rel_path: str
) -> tuple[str, int]:
    """Compile a minimal Java class with javac and package it into target_jar."""
    target_jar.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as build_dir:
        build_root = Path(build_dir)
        src_file = build_root / "src" / class_rel_path.replace(".class", ".java")
        out_dir = build_root / "classes"
        src_file.parent.mkdir(parents=True, exist_ok=True)
        out_dir.mkdir(parents=True, exist_ok=True)
        src_file.write_text(java_source, encoding="utf-8")
        subprocess.run(
            ["javac", "-d", str(out_dir), str(src_file)],
            check=True,
            capture_output=True,
            text=True,
        )
        with zipfile.ZipFile(target_jar, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for class_file in sorted(out_dir.rglob("*.class")):
                zf.write(class_file, class_file.relative_to(out_dir).as_posix())
    raw = target_jar.read_bytes()
    return hashlib.sha256(raw).hexdigest(), len(raw)


def _create_synthetic_repo(
    root: Path,
    *,
    with_jars: bool = False,
    jar_dir: Path | None = None,
) -> Path | None:
    """Create a minimal valid 2-version (5.0.00, 5.1.00) repo fixture."""
    java_source = (
        "package com.live2d.cubism.demo;\n"
        "public class HostTarget {\n"
        "    public int counter;\n"
        "    public void ping(int value) {\n"
        "        this.counter = value;\n"
        "    }\n"
        "}\n"
    )
    sha_50 = "a" * 64
    size_50 = 1000
    sha_51 = "b" * 64
    size_51 = 2000

    actual_jar_dir = jar_dir
    if with_jars:
        if actual_jar_dir is None:
            actual_jar_dir = root / "cubism-ref"
        sha_50, size_50 = _build_synthetic_jar(
            actual_jar_dir / "5.0.00" / "Live2D_Cubism.jar",
            java_source,
            "com/live2d/cubism/demo/HostTarget.class",
        )
        sha_51, size_51 = _build_synthetic_jar(
            actual_jar_dir / "5.1.00" / "Live2D_Cubism.jar",
            java_source.replace(
                "public int counter;",
                "public int counter;\n    public static final int VERSION_TAG = 51;",
            ),
            "com/live2d/cubism/demo/HostTarget.class",
        )

    _write_json(
        root / "compatibility/cubism/reviewed-releases.json",
        {
            "format": "turboism.reviewed-releases/v1",
            "releases": [
                {
                    "version": "5.0.00",
                    "build": 500000005,
                    "artifact": {
                        "name": "Live2D_Cubism.jar",
                        "size": size_50,
                        "sha256": sha_50,
                    },
                    "core": {"major": 5, "minor": 0, "patch": 0},
                    "fullRuntime": True,
                    "hostLabel": "Live2D Cubism 5.0.00",
                },
                {
                    "version": "5.1.00",
                    "build": 501000000,
                    "artifact": {
                        "name": "Live2D_Cubism.jar",
                        "size": size_51,
                        "sha256": sha_51,
                    },
                    "core": {"major": 5, "minor": 1, "patch": 0},
                    "fullRuntime": True,
                    "hostLabel": "Live2D Cubism 5.1.00",
                },
            ],
        },
    )

    _write_json(
        root / "compatibility/cubism/version-boundaries.json",
        {
            "format": "turboism.version-boundaries/v1",
            "boundaries": [
                {
                    "id": "feature-since-5.1",
                    "absentOn": ["5.0.00"],
                    "presentFrom": "5.1.00",
                }
            ],
        },
    )

    _write_json(
        root / "scripts/cubism-version-coverage-boundaries.json",
        {
            "format": "turboism.cubism-version-coverage-boundaries/v1",
            "families": {
                "gated-feature": {
                    "introducedIn": "5.1.00",
                    "boundaryIds": ["feature-since-5.1"],
                    "rationale": "Feature added in Cubism 5.1.00.",
                }
            },
        },
    )

    def _make_family(
        family: str, versions_spec: str, selectors_in: list[dict], release_map: dict
    ) -> dict:
        key_order = [
            "mappingId",
            "alias",
            "kind",
            "ownerInternalName",
            "memberName",
            "descriptor",
            "requiredAccessFlags",
            "forbiddenAccessFlags",
            "status",
        ]
        wrapped_selectors = [
            {
                "base": sel,
                "keyOrder": key_order,
                "versions": versions_spec,
                "mappingId": [{"versions": versions_spec, "id": f"{family}.{i}"}],
            }
            for i, sel in enumerate(selectors_in)
        ]
        return {
            "format": "turboism.verification-family/v1",
            "family": family,
            "base": {
                "format": "turboism.static.verification.record",
                "schemaVersion": 1,
                "adapterSliceId": f"adapter.cubism.{family}",
                "status": "VERIFIED_STATIC",
            },
            "fieldRanges": [],
            "artifactRanges": [],
            "selectors": wrapped_selectors,
            "selectorOrder": [{"versions": versions_spec, "value": list(range(len(selectors_in)))}],
            "layouts": [
                {
                    "versions": versions_spec,
                    "value": {
                        "keyOrder": [
                            "format",
                            "schemaVersion",
                            "verificationId",
                            "adapterSliceId",
                            "cubismVersion",
                            "profileId",
                            "artifact",
                            "evidencePath",
                            "status",
                            "verifiedAt",
                            "selectors",
                        ],
                        "artifactKeyOrder": ["name", "size", "sha256"],
                        "indent": 2,
                        "fieldStyle": {},
                        "duplicateValues": {},
                    },
                }
            ],
            "releases": release_map,
        }

    base_selectors = [
        {
            "alias": "host.target.class",
            "kind": "class",
            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
            "memberName": None,
            "descriptor": None,
            "requiredAccessFlags": 1,
            "forbiddenAccessFlags": 0,
            "status": "VERIFIED_STATIC",
        },
        {
            "alias": "host.target.ping",
            "kind": "method",
            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
            "memberName": "ping",
            "descriptor": "(I)V",
            "requiredAccessFlags": 1,
            "forbiddenAccessFlags": 0,
            "status": "VERIFIED_STATIC",
        },
        {
            "alias": "host.target.counter",
            "kind": "field",
            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
            "memberName": "counter",
            "descriptor": "I",
            "requiredAccessFlags": 1,
            "forbiddenAccessFlags": 0,
            "status": "VERIFIED_STATIC",
        },
    ]

    _write_json(
        root / "compatibility/cubism/verification-src/core-slice.json",
        _make_family(
            "core-slice",
            "5.0.00-5.1.00",
            base_selectors,
            {
                "5.0.00": {"verifiedAt": "2026-01-01T00:00:00Z"},
                "5.1.00": {"verifiedAt": "2026-01-02T00:00:00Z"},
            },
        ),
    )

    _write_json(
        root / "compatibility/cubism/verification-src/gated-feature.json",
        _make_family(
            "gated-feature",
            "5.1.00",
            base_selectors[:2],
            {
                "5.1.00": {"verifiedAt": "2026-01-02T00:00:00Z"},
            },
        ),
    )

    _write_json(
        root / "scripts/verification-sources/families/core-slice.json",
        {
            "records": [
                "cubism-5.0.00-core-slice.json",
                "cubism-5.1.00-core-slice.json",
            ]
        },
    )
    _write_json(
        root / "scripts/verification-sources/families/gated-feature.json",
        {
            "records": [
                "cubism-5.1.00-gated-feature.json",
            ]
        },
    )
    return actual_jar_dir


def _declare_capability_ids(path: Path, capability_ids: list[str]) -> None:
    """Declare top-level capabilityIds on a family base and keep its layout key order in sync."""
    doc = json.loads(path.read_text(encoding="utf-8"))
    doc["base"]["capabilityIds"] = capability_ids
    position = doc["layouts"][0]["value"]["keyOrder"].index("adapterSliceId") + 1
    for layout in doc["layouts"]:
        layout["value"]["keyOrder"].insert(position, "capabilityIds")
    _write_json(path, doc)


def _add_boundary(path: Path, entry: dict) -> None:
    doc = json.loads(path.read_text(encoding="utf-8"))
    doc["boundaries"].append(entry)
    _write_json(path, doc)


class CubismVersionCoverageBase(unittest.TestCase):
    pass
