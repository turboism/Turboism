#!/usr/bin/env python3
"""Unit tests for the turboism_dev shared package."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

# Add scripts directory to sys.path so turboism_dev can be imported
SCRIPTS_DIR = Path(__file__).resolve().parents[1]
import sys

if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import turboism_dev
from turboism_dev.class_pins import (
    ClassPinError,
    canonical,
    declared_versions,
    expand,
    fold,
    load,
    write,
)
from turboism_dev.family_records import (
    expand_ranges,
    ranges,
    resolve_family_packs,
    resolve_family_records,
)
from turboism_dev.hashing import (
    sha256_bytes,
    sha256_file,
    sha256_file_and_size,
    sha256_json,
    sha256_text,
)
from turboism_dev.java_source import mask_java_source
from turboism_dev.json_io import atomic_write_json, dump_json, read_json, write_json
from turboism_dev.paths import REPO_ROOT, repo_root, scripts_dir
from turboism_dev.versions import (
    compact_to_dotted,
    compare_cubism_versions,
    cubism_version_key,
    dotted_to_compact,
    framework_version,
    missing_higher,
    parse_cubism_version,
    version_tag,
)


class TestTurboismDevPaths(unittest.TestCase):
    def test_repo_root_default(self) -> None:
        root = repo_root()
        self.assertTrue((root / "gradle/common-java.gradle.kts").is_file())
        self.assertEqual(root, REPO_ROOT)

    def test_repo_root_with_anchor(self) -> None:
        scripts = scripts_dir()
        self.assertEqual(repo_root(scripts), REPO_ROOT)
        self.assertEqual(repo_root(scripts / "test"), REPO_ROOT)

    def test_repo_root_rejects_anchor_outside_repository(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(ValueError):
                repo_root(tmp)

    def test_scripts_dir(self) -> None:
        self.assertEqual(scripts_dir(), REPO_ROOT / "scripts")

    def test_repo_root_resolves_from_deeply_nested_temp_repo(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            fake_root = Path(tmp).resolve()
            (fake_root / "settings.gradle.kts").write_text("", encoding="utf-8")
            deep = fake_root / "scripts" / "a" / "b" / "c" / "d" / "tool.py"
            deep.parent.mkdir(parents=True, exist_ok=True)
            deep.write_text("# stub\n", encoding="utf-8")
            self.assertEqual(repo_root(deep), fake_root)
            self.assertEqual(scripts_dir(deep), fake_root / "scripts")

    def test_submodule_import_succeeds_without_repo_markers(self) -> None:
        import subprocess

        with tempfile.TemporaryDirectory() as tmp:
            scripts_copy = Path(tmp) / "tool" / "scripts"
            pkg_copy = scripts_copy / "turboism_dev"
            pkg_copy.mkdir(parents=True)
            for py_file in (SCRIPTS_DIR / "turboism_dev").glob("*.py"):
                (pkg_copy / py_file.name).write_bytes(py_file.read_bytes())
            code = (
                "import sys\n"
                "sys.path.insert(0, sys.argv[1])\n"
                "from turboism_dev.hashing import sha256_json\n"
                "from turboism_dev.json_io import dump_json\n"
                "assert len(sha256_json({'ok': True})) == 64\n"
                "assert dump_json({'ok': True}).strip()\n"
                "import turboism_dev\n"
                "try:\n"
                "    _ = turboism_dev.REPO_ROOT\n"
                "    raise SystemExit('expected ValueError')\n"
                "except ValueError:\n"
                "    pass\n"
            )
            subprocess.run(
                [sys.executable, "-I", "-B", "-c", code, str(scripts_copy)],
                check=True,
                capture_output=True,
                text=True,
            )


class TestTurboismDevFamilyRecords(unittest.TestCase):
    VERSIONS = ["5.0.00", "5.1.00", "5.2.00", "5.3.00", "5.3.05"]

    def test_expand_ranges_open_closed_and_single(self) -> None:
        self.assertEqual(self.VERSIONS, expand_ranges("5.0.00-", self.VERSIONS))
        self.assertEqual(["5.1.00", "5.2.00"], expand_ranges("5.1.00-5.2.00", self.VERSIONS))
        self.assertEqual(
            ["5.0.00", "5.3.00", "5.3.05"], expand_ranges("5.0.00,5.3.00-", self.VERSIONS)
        )
        self.assertEqual("5.1.00-", ranges(["5.1.00", "5.2.00", "5.3.00", "5.3.05"], self.VERSIONS))

    def test_expand_ranges_rejects_invalid_specs(self) -> None:
        with self.assertRaises(ValueError):
            expand_ranges("5.9.99-", self.VERSIONS)
        with self.assertRaises(ValueError):
            expand_ranges("5.3.00-5.1.00", self.VERSIONS)
        with self.assertRaises(ValueError):
            expand_ranges("5.0.00-5.2.00,5.1.00-", self.VERSIONS)

    def test_resolve_family_records_and_packs(self) -> None:
        doc = {
            "recordSpecs": [
                {"slugs": ["alpha", "beta"], "versions": "5.0.00-"},
                {"slug": "gamma", "versions": "5.3.00-"},
            ],
            "packSpecs": [{"slug": "alpha", "versions": "5.2.00-"}],
        }
        resolved = resolve_family_records(doc, self.VERSIONS)
        self.assertEqual(len(resolved), 12)
        self.assertIn("cubism-5.0.00-alpha.json", resolved)
        self.assertIn("cubism-5.3.05-gamma.json", resolved)
        self.assertNotIn("cubism-5.0.00-gamma.json", resolved)
        self.assertEqual(resolved, sorted(resolved))

        packs = resolve_family_packs(doc, self.VERSIONS)
        self.assertEqual(
            packs,
            [
                "cubism-5.2.00-alpha.json",
                "cubism-5.3.00-alpha.json",
                "cubism-5.3.05-alpha.json",
            ],
        )

    def test_resolve_family_records_backward_compatible_with_legacy_records(self) -> None:
        doc = {"records": ["cubism-5.0.00-legacy.json"]}
        self.assertEqual(["cubism-5.0.00-legacy.json"], resolve_family_records(doc))


class TestTurboismDevJsonIo(unittest.TestCase):
    def test_read_write_dump_json(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            file_path = Path(tmp) / "sub" / "data.json"
            data = {"name": "Turboism", "tags": [1, 2, 3], "unicode": "中文"}
            write_json(file_path, data)
            self.assertTrue(file_path.is_file())

            loaded = read_json(file_path)
            self.assertEqual(loaded, data)

            rendered = dump_json(data, indent=2)
            self.assertTrue(rendered.endswith("\n"))
            self.assertIn("中文", rendered)

    def test_atomic_write_json_replaces_and_leaves_no_temp_files(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            file_path = Path(tmp) / "nested" / "state.json"
            atomic_write_json(file_path, {"b": 2, "a": 1}, sort_keys=True)
            self.assertEqual({"a": 1, "b": 2}, read_json(file_path))
            self.assertEqual(["state.json"], [p.name for p in file_path.parent.iterdir()])

            atomic_write_json(file_path, {"a": 3, "unicode": "中文"}, sort_keys=True)
            self.assertEqual({"a": 3, "unicode": "中文"}, read_json(file_path))
            self.assertEqual(["state.json"], [p.name for p in file_path.parent.iterdir()])


class TestTurboismDevHashing(unittest.TestCase):
    def test_sha256_bytes_and_text(self) -> None:
        empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        self.assertEqual(empty, sha256_bytes(b""))
        self.assertEqual(empty, sha256_text(""))
        self.assertEqual(sha256_bytes("中文".encode()), sha256_text("中文"))

    def test_sha256_file_and_size_chunked(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            payload = b"turboism-hash-payload-" * 500
            file_path = Path(tmp) / "blob.bin"
            file_path.write_bytes(payload)
            expected = sha256_bytes(payload)
            self.assertEqual(expected, sha256_file(file_path, chunk_size=64))
            self.assertEqual(
                (expected, len(payload)),
                sha256_file_and_size(file_path, chunk_size=64),
            )

    def test_sha256_json_is_key_order_independent(self) -> None:
        self.assertEqual(
            sha256_json({"b": 2, "a": [1, "中文"]}),
            sha256_json({"a": [1, "中文"], "b": 2}),
        )


class TestTurboismDevJavaSource(unittest.TestCase):
    def _assert_offsets_and_comments(
        self, source: str, masked: str, comments: list[tuple[int, int, str]]
    ) -> None:
        self.assertEqual(len(masked), len(source))
        source_newlines = [idx for idx, ch in enumerate(source) if ch == "\n"]
        masked_newlines = [idx for idx, ch in enumerate(masked) if ch == "\n"]
        self.assertEqual(masked_newlines, source_newlines)
        for start, end, raw in comments:
            self.assertEqual(source[start:end], raw)
            masked_slice = masked[start:end]
            self.assertTrue(
                all(ch in (" ", "\n") for ch in masked_slice),
                f"expected masked comment slice to contain only spaces/newlines: {masked_slice!r}",
            )

    def test_mask_java_source_reexported_at_package_level(self) -> None:
        self.assertIs(turboism_dev.mask_java_source, mask_java_source)
        self.assertIn("mask_java_source", turboism_dev.__all__)

    def test_mask_java_source_literals_text_blocks_and_comments(self) -> None:
        source = (
            "class Sample {\n"
            '    String s = "escaped \\"quote\\" and // not comment";\n'
            "    char c = '\\'';\n"
            '    String tb = """\n'
            '        line with \\""" escaped triple quote\n'
            "        /* not a comment */\n"
            '        """;\n'
            "    // single-line rationale\n"
            "    /* multi-line\n"
            "       block comment */\n"
            "    int ok = 1;\n"
            "}"
        )
        masked, comments = mask_java_source(source)
        self._assert_offsets_and_comments(source, masked, comments)

        self.assertIn("class Sample {", masked)
        self.assertIn("int ok = 1;", masked)
        self.assertNotIn("escaped", masked)
        self.assertNotIn("not a comment", masked)
        self.assertNotIn("single-line rationale", masked)
        self.assertNotIn("block comment", masked)

        self.assertEqual(
            [raw for _, _, raw in comments],
            [
                "// single-line rationale",
                "/* multi-line\n       block comment */",
            ],
        )

    def test_mask_java_source_line_comment_at_eof_without_newline(self) -> None:
        source = "int x = 1; // trailing eof comment"
        masked, comments = mask_java_source(source)
        self._assert_offsets_and_comments(source, masked, comments)
        self.assertEqual(masked[:11], "int x = 1; ")
        self.assertEqual(masked[11:], " " * (len(source) - 11))
        self.assertEqual(comments, [(11, len(source), "// trailing eof comment")])

    def test_mask_java_source_unterminated_literals_and_block_comment(self) -> None:
        cases = [
            ('String s = "unterminated', []),
            ("char c = 'u", []),
            ('String tb = """\nunterminated\ntext block', []),
            ("int x = 1; /* unterminated\ncomment", ["/* unterminated\ncomment"]),
        ]
        for source, expected_comments in cases:
            with self.subTest(source=source):
                masked, comments = mask_java_source(source)
                self._assert_offsets_and_comments(source, masked, comments)
                self.assertEqual([raw for _, _, raw in comments], expected_comments)


