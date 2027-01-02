"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import importlib
import importlib.util
import io
import json
import sys
import tempfile
from pathlib import Path
from unittest import mock

from generate_python_sdk_tests.common import (
    ROOT,
    gen,
)
from generate_python_sdk_tests.plugin_cli_base import _PluginCliAndWheelBase


class PluginCliAndWheelPart4Test(_PluginCliAndWheelBase):
    def test_plugin_cli_python_ast_security_parity_bypass_and_hardening(self) -> None:
        import ast
        import contextlib
        import copy
        import time

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_ast_hardening_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)

            # 1. Path.open("w") and aliased Path instance .open("w") must require turboism.file.write.
            read_only_perms = frozenset({"turboism.file.read"})
            read_write_perms = frozenset({"turboism.file.read", "turboism.file.write"})

            for snippet in (
                'from pathlib import Path\nPath("a").open("w")\n',
                'from pathlib import Path\np = Path("a")\np.open("w")\n',
                'import pathlib\np = pathlib.Path("a") / "sub"\np.open(mode="a")\n',
                'from pathlib import Path\nPath("a").open("r")\nPath("b").open("w")\n',
            ):
                findings, depth_err, syntax_err, timeout_err = cli._scan_python_source_ast(
                    snippet, "main.py", read_only_perms
                )
                self.assertIsNone(depth_err)
                self.assertIsNone(syntax_err)
                self.assertIsNone(timeout_err)
                open_findings = [f for f in findings if f["symbol"] == "pathlib.Path.open"]
                self.assertTrue(open_findings, f"Expected pathlib.Path.open finding for: {snippet}")
                self.assertIn("turboism.file.write", open_findings[0]["requiredPermissions"])
                self.assertFalse(open_findings[0]["declaredPermissionMatched"])

            # Unknown mode on Path.open requires both read and write.
            unknown_findings, _, _, _ = cli._scan_python_source_ast(
                'from pathlib import Path\ndef f(m):\n    Path("a").open(m)\n',
                "main.py",
                read_only_perms,
            )
            unknown_open = [f for f in unknown_findings if f["symbol"] == "pathlib.Path.open"]
            self.assertEqual(len(unknown_open), 1)
            self.assertEqual(
                set(unknown_open[0]["requiredPermissions"]),
                {"turboism.file.read", "turboism.file.write"},
            )
            self.assertFalse(unknown_open[0]["declaredPermissionMatched"])

            # Explicit read-only Path.open("r") is satisfied by turboism.file.read alone.
            ro_findings, _, _, _ = cli._scan_python_source_ast(
                'from pathlib import Path\np = Path("a")\np.open("r")\n',
                "main.py",
                read_only_perms,
            )
            ro_open = [f for f in ro_findings if f["symbol"] == "pathlib.Path.open"]
            self.assertEqual(len(ro_open), 1)
            self.assertEqual(ro_open[0]["requiredPermissions"], ["turboism.file.read"])
            self.assertTrue(ro_open[0]["declaredPermissionMatched"])

            # 2. Namespace reflection (vars/globals/locals, aliases, builtins.*), __dict__, and
            #    dunder reflection must be flagged without false-positiving on dir/type/object.
            for bypass, expected_symbol in (
                ('globals()["__builtins__"]["eval"]("1")\n', "globals"),
                ("locals()\n", "locals"),
                ("vars()\n", "vars"),
                ('import os\nvars(os)["system"]\n', "vars"),
                ('g = globals\ng()["__builtins__"]\n', "globals"),
                ("l = locals\nl()\n", "locals"),
                ('import os\nv = vars\nv(os)["system"]\n', "vars"),
                ("import builtins\nbuiltins.globals()\n", "builtins.globals"),
                ("import builtins\nbuiltins.locals()\n", "builtins.locals"),
                ('import builtins, os\nbuiltins.vars(os)["system"]\n', "builtins.vars"),
                ('import os\nos.__dict__["system"]\n', ".__dict__"),
                ("object.__subclasses__()\n", ".__subclasses__"),
            ):
                b_findings, _, _, _ = cli._scan_python_source_ast(bypass, "main.py", frozenset())
                self.assertTrue(
                    any(
                        f["category"] == "dynamic_loading_or_reflection"
                        and expected_symbol in f["symbol"]
                        and "turboism.host.unsafe" in f["requiredPermissions"]
                        for f in b_findings
                    ),
                    f"Expected dynamic_loading_or_reflection finding ({expected_symbol}) for bypass: {bypass!r}, got {b_findings}",
                )

            # Benign Python idioms (dir, type, object) must not false-positive.
            benign_source = (
                "class Widget(object):\n"
                "    def __init__(self, value):\n"
                "        self.value = value\n"
                "def inspect_widget(x):\n"
                "    if type(x) is int:\n"
                "        return x + 1\n"
                '    values = {"key": "value"}\n'
                '    return len(dir(x)) + len(values["key"])\n'
            )
            benign_findings, benign_depth, benign_syntax, benign_timeout = (
                cli._scan_python_source_ast(benign_source, "main.py", frozenset())
            )
            self.assertIsNone(benign_depth)
            self.assertIsNone(benign_syntax)
            self.assertIsNone(benign_timeout)
            self.assertEqual(
                benign_findings,
                [],
                f"Expected zero findings for benign dir/type/object usage, got {benign_findings}",
            )

            # 2b. Unified rule-driven unknown-receiver fallback (all 9 bypasses + attribute/mode variants)
            #     and bare vars dynamic identifier detection.
            indirect_bypass_cases = (
                (
                    'import asyncio\nfor m in [asyncio]:\n    m.create_subprocess_shell("id")\n',
                    "process_execution",
                    "*.create_subprocess_shell",
                    {"turboism.process.run"},
                ),
                (
                    'import asyncio\nfor m in [asyncio]:\n    m.create_subprocess_exec("id")\n',
                    "process_execution",
                    "*.create_subprocess_exec",
                    {"turboism.process.run"},
                ),
                (
                    'import asyncio\nfor m in [asyncio]:\n    m.open_connection("example.com", 443)\n',
                    "network_io",
                    "*.open_connection",
                    {"turboism.network.fetch"},
                ),
                (
                    'import asyncio\nfor m in [asyncio]:\n    m.start_server(None, "127.0.0.1", 8080)\n',
                    "network_io",
                    "*.start_server",
                    {"turboism.network.fetch"},
                ),
                (
                    'import asyncio\nfor m in [asyncio]:\n    m.create_connection(None, "example.com", 80)\n',
                    "network_io",
                    "*.create_connection",
                    {"turboism.network.fetch"},
                ),
                (
                    'import sys\nfor m in [sys]:\n    m.modules["os"].system("id")\n',
                    "dynamic_loading_or_reflection",
                    "*.modules",
                    {"turboism.host.unsafe"},
                ),
                (
                    "import sys\nfor m in [sys]:\n    x = m.modules\n",
                    "dynamic_loading_or_reflection",
                    "*.modules",
                    {"turboism.host.unsafe"},
                ),
                (
                    'import sys\nfor m in [sys]:\n    x = m.modules["os"]\n',
                    "dynamic_loading_or_reflection",
                    "*.modules",
                    {"turboism.host.unsafe"},
                ),
                (
                    'import io\nfor m in [io]:\n    m.open("x", "w")\n',
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.write"},
                ),
                (
                    'import _io\nfor m in [_io]:\n    m.open("x", "r")\n',
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.read"},
                ),
                (
                    "import io\nfor m in [io]:\n    fn = m.open\n",
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.read", "turboism.file.write"},
                ),
                (
                    'import shutil\nfor m in [shutil]:\n    m.rmtree("/tmp/x")\n',
                    "filesystem_io",
                    "*.rmtree",
                    {"turboism.file.write"},
                ),
                (
                    'import shutil\nfor m in [shutil]:\n    fn = m.rmtree\n    fn("/tmp/x")\n',
                    "filesystem_io",
                    "*.rmtree",
                    {"turboism.file.write"},
                ),
                (
                    "import tempfile\nfor m in [tempfile]:\n    m.NamedTemporaryFile()\n",
                    "filesystem_io",
                    "*.NamedTemporaryFile",
                    {"turboism.file.write"},
                ),
                (
                    'import operator\nfor m in [operator]:\n    m.attrgetter("system")\n',
                    "dynamic_loading_or_reflection",
                    "*.attrgetter",
                    {"turboism.host.unsafe"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path("a")]:\n    p.open("w")\n',
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.write"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path("a")]:\n    p.open("r")\n',
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.read"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path("a")]:\n    fn = p.open\n',
                    "filesystem_io",
                    "*.open",
                    {"turboism.file.read", "turboism.file.write"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path(".")]:\n    p.iterdir()\n',
                    "filesystem_io",
                    "*.iterdir",
                    {"turboism.file.read"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path(".")]:\n    p.glob("*")\n',
                    "filesystem_io",
                    "*.glob",
                    {"turboism.file.read"},
                ),
                (
                    'from pathlib import Path\nfor p in [Path(".")]:\n    p.rglob("*")\n',
                    "filesystem_io",
                    "*.rglob",
                    {"turboism.file.read"},
                ),
                (
                    "[vars][0]()\n",
                    "dynamic_loading_or_reflection",
                    "token vars",
                    {"turboism.host.unsafe"},
                ),
                (
                    "(vars,)[0]()\n",
                    "dynamic_loading_or_reflection",
                    "token vars",
                    {"turboism.host.unsafe"},
                ),
                (
                    'd = {"f": vars}\n',
                    "dynamic_loading_or_reflection",
                    "token vars",
                    {"turboism.host.unsafe"},
                ),
            )
            for bypass_src, expected_cat, expected_sym, expected_perms in indirect_bypass_cases:
                ind_findings, ind_depth, ind_syntax, ind_timeout = cli._scan_python_source_ast(
                    bypass_src, "main.py", frozenset()
                )
                self.assertIsNone(ind_depth)
                self.assertIsNone(ind_syntax)
                self.assertIsNone(ind_timeout)
                matched = [
                    f
                    for f in ind_findings
                    if f["category"] == expected_cat and f["symbol"] == expected_sym
                ]
                self.assertTrue(
                    matched,
                    f"Expected ({expected_cat}, {expected_sym}) for {bypass_src!r}, got {ind_findings}",
                )
                self.assertEqual(
                    set(matched[0]["requiredPermissions"]),
                    expected_perms,
                    f"Unexpected permissions for {bypass_src!r}: {matched[0]}",
                )
                self.assertFalse(matched[0]["declaredPermissionMatched"])

                declared_findings, _, _, _ = cli._scan_python_source_ast(
                    bypass_src, "main.py", frozenset(expected_perms)
                )
                self.assertTrue(
                    all(f["declaredPermissionMatched"] for f in declared_findings),
                    f"Expected {expected_perms} to satisfy {bypass_src!r}, got {declared_findings}",
                )

            # Without importing io/pathlib/sys/shutil/os, common attribute/method names must not false-positive.
            benign_methods_source = (
                "def on_enable(obj):\n"
                "    a = obj.open()\n"
                "    b = obj.copy()\n"
                "    c = obj.modules\n"
                '    d = "hello".replace("h", "j")\n'
                "    return (a, b, c, d)\n"
            )
            benign_method_findings, _, _, _ = cli._scan_python_source_ast(
                benign_methods_source, "main.py", frozenset()
            )
            self.assertEqual(
                benign_method_findings,
                [],
                f"Expected zero findings without sensitive module imports, got {benign_method_findings}",
            )

            # Non-UTF-8 PEP 263 encoding declarations must fail closed even if host.unsafe is declared.
            host_unsafe_perms = frozenset({"turboism.host.unsafe"})
            for bad_src, expected_enc in (
                ("# coding: unicode_escape\n\\x69mport \\x73ubprocess\n", "unicode_escape"),
                (
                    "#!/usr/bin/env python3\n# -*- coding: unicode_escape -*-\nx = 1\n",
                    "unicode_escape",
                ),
                ("\ufeff# coding=raw_unicode_escape\nx = 1\n", "raw_unicode_escape"),
                ("# -*- coding: latin-1 -*-\ndef on_enable(ctx):\n    return 1\n", "latin-1"),
            ):
                pep_findings, _, _, _ = cli._scan_python_source_ast(
                    bad_src, "main.py", host_unsafe_perms
                )
                pep_matches = [
                    f
                    for f in pep_findings
                    if f["category"] == "dynamic_loading_or_reflection"
                    and f["symbol"] == f"pep263-encoding ({expected_enc})"
                ]
                self.assertEqual(
                    len(pep_matches),
                    1,
                    f"Expected pep263-encoding ({expected_enc}) finding for {bad_src!r}, got {pep_findings}",
                )
                self.assertFalse(
                    pep_matches[0]["declaredPermissionMatched"],
                    "Non-UTF-8 PEP 263 finding must fail closed even with turboism.host.unsafe",
                )
                finalized_pep = cli._finalize_capability_findings(pep_findings)
                self.assertEqual(finalized_pep["riskLevel"], "high")
                self.assertIn(
                    "dynamic_loading_or_reflection", finalized_pep["undeclaredCapabilities"]
                )

            # Allowed UTF-8 PEP 263 variants must yield zero findings.
            for ok_src in (
                "# coding: utf-8\ndef on_enable(ctx):\n    return 'ok'\n",
                "# -*- coding: UTF-8 -*-\ndef on_enable(ctx):\n    return 'ok'\n",
                "#!/usr/bin/env python3\n# vim: set fileencoding=utf_8 :\ndef on_enable(ctx):\n    return 'ok'\n",
                "\ufeff# coding=utf-8-sig\ndef on_enable(ctx):\n    return 'ok'\n",
                "# coding: utf8\ndef on_enable(ctx):\n    return 'ok'\n",
            ):
                ok_findings, _, _, _ = cli._scan_python_source_ast(ok_src, "main.py", frozenset())
                self.assertEqual(
                    ok_findings,
                    [],
                    f"Expected zero findings for allowed UTF-8 PEP 263 source {ok_src!r}, got {ok_findings}",
                )

            # Bare reference to open (callback/alias) requires read+write.
            bare_open_findings, _, _, _ = cli._scan_python_source_ast(
                'fn = open\nfn("x", "w")\n', "main.py", read_only_perms
            )
            self.assertTrue(
                any(
                    f["category"] == "filesystem_io"
                    and "turboism.file.write" in f["requiredPermissions"]
                    and not f["declaredPermissionMatched"]
                    for f in bare_open_findings
                ),
                f"Expected file.write finding for bare open alias, got {bare_open_findings}",
            )

            # Parity corpus matching turboism-plugin-directory: all 7 expression-wrapping and
            # chained pathlib.Path.open bypasses must yield consistent filesystem_io permissions.
            for bypass_src, expected_symbol, expected_perms in (
                ('(open)("x", "w")\n', "open", {"turboism.file.write"}),
                ('(open)("x", "r")\n', "open", {"turboism.file.read"}),
                ('(f := open)("x", "w")\n', "open", {"turboism.file.read", "turboism.file.write"}),
                ('[open][0]("x", "w")\n', "open", {"turboism.file.read", "turboism.file.write"}),
                (
                    'from pathlib import Path\n(Path("a") / "b").open("w")\n',
                    "pathlib.Path.open",
                    {"turboism.file.write"},
                ),
                (
                    'from pathlib import Path\n(p := Path("a")).open("w")\n',
                    "pathlib.Path.open",
                    {"turboism.file.write"},
                ),
                (
                    'from pathlib import Path\nPath("a").parent.open("w")\n',
                    "pathlib.Path.open",
                    {"turboism.file.write"},
                ),
                (
                    'from pathlib import Path\nPath("a").resolve().open("w")\n',
                    "pathlib.Path.open",
                    {"turboism.file.write"},
                ),
            ):
                p_findings, p_depth, p_syntax, p_timeout = cli._scan_python_source_ast(
                    bypass_src, "main.py", frozenset()
                )
                self.assertIsNone(p_depth)
                self.assertIsNone(p_syntax)
                self.assertIsNone(p_timeout)
                matching = [
                    f
                    for f in p_findings
                    if f["category"] == "filesystem_io" and f["symbol"] == expected_symbol
                ]
                self.assertEqual(
                    len(matching),
                    1,
                    f"Expected single {expected_symbol} finding for {bypass_src!r}, got {p_findings}",
                )
                self.assertEqual(
                    set(matching[0]["requiredPermissions"]),
                    expected_perms,
                    f"Unexpected required permissions for {bypass_src!r}: {matching[0]}",
                )

            # 3. os.startfile detection (direct, from-import, wildcard, alias) and parity against _runtime.py audit event maps.
            for startfile_src in (
                'import os\nos.startfile("calc.exe")\n',
                'from os import startfile\nstartfile("calc.exe")\n',
                'from os import *\nstartfile("calc.exe")\n',
                'import os as o\nfn = o.startfile\nfn("calc.exe")\n',
            ):
                startfile_findings, _, _, _ = cli._scan_python_source_ast(
                    startfile_src, "main.py", frozenset()
                )
                self.assertTrue(
                    any(
                        f["category"] == "process_execution"
                        and f["symbol"] == "os.startfile"
                        and f["requiredPermissions"] == ["turboism.process.run"]
                        for f in startfile_findings
                    ),
                    f"Expected os.startfile finding for {startfile_src!r}, got {startfile_findings}",
                )

            # 4. Event-driven upstream AST rules sync workflow contract.
            sync_wf = ROOT / ".github" / "workflows" / "notify-python-ast-rules-sync.yml"
            self.assertTrue(sync_wf.is_file(), "Missing notify-python-ast-rules-sync.yml")
            sync_wf_text = sync_wf.read_text(encoding="utf-8")
            self.assertIn("scripts/python_sdk_template/python-ast-rules.json", sync_wf_text)
            self.assertIn("workflow_dispatch:", sync_wf_text)
            self.assertNotIn("schedule:", sync_wf_text)
            self.assertRegex(sync_wf_text, r"(?m)^permissions:\n  contents: read\n\n")
            self.assertIn(
                "uses: ./.github/workflows/reusable-cross-repo-dispatch.yml", sync_wf_text
            )
            self.assertIn("event_type: upstream-python-ast-rules-updated", sync_wf_text)
            self.assertIn("secrets: inherit", sync_wf_text)
            self.assertNotIn("PLUGIN_DIRECTORY_DISPATCH_TOKEN", sync_wf_text)

            reusable_wf = ROOT / ".github" / "workflows" / "reusable-cross-repo-dispatch.yml"
            self.assertTrue(reusable_wf.is_file(), "Missing reusable-cross-repo-dispatch.yml")
            reusable_wf_text = reusable_wf.read_text(encoding="utf-8")
            self.assertRegex(reusable_wf_text, r"actions/create-github-app-token@[0-9a-f]{40}\b")
            self.assertIn("PERMISSION_SYNC_APP_ID", reusable_wf_text)
            self.assertIn("PERMISSION_SYNC_APP_PRIVATE_KEY", reusable_wf_text)
            self.assertIn("GH_TOKEN: ${{ steps.app_token.outputs.token }}", reusable_wf_text)
            self.assertNotIn("PLUGIN_DIRECTORY_DISPATCH_TOKEN", reusable_wf_text)

            runtime_sets: dict[str, set[str]] = {}
            for runtime_file in sorted(
                (ROOT / "scripts" / "python_sdk_template").glob("_runtime*.py")
            ):
                runtime_tree = ast.parse(
                    runtime_file.read_text(encoding="utf-8"), filename=runtime_file.name
                )
                for node in runtime_tree.body:
                    target_name: str | None = None
                    value_node: ast.AST | None = None
                    if (
                        isinstance(node, ast.Assign)
                        and len(node.targets) == 1
                        and isinstance(node.targets[0], ast.Name)
                    ):
                        target_name = node.targets[0].id
                        value_node = node.value
                    elif isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
                        target_name = node.target.id
                        value_node = node.value
                    if (
                        target_name in ("_SUBPROCESS_AUDIT_EVENTS", "_NETWORK_AUDIT_EVENTS")
                        and isinstance(value_node, ast.Call)
                        and value_node.args
                    ):
                        runtime_sets[target_name] = set(ast.literal_eval(value_node.args[0]))
                    elif target_name == "_FS_MUTATION_EVENT_SPEC" and isinstance(
                        value_node, ast.Dict
                    ):
                        runtime_sets[target_name] = {
                            ast.literal_eval(k) for k in value_node.keys if k is not None
                        }

            self.assertIn("_SUBPROCESS_AUDIT_EVENTS", runtime_sets)
            self.assertIn("_NETWORK_AUDIT_EVENTS", runtime_sets)
            self.assertIn("_FS_MUTATION_EVENT_SPEC", runtime_sets)

            rules = cli._PYTHON_AST_RULES["rules"]
            os_proc_attrs = set(rules["osProcessAttrs"])
            proc_mods = set(rules["processModules"])
            net_mods = set(rules["networkModules"])
            os_write_attrs = set(rules["osWriteAttrs"])
            shutil_write_attrs = set(rules["shutilWriteAttrs"])

            for evt in runtime_sets["_SUBPROCESS_AUDIT_EVENTS"]:
                mod, attr = evt.split(".", 1)
                if mod == "os":
                    self.assertTrue(
                        attr in os_proc_attrs or any(a.startswith(attr) for a in os_proc_attrs),
                        f"Runtime subprocess audit event {evt!r} missing from osProcessAttrs",
                    )
                else:
                    self.assertIn(
                        mod,
                        proc_mods,
                        f"Runtime subprocess audit event {evt!r} missing from processModules",
                    )

            for evt in runtime_sets["_NETWORK_AUDIT_EVENTS"]:
                parts = evt.split(".")
                self.assertTrue(
                    any(
                        ".".join(parts[:i]).lower() in {m.lower() for m in net_mods}
                        for i in range(1, len(parts) + 1)
                    ),
                    f"Runtime network audit event {evt!r} missing from networkModules",
                )

            for evt in runtime_sets["_FS_MUTATION_EVENT_SPEC"]:
                mod, attr = evt.split(".", 1)
                if mod == "os":
                    self.assertIn(
                        attr,
                        os_write_attrs,
                        f"Runtime FS mutation event {evt!r} missing from osWriteAttrs",
                    )
                elif mod == "shutil":
                    self.assertIn(
                        attr,
                        shutil_write_attrs,
                        f"Runtime FS mutation event {evt!r} missing from shutilWriteAttrs",
                    )

            # 4. Deeply nested lambda (~200 KB) must not escape with MemoryError in validate or package.
            # Give the AST scanner a generous wall-clock budget here so heavy parallel CI load cannot
            # preempt the parser stack-overflow check with PYTHON_AST_TIMEOUT before MemoryError fires.
            deep_lambda_src = "x = " + ("lambda: " * 25000) + "0\n"
            with (
                mock.patch.object(cli, "_AST_SCAN_FILE_TIMEOUT_SECONDS", 60.0),
                mock.patch.object(cli, "_AST_SCAN_TOTAL_TIMEOUT_SECONDS", 120.0),
                tempfile.TemporaryDirectory() as tmp,
            ):
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "deep-lambda-plugin"
                cli.init_project(
                    plugin_dir,
                    plugin_id="com.example.deep-lambda",
                    name="Deep Lambda Plugin",
                    description="Deep lambda parser stack overflow test.",
                    module_path="main.py",
                    class_name="DeepLambdaPlugin",
                    author="Tester",
                    license_name="MIT",
                    requires_cubism=False,
                    ui="none",
                    requires_python=">=3.10",
                    vendor_dir="vendor",
                    turboism_api="[0.70.19,)",
                    category="workflow",
                )
                (plugin_dir / "helper.py").write_text(deep_lambda_src, encoding="utf-8")

                val_buf = io.StringIO()
                with contextlib.redirect_stdout(val_buf):
                    val_rc = cli.main(["validate", "--json", str(plugin_dir)])
                self.assertEqual(val_rc, 1)
                val_payload = json.loads(val_buf.getvalue())
                self.assertFalse(val_payload["valid"])
                self.assertTrue(
                    any(i["code"] == "PYTHON_AST_DEPTH_EXCEEDED" for i in val_payload["issues"]),
                    val_payload["issues"],
                )
                with self.assertRaisesRegex(ValueError, "PYTHON_AST_DEPTH_EXCEEDED"):
                    cli.package_plugin(
                        plugin_dir,
                        output=tmp_path / "deep.zip",
                        skip_vendor=True,
                    )

                # Also verify entry file itself with deep lambda does not escape with MemoryError.
                (plugin_dir / "helper.py").unlink()
                (plugin_dir / "main.py").write_text(deep_lambda_src, encoding="utf-8")
                entry_issues = cli.validate_directory(plugin_dir)
                self.assertTrue(
                    any(i.code == "PYTHON_AST_DEPTH_EXCEEDED" for i in entry_issues),
                    entry_issues,
                )

            # 5. AST scan timeout fails closed with PYTHON_AST_TIMEOUT.
            timeout_issues, timeout_report = cli._audit_python_sources(
                {"permissions": []},
                {"main.py": b"x = 1\n"},
                max_scan_seconds=-1.0,
            )
            self.assertTrue(
                any(
                    i.code == "PYTHON_AST_TIMEOUT" and i.severity == "error" for i in timeout_issues
                ),
                timeout_issues,
            )
            self.assertEqual(timeout_report["riskLevel"], "high")
            self.assertIn("dynamic_loading_or_reflection", timeout_report["undeclaredCapabilities"])

            _, _, _, per_file_timeout = cli._scan_python_source_ast(
                "x = 1\n", "main.py", read_write_perms, deadline=time.monotonic() - 1.0
            )
            self.assertIsNotNone(per_file_timeout)

            # 6. Nested key/type validation rejects missing nested keys and bad types with ValueError (never KeyError).
            valid_doc = copy.deepcopy(cli._PYTHON_AST_RULES)
            bad_mutations: list[tuple[str, object]] = []

            doc_missing_cat = copy.deepcopy(valid_doc)
            del doc_missing_cat["capabilities"]["categories"]["processExecution"]
            bad_mutations.append(
                ("missing capabilities.categories.processExecution", doc_missing_cat)
            )

            doc_missing_perm = copy.deepcopy(valid_doc)
            del doc_missing_perm["capabilities"]["permissions"]["fileWrite"]
            bad_mutations.append(("missing capabilities.permissions.fileWrite", doc_missing_perm))

            doc_missing_risk = copy.deepcopy(valid_doc)
            del doc_missing_risk["capabilities"]["riskLevels"]["high"]
            bad_mutations.append(("missing capabilities.riskLevels.high", doc_missing_risk))

            doc_bool_quota = copy.deepcopy(valid_doc)
            doc_bool_quota["quotas"]["maxAstDepth"] = True
            bad_mutations.append(("bool quotas.maxAstDepth", doc_bool_quota))

            doc_bad_rule_list = copy.deepcopy(valid_doc)
            doc_bad_rule_list["rules"]["osProcessAttrs"] = "system"
            bad_mutations.append(("non-list rules.osProcessAttrs", doc_bad_rule_list))

            doc_bad_rec_perms = copy.deepcopy(valid_doc)
            doc_bad_rec_perms["capabilities"]["recommendedPermissionsByCategory"] = {
                "process_execution": 123
            }
            bad_mutations.append(("invalid recommendedPermissionsByCategory", doc_bad_rec_perms))

            for label, bad_doc in bad_mutations:
                with self.assertRaises(
                    ValueError, msg=f"plugin_cli validator failed to reject {label}"
                ):
                    cli._validate_python_ast_rules_doc(bad_doc, label)
                with self.assertRaises(
                    ValueError, msg=f"generator validator failed to reject {label}"
                ):
                    gen._validate_python_ast_rules_document(bad_doc, Path(label))
        finally:
            sys.modules.pop(spec.name, None)
