"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import types
import unittest
import warnings
from pathlib import Path
from typing import Any

from generate_python_sdk_tests.common import (
    ACC_INTERFACE,
    ACC_PUBLIC,
    ROOT,
    Attributes,
    MethodInfo,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)


class ClosableSdkObjectTest(unittest.TestCase):
    """Tests for ClosableSdkObject hierarchy, context-manager typing, and close() error handling."""

    @staticmethod
    def _load_runtime_module() -> types.ModuleType:
        runtime_path = ROOT / "scripts" / "python_sdk_template" / "_runtime.py"
        spec = importlib.util.spec_from_file_location("test_closable_runtime", runtime_path)
        assert spec is not None and spec.loader is not None
        mod = importlib.util.module_from_spec(spec)
        sys.modules["test_closable_runtime"] = mod
        spec.loader.exec_module(mod)
        return mod

    def test_runtime_closable_context_manager_and_exception_propagation(self) -> None:
        rt = self._load_runtime_module()

        self.assertTrue(issubclass(rt.ClosableSdkObject, rt.SdkObject))
        self.assertFalse(hasattr(rt.SdkObject, "close"))
        self.assertFalse(hasattr(rt.SdkObject, "__enter__"))
        self.assertFalse(hasattr(rt.SdkObject, "__exit__"))

        class _NonClosableModel(rt.SdkObject):
            __turboism_type__ = "dev.turboism.sdk.cubism.model.CubismModel"

        class _FakeConn:
            def __init__(self) -> None:
                self.closed_calls: list[tuple[str, str, int, tuple[Any, ...]]] = []
                self.close_error: Exception | None = None
                self.released: list[int] = []

            def enqueue_release(self, handle_id: int) -> None:
                self.released.append(handle_id)

            def invoke_overload(
                self, owner: str, member: str, handle_id: int, args: tuple[Any, ...]
            ) -> Any:
                self.closed_calls.append((owner, member, handle_id, args))
                if member == "close" and self.close_error is not None:
                    raise self.close_error
                return None

        class _ClosableRegistration(rt.ClosableSdkObject):
            __turboism_type__ = "dev.turboism.sdk.plugin.Registration"

        conn = _FakeConn()

        # Non-closable SdkObject must not be usable as a context manager.
        model = _NonClosableModel(1, conn)
        with self.assertRaises(TypeError):
            with model:  # type: ignore[attr-defined]
                pass

        # ClosableSdkObject __enter__ returns the exact concrete subclass instance and closes on exit.
        reg = _ClosableRegistration(2, conn)
        with reg as entered:
            self.assertIs(entered, reg)
            self.assertIsInstance(entered, _ClosableRegistration)
        self.assertEqual(
            conn.closed_calls,
            [("dev.turboism.sdk.plugin.Registration", "close", 2, ())],
        )

        # Normal exit: close() exception must propagate instead of being silently suppressed.
        conn.close_error = RuntimeError("host close failed")
        reg_fail = _ClosableRegistration(3, conn)
        with self.assertRaisesRegex(RuntimeError, "host close failed"):
            with reg_fail:
                pass

        # Abnormal exit: original body exception must propagate while preserving close failure info.
        reg_both = _ClosableRegistration(4, conn)
        with self.assertRaises(ValueError) as ctx_err:
            with reg_both:
                raise ValueError("body failure")
        self.assertEqual(str(ctx_err.exception), "body failure")
        if hasattr(ctx_err.exception, "__notes__"):
            self.assertTrue(
                any("host close failed" in note for note in ctx_err.exception.__notes__),
                f"Expected close error note in {ctx_err.exception.__notes__!r}",
            )

        # Fallback path when exc has no add_note (Python 3.10 compatibility): emits ResourceWarning.
        reg_warn = _ClosableRegistration(5, conn)
        with warnings.catch_warnings(record=True) as caught:
            warnings.simplefilter("always")
            reg_warn.__exit__(ValueError, object(), None)
        self.assertTrue(
            any(
                issubclass(w.category, ResourceWarning) and "host close failed" in str(w.message)
                for w in caught
            ),
            f"Expected ResourceWarning with close failure details, got {caught!r}",
        )

    def test_uncommitted_tx_handle_close_preserved_on_closable_sdk_object(self) -> None:
        rt = self._load_runtime_module()

        class _ClosableHandle(rt.ClosableSdkObject):
            __turboism_type__ = "dev.turboism.sdk.plugin.Registration"

        recorded: list[dict[str, Any]] = []

        class _FakeRecorder:
            _conn = None

            def record_overload(
                self,
                *,
                owner: str,
                member: str,
                handle_id: Any,
                args: tuple[Any, ...],
                return_type: str = "",
            ) -> None:
                recorded.append(
                    {
                        "owner": owner,
                        "member": member,
                        "handle_id": handle_id,
                        "args": args,
                        "return_type": return_type,
                    }
                )

        recorder = _FakeRecorder()
        pending = _ClosableHandle._create_pending(7, recorder)

        # Outside its authoring_transaction block, closing must raise UNCOMMITTED_TX_HANDLE.
        with self.assertRaises(rt.SdkException) as err_ctx:
            pending.close()
        self.assertEqual(err_ctx.exception.code, "UNCOMMITTED_TX_HANDLE")

        # Inside its authoring_transaction block, closing records the overload with $tx_ref.
        prev = getattr(rt._THREAD_STATE, "tx_recorder", None)
        rt._THREAD_STATE.tx_recorder = recorder
        try:
            with pending as entered:
                self.assertIs(entered, pending)
        finally:
            rt._THREAD_STATE.tx_recorder = prev

        self.assertEqual(
            recorded,
            [
                {
                    "owner": "dev.turboism.sdk.plugin.Registration",
                    "member": "close",
                    "handle_id": {"$tx_ref": 7},
                    "args": (),
                    "return_type": "",
                }
            ],
        )

    def test_generator_emits_closable_base_mro_and_mypy_preserves_subclass_types(self) -> None:
        non_closable = _make_class(
            name="dev/turboism/sdk/plugin/PlainService",
            access=ACC_PUBLIC | ACC_INTERFACE,
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="serviceName",
                    descriptor="()Ljava/lang/String;",
                    attributes=Attributes(),
                )
            ],
        )
        closable_root = _make_class(
            name="dev/turboism/sdk/plugin/DemoHandle",
            access=ACC_PUBLIC | ACC_INTERFACE,
            interfaces=["java/lang/AutoCloseable"],
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="token",
                    descriptor="()Ljava/lang/String;",
                    attributes=Attributes(),
                ),
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="close",
                    descriptor="()V",
                    attributes=Attributes(),
                ),
            ],
        )
        closable_child = _make_class(
            name="dev/turboism/sdk/plugin/SpecialHandle",
            access=ACC_PUBLIC | ACC_INTERFACE,
            interfaces=["dev/turboism/sdk/plugin/DemoHandle"],
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="specialId",
                    descriptor="()I",
                    attributes=Attributes(),
                ),
            ],
        )
        closable_mixed = _make_class(
            name="dev/turboism/sdk/plugin/ClosableService",
            access=ACC_PUBLIC | ACC_INTERFACE,
            interfaces=["dev/turboism/sdk/plugin/PlainService", "java/io/Closeable"],
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="close",
                    descriptor="()V",
                    attributes=Attributes(),
                ),
            ],
        )

        admitted = [non_closable, closable_root, closable_child, closable_mixed]

        def _make_member(
            method_id: int,
            owner: str,
            name: str,
            snake_name: str,
            ret_desc: str,
            *,
            is_read_only: bool,
        ) -> gen.AdmittedMember:
            bname = owner.replace("/", ".")
            return gen.AdmittedMember(
                method_id=method_id,
                owner_internal=owner,
                owner_binary=bname,
                owner_java=bname,
                owner_is_interface=True,
                name=name,
                snake_name=snake_name,
                descriptor=f"(){ret_desc}",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=gen.parse_type(ret_desc, 0)[0],
                requires_ui_thread=False,
                is_read_only=is_read_only,
            )

        members = [
            _make_member(
                1,
                non_closable.name,
                "serviceName",
                "service_name",
                "Ljava/lang/String;",
                is_read_only=True,
            ),
            _make_member(
                2,
                closable_root.name,
                "token",
                "token",
                "Ljava/lang/String;",
                is_read_only=True,
            ),
            _make_member(3, closable_root.name, "close", "close", "V", is_read_only=False),
            _make_member(4, closable_child.name, "specialId", "special_id", "I", is_read_only=True),
            _make_member(5, closable_mixed.name, "close", "close", "V", is_read_only=False),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(admitted, members, {}, pkg_out)

            plugin_py = (pkg_out / "turboism" / "plugin" / "__init__.py").read_text(
                encoding="utf-8"
            )
            plugin_pyi = (pkg_out / "turboism" / "plugin" / "__init__.pyi").read_text(
                encoding="utf-8"
            )
            self.assertIn("class PlainService(SdkObject):", plugin_py)
            self.assertIn("class DemoHandle(ClosableSdkObject):", plugin_py)
            self.assertIn("class SpecialHandle(DemoHandle):", plugin_py)
            self.assertIn("class ClosableService(PlainService, ClosableSdkObject):", plugin_py)
            self.assertIn("class PlainService(SdkObject):", plugin_pyi)
            self.assertIn("class DemoHandle(ClosableSdkObject):", plugin_pyi)
            self.assertIn("class SpecialHandle(DemoHandle):", plugin_pyi)
            self.assertIn("class ClosableService(PlainService, ClosableSdkObject):", plugin_pyi)

            # Verify runtime import & MRO in an isolated subprocess.
            mro_check = subprocess.run(
                [
                    sys.executable,
                    "-c",
                    (
                        f"import sys; sys.path.insert(0, {str(pkg_out)!r}); "
                        "from turboism import ClosableSdkObject, SdkObject; "
                        "from turboism.plugin import PlainService, DemoHandle, SpecialHandle, ClosableService; "
                        "assert not issubclass(PlainService, ClosableSdkObject); "
                        "assert issubclass(DemoHandle, ClosableSdkObject) and issubclass(DemoHandle, SdkObject); "
                        "assert issubclass(SpecialHandle, ClosableSdkObject) and issubclass(SpecialHandle, DemoHandle); "
                        "assert issubclass(ClosableService, PlainService) and issubclass(ClosableService, ClosableSdkObject)"
                    ),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(mro_check.returncode, 0, mro_check.stderr)

            mypy_bin = shutil.which("mypy")
            if mypy_bin is None:
                self.fail(
                    "mypy is required for Python SDK context-manager stub type checking; "
                    'install with: python3 -m pip install "mypy==2.4.1"'
                )

            check_file = Path(tmp) / "type_check.py"
            check_file.write_text(
                "from turboism.plugin import ClosableService, DemoHandle, PlainService, SpecialHandle\n"
                "\n"
                "def check_valid(h: DemoHandle, s: SpecialHandle, cs: ClosableService) -> None:\n"
                "    with h as entered_h:\n"
                "        reveal_type(entered_h)\n"
                "        entered_h.token()\n"
                "        entered_h.nonexistent_method()\n"
                "    with s as entered_s:\n"
                "        reveal_type(entered_s)\n"
                "        entered_s.special_id()\n"
                "    with cs as entered_cs:\n"
                "        reveal_type(entered_cs)\n"
                "        entered_cs.service_name()\n"
                "\n"
                "def check_invalid(p: PlainService) -> None:\n"
                "    with p:\n"
                "        pass\n",
                encoding="utf-8",
            )
            env = dict(os.environ)
            env["MYPYPATH"] = str(pkg_out)
            res = subprocess.run(
                [mypy_bin, "--no-error-summary", "--follow-imports=silent", str(check_file)],
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            out = res.stdout + "\n" + res.stderr
            self.assertIn('Revealed type is "turboism.plugin.DemoHandle"', out)
            self.assertIn('Revealed type is "turboism.plugin.SpecialHandle"', out)
            self.assertIn('Revealed type is "turboism.plugin.ClosableService"', out)
            self.assertIn('"DemoHandle" has no attribute "nonexistent_method"', out)
            self.assertIn('"PlainService" has no attribute "__enter__"', out)
            self.assertIn('"PlainService" has no attribute "__exit__"', out)

    def test_output_stream_stub_and_generic_subscribe_event_mypy_strict(self) -> None:
        import os
        import shutil
        import subprocess

        export_tex = _make_class("dev/turboism/sdk/cubism/model/CubismExportTexture")
        png_encoder = _make_class(
            "dev/turboism/sdk/cubism/model/CubismExportTexture$PngEncoder",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        sample_event = _make_class(
            "dev/turboism/sdk/event/SampleEvent",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        admitted = [export_tex, png_encoder, sample_event]
        members = [
            _make_member(
                1,
                export_tex.name,
                "writePng",
                "(Ljava/io/OutputStream;)V",
                param_names=["output"],
            ),
            _make_member(
                2,
                export_tex.name,
                "writePng",
                "(Ljava/io/OutputStream;Z)V",
                param_names=["output", "allow_parallel_strips"],
            ),
            _make_member(
                3,
                png_encoder.name,
                "encodeArgbToStream",
                "([IIIZLjava/io/OutputStream;)V",
                param_names=["argb", "width", "height", "allow_parallel_strips", "output"],
            ),
            _make_member(
                4,
                sample_event.name,
                "eventLabel",
                "()Ljava/lang/String;",
                param_names=[],
            ),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            pkg_out = tmp_path / "pkg"
            gen.render_python_sdk_package(admitted, members, {}, pkg_out)

            model_pyi = (pkg_out / "turboism" / "cubism" / "model" / "__init__.pyi").read_text(
                encoding="utf-8"
            )
            self.assertIn("SdkWritableStream", model_pyi)
            self.assertIn("def write_png(self, output: SdkWritableStream) -> None:", model_pyi)
            self.assertIn(
                "def write_png(self, output: SdkWritableStream, allow_parallel_strips: bool) -> None:",
                model_pyi,
            )
            self.assertIn("output: SdkWritableStream) -> None:", model_pyi)

            root_pyi = (pkg_out / "turboism" / "__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("SdkWritableStream as SdkWritableStream", root_pyi)

            mypy_bin = shutil.which("mypy")
            if mypy_bin is None:
                self.fail(
                    "mypy is required for Python SDK OutputStream/subscribe_event stub type checking; "
                    'install with: python3 -m pip install "mypy==2.4.1"'
                )

            valid_check = tmp_path / "valid_check.py"
            valid_check.write_text(
                "from __future__ import annotations\n"
                "import io\n"
                "from typing import BinaryIO\n"
                "from turboism import SdkWritableStream, subscribe_event\n"
                "from turboism.cubism.model import CubismExportTexture\n"
                "from turboism.event import SampleEvent\n"
                "\n"
                "class MinimalSink:\n"
                "    def write(self, chunk: bytes) -> None:\n"
                "        pass\n"
                "\n"
                "def check_streams(\n"
                "    tex: CubismExportTexture,\n"
                "    encoder: CubismExportTexture.PngEncoder,\n"
                "    bio: BinaryIO,\n"
                ") -> None:\n"
                "    buf = io.BytesIO()\n"
                "    sink: SdkWritableStream = MinimalSink()\n"
                "    tex.write_png(buf)\n"
                "    tex.write_png(bio, False)\n"
                "    tex.write_png(sink)\n"
                "    encoder.encode_argb_to_stream([0], 1, 1, True, buf)\n"
                "    encoder.encode_argb_to_stream([0], 1, 1, False, MinimalSink())\n"
                "\n"
                "@subscribe_event(SampleEvent)\n"
                "def on_top_event(ev: SampleEvent) -> None:\n"
                "    _label: str = ev.event_label()\n"
                "\n"
                "class DemoPlugin:\n"
                "    @subscribe_event(SampleEvent)\n"
                "    def on_method_event(self, ev: SampleEvent) -> None:\n"
                "        _label: str = ev.event_label()\n"
                "\n"
                "    @subscribe_event(provider_id='demo', event_id='ping')\n"
                "    def on_custom_event(self, ev: SampleEvent) -> None:\n"
                "        _label: str = ev.event_label()\n"
                "\n"
                "def call_handlers(plugin: DemoPlugin, ev: SampleEvent) -> None:\n"
                "    on_top_event(ev)\n"
                "    plugin.on_method_event(ev)\n"
                "    plugin.on_custom_event(ev)\n",
                encoding="utf-8",
            )
            env = dict(os.environ)
            env["MYPYPATH"] = str(pkg_out)
            valid_res = subprocess.run(
                [
                    mypy_bin,
                    "--strict",
                    "--follow-imports=silent",
                    "--cache-dir",
                    str(tmp_path / ".mypy_cache"),
                    str(valid_check),
                ],
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(
                valid_res.returncode,
                0,
                f"mypy --strict failed on valid OutputStream/subscribe_event usage:\n{valid_res.stdout}\n{valid_res.stderr}",
            )

            invalid_check = tmp_path / "invalid_check.py"
            invalid_check.write_text(
                "from __future__ import annotations\n"
                "from turboism import subscribe_event\n"
                "from turboism.cubism.model import CubismExportTexture\n"
                "from turboism.event import SampleEvent\n"
                "\n"
                "@subscribe_event(SampleEvent)\n"
                "def on_top_event(ev: SampleEvent) -> None:\n"
                "    pass\n"
                "\n"
                "class DemoPlugin:\n"
                "    @subscribe_event(SampleEvent)\n"
                "    def on_method_event(self, ev: SampleEvent) -> None:\n"
                "        pass\n"
                "\n"
                "def bad_calls(tex: CubismExportTexture, plugin: DemoPlugin) -> None:\n"
                "    tex.write_png(123)\n"
                "    on_top_event(123)\n"
                "    plugin.on_method_event(123)\n",
                encoding="utf-8",
            )
            invalid_res = subprocess.run(
                [
                    mypy_bin,
                    "--strict",
                    "--no-error-summary",
                    "--follow-imports=silent",
                    "--cache-dir",
                    str(tmp_path / ".mypy_cache"),
                    str(invalid_check),
                ],
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(invalid_res.returncode, 0)
            invalid_out = invalid_res.stdout + "\n" + invalid_res.stderr
            self.assertIn(
                'No overload variant of "write_png" of "CubismExportTexture" matches argument type "int"',
                invalid_out,
            )
            self.assertIn("output: SdkWritableStream", invalid_out)
            self.assertIn(
                'Argument 1 to "on_top_event" has incompatible type "int"; expected "SampleEvent"',
                invalid_out,
            )
            self.assertIn(
                'Argument 1 to "on_method_event" of "DemoPlugin" has incompatible type "int"; expected "SampleEvent"',
                invalid_out,
            )

    def test_charset_maps_to_str_in_type_hints_and_editor_csv_encoding(self) -> None:
        charset_type, _ = gen.parse_type("Ljava/nio/charset/Charset;")
        self.assertEqual(gen.python_type_hint(charset_type, is_return=False), "str")
        self.assertEqual(gen.python_type_hint(charset_type, is_return=True), "str")

        compiled = _find_compiled_sdk_dir()
        if compiled is not None:
            admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(compiled)
            with tempfile.TemporaryDirectory() as tmp:
                pkg_out = Path(tmp) / "pkg"
                gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)
                command_pyi = (
                    pkg_out / "turboism" / "cubism" / "command" / "__init__.pyi"
                ).read_text(encoding="utf-8")
                self.assertRegex(
                    command_pyi,
                    r"(?s)class EditorCsvEncoding\(.*?\):.*?def charset\(self\) -> str:",
                )

    def test_plugin_cli_python_ast_c_extension_and_dynamic_helper_modules(self) -> None:

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_c_ext_guard_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            manifest: dict[str, object] = {
                "format": "turboism.plugin.meta",
                "schemaVersion": 2,
                "id": "com.example.zero-perm-c-ext",
                "name": "Zero Perm C Ext Audit",
                "version": "1.0.0",
                "language": "py",
                "entry": "main.py",
                "permissions": [],
            }

            # Every newly added high-risk stdlib / C-extension module must produce non-empty
            # findings, undeclaredCapabilities, and strict_preflight issues across import,
            # from-import, and variable alias propagation forms.
            module_cases: tuple[tuple[str, str, str, str, str], ...] = (
                (
                    "pydoc",
                    "locate",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "pkgutil",
                    "resolve_name",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "_pickle",
                    "loads",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "_imp",
                    "create_builtin",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "_frozen_importlib",
                    "import_module",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "_frozen_importlib_external",
                    "SourceFileLoader",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                (
                    "zipimport",
                    "zipimporter",
                    "dynamic_loading_or_reflection",
                    "turboism.host.unsafe",
                    "high",
                ),
                ("_socket", "socket", "network_io", "turboism.network.fetch", "medium"),
                (
                    "_ssl",
                    "_create_stdlib_context",
                    "network_io",
                    "turboism.network.fetch",
                    "medium",
                ),
                ("_sqlite3", "connect", "filesystem_io", "turboism.file.read", "medium"),
                ("_lzma", "LZMADecompressor", "filesystem_io", "turboism.file.read", "medium"),
                ("_bz2", "BZ2Decompressor", "filesystem_io", "turboism.file.read", "medium"),
                ("_codecs", "lookup", "filesystem_io", "turboism.file.read", "medium"),
                ("_dbm", "open", "filesystem_io", "turboism.file.read", "medium"),
                ("_gdbm", "open", "filesystem_io", "turboism.file.read", "medium"),
                (
                    "_multiprocessing",
                    "SemLock",
                    "process_execution",
                    "turboism.process.run",
                    "high",
                ),
            )

            for mod_name, member_name, expected_cat, expected_perm, expected_risk in module_cases:
                variants = (
                    f"import {mod_name}\n",
                    f"from {mod_name} import {member_name}\n",
                    f"import {mod_name} as aliased_mod\nref = aliased_mod\nref.{member_name}()\n",
                )
                for variant_src in variants:
                    with self.subTest(module=mod_name, source=variant_src.strip()):
                        issues, report = cli._audit_python_sources(
                            manifest,
                            {"main.py": variant_src.encode("utf-8")},
                            strict_preflight=True,
                        )
                        self.assertGreater(len(issues), 0)
                        self.assertGreater(len(report["findings"]), 0)
                        self.assertIn(expected_cat, report["undeclaredCapabilities"])
                        self.assertTrue(
                            any(expected_perm in issue.message for issue in issues),
                            f"Expected permission {expected_perm} in issues for {mod_name}: {issues}",
                        )
                        self.assertEqual(report["riskLevel"], expected_risk)
                        self.assertTrue(
                            any(
                                f["category"] == expected_cat and not f["declaredPermissionMatched"]
                                for f in report["findings"]
                            ),
                            f"Missing expected finding for {mod_name}: {report['findings']}",
                        )

            # _operator.attrgetter: direct access, from-import, alias propagation,
            # wildcard import, and indirect container iteration.
            operator_cases = (
                'import _operator\n_operator.attrgetter("system")\n',
                'from _operator import attrgetter\nattrgetter("system")\n',
                'import _operator as op\nref = op\nref.attrgetter("system")\n',
                'from _operator import *\nattrgetter("system")\n',
                'import _operator\nfor m in [_operator]:\n    m.attrgetter("system")\n',
            )
            for op_src in operator_cases:
                with self.subTest(operator_case=op_src.strip()):
                    issues, report = cli._audit_python_sources(
                        manifest,
                        {"main.py": op_src.encode("utf-8")},
                        strict_preflight=True,
                    )
                    self.assertGreater(len(issues), 0)
                    self.assertGreater(len(report["findings"]), 0)
                    self.assertIn("dynamic_loading_or_reflection", report["undeclaredCapabilities"])
                    self.assertEqual(report["riskLevel"], "high")

            # Combined zero-permission plugin importing all 15+ newly added modules.
            combined_src = (
                "import pydoc, pkgutil, _socket, _ssl, _pickle, _imp, "
                "_frozen_importlib, _frozen_importlib_external, zipimport, "
                "_sqlite3, _lzma, _bz2, _codecs, _dbm, _gdbm, _multiprocessing, _operator\n"
                '_operator.attrgetter("system")\n'
            )
            combined_issues, combined_report = cli._audit_python_sources(
                manifest,
                {"main.py": combined_src.encode("utf-8")},
                strict_preflight=True,
            )
            self.assertGreater(len(combined_issues), 0)
            self.assertGreater(len(combined_report["findings"]), 0)
            self.assertEqual(combined_report["riskLevel"], "high")
            self.assertEqual(
                set(combined_report["undeclaredCapabilities"]),
                {
                    "dynamic_loading_or_reflection",
                    "filesystem_io",
                    "network_io",
                    "process_execution",
                },
            )

            # Stdlib C-extension alignment guard: every monitored public module in
            # python-ast-rules.json must stay paired with its CPython C-extension counterpart.
            rules_path = ROOT / "scripts" / "python_sdk_template" / "python-ast-rules.json"
            rules = json.loads(rules_path.read_text(encoding="utf-8"))["rules"]
            alignment_pairs: tuple[tuple[str, str, tuple[str, ...]], ...] = (
                ("processModules", "subprocess", ("_posixsubprocess",)),
                ("processModules", "multiprocessing", ("_multiprocessing",)),
                ("ioLikeModules", "io", ("_io",)),
                ("nativeUnsafeModules", "ctypes", ("_ctypes",)),
                ("networkModules", "socket", ("_socket",)),
                ("networkModules", "ssl", ("_ssl",)),
                ("filesystemModules", "codecs", ("_codecs",)),
                ("filesystemModules", "bz2", ("_bz2",)),
                ("filesystemModules", "lzma", ("_lzma",)),
                ("filesystemModules", "dbm", ("_dbm", "_gdbm")),
                ("filesystemModules", "sqlite3", ("_sqlite3",)),
                ("filesystemModules", "xml.etree.ElementTree.parse", ("_elementtree.parse",)),
                ("dynamicModules", "pickle", ("_pickle",)),
                (
                    "dynamicModules",
                    "importlib",
                    ("_imp", "_frozen_importlib", "_frozen_importlib_external", "zipimport"),
                ),
                ("dynamicModules", "operator.attrgetter", ("_operator.attrgetter",)),
                ("dynamicModules", "operator.methodcaller", ("_operator.methodcaller",)),
                ("sensitiveWildcardExtraModules", "operator", ("_operator",)),
                ("partialSensitiveModules", "operator", ("_operator",)),
            )
            for rule_key, public_mod, c_ext_mods in alignment_pairs:
                entries = set(rules[rule_key])
                self.assertIn(public_mod, entries, f"{public_mod} missing from rules.{rule_key}")
                for c_ext_mod in c_ext_mods:
                    self.assertIn(
                        c_ext_mod,
                        entries,
                        f"C-extension counterpart {c_ext_mod} for {public_mod} missing from rules.{rule_key}",
                    )

            # Benign pure-computation zero-permission plugin must remain zero-false-positive.
            benign_src = (
                "import math\n"
                "import json\n"
                "import re\n"
                "import _operator\n"
                "def compute(x: float) -> str:\n"
                "    val = _operator.add(math.floor(x), 1)\n"
                "    return json.dumps({'ok': bool(re.match(r'^\\d+$', str(val)))})\n"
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
