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

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPTS_DIR = REPO_ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from check_cubism_version_coverage import check_cubism_version_coverage  # noqa: E402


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


class CubismVersionCoverageTests(unittest.TestCase):
    def test_real_repository_passes_unconditional_coverage(self) -> None:
        failures, summary = check_cubism_version_coverage(REPO_ROOT)
        self.assertEqual(failures, [], f"unexpected failures: {failures}")
        self.assertGreaterEqual(int(summary["reviewedReleases"]), 21)
        self.assertGreaterEqual(int(summary["verificationSrcFamilies"]), 20)
        self.assertFalse(summary["jarsVerified"])

    def test_synthetic_fixture_passes_without_jars(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            failures, summary = check_cubism_version_coverage(root)
            self.assertEqual(failures, [])
            self.assertEqual(summary["reviewedReleases"], 2)
            self.assertEqual(summary["verificationSrcFamilies"], 2)
            self.assertEqual(summary["materializedRecords"], 3)
            self.assertFalse(summary["jarsVerified"])

    def test_missing_reviewed_version_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            src_path = root / "compatibility/cubism/verification-src/core-slice.json"
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            del doc["releases"]["5.0.00"]
            _write_json(src_path, doc)

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("incomplete version coverage" in f and "5.0.00" in f for f in failures),
                f"expected incomplete coverage failure, got: {failures}",
            )

    def test_unreviewed_version_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            src_path = root / "compatibility/cubism/verification-src/core-slice.json"
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            doc["releases"]["5.9.99"] = {"verifiedAt": "2026-01-03T00:00:00Z"}
            _write_json(src_path, doc)

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("unreviewed version(s)" in f and "5.9.99" in f for f in failures),
                f"expected unreviewed version failure, got: {failures}",
            )

    def test_non_verified_static_record_and_selector_status_fail(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            src_path = root / "compatibility/cubism/verification-src/core-slice.json"
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            doc["base"]["status"] = "DRAFT"
            doc["selectors"][0]["base"]["status"] = "UNVERIFIED"
            _write_json(src_path, doc)

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("record status must be 'VERIFIED_STATIC'" in f for f in failures),
                f"expected record status failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "selector 'host.target.class' status must be 'VERIFIED_STATIC'" in f
                    for f in failures
                ),
                f"expected selector status failure, got: {failures}",
            )

    def test_missing_verified_at_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            src_path = root / "compatibility/cubism/verification-src/core-slice.json"
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            doc["releases"]["5.1.00"] = {}
            _write_json(src_path, doc)

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("missing a verifiedAt timestamp" in f for f in failures),
                f"expected verifiedAt failure, got: {failures}",
            )

    def test_stale_and_unproven_boundaries_fail_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            # 1) Stale boundary: family already covers 5.0.00
            gated_path = root / "compatibility/cubism/verification-src/gated-feature.json"
            doc = json.loads(gated_path.read_text(encoding="utf-8"))
            doc["releases"]["5.0.00"] = {"verifiedAt": "2026-01-01T00:00:00Z"}
            _write_json(gated_path, doc)
            # 2) Unused boundary entry for nonexistent family
            cb_path = root / "scripts/cubism-version-coverage-boundaries.json"
            cb = json.loads(cb_path.read_text(encoding="utf-8"))
            cb["families"]["nonexistent"] = {
                "introducedIn": "5.1.00",
                "boundaryIds": ["feature-since-5.1"],
                "rationale": "Stale entry.",
            }
            _write_json(cb_path, cb)

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("stale boundary for 'gated-feature'" in f for f in failures),
                f"expected stale boundary failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "stale boundary entry for missing verification-src family 'nonexistent'" in f
                    for f in failures
                ),
                f"expected missing-family boundary failure, got: {failures}",
            )

    def test_unproven_boundary_id_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            vb_path = root / "compatibility/cubism/version-boundaries.json"
            _write_json(
                vb_path,
                {
                    "format": "turboism.version-boundaries/v1",
                    "boundaries": [
                        {
                            "id": "feature-since-5.1",
                            "absentOn": [],
                            "presentFrom": "5.1.00",
                        }
                    ],
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("does not prove absence of 'gated-feature' on 5.0.00" in f for f in failures),
                f"expected unproven boundary failure, got: {failures}",
            )

    def test_verified_capability_still_declared_absent_fails_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            _declare_capability_ids(
                root / "compatibility/cubism/verification-src/core-slice.json",
                ["fixture.capability.core"],
            )
            _add_boundary(
                root / "compatibility/cubism/version-boundaries.json",
                {"id": "fixture.capability.core", "absentOn": ["5.1.00"]},
            )

            failures, _ = check_cubism_version_coverage(root)
            self.assertEqual(len(failures), 1, f"expected one reverse-check failure: {failures}")
            self.assertIn("capabilityId 'fixture.capability.core'", failures[0])
            self.assertIn("verification family 'core-slice'", failures[0])
            self.assertIn("VERIFIED_STATIC on 5.1.00", failures[0])

    def test_capability_versions_aggregate_across_families(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            shared = ["fixture.capability.shared"]
            _declare_capability_ids(
                root / "compatibility/cubism/verification-src/core-slice.json", shared
            )
            _declare_capability_ids(
                root / "compatibility/cubism/verification-src/gated-feature.json",
                shared,
            )
            _add_boundary(
                root / "compatibility/cubism/version-boundaries.json",
                {"id": "fixture.capability.shared", "absentOn": ["5.0.00", "5.1.00"]},
            )

            failures, _ = check_cubism_version_coverage(root)
            self.assertEqual(len(failures), 1, f"expected one reverse-check failure: {failures}")
            self.assertIn("verification family 'core-slice', 'gated-feature'", failures[0])
            self.assertIn("VERIFIED_STATIC on 5.0.00, 5.1.00", failures[0])

    def test_absent_on_outside_verified_versions_passes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            # Mirrors the introducedIn boundaries for integration-external-app and
            # host-conflict-polygons: the omitted versions carry no verified record.
            _declare_capability_ids(
                root / "compatibility/cubism/verification-src/gated-feature.json",
                ["fixture.capability.late"],
            )
            _add_boundary(
                root / "compatibility/cubism/version-boundaries.json",
                {
                    "id": "fixture.capability.late",
                    "absentOn": ["5.0.00"],
                    "presentFrom": "5.1.00",
                },
            )

            failures, _ = check_cubism_version_coverage(root)
            self.assertEqual(failures, [], f"unexpected reverse-check failure: {failures}")

    def test_non_verified_static_record_skips_reverse_check(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            src_path = root / "compatibility/cubism/verification-src/core-slice.json"
            _declare_capability_ids(src_path, ["fixture.capability.draft"])
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            doc["base"]["status"] = "DRAFT"
            _write_json(src_path, doc)
            _add_boundary(
                root / "compatibility/cubism/version-boundaries.json",
                {"id": "fixture.capability.draft", "absentOn": ["5.1.00"]},
            )

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("record status must be 'VERIFIED_STATIC'" in f for f in failures),
                f"expected record status failure, got: {failures}",
            )
            self.assertFalse(
                any("capabilityId 'fixture.capability.draft'" in f for f in failures),
                f"draft records must not reach the reverse check: {failures}",
            )

    def test_family_binding_drift_and_unbound_slice_fail(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            _write_json(
                root / "scripts/verification-sources/families/core-slice.json",
                {"records": ["cubism-5.1.00-core-slice.json"]},
            )
            (root / "scripts/verification-sources/families/gated-feature.json").unlink()

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any("missing bound reviewed version(s): 5.0.00" in f for f in failures),
                f"expected family drift failure, got: {failures}",
            )
            self.assertTrue(
                any("not bound by any family" in f and "gated-feature" in f for f in failures),
                f"expected unbound slice failure, got: {failures}",
            )

    def test_require_jars_without_directory_fails_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            failures, summary = check_cubism_version_coverage(
                root, cubism_ref=None, require_jars=True
            )
            self.assertFalse(summary["jarsVerified"])
            self.assertTrue(
                any("static JAR verification required" in f for f in failures),
                f"expected require-jars failure, got: {failures}",
            )

    def test_static_jar_verification_passes_on_matching_bytecode(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            jar_dir = _create_synthetic_repo(root, with_jars=True)
            failures, summary = check_cubism_version_coverage(
                root,
                cubism_ref=jar_dir,
                require_jars=True,
            )
            self.assertEqual(failures, [], f"unexpected JAR verification failures: {failures}")
            self.assertTrue(summary["jarsVerified"])
            self.assertEqual(summary["recordsChecked"], 3)
            self.assertEqual(summary["selectorsChecked"], 8)

    def test_static_jar_verification_rejects_corrupt_jar_and_bad_selector(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            jar_dir = _create_synthetic_repo(root, with_jars=True)
            assert jar_dir is not None

            # Corrupt 5.0.00 JAR bytes (triggers size/sha256 mismatch)
            jar_50 = jar_dir / "5.0.00" / "Live2D_Cubism.jar"
            jar_50.write_bytes(jar_50.read_bytes() + b"\x00")

            # Break a selector descriptor on 5.1.00 (triggers bytecode selector failure)
            src_path = root / "compatibility/cubism/verification-src/gated-feature.json"
            doc = json.loads(src_path.read_text(encoding="utf-8"))
            doc["selectors"][1]["base"]["descriptor"] = "(Ljava/lang/String;)V"
            _write_json(src_path, doc)

            failures, summary = check_cubism_version_coverage(
                root,
                cubism_ref=jar_dir,
                require_jars=True,
            )
            self.assertTrue(summary["jarsVerified"])
            self.assertTrue(
                any(
                    "host artifact identity mismatch for 5.0.00/Live2D_Cubism.jar" in f
                    for f in failures
                ),
                f"expected JAR hash mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "failed static JAR verification on 5.1.00/Live2D_Cubism.jar" in f
                    for f in failures
                ),
                f"expected static selector failure, got: {failures}",
            )

    def test_static_jar_verification_verifies_companion_artifacts_and_fails_closed(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            jar_dir = _create_synthetic_repo(root, with_jars=True)
            assert jar_dir is not None

            comp_source = (
                "package com.live2d.sdk.cubism.core;\n"
                "public class CompanionSample {\n"
                '    public String getId() { return "id"; }\n'
                "}\n"
            )
            comp_50_sha, comp_50_size = _build_synthetic_jar(
                jar_dir / "5.0.00" / "Live2DCubismCore.jar",
                comp_source,
                "com/live2d/sdk/cubism/core/CompanionSample.class",
            )
            comp_51_sha, comp_51_size = _build_synthetic_jar(
                jar_dir / "5.1.00" / "Live2DCubismCore.jar",
                comp_source,
                "com/live2d/sdk/cubism/core/CompanionSample.class",
            )

            releases_path = root / "compatibility/cubism/reviewed-releases.json"
            releases_doc = json.loads(releases_path.read_text(encoding="utf-8"))
            releases_doc["releases"][0]["companionArtifacts"] = [
                {
                    "name": "Live2DCubismCore.jar",
                    "size": comp_50_size,
                    "sha256": comp_50_sha,
                }
            ]
            releases_doc["releases"][1]["companionArtifacts"] = [
                {
                    "name": "Live2DCubismCore.jar",
                    "size": comp_51_size,
                    "sha256": comp_51_sha,
                }
            ]
            _write_json(releases_path, releases_doc)

            # Matching companion JARs pass
            failures, summary = check_cubism_version_coverage(
                root, cubism_ref=jar_dir, require_jars=True
            )
            self.assertEqual(failures, [], f"unexpected failures with valid companions: {failures}")
            self.assertTrue(summary["jarsVerified"])

            # Corrupt 5.0.00 companion JAR and delete 5.1.00 companion JAR -> both fail closed
            comp_50_path = jar_dir / "5.0.00" / "Live2DCubismCore.jar"
            comp_50_path.write_bytes(comp_50_path.read_bytes() + b"\x01")
            (jar_dir / "5.1.00" / "Live2DCubismCore.jar").unlink()

            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any(
                    "companion host artifact identity mismatch for 5.0.00/Live2DCubismCore.jar" in f
                    for f in failures
                ),
                f"expected companion identity mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "missing companion host artifact JAR for reviewed release 5.1.00" in f
                    and "Live2DCubismCore.jar" in f
                    for f in failures
                ),
                f"expected missing companion JAR failure, got: {failures}",
            )

    def test_selector_contracts_catch_generic_mismatch_non_null_and_modal_ui(
        self,
    ) -> None:
        """Bytecode contract gate catches generic erasure mismatch, undeclared Kotlin non-null, and modal UI."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "repo"
            jar_dir = Path(tmp) / "cubism-ref"
            _create_synthetic_repo(root, with_jars=True, jar_dir=jar_dir)

            # Build synthetic JARs with:
            # 1) A generic List<LinkedSound> method (via 1-hop static bridge)
            # 2) A Kotlin Intrinsics.checkNotNullParameter call on param 1
            # 3) A modal method referencing SceneImportSettingUI and UUOption
            sources = {
                "kotlin/jvm/internal/Intrinsics.java": (
                    "package kotlin.jvm.internal;\n"
                    "public final class Intrinsics {\n"
                    "    public static void checkNotNullParameter(Object v, String name) {\n"
                    "        if (v == null) throw new NullPointerException(name);\n"
                    "    }\n"
                    "}\n"
                ),
                "com/live2d/cubism/doc/animation/ui/inportScene/SceneImportSettingUI.java": (
                    "package com.live2d.cubism.doc.animation.ui.inportScene;\n"
                    "public final class SceneImportSettingUI {}\n"
                ),
                "com/live2d/util/UUOption.java": (
                    "package com.live2d.util;\n"
                    "public final class UUOption { public static final UUOption a = new UUOption(); }\n"
                ),
                "com/live2d/cubism/demo/LinkedSound.java": (
                    "package com.live2d.cubism.demo;\npublic final class LinkedSound {}\n"
                ),
                "com/live2d/cubism/demo/HostTarget.java": (
                    "package com.live2d.cubism.demo;\n"
                    "import java.util.List;\n"
                    "import kotlin.jvm.internal.Intrinsics;\n"
                    "import com.live2d.cubism.doc.animation.ui.inportScene.SceneImportSettingUI;\n"
                    "import com.live2d.util.UUOption;\n"
                    "public class HostTarget {\n"
                    "    public int counter;\n"
                    "    public void ping(int value) { this.counter = value; }\n"
                    "    private void createSoundsImpl(List<? extends LinkedSound> sounds) {}\n"
                    "    public static void createSoundsBridge(HostTarget self, List sounds) {\n"
                    "        self.createSoundsImpl(sounds);\n"
                    "    }\n"
                    "    public void requireSecondParam(Object a, Object b) {\n"
                    '        Intrinsics.checkNotNullParameter(b, "b");\n'
                    "    }\n"
                    "    public void modalImport() {\n"
                    "        new SceneImportSettingUI();\n"
                    "        Object opt = UUOption.a;\n"
                    "    }\n"
                    "}\n"
                ),
            }

            def build_multi_jar(target: Path, marker: str) -> tuple[str, int]:
                with tempfile.TemporaryDirectory() as bd:
                    broot = Path(bd)
                    src_files = []
                    for rel, content in sources.items():
                        p = broot / "src" / rel
                        p.parent.mkdir(parents=True, exist_ok=True)
                        p.write_text(content, encoding="utf-8")
                        src_files.append(str(p))
                    out_dir = broot / "classes"
                    out_dir.mkdir()
                    subprocess.run(
                        ["javac", "-d", str(out_dir)] + src_files,
                        check=True,
                        capture_output=True,
                        text=True,
                    )
                    with zipfile.ZipFile(target, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                        for cf in sorted(out_dir.rglob("*.class")):
                            zf.write(cf, cf.relative_to(out_dir).as_posix())
                        zf.writestr("META-INF/version.txt", marker)
                raw = target.read_bytes()
                return hashlib.sha256(raw).hexdigest(), len(raw)

            sha_50, size_50 = build_multi_jar(jar_dir / "5.0.00" / "Live2D_Cubism.jar", "5.0.00")
            sha_51, size_51 = build_multi_jar(jar_dir / "5.1.00" / "Live2D_Cubism.jar", "5.1.00")
            releases_path = root / "compatibility/cubism/reviewed-releases.json"
            releases_doc = json.loads(releases_path.read_text(encoding="utf-8"))
            releases_doc["releases"][0]["artifact"]["sha256"] = sha_50
            releases_doc["releases"][0]["artifact"]["size"] = size_50
            releases_doc["releases"][1]["artifact"]["sha256"] = sha_51
            releases_doc["releases"][1]["artifact"]["size"] = size_51
            _write_json(releases_path, releases_doc)

            ver_path = root / "compatibility/cubism/verification-src/core-slice.json"
            ver_doc = json.loads(ver_path.read_text(encoding="utf-8"))
            ko = ver_doc["selectors"][0]["keyOrder"]
            ver_doc["selectors"].extend(
                [
                    {
                        "base": {
                            "alias": "demo.create-sounds",
                            "kind": "method",
                            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
                            "memberName": "createSoundsBridge",
                            "descriptor": "(Lcom/live2d/cubism/demo/HostTarget;Ljava/util/List;)V",
                            "requiredAccessFlags": 9,
                            "forbiddenAccessFlags": 0,
                            "status": "VERIFIED_STATIC",
                        },
                        "keyOrder": ko,
                        "versions": "5.0.00-",
                        "mappingId": [{"versions": "5.0.00-", "id": "demo.02"}],
                    },
                    {
                        "base": {
                            "alias": "demo.require-second",
                            "kind": "method",
                            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
                            "memberName": "requireSecondParam",
                            "descriptor": "(Ljava/lang/Object;Ljava/lang/Object;)V",
                            "requiredAccessFlags": 1,
                            "forbiddenAccessFlags": 8,
                            "status": "VERIFIED_STATIC",
                        },
                        "keyOrder": ko,
                        "versions": "5.0.00-",
                        "mappingId": [{"versions": "5.0.00-", "id": "demo.03"}],
                    },
                    {
                        "base": {
                            "alias": "demo.modal-import",
                            "kind": "method",
                            "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
                            "memberName": "modalImport",
                            "descriptor": "()V",
                            "requiredAccessFlags": 1,
                            "forbiddenAccessFlags": 8,
                            "status": "VERIFIED_STATIC",
                        },
                        "keyOrder": ko,
                        "versions": "5.0.00-",
                        "mappingId": [{"versions": "5.0.00-", "id": "demo.04"}],
                    },
                ]
            )
            ver_doc["selectorOrder"] = [
                {"versions": "5.0.00-", "value": list(range(len(ver_doc["selectors"])))}
            ]
            _write_json(ver_path, ver_doc)

            # 1) Wrong generic element type, missing nonNullParamIndices, and nonModal=True on modal method -> all 3 caught!
            contracts_path = root / "compatibility/cubism/selector-contracts.json"
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.create-sounds": {
                            "genericParamElementTypes": {"1": "java/io/File"},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                        },
                        "demo.require-second": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                        },
                        "demo.modal-import": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                        },
                    },
                },
            )
            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any("generic param[1] element mismatch" in f for f in failures),
                f"expected generic param mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any("Kotlin non-null parameter mismatch" in f for f in failures),
                f"expected Kotlin non-null mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any("SceneImportSettingUI" in f and "UUOption" in f for f in failures),
                f"expected modal UI failure, got: {failures}",
            )

            # 2) Accurate contracts pass cleanly
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.create-sounds": {
                            "genericParamElementTypes": {"1": "com/live2d/cubism/demo/LinkedSound"},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                        },
                        "demo.require-second": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [1],
                            "nonModal": True,
                        },
                    },
                },
            )
            failures, summary = check_cubism_version_coverage(
                root, cubism_ref=jar_dir, require_jars=True
            )
            self.assertEqual(failures, [], f"expected accurate contracts to pass, got: {failures}")
            self.assertTrue(summary["jarsVerified"])

    def test_sidecar_bindings_rejects_illegal_prefix_and_malformed_structured_kinds(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root, with_jars=False)

            # Valid sidecar bindings with allowlisted prefix + class_suffix + descriptor_fragment pass
            _write_json(
                root / "scripts/verification-sources/host-table-member-bindings.json",
                {
                    "format": "turboism.host-table-member-bindings/v1",
                    "schemaVersion": 1,
                    "tables": {
                        "off-canvas-background.json": {
                            "appearanceSettingsPackage": {"kind": "prefix"},
                        },
                        "parameter-point-context-menu.json": {
                            "contextSuffix": {
                                "kind": "class_suffix",
                                "base": "@value:owner",
                            },
                            "methodDescriptorSuffix": {
                                "kind": "descriptor_fragment",
                                "owner": "@value:owner",
                                "memberKind": "method",
                            },
                        },
                    },
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertEqual(failures, [], f"unexpected failures for valid sidecar: {failures}")

            # Illegal kind="prefix" on obfuscated fragment, missing base on class_suffix,
            # and missing owner on descriptor_fragment fail closed
            _write_json(
                root / "scripts/verification-sources/host-table-member-bindings.json",
                {
                    "format": "turboism.host-table-member-bindings/v1",
                    "schemaVersion": 1,
                    "tables": {
                        "parameter-point-context-menu.json": {
                            "contextSuffix": {"kind": "prefix"},
                            "badSuffix": {"kind": "class_suffix"},
                            "badFrag": {
                                "kind": "descriptor_fragment",
                                "memberKind": "method",
                            },
                        },
                    },
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "parameter-point-context-menu.json#contextSuffix" in f
                    and "forbidden kind='prefix'" in f
                    for f in failures
                ),
                f"expected forbidden prefix failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "parameter-point-context-menu.json#badSuffix" in f
                    and "requires a non-blank 'base'" in f
                    for f in failures
                ),
                f"expected missing base failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "parameter-point-context-menu.json#badFrag" in f
                    and "requires non-blank 'owner' or 'owners'" in f
                    for f in failures
                ),
                f"expected missing owner failure, got: {failures}",
            )

            # CLI returns non-zero exit code when illegal kind="prefix" is present
            cli = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS_DIR / "check_cubism_version_coverage.py"),
                    str(root),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(cli.returncode, 0, f"expected non-zero CLI exit: {cli.stdout}")
            self.assertIn("forbidden kind='prefix'", cli.stdout)

    def test_orphan_host_mapping_resources_fail_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            java_file = root / "runtime/src/main/java/dev/turboism/Sample.java"
            java_file.parent.mkdir(parents=True, exist_ok=True)
            java_file.write_text(
                'class Sample { String a = "referenced-table"; String b = "referenced-binding"; }\n',
                encoding="utf-8",
            )
            tc_dir = root / "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
            hb_dir = root / "runtime/src/main/resources/dev/turboism/mapping/host-bindings"
            tc_dir.mkdir(parents=True, exist_ok=True)
            hb_dir.mkdir(parents=True, exist_ok=True)
            _write_json(tc_dir / "referenced-table.json", {"default": []})
            _write_json(tc_dir / "orphan-table.json", {"default": []})
            _write_json(hb_dir / "referenced-binding.json", {"classes": {}})
            _write_json(hb_dir / "orphan-binding.json", {"classes": {}})

            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "orphan-table.json" in f and "orphaned target-classes table" in f
                    for f in failures
                ),
                f"expected orphan target-classes failure, got: {failures}",
            )
            self.assertTrue(
                any(
                    "orphan-binding.json" in f and "orphaned host-bindings table" in f
                    for f in failures
                ),
                f"expected orphan host-bindings failure, got: {failures}",
            )
            self.assertFalse(
                any(
                    "referenced-table.json" in f or "referenced-binding.json" in f for f in failures
                ),
                f"referenced tables should not fail orphan gate: {failures}",
            )

    def test_selector_contracts_catch_descriptor_prefix_and_tableswitch_bounds(
        self,
    ) -> None:
        """Bytecode contract gate catches descriptor prefix and tableswitch mode-bound drift."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "repo"
            jar_dir = Path(tmp) / "cubism-ref"
            _create_synthetic_repo(root, with_jars=True, jar_dir=jar_dir)

            java_source = (
                "package com.live2d.cubism.demo;\n"
                "public class HostTarget {\n"
                "    public int counter;\n"
                "    public void ping(int value) { this.counter = value; }\n"
                "    public String exportMotion(Object doc, Object target, boolean workArea, int paramMode, int partMode) {\n"
                "        int acc = workArea ? 1 : 0;\n"
                "        switch (paramMode) {\n"
                "            case 1: acc += 10; break;\n"
                "            case 2: acc += 20; break;\n"
                "            case 3: acc += 30; break;\n"
                "            default: break;\n"
                "        }\n"
                "        switch (partMode) {\n"
                "            case 1: acc += 100; break;\n"
                "            case 2: acc += 200; break;\n"
                "            case 3: acc += 300; break;\n"
                "            default: break;\n"
                "        }\n"
                '        return doc + ":" + target + ":" + acc;\n'
                "    }\n"
                "}\n"
            )
            sha_50, size_50 = _build_synthetic_jar(
                jar_dir / "5.0.00" / "Live2D_Cubism.jar",
                java_source,
                "com/live2d/cubism/demo/HostTarget.class",
            )
            sha_51, size_51 = _build_synthetic_jar(
                jar_dir / "5.1.00" / "Live2D_Cubism.jar",
                java_source.replace(
                    "public int counter;", "public int counter;\n    public int v = 51;"
                ),
                "com/live2d/cubism/demo/HostTarget.class",
            )
            releases_path = root / "compatibility/cubism/reviewed-releases.json"
            releases_doc = json.loads(releases_path.read_text(encoding="utf-8"))
            releases_doc["releases"][0]["artifact"]["sha256"] = sha_50
            releases_doc["releases"][0]["artifact"]["size"] = size_50
            releases_doc["releases"][1]["artifact"]["sha256"] = sha_51
            releases_doc["releases"][1]["artifact"]["size"] = size_51
            _write_json(releases_path, releases_doc)

            ver_path = root / "compatibility/cubism/verification-src/core-slice.json"
            ver_doc = json.loads(ver_path.read_text(encoding="utf-8"))
            ko = ver_doc["selectors"][0]["keyOrder"]
            ver_doc["selectors"].append(
                {
                    "base": {
                        "alias": "demo.export-motion",
                        "kind": "method",
                        "ownerInternalName": "com/live2d/cubism/demo/HostTarget",
                        "memberName": "exportMotion",
                        "descriptor": "(Ljava/lang/Object;Ljava/lang/Object;ZII)Ljava/lang/String;",
                        "requiredAccessFlags": 1,
                        "forbiddenAccessFlags": 8,
                        "status": "VERIFIED_STATIC",
                    },
                    "keyOrder": ko,
                    "versions": "5.0.00-",
                    "mappingId": [{"versions": "5.0.00-", "id": "demo.export"}],
                }
            )
            ver_doc["selectorOrder"] = [
                {"versions": "5.0.00-", "value": list(range(len(ver_doc["selectors"])))}
            ]
            _write_json(ver_path, ver_doc)

            contracts_path = root / "compatibility/cubism/selector-contracts.json"
            # 1) Wrong descriptorPrefix and wrong tableswitch bounds fail closed
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.export-motion": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                            "descriptorPrefix": "(Ljava/lang/Object;Ljava/lang/Object;ZZI)",
                            "tableSwitchParamBounds": {"3": [1, 5], "4": [1, 2]},
                        }
                    },
                },
            )
            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any("descriptor prefix mismatch" in f for f in failures),
                f"expected descriptor prefix mismatch failure, got: {failures}",
            )
            self.assertTrue(
                any("tableswitch param[3] bounds mismatch" in f for f in failures),
                f"expected tableswitch param[3] bounds mismatch failure, got: {failures}",
            )

            # 2) Accurate descriptorPrefix and tableswitch bounds pass cleanly
            _write_json(
                contracts_path,
                {
                    "format": "turboism.cubism-selector-contracts/v1",
                    "contracts": {
                        "demo.export-motion": {
                            "genericParamElementTypes": {},
                            "nonNullParamIndices": [],
                            "nonModal": True,
                            "descriptorPrefix": "(Ljava/lang/Object;Ljava/lang/Object;ZII)",
                            "tableSwitchParamBounds": {"3": [1, 3], "4": [1, 3]},
                        }
                    },
                },
            )
            failures, summary = check_cubism_version_coverage(
                root, cubism_ref=jar_dir, require_jars=True
            )
            self.assertEqual(
                failures,
                [],
                f"expected accurate switch contract to pass, got: {failures}",
            )
            self.assertTrue(summary["jarsVerified"])

    def test_motion_export_contract_matches_selector_contract(self) -> None:
        """Runtime motion-export-contract.json stays in lockstep with selector-contracts.json."""
        selector_contracts = json.loads(
            (REPO_ROOT / "compatibility/cubism/selector-contracts.json").read_text(encoding="utf-8")
        )["contracts"]
        runtime_contract = json.loads(
            (
                REPO_ROOT
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/motion-export-contract.json"
            ).read_text(encoding="utf-8")
        )
        alias = runtime_contract["selectorAlias"]
        self.assertIn(alias, selector_contracts)
        sel_contract = selector_contracts[alias]
        self.assertEqual(runtime_contract["descriptorPrefix"], sel_contract["descriptorPrefix"])

        expected_switch_bounds = {
            str(param["methodParamIndex"]): param["tableSwitchRange"]
            for param in runtime_contract["parameters"]
            if param["kind"] == "enum"
        }
        self.assertEqual(expected_switch_bounds, sel_contract["tableSwitchParamBounds"])
        for param in runtime_contract["parameters"]:
            if param["kind"] == "enum":
                low, high = param["tableSwitchRange"]
                self.assertEqual(
                    sorted(param["values"].values()),
                    list(range(high + 1)),
                    f"enum values for {param['option']} must cover 0..{high}",
                )
                self.assertEqual(low, 1)

    def test_official_feature_timeline_rejects_mismatched_command_introduced_in(
        self,
    ) -> None:
        """Negative test: 5.1.00 (or 5.3.03) feature mis-mapped to a 5.0.00 command fails closed."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            _write_json(
                root / "compatibility/cubism/official-feature-timeline.json",
                {
                    "format": "turboism.official-feature-timeline/v1",
                    "features": [
                        {
                            "id": "move-param-after-target-and-default-value",
                            "introducedIn": "5.1.00",
                            "nameZh": "将当前参数值设为默认值",
                            "nameEn": "Set current parameter value as default",
                            "relatedCommands": ["EditorCommand.SET_DEFAULT_PARAMETERS"],
                        }
                    ],
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "move-param-after-target-and-default-value" in f
                    and "introducedIn='5.1.00'" in f
                    and "first appears in '5.0.00'" in f
                    for f in failures
                ),
                f"expected timeline version mismatch failure, got: {failures}",
            )

    def test_native_editor_command_ids_json_detects_missing_enum_mapping(self) -> None:
        """Offline gate fails when an EditorCommand constant is absent from native-editor-command-ids.json."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _create_synthetic_repo(root)
            enum_path = (
                root / "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
            )
            enum_path.parent.mkdir(parents=True, exist_ok=True)
            enum_path.write_text(
                "public enum EditorCommand {\n"
                '    SAVE(ReviewedVersions.since("5.0.00")),\n'
                '    SET_CURRENT_PARAMETER_AS_DEFAULT(ReviewedVersions.since("5.1.00"));\n'
                "}\n",
                encoding="utf-8",
            )
            _write_json(
                root
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json",
                {
                    "format": "turboism.native-editor-command-ids/v1",
                    "schemaVersion": 1,
                    "commands": {"SAVE": "CMD_SAVE"},
                },
            )
            failures, _ = check_cubism_version_coverage(root)
            self.assertTrue(
                any(
                    "missing EditorCommand constant(s): SET_CURRENT_PARAMETER_AS_DEFAULT" in f
                    for f in failures
                ),
                f"expected missing EditorCommand mapping failure, got: {failures}",
            )

    def test_jar_command_constants_gate_rejects_unclassified_cmd(self) -> None:
        """JAR gate fails when a reviewed JAR introduces an unclassified CMD_* constant."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            jar_dir = root / "cubism-ref"
            cmd_src_50 = (
                "package com.live2d.cubism;\n"
                "public final class o {\n"
                '    public static final String A = "CMD_SAVE";\n'
                "}\n"
            )
            cmd_src_51 = (
                "package com.live2d.cubism;\n"
                "public final class q {\n"
                '    public static final String A = "CMD_SAVE";\n'
                '    public static final String B = "CMD_NEW_UNMAPPED_COMMAND";\n'
                "}\n"
            )
            _create_synthetic_repo(root, with_jars=True, jar_dir=jar_dir)
            # Add command constant classes into the synthetic JARs and refresh hashes.
            for ver, src, rel in (
                ("5.0.00", cmd_src_50, "com/live2d/cubism/o.class"),
                ("5.1.00", cmd_src_51, "com/live2d/cubism/q.class"),
            ):
                jar_path = jar_dir / ver / "Live2D_Cubism.jar"
                tmp_cmd_jar = root / f"cmd-{ver}.jar"
                _build_synthetic_jar(tmp_cmd_jar, src, rel)
                with (
                    zipfile.ZipFile(tmp_cmd_jar, "r") as zsrc,
                    zipfile.ZipFile(jar_path, "a") as zdst,
                ):
                    zdst.writestr(rel, zsrc.read(rel))
                raw = jar_path.read_bytes()
                releases_path = root / "compatibility/cubism/reviewed-releases.json"
                rel_doc = json.loads(releases_path.read_text(encoding="utf-8"))
                for item in rel_doc["releases"]:
                    if item["version"] == ver:
                        item["artifact"]["sha256"] = hashlib.sha256(raw).hexdigest()
                        item["artifact"]["size"] = len(raw)
                _write_json(releases_path, rel_doc)

            enum_path = (
                root / "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
            )
            enum_path.parent.mkdir(parents=True, exist_ok=True)
            enum_path.write_text(
                'public enum EditorCommand {\n    SAVE(ReviewedVersions.since("5.0.00"));\n}\n',
                encoding="utf-8",
            )
            _write_json(
                root
                / "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json",
                {
                    "format": "turboism.native-editor-command-ids/v1",
                    "schemaVersion": 1,
                    "commands": {"SAVE": "CMD_SAVE"},
                },
            )
            _write_json(
                root / "scripts/verification-sources/cubism-command-constants.json",
                {
                    "format": "turboism.cubism-command-constants/v1",
                    "schemaVersion": 1,
                    "commandConstantClassesByVersion": {
                        "5.0.00": "com/live2d/cubism/o",
                        "5.1.00": "com/live2d/cubism/q",
                    },
                    "legacyAliasCommands": {},
                    "metadataOnlyPropertyNames": {},
                    "excludedCommands": {},
                },
            )
            failures, _ = check_cubism_version_coverage(root, cubism_ref=jar_dir, require_jars=True)
            self.assertTrue(
                any("CMD_NEW_UNMAPPED_COMMAND" in f for f in failures),
                f"expected unclassified CMD_NEW_UNMAPPED_COMMAND failure, got: {failures}",
            )

    def test_editor_swing_history_undo_semantics_verification(self) -> None:
        """verify_editor_swing_history_undo_semantics passes valid layouts and rejects mismatches."""
        from check_cubism_version_coverage import _load_bytecode_verifier
        from cubism_bytecode_semantics import (
            verify_editor_swing_history_undo_semantics as _verify_editor_swing_history_undo_semantics,
        )

        sources = {
            "jp/noids/movie/track/IMvTrack.java": (
                "package jp.noids.movie.track;\n"
                "public class IMvTrack {\n"
                "    public int getStart() { return 0; }\n"
                "    public void setStart(int v) {}\n"
                "    public int getDuration() { return 0; }\n"
                "    public void setDuration(int v) {}\n"
                "    public int getInternalOffset() { return 0; }\n"
                "    public void setInternalOffset(int v) {}\n"
                "}\n"
            ),
            "jp/noids/movie/core/MvMovieInfo.java": (
                "package jp.noids.movie.core;\n"
                "public class MvMovieInfo {\n"
                "    public int getFadeInMSec() { return 0; }\n"
                "    public void setFadeInMSec(int v) {}\n"
                "    public int getFadeOutMSec() { return 0; }\n"
                "    public void setFadeOutMSec(int v) {}\n"
                "}\n"
            ),
            "jp/noids/movie/scene/MvScene.java": (
                "package jp.noids.movie.scene;\n"
                "import jp.noids.movie.core.MvMovieInfo;\n"
                "public class MvScene {\n"
                "    public MvMovieInfo getMovieInfo() { return new MvMovieInfo(); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/a.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class a {\n"
                "    IMvTrack a; int b; int c;\n"
                "    public a(IMvTrack t) { this.a = t; this.b = t.getDuration(); }\n"
                "    public void redo() { this.b = this.a.getDuration(); this.a.setDuration(this.c); }\n"
                "    public void undo() { this.c = this.a.getDuration(); this.a.setDuration(this.b); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/g.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class g {\n"
                "    IMvTrack a; int b; int c;\n"
                "    public g(IMvTrack t) { this.a = t; this.b = t.getStart(); }\n"
                "    public void redo() { this.b = this.a.getStart(); this.a.setStart(this.c); }\n"
                "    public void undo() { this.c = this.a.getStart(); this.a.setStart(this.b); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/c.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class c {\n"
                "    IMvTrack a; int b; int c; int d; int e; int f; int g;\n"
                "    public c(IMvTrack t) {\n"
                "        this.a = t;\n"
                "        this.b = t.getStart();\n"
                "        this.d = t.getDuration();\n"
                "        this.f = t.getInternalOffset();\n"
                "    }\n"
                "    public void redo() {\n"
                "        this.b = this.a.getStart();\n"
                "        this.d = this.a.getDuration();\n"
                "        this.f = this.a.getInternalOffset();\n"
                "        this.a.setStart(this.c);\n"
                "        this.a.setDuration(this.e);\n"
                "        this.a.setInternalOffset(this.g);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.c = this.a.getStart();\n"
                "        this.e = this.a.getDuration();\n"
                "        this.g = this.a.getInternalOffset();\n"
                "        this.a.setStart(this.b);\n"
                "        this.a.setDuration(this.d);\n"
                "        this.a.setInternalOffset(this.f);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/anime/ctrl/a/f.java": (
                "package jp.live2d.anime.ctrl.a;\n"
                "import jp.noids.movie.scene.MvScene;\n"
                "public class f {\n"
                "    MvScene a; int b; int c; int d; int e;\n"
                "    public f(MvScene s, int inMs, int outMs) {\n"
                "        this.a = s; this.d = inMs; this.e = outMs; this.redo();\n"
                "    }\n"
                "    public void redo() {\n"
                "        this.b = this.a.getMovieInfo().getFadeInMSec();\n"
                "        this.c = this.a.getMovieInfo().getFadeOutMSec();\n"
                "        this.a.getMovieInfo().setFadeInMSec(this.d);\n"
                "        this.a.getMovieInfo().setFadeOutMSec(this.e);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.d = this.a.getMovieInfo().getFadeInMSec();\n"
                "        this.e = this.a.getMovieInfo().getFadeOutMSec();\n"
                "        this.a.getMovieInfo().setFadeInMSec(this.b);\n"
                "        this.a.getMovieInfo().setFadeOutMSec(this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/TextureImage.java": (
                "package jp.live2d.cubism.ui.morphEditor;\npublic class TextureImage {}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/TextureManager.java": (
                "package jp.live2d.cubism.ui.morphEditor;\n"
                "public class TextureManager {\n"
                "    public int getTextureImageNo(TextureImage img) { return 0; }\n"
                "    public boolean deleteTextureImage(TextureImage img) { return true; }\n"
                "    public int insertTextureImage(TextureImage img, int idx) { return idx; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/a/a.java": (
                "package jp.live2d.cubism.ui.morphEditor.a;\n"
                "import jp.live2d.cubism.ui.morphEditor.TextureImage;\n"
                "import jp.live2d.cubism.ui.morphEditor.TextureManager;\n"
                "public class a {\n"
                "    TextureManager a; TextureImage b; int c; int wrongIdx;\n"
                "    public void redo() {\n"
                "        this.c = this.a.getTextureImageNo(this.b);\n"
                "        this.a.deleteTextureImage(this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.a.insertTextureImage(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/type_editor/g.java": (
                "package jp.live2d.type_editor;\n"
                "public class g extends java.awt.geom.Point2D.Double {}\n"
            ),
            "jp/noids/model3Dp/parts/draw/data/DDPointShapeFill.java": (
                "package jp.noids.model3Dp.parts.draw.data;\n"
                "import jp.live2d.type_editor.g;\n"
                "public class DDPointShapeFill {\n"
                "    public static class a {\n"
                "        public a g() { return null; }\n"
                "    }\n"
                "    public a insertNewPoint(g pt, float w, boolean e, boolean f, a anchor) { return null; }\n"
                "    public boolean deletePoints(a[] pts) { return true; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/view/event/aj.java": (
                "package jp.live2d.cubism.view.event;\n"
                "import jp.live2d.type_editor.g;\n"
                "import jp.noids.model3Dp.parts.draw.data.DDPointShapeFill;\n"
                "public class aj {\n"
                "    public static class a {\n"
                "        DDPointShapeFill a;\n"
                "        DDPointShapeFill.a b;\n"
                "        DDPointShapeFill.a c;\n"
                "        g d;\n"
                "        boolean e; boolean f; boolean g; float h;\n"
                "        public void redo() { if (this.g) { a(); } else { b(); } }\n"
                "        public void undo() { if (this.g) { b(); } else { a(); } }\n"
                "        private void a() { this.b = this.a.insertNewPoint(this.d, this.h, this.e, this.f, this.c); }\n"
                "        private void b() { this.a.deletePoints(new DDPointShapeFill.a[] { this.b }); this.c = this.b.g(); }\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/type_editor/a.java": (
                "package jp.live2d.type_editor;\n"
                "import java.awt.geom.AffineTransform;\n"
                "public class a extends AffineTransform {\n"
                "    public a a() { return new a(); }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/A/g.java": ("package jp.live2d.cubism.ui.A;\npublic class g {}\n"),
            "jp/live2d/cubism/ui/A/g$g.java": (
                "package jp.live2d.cubism.ui.A;\n"
                "public class g$g {\n"
                "    jp.live2d.type_editor.a a;\n"
                "    jp.live2d.type_editor.a b;\n"
                "    jp.live2d.type_editor.a c;\n"
                "    final g d;\n"
                "    public g$g(g outer, jp.live2d.type_editor.a target) {\n"
                "        this.d = outer;\n"
                "        this.a = target;\n"
                "        this.b = target.a();\n"
                "    }\n"
                "    public void undo() {\n"
                "        if (this.c == null) { this.c = this.a.a(); }\n"
                "        this.a.setTransform(this.b);\n"
                "    }\n"
                "    public void redo() {\n"
                "        if (this.b == null) { this.b = this.a.a(); }\n"
                "        this.a.setTransform(this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/model3Dp/Model.java": (
                "package jp.noids.model3Dp;\n"
                "public class Model {\n"
                "    public Model deepClone_sharedTexture() { return new Model(); }\n"
                "    public void init_sharedTexture(Object other) {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/IDa.java": (
                "package jp.noids.model3Dp;\n"
                "public class IDa {\n"
                "    public static class BaseData {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/base/creator/IBaseDataCreator.java": (
                "package jp.noids.model3Dp.parts.base.creator;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "public interface IBaseDataCreator {\n"
                "    IDa.BaseData getTargetBaseDataID();\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/draw/creator/DrawDataCreator.java": (
                "package jp.noids.model3Dp.parts.draw.creator;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "public class DrawDataCreator {\n"
                "    public IDa.BaseData getTargetBaseDataID() { return null; }\n"
                "    public ISourceRegion getSourceRegion() { return null; }\n"
                "    public void setSourceRegion(ISourceRegion r) {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/b.java": (
                "package jp.noids.model3Dp.parts;\npublic class b {}\n"
            ),
            "jp/noids/graphics/interpolate/IInterpolatable.java": (
                "package jp.noids.graphics.interpolate;\npublic interface IInterpolatable {}\n"
            ),
            "jp/noids/framework/ID.java": (
                "package jp.noids.framework;\n"
                "public class ID {\n"
                "    public static class Param {}\n"
                "}\n"
            ),
            "jp/live2d/cubism/e/b.java": ("package jp.live2d.cubism.e;\npublic class b {}\n"),
            "jp/live2d/cubism/f/z.java": (
                "package jp.live2d.cubism.f;\n"
                "import jp.noids.model3Dp.Model;\n"
                "public class z {\n"
                "    Model a; Model b; Model c;\n"
                "    public z(String label, Model target, Model after) {\n"
                "        this.c = target; this.b = after; this.redo();\n"
                "    }\n"
                "    public void redo() {\n"
                "        if (this.a == null) { this.a = this.c.deepClone_sharedTexture(); }\n"
                "        this.c.init_sharedTexture(this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        if (this.b == null) { this.b = this.c.deepClone_sharedTexture(); }\n"
                "        this.c.init_sharedTexture(this.a);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/e.java": (
                "package jp.live2d.cubism.f;\n"
                "import java.util.HashMap;\n"
                "import jp.live2d.cubism.e.b;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "import jp.noids.model3Dp.Model;\n"
                "import jp.noids.model3Dp.parts.base.creator.IBaseDataCreator;\n"
                "public class e {\n"
                "    IBaseDataCreator a; IDa.BaseData b; IDa.BaseData c; IBaseDataCreator d;\n"
                "    public e(Model m, IBaseDataCreator target, IDa.BaseData after, HashMap map, b ctx) {\n"
                "        this.a = target; this.b = after; this.redo();\n"
                "    }\n"
                "    private void a(IDa.BaseData from, IDa.BaseData to) {}\n"
                "    public void redo() {\n"
                "        this.c = this.d.getTargetBaseDataID();\n"
                "        this.a(this.c, this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.a(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/f.java": (
                "package jp.live2d.cubism.f;\n"
                "import java.util.HashMap;\n"
                "import jp.live2d.cubism.e.b;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "import jp.noids.model3Dp.Model;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class f {\n"
                "    DrawDataCreator a; IDa.BaseData b; IDa.BaseData c;\n"
                "    public f(Model m, DrawDataCreator target, IDa.BaseData after, HashMap map, b ctx) {\n"
                "        this.a = target; this.b = after; this.a();\n"
                "    }\n"
                "    private void a(IDa.BaseData from, IDa.BaseData to) {}\n"
                "    private void a() {\n"
                "        this.c = this.a.getTargetBaseDataID();\n"
                "        this.a(this.c, this.b);\n"
                "    }\n"
                "    public void redo() { this.a(); }\n"
                "    public void undo() {\n"
                "        this.b = this.a.getTargetBaseDataID();\n"
                "        this.a(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/a.java": (
                "package jp.live2d.cubism.f;\n"
                "import jp.noids.framework.ID;\n"
                "import jp.noids.graphics.interpolate.IInterpolatable;\n"
                "import jp.noids.model3Dp.parts.b;\n"
                "public class a {\n"
                "    double[] a; double[] b;\n"
                "    public a(b p, IInterpolatable[] pivots, ID.Param param, double[] before, double[] after) {\n"
                "        this.a = before; this.b = after; this.redo();\n"
                "    }\n"
                "    private void a(double[] from, double[] to) {}\n"
                "    public void redo() { this.a(this.a, this.b); }\n"
                "    public void undo() { this.a(this.b, this.a); }\n"
                "}\n"
            ),
            "jp/noids/design/layer/core/ILayer.java": (
                "package jp.noids.design.layer.core;\npublic interface ILayer {}\n"
            ),
            "jp/noids/design/layer/core/LayerRef.java": (
                "package jp.noids.design.layer.core;\npublic class LayerRef {}\n"
            ),
            "jp/noids/design/layer/core/ContainerLayer.java": (
                "package jp.noids.design.layer.core;\n"
                "public class ContainerLayer {\n"
                "    public void removeChild(int index) {}\n"
                "    public void removeChild(ILayer layer) {}\n"
                "    public int getChildPos(ILayer layer) { return 0; }\n"
                "    public LayerRef addChild(ILayer layer, int index) { return null; }\n"
                "    public void addChildRef(LayerRef ref, int index) {}\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/source/ISourceRegion.java": (
                "package jp.live2d.cubism.ui.morphEditor.source;\n"
                "public interface ISourceRegion {}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/_TR3_EditLayer_DrawData.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.ILayer;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class _TR3_EditLayer_DrawData implements ILayer {\n"
                "    public DrawDataCreator getDdc() { return null; }\n"
                "    public ContainerLayer getParentLayer() { return null; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/_TR3_EditLayer_SourceRegion.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "public class _TR3_EditLayer_SourceRegion {\n"
                "    public ISourceRegion getSourceRegion() { return null; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/a/a.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl.a;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "import jp.live2d.cubism.ui.morphTextureRelocator3.impl._TR3_EditLayer_DrawData;\n"
                "import jp.live2d.cubism.ui.morphTextureRelocator3.impl._TR3_EditLayer_SourceRegion;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class a {\n"
                "    _TR3_EditLayer_DrawData a;\n"
                "    _TR3_EditLayer_SourceRegion b;\n"
                "    ISourceRegion c;\n"
                "    int d = -1;\n"
                "    ContainerLayer e;\n"
                "    public void redo() {\n"
                "        DrawDataCreator ddc = this.a.getDdc();\n"
                "        this.c = ddc.getSourceRegion();\n"
                "        ddc.setSourceRegion(this.b.getSourceRegion());\n"
                "        this.e = this.a.getParentLayer();\n"
                "        this.d = this.e.getChildPos(this.a);\n"
                "        this.e.removeChild(this.a);\n"
                "    }\n"
                "    public void undo() {\n"
                "        DrawDataCreator ddc = this.a.getDdc();\n"
                "        ddc.setSourceRegion(this.c);\n"
                "        this.e.addChild(this.a, this.d);\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/movie/track/MvTrack_Group.java": (
                "package jp.noids.movie.track;\n"
                "public class MvTrack_Group {\n"
                "    public void removeChild(int index) {}\n"
                "    public void addChild(IMvTrack track, int index) {}\n"
                "}\n"
            ),
            "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m.java": (
                "package com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.b;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.LayerRef;\n"
                "public class m {\n"
                "    public class a {\n"
                "        ContainerLayer a; LayerRef b; int c; int d;\n"
                "        public a(ContainerLayer container, LayerRef ref, int beforeIdx, int afterIdx) {\n"
                "            this.a = container; this.b = ref; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChildRef(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChildRef(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/design/layer/b/m.java": (
                "package jp.noids.design.layer.b;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.LayerRef;\n"
                "public class m {\n"
                "    public class a {\n"
                "        ContainerLayer a; LayerRef b; int c; int d;\n"
                "        public a(ContainerLayer container, LayerRef ref, int beforeIdx, int afterIdx) {\n"
                "            this.a = container; this.b = ref; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChildRef(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChildRef(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/g/p.java": (
                "package jp.noids.movie.ui.g;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "import jp.noids.movie.track.MvTrack_Group;\n"
                "public class p {\n"
                "    public class a {\n"
                "        MvTrack_Group a; IMvTrack b; int c; int d;\n"
                "        public a(MvTrack_Group group, IMvTrack track, int beforeIdx, int afterIdx) {\n"
                "            this.a = group; this.b = track; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChild(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChild(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
        }

        def make_selectors(
            start_owner: str = "jp/noids/movie/ui/track/edit/a/g",
            duration_owner: str = "jp/noids/movie/ui/track/edit/a/a",
            bounds_map: dict[str, str] | None = None,
            fade_map: dict[str, str] | None = None,
            morph_index_field: str = "c",
            aj_add_flag_field: str = "g",
            legacy_overrides: dict[str, str] | None = None,
            reorder_map: dict[str, tuple[str, str]] | None = None,
            relocator_fields: tuple[str, str] = ("c", "d"),
        ) -> list[dict[str, object]]:
            bm = bounds_map or {
                "before-start": "b",
                "after-start": "c",
                "before-duration": "d",
                "after-duration": "e",
                "before-offset": "f",
                "after-offset": "g",
            }
            fm = fade_map or {
                "before-fade-in-msec": "b",
                "before-fade-out-msec": "c",
                "after-fade-in-msec": "d",
                "after-fade-out-msec": "e",
            }
            lo = legacy_overrides or {}
            rm = reorder_map or {
                "atlas.layer-order-edit": ("d", "c"),
                "domain.design-layer.jp-noids-design-layer-b-m-a": ("d", "c"),
                "domain.movie-editor.jp-noids-movie-ui-g-p-a": ("d", "c"),
            }
            reorder_owners = {
                "atlas.layer-order-edit": "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m$a",
                "domain.design-layer.jp-noids-design-layer-b-m-a": "jp/noids/design/layer/b/m$a",
                "domain.movie-editor.jp-noids-movie-ui-g-p-a": "jp/noids/movie/ui/g/p$a",
            }
            sels: list[dict[str, object]] = [
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.class",
                    "ownerInternalName": start_owner,
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.before",
                    "ownerInternalName": start_owner,
                    "memberName": "b",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.after",
                    "ownerInternalName": start_owner,
                    "memberName": "c",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.class",
                    "ownerInternalName": duration_owner,
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.before",
                    "ownerInternalName": duration_owner,
                    "memberName": "b",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.after",
                    "ownerInternalName": duration_owner,
                    "memberName": "c",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.bounds-edit.class",
                    "ownerInternalName": "jp/noids/movie/ui/track/edit/a/c",
                },
                {
                    "alias": "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class",
                    "ownerInternalName": "jp/live2d/anime/ctrl/a/f",
                },
            ]
            for suffix, field_name in bm.items():
                sels.append(
                    {
                        "alias": f"cubism.editor-swing-history.movie-track.bounds-edit.{suffix}",
                        "ownerInternalName": "jp/noids/movie/ui/track/edit/a/c",
                        "memberName": field_name,
                        "descriptor": "I",
                    }
                )
            for suffix, field_name in fm.items():
                sels.append(
                    {
                        "alias": f"cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.{suffix}",
                        "ownerInternalName": "jp/live2d/anime/ctrl/a/f",
                        "memberName": field_name,
                        "descriptor": "I",
                    }
                )
            sels.extend(
                [
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.manager",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": "a",
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/TextureManager;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": "b",
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/TextureImage;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": morph_index_field,
                        "descriptor": "I",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-0.target",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "a",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-1.target",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "b",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill$a;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-2.count",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "c",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill$a;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-3.count",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "d",
                        "descriptor": "Ljp/live2d/type_editor/g;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-6.add-flag",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": aj_add_flag_field,
                        "descriptor": "Z",
                    },
                ]
            )
            legacy_prefix = "cubism.editor-swing-history.domain.legacy-ui."
            legacy_defs = [
                (
                    "jp-live2d-cubism-ui-cap-a-g-g",
                    "jp/live2d/cubism/ui/A/g$g",
                    [
                        ("slot-0.target", "a", "Ljp/live2d/type_editor/a;"),
                        ("slot-1.before", "b", "Ljp/live2d/type_editor/a;"),
                        ("slot-2.after", "c", "Ljp/live2d/type_editor/a;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-z",
                    "jp/live2d/cubism/f/z",
                    [
                        ("slot-0.before", "a", "Ljp/noids/model3Dp/Model;"),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/Model;"),
                        ("slot-2.target", "c", "Ljp/noids/model3Dp/Model;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-e",
                    "jp/live2d/cubism/f/e",
                    [
                        (
                            "slot-0.target",
                            "a",
                            "Ljp/noids/model3Dp/parts/base/creator/IBaseDataCreator;",
                        ),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/IDa$BaseData;"),
                        ("slot-2.before", "c", "Ljp/noids/model3Dp/IDa$BaseData;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-f",
                    "jp/live2d/cubism/f/f",
                    [
                        (
                            "slot-0.target",
                            "a",
                            "Ljp/noids/model3Dp/parts/draw/creator/DrawDataCreator;",
                        ),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/IDa$BaseData;"),
                        ("slot-2.before", "c", "Ljp/noids/model3Dp/IDa$BaseData;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-a",
                    "jp/live2d/cubism/f/a",
                    [
                        ("slot-0.before", "a", "[D"),
                        ("slot-1.after", "b", "[D"),
                    ],
                ),
            ]
            for slug, owner, fields in legacy_defs:
                sels.append(
                    {
                        "alias": f"{legacy_prefix}{slug}.class",
                        "ownerInternalName": owner,
                    }
                )
                for slot_suffix, default_member, desc in fields:
                    key = f"{slug}.{slot_suffix}"
                    sels.append(
                        {
                            "alias": f"{legacy_prefix}{key}",
                            "ownerInternalName": owner,
                            "memberName": lo.get(key, default_member),
                            "descriptor": desc,
                        }
                    )
            for key, owner in reorder_owners.items():
                before_name, after_name = rm[key]
                sels.extend(
                    [
                        {
                            "alias": f"cubism.editor-swing-history.{key}.class",
                            "ownerInternalName": owner,
                        },
                        {
                            "alias": f"cubism.editor-swing-history.{key}.before-index",
                            "ownerInternalName": owner,
                            "memberName": before_name,
                            "descriptor": "I",
                        },
                        {
                            "alias": f"cubism.editor-swing-history.{key}.after-index",
                            "ownerInternalName": owner,
                            "memberName": after_name,
                            "descriptor": "I",
                        },
                    ]
                )
            relocator_owner = "jp/live2d/cubism/ui/morphTextureRelocator3/impl/a/a"
            relocator_region_field, relocator_index_field = relocator_fields
            sels.extend(
                [
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.class"
                        ),
                        "ownerInternalName": relocator_owner,
                    },
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-region"
                        ),
                        "ownerInternalName": relocator_owner,
                        "memberName": relocator_region_field,
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/source/ISourceRegion;",
                    },
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.index"
                        ),
                        "ownerInternalName": relocator_owner,
                        "memberName": relocator_index_field,
                        "descriptor": "I",
                    },
                ]
            )
            return sels

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            src_dir = root / "src"
            out_dir = root / "classes"
            out_dir.mkdir(parents=True, exist_ok=True)
            java_files: list[str] = []
            for rel, code in sources.items():
                path = src_dir / rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(code, encoding="utf-8")
                java_files.append(str(path))
            subprocess.run(
                ["javac", "-d", str(out_dir), *java_files],
                check=True,
                capture_output=True,
                text=True,
            )
            jar_path = root / "Live2D_Cubism.jar"
            with zipfile.ZipFile(jar_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                for cls_file in sorted(out_dir.rglob("*.class")):
                    zf.write(cls_file, cls_file.relative_to(out_dir).as_posix())

            bytecode = _load_bytecode_verifier()
            jar_index = bytecode.JarIndex(jar_path)
            try:
                # 1) Accurate selectors pass cleanly
                self.assertEqual(
                    _verify_editor_swing_history_undo_semantics(
                        "cubism-5.3.05-editor-swing-history.json",
                        "5.3.05",
                        jar_index,
                        make_selectors(),
                    ),
                    [],
                )

                # 2) Swapped start-edit / duration-edit owners fail
                swapped_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        start_owner="jp/noids/movie/ui/track/edit/a/a",
                        duration_owner="jp/noids/movie/ui/track/edit/a/g",
                    ),
                )
                self.assertTrue(
                    any("movie-track.start-edit" in f for f in swapped_failures),
                    swapped_failures,
                )
                self.assertTrue(
                    any("movie-track.duration-edit" in f for f in swapped_failures),
                    swapped_failures,
                )

                # 3) Scrambled bounds-edit fields fail
                scrambled_bounds_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        bounds_map={
                            "before-start": "b",
                            "before-offset": "c",
                            "before-duration": "d",
                            "after-start": "e",
                            "after-offset": "f",
                            "after-duration": "g",
                        }
                    ),
                )
                self.assertTrue(
                    any("movie-track.bounds-edit" in f for f in scrambled_bounds_failures),
                    scrambled_bounds_failures,
                )

                # 4) Swapped anime fade-in / fade-out fields fail
                swapped_fade_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        fade_map={
                            "before-fade-in-msec": "c",
                            "before-fade-out-msec": "b",
                            "after-fade-in-msec": "e",
                            "after-fade-out-msec": "d",
                        }
                    ),
                )
                self.assertTrue(
                    any("anime.scene-fade" in f for f in swapped_fade_failures),
                    swapped_fade_failures,
                )

                # 5) Reversed or rotated legacy-ui slots fail for each of the 5 classes
                legacy_mutations = [
                    (
                        "jp-live2d-cubism-ui-cap-a-g-g",
                        {
                            "jp-live2d-cubism-ui-cap-a-g-g.slot-1.before": "c",
                            "jp-live2d-cubism-ui-cap-a-g-g.slot-2.after": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-z",
                        {
                            "jp-live2d-cubism-f-z.slot-0.before": "b",
                            "jp-live2d-cubism-f-z.slot-1.after": "c",
                            "jp-live2d-cubism-f-z.slot-2.target": "a",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-e",
                        {
                            "jp-live2d-cubism-f-e.slot-1.after": "c",
                            "jp-live2d-cubism-f-e.slot-2.before": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-f",
                        {
                            "jp-live2d-cubism-f-f.slot-1.after": "c",
                            "jp-live2d-cubism-f-f.slot-2.before": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-a",
                        {
                            "jp-live2d-cubism-f-a.slot-0.before": "b",
                            "jp-live2d-cubism-f-a.slot-1.after": "a",
                        },
                    ),
                ]
                for slug, overrides in legacy_mutations:
                    legacy_failures = _verify_editor_swing_history_undo_semantics(
                        "cubism-5.3.05-editor-swing-history.json",
                        "5.3.05",
                        jar_index,
                        make_selectors(legacy_overrides=overrides),
                    )
                    self.assertTrue(
                        any(f"legacy-ui.{slug}" in f for f in legacy_failures),
                        f"expected legacy-ui.{slug} failure for {overrides}, got {legacy_failures}",
                    )

                # 6) Swapped reorder before-index / after-index fields fail for all 3 edits
                swapped_reorder_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        reorder_map={
                            "atlas.layer-order-edit": ("c", "d"),
                            "domain.design-layer.jp-noids-design-layer-b-m-a": ("c", "d"),
                            "domain.movie-editor.jp-noids-movie-ui-g-p-a": ("c", "d"),
                        }
                    ),
                )
                for expected_label in (
                    "atlas.layer-order-edit",
                    "design-layer.reorder",
                    "movie-editor.group-reorder",
                ):
                    label_failures = [f for f in swapped_reorder_failures if expected_label in f]
                    self.assertTrue(
                        any("<init>" in f for f in label_failures),
                        f"expected <init> failure for {expected_label}, got: {swapped_reorder_failures}",
                    )
                    self.assertTrue(
                        any("redo()" in f for f in label_failures),
                        f"expected redo() failure for {expected_label}, got: {swapped_reorder_failures}",
                    )
                    self.assertTrue(
                        any("undo()" in f for f in label_failures),
                        f"expected undo() failure for {expected_label}, got: {swapped_reorder_failures}",
                    )

                # 7) Misbound morph relocator source-region / index fields fail redo() and undo() checks
                relocator_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(relocator_fields=("wrongRegion", "wrongIndex")),
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "getSourceRegion()" in f
                        for f in relocator_failures
                    ),
                    f"expected getSourceRegion() failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "getChildPos(ILayer)" in f
                        for f in relocator_failures
                    ),
                    f"expected getChildPos(ILayer) failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "setSourceRegion(ISourceRegion)" in f
                        for f in relocator_failures
                    ),
                    f"expected setSourceRegion(ISourceRegion) failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "addChild(ILayer, I)" in f
                        for f in relocator_failures
                    ),
                    f"expected addChild(ILayer, I) failure, got: {relocator_failures}",
                )

                # 8) Wrong morphEditor/a/a index field fails
                wrong_morph_idx_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(morph_index_field="wrongIdx"),
                )
                self.assertTrue(
                    any("morph-editor.texture-remove" in f for f in wrong_morph_idx_failures),
                    wrong_morph_idx_failures,
                )

                # 9) Wrong aj$a add-flag field fails
                wrong_aj_flag_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(aj_add_flag_field="e"),
                )
                self.assertTrue(
                    any("legacy-ui.aj$a" in f for f in wrong_aj_flag_failures),
                    wrong_aj_flag_failures,
                )
            finally:
                jar_index.zf.close()


if __name__ == "__main__":
    unittest.main()
