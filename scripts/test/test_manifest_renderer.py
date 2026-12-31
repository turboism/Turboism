"""Unit tests for template-free slice catalog and verification manifest rendering."""

from __future__ import annotations

import copy
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))

import generate_verification_sources as gen  # noqa: E402
from turboism_dev.manifest_renderer import (  # noqa: E402
    ManifestRenderError,
    manifest_relpaths,
    manifest_specs,
    render_manifest,
    render_slice_catalog,
)
from turboism_dev.selector_contract_renderer import (  # noqa: E402
    load_selector_contracts,
    render_selector_contract,
    selector_contract_relpath,
)
from turboism_dev.version_sets import shared_version_sets, version_set_methods  # noqa: E402


def _fake_record(
    version: str,
    slug: str,
    *,
    adapter_slice_id: str = "adapter.test.slice",
    caps: tuple[str, ...] = ("test.cap",),
    aliases: tuple[str, ...] = ("test.alias.a",),
) -> tuple[str, dict]:
    filename = f"cubism-{version}-{slug}.json"
    doc = {
        "cubismVersion": version,
        "verificationId": f"cubism-{version}.{slug}.static",
        "profileId": f"cubism-{version}",
        "adapterSliceId": adapter_slice_id,
        "capabilityIds": list(caps),
        "selectors": [{"alias": a} for a in aliases],
    }
    return filename, {
        "document": doc,
        "aliases": set(aliases),
        "capabilityIds": set(caps),
    }


class VersionSetsTest(unittest.TestCase):
    def test_shared_version_sets_deduplicates_and_picks_largest_subset_parent(self) -> None:
        versions = ["5.0.00", "5.0.01", "5.1.00", "5.2.00"]
        values = {
            "5.0.00": {"a", "b"},
            "5.0.01": {"a", "b"},
            "5.1.00": {"a", "b", "c"},
            "5.2.00": {"a", "b", "c", "d"},
        }
        groups, version_group, parents = shared_version_sets(versions, values)
        self.assertEqual(len(groups), 3)
        self.assertEqual(version_group["5.0.00"], version_group["5.0.01"])
        self.assertIsNone(parents[0])
        self.assertEqual(parents[1], 0)
        self.assertEqual(parents[2], 1)

    def test_version_set_methods_emits_lazy_delegates_and_unions(self) -> None:
        versions = ["5.0.00", "5.0.01", "5.1.00"]
        values = {
            "5.0.00": {"a"},
            "5.0.01": {"a"},
            "5.1.00": {"a", "b"},
        }
        methods = version_set_methods(versions, values, "Aliases")
        self.assertEqual(len(methods), 3)
        self.assertIn("private static Set<String> cubism5_0_00Aliases()", methods[0])
        self.assertIn("return cubism5_0_00Aliases();", methods[1])
        self.assertIn("return union(", methods[2])
        self.assertIn('"b"', methods[2])
        self.assertNotIn('"a"', methods[2])


