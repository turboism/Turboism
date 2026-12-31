"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import json
import sys
import tempfile
import warnings
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    Attributes,
    FieldInfo,
    MethodInfo,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.deprecation_base import _RuntimeDeprecationWarningBase


class RuntimeDeprecationWarningPart1Test(_RuntimeDeprecationWarningBase):
    def test_generated_deprecated_record_methods_and_static_field_emit_warnings(
        self,
    ) -> None:

        from sdk_api_baseline_common import encode_string
        from sdk_api_baseline_model import Annotation

        def _dep_ann(since: str, for_removal: bool = False) -> Annotation:
            pairs: list[tuple[str, str]] = []
            if since:
                pairs.append(("since", encode_string(since)))
            if for_removal:
                pairs.append(("forRemoval", "boolean:true"))
            return Annotation(descriptor="Ljava/lang/Deprecated;", pairs=tuple(pairs))

        rec_cls = _make_class(
            "dev/turboism/sdk/demo/LegacyContribution",
            is_record=True,
            record_components=[("enabled", "Z")],
        )
        rec_cls.attributes.visible_annotations.append(_dep_ann("0.70.19"))

        svc_cls = _make_class(
            "dev/turboism/sdk/demo/LegacyService",
            access=ACC_PUBLIC | ACC_INTERFACE,
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="legacyCall",
                    descriptor="()Ljava/lang/String;",
                    attributes=Attributes(
                        visible_annotations=[_dep_ann("0.70.0", for_removal=True)]
                    ),
                ),
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="activeCall",
                    descriptor="()Ljava/lang/String;",
                    attributes=Attributes(),
                ),
            ],
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL,
                    name="OLD_INSTANCE",
                    descriptor="Ldev/turboism/sdk/demo/LegacyService;",
                    attributes=Attributes(visible_annotations=[_dep_ann("0.68.0")]),
                    declaration_index=0,
                ),
            ],
        )

        enum_cls = _make_class(
            "dev/turboism/sdk/demo/LegacyCommand",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_ENUM,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="STOP",
                    descriptor="Ldev/turboism/sdk/demo/LegacyCommand;",
                    attributes=Attributes(),
                    declaration_index=0,
                )
            ],
        )
        enum_cls.attributes.visible_annotations.append(_dep_ann("0.70.0", for_removal=True))

        admitted = [rec_cls, svc_cls, enum_cls]
        members = [
            gen.AdmittedMember(
                method_id=101,
                owner_internal=svc_cls.name,
                owner_binary="dev.turboism.sdk.demo.LegacyService",
                owner_java="dev.turboism.sdk.demo.LegacyService",
                owner_is_interface=True,
                name="legacyCall",
                snake_name="legacy_call",
                descriptor="()Ljava/lang/String;",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=gen.parse_type("Ljava/lang/String;")[0],
                requires_ui_thread=False,
                is_read_only=True,
                deprecated=True,
                deprecated_since="0.70.0",
                deprecated_for_removal=True,
            ),
            gen.AdmittedMember(
                method_id=102,
                owner_internal=svc_cls.name,
                owner_binary="dev.turboism.sdk.demo.LegacyService",
                owner_java="dev.turboism.sdk.demo.LegacyService",
                owner_is_interface=True,
                name="activeCall",
                snake_name="active_call",
                descriptor="()Ljava/lang/String;",
                is_static=False,
                is_constructor=False,
                params=[],
                param_names=[],
                return_type=gen.parse_type("Ljava/lang/String;")[0],
                requires_ui_thread=False,
                is_read_only=True,
            ),
        ]
        constants_by_owner = {
            svc_cls.name: [
                gen.AdmittedConstant(
                    owner_internal=svc_cls.name,
                    name="OLD_INSTANCE",
                    python_name="OLD_INSTANCE",
                    descriptor="Ldev/turboism/sdk/demo/LegacyService;",
                    jvm_type=gen.parse_type("Ldev/turboism/sdk/demo/LegacyService;")[0],
                    literal_expr=None,
                    method_id=103,
                    deprecated=True,
                    deprecated_since="0.68.0",
                )
            ]
        }
        catalog = {
            "types": {
                rec_cls.name: {
                    "summary": "Legacy contribution.",
                    "deprecated": "Use HostTableSurfaceService instead.",
                },
            },
            "methods": {
                svc_cls.name: {
                    "legacyCall": [
                        {
                            "arity": 0,
                            "paramTypes": [],
                            "paramNames": [],
                            "summary": "Old call.",
                            "deprecated": "Use PreviewFrameService instead.",
                        }
                    ],
                },
            },
            "fields": {
                svc_cls.name: {
                    "OLD_INSTANCE": {
                        "summary": "Old singleton.",
                        "deprecated": "Use active_instance() instead.",
                    },
                },
            },
        }

        with tempfile.TemporaryDirectory() as raw_tmp:
            out_dir = Path(raw_tmp)
            gen.render_python_sdk_package(
                admitted,
                members,
                constants_by_owner,
                out_dir,
                javadoc_catalog=catalog,
            )

            # Import the generated package in isolation and verify no warnings on import.
            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(out_dir))
            try:
                with warnings.catch_warnings(record=True) as import_warnings:
                    warnings.simplefilter("always")
                    demo_mod = importlib.import_module("turboism.demo")
                    runtime_mod = importlib.import_module("turboism._runtime")
                dep_import_warnings = [
                    w for w in import_warnings if issubclass(w.category, DeprecationWarning)
                ]
                self.assertEqual(dep_import_warnings, [])

                # 1. Constructing deprecated record emits DeprecationWarning with since + replacement.
                with warnings.catch_warnings(record=True) as rec_warnings:
                    warnings.simplefilter("always")
                    contrib = demo_mod.LegacyContribution(enabled=True)
                self.assertTrue(contrib.enabled)
                self.assertEqual(len(rec_warnings), 1)
                self.assertTrue(issubclass(rec_warnings[0].category, DeprecationWarning))
                rec_msg = str(rec_warnings[0].message)
                self.assertIn("LegacyContribution", rec_msg)
                self.assertIn("0.70.19", rec_msg)
                self.assertIn("HostTableSurfaceService", rec_msg)

                # 2. Calling deprecated method emits DeprecationWarning and preserves return value.
                class _StubConn:
                    def enqueue_release(self, _handle_id: int) -> None:
                        pass

                    def invoke_method(
                        self,
                        *,
                        method_id: int,
                        handle_id: int | None,
                        args: tuple[object, ...],
                    ) -> object:
                        return f"result:{method_id}:{handle_id}"

                stub_conn = _StubConn()
                svc = demo_mod.LegacyService(7, stub_conn)
                with warnings.catch_warnings(record=True) as meth_warnings:
                    warnings.simplefilter("always")
                    res = svc.legacy_call()
                self.assertEqual(res, "result:101:7")
                self.assertEqual(len(meth_warnings), 1)
                self.assertTrue(issubclass(meth_warnings[0].category, DeprecationWarning))
                meth_msg = str(meth_warnings[0].message)
                self.assertIn("LegacyService.legacy_call", meth_msg)
                self.assertIn("0.70.0", meth_msg)
                self.assertIn("scheduled for removal", meth_msg)
                self.assertIn("PreviewFrameService", meth_msg)

                # 3. Non-deprecated method emits no warning.
                with warnings.catch_warnings(record=True) as ok_warnings:
                    warnings.simplefilter("always")
                    res_ok = svc.active_call()
                self.assertEqual(res_ok, "result:102:7")
                self.assertEqual(ok_warnings, [])

                # 4. Accessing deprecated _SdkStaticField emits DeprecationWarning and preserves return value.
                prev_conn = runtime_mod._current_connection
                runtime_mod._current_connection = lambda: stub_conn
                try:
                    with warnings.catch_warnings(record=True) as field_warnings:
                        warnings.simplefilter("always")
                        field_val = demo_mod.LegacyService.OLD_INSTANCE
                    self.assertEqual(field_val, "result:103:None")
                    self.assertEqual(len(field_warnings), 1)
                    self.assertTrue(issubclass(field_warnings[0].category, DeprecationWarning))
                    field_msg = str(field_warnings[0].message)
                    self.assertIn("LegacyService.OLD_INSTANCE", field_msg)
                    self.assertIn("0.68.0", field_msg)
                    self.assertIn("active_instance()", field_msg)
                finally:
                    runtime_mod._current_connection = prev_conn
            finally:
                sys.path.remove(str(out_dir))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_pep702_pyi_stubs_and_expanded_runtime_deprecation_warnings(self) -> None:

        from sdk_api_baseline_common import encode_string
        from sdk_api_baseline_model import Annotation

        def _dep_ann(since: str, for_removal: bool = False) -> Annotation:
            pairs: list[tuple[str, str]] = []
            if since:
                pairs.append(("since", encode_string(since)))
            if for_removal:
                pairs.append(("forRemoval", "boolean:true"))
            return Annotation(descriptor="Ljava/lang/Deprecated;", pairs=tuple(pairs))

        svc_cls = _make_class(
            "dev/turboism/sdk/demo/OverloadService",
            access=ACC_PUBLIC | ACC_INTERFACE,
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="compute",
                    descriptor="(I)Ljava/lang/String;",
                    attributes=Attributes(visible_annotations=[_dep_ann("0.70.18")]),
                ),
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="compute",
                    descriptor="(Ljava/lang/String;)Ljava/lang/String;",
                    attributes=Attributes(),
                ),
            ],
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL,
                    name="OLD_LIMIT",
                    descriptor="I",
                    attributes=Attributes(visible_annotations=[_dep_ann("0.70.18")]),
                    declaration_index=0,
                ),
            ],
        )

        enum_cls = _make_class(
            "dev/turboism/sdk/demo/Mode",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_ENUM,
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="ACTIVE",
                    descriptor="Ldev/turboism/sdk/demo/Mode;",
                    attributes=Attributes(),
                    declaration_index=0,
                ),
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_ENUM,
                    name="LEGACY",
                    descriptor="Ldev/turboism/sdk/demo/Mode;",
                    attributes=Attributes(
                        visible_annotations=[_dep_ann("0.70.18", for_removal=True)]
                    ),
                    declaration_index=1,
                ),
            ],
        )

        members = [
            gen.AdmittedMember(
                method_id=201,
                owner_internal=svc_cls.name,
                owner_binary="dev.turboism.sdk.demo.OverloadService",
                owner_java="dev.turboism.sdk.demo.OverloadService",
                owner_is_interface=True,
                name="compute",
                snake_name="compute",
                descriptor="(I)Ljava/lang/String;",
                is_static=False,
                is_constructor=False,
                params=[gen.parse_type("I")[0]],
                param_names=["code"],
                return_type=gen.parse_type("Ljava/lang/String;")[0],
                requires_ui_thread=False,
                is_read_only=True,
                deprecated=True,
                deprecated_since="0.70.18",
            ),
            gen.AdmittedMember(
                method_id=202,
                owner_internal=svc_cls.name,
                owner_binary="dev.turboism.sdk.demo.OverloadService",
                owner_java="dev.turboism.sdk.demo.OverloadService",
                owner_is_interface=True,
                name="compute",
                snake_name="compute",
                descriptor="(Ljava/lang/String;)Ljava/lang/String;",
                is_static=False,
                is_constructor=False,
                params=[gen.parse_type("Ljava/lang/String;")[0]],
                param_names=["label"],
                return_type=gen.parse_type("Ljava/lang/String;")[0],
                requires_ui_thread=False,
                is_read_only=True,
            ),
        ]
        constants_by_owner = {
            svc_cls.name: [
                gen.AdmittedConstant(
                    owner_internal=svc_cls.name,
                    name="OLD_LIMIT",
                    python_name="OLD_LIMIT",
                    descriptor="I",
                    jvm_type=gen.parse_type("I")[0],
                    literal_expr="42",
                    method_id=None,
                    deprecated=True,
                    deprecated_since="0.70.18",
                )
            ]
        }

        with tempfile.TemporaryDirectory() as raw_tmp:
            out_dir = Path(raw_tmp)
            gen.render_python_sdk_package(
                [svc_cls, enum_cls],
                members,
                constants_by_owner,
                out_dir,
            )

            py_text = (out_dir / "turboism" / "demo" / "__init__.py").read_text(encoding="utf-8")
            pyi_text = (out_dir / "turboism" / "demo" / "__init__.pyi").read_text(encoding="utf-8")

            # Runtime .py must never import typing_extensions.
            self.assertNotIn("typing_extensions", py_text)

            # Stub .pyi must use version-gated PEP 702 deprecated import and decorate only the deprecated overload.
            self.assertIn("if sys.version_info >= (3, 13):", pyi_text)
            self.assertIn("from warnings import deprecated", pyi_text)
            self.assertIn("from typing_extensions import deprecated", pyi_text)
            self.assertEqual(pyi_text.count("@deprecated("), 1)
            self.assertIn("deprecated since 0.70.18", pyi_text)

            saved_modules = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_modules):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(out_dir))
            try:
                with warnings.catch_warnings(record=True) as import_warnings:
                    warnings.simplefilter("always")
                    demo_mod = importlib.import_module("turboism.demo")
                    runtime_mod = importlib.import_module("turboism._runtime")
                dep_import = [
                    w for w in import_warnings if issubclass(w.category, DeprecationWarning)
                ]
                self.assertEqual(dep_import, [])

                class _StubConn:
                    def enqueue_release(self, _handle_id: int) -> None:
                        pass

                    def invoke_method(
                        self, *, method_id: int, handle_id: int | None, args: tuple[object, ...]
                    ) -> object:
                        return f"{method_id}:{args}"

                    def invoke_overload(
                        self,
                        *,
                        owner: str,
                        member: str,
                        handle_id: int | None,
                        args: tuple[object, ...],
                    ) -> object:
                        return f"{owner}.{member}:{args}"

                svc = demo_mod.OverloadService(11, _StubConn())

                # 1. Partial overload: deprecated int overload warns; active str overload is silent.
                with warnings.catch_warnings(record=True) as int_warnings:
                    warnings.simplefilter("always")
                    r_int = svc.compute(5)
                self.assertEqual(r_int, "dev.turboism.sdk.demo.OverloadService.compute:(5,)")
                self.assertEqual(len(int_warnings), 1)
                self.assertTrue(issubclass(int_warnings[0].category, DeprecationWarning))
                self.assertIn("0.70.18", str(int_warnings[0].message))

                with warnings.catch_warnings(record=True) as str_warnings:
                    warnings.simplefilter("always")
                    r_str = svc.compute("ok")
                self.assertEqual(r_str, "dev.turboism.sdk.demo.OverloadService.compute:('ok',)")
                self.assertEqual(str_warnings, [])

                # 2. Deprecated literal constant warns and returns the literal value.
                with warnings.catch_warnings(record=True) as const_warnings:
                    warnings.simplefilter("always")
                    limit_val = demo_mod.OverloadService.OLD_LIMIT
                self.assertEqual(limit_val, 42)
                self.assertEqual(len(const_warnings), 1)
                self.assertTrue(issubclass(const_warnings[0].category, DeprecationWarning))
                self.assertIn("OLD_LIMIT", str(const_warnings[0].message))

                # 3. Deprecated enum member warns on access; active member is silent.
                with warnings.catch_warnings(record=True) as enum_warnings:
                    warnings.simplefilter("always")
                    legacy_member = demo_mod.Mode.LEGACY
                    active_member = demo_mod.Mode.ACTIVE
                self.assertEqual(legacy_member.name, "LEGACY")
                self.assertEqual(active_member.name, "ACTIVE")
                self.assertEqual(len(enum_warnings), 1)
                self.assertTrue(issubclass(enum_warnings[0].category, DeprecationWarning))
                self.assertIn("Mode.LEGACY", str(enum_warnings[0].message))
                self.assertIn("scheduled for removal", str(enum_warnings[0].message))

                # 4. Wire deserialization of deprecated enum member must NOT emit a warning.
                with warnings.catch_warnings(record=True) as wire_warnings:
                    warnings.simplefilter("always")
                    decoded = runtime_mod.BridgeConnection.from_wire(
                        _StubConn(),
                        {"$e": "dev.turboism.sdk.demo.Mode", "v": "LEGACY"},
                    )
                self.assertIs(decoded, legacy_member)
                self.assertEqual(wire_warnings, [])
            finally:
                sys.path.remove(str(out_dir))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_modules)

    def test_read_only_manifest_schema_overload_builder_and_drift_fixes(self) -> None:
        def classify(
            owner: str,
            name: str,
            desc: str,
            *,
            is_static: bool = False,
            owner_is_pure_builder: bool = False,
            manifest: gen.ReadOnlyManifest | None = None,
        ) -> bool:
            params, ret = gen.parse_method_descriptor(desc)
            return gen.method_is_read_only(
                owner,
                name,
                is_static,
                False,
                ret,
                False,
                descriptor=desc,
                params=params,
                owner_is_pure_builder=owner_is_pure_builder,
                manifest=manifest,
            )

        # 6 confirmed mutating drift fixes + PhysicsSimulatorService write methods must be read_only=False
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/model/AnimationDocument",
                "relinkResource",
                "(Ljava/lang/String;Ldev/turboism/sdk/ui/UserFileHandle;)Ldev/turboism/sdk/cubism/model/AnimationResourceEntry;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "controlOwAudio",
                "(Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$OwAudioControlRequest;)Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$OwAudioPreviewState;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/owmotion/OwMotionService",
                "previewPlay",
                "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/owmotion/OwMotionService$MotionPreviewState;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/owmotion/OwMotionService",
                "previewStop",
                "()Ldev/turboism/sdk/cubism/owmotion/OwMotionService$MotionPreviewState;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/owuserdata/OwUserDataService",
                "unloadUserData",
                "()Ldev/turboism/sdk/cubism/owuserdata/OwUserDataService$UserDataSnapshot;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/textureatlas/TextureAtlasEditorSession",
                "confirmEditor",
                "()Z",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/physics/PhysicsSimulatorService",
                "simulate",
                "(Ldev/turboism/sdk/cubism/physics/PhysicsSimulatorService$SimulationRequest;)Ldev/turboism/sdk/cubism/physics/PhysicsSimulatorService$SimulationResult;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/physics/PhysicsSimulatorService",
                "cleanInvalidParameters",
                "()I",
            )
        )

        # Confirmed read-only drift fixes (in-memory exports, Builder, read-only getters) must be read_only=True
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "exportPresetsXml",
                "()[B",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "exportPresetsJson",
                "(Ljava/util/List;)Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$MotionSyncJsonExportResult;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "exportMotionSyncJson",
                "()Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$MotionSyncJsonExportResult;",
            )
        )
        # File-writing overload remains read_only=False via descriptor-level manifest entry
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
                "exportMotionSyncJson",
                "(Ldev/turboism/sdk/ui/UserFileHandle;)Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$MotionSyncJsonExportResult;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/physics/PhysicsSimulatorService",
                "exportPresetsXml",
                "()[B",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/physics/PhysicsSimulatorService",
                "exportPhysicsJson",
                "(Z)Ldev/turboism/sdk/cubism/physics/PhysicsSimulatorService$PhysicsJsonExportResult;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/CubismMocExportSettings$Builder",
                "exportType",
                "(Ldev/turboism/sdk/cubism/model/CubismMocExportType;)Ldev/turboism/sdk/cubism/model/CubismMocExportSettings$Builder;",
                owner_is_pure_builder=True,
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/CubismMocExportSettings$Builder",
                "exportType",
                "(Ljava/util/Optional;)Ldev/turboism/sdk/cubism/model/CubismMocExportSettings$Builder;",
                owner_is_pure_builder=True,
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/backup/BackupLifecycleEvent$BeforeVeto",
                "trigger",
                "()Ljava/lang/String;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/filechooser/FileChooserHistoryService",
                "exportRecentDirectory",
                "()Ljava/util/Optional;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/filechooser/FileChooserHistoryService",
                "exportSeparationEnabled",
                "()Z",
            )
        )

        # Pure in-memory *Builder rule allows fluent config setters but fails closed for void/Registration/IO/callbacks
        empty_manifest = gen.ReadOnlyManifest(by_owner_method={}, by_owner_method_descriptor={})
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/SyntheticConfig$Builder",
                "exportMode",
                "(I)Ldev/turboism/sdk/cubism/model/SyntheticConfig$Builder;",
                owner_is_pure_builder=True,
                manifest=empty_manifest,
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/model/SyntheticConfig$Builder",
                "reset",
                "()V",
                owner_is_pure_builder=True,
                manifest=empty_manifest,
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/model/SyntheticConfig$Builder",
                "register",
                "()Ldev/turboism/sdk/plugin/Registration;",
                owner_is_pure_builder=True,
                manifest=empty_manifest,
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/model/SyntheticConfig$Builder",
                "writeTo",
                "(Ldev/turboism/sdk/ui/UserFileHandle;)Ldev/turboism/sdk/cubism/model/SyntheticConfig$Builder;",
                owner_is_pure_builder=True,
                manifest=empty_manifest,
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/model/SyntheticConfig$Builder",
                "onCommit",
                "(Ljava/util/function/Consumer;)Ldev/turboism/sdk/cubism/model/SyntheticConfig$Builder;",
                owner_is_pure_builder=True,
                manifest=empty_manifest,
            )
        )

        # AutoCloseable *Builder is not considered a pure in-memory builder
        closable_builder = _make_class(
            "dev/turboism/sdk/cubism/model/Session$Builder",
            interfaces=["java/lang/AutoCloseable"],
        )
        pure_builder = _make_class("dev/turboism/sdk/cubism/model/PureConfig$Builder")
        self.assertFalse(gen._is_pure_memory_builder_class(closable_builder, {}))
        self.assertTrue(gen._is_pure_memory_builder_class(pure_builder, {}))

        # Manifest schema validation rejects duplicates, mixed descriptor/base entries, and invalid schemaVersion
        with tempfile.TemporaryDirectory() as tmp:
            bad_dup = Path(tmp) / "dup.json"
            bad_dup.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/A",
                                "method": "foo",
                                "readOnly": True,
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/A",
                                "method": "foo",
                                "readOnly": False,
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Duplicate manifest entry"):
                gen.load_read_only_manifest(bad_dup)

            bad_mix = Path(tmp) / "mix.json"
            bad_mix.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "entries": [
                            {
                                "owner": "dev/turboism/sdk/cubism/A",
                                "method": "foo",
                                "readOnly": True,
                            },
                            {
                                "owner": "dev/turboism/sdk/cubism/A",
                                "method": "foo",
                                "descriptor": "()I",
                                "readOnly": False,
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Ambiguous manifest entries"):
                gen.load_read_only_manifest(bad_mix)

            bad_ver = Path(tmp) / "ver.json"
            bad_ver.write_text(
                json.dumps({"schemaVersion": 2, "entries": []}),
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Unsupported read-only manifest schemaVersion"):
                gen.load_read_only_manifest(bad_ver)

        # Overload aggregation: READ_ONLY_BITS distinguishes per methodId while Python stub stays conservative
        ms_cls = _make_class(
            "dev/turboism/sdk/cubism/motionsync/MotionSyncService",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        m_mem = _make_member(
            0,
            ms_cls.name,
            "exportMotionSyncJson",
            "()Ljava/lang/String;",
        )
        m_mem.is_read_only = True
        m_file = _make_member(
            1,
            ms_cls.name,
            "exportMotionSyncJson",
            "(Ljava/lang/String;)Ljava/lang/String;",
        )
        m_file.is_read_only = False
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            pkg_out = Path(tmp) / "pkg"
            gen.render_java_dispatcher([ms_cls], [m_mem, m_file], java_out)
            gen.render_python_sdk_package([ms_cls], [m_mem, m_file], {}, pkg_out)
            java_src = java_out.read_text(encoding="utf-8")
            self.assertIn(
                "private static final long[] READ_ONLY_BITS = new long[] {0x0000000000000001L};",
                java_src,
            )
            py_src = (pkg_out / "turboism" / "cubism" / "motionsync" / "__init__.py").read_text(
                encoding="utf-8"
            )
            self.assertIn(
                'self._invoke_overload("dev.turboism.sdk.cubism.motionsync.MotionSyncService", "exportMotionSyncJson", args, read_only=False',
                py_src,
            )
