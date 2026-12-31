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
    render_manifest,
    render_slice_catalog,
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


if __name__ == "__main__":
    unittest.main()
