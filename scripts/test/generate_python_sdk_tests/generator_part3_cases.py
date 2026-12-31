"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import importlib
import importlib.util
import io
import subprocess
import sys
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ROOT,
    Attributes,
    FieldInfo,
    MethodInfo,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.generator_base import _GeneratePythonSdkBase


class GeneratePythonSdkPart3Test(_GeneratePythonSdkBase):
    def test_javadoc_extractor_and_python_docstring_emission_determinism(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        sdk_src_dir = ROOT / "sdk" / "src" / "main" / "java"
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")
        if not sdk_src_dir.is_dir():
            self.skipTest("SDK source directory not found")

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            cat_path_1 = tmp_path / "catalog1.json"
            cat_path_2 = tmp_path / "catalog2.json"
            catalog_1 = gen.extract_javadoc_catalog(sdk_src_dir, cat_path_1)
            catalog_2 = gen.extract_javadoc_catalog(sdk_src_dir, cat_path_2)
            self.assertEqual(cat_path_1.read_bytes(), cat_path_2.read_bytes())
            self.assertEqual(catalog_1, catalog_2)
            self.assertGreaterEqual(len(catalog_1["packages"]), 70)
            self.assertGreaterEqual(len(catalog_1["types"]), 1000)
            self.assertGreaterEqual(len(catalog_1["methods"]), 800)

            admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
            pkg_1 = tmp_path / "pkg1"
            pkg_2 = tmp_path / "pkg2"
            gen.render_python_sdk_package(
                admitted, members, constants_by_owner, pkg_1, javadoc_catalog=catalog_1
            )
            gen.render_python_sdk_package(
                admitted, members, constants_by_owner, pkg_2, javadoc_catalog=catalog_2
            )

            files_1 = sorted(p.relative_to(pkg_1) for p in pkg_1.rglob("*") if p.is_file())
            files_2 = sorted(p.relative_to(pkg_2) for p in pkg_2.rglob("*") if p.is_file())
            self.assertEqual(files_1, files_2)

            mod_total = mod_doc = cls_total = cls_doc = fn_total = fn_doc = 0
            for rel in files_1:
                b1 = (pkg_1 / rel).read_bytes()
                b2 = (pkg_2 / rel).read_bytes()
                self.assertEqual(b1, b2, f"Non-deterministic output for {rel}")
                if rel.suffix not in (".py", ".pyi") or rel.name == "_runtime.py":
                    continue
                tree = ast.parse(b1.decode("utf-8"), filename=str(rel))
                mod_total += 1
                if ast.get_docstring(tree):
                    mod_doc += 1
                for node in ast.walk(tree):
                    if isinstance(node, ast.ClassDef):
                        cls_total += 1
                        if ast.get_docstring(node):
                            cls_doc += 1
                    elif isinstance(node, ast.FunctionDef) and not node.name.startswith("_"):
                        fn_total += 1
                        if ast.get_docstring(node):
                            fn_doc += 1

            self.assertEqual(
                mod_doc,
                mod_total,
                "Every generated Python module/.pyi should have a docstring",
            )
            self.assertEqual(
                cls_doc,
                cls_total,
                "Every generated Python class/.pyi should have a docstring",
            )
            self.assertGreater(fn_doc / max(fn_total, 1), 0.95)

    def test_dispatch_table_hash_and_canonical_keys_emitted_in_java_and_python(
        self,
    ) -> None:
        m_ctor = _make_member(0, "dev/turboism/sdk/Sample", "<init>", "()V", is_constructor=True)
        m_inst = _make_member(1, "dev/turboism/sdk/Sample", "getValue", "()I")
        m_field = gen.AdmittedMember(
            method_id=2,
            owner_internal="dev/turboism/sdk/Sample",
            owner_binary="dev.turboism.sdk.Sample",
            owner_java="dev.turboism.sdk.Sample",
            owner_is_interface=False,
            name="ITEMS",
            snake_name="ITEMS",
            descriptor="Ljava/util/List;",
            is_static=True,
            is_constructor=False,
            params=[],
            param_names=[],
            return_type=gen.parse_type("Ljava/util/List;")[0],
            requires_ui_thread=False,
            is_field_getter=True,
            is_read_only=True,
        )
        members = [m_ctor, m_inst, m_field]
        self.assertEqual(gen.canonical_member_key(m_ctor), "dev.turboism.sdk.Sample#<init>:()V:M")
        self.assertEqual(gen.canonical_member_key(m_inst), "dev.turboism.sdk.Sample#getValue:()I:M")
        self.assertEqual(
            gen.canonical_member_key(m_field),
            "dev.turboism.sdk.Sample#ITEMS:Ljava/util/List;:F",
        )

        h1 = gen.compute_dispatch_table_hash(members)
        h2 = gen.compute_dispatch_table_hash(members)
        self.assertEqual(h1, h2)
        self.assertEqual(len(h1), 64)

        # Inserting an earlier alphabetical method shifts indices and changes the hash
        m_added = _make_member(0, "dev/turboism/sdk/Alpha", "ping", "()V")
        shifted_hash = gen.compute_dispatch_table_hash([m_added, *members])
        self.assertNotEqual(h1, shifted_hash)

        cls = _make_class("dev/turboism/sdk/Sample")
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            java_out = tmp_path / "GeneratedSdkDispatcher.java"
            pkg_out = tmp_path / "pkg"
            gen.render_java_dispatcher([cls], members, java_out)
            gen.render_python_sdk_package([cls], members, {}, pkg_out)

            java_src = java_out.read_text(encoding="utf-8")
            self.assertIn(f'public static final String TABLE_HASH = "{h1}";', java_src)
            self.assertIn("public String tableHash()", java_src)
            self.assertIn("public int resolveMethodIdByKey(final String memberKey)", java_src)
            self.assertIn('map.put("dev.turboism.sdk.Sample#<init>:()V:M", 0);', java_src)
            self.assertIn('map.put("dev.turboism.sdk.Sample#getValue:()I:M", 1);', java_src)
            self.assertIn(
                'map.put("dev.turboism.sdk.Sample#ITEMS:Ljava/util/List;:F", 2);',
                java_src,
            )

            dispatch_mod_path = pkg_out / "turboism" / "_dispatch_table.py"
            self.assertTrue(dispatch_mod_path.is_file())
            ns: dict[str, object] = {}
            exec(dispatch_mod_path.read_text(encoding="utf-8"), ns, ns)  # noqa: S102
            self.assertEqual(ns["TABLE_HASH"], h1)
            self.assertEqual(
                ns["MEMBER_KEYS"],
                (
                    "dev.turboism.sdk.Sample#<init>:()V:M",
                    "dev.turboism.sdk.Sample#getValue:()I:M",
                    "dev.turboism.sdk.Sample#ITEMS:Ljava/util/List;:F",
                ),
            )
            sdk_files = (pkg_out / "sdk-files.txt").read_text(encoding="utf-8").splitlines()
            self.assertIn("turboism/_dispatch_table.py", sdk_files)

    def test_forbidden_param_types_checked_transitively_with_cycle_guard(self) -> None:
        direct_path = _make_class(
            "dev/turboism/sdk/DirectPathRecord",
            is_record=True,
            record_components=[("audioFile", "Ljava/nio/file/Path;")],
        )
        nested_path = _make_class(
            "dev/turboism/sdk/NestedPathRecord",
            is_record=True,
            record_components=[("inner", "Ldev/turboism/sdk/DirectPathRecord;")],
        )
        list_path = _make_class(
            "dev/turboism/sdk/ListPathRecord",
            is_record=True,
            record_components=[("files", "Ljava/util/List;")],
        )
        list_path.attributes.record_components[
            0
        ].attributes.signature = "Ljava/util/List<Ljava/nio/file/Path;>;"
        safe_record = _make_class(
            "dev/turboism/sdk/SafeRecord",
            is_record=True,
            record_components=[("name", "Ljava/lang/String;")],
        )
        cycle_a = _make_class(
            "dev/turboism/sdk/CycleA",
            is_record=True,
            record_components=[("b", "Ldev/turboism/sdk/CycleB;")],
        )
        cycle_b = _make_class(
            "dev/turboism/sdk/CycleB",
            is_record=True,
            record_components=[("a", "Ldev/turboism/sdk/CycleA;")],
        )
        cycle_bad = _make_class(
            "dev/turboism/sdk/CycleBad",
            is_record=True,
            record_components=[
                ("selfRef", "Ldev/turboism/sdk/CycleBad;"),
                ("path", "Ljava/nio/file/Path;"),
            ],
        )
        all_classes = [
            direct_path,
            nested_path,
            list_path,
            safe_record,
            cycle_a,
            cycle_b,
            cycle_bad,
        ]
        by_name = {c.name: c for c in all_classes}

        self.assertFalse(gen.descriptor_allowed_for_record(direct_path, all_classes))
        self.assertFalse(gen.descriptor_allowed_for_record(nested_path, all_classes))
        self.assertFalse(gen.descriptor_allowed_for_record(list_path, all_classes))
        self.assertFalse(gen.descriptor_allowed_for_record(cycle_bad, all_classes))
        self.assertTrue(gen.descriptor_allowed_for_record(safe_record, all_classes))
        self.assertTrue(gen.descriptor_allowed_for_record(cycle_a, all_classes))

        self.assertFalse(gen.descriptor_allowed("(Ldev/turboism/sdk/DirectPathRecord;)V", by_name))
        self.assertFalse(gen.descriptor_allowed("(Ldev/turboism/sdk/NestedPathRecord;)V", by_name))
        self.assertFalse(gen.descriptor_allowed("(Ldev/turboism/sdk/ListPathRecord;)V", by_name))
        self.assertFalse(gen.descriptor_allowed("(Ldev/turboism/sdk/CycleBad;)V", by_name))
        self.assertTrue(gen.descriptor_allowed("(Ldev/turboism/sdk/SafeRecord;)V", by_name))
        self.assertTrue(gen.descriptor_allowed("(Ldev/turboism/sdk/CycleA;)V", by_name))

        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is not None:
            admitted, members, _consts, sdk_by_name = gen.collect_sdk_model(sdk_dir)
            bake_req = sdk_by_name["dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeRequest"]
            user_file_req = sdk_by_name[
                "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest"
            ]
            self.assertFalse(gen.descriptor_allowed_for_record(bake_req, admitted))
            self.assertTrue(gen.descriptor_allowed_for_record(user_file_req, admitted))
            kinds = gen._classify_admitted_classes(admitted)
            self.assertEqual(kinds[bake_req.name], "rec")
            self.assertEqual(kinds[user_file_req.name], "rec")
            bake_members = [
                m
                for m in members
                if m.owner_internal == "dev/turboism/sdk/cubism/model/CubismModel"
                and m.name == "bakeMotionSync"
            ]
            self.assertEqual(len(bake_members), 1)
            self.assertEqual(
                bake_members[0].params[0].internal_name,
                "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest",
            )
            track_bake_req = sdk_by_name[
                "dev/turboism/sdk/cubism/model/MotionSyncSettings$TrackBakeRequest"
            ]
            user_track_bake_req = sdk_by_name[
                "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileTrackBakeRequest"
            ]
            self.assertFalse(gen.descriptor_allowed_for_record(track_bake_req, admitted))
            self.assertTrue(gen.descriptor_allowed_for_record(user_track_bake_req, admitted))
            self.assertNotIn(track_bake_req.name, kinds)
            self.assertEqual(kinds[user_track_bake_req.name], "rec")
            track_bake_members = [
                m
                for m in members
                if m.owner_internal == "dev/turboism/sdk/cubism/model/AnimationTrack"
                and m.name == "bakeMotionSyncAsync"
            ]
            self.assertEqual(len(track_bake_members), 1)
            self.assertEqual(
                track_bake_members[0].params[0].internal_name,
                "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileTrackBakeRequest",
            )

    def test_value_type_receivers_typed_enums_and_exception_field_accessors(
        self,
    ) -> None:
        enum_cls = _make_class(
            "dev/turboism/sdk/demo/DemoCommand",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_ENUM | ACC_FINAL,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name=c,
                    descriptor="Ldev/turboism/sdk/demo/DemoCommand;",
                    attributes=Attributes(),
                    declaration_index=idx,
                )
                for idx, c in enumerate(("COPY", "PASTE"))
            ],
        )
        rec_cls = _make_class(
            "dev/turboism/sdk/demo/DemoRequest",
            is_record=True,
            record_components=[("title", "Ljava/lang/String;"), ("cancellable", "Z")],
        )
        exc_cls = _make_class(
            "dev/turboism/sdk/demo/DemoServiceException",
            super_name="java/lang/Exception",
        )
        nested_code_enum = _make_class(
            "dev/turboism/sdk/demo/DemoOpException$Code",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_ENUM | ACC_FINAL,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name=c,
                    descriptor="Ldev/turboism/sdk/demo/DemoOpException$Code;",
                    attributes=Attributes(),
                    declaration_index=idx,
                )
                for idx, c in enumerate(("COMMITTED", "FAILED"))
            ],
        )
        op_exc_cls = _make_class(
            "dev/turboism/sdk/demo/DemoOpException",
            super_name="java/lang/RuntimeException",
        )
        generic_exc_cls = _make_class(
            "dev/turboism/sdk/demo/DemoGenericException",
            super_name="java/lang/RuntimeException",
        )

        members = [
            _make_member(0, "dev/turboism/sdk/demo/DemoCommand", "id", "()Ljava/lang/String;"),
            _make_member(
                1,
                "dev/turboism/sdk/demo/DemoCommand",
                "supports",
                "(Ljava/lang/String;)Z",
            ),
            _make_member(2, "dev/turboism/sdk/demo/DemoCommand", "supports", "(I)Z"),
            _make_member(3, "dev/turboism/sdk/demo/DemoRequest", "isCancellable", "()Z"),
            _make_member(
                4,
                "dev/turboism/sdk/demo/DemoRequest",
                "withTitle",
                "(Ljava/lang/String;)Ldev/turboism/sdk/demo/DemoRequest;",
            ),
            _make_member(
                5,
                "dev/turboism/sdk/demo/DemoServiceException",
                "code",
                "()Ljava/lang/String;",
            ),
            _make_member(
                6,
                "dev/turboism/sdk/demo/DemoServiceException",
                "message",
                "()Ljava/lang/String;",
            ),
            _make_member(
                7,
                "dev/turboism/sdk/demo/DemoOpException",
                "code",
                "()Ldev/turboism/sdk/demo/DemoOpException$Code;",
            ),
            _make_member(
                8,
                "dev/turboism/sdk/demo/DemoOpException",
                "committedReference",
                "()Ljava/util/Optional;",
            ),
        ]
        classes = [
            enum_cls,
            rec_cls,
            exc_cls,
            op_exc_cls,
            nested_code_enum,
            generic_exc_cls,
        ]

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(classes, members, {}, pkg_out)

            demo_py = (pkg_out / "turboism" / "demo" / "__init__.py").read_text(encoding="utf-8")
            self.assertIn(
                'DemoCommand.COPY = DemoCommand("dev.turboism.sdk.demo.DemoCommand", "COPY")',
                demo_py,
            )
            self.assertIn('return self._sdk_fields.get("code")', demo_py)
            self.assertIn('return self._sdk_fields.get("message", str(self))', demo_py)
            self.assertIn('return self._sdk_fields.get("committed_reference")', demo_py)

            # Execute generated package against the real _runtime.py template
            saved_mods = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_mods):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                rt = importlib.import_module("turboism._runtime")
                demo = importlib.import_module("turboism.demo")

                # Typed enum constants are instances of their own SdkEnum subclass
                self.assertIsInstance(demo.DemoCommand.COPY, demo.DemoCommand)
                self.assertIsInstance(demo.DemoCommand.COPY, rt.SdkEnum)
                self.assertIsInstance(
                    demo.DemoOpException.Code.COMMITTED, demo.DemoOpException.Code
                )
                self.assertEqual(demo.DemoCommand.COPY, demo.DemoCommand.COPY)
                self.assertEqual(demo.DemoCommand.COPY, "COPY")
                self.assertEqual(
                    hash(demo.DemoCommand.COPY),
                    hash(rt.SdkEnumValue("dev.turboism.sdk.demo.DemoCommand", "COPY")),
                )

                # Wire round-trip and value-receiver RPC dispatch
                calls: list[tuple[str, tuple[object, ...]]] = []

                class _FakeConn:
                    def to_wire(self, val: object) -> object:
                        return rt.BridgeConnection.to_wire(self, val)  # type: ignore[arg-type]

                    def from_wire(self, raw: object) -> object:
                        return rt.BridgeConnection.from_wire(self, raw)  # type: ignore[arg-type]

                    def invoke_method(
                        self,
                        method_id: int,
                        handle_id: object,
                        args: tuple[object, ...],
                    ) -> object:
                        calls.append(("INV", (method_id, handle_id, args)))
                        return "ok-inv"

                    def invoke_overload(
                        self,
                        owner: str,
                        member: str,
                        handle_id: object,
                        args: tuple[object, ...],
                    ) -> object:
                        calls.append(("OVL", (owner, member, handle_id, args)))
                        return True

                conn = _FakeConn()
                self.assertEqual(
                    conn.to_wire(demo.DemoCommand.COPY),
                    {"$e": "dev.turboism.sdk.demo.DemoCommand", "v": "COPY"},
                )
                self.assertIs(
                    conn.from_wire({"$e": "dev.turboism.sdk.demo.DemoCommand", "v": "COPY"}),
                    demo.DemoCommand.COPY,
                )

                prev_conn = getattr(rt._THREAD_STATE, "connection", None)
                rt._THREAD_STATE.connection = conn
                try:
                    self.assertEqual(demo.DemoCommand.COPY.id(), "ok-inv")
                    self.assertEqual(
                        calls[-1],
                        (
                            "INV",
                            (
                                0,
                                {
                                    "$e": "dev.turboism.sdk.demo.DemoCommand",
                                    "v": "COPY",
                                },
                                (),
                            ),
                        ),
                    )
                    self.assertTrue(demo.DemoCommand.COPY.supports("5.0.00"))
                    self.assertEqual(
                        calls[-1],
                        (
                            "OVL",
                            (
                                "dev.turboism.sdk.demo.DemoCommand",
                                "supports",
                                {
                                    "$e": "dev.turboism.sdk.demo.DemoCommand",
                                    "v": "COPY",
                                },
                                ("5.0.00",),
                            ),
                        ),
                    )
                    req = demo.DemoRequest(title="Working", cancellable=True)
                    self.assertEqual(req.is_cancellable(), "ok-inv")
                    self.assertEqual(
                        calls[-1],
                        (
                            "INV",
                            (
                                3,
                                {
                                    "$r": "dev.turboism.sdk.demo.DemoRequest",
                                    "f": {"title": "Working", "cancellable": True},
                                },
                                (),
                            ),
                        ),
                    )
                finally:
                    rt._THREAD_STATE.connection = prev_conn

                # Hydrated exceptions: .code() method works without shadowing, generic .code property still works
                svc_exc = rt._build_sdk_exception(
                    code="SDK_CALL_FAILED",
                    msg="Service failed",
                    jtype="dev.turboism.sdk.demo.DemoServiceException",
                    fields={"code": "demo.service.err", "message": "Service failed"},
                )
                self.assertIsInstance(svc_exc, demo.DemoServiceException)
                self.assertEqual(svc_exc.code(), "demo.service.err")
                self.assertEqual(svc_exc.message(), "Service failed")
                self.assertEqual(conn.to_wire(svc_exc)["code"], "SDK_CALL_FAILED")

                op_exc = rt._build_sdk_exception(
                    code="SDK_CALL_FAILED",
                    msg="Readback failed",
                    jtype="dev.turboism.sdk.demo.DemoOpException",
                    fields={
                        "code": demo.DemoOpException.Code.COMMITTED,
                        "committed_reference": "ref-1",
                    },
                )
                self.assertIsInstance(op_exc, demo.DemoOpException)
                self.assertIs(op_exc.code(), demo.DemoOpException.Code.COMMITTED)
                self.assertEqual(op_exc.committed_reference(), "ref-1")

                gen_exc = rt._build_sdk_exception(
                    code="SCRIPT_PERMISSION_DENIED",
                    msg="Denied",
                    jtype="dev.turboism.sdk.demo.DemoGenericException",
                )
                self.assertIsInstance(gen_exc, demo.DemoGenericException)
                self.assertEqual(gen_exc.code, "SCRIPT_PERMISSION_DENIED")

                # Host-issued $p path token decoding, str compatibility, immutability, and connection scoping
                host_path = conn.from_wire({"$p": "tok-session-1", "v": "models/hero.cmo3"})
                self.assertIsInstance(host_path, str)
                self.assertEqual(host_path, "models/hero.cmo3")
                self.assertEqual(hash(host_path), hash("models/hero.cmo3"))
                self.assertEqual(conn.to_wire(host_path), {"$p": "tok-session-1"})

                with self.assertRaises(AttributeError):
                    host_path._host_path_token = "forged"  # type: ignore[misc]
                with self.assertRaises(AttributeError):
                    del host_path._host_path_token  # type: ignore[misc]

                # Plain str, pathlib.Path, and modified strings must never emit $p
                self.assertEqual(conn.to_wire("models/hero.cmo3"), "models/hero.cmo3")
                self.assertEqual(conn.to_wire(Path("models/hero.cmo3")), "models/hero.cmo3")
                self.assertEqual(conn.to_wire(host_path + ".bak"), "models/hero.cmo3.bak")
                self.assertEqual(conn.to_wire(str(host_path)), "models/hero.cmo3")

                # Plain user dicts containing reserved "$p" key must wrap in "$map"
                self.assertEqual(conn.to_wire({"$p": "forged"}), {"$map": [["$p", "forged"]]})
                self.assertEqual(conn.from_wire({"$map": [["$p", "user-val"]]}), {"$p": "user-val"})

                # Cross-connection and closed-connection _HostPathStr must degrade to plain str
                other_conn = rt.BridgeConnection(io.BytesIO(), io.BytesIO())
                self.assertEqual(other_conn.to_wire(host_path), "models/hero.cmo3")
                conn._closed = True
                try:
                    self.assertEqual(conn.to_wire(host_path), "models/hero.cmo3")
                finally:
                    conn._closed = False
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_mods)

    def test_cubism_facade_edit_read_only_and_input_stream_return_hint(self) -> None:
        self.assertIn(("dev/turboism/sdk/cubism/CubismFacade", "edit"), gen._READ_ONLY_OVERRIDES)
        edit_service_type, _ = gen.parse_type("Ldev/turboism/sdk/cubism/edit/EditSessionService;")
        self.assertTrue(
            gen.method_is_read_only(
                "dev/turboism/sdk/cubism/CubismFacade",
                "edit",
                is_static=False,
                is_ctor=False,
                return_type=edit_service_type,
                owner_is_value_type=False,
            )
        )

        stream_type, _ = gen.parse_type("Ljava/io/InputStream;")
        self.assertEqual(
            gen.python_type_hint(stream_type, is_return=False),
            "bytes | bytearray | memoryview",
        )
        self.assertEqual(gen.python_type_hint(stream_type, is_return=True), "SdkInputStream")

        out_stream_type, _ = gen.parse_type("Ljava/io/OutputStream;")
        self.assertEqual(
            gen.python_type_hint(out_stream_type, is_return=False),
            "SdkWritableStream",
        )
        self.assertEqual(
            gen.python_type_hint(out_stream_type, is_return=True),
            "SdkWritableStream",
        )

        compiled = _find_compiled_sdk_dir()
        if compiled is not None:
            admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(compiled)
            with tempfile.TemporaryDirectory() as tmp:
                pkg_out = Path(tmp) / "pkg"
                gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)
                cubism_py = (pkg_out / "turboism" / "cubism" / "__init__.py").read_text(
                    encoding="utf-8"
                )
                self.assertRegex(
                    cubism_py,
                    r"(?s)def edit\(self\) -> Any:.*?read_only=True",
                )
                backup_pyi = (
                    pkg_out / "turboism" / "cubism" / "backup" / "__init__.pyi"
                ).read_text(encoding="utf-8")
                self.assertIn("def open_stream(self) -> SdkInputStream:", backup_pyi)

    def test_enum_interface_bases_mro_and_runtime_wire_precedence(self) -> None:
        outer_iface = _make_class(
            "dev/turboism/sdk/demo/DemoOutcome",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        cancelled_enum = _make_class(
            "dev/turboism/sdk/demo/DemoOutcome$Cancelled",
            super_name="java/lang/Enum",
            interfaces=["dev/turboism/sdk/demo/DemoOutcome"],
            access=ACC_PUBLIC | ACC_ENUM | ACC_FINAL,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="INSTANCE",
                    descriptor="Ldev/turboism/sdk/demo/DemoOutcome$Cancelled;",
                    attributes=Attributes(),
                    declaration_index=0,
                )
            ],
        )
        unavailable_enum = _make_class(
            "dev/turboism/sdk/demo/DemoOutcome$Unavailable",
            super_name="java/lang/Enum",
            interfaces=["dev/turboism/sdk/demo/DemoOutcome"],
            access=ACC_PUBLIC | ACC_ENUM | ACC_FINAL,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="INSTANCE",
                    descriptor="Ldev/turboism/sdk/demo/DemoOutcome$Unavailable;",
                    attributes=Attributes(),
                    declaration_index=0,
                )
            ],
        )
        classes = [outer_iface, cancelled_enum, unavailable_enum]

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(classes, [], {}, pkg_out)

            demo_py = (pkg_out / "turboism" / "demo" / "__init__.py").read_text(encoding="utf-8")
            demo_pyi = (pkg_out / "turboism" / "demo" / "__init__.pyi").read_text(encoding="utf-8")
            ast.parse(demo_py)
            ast.parse(demo_pyi)
            self.assertIn("class _Nested__DemoOutcome__Cancelled(SdkEnum, DemoOutcome):", demo_py)
            self.assertIn("    class Cancelled(SdkEnum, DemoOutcome):", demo_pyi)

            saved_mods = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_mods):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                rt = importlib.import_module("turboism._runtime")
                demo = importlib.import_module("turboism.demo")

                inst = demo.DemoOutcome.Cancelled.INSTANCE
                self.assertIsInstance(inst, rt.SdkEnum)
                self.assertIsInstance(inst, demo.DemoOutcome.Cancelled)
                self.assertIsInstance(inst, demo.DemoOutcome)
                mro = demo.DemoOutcome.Cancelled.__mro__
                self.assertLess(mro.index(rt.SdkEnum), mro.index(demo.DemoOutcome))
                self.assertLess(mro.index(rt.SdkEnum), mro.index(rt.SdkObject))

                # BridgeConnection.to_wire must emit $e (not $h) even though DemoOutcome inherits SdkObject
                conn = object.__new__(rt.BridgeConnection)
                conn._handle_lock = rt.threading.Lock()
                conn._handle_proxies = rt.weakref.WeakValueDictionary()
                conn.enqueue_release = lambda _hid: None  # type: ignore[method-assign]

                wire = rt.BridgeConnection.to_wire(conn, inst)
                self.assertEqual(
                    wire,
                    {
                        "$e": "dev.turboism.sdk.demo.DemoOutcome$Cancelled",
                        "v": "INSTANCE",
                    },
                )
                self.assertIs(rt.BridgeConnection.from_wire(conn, wire), inst)

                # Remote handle guards must exclude SdkEnum instances and subclasses
                self.assertFalse(rt._contains_uncommitted_tx_ref(inst))
                with self.assertRaises(TypeError):
                    rt._extract_handle(inst)

                # Unavailable sentinel sent as $h must not instantiate an uninitialized SdkEnum subclass
                sentinel = rt.BridgeConnection.from_wire(
                    conn,
                    {"$h": 77, "$t": "dev.turboism.sdk.demo.DemoOutcome$Unavailable"},
                )
                self.assertIsInstance(sentinel, rt.SdkObject)
                self.assertNotIsInstance(sentinel, rt.SdkEnum)
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_mods)

    def test_parameter_name_extraction_bytecode_and_javadoc_fallback(self) -> None:
        # Unit check for sanitize_param_names precedence, keyword escaping, and deduplication
        m_with_params = MethodInfo(
            access=ACC_PUBLIC,
            name="transfer",
            descriptor="(Ljava/lang/String;Ljava/lang/String;I)V",
            attributes=Attributes(
                method_parameters=[("from", 0), ("targetId", 0), ("targetId", 0)]
            ),
        )
        self.assertEqual(
            gen.sanitize_param_names(
                m_with_params, 3, fallback_names=["ignoredA", "ignoredB", "ignoredC"]
            ),
            ["from_", "target_id", "target_id_2"],
        )

        m_without_params = MethodInfo(
            access=ACC_PUBLIC,
            name="transfer",
            descriptor="(Ljava/lang/String;I)V",
            attributes=Attributes(),
        )
        self.assertEqual(
            gen.sanitize_param_names(m_without_params, 2, fallback_names=["modelId", "class"]),
            ["model_id", "class_"],
        )
        self.assertEqual(
            gen.sanitize_param_names(m_without_params, 2, fallback_names=None),
            ["arg_0", "arg_1"],
        )

        # Real javac compilation with and without -parameters
        java_src = """package dev.turboism.sdk.demo;
/** Demo service for parameter name extraction. */
public interface ParamService {
    /**
     * Transfers data between models.
     *
     * @param sourceModelId the source model ID
     * @param from the starting index
     */
    void transfer(String sourceModelId, int from);
}
"""
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            src_root = tmp_path / "src"
            java_file = src_root / "dev" / "turboism" / "sdk" / "demo" / "ParamService.java"
            java_file.parent.mkdir(parents=True)
            java_file.write_text(java_src, encoding="utf-8")

            cls_with_params = tmp_path / "classes_with_params"
            cls_without_params = tmp_path / "classes_without_params"
            cls_with_params.mkdir()
            cls_without_params.mkdir()

            subprocess.run(
                [
                    "javac",
                    "--release",
                    "17",
                    "-parameters",
                    "-d",
                    str(cls_with_params),
                    str(java_file),
                ],
                check=True,
                capture_output=True,
                text=True,
            )
            subprocess.run(
                [
                    "javac",
                    "--release",
                    "17",
                    "-d",
                    str(cls_without_params),
                    str(java_file),
                ],
                check=True,
                capture_output=True,
                text=True,
            )

            catalog = gen.extract_javadoc_catalog(src_root)

            # With -parameters: extracted directly from bytecode without needing javadoc_catalog
            _cls1, members_bytecode, _c1, _b1 = gen.collect_sdk_model(cls_with_params)
            transfer_bc = next(m for m in members_bytecode if m.name == "transfer")
            self.assertEqual(transfer_bc.param_names, ["source_model_id", "from_"])

            # Without -parameters and without catalog: falls back to synthetic arg_N
            _cls2, members_no_cat, _c2, _b2 = gen.collect_sdk_model(cls_without_params)
            transfer_no_cat = next(m for m in members_no_cat if m.name == "transfer")
            self.assertEqual(transfer_no_cat.param_names, ["arg_0", "arg_1"])

            # Without -parameters but with javadoc_catalog: falls back to Javadoc paramNames
            _cls3, members_fallback, _c3, _b3 = gen.collect_sdk_model(
                cls_without_params,
                javadoc_catalog=catalog,
            )
            transfer_fb = next(m for m in members_fallback if m.name == "transfer")
            self.assertEqual(transfer_fb.param_names, ["source_model_id", "from_"])
