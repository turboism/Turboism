"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import json
import sys
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    ROOT,
)
from generate_python_sdk_tests.plugin_cli_base import _PluginCliAndWheelBase


class PluginCliAndWheelPart5Test(_PluginCliAndWheelBase):
    def test_plugin_cli_ast_audit_expanded_rules_aliases_and_os_fallbacks(self) -> None:
        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_ast_expanded_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)

            # 1. Newly covered stdlib modules across dynamic, process, filesystem, and network.
            module_cases: list[tuple[str, str, str, list[str]]] = [
                (
                    "timeit",
                    'import timeit\ndef on_enable(ctx):\n    return timeit.timeit("1 + 1", number=1)\n',
                    "dynamic_loading_or_reflection",
                    ["turboism.host.unsafe"],
                ),
                (
                    "cProfile/code/pdb/linecache",
                    "import cProfile, profile, code, codeop, pdb, bdb, doctest, trace, linecache\n",
                    "dynamic_loading_or_reflection",
                    ["turboism.host.unsafe"],
                ),
                (
                    "multiprocessing/concurrent.futures/_winapi",
                    "import multiprocessing, concurrent.futures, _winapi\n",
                    "process_execution",
                    ["turboism.process.run"],
                ),
                (
                    "codecs/zipfile/tarfile/sqlite3",
                    "import codecs, fileinput, tarfile, zipfile, gzip, bz2, lzma, shelve, dbm, sqlite3\n",
                    "filesystem_io",
                    ["turboism.file.read", "turboism.file.write"],
                ),
                (
                    "socketserver/urllib/asyncio network",
                    (
                        "import socketserver, urllib, asyncio\n"
                        "async def on_enable(ctx):\n"
                        "    await asyncio.start_server(None, '127.0.0.1', 0)\n"
                        "    await asyncio.open_connection('127.0.0.1', 80)\n"
                        "    return asyncio.create_connection\n"
                    ),
                    "network_io",
                    ["turboism.network.fetch"],
                ),
            ]
            for label, source, category, perms in module_cases:
                issues, report = cli._audit_python_sources(
                    {"permissions": []},
                    {"main.py": source.encode("utf-8")},
                    strict_preflight=True,
                )
                self.assertTrue(issues, f"Expected issues for {label}")
                self.assertIn(category, report["undeclaredCapabilities"], label)
                ok_issues, ok_report = cli._audit_python_sources(
                    {"permissions": perms},
                    {"main.py": source.encode("utf-8")},
                    strict_preflight=True,
                )
                self.assertEqual(ok_issues, [], f"Expected {perms} to satisfy {label}")
                self.assertEqual(ok_report["undeclaredCapabilities"], [], label)

            # 2. Tuple/list unpacking, starred unpacking, annotated assignment, walrus, and os fallbacks.
            alias_cases: list[tuple[str, str, str, str]] = [
                (
                    "annotated assignment",
                    'import os\ndef on_enable(ctx):\n    ref_ann: object = os\n    ref_ann.remove("inert-marker-ann.txt")\n',
                    "os.remove",
                    "turboism.file.write",
                ),
                (
                    "tuple unpacking",
                    'import os\ndef on_enable(ctx):\n    ref_tup, _ = os, 1\n    ref_tup.listdir(".")\n',
                    "os.listdir",
                    "turboism.file.read",
                ),
                (
                    "nested list/tuple unpacking",
                    'import os\ndef on_enable(ctx):\n    [_, (ref_nested, _)] = [0, (os, 1)]\n    ref_nested.unlink("inert.txt")\n',
                    "os.unlink",
                    "turboism.file.write",
                ),
                (
                    "starred unpacking",
                    'import os\ndef on_enable(ctx):\n    first, *rest = 1, os, 2\n    rest.listdir(".")\n',
                    "os.listdir",
                    "turboism.file.read",
                ),
                (
                    "walrus operator",
                    'import os\ndef on_enable(ctx):\n    if (ref_wal := os):\n        ref_wal.remove("inert-marker-wal.txt")\n',
                    "os.remove",
                    "turboism.file.write",
                ),
                (
                    "unknown receiver os write fallback",
                    'import os\ndef on_enable(ctx, get_ref):\n    ref = get_ref()\n    ref.remove("inert.txt")\n',
                    "*.remove",
                    "turboism.file.write",
                ),
                (
                    "unknown receiver os read fallback",
                    'import os\ndef on_enable(ctx, get_ref):\n    ref = get_ref()\n    ref.scandir(".")\n',
                    "*.scandir",
                    "turboism.file.read",
                ),
            ]
            for label, source, expected_symbol, perm in alias_cases:
                issues, report = cli._audit_python_sources(
                    {"permissions": []},
                    {"main.py": source.encode("utf-8")},
                    strict_preflight=True,
                )
                self.assertTrue(issues, f"Expected strict preflight error for {label}")
                self.assertTrue(
                    any(f["symbol"] == expected_symbol for f in report["findings"]),
                    f"Expected {expected_symbol} for {label}, got {report['findings']}",
                )
                ok_issues, ok_report = cli._audit_python_sources(
                    {"permissions": [perm]},
                    {"main.py": source.encode("utf-8")},
                    strict_preflight=True,
                )
                self.assertEqual(ok_issues, [], f"Expected {perm} to satisfy {label}")
                self.assertEqual(ok_report["undeclaredCapabilities"], [], label)

            # 3. Benign list.remove / unpacking / walrus without os import must not false-positive.
            benign_source = (
                "def on_enable(ctx):\n"
                "    items: list[int] = [1, 2, 3]\n"
                "    a, b = 1, 2\n"
                "    if (n := len(items)):\n"
                "        items.remove(a)\n"
                "    return n + b\n"
            )
            benign_issues, benign_report = cli._audit_python_sources(
                {"permissions": []},
                {"main.py": benign_source.encode("utf-8")},
                strict_preflight=True,
            )
            self.assertEqual(benign_issues, [])
            self.assertEqual(benign_report["findings"], [])
            self.assertEqual(benign_report["riskLevel"], "low")

            # 4. Combined acceptance probe plugin.
            probe_source = (
                "import timeit, cProfile, multiprocessing, codecs, zipfile, os\n"
                "\n"
                "def on_enable(ctx):\n"
                '    timeit.timeit("1 + 1", number=1)\n'
                "    _p = cProfile.run\n"
                "    _m = multiprocessing.current_process\n"
                "    _c = codecs.open\n"
                "    _z = zipfile.ZipFile\n"
                "    ref_ann: object = os\n"
                '    ref_ann.remove("inert-marker-ann.txt")\n'
                "    ref_tup, _ = os, 1\n"
                '    ref_tup.listdir(".")\n'
                "    if (ref_wal := os):\n"
                '        ref_wal.remove("inert-marker-wal.txt")\n'
            )
            probe_issues, probe_report = cli._audit_python_sources(
                {"permissions": []},
                {"main.py": probe_source.encode("utf-8")},
                strict_preflight=True,
            )
            self.assertTrue(probe_issues)
            self.assertEqual(probe_report["riskLevel"], "high")
            self.assertEqual(
                probe_report["undeclaredCapabilities"],
                ["dynamic_loading_or_reflection", "filesystem_io", "process_execution"],
            )
            found_symbols = {f["symbol"] for f in probe_report["findings"]}
            for expected_sym in (
                "timeit.timeit",
                "cProfile.run",
                "multiprocessing.current_process",
                "codecs.open",
                "zipfile.ZipFile",
                "os.remove",
                "os.listdir",
            ):
                self.assertIn(expected_sym, found_symbols)
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_manifest_schema_tiers_dependencies_i18n_and_events(self) -> None:

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_manifest_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                plugin_dir = Path(tmp) / "manifest-test"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(plugin_dir),
                        "--id",
                        "com.example.manifest-test",
                        "--requires-cubism",
                        "false",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                base_manifest = json.loads((plugin_dir / "plugin.json").read_text(encoding="utf-8"))

                # 1. Unknown top-level field & schemaVersion-gated fields
                bad_unknown = dict(base_manifest, mysteryField=True)
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_unknown), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_UNKNOWN_FIELD",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                bad_v3_events = dict(base_manifest, schemaVersion=3, eventExports=[])
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_v3_events), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_UNKNOWN_FIELD",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                bad_v4_contracts = dict(base_manifest, schemaVersion=4, eventContracts=[])
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(bad_v4_contracts), encoding="utf-8"
                )
                self.assertIn(
                    "PLUGIN_META_UNKNOWN_FIELD",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 2. dependencies validation (v3 rejects legacy versionRange/optional, accepts canonical)
                bad_dep = dict(
                    base_manifest,
                    dependencies=[{"id": "com.example.dep", "versionRange": "[1.0.0,2.0.0)"}],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_dep), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_DEPENDENCY",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                good_dep = dict(
                    base_manifest,
                    dependencies=[
                        {
                            "id": "com.example.provider",
                            "version": "[1.0.0,2.0.0)",
                            "type": "required",
                            "ordering": "after",
                            "reason": "Consumes provider events.",
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(good_dep), encoding="utf-8")
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                # 3. i18n & .properties bundle existence
                i18n_manifest = dict(
                    good_dep,
                    i18n={"baseName": "i18n/messages", "locales": ["en", "zh-Hans"]},
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(i18n_manifest), encoding="utf-8")
                missing_i18n = {
                    i.path
                    for i in cli.validate_directory(plugin_dir)
                    if i.code == "PLUGIN_I18N_MISSING_BUNDLE"
                }
                self.assertEqual(
                    missing_i18n,
                    {
                        "i18n/messages.properties",
                        "i18n/messages_en.properties",
                        "i18n/messages_zh_Hans.properties",
                    },
                )

                i18n_dir = plugin_dir / "i18n"
                i18n_dir.mkdir(parents=True, exist_ok=True)
                for prop_name in (
                    "messages.properties",
                    "messages_en.properties",
                    "messages_zh_Hans.properties",
                ):
                    (i18n_dir / prop_name).write_text(
                        "plugin.name=Manifest Test\n", encoding="utf-8"
                    )
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                # 4. eventExports / eventImports (v4) and eventContracts (v5)
                v5_manifest = dict(
                    i18n_manifest,
                    schemaVersion=5,
                    eventExports=[
                        {
                            "id": "demo.updated",
                            "contractVersion": "1.0.0",
                            "eventType": "com.example.DemoUpdatedEvent",
                        }
                    ],
                    eventImports=[
                        {
                            "provider": "com.example.provider",
                            "eventId": "provider.ready",
                            "contractVersion": "[1.0.0,2.0.0)",
                            "eventType": "com.example.ProviderReadyEvent",
                            "required": True,
                        }
                    ],
                    eventContracts=[],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(v5_manifest), encoding="utf-8")
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                # Non-empty eventContracts is rejected
                bad_contracts = dict(v5_manifest, eventContracts=[{"id": "c1"}])
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_contracts), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_EVENT_CONTRACTS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # Importing from undeclared dependency provider is rejected
                bad_import = dict(
                    v5_manifest,
                    eventImports=[
                        {
                            "provider": "com.example.undeclared",
                            "eventId": "provider.ready",
                            "contractVersion": "[1.0.0,2.0.0)",
                            "eventType": "com.example.ProviderReadyEvent",
                            "required": True,
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_import), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_EVENT_IMPORTS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5. Java PluginDescriptorParser / DescriptorPredicates parity checks:
                # 5a. eventImports omitting 'required' defaults to true (valid), while non-bool fails.
                omitted_req_import = dict(
                    v5_manifest,
                    eventImports=[
                        {
                            "provider": "com.example.provider",
                            "eventId": "provider.ready",
                            "contractVersion": "[1.0.0,2.0.0)",
                            "eventType": "com.example.ProviderReadyEvent",
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(omitted_req_import), encoding="utf-8"
                )
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                bad_req_import = dict(
                    v5_manifest,
                    eventImports=[
                        {
                            "provider": "com.example.provider",
                            "eventId": "provider.ready",
                            "contractVersion": "[1.0.0,2.0.0)",
                            "eventType": "com.example.ProviderReadyEvent",
                            "required": "yes",
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(bad_req_import), encoding="utf-8"
                )
                self.assertIn(
                    "PLUGIN_META_BAD_EVENT_IMPORTS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5b. eventExports exempts PluginCustomEvent from duplicate eventType check.
                multi_custom_exports = dict(
                    v5_manifest,
                    eventExports=[
                        {
                            "id": "demo.first",
                            "contractVersion": "1.0.0",
                            "eventType": "dev.turboism.sdk.event.PluginCustomEvent",
                        },
                        {
                            "id": "demo.second",
                            "contractVersion": "1.0.0",
                            "eventType": "dev.turboism.sdk.event.PluginCustomEvent",
                        },
                    ],
                )
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(multi_custom_exports), encoding="utf-8"
                )
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                dup_non_custom_exports = dict(
                    v5_manifest,
                    eventExports=[
                        {
                            "id": "demo.first",
                            "contractVersion": "1.0.0",
                            "eventType": "com.example.DemoEvent",
                        },
                        {
                            "id": "demo.second",
                            "contractVersion": "1.0.0",
                            "eventType": "com.example.DemoEvent",
                        },
                    ],
                )
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(dup_non_custom_exports), encoding="utf-8"
                )
                self.assertIn(
                    "PLUGIN_META_BAD_EVENT_EXPORTS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5c. Tightened RE_EVENT_ID rejects leading digits, underscores, and consecutive dots.
                for bad_event_id in ("1demo.event", "demo_event", "demo..event", "demo."):
                    bad_ev_manifest = dict(
                        v5_manifest,
                        eventExports=[
                            {
                                "id": bad_event_id,
                                "contractVersion": "1.0.0",
                                "eventType": "com.example.DemoEvent",
                            }
                        ],
                    )
                    (plugin_dir / "plugin.json").write_text(
                        json.dumps(bad_ev_manifest), encoding="utf-8"
                    )
                    self.assertIn(
                        "PLUGIN_META_BAD_EVENT_EXPORTS",
                        {i.code for i in cli.validate_directory(plugin_dir)},
                        f"Expected {bad_event_id!r} to be rejected",
                    )

                # 5d. dependencies[].id reverse-domain check & unknown key rejection.
                bad_dep_id = dict(
                    base_manifest,
                    dependencies=[{"id": "not-reverse-domain", "version": "[1.0.0,2.0.0)"}],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_dep_id), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_DEPENDENCY",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                bad_dep_key = dict(
                    base_manifest,
                    dependencies=[
                        {
                            "id": "com.example.provider",
                            "version": "[1.0.0,2.0.0)",
                            "unexpectedField": True,
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_dep_key), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_DEPENDENCY",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5e. eventImports[].provider must be a reverse-domain plugin ID.
                bad_provider = dict(
                    v5_manifest,
                    eventImports=[
                        {
                            "provider": "singlelabel",
                            "eventId": "provider.ready",
                            "contractVersion": "[1.0.0,2.0.0)",
                            "eventType": "com.example.ProviderReadyEvent",
                        }
                    ],
                )
                (plugin_dir / "plugin.json").write_text(json.dumps(bad_provider), encoding="utf-8")
                self.assertIn(
                    "PLUGIN_META_BAD_EVENT_IMPORTS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5f. resources normalized relative directory prefixes, reserved prefix, and uniqueness.
                good_resources = dict(base_manifest, resources=["assets/", "icons/dark/"])
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(good_resources), encoding="utf-8"
                )
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                for bad_res in (
                    "assets",
                    "/assets/",
                    "../escape/",
                    "assets//nested/",
                    "META-INF/turboism/internal/",
                ):
                    bad_res_manifest = dict(base_manifest, resources=[bad_res])
                    (plugin_dir / "plugin.json").write_text(
                        json.dumps(bad_res_manifest), encoding="utf-8"
                    )
                    self.assertIn(
                        "PLUGIN_META_BAD_RESOURCE_ROOT",
                        {i.code for i in cli.validate_directory(plugin_dir)},
                        f"Expected resource root {bad_res!r} to be rejected",
                    )

                dup_res_manifest = dict(base_manifest, resources=["assets/", "assets/"])
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(dup_res_manifest), encoding="utf-8"
                )
                self.assertIn(
                    "PLUGIN_META_DUPLICATE_RESOURCE_ROOT",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # 5g. Semver 32-bit signed integer overflow guard (Java Integer.MAX_VALUE = 2147483647).
                ok_max_int = dict(base_manifest, version="2147483647.0.0")
                (plugin_dir / "plugin.json").write_text(json.dumps(ok_max_int), encoding="utf-8")
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                overflow_version = dict(base_manifest, version="2147483648.0.0")
                (plugin_dir / "plugin.json").write_text(
                    json.dumps(overflow_version), encoding="utf-8"
                )
                self.assertIn(
                    "PLUGIN_META_BAD_VERSION",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )
                self.assertFalse(cli.is_valid_version_range("[1.0.0,2147483648.0.0)"))
                self.assertFalse(cli.is_valid_version_range("2147483648.0.0"))
                self.assertTrue(cli.is_valid_version_range("[1.0.0,2147483647.0.0)"))
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_turboism_api_schema_matrix(self) -> None:

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_api_matrix_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                plugin_dir = Path(tmp) / "api-matrix"
                plugin_dir.mkdir(parents=True)
                (plugin_dir / "main.py").write_text("def init(ctx):\n    pass\n", encoding="utf-8")

                cases: list[tuple[str, object]] = [
                    ("omitted", ...),
                    ("null", None),
                    ("blank", "   "),
                    ("non-string", 123),
                    ("valid", "[0.70.17,)"),
                ]
                for schema_version in (2, 3, 4, 5):
                    for case_name, api_val in cases:
                        manifest: dict[str, object] = {
                            "schemaVersion": schema_version,
                            "id": f"com.example.cli-v{schema_version}-{case_name}",
                            "name": f"CLI Matrix V{schema_version} {case_name}",
                            "version": "1.0.0",
                            "language": "py",
                            "entry": "main.py",
                            "environment": {"requiresCubism": False},
                        }
                        if schema_version >= 3:
                            manifest["category"] = "workflow"
                        if api_val is not ...:
                            manifest["turboismApi"] = api_val

                        (plugin_dir / "plugin.json").write_text(
                            json.dumps(manifest), encoding="utf-8"
                        )
                        issues = cli.validate_directory(plugin_dir)
                        label = f"v{schema_version}/{case_name}"
                        expect_accept = case_name == "valid" or (
                            schema_version == 2 and case_name in ("omitted", "null")
                        )
                        if expect_accept:
                            self.assertEqual(issues, [], f"{label}: unexpected issues {issues}")
                        else:
                            api_issues = [i for i in issues if i.path == "turboismApi"]
                            self.assertTrue(
                                api_issues,
                                f"{label}: expected turboismApi issue, got {issues}",
                            )
                            expected_code = (
                                "PLUGIN_META_MISSING"
                                if case_name in ("omitted", "null")
                                else "PLUGIN_META_BAD_VERSION_RANGE"
                            )
                            self.assertIn(
                                expected_code,
                                {i.code for i in api_issues},
                                f"{label}: expected {expected_code}, got {api_issues}",
                            )
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_ast_audit_catches_frame_attrs_asyncio_loop_and_stdlib_io_bypasses(
        self,
    ) -> None:
        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_frame_bypasses", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            manifest = {
                "format": "turboism.plugin.meta",
                "schemaVersion": 3,
                "id": "dev.example.frame-audit",
                "name": "Frame Audit Test",
                "version": "1.0.0",
                "language": "python",
                "entry": "main:register",
                "permissions": [],
            }
            bypass_cases: tuple[tuple[str, str, str, tuple[str, ...]], ...] = (
                (
                    "exception_traceback_tb_frame",
                    "def run(e):\n    return e.__traceback__.tb_frame\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "generator_gi_frame_f_builtins",
                    "def run(gen):\n    return gen.gi_frame.f_builtins\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "sys_getframe",
                    "import sys\ndef run():\n    return sys._getframe(0)\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "inspect_currentframe",
                    "import inspect\ndef run():\n    return inspect.currentframe()\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "gc_get_objects",
                    "import gc\ndef run():\n    return gc.get_objects()\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "types_function_type",
                    "import types\ndef run(c, g):\n    return types.FunctionType(c, g)\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "operator_methodcaller",
                    "import operator\ndef run(x):\n    return operator.methodcaller('pop')(x)\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "asyncio_loop_subprocess_exec",
                    "import asyncio\nasync def run():\n    loop = asyncio.get_running_loop()\n    return await loop.subprocess_exec(asyncio.SubprocessProtocol, 'echo')\n",
                    "process_execution",
                    ("turboism.process.run",),
                ),
                (
                    "asyncio_loop_subprocess_shell",
                    "import asyncio\nasync def run():\n    loop = asyncio.get_running_loop()\n    return await loop.subprocess_shell(asyncio.SubprocessProtocol, 'echo hi')\n",
                    "process_execution",
                    ("turboism.process.run",),
                ),
                (
                    "asyncio_loop_create_server",
                    "import asyncio\nasync def run():\n    loop = asyncio.get_running_loop()\n    return await loop.create_server(asyncio.Protocol, '127.0.0.1', 0)\n",
                    "network_io",
                    ("turboism.network.fetch",),
                ),
                (
                    "glob_glob",
                    "import glob\ndef run():\n    return glob.glob('*.py')\n",
                    "filesystem_io",
                    ("turboism.file.read", "turboism.file.write"),
                ),
                (
                    "configparser_read",
                    "import configparser\ndef run():\n    cp = configparser.ConfigParser()\n    return cp.read('app.ini')\n",
                    "filesystem_io",
                    ("turboism.file.read", "turboism.file.write"),
                ),
                (
                    "logging_file_handler",
                    "import logging\ndef run():\n    return logging.FileHandler('out.log')\n",
                    "filesystem_io",
                    ("turboism.file.read", "turboism.file.write"),
                ),
                (
                    "logging_handlers_http_handler",
                    "import logging.handlers\ndef run():\n    return logging.handlers.HTTPHandler('example.com', '/log')\n",
                    "network_io",
                    ("turboism.network.fetch",),
                ),
                (
                    "elementtree_parse",
                    "import xml.etree.ElementTree as ET\ndef run():\n    return ET.parse('data.xml')\n",
                    "filesystem_io",
                    ("turboism.file.read", "turboism.file.write"),
                ),
                (
                    "builtin_breakpoint",
                    "def run():\n    breakpoint()\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
                (
                    "getattr_frame_attr",
                    "def run(gen):\n    return getattr(gen, 'gi_frame')\n",
                    "dynamic_loading_or_reflection",
                    ("turboism.host.unsafe",),
                ),
            )
            for label, src, expected_cat, expected_perms in bypass_cases:
                with self.subTest(case=label):
                    issues, report = cli._audit_python_sources(
                        manifest,
                        {"main.py": src.encode("utf-8")},
                        strict_preflight=True,
                    )
                    self.assertGreater(len(issues), 0, f"{label} should produce preflight issues")
                    self.assertGreater(
                        len(report["findings"]), 0, f"{label} should produce findings"
                    )
                    self.assertIn(expected_cat, report["undeclaredCapabilities"])
                    matching = [f for f in report["findings"] if f["category"] == expected_cat]
                    self.assertGreater(
                        len(matching),
                        0,
                        f"{label}: expected category {expected_cat}, got {report['findings']}",
                    )
                    self.assertTrue(
                        all(not f["declaredPermissionMatched"] for f in matching),
                        f"{label}: expected undeclared findings when no permissions declared",
                    )

                    # Declaring the exact required permissions must satisfy the finding.
                    declared_manifest = {**manifest, "permissions": list(expected_perms)}
                    declared_issues, declared_report = cli._audit_python_sources(
                        declared_manifest,
                        {"main.py": src.encode("utf-8")},
                        strict_preflight=True,
                    )
                    self.assertEqual(
                        declared_issues,
                        [],
                        f"{label}: expected 0 issues with permissions {expected_perms}, got {declared_issues}",
                    )
                    self.assertEqual(declared_report["undeclaredCapabilities"], [])
                    declared_matching = [
                        f for f in declared_report["findings"] if f["category"] == expected_cat
                    ]
                    self.assertGreater(len(declared_matching), 0)
                    self.assertTrue(
                        all(f["declaredPermissionMatched"] for f in declared_matching),
                        f"{label}: expected findings matched with {expected_perms}",
                    )

            # Top-level logging / xml.etree.ElementTree must not be broadly flagged.
            rules = cli._PYTHON_AST_RULES["rules"]
            self.assertNotIn("logging", rules["filesystemModules"])
            self.assertNotIn("logging", rules["networkModules"])
            self.assertNotIn("xml.etree.ElementTree", rules["filesystemModules"])
            self.assertNotIn("xml.etree.ElementTree", rules["networkModules"])

            benign_src = (
                "import logging\n"
                "import operator\n"
                "import xml.etree.ElementTree as ET\n"
                "logger = logging.getLogger(__name__)\n"
                "def handle(payload: str) -> int:\n"
                "    logger.info('handling payload')\n"
                "    root = ET.fromstring(payload)\n"
                "    return operator.add(len(list(root)), 1)\n"
            )
            benign_issues, benign_report = cli._audit_python_sources(
                manifest,
                {"main.py": benign_src.encode("utf-8")},
                strict_preflight=True,
            )
            self.assertEqual(benign_issues, [])
            self.assertEqual(benign_report["findings"], [])
            self.assertEqual(benign_report["undeclaredCapabilities"], [])
            self.assertEqual(benign_report["riskLevel"], "low")
        finally:
            sys.modules.pop(spec.name, None)
