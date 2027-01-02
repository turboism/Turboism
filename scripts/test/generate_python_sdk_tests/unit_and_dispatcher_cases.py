"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import inspect
import pkgutil
import re
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from generate_python_sdk_tests.common import (
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
    ConstantPool,
    _FakeConstantPool,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)


class GeneratePythonSdkUnitTest(unittest.TestCase):
    def test_decode_constant_value_primitives_and_strings(self) -> None:
        f_bits = struct.unpack(">I", struct.pack(">f", 1.5))[0]
        f_nan = struct.unpack(">I", struct.pack(">f", float("nan")))[0]
        f_inf = struct.unpack(">I", struct.pack(">f", float("-inf")))[0]
        d_bits = struct.unpack(">Q", struct.pack(">d", 3.25))[0]
        d_inf = struct.unpack(">Q", struct.pack(">d", float("inf")))[0]
        cp: ConstantPool = _FakeConstantPool(  # type: ignore[assignment]
            {
                1: (1, "turboism.cubism.model.read"),
                2: (8, 1),
                3: (3, 1),
                4: (3, 0),
                5: (3, 0xFFFFFFFF),  # -1 signed int
                6: (3, ord("A")),
                7: (5, (1 << 64) - 5),  # -5 signed long
                8: (4, f_bits),
                9: (4, f_nan),
                10: (4, f_inf),
                11: (6, d_bits),
                12: (6, d_inf),
            }
        )
        self.assertEqual(
            gen.decode_constant_value(cp, 2, "Ljava/lang/String;"),
            "'turboism.cubism.model.read'",
        )
        self.assertEqual(gen.decode_constant_value(cp, 3, "Z"), "True")
        self.assertEqual(gen.decode_constant_value(cp, 4, "Z"), "False")
        self.assertEqual(gen.decode_constant_value(cp, 5, "I"), "-1")
        self.assertEqual(gen.decode_constant_value(cp, 6, "C"), "'A'")
        self.assertEqual(gen.decode_constant_value(cp, 7, "J"), "-5")
        self.assertEqual(gen.decode_constant_value(cp, 8, "F"), "1.5")
        self.assertEqual(gen.decode_constant_value(cp, 9, "F"), 'float("nan")')
        self.assertEqual(gen.decode_constant_value(cp, 10, "F"), 'float("-inf")')
        self.assertEqual(gen.decode_constant_value(cp, 11, "D"), "3.25")
        self.assertEqual(gen.decode_constant_value(cp, 12, "D"), 'float("inf")')

    def test_validate_c3_mro_rejects_inconsistent_hierarchy(self) -> None:
        a = _make_class("dev/turboism/sdk/A")
        b = _make_class("dev/turboism/sdk/B")
        x = _make_class("dev/turboism/sdk/X", interfaces=[a.name, b.name])
        y = _make_class("dev/turboism/sdk/Y", interfaces=[b.name, a.name])
        z = _make_class("dev/turboism/sdk/Z", interfaces=[x.name, y.name])
        classes = [a, b, x, y, z]
        kinds = {c.name: "obj" for c in classes}
        emitted = {
            a.name: [],
            b.name: [],
            x.name: [a.name, b.name],
            y.name: [b.name, a.name],
            z.name: [x.name, y.name],
        }
        with self.assertRaises(ValueError) as ctx:
            gen.validate_c3_mro(classes, emitted, kinds)
        self.assertIn("MRO conflict", str(ctx.exception))

    def test_topological_sort_orders_bases_before_subclasses_and_detects_cycles(
        self,
    ) -> None:
        sub = _make_class("dev/turboism/sdk/A_Sub")
        base = _make_class("dev/turboism/sdk/Z_Base")
        ordered = gen.topological_sort_classes(
            [sub, base], lambda c: {base.name} if c is sub else set()
        )
        self.assertEqual([c.name for c in ordered], [base.name, sub.name])

        with self.assertRaises(ValueError):
            gen.topological_sort_classes(
                [sub, base],
                lambda c: {base.name} if c is sub else {sub.name},
            )

    def test_full_sdk_generation_imports_mro_and_bytecode_parity(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, by_name = gen.collect_sdk_model(sdk_dir)
        admitted_by_name = {c.name: c for c in admitted}
        admitted_set = set(admitted_by_name)
        kinds = gen._classify_admitted_classes(admitted)
        emitted_bases = gen.compute_emitted_bases(admitted, admitted_by_name, kinds)

        # Ensure excluded types never leak into emitted base classes or constants
        for bases in emitted_bases.values():
            for base in bases:
                self.assertFalse(base.startswith("dev/turboism/sdk/ui/window/"))
                self.assertFalse(base.startswith("javax/swing/"))
                self.assertFalse(base.startswith("java/awt/"))
                self.assertFalse(base.startswith("dev/turboism/internal/"))
                self.assertFalse(base.startswith("com/live2d/"))

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            java_out = tmp_path / "GeneratedSdkDispatcher.java"
            pkg_out = tmp_path / "pkg"
            gen.render_java_dispatcher(admitted, members, java_out)
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)

            # Verify fresh subprocess import of root and cross-module child subpackages
            for mod_name in (
                "turboism",
                "turboism.cubism.edit",
                "turboism.cubism",
                "turboism.cubism.hook",
                "turboism.config",
                "turboism.ui",
                "turboism.permission",
                "turboism.runtime",
            ):
                proc = subprocess.run(
                    [
                        sys.executable,
                        "-c",
                        f"import sys; sys.path.insert(0, {str(pkg_out)!r}); import {mod_name}",
                    ],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertEqual(proc.returncode, 0, f"Importing {mod_name} failed:\n{proc.stderr}")

            # Import every generated subpackage and run full bytecode parity audit in-process
            sys.path.insert(0, str(pkg_out))
            try:
                for mod_key in list(sys.modules):
                    if mod_key == "turboism" or mod_key.startswith("turboism."):
                        del sys.modules[mod_key]
                import turboism  # noqa: F401

                for info in pkgutil.walk_packages([str(pkg_out / "turboism")], prefix="turboism."):
                    if info.name.endswith("._runtime"):
                        continue
                    importlib.import_module(info.name)

                from turboism._runtime import (
                    _GENERATED_CLASSES,
                    ClosableSdkObject,
                    SdkEnum,
                    SdkException,
                    SdkObject,
                    SdkRecord,
                    _is_handle_proxy_class,
                )
                from turboism.action import ActionRegistry
                from turboism.config import PluginConfigChangedEvent
                from turboism.cubism import CubismPlugin, CubismServiceException
                from turboism.cubism.backup import BackupSyncTarget
                from turboism.cubism.command import (
                    EditorExternalAppSettingsRequest,
                    EditorModelingStatisticsRequest,
                    EditorParameterizedRequest,
                )
                from turboism.cubism.edit import (
                    EditCancelledException,
                    EditSessionException,
                    EditUnavailableException,
                )
                from turboism.cubism.event import ParameterValueEvent
                from turboism.cubism.mesh.automesh import AutoMeshResult
                from turboism.cubism.model import (
                    Deformer,
                    Part,
                    PartAppearanceAccess,
                    RotationDeformer,
                    WarpDeformer,
                )
                from turboism.event import CancellableEvent, TurboismEvent
                from turboism.permission import PermissionIds
                from turboism.plugin import Registration, TurboismPlugin
                from turboism.runtime import RuntimeSettings
                from turboism.ui import CanvasHintHandle

                self.assertTrue(issubclass(WarpDeformer, Deformer))
                self.assertTrue(issubclass(RotationDeformer, Deformer))
                self.assertTrue(issubclass(Part, PartAppearanceAccess))
                self.assertTrue(issubclass(CanvasHintHandle, Registration))
                self.assertTrue(issubclass(Registration, ClosableSdkObject))
                self.assertTrue(issubclass(CanvasHintHandle, ClosableSdkObject))
                self.assertTrue(issubclass(ClosableSdkObject, SdkObject))
                self.assertIs(CanvasHintHandle.close, Registration.close)
                self.assertIsNot(CanvasHintHandle.close, ClosableSdkObject.close)
                self.assertFalse(hasattr(SdkObject, "close"))
                self.assertFalse(hasattr(SdkObject, "__enter__"))
                self.assertFalse(hasattr(SdkObject, "__exit__"))
                self.assertFalse(issubclass(Deformer, ClosableSdkObject))
                self.assertFalse(issubclass(Part, ClosableSdkObject))
                self.assertTrue(issubclass(EditSessionException, CubismServiceException))
                self.assertTrue(issubclass(EditCancelledException, EditSessionException))
                self.assertTrue(issubclass(EditCancelledException, CubismServiceException))
                self.assertTrue(issubclass(EditUnavailableException, EditSessionException))
                self.assertTrue(issubclass(EditUnavailableException, CubismServiceException))
                self.assertTrue(issubclass(CubismServiceException, SdkException))
                self.assertTrue(
                    issubclass(PluginConfigChangedEvent.Before, PluginConfigChangedEvent)
                )
                self.assertTrue(issubclass(PluginConfigChangedEvent.Before, CancellableEvent))
                self.assertTrue(issubclass(PluginConfigChangedEvent, TurboismEvent))
                self.assertTrue(issubclass(CubismPlugin, TurboismPlugin))

                # Interface-implementing enums inherit both SdkEnum and their admitted SDK interface(s)
                self.assertTrue(issubclass(AutoMeshResult.Cancelled, SdkEnum))
                self.assertTrue(issubclass(AutoMeshResult.Cancelled, AutoMeshResult))
                self.assertIsInstance(AutoMeshResult.Cancelled.INSTANCE, AutoMeshResult)
                self.assertTrue(issubclass(BackupSyncTarget.Noop, SdkEnum))
                self.assertTrue(issubclass(BackupSyncTarget.Noop, BackupSyncTarget))
                self.assertIsInstance(BackupSyncTarget.Noop.INSTANCE, BackupSyncTarget)

                # Records inherit SdkRecord first plus any admitted Java interfaces, while remaining
                # excluded from remote handle proxy classification.
                self.assertTrue(issubclass(RuntimeSettings, SdkRecord))
                self.assertFalse(issubclass(RuntimeSettings, SdkObject))
                self.assertFalse(_is_handle_proxy_class(RuntimeSettings))
                for rec_cls, expected_iface in (
                    (ActionRegistry.SimpleAction, ActionRegistry.Action),
                    (EditorExternalAppSettingsRequest, EditorParameterizedRequest),
                    (EditorModelingStatisticsRequest, EditorParameterizedRequest),
                    (ParameterValueEvent.On, ParameterValueEvent),
                ):
                    self.assertTrue(issubclass(rec_cls, SdkRecord))
                    self.assertTrue(issubclass(rec_cls, expected_iface))
                    self.assertFalse(_is_handle_proxy_class(rec_cls))
                    self.assertIs(rec_cls._invoke, SdkRecord._invoke)
                    self.assertIs(rec_cls._invoke_overload, SdkRecord._invoke_overload)
                self.assertTrue(issubclass(ParameterValueEvent.On, TurboismEvent))
                self.assertTrue(hasattr(ActionRegistry.SimpleAction, "default_shortcut"))
                self.assertTrue(hasattr(EditorExternalAppSettingsRequest, "command_id"))
                self.assertTrue(hasattr(EditorModelingStatisticsRequest, "command_id"))

                # Parity audit: 0 missing inherited public instance methods across all non-enum admitted classes
                def all_supertypes(cname: str) -> list[str]:
                    seen: list[str] = []
                    queue: list[str] = []
                    c = by_name[cname]
                    if c.super_name in admitted_set:
                        queue.append(c.super_name)
                    for iface in c.interfaces:
                        if iface in admitted_set:
                            queue.append(iface)
                    while queue:
                        st = queue.pop(0)
                        if st in seen:
                            continue
                        seen.append(st)
                        sc = by_name[st]
                        if sc.super_name in admitted_set:
                            queue.append(sc.super_name)
                        for iface in sc.interfaces:
                            if iface in admitted_set:
                                queue.append(iface)
                    return seen

                missing_methods: list[tuple[str, str, str]] = []
                for cls in admitted:
                    if cls.access & ACC_ENUM:
                        continue
                    py_cls = _GENERATED_CLASSES[cls.name.replace("/", ".")]
                    rec_comps = (
                        {gen.to_snake_case(rc.name) for rc in cls.attributes.record_components}
                        if cls.is_record
                        else set()
                    )
                    for st in all_supertypes(cls.name):
                        for m in by_name[st].methods:
                            if not (m.access & ACC_PUBLIC) or (
                                m.access & (ACC_STATIC | ACC_BRIDGE | ACC_SYNTHETIC)
                            ):
                                continue
                            if m.name in (
                                "<init>",
                                "<clinit>",
                            ) or not gen.descriptor_allowed(m.descriptor, by_name):
                                continue
                            snake = gen.to_snake_case(m.name)
                            if snake in rec_comps and m.descriptor.startswith("()"):
                                continue
                            if not hasattr(py_cls, snake):
                                missing_methods.append((cls.name, st, snake))
                self.assertEqual(missing_methods, [])

                # Parity audit: 0 missing public static final constants across all admitted classes
                missing_constants: list[tuple[str, str]] = []
                total_constants = 0
                for cls in admitted:
                    py_cls = _GENERATED_CLASSES[cls.name.replace("/", ".")]
                    for f in cls.fields:
                        if not (
                            (f.access & ACC_PUBLIC)
                            and (f.access & ACC_STATIC)
                            and (f.access & ACC_FINAL)
                        ):
                            continue
                        if f.access & (ACC_ENUM | ACC_SYNTHETIC):
                            continue
                        if not gen.descriptor_allowed(f.descriptor, by_name):
                            continue
                        total_constants += 1
                        py_name = gen._safe_ident(f.name)
                        try:
                            inspect.getattr_static(py_cls, py_name)
                        except AttributeError:
                            missing_constants.append((cls.name, f.name))
                self.assertEqual(missing_constants, [])
                self.assertGreaterEqual(total_constants, 128)

                perm_consts = [k for k in PermissionIds.__dict__ if k.isupper()]
                self.assertEqual(len(perm_consts), 99)
                self.assertEqual(
                    PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                    "turboism.cubism.model.read",
                )
            finally:
                sys.path.remove(str(pkg_out))


class GeneratedDispatcherCompanionSplitTest(unittest.TestCase):
    """The generated dispatch surface must stay spread over bounded constant-pool companions."""

    def test_helper_families_move_into_bounded_companions(self) -> None:
        owner = "dev/turboism/sdk/cubism/model/CubismModel"
        members = [
            _make_member(
                method_id=index,
                owner_internal=owner,
                name=f"member{index}",
                descriptor="()V",
            )
            for index in range(250)
        ]
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            with mock.patch.object(gen, "JAVA_COMPANION_LINE_BUDGET", 120):
                gen.render_java_dispatcher([], members, java_out)
            java_src = java_out.read_text(encoding="utf-8")

        self.assertIn("record Candidate(int methodId, Class<?>[] paramTypes) {}", java_src)
        self.assertIn("public final class GeneratedSdkDispatcher", java_src)
        companions = re.findall(r"final class (GeneratedSdkDispatcherCompanion\d+) \{", java_src)
        # Two 200-member chunks under a 120-line budget cannot share one companion class.
        self.assertGreaterEqual(len(companions), 2)
        self.assertEqual(len(companions), len(set(companions)))

        primary = java_src.split(f"final class {companions[0]} {{", 1)[0]
        self.assertNotIn("private static Object invokeChunk", primary)
        self.assertRegex(primary, r"GeneratedSdkDispatcherCompanion\d+\.invokeChunk0\(")
        # Companion helpers are package-private so the primary dispatcher can reach them.
        self.assertIn("    static Object invokeChunk0(", java_src)
        self.assertIn("    static void populateMemberNames0(", java_src)

    def test_animation_package_is_admitted_while_ui_window_remains_excluded(self) -> None:
        service = _make_class(
            "dev/turboism/sdk/cubism/animation/AnimationParameterBookmarkService",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        policy_enum = _make_class(
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkConflictPolicy",
            super_name="java/lang/Enum",
            access=ACC_PUBLIC | ACC_FINAL | ACC_ENUM,
        )
        position_record = _make_class(
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkPosition",
            access=ACC_PUBLIC | ACC_FINAL,
            is_record=True,
            record_components=[("windowX", "I"), ("windowY", "I")],
        )
        window_cls = _make_class("dev/turboism/sdk/ui/window/SecretWindow")
        by_name = {cls.name: cls for cls in (service, policy_enum, position_record, window_cls)}

        self.assertFalse(hasattr(gen, "GATEWAY_DEFERRED_PREFIXES"))
        self.assertTrue(gen.is_admitted_class(service, by_name))
        self.assertTrue(gen.is_admitted_class(policy_enum, by_name))
        self.assertTrue(gen.is_admitted_class(position_record, by_name))
        self.assertFalse(gen.is_admitted_class(window_cls, by_name))

    def test_compiled_sdk_admits_animation_bookmark_types_and_methods(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, _constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        admitted_names = {cls.name for cls in admitted}

        self.assertFalse(
            any(name.startswith("dev/turboism/sdk/ui/window/") for name in admitted_names)
        )
        expected_animation_types = {
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$After",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$Before",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$BeforeVeto",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$BeforeVeto$Callback",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$Kind",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$Mode",
            "dev/turboism/sdk/cubism/animation/AnimationBakeLifecycleEvent$On",
            "dev/turboism/sdk/cubism/animation/AnimationCyclicPhaseOffsetPlan",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationCyclicPhaseOffsetPlan$PhaseOffsetAttributePlan",
            "dev/turboism/sdk/cubism/animation/AnimationCyclicPhaseOffsetPlanRequest",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationCyclicPhaseOffsetPlanRequest$PhaseOffsetTargetAttribute",
            "dev/turboism/sdk/cubism/animation/AnimationCyclicPhaseOffsetRequest",
            "dev/turboism/sdk/cubism/animation/AnimationCyclicPhaseOffsetResult",
            "dev/turboism/sdk/cubism/animation/AnimationCyclicPhaseOffsetResult$AttributeSummary",
            "dev/turboism/sdk/cubism/animation/AnimationLoopUnclosedPolicy",
            "dev/turboism/sdk/cubism/animation/AnimationParameterBookmarkService",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkConflictPolicy",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkCopyRequest",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkCopyResult",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkCopyTarget",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkCreateRequest",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkPosition",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkSceneSnapshot",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkSnapshot",
            "dev/turboism/sdk/cubism/animation/"
            "AnimationParameterBookmarkService$ParameterBookmarkTrackSnapshot",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$After",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$Before",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$BeforeVeto",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$BeforeVeto$Callback",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$On",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$Operation",
            "dev/turboism/sdk/cubism/animation/AnimationTimelineLifecycleEvent$Scope",
        }
        animation_admitted = {
            name for name in admitted_names if name.startswith("dev/turboism/sdk/cubism/animation/")
        }
        self.assertEqual(animation_admitted, expected_animation_types)

        facade_bookmark_members = [
            m
            for m in members
            if m.owner_internal == "dev/turboism/sdk/cubism/CubismFacade"
            and m.name == "animationParameterBookmarks"
        ]
        self.assertEqual(len(facade_bookmark_members), 1)
        self.assertTrue(facade_bookmark_members[0].is_read_only)

        service_members = [
            m
            for m in members
            if m.owner_internal
            == "dev/turboism/sdk/cubism/animation/AnimationParameterBookmarkService"
        ]
        self.assertEqual(len(service_members), 12)
        scene_overloads = [m for m in service_members if m.name == "scene"]
        self.assertEqual(len(scene_overloads), 2)
        self.assertTrue(all(m.is_read_only for m in scene_overloads))

        read_only_names = {m.name for m in service_members if m.is_read_only}
        write_names = {m.name for m in service_members if not m.is_read_only}
        self.assertEqual(read_only_names, {"scene", "scenes", "unavailable"})
        self.assertEqual(
            write_names,
            {
                "copyLabels",
                "createLabel",
                "deleteLabel",
                "moveCarrierTrack",
                "moveLabel",
                "renameLabel",
                "updateLabelParameters",
                "updateLabelPosition",
            },
        )
