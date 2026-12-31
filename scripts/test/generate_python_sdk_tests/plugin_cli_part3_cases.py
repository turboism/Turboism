"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    ROOT,
)
from generate_python_sdk_tests.plugin_cli_base import _PluginCliAndWheelBase


class PluginCliAndWheelPart3Test(_PluginCliAndWheelBase):
    def test_plugin_cli_disallowed_extensions_native_warnings_and_compression_ratio(self) -> None:
        import contextlib
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_ext_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "ext-plugin"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(plugin_dir),
                        "--id",
                        "com.example.ext-plugin",
                        "--requires-cubism",
                        "false",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)

                # Disallowed extensions in source directory are rejected by validate, skipped by package.
                for fname in ("stale.pyc", "opt.pyo", "vendor/dep.whl", "vendor/legacy.egg"):
                    target_f = plugin_dir / fname
                    target_f.parent.mkdir(parents=True, exist_ok=True)
                    target_f.write_bytes(b"dummy")

                dir_issues = cli.validate_directory(plugin_dir)
                disallowed_paths = {
                    i.path for i in dir_issues if i.code == "ARCHIVE_DISALLOWED_EXTENSION"
                }
                self.assertEqual(
                    disallowed_paths,
                    {"stale.pyc", "opt.pyo", "vendor/dep.whl", "vendor/legacy.egg"},
                )

                # package_plugin skips .pyc/.pyo/.whl/.egg and builds a clean ZIP.
                built_zip, _sha = cli.package_plugin(
                    plugin_dir, output=tmp_path / "clean.zip", skip_vendor=True
                )
                with zipfile.ZipFile(built_zip, "r") as zf:
                    names = set(zf.namelist())
                    for forbidden in (
                        "stale.pyc",
                        "opt.pyo",
                        "vendor/dep.whl",
                        "vendor/legacy.egg",
                    ):
                        self.assertNotIn(forbidden, names)
                self.assertEqual(cli.validate_zip(built_zip), [])

                # Remove disallowed files and test disallowed extensions inside a ZIP directly.
                for fname in ("stale.pyc", "opt.pyo", "vendor/dep.whl", "vendor/legacy.egg"):
                    (plugin_dir / fname).unlink()

                for bad_name in ("a.pyc", "b.pyo", "vendor/c.whl", "vendor/d.egg"):
                    bad_zip = tmp_path / f"bad-{bad_name.replace('/', '_')}.zip"
                    with zipfile.ZipFile(bad_zip, "w") as zf:
                        zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                        zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                        zf.writestr("vendor/", b"")
                        zf.writestr(bad_name, b"binary")
                    self.assertIn(
                        "ARCHIVE_DISALLOWED_EXTENSION",
                        {i.code for i in cli.validate_zip(bad_zip)},
                    )

                # Native extensions (.so, .pyd, .dll, .dylib, .so.1) emit non-blocking NATIVE_OR_UNSAFE warnings.
                native_files = (
                    "vendor/libfoo.so",
                    "vendor/libbar.so.1",
                    "vendor/mod.pyd",
                    "vendor/win.dll",
                    "vendor/mac.dylib",
                )
                for nfile in native_files:
                    (plugin_dir / nfile).write_bytes(b"\x7fELF")

                stdout_buf = io.StringIO()
                with contextlib.redirect_stdout(stdout_buf):
                    val_rc = cli.main(["validate", "--json", str(plugin_dir)])
                self.assertEqual(val_rc, 0)
                val_payload = json.loads(stdout_buf.getvalue())
                self.assertTrue(val_payload["valid"])
                self.assertEqual(val_payload["issues"], [])
                self.assertEqual(len(val_payload["warnings"]), len(native_files))
                for warning in val_payload["warnings"]:
                    self.assertEqual(warning["code"], "ARCHIVE_NATIVE_EXTENSION")
                    self.assertEqual(warning["severity"], "warning")
                    self.assertIn("NATIVE_OR_UNSAFE", warning["message"])

                # Packaging with native extensions still succeeds and validate_zip emits the same warnings with rc=0.
                native_zip, _ = cli.package_plugin(
                    plugin_dir, output=tmp_path / "native.zip", skip_vendor=True
                )
                zip_stdout = io.StringIO()
                with contextlib.redirect_stdout(zip_stdout):
                    zip_rc = cli.main(["validate", "--json", str(native_zip)])
                self.assertEqual(zip_rc, 0)
                zip_payload = json.loads(zip_stdout.getvalue())
                self.assertTrue(zip_payload["valid"])
                self.assertEqual(zip_payload["issues"], [])
                self.assertEqual(len(zip_payload["warnings"]), len(native_files))

                # Compression ratio > 100 is rejected by validate_zip.
                bomb_zip = tmp_path / "ratio.zip"
                with zipfile.ZipFile(
                    bomb_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9
                ) as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("vendor/", b"")
                    zf.writestr("vendor/zeros.txt", b"A" * (200 * 1024))
                self.assertIn(
                    "ARCHIVE_COMPRESSION_RATIO",
                    {i.code for i in cli.validate_zip(bomb_zip)},
                )
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_python_ast_quotas_and_encoding_preflight(self) -> None:
        import contextlib
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_ast_quota_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "quota-plugin"
                cli.init_project(
                    plugin_dir,
                    plugin_id="com.example.quota-plugin",
                    name="Quota Plugin",
                    description="Quota preflight test plugin.",
                    module_path="main.py",
                    class_name="QuotaPlugin",
                    author="Tester",
                    license_name="MIT",
                    requires_cubism=False,
                    ui="none",
                    requires_python=">=3.10",
                    vendor_dir="vendor",
                    turboism_api="[0.70.19,)",
                    category="workflow",
                )

                # 1. Single .py file exceeding 2 MiB blocks both validate and package.
                oversized = plugin_dir / "huge.py"
                oversized.write_bytes(b"#" * (cli._MAX_PYTHON_FILE_BYTES + 1))
                dir_codes = {i.code for i in cli.validate_directory(plugin_dir)}
                self.assertIn("PYTHON_SOURCE_FILE_TOO_LARGE", dir_codes)
                with self.assertRaisesRegex(ValueError, "PYTHON_SOURCE_FILE_TOO_LARGE"):
                    cli.package_plugin(plugin_dir, output=tmp_path / "huge.zip", skip_vendor=True)
                oversized.unlink()

                # 2. Invalid UTF-8 in non-entry .py blocks directory and .zip validation.
                bad_utf8 = plugin_dir / "bad_utf8.py"
                bad_utf8.write_bytes(b"\xff\xfe\xfa\n")
                self.assertIn(
                    "PYTHON_SOURCE_INVALID_UTF8",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )
                bad_zip = tmp_path / "bad_utf8.zip"
                with zipfile.ZipFile(bad_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("bad_utf8.py", b"\xff\xfe\xfa\n")
                    zf.writestr("vendor/", b"")
                self.assertIn(
                    "PYTHON_SOURCE_INVALID_UTF8",
                    {i.code for i in cli.validate_zip(bad_zip)},
                )
                bad_utf8.unlink()

                # 3. Excessive AST/delimiter nesting depth (>128) blocks validation and fails closed.
                deep_py = plugin_dir / "deep.py"
                deep_py.write_text("(" * 140 + "1" + ")" * 140 + "\n", encoding="utf-8")
                stdout_buf = io.StringIO()
                with contextlib.redirect_stdout(stdout_buf):
                    rc = cli.main(["validate", "--json", str(plugin_dir)])
                self.assertEqual(rc, 1)
                payload = json.loads(stdout_buf.getvalue())
                self.assertFalse(payload["valid"])
                self.assertIn("PYTHON_AST_DEPTH_EXCEEDED", {i["code"] for i in payload["issues"]})
                self.assertEqual(payload["astAudit"]["riskLevel"], "high")
                self.assertIn(
                    "dynamic_loading_or_reflection", payload["astAudit"]["undeclaredCapabilities"]
                )
                deep_py.unlink()

                # 4. First-party vs vendored file count & byte quotas via _audit_python_sources.
                manifest_default = json.loads(
                    (plugin_dir / "plugin.json").read_text(encoding="utf-8")
                )
                # 513 first-party .py files exceeds MAX_PYTHON_FILES (512).
                many_fp = {f"m{i}.py": b"x = 1\n" for i in range(cli._MAX_PYTHON_FILES + 1)}
                fp_issues, _ = cli._audit_python_sources(manifest_default, many_fp)
                self.assertIn("PYTHON_SOURCE_TOO_MANY_FILES", {i.code for i in fp_issues})

                # 520 vendored .py files is allowed (under 1024) and NOT counted against first-party 512.
                manifest_custom = dict(manifest_default)
                manifest_custom["python"] = {"requiresPython": ">=3.10", "vendorDir": "deps/py"}
                ok_vendored = {
                    "main.py": b"x = 1\n",
                    **{f"deps/py/v{i}.py": b"y = 2\n" for i in range(520)},
                }
                v_ok_issues, v_ok_report = cli._audit_python_sources(manifest_custom, ok_vendored)
                self.assertEqual([i for i in v_ok_issues if cli.is_blocking_issue(i)], [])
                self.assertEqual(v_ok_report["firstPartyFileCount"], 1)
                self.assertEqual(v_ok_report["vendoredFileCount"], 520)

                # 1025 vendored .py files exceeds MAX_VENDORED_PYTHON_FILES (1024).
                too_many_vendored = {
                    f"deps/py/v{i}.py": b"y = 2\n"
                    for i in range(cli._MAX_VENDORED_PYTHON_FILES + 1)
                }
                v_many_issues, _ = cli._audit_python_sources(manifest_custom, too_many_vendored)
                self.assertIn("PYTHON_VENDORED_TOO_MANY_FILES", {i.code for i in v_many_issues})

                # Total first-party bytes > 16 MiB exceeds MAX_TOTAL_PYTHON_BYTES.
                chunk = b"#" * (2 * 1024 * 1024)
                fp_big = {f"big{i}.py": chunk for i in range(9)}
                fp_big_issues, _ = cli._audit_python_sources(manifest_default, fp_big)
                self.assertIn("PYTHON_SOURCE_TOO_LARGE", {i.code for i in fp_big_issues})

                # Total vendored bytes > 32 MiB exceeds MAX_TOTAL_VENDORED_PYTHON_BYTES.
                v_big = {f"vendor/big{i}.py": chunk for i in range(17)}
                v_big_issues, _ = cli._audit_python_sources(manifest_default, v_big)
                self.assertIn("PYTHON_VENDORED_TOO_LARGE", {i.code for i in v_big_issues})
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_python_ast_capability_audit_strict_preflight_and_remediation(self) -> None:
        import contextlib

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_ast_cap_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "audit-plugin"
                cli.init_project(
                    plugin_dir,
                    plugin_id="com.example.audit-plugin",
                    name="Audit Plugin",
                    description="AST capability audit test plugin.",
                    module_path="main.py",
                    class_name="AuditPlugin",
                    author="Tester",
                    license_name="MIT",
                    requires_cubism=False,
                    ui="none",
                    requires_python=">=3.10",
                    vendor_dir="vendor",
                    turboism_api="[0.70.19,)",
                    category="workflow",
                )

                # Side-effect sentinel: static scanning MUST NEVER execute plugin code.
                sentinel = tmp_path / "must_not_exist.txt"
                (plugin_dir / "main.py").write_text(
                    (
                        "import subprocess as sp\n"
                        "import socket\n"
                        "import ctypes\n"
                        "from pathlib import Path\n"
                        "\n"
                        f'Path({str(sentinel)!r}).write_text("EXECUTED")\n'
                        "\n"
                        "class AuditPlugin:\n"
                        "    def enable(self):\n"
                        "        sp.run(['echo', 'hi'])\n"
                        "        socket.create_connection(('example.com', 443))\n"
                        "        ctypes.CDLL('libc.so.6')\n"
                        "        eval('1 + 1')\n"
                        "        return ''.__class__.__mro__[1].__subclasses__()\n"
                    ),
                    encoding="utf-8",
                )

                # Default validate reports warnings + structured astAudit and does not execute code.
                stdout_buf = io.StringIO()
                with contextlib.redirect_stdout(stdout_buf):
                    rc = cli.main(["validate", "--json", str(plugin_dir)])
                self.assertEqual(rc, 0)
                self.assertFalse(sentinel.exists(), "Static AST scanner must never execute plugin")
                payload = json.loads(stdout_buf.getvalue())
                self.assertTrue(payload["valid"])
                audit = payload["astAudit"]
                self.assertEqual(audit["status"], "python-ast")
                self.assertEqual(audit["riskLevel"], "high")
                self.assertEqual(
                    audit["undeclaredCapabilities"],
                    [
                        "dynamic_loading_or_reflection",
                        "filesystem_io",
                        "native_or_unsafe",
                        "network_io",
                        "process_execution",
                    ],
                )
                warn_messages = "\n".join(w["message"] for w in payload["warnings"])
                self.assertIn("turboism.process.run", warn_messages)
                self.assertIn("turboism.network.fetch", warn_messages)
                self.assertIn("turboism.host.unsafe", warn_messages)
                self.assertIn("turboism.file.write", warn_messages)
                self.assertIn("manual maintainer security review", warn_messages)

                # --strict-preflight turns undeclared capabilities into blocking errors on validate and package.
                strict_buf = io.StringIO()
                with contextlib.redirect_stdout(strict_buf):
                    strict_rc = cli.main(
                        ["validate", "--strict-preflight", "--json", str(plugin_dir)]
                    )
                self.assertEqual(strict_rc, 1)
                strict_payload = json.loads(strict_buf.getvalue())
                self.assertFalse(strict_payload["valid"])
                self.assertTrue(
                    any(
                        i["code"] == "PYTHON_AST_UNDECLARED_CAPABILITY"
                        for i in strict_payload["issues"]
                    )
                )
                with self.assertRaisesRegex(ValueError, "PYTHON_AST_UNDECLARED_CAPABILITY"):
                    cli.package_plugin(
                        plugin_dir,
                        output=tmp_path / "blocked.zip",
                        skip_vendor=True,
                        strict_preflight=True,
                    )

                # Declaring permissions for socket + benign getattr/CJK/magic methods passes --strict-preflight.
                (plugin_dir / "main.py").write_text(
                    (
                        "# import subprocess; eval('comment')\n"
                        "import socket\n"
                        "\n"
                        "class AuditPlugin:\n"
                        "    def __repr__(self) -> str:\n"
                        "        return 'AuditPlugin'\n"
                        "    def fetch(self, obj):\n"
                        "        计算 = getattr(obj, 'host', 'example.com')\n"
                        "        return socket.create_connection((计算, 443))\n"
                    ),
                    encoding="utf-8",
                )
                manifest_path = plugin_dir / "plugin.json"
                manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
                manifest["permissions"].append(
                    {
                        "id": "turboism.network.fetch",
                        "scope": "application",
                        "reason": "Connect to remote endpoint.",
                    }
                )
                manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

                ok_buf = io.StringIO()
                with contextlib.redirect_stdout(ok_buf):
                    ok_rc = cli.main(["validate", "--strict-preflight", "--json", str(plugin_dir)])
                self.assertEqual(ok_rc, 0)
                ok_payload = json.loads(ok_buf.getvalue())
                self.assertTrue(ok_payload["valid"])
                self.assertEqual(ok_payload["astAudit"]["riskLevel"], "medium")
                self.assertEqual(ok_payload["astAudit"]["undeclaredCapabilities"], [])

                # Pure Python environment without Node.js on PATH runs validate and package cleanly.
                no_node_env = {k: v for k, v in os.environ.items() if k != "PATH"}
                no_node_env["PATH"] = ""
                pkg_out = tmp_path / "pure-python.zip"
                proc_pkg = subprocess.run(
                    [
                        sys.executable,
                        str(cli_path),
                        "package",
                        str(plugin_dir),
                        "--skip-vendor",
                        "--strict-preflight",
                        "-o",
                        str(pkg_out),
                    ],
                    env=no_node_env,
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertEqual(proc_pkg.returncode, 0, proc_pkg.stderr)
                self.assertTrue(pkg_out.is_file())

                proc_val = subprocess.run(
                    [
                        sys.executable,
                        str(cli_path),
                        "validate",
                        "--strict-preflight",
                        "--json",
                        str(pkg_out),
                    ],
                    env=no_node_env,
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertEqual(proc_val.returncode, 0, proc_val.stderr)
                zip_payload = json.loads(proc_val.stdout)
                self.assertTrue(zip_payload["valid"])
                self.assertEqual(zip_payload["astAudit"]["riskLevel"], "medium")
                self.assertEqual(zip_payload["astAudit"]["undeclaredCapabilities"], [])
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_manifest_validation_parity_category_retired_id_and_sidecar_fallback(
        self,
    ) -> None:
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_parity_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "parity-plugin"
                plugin_dir.mkdir(parents=True)
                entry_source = "def init(ctx):\n    pass\n"
                (plugin_dir / "main.py").write_text(entry_source, encoding="utf-8")

                # 1. category schema matrix (v2 optional, v3-v5 required official category)
                category_cases: list[tuple[str, object]] = [
                    ("omitted", ...),
                    ("null", None),
                    ("blank", "   "),
                    ("non-string", 123),
                    ("unknown", "custom-category"),
                    ("valid", "workflow"),
                ]
                for schema_version in (2, 3, 4, 5):
                    for case_name, cat_val in category_cases:
                        manifest: dict[str, object] = {
                            "schemaVersion": schema_version,
                            "id": f"com.example.cat-v{schema_version}-{case_name}",
                            "name": f"Category Matrix V{schema_version} {case_name}",
                            "version": "1.0.0",
                            "language": "py",
                            "entry": "main.py",
                            "turboismApi": "[0.70.17,)",
                            "environment": {"requiresCubism": False},
                        }
                        if cat_val is not ...:
                            manifest["category"] = cat_val
                        (plugin_dir / "plugin.json").write_text(
                            json.dumps(manifest), encoding="utf-8"
                        )
                        issues = cli.validate_directory(plugin_dir)
                        label = f"v{schema_version}/{case_name}"
                        if schema_version == 2:
                            if case_name == "omitted":
                                self.assertEqual(issues, [], f"{label}: unexpected {issues}")
                            elif case_name == "null":
                                # v2 rejects unknown top-level 'category' key but does not require it.
                                self.assertNotIn(
                                    "PLUGIN_META_MISSING",
                                    {i.code for i in issues if i.path == "category"},
                                    f"{label}: {issues}",
                                )
                            elif case_name == "valid":
                                self.assertNotIn(
                                    "PLUGIN_META_BAD_CATEGORY",
                                    {i.code for i in issues},
                                    f"{label}: {issues}",
                                )
                            else:
                                self.assertIn(
                                    "PLUGIN_META_BAD_CATEGORY",
                                    {i.code for i in issues if i.path == "category"},
                                    f"{label}: {issues}",
                                )
                        else:
                            if case_name == "valid":
                                self.assertEqual(issues, [], f"{label}: unexpected {issues}")
                            else:
                                expected_code = (
                                    "PLUGIN_META_MISSING"
                                    if case_name in ("omitted", "null")
                                    else "PLUGIN_META_BAD_CATEGORY"
                                )
                                cat_issues = [i for i in issues if i.path == "category"]
                                self.assertIn(
                                    expected_code,
                                    {i.code for i in cat_issues},
                                    f"{label}: expected {expected_code}, got {issues}",
                                )

                # 2. Retired plugin IDs rejected with PLUGIN_RETIRED_ID (directory, zip, and facade monkeypatch)
                retired_ids = [
                    line.strip()
                    for line in (ROOT / "packaging" / "retired-plugins.txt")
                    .read_text(encoding="utf-8")
                    .splitlines()
                    if line.strip()
                ]
                self.assertTrue(retired_ids)
                for retired_id in retired_ids:
                    retired_manifest = {
                        "schemaVersion": 3,
                        "id": retired_id,
                        "name": "Retired Plugin",
                        "version": "1.0.0",
                        "language": "py",
                        "entry": "main.py",
                        "turboismApi": "[0.70.17,)",
                        "category": "workflow",
                        "environment": {"requiresCubism": False},
                    }
                    retired_json = json.dumps(retired_manifest)
                    (plugin_dir / "plugin.json").write_text(retired_json, encoding="utf-8")
                    dir_issues = cli.validate_directory(plugin_dir)
                    self.assertIn(
                        "PLUGIN_RETIRED_ID",
                        {i.code for i in dir_issues if i.path == "id"},
                        f"{retired_id}: expected PLUGIN_RETIRED_ID in dir, got {dir_issues}",
                    )
                    retired_zip = tmp_path / f"{retired_id}.zip"
                    with zipfile.ZipFile(retired_zip, "w") as zf:
                        zf.writestr("plugin.json", retired_json)
                        zf.writestr("main.py", entry_source)
                    zip_issues = cli.validate_zip(retired_zip)
                    self.assertIn(
                        "PLUGIN_RETIRED_ID",
                        {i.code for i in zip_issues if i.path == "id"},
                        f"{retired_id}: expected PLUGIN_RETIRED_ID in zip, got {zip_issues}",
                    )

                orig_retired = cli.RETIRED_PLUGIN_IDS
                try:
                    cli.RETIRED_PLUGIN_IDS = frozenset({"com.example.synthetic-retired"})
                    patched_manifest = {
                        "schemaVersion": 3,
                        "id": "com.example.synthetic-retired",
                        "name": "Synthetic Retired",
                        "version": "1.0.0",
                        "language": "py",
                        "entry": "main.py",
                        "turboismApi": "[0.70.17,)",
                        "category": "workflow",
                        "environment": {"requiresCubism": False},
                    }
                    (plugin_dir / "plugin.json").write_text(
                        json.dumps(patched_manifest), encoding="utf-8"
                    )
                    patched_issues = cli.validate_directory(plugin_dir)
                    self.assertIn(
                        "PLUGIN_RETIRED_ID",
                        {i.code for i in patched_issues if i.path == "id"},
                        f"Expected monkeypatched RETIRED_PLUGIN_IDS to trigger, got {patched_issues}",
                    )
                finally:
                    cli.RETIRED_PLUGIN_IDS = orig_retired

                # 3. requiresCubism sidecar fallback semantics (directory and zip, no cubism-versions.json)
                sidecar_cases: list[tuple[str, int, object, bool]] = [
                    ("v2-env-omitted", 2, ..., True),
                    ("v2-env-null", 2, None, True),
                    ("v2-env-empty-dict", 2, {}, True),
                    ("v2-env-null-req", 2, {"requiresCubism": None}, True),
                    ("v2-env-false", 2, {"requiresCubism": False}, False),
                    ("v3-env-omitted", 3, ..., True),
                    ("v3-env-null", 3, None, True),
                    ("v3-env-non-dict", 3, "none", True),
                    ("v3-env-empty-dict", 3, {}, False),
                    ("v3-env-str-req", 3, {"requiresCubism": "true"}, False),
                    ("v4-env-empty-dict", 4, {}, False),
                    ("v5-env-empty-dict", 5, {}, False),
                    ("v3-env-false", 3, {"requiresCubism": False}, False),
                ]
                for case_label, schema_version, env_val, expect_sidecar_missing in sidecar_cases:
                    sidecar_manifest: dict[str, object] = {
                        "schemaVersion": schema_version,
                        "id": f"com.example.{case_label}",
                        "name": f"Sidecar Fallback {case_label}",
                        "version": "1.0.0",
                        "language": "py",
                        "entry": "main.py",
                        "turboismApi": "[0.70.17,)",
                    }
                    if schema_version >= 3:
                        sidecar_manifest["category"] = "workflow"
                    if env_val is not ...:
                        sidecar_manifest["environment"] = env_val
                    manifest_json = json.dumps(sidecar_manifest)
                    (plugin_dir / "plugin.json").write_text(manifest_json, encoding="utf-8")

                    dir_codes = {i.code for i in cli.validate_directory(plugin_dir)}
                    case_zip = tmp_path / f"{case_label}.zip"
                    with zipfile.ZipFile(case_zip, "w") as zf:
                        zf.writestr("plugin.json", manifest_json)
                        zf.writestr("main.py", entry_source)
                    zip_codes = {i.code for i in cli.validate_zip(case_zip)}

                    for surface, codes in (("dir", dir_codes), ("zip", zip_codes)):
                        if expect_sidecar_missing:
                            self.assertIn(
                                "CUBISM_SIDECAR_MISSING",
                                codes,
                                f"{case_label} ({surface}): expected CUBISM_SIDECAR_MISSING, got {codes}",
                            )
                        else:
                            self.assertNotIn(
                                "CUBISM_SIDECAR_MISSING",
                                codes,
                                f"{case_label} ({surface}): unexpected CUBISM_SIDECAR_MISSING in {codes}",
                            )
        finally:
            sys.modules.pop(spec.name, None)
