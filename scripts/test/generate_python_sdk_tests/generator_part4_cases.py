"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import inspect
import json
import tempfile
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    Attributes,
    FieldInfo,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.generator_base import _GeneratePythonSdkBase


class GeneratePythonSdkPart4Test(_GeneratePythonSdkBase):
    def test_same_arity_same_name_overload_docstrings_isolated(self) -> None:
        svc = _make_class("dev/turboism/sdk/demo/LookupService")
        param_id = _make_class("dev/turboism/sdk/demo/ParamId")
        part_id = _make_class("dev/turboism/sdk/demo/PartId")
        admitted = [svc, param_id, part_id]

        members = [
            _make_member(
                0,
                svc.name,
                "find",
                "(Ldev/turboism/sdk/demo/ParamId;)Ljava/lang/String;",
                param_names=["id"],
            ),
            _make_member(
                1,
                svc.name,
                "find",
                "(Ldev/turboism/sdk/demo/PartId;)Ljava/lang/String;",
                param_names=["id"],
            ),
        ]
        catalog = {
            "packages": {},
            "types": {},
            "methods": {
                svc.name: {
                    "find": [
                        {
                            "arity": 1,
                            "paramNames": ["id"],
                            "paramTypes": ["ParamId"],
                            "summary": "Finds a parameter by ParamId.",
                            "description": "Finds a parameter by ParamId.",
                            "params": {"id": "the parameter identifier"},
                            "returns": "the parameter label",
                            "throws": [],
                            "deprecated": "",
                        },
                        {
                            "arity": 1,
                            "paramNames": ["id"],
                            "paramTypes": ["PartId"],
                            "summary": "Finds a part by PartId.",
                            "description": "Finds a part by PartId.",
                            "params": {"id": "the part identifier"},
                            "returns": "the part label",
                            "throws": [],
                            "deprecated": "",
                        },
                    ]
                }
            },
            "fields": {},
        }

        admitted_by_name = {c.name: c for c in admitted}
        kinds = gen._classify_admitted_classes(admitted)
        emitted_bases = gen.compute_emitted_bases(admitted, admitted_by_name, kinds)
        _py_code, pyi_code = gen.render_module_files(
            "demo",
            admitted,
            [],
            {},
            {svc.name: members},
            {},
            admitted_by_name,
            kinds,
            emitted_bases,
            javadoc_catalog=catalog,
        )
        tree = ast.parse(pyi_code)
        svc_cls = next(
            n for n in tree.body if isinstance(n, ast.ClassDef) and n.name == "LookupService"
        )
        find_stubs = [
            n for n in svc_cls.body if isinstance(n, ast.FunctionDef) and n.name == "find"
        ]
        self.assertEqual(len(find_stubs), 2)

        by_type = {
            ast.unparse(fn.args.args[1].annotation): ast.get_docstring(fn) or ""
            for fn in find_stubs
            if fn.args.args[1].annotation is not None
        }
        self.assertIn("Finds a parameter by ParamId.", by_type["ParamId"])
        self.assertIn("id: the parameter identifier", by_type["ParamId"])
        self.assertNotIn("Finds a part by PartId.", by_type["ParamId"])

        self.assertIn("Finds a part by PartId.", by_type["PartId"])
        self.assertIn("id: the part identifier", by_type["PartId"])
        self.assertNotIn("Finds a parameter by ParamId.", by_type["PartId"])

    def test_field_and_enum_constant_attribute_docstrings(self) -> None:
        enum_cls = _make_class(
            "dev/turboism/sdk/demo/RenderMode",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_ENUM | ACC_FINAL,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="FAST",
                    descriptor="Ldev/turboism/sdk/demo/RenderMode;",
                    attributes=Attributes(),
                    declaration_index=0,
                ),
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="LEGACY",
                    descriptor="Ldev/turboism/sdk/demo/RenderMode;",
                    attributes=Attributes(),
                    declaration_index=1,
                ),
            ],
        )
        const_cls = _make_class("dev/turboism/sdk/demo/Permissions")
        str_type, _ = gen.parse_type("Ljava/lang/String;")
        constants_by_owner = {
            const_cls.name: [
                gen.AdmittedConstant(
                    owner_internal=const_cls.name,
                    name="READ_MODEL",
                    python_name="READ_MODEL",
                    descriptor="Ljava/lang/String;",
                    jvm_type=str_type,
                    literal_expr="'turboism.model.read'",
                    method_id=None,
                ),
                gen.AdmittedConstant(
                    owner_internal=const_cls.name,
                    name="from",
                    python_name="from_",
                    descriptor="Ljava/lang/String;",
                    jvm_type=str_type,
                    literal_expr=None,
                    method_id=42,
                ),
            ]
        }
        catalog = {
            "packages": {},
            "types": {},
            "methods": {},
            "fields": {
                enum_cls.name: {
                    "FAST": {
                        "summary": "Fast preview rendering mode.",
                        "description": "Fast preview rendering mode.",
                        "deprecated": "",
                    },
                    "LEGACY": {
                        "summary": "Legacy renderer.",
                        "description": "Legacy renderer.",
                        "deprecated": "Use FAST instead.",
                    },
                },
                const_cls.name: {
                    "READ_MODEL": {
                        "summary": "Grants read access to active models.",
                        "description": "Grants read access to active models.",
                        "deprecated": "",
                    },
                    "from": {
                        "summary": "Reserved-keyword constant name test.",
                        "description": "Reserved-keyword constant name test.",
                        "deprecated": "Use READ_MODEL instead.",
                    },
                },
            },
        }
        admitted = [enum_cls, const_cls]
        admitted_by_name = {c.name: c for c in admitted}
        kinds = gen._classify_admitted_classes(admitted)
        emitted_bases = gen.compute_emitted_bases(admitted, admitted_by_name, kinds)
        py_code, pyi_code = gen.render_module_files(
            "demo",
            admitted,
            [],
            {},
            {},
            constants_by_owner,
            admitted_by_name,
            kinds,
            emitted_bases,
            javadoc_catalog=catalog,
        )

        def _extract_attr_docs(code: str, class_name: str) -> dict[str, str]:
            tree = ast.parse(code)
            cls_node = next(
                n for n in tree.body if isinstance(n, ast.ClassDef) and n.name == class_name
            )
            docs: dict[str, str] = {}
            for idx, stmt in enumerate(cls_node.body):
                target_name: str | None = None
                if isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name):
                    target_name = stmt.target.id
                elif (
                    isinstance(stmt, ast.Assign)
                    and len(stmt.targets) == 1
                    and isinstance(stmt.targets[0], ast.Name)
                ):
                    target_name = stmt.targets[0].id
                if target_name is not None and idx + 1 < len(cls_node.body):
                    nxt = cls_node.body[idx + 1]
                    if (
                        isinstance(nxt, ast.Expr)
                        and isinstance(nxt.value, ast.Constant)
                        and isinstance(nxt.value.value, str)
                    ):
                        docs[target_name] = inspect.cleandoc(nxt.value.value)
            return docs

        for code in (py_code, pyi_code):
            enum_docs = _extract_attr_docs(code, "RenderMode")
            self.assertEqual(enum_docs["FAST"], "Fast preview rendering mode.")
            self.assertIn("Legacy renderer.", enum_docs["LEGACY"])
            self.assertIn("Deprecated:\n    Use FAST instead.", enum_docs["LEGACY"])

            const_docs = _extract_attr_docs(code, "Permissions")
            self.assertEqual(const_docs["READ_MODEL"], "Grants read access to active models.")
            self.assertIn("Reserved-keyword constant name test.", const_docs["from_"])
            self.assertIn("Deprecated:\n    Use READ_MODEL instead.", const_docs["from_"])

    def test_expression_pose_preview_is_mutating_and_save_to_exposes_user_file_handle_only(
        self,
    ) -> None:
        owner = "dev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService"
        _params, preview_ret = gen.parse_method_descriptor(
            "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;"
        )
        self.assertFalse(
            gen.method_is_read_only(owner, "previewExpression", False, False, preview_ret, False)
        )

        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled SDK classes not found; run :sdk:classes first.")
        _admitted, members, _constants, _by_name = gen.collect_sdk_model(sdk_dir)
        by_member = [m for m in members if m.owner_internal == owner]

        save_expr_entries = [m for m in by_member if m.name == "saveExpressionTo"]
        self.assertEqual(len(save_expr_entries), 1)
        self.assertEqual(
            [p.internal_name for p in save_expr_entries[0].params],
            ["java/lang/String", "dev/turboism/sdk/ui/UserFileHandle"],
        )
        self.assertFalse(save_expr_entries[0].is_read_only)

        save_pose_entries = [m for m in by_member if m.name == "savePoseTo"]
        self.assertEqual(len(save_pose_entries), 1)
        self.assertEqual(
            [p.internal_name for p in save_pose_entries[0].params],
            ["dev/turboism/sdk/ui/UserFileHandle"],
        )
        self.assertFalse(save_pose_entries[0].is_read_only)

        preview_entries = [m for m in by_member if m.name == "previewExpression"]
        self.assertEqual(len(preview_entries), 1)
        self.assertFalse(preview_entries[0].is_read_only)

    def test_forbids_ui_thread_classification_and_bitset_generation(self) -> None:
        model_owner = "dev/turboism/sdk/cubism/model/CubismModel"
        self.assertTrue(gen.method_forbids_ui_thread(model_owner, "bakeMotionSync", False, False))
        self.assertFalse(gen.method_requires_ui_thread(model_owner, "bakeMotionSync", False, False))
        self.assertTrue(gen.method_forbids_ui_thread(model_owner, "bakePhysics", False, False))
        self.assertFalse(gen.method_requires_ui_thread(model_owner, "bakePhysics", False, False))

        # Static/ctor calls and async or regular CubismModel methods must not be marked forbids_ui_thread
        self.assertFalse(gen.method_forbids_ui_thread(model_owner, "bakeMotionSync", True, False))
        self.assertFalse(gen.method_forbids_ui_thread(model_owner, "bakeMotionSync", False, True))
        self.assertFalse(
            gen.method_forbids_ui_thread(model_owner, "bakeMotionSyncAsync", False, False)
        )
        self.assertTrue(
            gen.method_requires_ui_thread(model_owner, "bakeMotionSyncAsync", False, False)
        )
        self.assertFalse(
            gen.method_forbids_ui_thread(model_owner, "bakePhysicsAsync", False, False)
        )
        self.assertTrue(
            gen.method_requires_ui_thread(model_owner, "bakePhysicsAsync", False, False)
        )
        self.assertFalse(gen.method_forbids_ui_thread(model_owner, "parameters", False, False))
        self.assertTrue(gen.method_requires_ui_thread(model_owner, "parameters", False, False))

        # Verify FORBIDS_UI_THREAD_BITS and UI_THREAD_BITS rendering on synthetic members
        model_cls = _make_class(model_owner, access=ACC_PUBLIC | ACC_INTERFACE)
        void_ret, _ = gen.parse_type("V")
        members = [
            gen.AdmittedMember(
                method_id=0,
                owner_internal=model_owner,
                owner_binary="dev.turboism.sdk.cubism.model.CubismModel",
                owner_java="dev.turboism.sdk.cubism.model.CubismModel",
                owner_is_interface=True,
                name="bakeMotionSync",
                snake_name="bake_motion_sync",
                descriptor="()V",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=void_ret,
                requires_ui_thread=False,
                forbids_ui_thread=True,
            ),
            gen.AdmittedMember(
                method_id=1,
                owner_internal=model_owner,
                owner_binary="dev.turboism.sdk.cubism.model.CubismModel",
                owner_java="dev.turboism.sdk.cubism.model.CubismModel",
                owner_is_interface=True,
                name="bakePhysics",
                snake_name="bake_physics",
                descriptor="()V",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=void_ret,
                requires_ui_thread=False,
                forbids_ui_thread=True,
            ),
            gen.AdmittedMember(
                method_id=2,
                owner_internal=model_owner,
                owner_binary="dev.turboism.sdk.cubism.model.CubismModel",
                owner_java="dev.turboism.sdk.cubism.model.CubismModel",
                owner_is_interface=True,
                name="parameters",
                snake_name="parameters",
                descriptor="()V",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=void_ret,
                requires_ui_thread=True,
                forbids_ui_thread=False,
            ),
        ]
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            gen.render_java_dispatcher([model_cls], members, java_out)
            java_src = java_out.read_text(encoding="utf-8")
        # Bit 2 (0x4) requires UI thread; bits 0 and 1 (0x3) forbid UI thread.
        self.assertIn(
            "private static final long[] UI_THREAD_BITS = new long[] {0x0000000000000004L};",
            java_src,
        )
        self.assertIn(
            "private static final long[] FORBIDS_UI_THREAD_BITS = new long[] {0x0000000000000003L};",
            java_src,
        )
        self.assertIn("public boolean forbidsUiThread(final int methodId)", java_src)

        # If compiled :sdk classes exist, verify actual CubismModel members in collect_sdk_model
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is not None:
            _admitted, sdk_members, _consts, _by_name = gen.collect_sdk_model(sdk_dir)
            model_members = [m for m in sdk_members if m.owner_internal == model_owner]
            bake_ms = [m for m in model_members if m.name == "bakeMotionSync"]
            bake_phys = [m for m in model_members if m.name == "bakePhysics"]
            bake_ms_async = [m for m in model_members if m.name == "bakeMotionSyncAsync"]
            bake_phys_async = [m for m in model_members if m.name == "bakePhysicsAsync"]
            self.assertGreaterEqual(len(bake_ms), 1)
            self.assertEqual(len(bake_phys), 1)
            self.assertGreaterEqual(len(bake_ms_async), 1)
            self.assertEqual(len(bake_phys_async), 1)
            for m in (*bake_ms, *bake_phys):
                self.assertFalse(
                    m.requires_ui_thread,
                    f"{m.name}{m.descriptor} must not require UI thread",
                )
                self.assertTrue(
                    m.forbids_ui_thread, f"{m.name}{m.descriptor} must forbid UI thread"
                )
            for m in (*bake_ms_async, *bake_phys_async):
                self.assertTrue(
                    m.requires_ui_thread,
                    f"{m.name}{m.descriptor} must keep requires_ui_thread=True",
                )
                self.assertFalse(
                    m.forbids_ui_thread,
                    f"{m.name}{m.descriptor} must not forbid UI thread",
                )

    def test_canvas_overlay_scene_lock_free_ui_thread_exemption(self) -> None:
        surface_owner = "dev/turboism/sdk/ui/CanvasOverlaySurface"
        void_ret, _ = gen.parse_type("V")
        reg_ret, _ = gen.parse_type("Ldev/turboism/sdk/plugin/Registration;")
        bool_ret, _ = gen.parse_type("Z")

        # setScene and clearScene are exempt from requires_ui_thread, do not forbid UI thread,
        # and remain non-read-only so full write permission & handle capability checks still apply.
        for method_name in ("setScene", "clearScene"):
            self.assertFalse(
                gen.method_requires_ui_thread(surface_owner, method_name, False, False)
            )
            self.assertFalse(gen.method_forbids_ui_thread(surface_owner, method_name, False, False))
            self.assertFalse(
                gen.method_is_read_only(surface_owner, method_name, False, False, void_ret, False)
            )

        # setPointerListener, close, and query methods on CanvasOverlaySurface remain UI-thread-bound.
        self.assertTrue(
            gen.method_requires_ui_thread(surface_owner, "setPointerListener", False, False)
        )
        self.assertFalse(
            gen.method_forbids_ui_thread(surface_owner, "setPointerListener", False, False)
        )
        self.assertFalse(
            gen.method_is_read_only(
                surface_owner, "setPointerListener", False, False, reg_ret, False
            )
        )
        self.assertTrue(gen.method_requires_ui_thread(surface_owner, "close", False, False))
        self.assertFalse(
            gen.method_is_read_only(surface_owner, "close", False, False, void_ret, False)
        )
        self.assertTrue(gen.method_requires_ui_thread(surface_owner, "isRenderReady", False, False))
        self.assertTrue(
            gen.method_is_read_only(surface_owner, "isRenderReady", False, False, bool_ret, False)
        )

        # Other dev/turboism/sdk/ui/ mutating methods remain UI-thread-bound.
        ui_host_owner = "dev/turboism/sdk/ui/UiHostCapabilityService"
        self.assertTrue(gen.method_requires_ui_thread(ui_host_owner, "notifyStatus", False, False))
        self.assertTrue(
            gen.method_requires_ui_thread(ui_host_owner, "openCanvasOverlay", False, False)
        )

        # Verify UI_THREAD_BITS and READ_ONLY_BITS rendering on synthetic CanvasOverlaySurface members
        surface_cls = _make_class(surface_owner, access=ACC_PUBLIC | ACC_INTERFACE)
        members = [
            gen.AdmittedMember(
                method_id=0,
                owner_internal=surface_owner,
                owner_binary="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_java="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_is_interface=True,
                name="setScene",
                snake_name="set_scene",
                descriptor="()V",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=void_ret,
                requires_ui_thread=False,
                forbids_ui_thread=False,
                is_read_only=False,
            ),
            gen.AdmittedMember(
                method_id=1,
                owner_internal=surface_owner,
                owner_binary="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_java="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_is_interface=True,
                name="clearScene",
                snake_name="clear_scene",
                descriptor="()V",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=void_ret,
                requires_ui_thread=False,
                forbids_ui_thread=False,
                is_read_only=False,
            ),
            gen.AdmittedMember(
                method_id=2,
                owner_internal=surface_owner,
                owner_binary="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_java="dev.turboism.sdk.ui.CanvasOverlaySurface",
                owner_is_interface=True,
                name="setPointerListener",
                snake_name="set_pointer_listener",
                descriptor="()Ldev/turboism/sdk/plugin/Registration;",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=reg_ret,
                requires_ui_thread=True,
                forbids_ui_thread=False,
                is_read_only=False,
            ),
        ]
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            gen.render_java_dispatcher([surface_cls], members, java_out)
            java_src = java_out.read_text(encoding="utf-8")
        # Only bit 2 (setPointerListener -> 0x4) requires UI thread; all three are non-read-only (0x0).
        self.assertIn(
            "private static final long[] UI_THREAD_BITS = new long[] {0x0000000000000004L};",
            java_src,
        )
        self.assertIn(
            "private static final long[] READ_ONLY_BITS = new long[] {0x0000000000000000L};",
            java_src,
        )

        # If compiled :sdk classes exist, verify actual CanvasOverlaySurface members in collect_sdk_model
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is not None:
            _admitted, sdk_members, _consts, _by_name = gen.collect_sdk_model(sdk_dir)
            surface_members = {m.name: m for m in sdk_members if m.owner_internal == surface_owner}
            for name in ("setScene", "clearScene"):
                self.assertIn(name, surface_members)
                self.assertFalse(surface_members[name].requires_ui_thread)
                self.assertFalse(surface_members[name].forbids_ui_thread)
                self.assertFalse(surface_members[name].is_read_only)
            self.assertIn("setPointerListener", surface_members)
            self.assertTrue(surface_members["setPointerListener"].requires_ui_thread)
            self.assertFalse(surface_members["setPointerListener"].forbids_ui_thread)
            self.assertFalse(surface_members["setPointerListener"].is_read_only)

    def test_thread_affinity_manifest_loading_and_validation(self) -> None:
        default_manifest = gen.load_thread_affinity_manifest(
            gen.DEFAULT_THREAD_AFFINITY_MANIFEST_PATH
        )
        self.assertEqual(
            default_manifest.lookup("dev/turboism/sdk/cubism/model/CubismModel", "bakeMotionSync")[
                0
            ],
            gen.THREAD_AFFINITY_FORBIDS_UI_THREAD,
        )
        self.assertEqual(
            default_manifest.lookup("dev/turboism/sdk/cubism/model/CubismModel", "bakePhysics")[0],
            gen.THREAD_AFFINITY_FORBIDS_UI_THREAD,
        )
        self.assertEqual(
            default_manifest.lookup(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService", "analyzeAudioHeadless"
            )[0],
            gen.THREAD_AFFINITY_FORBIDS_UI_THREAD,
        )
        self.assertEqual(
            default_manifest.lookup(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService", "analyzeAudioHeadlessAsync"
            )[0],
            gen.THREAD_AFFINITY_UI_THREAD_EXEMPT,
        )
        self.assertEqual(
            default_manifest.lookup(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService", "headlessEngineInfo"
            )[0],
            gen.THREAD_AFFINITY_UI_THREAD_EXEMPT,
        )
        self.assertEqual(
            default_manifest.lookup("dev/turboism/sdk/ui/CanvasOverlaySurface", "setScene")[0],
            gen.THREAD_AFFINITY_UI_THREAD_EXEMPT,
        )
        self.assertEqual(
            default_manifest.lookup("dev/turboism/sdk/ui/CanvasOverlaySurface", "clearScene")[0],
            gen.THREAD_AFFINITY_UI_THREAD_EXEMPT,
        )
        for owner, method in (
            ("dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession", "openEditor"),
            ("dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession", "confirmEditor"),
            ("dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession", "cancelEditor"),
            ("dev/turboism/sdk/cubism/physics/PhysicsSimulatorService", "openWindow"),
            ("dev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService", "openWindow"),
            ("dev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService", "closeWindow"),
            ("dev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService", "openProject"),
        ):
            self.assertEqual(
                default_manifest.lookup(owner, method)[0],
                gen.THREAD_AFFINITY_UI_THREAD_EXEMPT,
                f"Expected UI_THREAD_EXEMPT for {owner}#{method}",
            )

        with tempfile.TemporaryDirectory() as tmp:
            bad_ver = Path(tmp) / "bad_ver.json"
            bad_ver.write_text(
                json.dumps({"schemaVersion": 2, "entries": []}),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(
                ValueError, "Unsupported thread-affinity manifest schemaVersion"
            ):
                gen.load_thread_affinity_manifest(bad_ver)

            bool_ver = Path(tmp) / "bool_ver.json"
            bool_ver.write_text(
                json.dumps({"schemaVersion": True, "entries": []}),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(
                ValueError, "Unsupported thread-affinity manifest schemaVersion"
            ):
                gen.load_thread_affinity_manifest(bool_ver)

            bad_affinity = Path(tmp) / "bad_affinity.json"
            bad_affinity.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "affinity": "REQUIRES_UI_THREAD",
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "invalid 'affinity'"):
                gen.load_thread_affinity_manifest(bad_affinity)

            bad_dup = Path(tmp) / "bad_dup.json"
            bad_dup.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "affinity": "FORBIDS_UI_THREAD",
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "affinity": "UI_THREAD_EXEMPT",
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Duplicate thread-affinity manifest entry"):
                gen.load_thread_affinity_manifest(bad_dup)

            bad_mix = Path(tmp) / "bad_mix.json"
            bad_mix.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "affinity": "FORBIDS_UI_THREAD",
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "descriptor": "()V",
                                "affinity": "UI_THREAD_EXEMPT",
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Ambiguous thread-affinity manifest entries"):
                gen.load_thread_affinity_manifest(bad_mix)

            stale_path = Path(tmp) / "stale.json"
            stale_path.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "analyzeAudioHeadless",
                                "affinity": "FORBIDS_UI_THREAD",
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                "method": "removedHeadlessMethod",
                                "affinity": "UI_THREAD_EXEMPT",
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            stale_manifest = gen.load_thread_affinity_manifest(stale_path)
            present_member = _make_member(
                0,
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "analyzeAudioHeadless",
                "()V",
            )
            with self.assertRaisesRegex(
                ValueError,
                r"(?s)Stale entries in thread-affinity manifest \(1\).*removedHeadlessMethod",
            ):
                gen.validate_thread_affinity_manifest([present_member], stale_manifest)

    def test_motion_sync_headless_thread_affinity_classification(self) -> None:
        ms_owner = "dev/turboism/sdk/cubism/motionsync/MotionSyncService"

        # Synchronous headless analysis forbids Swing EDT; async and capability probe are UI-thread exempt.
        self.assertTrue(
            gen.method_forbids_ui_thread(ms_owner, "analyzeAudioHeadless", False, False)
        )
        self.assertFalse(
            gen.method_requires_ui_thread(ms_owner, "analyzeAudioHeadless", False, False)
        )
        for exempt_method in ("analyzeAudioHeadlessAsync", "headlessEngineInfo"):
            self.assertFalse(gen.method_forbids_ui_thread(ms_owner, exempt_method, False, False))
            self.assertFalse(gen.method_requires_ui_thread(ms_owner, exempt_method, False, False))

        # Host/OWViewer-backed MotionSyncService methods must remain UI-thread-bound.
        for ui_bound_method in (
            "loadOwAudio",
            "controlOwAudio",
            "owAudioState",
            "owAnalyzedResult",
            "listPresets",
            "createPreset",
            "renamePreset",
            "deletePresets",
        ):
            self.assertFalse(gen.method_forbids_ui_thread(ms_owner, ui_bound_method, False, False))
            self.assertTrue(gen.method_requires_ui_thread(ms_owner, ui_bound_method, False, False))

        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is not None:
            _admitted, sdk_members, _consts, _by_name = gen.collect_sdk_model(
                sdk_dir, validate_manifest=True
            )
            ms_members = [m for m in sdk_members if m.owner_internal == ms_owner]
            by_name_map = {m.name: m for m in ms_members if not m.is_static}
            self.assertIn("analyzeAudioHeadless", by_name_map)
            self.assertFalse(by_name_map["analyzeAudioHeadless"].requires_ui_thread)
            self.assertTrue(by_name_map["analyzeAudioHeadless"].forbids_ui_thread)
            self.assertTrue(by_name_map["analyzeAudioHeadless"].is_read_only)

            for exempt_method in ("analyzeAudioHeadlessAsync", "headlessEngineInfo"):
                self.assertIn(exempt_method, by_name_map)
                self.assertFalse(by_name_map[exempt_method].requires_ui_thread)
                self.assertFalse(by_name_map[exempt_method].forbids_ui_thread)
                self.assertTrue(by_name_map[exempt_method].is_read_only)

            for ui_bound_method in ("listPresets", "createPreset", "controlOwAudio"):
                self.assertIn(ui_bound_method, by_name_map)
                self.assertTrue(by_name_map[ui_bound_method].requires_ui_thread)
                self.assertFalse(by_name_map[ui_bound_method].forbids_ui_thread)

    def test_window_lifecycle_thread_affinity_classification(self) -> None:
        atlas_owner = "dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession"
        physics_owner = "dev/turboism/sdk/cubism/physics/PhysicsSimulatorService"
        ow_owner = "dev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService"

        exempt_cases: list[tuple[str, str, str | None]] = [
            (atlas_owner, "openEditor", "()Z"),
            (atlas_owner, "confirmEditor", "()Z"),
            (atlas_owner, "cancelEditor", "()Z"),
            (
                physics_owner,
                "openWindow",
                "()Ldev/turboism/sdk/cubism/physics/PhysicsSimulatorService$SimulatorWindowState;",
            ),
            (
                ow_owner,
                "openWindow",
                "()Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;",
            ),
            (
                ow_owner,
                "closeWindow",
                "()Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;",
            ),
            (
                ow_owner,
                "openProject",
                "(Ljava/nio/file/Path;)"
                "Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;",
            ),
            (
                ow_owner,
                "openProject",
                "(Ldev/turboism/sdk/ui/UserFileHandle;)"
                "Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;",
            ),
        ]
        for owner, method, descriptor in exempt_cases:
            self.assertFalse(
                gen.method_requires_ui_thread(owner, method, False, False, descriptor=descriptor),
                f"Expected requires_ui_thread=False for {owner}#{method}{descriptor}",
            )
            self.assertFalse(
                gen.method_forbids_ui_thread(owner, method, False, False, descriptor=descriptor),
                f"Expected forbids_ui_thread=False for {owner}#{method}{descriptor}",
            )

        # PhysicsSimulatorService.closeWindow has no async event-wait branch and stays UI-thread-bound.
        self.assertTrue(
            gen.method_requires_ui_thread(
                physics_owner, "closeWindow", False, False, descriptor="()Z"
            )
        )
        self.assertFalse(
            gen.method_forbids_ui_thread(
                physics_owner, "closeWindow", False, False, descriptor="()Z"
            )
        )

        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is not None:
            _admitted, sdk_members, _consts, _by_name = gen.collect_sdk_model(
                sdk_dir, validate_manifest=True
            )
            by_exact = {
                (m.owner_internal, m.name, m.descriptor): m
                for m in sdk_members
                if not m.is_static and not m.is_constructor
            }
            for owner, method, descriptor in exempt_cases:
                assert descriptor is not None
                if descriptor.startswith("(Ljava/nio/file/Path;)"):
                    # Raw Path overloads are intentionally filtered out of Python SDK admission.
                    self.assertNotIn((owner, method, descriptor), by_exact)
                    continue
                member = by_exact.get((owner, method, descriptor))
                self.assertIsNotNone(
                    member, f"Missing admitted member {owner}#{method}{descriptor}"
                )
                assert member is not None
                self.assertFalse(member.requires_ui_thread)
                self.assertFalse(member.forbids_ui_thread)
                self.assertFalse(member.is_read_only)

            close_phys = by_exact.get((physics_owner, "closeWindow", "()Z"))
            self.assertIsNotNone(close_phys)
            assert close_phys is not None
            self.assertTrue(close_phys.requires_ui_thread)
            self.assertFalse(close_phys.forbids_ui_thread)
            self.assertFalse(close_phys.is_read_only)