class ManifestRendererTest(unittest.TestCase):
    def test_slice_catalog_fails_closed_on_invalid_hook_kind(self) -> None:
        fn, rec = _fake_record("5.0.00", "clipmask")
        spec = {
            "format": "turboism.slice-catalog/v1",
            "slices": ["clipmask"],
            "groups": {"document": ["clipmask"]},
            "hookContracts": {"edit-toggle": "BOGUS_KIND"},
        }
        with self.assertRaises(ManifestRenderError):
            render_slice_catalog(spec, {"records": [fn]}, {fn: rec})

    def test_slice_catalog_fails_closed_on_unknown_group_member(self) -> None:
        fn, rec = _fake_record("5.0.00", "clipmask")
        spec = {
            "format": "turboism.slice-catalog/v1",
            "slices": ["clipmask"],
            "groups": {"document": ["clipmask", "nonexistent-slice"]},
            "hookContracts": {"edit-toggle": "DECLARED_GENERATION"},
        }
        with self.assertRaises(ManifestRenderError):
            render_slice_catalog(spec, {"records": [fn]}, {fn: rec})

    def test_slice_catalog_fails_closed_on_missing_record(self) -> None:
        spec = {
            "format": "turboism.slice-catalog/v1",
            "slices": ["clipmask"],
            "groups": {"document": ["clipmask"]},
            "hookContracts": {"edit-toggle": "DECLARED_GENERATION"},
        }
        with self.assertRaises(ManifestRenderError):
            render_slice_catalog(spec, {"records": ["cubism-5.0.00-clipmask.json"]}, {})

    def test_manifest_fails_closed_on_unknown_style(self) -> None:
        fn, rec = _fake_record("5.0.00", "clipmask")
        family = {
            "path": "clipmask.json",
            "records": [fn],
            "manifest": {"style": "unknown-style", "className": "ClipMaskVerificationManifest"},
        }
        with self.assertRaises(ManifestRenderError):
            render_manifest(family, {fn: rec})

    def test_manifest_fails_closed_on_duplicate_version(self) -> None:
        fn, rec = _fake_record("5.0.00", "clipmask")
        family = {
            "path": "clipmask.json",
            "records": [fn, fn],
            "manifest": {
                "style": "record",
                "className": "ClipMaskVerificationManifest",
                "recordSlug": "clipmask",
                "label": "clip-mask",
            },
        }
        with self.assertRaises(ManifestRenderError):
            render_manifest(family, {fn: rec})

    def test_record_manifest_renders_expected_api(self) -> None:
        fn0, rec0 = _fake_record("5.0.00", "clipmask", caps=("cubism.clipmask.read",))
        fn1, rec1 = _fake_record("5.3.05", "clipmask", caps=("cubism.clipmask.read",))
        family = {
            "path": "clipmask.json",
            "records": [fn1, fn0],
            "manifest": {
                "style": "record",
                "className": "ClipMaskVerificationManifest",
                "recordSlug": "clipmask",
                "label": "clip-mask",
                "reviewedVersionsSince": "5.0.00",
            },
        }
        rendered = render_manifest(family, {fn0: rec0, fn1: rec1})
        self.assertIn("public final class ClipMaskVerificationManifest", rendered)
        self.assertIn("RECORD_5_0_00", rendered)
        self.assertIn("RECORD_5_3_05", rendered)
        self.assertLess(rendered.index("RECORD_5_0_00"), rendered.index("RECORD_5_3_05"))
        self.assertIn("public static Set<String> reviewedCubismVersions()", rendered)

    def test_record_manifest_renders_version_plus_aliases_and_prefix_diffs(self) -> None:
        fn0, rec0 = _fake_record(
            "5.0.00",
            "clipmask",
            caps=("cubism.clipmask.read",),
            aliases=("cubism.clipmask.base.a",),
        )
        fn1, rec1 = _fake_record(
            "5.3.00",
            "clipmask",
            caps=("cubism.clipmask.read",),
            aliases=(
                "cubism.clipmask.base.a",
                "cubism.clipmask.part-source.guid",
                "cubism.clipmask.alias-source.guid",
            ),
        )
        family = {
            "path": "clipmask.json",
            "records": [fn0, fn1],
            "manifest": {
                "style": "record",
                "className": "ClipMaskVerificationManifest",
                "recordSlug": "clipmask",
                "label": "clip-mask",
                "reviewedVersionsSince": "5.0.00",
                "extraAliasSets": [
                    {
                        "name": "OFFSCREEN_PART_ALIASES",
                        "visibility": "public",
                        "diffFromVersion": "5.3.00",
                        "prefixes": ["cubism.clipmask.part-source."],
                    },
                    {
                        "name": "OFFSCREEN_ALIAS_ALIASES",
                        "visibility": "public",
                        "diffFromVersion": "5.3.00",
                        "prefixes": ["cubism.clipmask.alias-source."],
                    },
                ],
                "versionPlusAliases": {
                    "sinceVersion": "5.3.00",
                    "methodName": "cubism53PlusAliases",
                    "aliasSets": ["OFFSCREEN_PART_ALIASES", "OFFSCREEN_ALIAS_ALIASES"],
                },
            },
        }
        rendered = render_manifest(family, {fn0: rec0, fn1: rec1})
        self.assertIn("public static final Set<String> OFFSCREEN_PART_ALIASES =", rendered)
        self.assertIn("public static final Set<String> OFFSCREEN_ALIAS_ALIASES =", rendered)
        self.assertIn("public static Set<String> cubism53PlusAliases()", rendered)
        self.assertIn("aliases.addAll(OFFSCREEN_PART_ALIASES);", rendered)
        self.assertIn("aliases.addAll(OFFSCREEN_ALIAS_ALIASES);", rendered)
        self.assertIn(
            "record.cubismVersion().compareTo(CUBISM_VERSION_5_3_00) >= 0 ? cubism53PlusAliases() : REQUIRED_ALIASES;",
            rendered,
        )

    def test_record_manifest_fails_closed_on_undeclared_version_plus_alias_set(self) -> None:
        fn0, rec0 = _fake_record("5.3.00", "clipmask", caps=("cubism.clipmask.read",))
        family = {
            "path": "clipmask.json",
            "records": [fn0],
            "manifest": {
                "style": "record",
                "className": "ClipMaskVerificationManifest",
                "recordSlug": "clipmask",
                "label": "clip-mask",
                "versionPlusAliases": {
                    "sinceVersion": "5.3.00",
                    "methodName": "cubism53PlusAliases",
                    "aliasSets": ["MISSING_SET"],
                },
            },
        }
        with self.assertRaises(ManifestRenderError):
            render_manifest(family, {fn0: rec0})

    def test_live_tree_renders_all_13_template_free_targets(self) -> None:
        rendered = gen.render_all(ROOT)
        expected_family_targets = set(gen.target_files(gen.load_families(ROOT)))
        self.assertTrue(expected_family_targets.issubset(rendered))
        self.assertGreaterEqual(len(rendered), 178)
        template_free = [
            "dev/turboism/mapping/verification/selector/CubismSliceCatalog.java",
            "dev/turboism/mapping/verification/ClipMaskVerificationManifest.java",
            "dev/turboism/mapping/verification/StatusBarVerificationManifest.java",
            "dev/turboism/mapping/verification/ProjectWorkspaceVerificationManifest.java",
            "dev/turboism/mapping/verification/TopMenuVerificationManifest.java",
            "dev/turboism/mapping/verification/EmbeddedPanelVerificationManifest.java",
            "dev/turboism/mapping/verification/MainToolbarVerificationManifest.java",
            "dev/turboism/mapping/verification/WorkspaceControlVerificationManifest.java",
            "dev/turboism/mapping/verification/ControlAppearanceVerificationManifest.java",
            "dev/turboism/mapping/verification/AutoBackupVerificationManifest.java",
            "dev/turboism/mapping/verification/BoundingBoxOverlayButtonVerificationManifest.java",
            "dev/turboism/mapping/verification/ProtectedExportVerificationManifest.java",
            "dev/turboism/mapping/verification/EditorModelVerificationManifest.java",
        ]
        for relpath in template_free:
            self.assertIn(relpath, rendered)
            self.assertFalse(
                (ROOT / gen.TEMPLATE_ROOT / relpath).exists(),
                f"obsolete authoring template still exists: {relpath}",
            )
            self.assertNotIn("${record:", rendered[relpath])
            self.assertNotIn("<version-matrix:", rendered[relpath])
        # Verify EditorModel uses lazy static methods rather than giant <clinit>
        em_src = rendered["dev/turboism/mapping/verification/EditorModelVerificationManifest.java"]
        self.assertIn("private static Set<String> cubism5_0_00Capabilities()", em_src)
        self.assertIn("private static Set<String> cubism5_3_05Aliases()", em_src)
        self.assertNotIn("ObjectContextMenuVerificationManifest", copy.deepcopy(em_src))

    def test_live_tree_has_zero_templates_and_renders_all_manifests_and_contracts(self) -> None:
        self.assertFalse(
            (ROOT / gen.TEMPLATE_ROOT).exists(),
            "scripts/verification-sources/templates/ must be deleted after migration",
        )
        rendered = gen.render_all(ROOT)
        manifests = [k for k in rendered if k.endswith("VerificationManifest.java")]
        contracts = [k for k in rendered if k.endswith("SelectorContract.java")]
        self.assertGreaterEqual(len(manifests), 41)
        self.assertGreaterEqual(len(contracts), 106)
        for relpath, content in rendered.items():
            self.assertNotIn("${record:", content, f"unresolved placeholder in {relpath}")
            self.assertNotIn("<version-matrix:", content, f"unresolved matrix tag in {relpath}")
        core_src = rendered[
            "dev/turboism/mapping/verification/CorePublicApiVerificationManifest.java"
        ]
        for excluded in ("5.3.00", "5.3.01", "5.3.03"):
            self.assertNotIn(f'CorePublicApiTrustRoots.verificationId("{excluded}")', core_src)
        for included in ("5.3.02", "5.3.04", "5.3.05"):
            self.assertIn(f'CorePublicApiTrustRoots.verificationId("{included}")', core_src)

    def test_manifests_array_dispatch_returns_multiple_relpaths(self) -> None:
        family = {
            "path": "multi.json",
            "records": [],
            "manifests": [
                {"style": "record", "className": "AlphaVerificationManifest"},
                {"style": "record", "className": "BetaVerificationManifest"},
            ],
        }
        self.assertEqual(len(manifest_specs(family)), 2)
        self.assertEqual(
            list(manifest_relpaths(family)),
            [
                "dev/turboism/mapping/verification/AlphaVerificationManifest.java",
                "dev/turboism/mapping/verification/BetaVerificationManifest.java",
            ],
        )

    def test_tiered_record_manifest_renders_tiers_and_for_artifact(self) -> None:
        fn0, rec0 = _fake_record(
            "5.0.00",
            "sample",
            adapter_slice_id="adapter.sample.v50",
            caps=("cubism.sample.read",),
            aliases=("cubism.sample.a",),
        )
        fn1, rec1 = _fake_record(
            "5.3.00",
            "sample",
            adapter_slice_id="adapter.sample.v53",
            caps=("cubism.sample.read", "cubism.sample.write"),
            aliases=("cubism.sample.a", "cubism.sample.b"),
        )
        family = {
            "path": "sample.json",
            "records": [fn0, fn1],
            "manifest": {
                "style": "tiered-record",
                "className": "SampleTieredVerificationManifest",
                "recordSlug": "sample",
                "label": "sample",
                "sliceIdConstants": [
                    {"name": "SLICE_5_0", "fromVersion": "5.0.00"},
                    {"name": "SLICE_5_3", "fromVersion": "5.3.00"},
                ],
                "capabilitySets": [
                    {"name": "CUBISM_5_0_CAPABILITIES", "fromVersion": "5.0.00"},
                    {"name": "CUBISM_5_3_CAPABILITIES", "fromVersion": "5.3.00"},
                ],
                "aliasSets": [
                    {"name": "CUBISM_5_0_ALIASES", "fromVersion": "5.0.00"},
                    {"name": "CUBISM_5_3_ALIASES", "fromVersion": "5.3.00"},
                ],
                "tiers": [
                    {
                        "maxVersion": "5.2.99",
                        "sliceId": "SLICE_5_0",
                        "capabilities": "CUBISM_5_0_CAPABILITIES",
                        "aliases": "CUBISM_5_0_ALIASES",
                    },
                    {
                        "sliceId": "SLICE_5_3",
                        "capabilities": "CUBISM_5_3_CAPABILITIES",
                        "aliases": "CUBISM_5_3_ALIASES",
                    },
                ],
            },
        }
        rendered = render_manifest(family, {fn0: rec0, fn1: rec1})
        self.assertIn("public final class SampleTieredVerificationManifest", rendered)
        self.assertIn("CUBISM_5_0_CAPABILITIES", rendered)
        self.assertIn("CUBISM_5_3_ALIASES", rendered)
        self.assertIn("RECORD_5_0_00", rendered)
        self.assertIn("RECORD_5_3_00", rendered)
        self.assertIn("forArtifact(", rendered)

    def test_simulated_new_cubism_version_auto_generates_manifest_constants(self) -> None:
        fn0, rec0 = _fake_record("5.3.05", "clipmask", caps=("cubism.clipmask.read",))
        fn1, rec1 = _fake_record("5.3.06", "clipmask", caps=("cubism.clipmask.read",))
        family = {
            "path": "clipmask.json",
            "records": [fn0, fn1],
            "manifest": {
                "style": "record",
                "className": "ClipMaskVerificationManifest",
                "recordSlug": "clipmask",
                "label": "clip-mask",
                "reviewedVersionsSince": "5.3.05",
            },
        }
        rendered = render_manifest(family, {fn0: rec0, fn1: rec1})
        self.assertIn('CUBISM_VERSION_5_3_06 = "5.3.06"', rendered)
        self.assertIn("RECORD_5_3_06", rendered)
        self.assertIn('"5.3.06"', rendered)