class TestTurboismDevVersions(unittest.TestCase):
    def test_cubism_version_key(self) -> None:
        self.assertEqual(cubism_version_key("5.2.03"), (5, 2, 3))
        self.assertEqual(cubism_version_key("5.3.00"), (5, 3, 0))
        self.assertEqual(cubism_version_key("5203"), (5, 2, 3))
        # Sorting check
        versions = ["5.3.01", "5.2.03", "5.3.00", "5.1.00"]
        sorted_versions = sorted(versions, key=cubism_version_key)
        self.assertEqual(sorted_versions, ["5.1.00", "5.2.03", "5.3.00", "5.3.01"])

    def test_parse_cubism_version(self) -> None:
        self.assertEqual(parse_cubism_version("5.2.03"), (2, 3))
        self.assertEqual(parse_cubism_version("5.3.00"), (3, 0))
        with self.assertRaises(ValueError):
            parse_cubism_version("invalid")

    def test_compare_cubism_versions(self) -> None:
        self.assertEqual(compare_cubism_versions("5.2.03", "5.3.00"), -1)
        self.assertEqual(compare_cubism_versions("5.3.00", "5.3.00"), 0)
        self.assertEqual(compare_cubism_versions("5.3.01", "5.3.00"), 1)

    def test_conversions(self) -> None:
        self.assertEqual(compact_to_dotted("5203"), "5.2.03")
        self.assertEqual(compact_to_dotted("5300"), "5.3.00")
        self.assertEqual(dotted_to_compact("5.2.03"), "5203")
        self.assertEqual(dotted_to_compact("5.3.00"), "5300")
        self.assertEqual(version_tag("5.2.03"), "5_2_03")

    def test_missing_higher(self) -> None:
        declared = {"5.2.01", "5.2.02"}
        admitted = {"5.2.01", "5.2.02", "5.2.03", "5.3.00"}
        missing = missing_higher(declared, admitted)
        self.assertEqual(missing, {"5.2.03"})

    def test_framework_version(self) -> None:
        ver = framework_version()
        self.assertTrue(bool(ver))
        self.assertRegex(ver, r"^\d+\.\d+\.\d+$")


