"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import json
import re
import sys
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    _WINDOWS_ERROR_PRIVILEGE_NOT_HELD,
    ROOT,
    gen,
)
from generate_python_sdk_tests.plugin_cli_base import _PluginCliAndWheelBase


class PluginCliAndWheelPart1Test(_PluginCliAndWheelBase):
    def test_wheel_contains_plugin_cli_and_entry_points(self) -> None:
        import zipfile

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            src_pkg = tmp_path / "pkg"
            (src_pkg / "turboism").mkdir(parents=True)
            (src_pkg / "turboism" / "__init__.py").write_text('"""SDK."""\n', encoding="utf-8")
            (src_pkg / "turboism" / "py.typed").write_text("", encoding="utf-8")
            dist_dir = tmp_path / "dist-root"

            gen.render_pyproject_dist(dist_dir, src_pkg, "0.70.19")

            pyproject_text = (dist_dir / "pyproject.toml").read_text(encoding="utf-8")
            self.assertIn("[project.scripts]", pyproject_text)
            self.assertIn('turboism-plugin = "turboism.plugin_cli:main"', pyproject_text)

            wheel_path = dist_dir / "dist" / "turboism_sdk-0.70.19-py3-none-any.whl"
            self.assertTrue(wheel_path.is_file())
            with zipfile.ZipFile(wheel_path, "r") as zf:
                names = set(zf.namelist())
                self.assertIn("turboism/plugin_cli.py", names)
                self.assertIn("turboism/_plugin_cli_data.py", names)
                cli_data_text = zf.read("turboism/_plugin_cli_data.py").decode("utf-8")
                self.assertIn("RETIRED_PLUGIN_IDS: frozenset[str]", cli_data_text)
                for retired_id in (
                    (ROOT / "packaging" / "retired-plugins.txt")
                    .read_text(encoding="utf-8")
                    .splitlines()
                ):
                    if retired_id.strip():
                        self.assertIn(repr(retired_id.strip()), cli_data_text)
                self.assertIn("REVIEWED_CUBISM_VERSIONS: tuple[str, ...]", cli_data_text)
                reviewed = json.loads(
                    (ROOT / "compatibility" / "cubism" / "reviewed-releases.json").read_text(
                        encoding="utf-8"
                    )
                )
                for release in reviewed["releases"]:
                    self.assertIn(repr(release["version"]), cli_data_text)
                ep_name = "turboism_sdk-0.70.19.dist-info/entry_points.txt"
                self.assertIn(ep_name, names)
                ep_text = zf.read(ep_name).decode("utf-8")
                self.assertIn("[console_scripts]", ep_text)
                self.assertIn("turboism-plugin = turboism.plugin_cli:main", ep_text)
                record_text = zf.read("turboism_sdk-0.70.19.dist-info/RECORD").decode("utf-8")
                self.assertIn(ep_name, record_text)

    def test_plugin_cli_init_validate_package_determinism_and_negatives(self) -> None:
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "demo"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(plugin_dir),
                        "--id",
                        "com.example.demo-py",
                        "--name",
                        "Demo Py",
                        "--module",
                        "demo_main.py",
                        "--class-name",
                        "DemoPlugin",
                        "--author",
                        "Tester",
                        "--requires-cubism",
                        "true",
                        "--requires-python",
                        ">=3.10",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                zip1, sha1 = cli.package_plugin(
                    plugin_dir, output=tmp_path / "a.zip", skip_vendor=True
                )
                zip2, sha2 = cli.package_plugin(
                    plugin_dir, output=tmp_path / "b.zip", skip_vendor=True
                )
                self.assertEqual(sha1, sha2)
                self.assertEqual(zip1.read_bytes(), zip2.read_bytes())
                self.assertEqual(cli.validate_zip(zip1), [])
                self.assertTrue(
                    Path(f"{zip1}.sha256").read_text(encoding="utf-8").startswith(f"{sha1}  ")
                )

                # Negative: missing environment.requiresCubism
                manifest = json.loads((plugin_dir / "plugin.json").read_text(encoding="utf-8"))
                bad_env = json.loads(json.dumps(manifest))
                del bad_env["environment"]
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_env), encoding="utf-8")
                codes = {i.code for i in cli.validate_directory(plugin_dir)}
                self.assertIn("PLUGIN_META_MISSING_ENVIRONMENT", codes)

                # Negative: invalid turboismApi & PEP 440 & missing AST symbol
                bad_multi = json.loads(json.dumps(manifest))
                bad_multi["turboismApi"] = "[2.0.0,1.0.0)"
                bad_multi["python"]["requiresPython"] = "bad>=spec"
                bad_multi["entry"] = "demo_main.py:MissingClass"
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_multi), encoding="utf-8")
                codes = {i.code for i in cli.validate_directory(plugin_dir)}
                self.assertIn("PLUGIN_META_BAD_VERSION_RANGE", codes)
                self.assertIn("PYTHON_REQUIRES_INVALID", codes)
                self.assertIn("PYTHON_PLUGIN_MISSING_ENTRY_SYMBOL", codes)

                # Negative: ZIP path traversal
                trav_zip = tmp_path / "trav.zip"
                with zipfile.ZipFile(trav_zip, "w") as zf:
                    zf.writestr("../escape.py", "x = 1\n")
                    zf.writestr("plugin.json", json.dumps(manifest))
                trav_codes = {i.code for i in cli.validate_zip(trav_zip)}
                self.assertIn("ARCHIVE_PATH_UNSAFE", trav_codes)

                # Legacy schemaVersion == 2 without turboismApi: validate_directory allows it,
                # but package_plugin rejects it with PLUGIN_META_MISSING.
                legacy_v2 = {
                    "schemaVersion": 2,
                    "id": "com.example.demo-py",
                    "name": "Legacy Py",
                    "version": "1.0.0",
                    "language": "py",
                    "entry": "demo_main.py:DemoPlugin",
                    "environment": {"requiresCubism": True},
                }
                (plugin_dir / "plugin.json").write_text(json.dumps(legacy_v2), encoding="utf-8")
                self.assertEqual(cli.validate_directory(plugin_dir), [])
                with self.assertRaises(ValueError) as pkg_ctx:
                    cli.package_plugin(plugin_dir, output=tmp_path / "legacy.zip", skip_vendor=True)
                self.assertIn("PLUGIN_META_MISSING", str(pkg_ctx.exception))
                self.assertIn("turboismApi", str(pkg_ctx.exception))

                # schemaVersion >= 3 without turboismApi fails validate_directory directly.
                missing_api_v3 = dict(legacy_v2)
                missing_api_v3["schemaVersion"] = 3
                missing_api_v3["category"] = "workflow"
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(missing_api_v3), encoding="utf-8"
                )
                v3_issues = cli.validate_directory(plugin_dir)
                self.assertIn(
                    "PLUGIN_META_MISSING",
                    {i.code for i in v3_issues if i.path == "turboismApi"},
                )
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_cubism_versions_sidecar_init_validate_and_package(self) -> None:
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_sidecar_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)

                # 1. init --requires-cubism (flag without value) writes valid cubism-versions.json
                cubism_dir = tmp_path / "cubism-plugin"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(cubism_dir),
                        "--id",
                        "com.example.cubism-py",
                        "--name",
                        "Cubism Py",
                        "--requires-cubism",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                sidecar_path = cubism_dir / "cubism-versions.json"
                self.assertTrue(sidecar_path.is_file())
                sidecar_doc = json.loads(sidecar_path.read_text(encoding="utf-8"))
                self.assertEqual(sidecar_doc["format"], "turboism.plugin-cubism-versions/v1")
                self.assertEqual(sidecar_doc["plugin"], "com.example.cubism-py")
                self.assertEqual(
                    sidecar_doc["supportedVersions"], list(cli.REVIEWED_CUBISM_VERSIONS)
                )
                self.assertEqual(cli.validate_directory(cubism_dir), [])

                # Package deterministically includes cubism-versions.json and passes post-build check
                pkg1, sha1 = cli.package_plugin(
                    cubism_dir, output=tmp_path / "cubism1.zip", skip_vendor=True
                )
                pkg2, sha2 = cli.package_plugin(
                    cubism_dir, output=tmp_path / "cubism2.zip", skip_vendor=True
                )
                self.assertEqual(sha1, sha2)
                self.assertEqual(pkg1.read_bytes(), pkg2.read_bytes())
                with zipfile.ZipFile(pkg1, "r") as zf:
                    self.assertIn("cubism-versions.json", zf.namelist())
                self.assertEqual(cli.validate_zip(pkg1), [])

                # 2. init with explicit --cubism-versions and --full-feature-versions
                explicit_dir = tmp_path / "explicit-plugin"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(explicit_dir),
                        "--id",
                        "com.example.explicit-py",
                        "--requires-cubism",
                        "true",
                        "--cubism-versions",
                        "5.2.03,5.3.05",
                        "--full-feature-versions",
                        "5.3.05",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                explicit_doc = json.loads(
                    (explicit_dir / "cubism-versions.json").read_text(encoding="utf-8")
                )
                self.assertEqual(explicit_doc["supportedVersions"], ["5.2.03", "5.3.05"])
                self.assertEqual(explicit_doc["fullFeatureVersions"], ["5.3.05"])
                self.assertEqual(cli.validate_directory(explicit_dir), [])

                # 3. init with --requires-cubism false does NOT write cubism-versions.json
                no_cubism_dir = tmp_path / "no-cubism-plugin"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(no_cubism_dir),
                        "--id",
                        "com.example.no-cubism-py",
                        "--requires-cubism",
                        "false",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                self.assertFalse((no_cubism_dir / "cubism-versions.json").exists())
                self.assertEqual(cli.validate_directory(no_cubism_dir), [])

                # 4. Negative sidecar validations in both directory and ZIP forms
                base_manifest = (cubism_dir / "plugin.json").read_text(encoding="utf-8")
                base_main = (cubism_dir / "main.py").read_text(encoding="utf-8")
                too_many = [f"5.{i}.00" for i in range(257)]
                bad_cases: list[tuple[str, bytes]] = [
                    ("CUBISM_SIDECAR_TOO_LARGE", b" " * (cli.MAX_SIDECAR_BYTES + 1)),
                    ("CUBISM_SIDECAR_INVALID_JSON", b"{bad json"),
                    (
                        "CUBISM_SIDECAR_INVALID_JSON",
                        b'{"format":"turboism.plugin-cubism-versions/v1","format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.cubism-py","supportedVersions":["5.3.05"]}',
                    ),
                    ("CUBISM_SIDECAR_NOT_AN_OBJECT", b"[]"),
                    ("CUBISM_SIDECAR_NOT_AN_OBJECT", b""),
                    (
                        "CUBISM_SIDECAR_BAD_FORMAT",
                        b'{"format":"turboism.plugin-cubism-versions/v2","plugin":"com.example.cubism-py","supportedVersions":["5.3.05"]}',
                    ),
                    (
                        "CUBISM_SIDECAR_PLUGIN_MISMATCH",
                        b'{"format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.other","supportedVersions":["5.3.05"]}',
                    ),
                    (
                        "CUBISM_SIDECAR_MISSING_VERSIONS",
                        b'{"format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.cubism-py","supportedVersions":[]}',
                    ),
                    (
                        "CUBISM_SIDECAR_BAD_VERSION",
                        b'{"format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.cubism-py","supportedVersions":["5.3"]}',
                    ),
                    (
                        "CUBISM_SIDECAR_DUPLICATE_VERSION",
                        b'{"format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.cubism-py","supportedVersions":["5.3.05","5.3.05"]}',
                    ),
                    (
                        "CUBISM_SIDECAR_TOO_MANY_VERSIONS",
                        json.dumps(
                            {
                                "format": "turboism.plugin-cubism-versions/v1",
                                "plugin": "com.example.cubism-py",
                                "supportedVersions": too_many,
                            }
                        ).encode("utf-8"),
                    ),
                    (
                        "CUBISM_SIDECAR_FULL_FEATURE_NOT_SUPPORTED",
                        b'{"format":"turboism.plugin-cubism-versions/v1","plugin":"com.example.cubism-py","supportedVersions":["5.2.03"],"fullFeatureVersions":["5.3.05"]}',
                    ),
                ]
                for idx, (expected_code, payload) in enumerate(bad_cases):
                    sidecar_path.write_bytes(payload)
                    dir_codes = {i.code for i in cli.validate_directory(cubism_dir)}
                    self.assertIn(expected_code, dir_codes, f"dir case {idx}: {dir_codes}")

                    bad_zip = tmp_path / f"bad-{idx}.zip"
                    with zipfile.ZipFile(bad_zip, "w") as zf:
                        zf.writestr("plugin.json", base_manifest)
                        zf.writestr("main.py", base_main)
                        zf.writestr("cubism-versions.json", payload)
                    zip_codes = {i.code for i in cli.validate_zip(bad_zip)}
                    self.assertIn(expected_code, zip_codes, f"zip case {idx}: {zip_codes}")

                # 5. Symlinked cubism-versions.json is rejected
                external_sidecar = tmp_path / "external-sidecar.json"
                external_sidecar.write_text(json.dumps(sidecar_doc), encoding="utf-8")
                sidecar_path.unlink()
                try:
                    sidecar_path.symlink_to(external_sidecar)
                except OSError as exc:
                    if getattr(exc, "winerror", None) != _WINDOWS_ERROR_PRIVILEGE_NOT_HELD:
                        raise
                    self.skipTest("symlinks are not creatable on this platform")
                symlink_codes = {i.code for i in cli.validate_directory(cubism_dir)}
                self.assertIn("ARCHIVE_SYMLINK", symlink_codes)
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_docstring_usage_matches_build_parser(self) -> None:
        import argparse

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_usage_doc_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            doc = cli.__doc__ or ""
            self.assertIn("Usage:", doc)
            usage_section = doc.split("Usage:", 1)[1]
            usage_lines = [
                line.strip()
                for line in usage_section.splitlines()
                if line.strip().startswith("turboism-plugin ")
            ]
            self.assertTrue(usage_lines, f"Expected Usage lines in plugin_cli.__doc__: {doc!r}")

            parser = cli.build_parser()
            subparsers_action = next(
                action
                for action in parser._actions
                if isinstance(action, argparse._SubParsersAction)
            )
            subparser_map: dict[str, argparse.ArgumentParser] = dict(subparsers_action.choices)

            documented_commands: dict[str, str] = {}
            for line in usage_lines:
                parts = line.split()
                self.assertGreaterEqual(len(parts), 2, f"Malformed usage line: {line!r}")
                cmd = parts[1]
                documented_commands[cmd] = line

            self.assertEqual(set(documented_commands.keys()), set(subparser_map.keys()))

            for cmd, line in documented_commands.items():
                sub_parser = subparser_map[cmd]
                valid_long_opts = {
                    opt
                    for action in sub_parser._actions
                    for opt in action.option_strings
                    if opt.startswith("--")
                }
                positional_actions = [
                    action for action in sub_parser._actions if not action.option_strings
                ]
                documented_long_opts = set(re.findall(r"--[a-z0-9][a-z0-9-]*", line))
                self.assertTrue(
                    documented_long_opts.issubset(valid_long_opts),
                    f"Usage line for {cmd!r} documents unknown option(s) "
                    f"{documented_long_opts - valid_long_opts}: {line!r}",
                )
                if not positional_actions:
                    # Commands with no positional arguments (such as `init`) must not document
                    # a bare positional token right after the subcommand name.
                    after_cmd = line.split(f"turboism-plugin {cmd}", 1)[1].strip()
                    self.assertTrue(
                        after_cmd.startswith("[--") or after_cmd.startswith("--"),
                        f"Usage line for {cmd!r} must not document a positional argument: {line!r}",
                    )
                else:
                    # All optional positionals (nargs='?') should be bracketed as [...], not <...>.
                    all_optional = all(a.nargs in ("?", "*") for a in positional_actions)
                    if all_optional:
                        after_cmd = line.split(f"turboism-plugin {cmd}", 1)[1].strip()
                        self.assertFalse(
                            after_cmd.startswith("<"),
                            f"Usage line for {cmd!r} should mark optional positional in [...]: {line!r}",
                        )

            self.assertNotIn("--vendor]", doc)
            self.assertNotIn("--strict]", doc)
            self.assertIn("turboism-plugin init [--dir <directory>] [options]", doc)
            self.assertIn(
                "turboism-plugin validate [directory-or-zip] [--json] [--strict-preflight]",
                doc,
            )
            self.assertIn(
                "turboism-plugin package [directory] [--output <file.zip>] [--skip-vendor] [--no-sha256] [--strict-preflight]",
                doc,
            )
        finally:
            sys.modules.pop(spec.name, None)