class SelectorContractRendererTest(unittest.TestCase):
    def test_renders_string_and_set_expressions_including_reviewed_versions(self) -> None:
        contract_spec = {
            "className": "SampleSelectorContract",
            "constants": [
                {"name": "ADAPTER_SLICE_ID", "type": "String", "value": "adapter.sample"},
                {"name": "BASE_ALIAS", "type": "String", "value": "cubism.sample.base"},
                {"name": "ALIAS_REF", "type": "String", "ref": "BASE_ALIAS"},
                {
                    "name": "SUPPORTED_VERSIONS",
                    "type": "Set<String>",
                    "reviewedVersions": {"op": "since", "from": "5.3.00"},
                },
                {
                    "name": "BASE_SET",
                    "type": "Set<String>",
                    "values": ["a", "b"],
                },
                {
                    "name": "EXTRA_SET",
                    "type": "Set<String>",
                    "items": [{"ref": "BASE_ALIAS"}, {"value": "c"}],
                },
                {
                    "name": "COMBINED_SET",
                    "type": "Set<String>",
                    "union": [{"ref": "BASE_SET"}, {"ref": "EXTRA_SET"}],
                },
                {
                    "name": "FILTERED_SET",
                    "type": "Set<String>",
                    "difference": {"base": {"ref": "BASE_SET"}, "exclude": {"values": ["b"]}},
                },
            ],
        }
        self.assertEqual(
            selector_contract_relpath(contract_spec),
            "dev/turboism/mapping/verification/selector/SampleSelectorContract.java",
        )
        rendered = render_selector_contract(contract_spec)
        self.assertIn("public final class SampleSelectorContract", rendered)
        self.assertIn('ADAPTER_SLICE_ID = "adapter.sample"', rendered)
        self.assertIn("ALIAS_REF = BASE_ALIAS;", rendered)
        self.assertIn('ReviewedVersions.since("5.3.00")', rendered)
        self.assertIn("unionAll(", rendered)
        self.assertIn("difference(", rendered)

    def test_live_selector_contract_descriptors_load_all_106_contracts(self) -> None:
        core_contracts = load_selector_contracts(
            ROOT / "scripts/verification-sources/selector-contracts/core.json"
        )
        editor_contracts = load_selector_contracts(
            ROOT / "scripts/verification-sources/selector-contracts/editor-model.json"
        )
        self.assertEqual(len(core_contracts), 2)
        self.assertEqual(len(editor_contracts), 104)

    def test_fails_closed_on_missing_constant_name(self) -> None:
        with self.assertRaises(ManifestRenderError):
            render_selector_contract(
                {
                    "className": "BrokenSelectorContract",
                    "constants": [{"type": "String", "value": "x"}],
                }
            )


if __name__ == "__main__":
    unittest.main()