class TestTurboismDevClassPins(unittest.TestCase):
    """Compact and legacy shapes must expand to the same version -> classes map."""

    VERSIONS = ("5.0.00", "5.0.01", "5.1.00")
    LEGACY = {
        "5.0.00": ["com/example/A", "com/example/B"],
        "5.0.01": ["com/example/A", "com/example/B"],
        "5.1.00": ["com/example/A"],
    }

    def test_legacy_and_compact_expand_identically(self) -> None:
        compact = {
            "default": ["com/example/A", "com/example/B"],
            "overrides": {"5.1.00": ["com/example/A"]},
        }
        self.assertEqual(self.LEGACY, expand(self.LEGACY, self.VERSIONS))
        self.assertEqual(self.LEGACY, expand(compact, self.VERSIONS))

    def test_default_covers_a_version_the_file_does_not_name(self) -> None:
        compact = {"default": ["com/example/A"]}
        self.assertEqual(
            {"5.0.00": ["com/example/A"], "5.2.03": ["com/example/A"]},
            expand(compact, ("5.0.00", "5.2.03")),
        )

    def test_fold_keeps_only_differing_versions_as_overrides(self) -> None:
        self.assertEqual(
            {
                "default": ["com/example/A", "com/example/B"],
                "overrides": {"5.1.00": ["com/example/A"]},
            },
            fold(self.LEGACY, self.VERSIONS),
        )

    def test_fold_of_an_identical_table_drops_the_overrides_block(self) -> None:
        identical = {version: ["com/example/A"] for version in self.VERSIONS}
        self.assertEqual({"default": ["com/example/A"]}, fold(identical, self.VERSIONS))

    def test_fold_round_trips_through_expand(self) -> None:
        folded = fold(self.LEGACY, self.VERSIONS)
        self.assertEqual(self.LEGACY, expand(folded, self.VERSIONS))

    def test_compact_requires_the_admitted_versions(self) -> None:
        with self.assertRaises(ClassPinError):
            expand({"default": ["com/example/A"]})

    def test_compact_rejects_unknown_fields(self) -> None:
        with self.assertRaises(ClassPinError):
            expand({"default": ["com/example/A"], "5.0.00": ["com/example/A"]}, self.VERSIONS)

    def test_compact_rejects_an_unadmitted_override(self) -> None:
        with self.assertRaises(ClassPinError):
            expand(
                {"default": ["com/example/A"], "overrides": {"5.4.00": ["com/example/B"]}},
                self.VERSIONS,
            )

    def test_compact_rejects_a_redundant_override(self) -> None:
        with self.assertRaises(ClassPinError):
            expand(
                {"default": ["com/example/A"], "overrides": {"5.0.00": ["com/example/A"]}},
                self.VERSIONS,
            )

    def test_blank_and_duplicate_targets_fail_closed(self) -> None:
        for block in ([""], ["   "], ["com/example/A", "com/example/A"]):
            with self.subTest(block=block):
                with self.assertRaises(ClassPinError):
                    expand({"5.0.00": block}, self.VERSIONS)
                with self.assertRaises(ClassPinError):
                    expand({"default": block}, self.VERSIONS)

    def test_empty_blocks_fail_closed(self) -> None:
        with self.assertRaises(ClassPinError):
            expand({"5.0.00": []}, self.VERSIONS)
        with self.assertRaises(ClassPinError):
            expand({"default": []}, self.VERSIONS)

    def test_canonical_orders_default_first_and_sorts_overrides(self) -> None:
        document = {
            "overrides": {"5.1.00": ["com/example/A"], "5.0.00": ["com/example/C"]},
            "default": ["com/example/A"],
        }
        self.assertEqual(
            {
                "default": ["com/example/A"],
                "overrides": {"5.0.00": ["com/example/C"], "5.1.00": ["com/example/A"]},
            },
            canonical(document),
        )

    def test_declared_versions_skips_non_version_keys(self) -> None:
        self.assertEqual(["5.0.00"], declared_versions({"default": [], "5.0.00": []}))

    def test_load_and_write_round_trip(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "pins.json"
            write(path, fold(self.LEGACY, self.VERSIONS))
            self.assertEqual(self.LEGACY, load(path, self.VERSIONS))
            self.assertIn('"default"', path.read_text(encoding="utf-8"))

    def test_load_reports_the_offending_path(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "pins.json"
            path.write_text('{"default": []}', encoding="utf-8")
            with self.assertRaisesRegex(ClassPinError, "pins.json"):
                load(path, self.VERSIONS)

    def test_schema_v2_ranges_and_sparse_value_overrides(self) -> None:
        from turboism_dev import class_pins

        doc = {
            "format": "turboism.host-table/v2",
            "schemaVersion": 2,
            "supportedSince": "5.0.01",
            "default": ["com/example/Modern"],
            "overrides": {"5.0.00..5.0.01": ["com/example/Legacy"]},
            "values": {
                "default": {"shared": "s", "owner": "ModernOwner", "extra": "yes"},
                "overrides": {
                    "5.0.00..5.0.01": {"owner": "LegacyOwner", "extra": None},
                },
            },
        }
        expanded = class_pins.expand(doc, self.VERSIONS, require_v2=True)
        self.assertEqual(["com/example/Legacy"], expanded["5.0.00"])
        self.assertEqual(["com/example/Legacy"], expanded["5.0.01"])
        self.assertEqual(["com/example/Modern"], expanded["5.1.00"])

        values = class_pins.expand_values(doc, self.VERSIONS)
        self.assertEqual({"shared": "s", "owner": "LegacyOwner"}, values["5.0.00"])
        self.assertEqual({"shared": "s", "owner": "LegacyOwner"}, values["5.0.01"])
        self.assertEqual({"shared": "s", "owner": "ModernOwner", "extra": "yes"}, values["5.1.00"])
        with self.assertRaises(ClassPinError):
            class_pins.expand({**doc, "supportedSince": "9.9.99"}, self.VERSIONS, require_v2=True)

    def test_schema_v2_rejects_bad_header_and_overlapping_ranges(self) -> None:
        from turboism_dev import class_pins

        with self.assertRaises(ClassPinError):
            class_pins.expand({"default": ["com/example/A"]}, self.VERSIONS, require_v2=True)
        with self.assertRaises(ClassPinError):
            class_pins.expand(
                {
                    "format": "turboism.host-table/v2",
                    "schemaVersion": 1,
                    "default": ["com/example/A"],
                },
                self.VERSIONS,
                require_v2=True,
            )
        with self.assertRaises(ClassPinError):
            class_pins.expand(
                {
                    "format": "turboism.host-table/v2",
                    "schemaVersion": 2,
                    "default": ["com/example/A"],
                    "overrides": {
                        "5.0.00..5.0.01": ["com/example/B"],
                        "5.0.01..5.1.00": ["com/example/C"],
                    },
                },
                self.VERSIONS,
                require_v2=True,
            )

    def test_host_table_bindings_validate_and_render(self) -> None:
        import generate_host_table_bindings as bindings

        paths = bindings.validate_all_tables(REPO_ROOT)
        self.assertEqual(121, len(paths))
        rendered_by_path = bindings.render_optimization_host_name_bindings(REPO_ROOT)
        self.assertEqual(len(bindings.OPTIMIZATION_HOST_TABLE_BINDINGS), len(rendered_by_path))
        combined = "\n".join(rendered_by_path.values())
        for _, class_name in bindings.OPTIMIZATION_HOST_TABLE_BINDINGS:
            self.assertIn(f"public final class {class_name} {{", combined)
        for method in (
            "classEdgeHelper",
            "errorOwner",
            "textureUploadPreparationTarget",
            "docLoadDesc",
            "renderSystem",
            "renderImplDescriptor",
            "shaderHelper",
            "math",
            "legacyOverlayMethod",
        ):
            self.assertIn(f"public static String {method}(final String version)", combined)
        versions_java = bindings.render_host_table_versions(REPO_ROOT)
        self.assertIn("package dev.turboism.internal;", versions_java)
        self.assertIn('"host-symbols"', versions_java)
        self.assertIn('"host-symbols:modelingSelection.supportedSince"', versions_java)


class TestImportMechanism(unittest.TestCase):
    """Entry points put scripts/ on sys.path themselves; no shared _bootstrap module."""

    def test_no_bootstrap_modules(self) -> None:
        self.assertEqual([], sorted(SCRIPTS_DIR.rglob("_bootstrap.py")))

    def test_preview_scripts_stay_self_contained(self) -> None:
        # Preview scripts reuse turboism_dev.hashing and turboism_dev.json_io and must
        # wire scripts/ onto sys.path themselves rather than relying on a _bootstrap module.
        offenders = []
        for path in sorted((SCRIPTS_DIR / "preview").rglob("*.py")):
            text = path.read_text(encoding="utf-8")
            if "turboism_dev" in text and "sys.path.insert" not in text:
                offenders.append(path.relative_to(SCRIPTS_DIR).as_posix())
        self.assertEqual([], offenders)

    def test_scripts_package_exposes_scripts_dir(self) -> None:
        import subprocess

        code = "import sys, scripts; from turboism_dev.paths import REPO_ROOT; print(sys.path[0])"
        result = subprocess.run(
            [sys.executable, "-c", code],
            cwd=SCRIPTS_DIR.parent,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertEqual(str(SCRIPTS_DIR), result.stdout.strip())


if __name__ == "__main__":
    unittest.main()
