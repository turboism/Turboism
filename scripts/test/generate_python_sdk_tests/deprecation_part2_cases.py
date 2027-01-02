"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import importlib
import importlib.util
import io
import json
import subprocess
import sys
import tempfile
import types
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ROOT,
    Attributes,
    MethodInfo,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.deprecation_base import _RuntimeDeprecationWarningBase


class RuntimeDeprecationWarningPart2Test(_RuntimeDeprecationWarningBase):
    def test_read_only_manifest_fail_closed_stale_and_unclassified_cubism_methods(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        # 1. Default manifest validates cleanly against compiled :sdk classes
        gen.collect_sdk_model(
            sdk_dir,
            read_only_manifest=gen.DEFAULT_READ_ONLY_MANIFEST_PATH,
            validate_manifest=True,
        )

        raw_manifest = json.loads(gen.DEFAULT_READ_ONLY_MANIFEST_PATH.read_text(encoding="utf-8"))

        with tempfile.TemporaryDirectory() as tmp:
            # 2. Stale entry causes fail-closed validation failure
            stale_manifest = json.loads(json.dumps(raw_manifest))
            stale_manifest["entries"].append(
                {
                    "owner": "dev/turboism/sdk/cubism/model/CubismModel",
                    "method": "deletedLegacyMethod",
                    "readOnly": True,
                }
            )
            stale_path = Path(tmp) / "stale.json"
            stale_path.write_text(json.dumps(stale_manifest), encoding="utf-8")
            with self.assertRaisesRegex(
                ValueError,
                r"(?s)Stale entries in read-only manifest.*CubismModel#deletedLegacyMethod",
            ):
                gen.collect_sdk_model(
                    sdk_dir,
                    read_only_manifest=stale_path,
                    validate_manifest=True,
                )

            # 3. Missing entry for a Cubism non-void method causes fail-closed validation failure
            missing_manifest = json.loads(json.dumps(raw_manifest))
            missing_manifest["entries"] = [
                e
                for e in missing_manifest["entries"]
                if not (
                    e["owner"] == "dev/turboism/sdk/cubism/motionsync/MotionSyncService"
                    and e["method"] == "controlOwAudio"
                )
            ]
            missing_path = Path(tmp) / "missing.json"
            missing_path.write_text(json.dumps(missing_manifest), encoding="utf-8")
            with self.assertRaisesRegex(
                ValueError,
                r"(?s)Unclassified non-void dev\.turboism\.sdk\.cubism\.\* methods.*MotionSyncService#controlOwAudio",
            ):
                gen.collect_sdk_model(
                    sdk_dir,
                    read_only_manifest=missing_path,
                    validate_manifest=True,
                )

            # 3b. Overlap with sdk-permission-policy.json fails closed
            overlap_manifest = json.loads(json.dumps(raw_manifest))
            overlap_manifest["entries"].append(
                {
                    "owner": "dev/turboism/sdk/cubism/model/AnimationDocument",
                    "method": "relinkResource",
                    "readOnly": False,
                }
            )
            overlap_path = Path(tmp) / "overlap.json"
            overlap_path.write_text(json.dumps(overlap_manifest), encoding="utf-8")
            with self.assertRaisesRegex(
                ValueError,
                r"(?s)already governed by permission policy.*AnimationDocument#relinkResource",
            ):
                gen.collect_sdk_model(
                    sdk_dir,
                    read_only_manifest=overlap_path,
                    validate_manifest=True,
                )

            # 3c. Permission policy rejects access=READ with write-only *.write permission
            raw_policy = json.loads(gen.DEFAULT_PERMISSION_POLICY_PATH.read_text(encoding="utf-8"))
            bad_policy = json.loads(json.dumps(raw_policy))
            bad_policy["services"][0]["methods"][0]["access"] = "READ"
            bad_policy["services"][0]["methods"][0]["permissionId"] = "turboism.cubism.model.write"
            bad_policy_path = Path(tmp) / "bad-policy.json"
            bad_policy_path.write_text(json.dumps(bad_policy), encoding="utf-8")
            with self.assertRaisesRegex(
                ValueError,
                r"declares access=READ with write-only permissionId",
            ):
                gen.load_permission_policy_manifests(bad_policy_path)

            # 4. Simulated newly added non-void Cubism method compiled into a fixture fails validation
            src_dir = Path(tmp) / "src" / "dev" / "turboism" / "sdk" / "cubism" / "fixture"
            classes_dir = Path(tmp) / "classes"
            src_dir.mkdir(parents=True)
            classes_dir.mkdir(parents=True)
            java_file = src_dir / "SampleCubismService.java"
            java_file.write_text(
                "package dev.turboism.sdk.cubism.fixture;\n"
                "public interface SampleCubismService {\n"
                "    String uncategorizedAction();\n"
                "    void voidAction();\n"
                "}\n",
                encoding="utf-8",
            )
            subprocess.run(
                ["javac", "-d", str(classes_dir), str(java_file)],
                check=True,
                capture_output=True,
                text=True,
            )
            empty_manifest_path = Path(tmp) / "empty.json"
            empty_manifest_path.write_text(
                json.dumps({"schemaVersion": 1, "entries": []}),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(
                ValueError,
                r"dev/turboism/sdk/cubism/fixture/SampleCubismService#uncategorizedAction\(\)Ljava/lang/String;",
            ):
                gen.collect_sdk_model(
                    classes_dir,
                    read_only_manifest=empty_manifest_path,
                    validate_manifest=True,
                )

    def test_authoring_transaction_batches_six_mutating_cubism_methods(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(
            sdk_dir,
            read_only_manifest=gen.DEFAULT_READ_ONLY_MANIFEST_PATH,
            validate_manifest=True,
        )
        expected_method_ids: dict[tuple[str, str], int] = {}
        for m in members:
            key = (m.owner_internal, m.name)
            if key in {
                ("dev/turboism/sdk/cubism/model/AnimationDocument", "relinkResource"),
                ("dev/turboism/sdk/cubism/motionsync/MotionSyncService", "controlOwAudio"),
                ("dev/turboism/sdk/cubism/owmotion/OwMotionService", "previewPlay"),
                ("dev/turboism/sdk/cubism/owmotion/OwMotionService", "previewStop"),
                ("dev/turboism/sdk/cubism/owuserdata/OwUserDataService", "unloadUserData"),
                ("dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession", "confirmEditor"),
            }:
                self.assertFalse(m.is_read_only, f"{key} must be read_only=False")
                expected_method_ids[key] = m.method_id
        self.assertEqual(len(expected_method_ids), 6)

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)

            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                runtime_mod = importlib.import_module("turboism._runtime")
                model_mod = importlib.import_module("turboism.cubism.model")
                ms_mod = importlib.import_module("turboism.cubism.motionsync")
                owm_mod = importlib.import_module("turboism.cubism.owmotion")
                owu_mod = importlib.import_module("turboism.cubism.owuserdata")
                ta_mod = importlib.import_module("turboism.cubism.textureatlas")

                conn = runtime_mod.BridgeConnection(
                    io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO())
                )
                live_calls: list[object] = []
                committed_batches: list[tuple[str, list[dict[str, object]]]] = []

                def fail_live_invoke(**kwargs: object) -> object:
                    live_calls.append(kwargs)
                    raise AssertionError(f"Mutating call bypassed authoring_transaction: {kwargs}")

                def record_commit(label: str, ops: list[dict[str, object]]) -> object:
                    committed_batches.append((label, list(ops)))
                    return types.SimpleNamespace(value=[None] * len(ops))

                conn.invoke_method = fail_live_invoke  # type: ignore[method-assign]
                conn.invoke_overload = fail_live_invoke  # type: ignore[method-assign]
                conn.commit_transaction_batch = record_commit  # type: ignore[method-assign]

                runtime_mod._THREAD_STATE.connection = conn
                try:
                    anim_doc = model_mod.AnimationDocument(101, conn)
                    motion_sync = ms_mod.MotionSyncService(102, conn)
                    ow_motion = owm_mod.OwMotionService(103, conn)
                    ow_user_data = owu_mod.OwUserDataService(104, conn)
                    atlas_session = ta_mod.TextureAtlasEditorSession(105, conn)

                    with runtime_mod.authoring_transaction("Batch 6 Mutating Cubism Calls"):
                        anim_doc.relink_resource("res-1", None)
                        motion_sync.control_ow_audio(None)
                        ow_motion.preview_play("motion-1")
                        ow_motion.preview_stop()
                        ow_user_data.unload_user_data()
                        atlas_session.confirm_editor()

                    self.assertEqual(live_calls, [])
                    self.assertEqual(len(committed_batches), 1)
                    label, ops = committed_batches[0]
                    self.assertEqual(label, "Batch 6 Mutating Cubism Calls")
                    self.assertEqual(len(ops), 6)
                    recorded_ids = [op["m"] for op in ops]
                    self.assertEqual(
                        recorded_ids,
                        [
                            expected_method_ids[
                                (
                                    "dev/turboism/sdk/cubism/model/AnimationDocument",
                                    "relinkResource",
                                )
                            ],
                            expected_method_ids[
                                (
                                    "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                                    "controlOwAudio",
                                )
                            ],
                            expected_method_ids[
                                ("dev/turboism/sdk/cubism/owmotion/OwMotionService", "previewPlay")
                            ],
                            expected_method_ids[
                                ("dev/turboism/sdk/cubism/owmotion/OwMotionService", "previewStop")
                            ],
                            expected_method_ids[
                                (
                                    "dev/turboism/sdk/cubism/owuserdata/OwUserDataService",
                                    "unloadUserData",
                                )
                            ],
                            expected_method_ids[
                                (
                                    "dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession",
                                    "confirmEditor",
                                )
                            ],
                        ],
                    )
                finally:
                    runtime_mod._THREAD_STATE.connection = None
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_authoring_transaction_records_plugin_dev_reload_hot_reload_and_set_enabled(
        self,
    ) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(
            sdk_dir,
            read_only_manifest=gen.DEFAULT_READ_ONLY_MANIFEST_PATH,
            validate_manifest=True,
        )
        by_key = {(m.owner_internal, m.name): m for m in members if not m.is_static}
        hot_reload_member = by_key[("dev/turboism/sdk/runtime/PluginDevReloadService", "hotReload")]
        set_enabled_member = by_key[
            ("dev/turboism/sdk/runtime/PluginDevReloadService", "setEnabled")
        ]
        descriptor_hot_reload = by_key[("dev/turboism/sdk/plugin/PluginDescriptor", "hotReload")]
        self.assertFalse(
            hot_reload_member.is_read_only,
            "PluginDevReloadService#hotReload must be classified read_only=False",
        )
        self.assertFalse(
            set_enabled_member.is_read_only,
            "PluginDevReloadService#setEnabled must be classified read_only=False",
        )
        self.assertTrue(
            descriptor_hot_reload.is_read_only,
            "PluginDescriptor#hotReload getter must remain read_only=True",
        )
        for method_name in (
            "listPlugins",
            "pluginDetails",
            "devContract",
            "inspectPackage",
            "isAvailable",
        ):
            catalog_member = by_key[("dev/turboism/sdk/runtime/PluginCatalogService", method_name)]
            self.assertTrue(
                catalog_member.is_read_only,
                f"PluginCatalogService#{method_name} must be classified read_only=True",
            )

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)

            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                runtime_mod = importlib.import_module("turboism._runtime")
                sdk_runtime_mod = importlib.import_module("turboism.runtime")

                conn = runtime_mod.BridgeConnection(
                    io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO())
                )
                live_calls: list[object] = []
                committed_batches: list[tuple[str, list[dict[str, object]]]] = []

                def fail_live_invoke(**kwargs: object) -> object:
                    live_calls.append(kwargs)
                    raise AssertionError(f"Mutating call bypassed authoring_transaction: {kwargs}")

                def record_commit(label: str, ops: list[dict[str, object]]) -> object:
                    committed_batches.append((label, list(ops)))
                    return types.SimpleNamespace(value=[None] * len(ops))

                conn.invoke_method = fail_live_invoke  # type: ignore[method-assign]
                conn.invoke_overload = fail_live_invoke  # type: ignore[method-assign]
                conn.commit_transaction_batch = record_commit  # type: ignore[method-assign]

                runtime_mod._THREAD_STATE.connection = conn
                try:
                    dev_reload = sdk_runtime_mod.PluginDevReloadService(201, conn)
                    with runtime_mod.authoring_transaction("Batch Dev Reload Calls"):
                        dev_reload.hot_reload(None)
                        dev_reload.set_enabled("demo.plugin", True)

                    self.assertEqual(live_calls, [])
                    self.assertEqual(len(committed_batches), 1)
                    label, ops = committed_batches[0]
                    self.assertEqual(label, "Batch Dev Reload Calls")
                    self.assertEqual(
                        [op["m"] for op in ops],
                        [hot_reload_member.method_id, set_enabled_member.method_id],
                    )
                finally:
                    runtime_mod._THREAD_STATE.connection = None
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_record_interface_inheritance_mro_polymorphism_and_event_fallback(
        self,
    ) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        admitted_by_name = {c.name: c for c in admitted}
        kinds = gen._classify_admitted_classes(admitted)
        emitted_bases = gen.compute_emitted_bases(admitted, admitted_by_name, kinds)
        gen.validate_c3_mro(admitted, emitted_bases, kinds)

        event_types = set(gen._collect_turboism_event_types(admitted_by_name))
        rec_with_ifaces = [c for c in admitted if kinds[c.name] == "rec" and emitted_bases[c.name]]
        rec_events = [c for c in rec_with_ifaces if c.name.replace("/", ".") in event_types]
        rec_non_events = [c for c in rec_with_ifaces if c.name.replace("/", ".") not in event_types]
        self.assertGreaterEqual(len(rec_events), 87)
        self.assertGreaterEqual(len(rec_non_events), 132)

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, members, constants_by_owner, out_dir)
            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(out_dir))
            try:
                import turboism._runtime as rt
                from turboism.cubism.event import ParameterValueEvent
                from turboism.event import EventBus

                ev = ParameterValueEvent.On(parameter=None, old_value=0.0, new_value=1.0)
                self.assertIsInstance(ev, rt.SdkRecord)
                self.assertIsInstance(ev, ParameterValueEvent)
                self.assertIsInstance(ev, EventBus.TurboismEvent)
                self.assertFalse(rt._is_handle_proxy(ev))

                old_cache = rt._KNOWN_EVENT_TYPES_CACHE
                rt._KNOWN_EVENT_TYPES_CACHE = None
                try:
                    for c in rec_events:
                        mod_key = gen._module_key_for_class(c.name, admitted_by_name)
                        mod_name = f"turboism.{mod_key}" if mod_key else "turboism"
                        mod = importlib.import_module(mod_name)
                        cls_obj = mod
                        for part in gen._qual_name_in_module(c.name, admitted_by_name).split("."):
                            cls_obj = getattr(cls_obj, part)
                        self.assertTrue(issubclass(cls_obj, rt.SdkRecord))
                        self.assertTrue(issubclass(cls_obj, EventBus.TurboismEvent))
                        self.assertFalse(rt._is_handle_proxy_class(cls_obj))
                        self.assertTrue(
                            rt._is_valid_event_type_class(cls_obj, cls_obj.__turboism_type__),
                            f"MRO fallback failed for {cls_obj}",
                        )
                finally:
                    rt._KNOWN_EVENT_TYPES_CACHE = old_cache
            finally:
                sys.path.remove(str(out_dir))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_editor_convert_id_model_request_hash_code_handles_unhashable_scopes(
        self,
    ) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, members, constants_by_owner, out_dir)
            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(out_dir))
            try:
                from turboism.cubism.command import EditorConvertIdModelRequest

                default_req = EditorConvertIdModelRequest()
                self.assertIsInstance(default_req.hash_code(), int)
                self.assertTrue(default_req.equals(EditorConvertIdModelRequest()))

                set_req_a = EditorConvertIdModelRequest(
                    direction=EditorConvertIdModelRequest.Direction.TO_21,
                    scopes={
                        EditorConvertIdModelRequest.TargetScope.PARAMETER,
                        EditorConvertIdModelRequest.TargetScope.PART,
                    },
                )
                set_req_b = EditorConvertIdModelRequest(
                    direction=EditorConvertIdModelRequest.Direction.TO_21,
                    scopes={
                        EditorConvertIdModelRequest.TargetScope.PART,
                        EditorConvertIdModelRequest.TargetScope.PARAMETER,
                    },
                )
                self.assertIsInstance(set_req_a.hash_code(), int)
                self.assertTrue(set_req_a.equals(set_req_b))
                self.assertEqual(set_req_a.hash_code(), set_req_b.hash_code())

                list_req = EditorConvertIdModelRequest(
                    direction=EditorConvertIdModelRequest.Direction.TO_30,
                    scopes=[
                        EditorConvertIdModelRequest.TargetScope.DEFORMER,
                        EditorConvertIdModelRequest.TargetScope.ART_MESH,
                    ],
                )
                self.assertIsInstance(list_req.hash_code(), int)
                self.assertIn("EditorConvertIdModelRequest", list_req.to_string())
            finally:
                sys.path.remove(str(out_dir))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_generated_dispatcher_emits_owner_binary_names_and_static_call_bits(self) -> None:
        owner = _make_class("dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine")
        helper = _make_class(
            "dev/turboism/sdk/cubism/CubismFacade", access=ACC_PUBLIC | ACC_INTERFACE
        )
        admitted = [owner, helper]
        members = [
            _make_member(
                0,
                owner.name,
                "evaluate",
                "(Ldev/turboism/sdk/cubism/CubismFacade;)Ljava/lang/String;",
                is_static=True,
            ),
            _make_member(
                1,
                helper.name,
                "activeProject",
                "()Ljava/util/Optional;",
                is_static=False,
            ),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            out_file = Path(tmp) / "GeneratedSdkDispatcher.java"
            gen.render_java_dispatcher(admitted, members, out_file)
            java_src = out_file.read_text(encoding="utf-8")
        self.assertIn("public String ownerBinaryName(final int methodId)", java_src)
        self.assertIn("public boolean isStaticCall(final int methodId)", java_src)
        self.assertIn("private static final long[] STATIC_CALL_BITS", java_src)
        self.assertIn("dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine", java_src)
        self.assertIn("dev.turboism.sdk.cubism.CubismFacade", java_src)

    def test_validate_static_permission_manifest_rejects_unregistered_and_stale_entries(
        self,
    ) -> None:
        facade = _make_class(
            "dev/turboism/sdk/cubism/CubismFacade", access=ACC_PUBLIC | ACC_INTERFACE
        )
        engine = _make_class("dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine")
        val_rec = _make_class(
            "dev/turboism/sdk/cubism/export/RuntimeExportPreflightOptions", is_record=True
        )
        admitted = [facade, engine, val_rec]
        by_name = {c.name: c for c in admitted}
        members = [
            _make_member(
                0,
                engine.name,
                "evaluate",
                "(Ldev/turboism/sdk/cubism/CubismFacade;Ldev/turboism/sdk/cubism/export/RuntimeExportPreflightOptions;)Ljava/lang/String;",
                is_static=True,
            ),
            _make_member(
                1,
                val_rec.name,
                "defaults",
                "()Ldev/turboism/sdk/cubism/export/RuntimeExportPreflightOptions;",
                is_static=True,
            ),
            _make_member(
                2,
                engine.name,
                "<init>",
                "(Ldev/turboism/sdk/cubism/CubismFacade;)V",
                is_constructor=True,
            ),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)

            # Valid manifest passes (covers both static method and privileged constructor)
            valid_path = tmp_path / "valid.json"
            valid_path.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine",
                                "method": "evaluate",
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine",
                                "method": "<init>",
                                "argCount": 1,
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            valid_manifest = gen.load_static_permission_manifest(valid_path)
            gen.validate_static_permission_manifest(members, by_name, valid_manifest)

            # Missing entries for privileged static method and constructor fail closed
            empty_path = tmp_path / "empty.json"
            empty_path.write_text(
                json.dumps({"schemaVersion": 1, "entries": []}),
                encoding="utf-8",
            )
            empty_manifest = gen.load_static_permission_manifest(empty_path)
            with self.assertRaises(ValueError) as missing_ctx:
                gen.validate_static_permission_manifest(members, by_name, empty_manifest)
            self.assertIn("RuntimeExportPreflightEngine#evaluate", str(missing_ctx.exception))
            self.assertIn("RuntimeExportPreflightEngine#<init>", str(missing_ctx.exception))

            # Stale entries pointing to nonexistent method or constructor arity fail closed
            stale_path = tmp_path / "stale.json"
            stale_path.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine",
                                "method": "evaluate",
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine",
                                "method": "<init>",
                                "argCount": 1,
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/export/RuntimeExportPreflightEngine",
                                "method": "<init>",
                                "argCount": 9,
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/export/DeletedHelper",
                                "method": "gone",
                                "requiredAllPermissions": ["turboism.cubism.model.read"],
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            stale_manifest = gen.load_static_permission_manifest(stale_path)
            with self.assertRaises(ValueError) as stale_ctx:
                gen.validate_static_permission_manifest(members, by_name, stale_manifest)
            self.assertIn("DeletedHelper#gone", str(stale_ctx.exception))
            self.assertIn("RuntimeExportPreflightEngine#<init>/9", str(stale_ctx.exception))

    def test_root_module_declares_explicit_all_pyi_reexports_and_python_docstring(self) -> None:
        plugin_cls = _make_class("dev/turboism/sdk/plugin/DemoPlugin")
        admitted_by_name = {plugin_cls.name: plugin_cls}
        kinds = {plugin_cls.name: "obj"}
        emitted_bases = {plugin_cls.name: []}
        javadoc_catalog = {
            "packages": {
                "dev.turboism.sdk": {
                    "description": (
                        "Public contracts for Turboism plugins. "
                        "Use dev.turboism.sdk.plugin.PluginContext and sdk/plugin-author-guide.md."
                    )
                },
                "dev.turboism.sdk.plugin": {
                    "description": "Plugin lifecycle contracts.",
                },
            },
            "types": {},
            "members": {},
        }

        py_code, pyi_code = gen.render_module_files(
            "",
            [],
            ["plugin", "ui"],
            {},
            {},
            {},
            admitted_by_name,
            kinds,
            emitted_bases,
            javadoc_catalog=javadoc_catalog,
        )

        # Root docstring must be Python-specific and never leak Java package-info paths.
        py_tree = ast.parse(py_code)
        pyi_tree = ast.parse(pyi_code)
        py_doc = ast.get_docstring(py_tree) or ""
        pyi_doc = ast.get_docstring(pyi_tree) or ""
        self.assertEqual(py_doc, pyi_doc)
        self.assertIn("Python SDK", py_doc)
        self.assertIn("ScriptCancelledError", py_doc)
        self.assertNotIn("dev.turboism.sdk.", py_doc)
        self.assertNotIn("sdk/plugin-author-guide.md", py_doc)

        # Non-root submodules continue to use Javadoc package comments.
        self.assertEqual(
            gen._format_module_docstring("plugin", javadoc_catalog),
            "Plugin lifecycle contracts.",
        )

        expected_public_symbols = {
            "ClosableSdkObject",
            "DeferredAuthoringTransaction",
            "ScriptCancelledError",
            "SdkEnum",
            "SdkEnumValue",
            "SdkException",
            "SdkFuture",
            "SdkInputStream",
            "SdkObject",
            "SdkRecord",
            "SdkWritableStream",
            "SharedArrayView",
            "active_context",
            "authoring_transaction",
            "register_event_subscribers",
            "script_args",
            "subscribe_event",
        }
        excluded_internal_symbols = {
            "register_generated_class",
            "_extract_handle",
            "_invoke_overload",
            "_invoke_static",
            "_SdkStaticField",
        }

        def extract_all(tree: ast.Module) -> list[str]:
            for node in tree.body:
                if (
                    isinstance(node, ast.Assign)
                    and len(node.targets) == 1
                    and isinstance(node.targets[0], ast.Name)
                    and node.targets[0].id == "__all__"
                ):
                    val = ast.literal_eval(node.value)
                    assert isinstance(val, list)
                    return val
            self.fail("Expected explicit __all__ assignment in root module")

        py_all = extract_all(py_tree)
        pyi_all = extract_all(pyi_tree)
        self.assertEqual(py_all, pyi_all)
        self.assertEqual(set(py_all), expected_public_symbols | {"plugin", "ui"})
        self.assertTrue(set(py_all).isdisjoint(excluded_internal_symbols))
        self.assertNotIn("DemoPlugin", py_all)

        # Root __init__.py must actually import every public runtime/base symbol from turboism._runtime.
        imported_from_runtime: set[str] = set()
        for node in py_tree.body:
            if isinstance(node, ast.ImportFrom) and node.module == "turboism._runtime":
                imported_from_runtime.update(alias.name for alias in node.names)
        self.assertTrue(expected_public_symbols.issubset(imported_from_runtime))
        self.assertIn("ScriptCancelledError", imported_from_runtime)

        # Root __init__.pyi must explicitly re-export all public symbols with `X as X`.
        for symbol in sorted(expected_public_symbols):
            self.assertIn(f"    {symbol} as {symbol},", pyi_code)

        # Existing `from turboism import <SubmoduleSymbol>` compatibility remains intact.
        self.assertIn("from turboism.plugin import *", py_code)
        self.assertIn("import turboism.plugin as plugin", py_code)

    def test_collect_record_promoted_properties_direct_transitive_and_guardrails(self) -> None:
        grandparent = _make_class(
            "dev/turboism/sdk/demo/RootContract",
            super_name=None,
            access=ACC_PUBLIC | ACC_INTERFACE,
            methods=[
                MethodInfo(ACC_PUBLIC, "id", "()Ljava/lang/String;", Attributes()),
                MethodInfo(ACC_PUBLIC, "nonColliding", "()Ljava/lang/String;", Attributes()),
                MethodInfo(
                    ACC_PUBLIC, "withParam", "(Ljava/lang/String;)Ljava/lang/String;", Attributes()
                ),
                MethodInfo(ACC_PUBLIC, "sideEffect", "()V", Attributes()),
                MethodInfo(
                    ACC_PUBLIC | ACC_STATIC,
                    "factory",
                    "(Ljava/lang/String;)Ldev/turboism/sdk/demo/RootContract;",
                    Attributes(),
                ),
            ],
        )
        parent = _make_class(
            "dev/turboism/sdk/demo/ChildContract",
            super_name=None,
            interfaces=[grandparent.name],
            access=ACC_PUBLIC | ACC_INTERFACE,
            methods=[
                MethodInfo(ACC_PUBLIC, "kind", "()Ljava/lang/String;", Attributes()),
            ],
        )
        rec = _make_class(
            "dev/turboism/sdk/demo/Before",
            interfaces=[parent.name],
            access=ACC_PUBLIC | ACC_FINAL,
            is_record=True,
            record_components=[
                ("id", "Ljava/lang/String;"),
                ("kind", "Ljava/lang/String;"),
                ("withParam", "Ljava/lang/String;"),
                ("sideEffect", "Ljava/lang/String;"),
                ("factory", "Ljava/lang/String;"),
            ],
        )
        proxy = _make_class(
            "dev/turboism/sdk/demo/BeforeVeto",
            interfaces=[parent.name],
            access=ACC_PUBLIC | ACC_FINAL,
            methods=[
                MethodInfo(ACC_PUBLIC, "id", "()Ljava/lang/String;", Attributes()),
                MethodInfo(ACC_PUBLIC, "kind", "()Ljava/lang/String;", Attributes()),
                MethodInfo(ACC_PUBLIC, "veto", "(Ljava/lang/String;)V", Attributes()),
            ],
        )
        rec_override = _make_class(
            "dev/turboism/sdk/demo/After",
            interfaces=[parent.name],
            access=ACC_PUBLIC | ACC_FINAL,
            is_record=True,
            record_components=[("id", "Ljava/lang/String;")],
            methods=[
                MethodInfo(ACC_PUBLIC, "kind", "()Ljava/lang/String;", Attributes()),
            ],
        )

        classes = [grandparent, parent, rec, proxy, rec_override]
        admitted_by_name = {c.name: c for c in classes}
        kinds = gen._classify_admitted_classes(classes)
        members_by_owner: dict[str, list[gen.AdmittedMember]] = {}
        mid = 1
        for c in classes:
            owner_members: list[gen.AdmittedMember] = []
            for m in c.methods:
                if m.name == "<init>":
                    continue
                params, ret = gen.parse_method_descriptor(m.descriptor)
                owner_binary = c.name.replace("/", ".")
                owner_members.append(
                    gen.AdmittedMember(
                        method_id=mid,
                        owner_internal=c.name,
                        owner_binary=owner_binary,
                        owner_java=owner_binary.replace("$", "."),
                        owner_is_interface=bool(c.access & ACC_INTERFACE),
                        name=m.name,
                        snake_name=gen.to_snake_case(m.name),
                        descriptor=m.descriptor,
                        is_static=bool(m.access & ACC_STATIC),
                        is_constructor=False,
                        params=params,
                        param_names=tuple(f"arg_{i}" for i in range(len(params))),
                        return_type=ret,
                        requires_ui_thread=False,
                        param_type_descriptors=tuple(p.descriptor for p in params),
                    )
                )
                mid += 1
            members_by_owner[c.name] = owner_members

        promoted = gen.collect_record_promoted_properties(
            classes, admitted_by_name, kinds, members_by_owner
        )
        self.assertEqual(promoted.get(grandparent.name), {"id"})
        self.assertEqual(promoted.get(parent.name), {"kind"})
        self.assertEqual(promoted.get(proxy.name), {"id", "kind"})
        self.assertEqual(promoted.get(rec_override.name), {"kind"})
        self.assertNotIn(rec.name, promoted)

    def test_zero_record_interface_collisions_and_no_override_ignores_contract_guard(self) -> None:
        from sdk_api_compat_python import (
            extract_python_package_surface,
            find_record_interface_method_collisions,
        )

        committed_surface = json.loads(
            (ROOT / "sdk/api-contracts/python-current.json").read_text(encoding="utf-8")
        )
        self.assertEqual(
            find_record_interface_method_collisions(committed_surface),
            [],
            "Committed sdk/api-contracts/python-current.json must have zero record-field vs "
            "ancestor interface-method collisions",
        )

        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)
            generated_root = pkg_out / "turboism"

            generated_surface = extract_python_package_surface(generated_root)
            self.assertEqual(
                find_record_interface_method_collisions(generated_surface),
                [],
                "Generated Python SDK must have zero record-field vs ancestor interface-method collisions",
            )

            offending_files: list[str] = []
            for path in sorted(generated_root.rglob("*")):
                if path.suffix in (".py", ".pyi"):
                    text = path.read_text(encoding="utf-8")
                    if "reportIncompatibleMethodOverride" in text:
                        offending_files.append(str(path.relative_to(generated_root)))
            self.assertEqual(
                offending_files,
                [],
                f"Generated SDK files must not contain reportIncompatibleMethodOverride: {offending_files}",
            )
