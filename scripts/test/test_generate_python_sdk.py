#!/usr/bin/env python3
"""Unit, regression, and bytecode-parity tests for scripts/generate_python_sdk.py."""

from __future__ import annotations

import ast
import dataclasses
import gc
import importlib
import importlib.util
import inspect
import io
import json
import os
import pkgutil
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import types
import unittest
import warnings
from pathlib import Path
from typing import Any
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
_WINDOWS_ERROR_PRIVILEGE_NOT_HELD = 1314
sys.path.insert(0, str(ROOT / "scripts"))
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))

import generate_python_sdk as gen  # noqa: E402
from sdk_api_baseline_common import (  # noqa: E402
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
)
from sdk_api_baseline_model import (  # noqa: E402
    Attributes,
    ClassInfo,
    ConstantPool,
    FieldInfo,
    MethodInfo,
    RecordComponent,
)


class _FakeConstantPool:
    """Minimal ConstantPool stub for unit-testing decode_constant_value."""

    def __init__(self, entries: dict[int, tuple[object, ...]]) -> None:
        self._entries = entries

    def entry(
        self, index: int, expected: int | tuple[int, ...] | None = None
    ) -> tuple[object, ...]:
        val = self._entries[index]
        if expected is not None:
            allowed = (expected,) if isinstance(expected, int) else expected
            assert val[0] in allowed
        return val

    def utf(self, index: int) -> str:
        tag, text = self._entries[index]
        assert tag == 1 and isinstance(text, str)
        return text


def _make_class(
    name: str,
    super_name: str | None = "java/lang/Object",
    interfaces: list[str] | None = None,
    *,
    access: int = ACC_PUBLIC,
    is_record: bool = False,
    record_components: list[tuple[str, str]] | None = None,
    fields: list[FieldInfo] | None = None,
    methods: list[MethodInfo] | None = None,
) -> ClassInfo:
    comps = [
        RecordComponent(
            name=cname, descriptor=cdesc, attributes=Attributes(), declaration_index=idx
        )
        for idx, (cname, cdesc) in enumerate(record_components or [])
    ]
    cls_methods = list(methods or [])
    if is_record and record_components is not None:
        comp_desc = "(" + "".join(cdesc for _cname, cdesc in record_components) + ")V"
        if not any(m.name == "<init>" and m.descriptor == comp_desc for m in cls_methods):
            cls_methods.append(
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="<init>",
                    descriptor=comp_desc,
                    attributes=Attributes(
                        method_parameters=[(cname, 0) for cname, _cdesc in record_components]
                    ),
                )
            )
        for cname, cdesc in record_components:
            if not any(m.name == cname and m.descriptor == f"(){cdesc}" for m in cls_methods):
                cls_methods.append(
                    MethodInfo(
                        access=ACC_PUBLIC,
                        name=cname,
                        descriptor=f"(){cdesc}",
                        attributes=Attributes(),
                    )
                )
    pkg = name.rsplit("/", 1)[0].replace("/", ".") if "/" in name else ""
    return ClassInfo(
        name=name,
        access=access,
        super_name="java/lang/Record" if is_record else super_name,
        interfaces=interfaces or [],
        attributes=Attributes(record_components=comps),
        fields=list(fields or []),
        methods=cls_methods,
        effective_access=access,
        package_name=pkg,
        is_record=is_record,
    )


def _find_compiled_sdk_dir() -> Path | None:
    candidates = [
        ROOT / "sdk" / "build" / "classes" / "java" / "main",
        *sorted((ROOT / "build" / "worktree").glob("*/sdk/classes/java/main")),
    ]
    for path in candidates:
        if path.is_dir() and any(path.rglob("*.class")):
            return path
    return None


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
                self.assertEqual(len(perm_consts), 89)
                self.assertEqual(
                    PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                    "turboism.cubism.model.read",
                )
            finally:
                sys.path.remove(str(pkg_out))


def _make_member(
    method_id: int,
    owner_internal: str,
    name: str,
    descriptor: str,
    *,
    is_static: bool = False,
    is_constructor: bool = False,
    param_names: list[str] | None = None,
) -> gen.AdmittedMember:
    params, ret = gen.parse_method_descriptor(descriptor)
    if param_names is None:
        param_names = [f"arg_{i}" for i in range(len(params))]
    owner_binary = owner_internal.replace("/", ".")
    return gen.AdmittedMember(
        method_id=method_id,
        owner_internal=owner_internal,
        owner_binary=owner_binary,
        owner_java=owner_binary.replace("$", "."),
        owner_is_interface=False,
        name=name,
        snake_name="__init__" if is_constructor else gen.to_snake_case(name),
        descriptor=descriptor,
        is_static=is_static,
        is_constructor=is_constructor,
        params=params,
        param_names=param_names,
        return_type=ret,
        requires_ui_thread=False,
    )


class GeneratePythonSdkTest(unittest.TestCase):
    def test_sdk_type_hint_resolution_same_module_cross_module_nested_and_arrays(
        self,
    ) -> None:
        root_ctx = _make_class("dev/turboism/sdk/PluginContext")
        param_id = _make_class("dev/turboism/sdk/cubism/id/ParameterId")
        outer = _make_class("dev/turboism/sdk/cubism/model/Model")
        inner = _make_class("dev/turboism/sdk/cubism/model/Model$Node")
        admitted = [root_ctx, param_id, outer, inner]
        index = gen.build_sdk_type_index(admitted)

        imports: dict[str, str] = {}
        # Same-module top-level and nested
        self.assertEqual(
            "Model",
            gen.python_type_hint(
                gen.parse_type("Ldev/turboism/sdk/cubism/model/Model;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        self.assertEqual(
            "Model.Node",
            gen.python_type_hint(
                gen.parse_type("Ldev/turboism/sdk/cubism/model/Model$Node;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        self.assertEqual({}, imports)

        # Cross-module reference uses private _sdk_* alias
        self.assertEqual(
            "_sdk_cubism_id.ParameterId",
            gen.python_type_hint(
                gen.parse_type("Ldev/turboism/sdk/cubism/id/ParameterId;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        self.assertEqual(
            "_sdk_root.PluginContext",
            gen.python_type_hint(
                gen.parse_type("Ldev/turboism/sdk/PluginContext;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        # Array of cross-module SDK type preserves element type
        self.assertEqual(
            "list[_sdk_cubism_id.ParameterId]",
            gen.python_type_hint(
                gen.parse_type("[Ldev/turboism/sdk/cubism/id/ParameterId;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        # Unknown/unadmitted type still falls back to Any
        self.assertEqual(
            "Any",
            gen.python_type_hint(
                gen.parse_type("Ldev/turboism/sdk/Unadmitted;")[0],
                index,
                "cubism.model",
                imports,
            ),
        )
        self.assertEqual(
            {"_sdk_cubism_id": "turboism.cubism.id", "_sdk_root": "turboism"},
            imports,
        )

    def test_overload_emission_and_deduplication(self) -> None:
        svc = _make_class("dev/turboism/sdk/cubism/HistoryService")
        snap = _make_class("dev/turboism/sdk/cubism/HistorySnapshot")
        admitted = [svc, snap]

        members = [
            # Overloaded constructor: distinct Python types -> 2 @overload stubs
            _make_member(
                0,
                svc.name,
                "<init>",
                "(Ljava/lang/String;)V",
                is_constructor=True,
                param_names=["name"],
            ),
            _make_member(
                1,
                svc.name,
                "<init>",
                "(I)V",
                is_constructor=True,
                param_names=["capacity"],
            ),
            # Overloaded instance method where int and long erase to identical Python param types
            # with differing return types -> deduplicated + unioned return, plus a distinct str overload
            _make_member(2, svc.name, "lookup", "(I)I", param_names=["index"]),
            _make_member(3, svc.name, "lookup", "(J)D", param_names=["index"]),
            _make_member(
                4,
                svc.name,
                "lookup",
                "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/HistorySnapshot;",
                param_names=["key"],
            ),
            # Overloaded static method where all Java overloads collapse to 1 Python signature -> no @overload
            _make_member(
                5,
                svc.name,
                "of",
                "(I)Ldev/turboism/sdk/cubism/HistoryService;",
                is_static=True,
                param_names=["value"],
            ),
            _make_member(
                6,
                svc.name,
                "of",
                "(J)Ldev/turboism/sdk/cubism/HistoryService;",
                is_static=True,
                param_names=["value"],
            ),
            # Overloaded static method with 2 distinct signatures -> @overload above @staticmethod
            _make_member(
                7,
                svc.name,
                "parse",
                "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/HistorySnapshot;",
                is_static=True,
                param_names=["raw"],
            ),
            _make_member(
                8,
                svc.name,
                "parse",
                "(Ljava/lang/String;Z)Ldev/turboism/sdk/cubism/HistorySnapshot;",
                is_static=True,
                param_names=["raw", "strict"],
            ),
        ]

        admitted_by_name = {c.name: c for c in admitted}
        kinds = gen._classify_admitted_classes(admitted)
        emitted_bases = gen.compute_emitted_bases(admitted, admitted_by_name, kinds)
        py_code, pyi_code = gen.render_module_files(
            "cubism",
            admitted,
            [],
            {},
            {svc.name: members},
            {},
            admitted_by_name,
            kinds,
            emitted_bases,
        )
        ast.parse(py_code)
        ast.parse(pyi_code)

        self.assertIn(
            "from typing import Any, Callable, ClassVar, Final, Sequence, overload",
            pyi_code,
        )
        # Runtime .py uses *args/**kwargs dispatch with _bind_overload_args metadata
        self.assertIn("def __init__(self, *args: Any, **kwargs: Any) -> None:", py_code)
        self.assertIn("def lookup(self, *args: Any, **kwargs: Any) -> Any:", py_code)
        self.assertIn("def parse(*args: Any, **kwargs: Any) -> Any:", py_code)
        self.assertIn("_bind_overload_args(", py_code)

        # .pyi has no collapsed *args stubs
        self.assertNotIn("*args", pyi_code)
        # Constructor overloads
        self.assertIn("    @overload\n    def __init__(self, name: str) -> None: ...", pyi_code)
        self.assertIn(
            "    @overload\n    def __init__(self, capacity: int) -> None: ...",
            pyi_code,
        )
        # Deduplicated int/long -> unioned int | float
        self.assertIn(
            "    @overload\n    def lookup(self, index: int) -> int | float: ...",
            pyi_code,
        )
        self.assertIn(
            "    @overload\n    def lookup(self, key: str) -> HistorySnapshot: ...",
            pyi_code,
        )
        # Collapsed static method emits single non-overloaded @staticmethod
        self.assertIn("    @staticmethod\n    def of(value: int) -> HistoryService: ...", pyi_code)
        self.assertNotIn("    @overload\n    @staticmethod\n    def of(", pyi_code)
        # Multi-signature static method emits @overload above @staticmethod
        self.assertIn(
            "    @overload\n    @staticmethod\n    def parse(raw: str) -> HistorySnapshot: ...",
            pyi_code,
        )
        self.assertIn(
            "    @overload\n    @staticmethod\n    def parse(raw: str, strict: bool) -> HistorySnapshot: ...",
            pyi_code,
        )

    def test_five_colliding_records_and_secondary_collision_disambiguation(
        self,
    ) -> None:
        # Build synthetic versions of all 5 documented colliding records plus a secondary collision case
        # and an instance-method collision case (TexturePixels.uvToPixel).
        script_res = _make_class(
            "dev/turboism/sdk/script/ScriptRunResult",
            is_record=True,
            record_components=[
                ("output", "Ljava/lang/String;"),
                ("failure", "Ljava/util/Optional;"),
            ],
        )
        proj_res = _make_class(
            "dev/turboism/sdk/cubism/ProjectFileOperationResult",
            is_record=True,
            record_components=[("succeeded", "Z")],
        )
        settings_res = _make_class(
            "dev/turboism/sdk/ui/settings/SettingsActionResult",
            is_record=True,
            record_components=[("succeeded", "Z"), ("message", "Ljava/lang/String;")],
        )
        bbox_outer = _make_class("dev/turboism/sdk/ui/BoundingBoxOverlayButton")
        bbox_icons = _make_class(
            "dev/turboism/sdk/ui/BoundingBoxOverlayButton$IconVariants",
            is_record=True,
            record_components=[("normal", "Ljava/lang/String;")],
        )
        toolbar_outer = _make_class("dev/turboism/sdk/ui/toolbar/MainToolbarRegistry")
        toolbar_icons = _make_class(
            "dev/turboism/sdk/ui/toolbar/MainToolbarRegistry$IconVariants",
            is_record=True,
            record_components=[("normal", "Ljava/lang/String;")],
        )
        tex_pixels = _make_class(
            "dev/turboism/sdk/cubism/model/TexturePixels",
            is_record=True,
            record_components=[("uvToPixel", "[D")],
        )
        secondary = _make_class(
            "dev/turboism/sdk/script/DoubleCollision",
            is_record=True,
            record_components=[
                ("failure", "Ljava/lang/String;"),
                ("failureFactory", "Ljava/lang/String;"),
            ],
        )

        admitted = [
            script_res,
            proj_res,
            settings_res,
            bbox_outer,
            bbox_icons,
            toolbar_outer,
            toolbar_icons,
            tex_pixels,
            secondary,
        ]
        members = [
            _make_member(
                10,
                script_res.name,
                "failure",
                "(Ljava/lang/String;)Ldev/turboism/sdk/script/ScriptRunResult;",
                is_static=True,
                param_names=["code"],
            ),
            _make_member(
                11,
                proj_res.name,
                "succeeded",
                "()Ldev/turboism/sdk/cubism/ProjectFileOperationResult;",
                is_static=True,
                param_names=[],
            ),
            _make_member(
                12,
                settings_res.name,
                "succeeded",
                "(Ljava/lang/String;)Ldev/turboism/sdk/ui/settings/SettingsActionResult;",
                is_static=True,
                param_names=["msg"],
            ),
            _make_member(
                13,
                bbox_icons.name,
                "normal",
                "(Ljava/lang/String;)Ldev/turboism/sdk/ui/BoundingBoxOverlayButton$IconVariants;",
                is_static=True,
                param_names=["path"],
            ),
            _make_member(
                14,
                toolbar_icons.name,
                "normal",
                "(Ljava/lang/String;)Ldev/turboism/sdk/ui/toolbar/MainToolbarRegistry$IconVariants;",
                is_static=True,
                param_names=["path"],
            ),
            # Record accessor (0-arg instance) should be skipped; 3-arg instance method should be renamed to uv_to_pixel_method
            _make_member(
                15,
                tex_pixels.name,
                "uvToPixel",
                "()[D",
                is_static=False,
                param_names=[],
            ),
            _make_member(
                16,
                tex_pixels.name,
                "uvToPixel",
                "(DD[D)V",
                is_static=False,
                param_names=["u", "v", "out"],
            ),
            # Secondary collision: failure_factory already exists as a field -> failure_factory_2 (overloaded to verify java_name preservation)
            _make_member(
                17,
                secondary.name,
                "failure",
                "(Ljava/lang/String;)Ldev/turboism/sdk/script/DoubleCollision;",
                is_static=True,
                param_names=["code"],
            ),
            _make_member(
                18,
                secondary.name,
                "failure",
                "(Ljava/lang/String;Ljava/lang/String;)Ldev/turboism/sdk/script/DoubleCollision;",
                is_static=True,
                param_names=["code", "msg"],
            ),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, members, {}, out_dir)

            # Check all 5 colliding static factory renames + preserved method_id / java_name
            script_py = (out_dir / "turboism/script/__init__.py").read_text(encoding="utf-8")
            script_pyi = (out_dir / "turboism/script/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("    failure: Any = None", script_py)
            self.assertIn(
                "    def failure_factory(code) -> Any:\n"
                '        return _invoke_static(10, (code,), read_only=False, return_type="dev.turboism.sdk.script.ScriptRunResult")',
                script_py,
            )
            self.assertIn("    failure: Any | None = ...", script_pyi)
            self.assertIn("    def failure_factory(code: str) -> ScriptRunResult: ...", script_pyi)

            # Secondary collision avoids failure_factory and preserves original Java name "failure"
            self.assertIn(
                "    def failure_factory_2(*args: Any, **kwargs: Any) -> Any:\n"
                "        if kwargs:\n"
                "            args = _bind_overload_args(\"DoubleCollision.failure_factory_2\", ((('code',), 1), (('code', 'msg'), 2)), args, kwargs)\n"
                '        return _invoke_overload("dev.turboism.sdk.script.DoubleCollision", "failure", None, args, read_only=False, return_type="dev.turboism.sdk.script.DoubleCollision")',
                script_py,
            )
            self.assertIn(
                "    def failure_factory_2(code: str) -> DoubleCollision: ...",
                script_pyi,
            )
            self.assertIn(
                "    def failure_factory_2(code: str, msg: str) -> DoubleCollision: ...",
                script_pyi,
            )

            cubism_py = (out_dir / "turboism/cubism/__init__.py").read_text(encoding="utf-8")
            cubism_pyi = (out_dir / "turboism/cubism/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                "    def succeeded_factory() -> Any:\n"
                '        return _invoke_static(11, (), read_only=False, return_type="dev.turboism.sdk.cubism.ProjectFileOperationResult")',
                cubism_py,
            )
            self.assertIn(
                "    def succeeded_factory() -> ProjectFileOperationResult: ...",
                cubism_pyi,
            )

            settings_pyi = (out_dir / "turboism/ui/settings/__init__.pyi").read_text(
                encoding="utf-8"
            )
            self.assertIn(
                "    def succeeded_factory(msg: str) -> SettingsActionResult: ...",
                settings_pyi,
            )

            ui_pyi = (out_dir / "turboism/ui/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                "        def normal_factory(path: str) -> BoundingBoxOverlayButton.IconVariants: ...",
                ui_pyi,
            )

            toolbar_pyi = (out_dir / "turboism/ui/toolbar/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                "        def normal_factory(path: str) -> MainToolbarRegistry.IconVariants: ...",
                toolbar_pyi,
            )

            model_py = (out_dir / "turboism/cubism/model/__init__.py").read_text(encoding="utf-8")
            model_pyi = (out_dir / "turboism/cubism/model/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("    uv_to_pixel: Any = None", model_py)
            self.assertIn(
                "    def uv_to_pixel_method(self, u, v, out) -> Any:\n"
                "        return self._invoke(16, (u, v, out), read_only=False)",
                model_py,
            )
            self.assertIn("    uv_to_pixel: Sequence[float | int] | Any = ...", model_pyi)
            self.assertIn(
                "    def uv_to_pixel_method(self, u: float, v: float, out: Sequence[float | int] | Any) -> None: ...",
                model_pyi,
            )

            # Verify runtime dataclass fields are intact when executing the generated .py module
            stub_runtime = types.ModuleType("turboism._runtime")
            stub_runtime.SdkEnum = type("SdkEnum", (), {})
            stub_runtime.SdkEnumValue = lambda t, n: (t, n)
            stub_runtime.SdkException = type("SdkException", (Exception,), {})
            stub_runtime.SdkObject = type("SdkObject", (), {})
            stub_runtime.ClosableSdkObject = type(
                "ClosableSdkObject", (stub_runtime.SdkObject,), {}
            )
            stub_runtime.SdkRecord = type("SdkRecord", (), {})
            stub_runtime._bind_overload_args = lambda _sym, _ov, a, _kw: a
            stub_runtime._extract_handle = lambda h: h
            stub_runtime._invoke_overload = lambda *a, **_kw: a
            stub_runtime._invoke_static = lambda *a, **_kw: a
            stub_runtime._SdkStaticField = lambda mid: None
            stub_runtime.register_generated_class = lambda *a: None
            old_rt = sys.modules.get("turboism._runtime")
            sys.modules["turboism._runtime"] = stub_runtime
            try:
                spec = importlib.util.spec_from_file_location(
                    "test_gen_script_mod", out_dir / "turboism/script/__init__.py"
                )
                assert spec is not None and spec.loader is not None
                mod = importlib.util.module_from_spec(spec)
                sys.modules["test_gen_script_mod"] = mod
                spec.loader.exec_module(mod)
                field_names = {f.name for f in dataclasses.fields(mod.ScriptRunResult)}
                self.assertEqual({"output", "failure"}, field_names)
                inst = mod.ScriptRunResult(output="ok")
                self.assertEqual("ok", inst.output)
                self.assertIsNone(inst.failure)
                self.assertEqual((10, ("ERR",)), mod.ScriptRunResult.failure_factory("ERR"))
            finally:
                sys.modules.pop("test_gen_script_mod", None)
                if old_rt is None:
                    sys.modules.pop("turboism._runtime", None)
                else:
                    sys.modules["turboism._runtime"] = old_rt

    def test_py_and_pyi_defaults_reexports_and_nested_enum_scoping(self) -> None:
        root_cls = _make_class("dev/turboism/sdk/RootApi")
        child_rec = _make_class(
            "dev/turboism/sdk/sub/ChildRecord",
            is_record=True,
            record_components=[("root", "Ldev/turboism/sdk/RootApi;")],
        )
        outer_svc = _make_class("dev/turboism/sdk/sub/MyService")
        nested_enum = _make_class(
            "dev/turboism/sdk/sub/MyService$Unavailable",
            access=ACC_PUBLIC | ACC_ENUM,
            super_name="java/lang/Enum",
            fields=[
                FieldInfo(
                    access=ACC_PUBLIC | ACC_STATIC | ACC_ENUM,
                    name="INSTANCE",
                    descriptor="Ldev/turboism/sdk/sub/MyService$Unavailable;",
                    attributes=Attributes(),
                    declaration_index=0,
                )
            ],
        )
        admitted = [root_cls, child_rec, outer_svc, nested_enum]

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, [], {}, out_dir)

            root_py = (out_dir / "turboism/__init__.py").read_text(encoding="utf-8")
            root_pyi = (out_dir / "turboism/__init__.pyi").read_text(encoding="utf-8")
            sub_pyi = (out_dir / "turboism/sub/__init__.pyi").read_text(encoding="utf-8")

            # Every generated file parses cleanly
            for path in out_dir.rglob("*.py"):
                ast.parse(path.read_text(encoding="utf-8"))
            for path in out_dir.rglob("*.pyi"):
                ast.parse(path.read_text(encoding="utf-8"))

            # Matching submodule re-exports in .py and .pyi
            self.assertIn("from turboism.sub import *", root_py)
            self.assertIn("import turboism.sub as sub", root_py)
            self.assertIn("from turboism.sub import *", root_pyi)
            self.assertIn("import turboism.sub as sub", root_pyi)

            # Record field default + cross-module root type import in .pyi
            self.assertIn("import turboism as _sdk_root", sub_pyi)
            self.assertIn("    root: _sdk_root.RootApi = ...", sub_pyi)

            # Nested enum constant uses qualified type name in .pyi
            self.assertIn("        INSTANCE: MyService.Unavailable", sub_pyi)

    def test_generic_signature_parsing_wildcards_and_type_variables(self) -> None:
        # Parameterized containers, nested containers, and generic arrays
        _, params, _, _ = gen.parse_strict_method_signature(
            "(Ljava/util/List<[I>;Ljava/util/List<[[D>;Ljava/util/List<Ljava/util/List<Ljava/lang/Integer;>;>;"
            "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Ljava/lang/Float;>;>;"
            "Ljava/util/Collection<Ljava/lang/Integer;>;Ljava/lang/Iterable<Ljava/lang/String;>;"
            "Ljava/util/Optional<Ljava/nio/file/Path;>;)V"
        )
        resolved = [gen.resolve_sig_type(p, {}) for p in params]
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[0]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(int[].class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[1]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(double[][].class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[2]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Integer.class)))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[3]),
            "SdkTypeDescriptor.of(java.util.Map.class, SdkTypeDescriptor.of(java.lang.String.class), SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Float.class)))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[4]),
            "SdkTypeDescriptor.of(java.util.Collection.class, SdkTypeDescriptor.of(java.lang.Integer.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[5]),
            "SdkTypeDescriptor.of(java.lang.Iterable.class, SdkTypeDescriptor.of(java.lang.String.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(resolved[6]),
            "SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.nio.file.Path.class))",
        )

        # Wildcards: ?, ? extends T, ? super T
        _, wc_params, _, _ = gen.parse_strict_method_signature(
            "(Ljava/util/List<*>;Ljava/util/List<+Ljava/lang/Number;>;Ljava/util/List<-Ljava/lang/Integer;>;)V"
        )
        wc_resolved = [gen.resolve_sig_type(p, {}) for p in wc_params]
        self.assertEqual(
            gen.render_type_descriptor_expr(wc_resolved[0]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Object.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(wc_resolved[1]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Number.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(wc_resolved[2]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Object.class))",
        )

        # Class-level and method-level type variables (class bound, interface-only bound, F-bounded)
        cls_env = gen.parse_class_signature(
            "<T:Ljava/lang/Number;I::Ljava/lang/Runnable;E:Ljava/lang/Enum<TE;>;>Ljava/lang/Object;"
        )
        m_env, tv_params, _, _ = gen.parse_strict_method_signature(
            "<U:Ljava/lang/String;>(Ljava/util/List<TT;>;Ljava/util/Optional<TI;>;Ljava/util/Set<TU;>;Ljava/util/List<TE;>;)V"
        )
        merged_env = {**cls_env, **m_env}
        tv_resolved = [gen.resolve_sig_type(p, merged_env) for p in tv_params]
        self.assertEqual(
            gen.render_type_descriptor_expr(tv_resolved[0]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Number.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(tv_resolved[1]),
            "SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.lang.Runnable.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(tv_resolved[2]),
            "SdkTypeDescriptor.of(java.util.Set.class, SdkTypeDescriptor.of(java.lang.String.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(tv_resolved[3]),
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Enum.class))",
        )

        # Parameterized JDK functional interfaces and nested generics
        _, cb_params, _, _ = gen.parse_strict_method_signature(
            "(Ljava/util/function/Supplier<Ljava/util/Optional<Ljava/lang/String;>;>;"
            "Ljava/util/function/Function<Ljava/lang/String;Ljava/util/List<Ljava/lang/Integer;>;>;"
            "Ljava/util/function/Function<Ljava/lang/String;Ljava/util/Map<Ljava/lang/String;Ljava/lang/Float;>;>;"
            "Ljava/util/function/Supplier<Ljava/util/Optional<Ljava/util/List<Ljava/lang/Integer;>;>;>;"
            "Ljava/util/function/UnaryOperator<+Ljava/lang/Number;>;"
            "Ljava/util/function/Supplier<*>;"
            "Ljava/util/function/Consumer<-Ljava/lang/String;>;)V"
        )
        cb_resolved = [gen.resolve_sig_type(p, {}) for p in cb_params]
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[0]),
            "SdkTypeDescriptor.of(java.util.function.Supplier.class, "
            "SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.lang.String.class)))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[1]),
            "SdkTypeDescriptor.of(java.util.function.Function.class, "
            "SdkTypeDescriptor.of(java.lang.String.class), "
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Integer.class)))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[2]),
            "SdkTypeDescriptor.of(java.util.function.Function.class, "
            "SdkTypeDescriptor.of(java.lang.String.class), "
            "SdkTypeDescriptor.of(java.util.Map.class, SdkTypeDescriptor.of(java.lang.String.class), SdkTypeDescriptor.of(java.lang.Float.class)))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[3]),
            "SdkTypeDescriptor.of(java.util.function.Supplier.class, "
            "SdkTypeDescriptor.of(java.util.Optional.class, "
            "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(java.lang.Integer.class))))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[4]),
            "SdkTypeDescriptor.of(java.util.function.UnaryOperator.class, SdkTypeDescriptor.of(java.lang.Number.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[5]),
            "SdkTypeDescriptor.of(java.util.function.Supplier.class, SdkTypeDescriptor.of(java.lang.Object.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(cb_resolved[6]),
            "SdkTypeDescriptor.of(java.util.function.Consumer.class, SdkTypeDescriptor.of(java.lang.Object.class))",
        )

        # Admitted generic SDK interface (e.g., SettingsBinding<T>)
        binding_cls = _make_class(
            "dev/turboism/sdk/ui/settings/SettingsBinding",
            access=ACC_PUBLIC | ACC_INTERFACE,
        )
        binding_cls.attributes.signature = "<T:Ljava/lang/Object;>Ljava/lang/Object;"
        _, sdk_cb_params, _, _ = gen.parse_strict_method_signature(
            "(Ldev/turboism/sdk/ui/settings/SettingsBinding<Ljava/lang/Boolean;>;"
            "Ldev/turboism/sdk/ui/settings/SettingsBinding<Ljava/lang/String;>;)V"
        )
        by_name = {binding_cls.name: binding_cls}
        sdk_cb_resolved = [gen.resolve_sig_type(p, {}, by_name=by_name) for p in sdk_cb_params]
        self.assertEqual(
            gen.render_type_descriptor_expr(sdk_cb_resolved[0]),
            "SdkTypeDescriptor.of(dev.turboism.sdk.ui.settings.SettingsBinding.class, "
            "SdkTypeDescriptor.of(java.lang.Boolean.class))",
        )
        self.assertEqual(
            gen.render_type_descriptor_expr(sdk_cb_resolved[1]),
            "SdkTypeDescriptor.of(dev.turboism.sdk.ui.settings.SettingsBinding.class, "
            "SdkTypeDescriptor.of(java.lang.String.class))",
        )

    def test_malformed_signatures_and_unknown_type_vars_fail_closed(self) -> None:
        for bad_method_sig in (
            "",
            "Ljava/util/List;",
            "(Ljava/util/List<Ljava/lang/String;)V",
            "(Ljava/util/List<>;)V",
            "<>()V",
            "()Vextra",
            "(Q)V",
        ):
            with self.assertRaises(ValueError, msg=f"Expected failure for {bad_method_sig!r}"):
                gen.parse_strict_method_signature(bad_method_sig)

        for bad_field_sig in (
            "",
            "Ljava/util/Optional<;",
            "Ljava/util/List<Ljava/lang/String;>;trailing",
        ):
            with self.assertRaises(ValueError, msg=f"Expected failure for {bad_field_sig!r}"):
                gen.parse_strict_field_signature(bad_field_sig)

        # Unbound type variable fails closed
        _, params, _, _ = gen.parse_strict_method_signature("(Ljava/util/List<TUNKNOWN;>;)V")
        with self.assertRaises(ValueError):
            gen.resolve_sig_type(params[0], {})

    def test_generic_type_argument_boundary_enforcement(self) -> None:
        admitted_cls = _make_class("dev/turboism/sdk/AllowedItem")
        window_cls = _make_class("dev/turboism/sdk/ui/window/SecretWindow")
        by_name = {admitted_cls.name: admitted_cls, window_cls.name: window_cls}

        # Allowed SDK type inside List<AllowedItem>
        m_tp, m_params, m_ret, m_throws = gen.parse_strict_method_signature(
            "(Ljava/util/List<Ldev/turboism/sdk/AllowedItem;>;)V"
        )
        self.assertTrue(gen.signature_types_allowed([*m_params, m_ret, *m_throws], m_tp, by_name))

        # Forbidden tokens and unadmitted SDK types inside generic type arguments must be rejected
        for forbidden_sig in (
            "(Ljava/util/List<Ljavax/swing/JPanel;>;)V",
            "(Ljava/util/Optional<Ljava/awt/Window;>;)V",
            "(Ljava/util/Map<Ljava/lang/String;Lcom/live2d/Internal;>;)V",
            "(Ljava/util/Set<Ldev/turboism/internal/Secret;>;)V",
            "(Ljava/util/List<Ldev/turboism/sdk/ui/window/SecretWindow;>;)V",
            "(Ljava/util/List<Ldev/turboism/sdk/NonExistent;>;)V",
            "<T:Ljavax/swing/JComponent;>(Ljava/util/List<TT;>;)V",
        ):
            m_tp, m_params, m_ret, m_throws = gen.parse_strict_method_signature(forbidden_sig)
            self.assertFalse(
                gen.signature_types_allowed([*m_params, m_ret, *m_throws], m_tp, by_name),
                f"Expected boundary rejection for {forbidden_sig}",
            )

        # Record component with forbidden generic type argument is rejected by descriptor_allowed_for_record
        bad_record = _make_class(
            "dev/turboism/sdk/BadRecord",
            is_record=True,
            record_components=[("panels", "Ljava/util/List;")],
        )
        bad_record.attributes.record_components[
            0
        ].attributes.signature = "Ljava/util/List<Ljavax/swing/JPanel;>;"
        self.assertFalse(gen.descriptor_allowed_for_record(bad_record, [admitted_cls, bad_record]))

        # Record component with Optional<Path> remains allowed (enforced at runtime with SecurityException)
        path_record = _make_class(
            "dev/turboism/sdk/PathRecord",
            is_record=True,
            record_components=[("filePath", "Ljava/util/Optional;")],
        )
        path_record.attributes.record_components[
            0
        ].attributes.signature = "Ljava/util/Optional<Ljava/nio/file/Path;>;"
        self.assertTrue(gen.descriptor_allowed_for_record(path_record, [admitted_cls, path_record]))

    def test_generated_dispatcher_emits_type_descriptors_without_reflection(
        self,
    ) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")
        admitted, members, _consts, _by_name = gen.collect_sdk_model(sdk_dir)
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            gen.render_java_dispatcher(admitted, members, java_out)
            java_src = java_out.read_text(encoding="utf-8")

            self.assertIn("TYPE_DESCRIPTORS", java_src)
            self.assertNotIn("java.lang.reflect", java_src)
            self.assertNotIn("Class.forName", java_src)
            self.assertNotIn("getGenericParameterTypes", java_src)
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.List.class, SdkTypeDescriptor.of(int[].class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.Set.class, SdkTypeDescriptor.of(java.lang.Integer.class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.Map.class, SdkTypeDescriptor.of(java.lang.Integer.class), SdkTypeDescriptor.of(dev.turboism.sdk.cubism.model.Point2.class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.nio.file.Path.class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.lang.Runnable.class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(java.util.function.Supplier.class, SdkTypeDescriptor.of(java.util.Optional.class, SdkTypeDescriptor.of(java.lang.String.class)))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(dev.turboism.sdk.ui.settings.SettingsBinding.class, SdkTypeDescriptor.of(java.lang.String.class))",
                java_src,
            )
            self.assertIn(
                "SdkTypeDescriptor.of(dev.turboism.sdk.ui.settings.SettingsBinding.class, SdkTypeDescriptor.of(java.lang.Boolean.class))",
                java_src,
            )

    def test_read_only_overrides_and_java_dispatcher_bitset_emission(self) -> None:
        model_cls = _make_class("dev/turboism/sdk/cubism/model/CubismModel")
        part_cls = _make_class("dev/turboism/sdk/cubism/model/Part")
        drawable_cls = _make_class("dev/turboism/sdk/cubism/model/Drawable")
        attr_cls = _make_class("dev/turboism/sdk/cubism/model/AnimationAttribute")
        facade_cls = _make_class("dev/turboism/sdk/cubism/CubismFacade")

        def classify(owner: str, name: str, desc: str) -> bool:
            _params, ret = gen.parse_method_descriptor(desc)
            return gen.method_is_read_only(owner, name, False, False, ret, False)

        # Read-only overrides with verb prefixes
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/BlendShapeOperations",
                "editBaseParameters",
                "(F)Ljava/util/Map;",
            )
        )
        self.assertTrue(
            classify(
                model_cls.name,
                "editLevel",
                "()Ldev/turboism/sdk/cubism/model/ModelEditLevel;",
            )
        )
        self.assertTrue(
            classify(
                model_cls.name,
                "exportMoc",
                "(Ldev/turboism/sdk/cubism/model/CubismMocExportSettings;)Ldev/turboism/sdk/cubism/model/CubismMocExport;",
            )
        )
        self.assertTrue(classify(part_cls.name, "editColor", "()Ljava/util/Optional;"))
        self.assertTrue(classify(part_cls.name, "enableDrawOrderGroup", "()Z"))
        self.assertTrue(
            classify("dev/turboism/sdk/cubism/model/AnimationScene", "startFrame", "()I")
        )
        self.assertTrue(
            classify("dev/turboism/sdk/cubism/model/YureDeformConfig", "scalePercentX", "()F")
        )

        # Cubism handle inspection methods are read-only
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/Parameter",
                "id",
                "()Ldev/turboism/sdk/cubism/id/ParameterId;",
            )
        )
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/Parameter",
                "name",
                "()Ljava/util/Optional;",
            )
        )
        self.assertTrue(classify("dev/turboism/sdk/cubism/model/Parameter", "getValue", "()F"))
        self.assertTrue(
            classify(
                "dev/turboism/sdk/cubism/model/Drawable",
                "id",
                "()Ldev/turboism/sdk/cubism/id/ArtMeshId;",
            )
        )
        self.assertTrue(classify("dev/turboism/sdk/cubism/model/Drawable", "getOpacity", "()F"))
        self.assertFalse(
            classify("dev/turboism/sdk/cubism/model/Drawable", "unregisteredFutureMethod", "()F")
        )
        self.assertTrue(classify("dev/turboism/sdk/cubism/model/Drawable", "visible", "()Z"))
        self.assertTrue(classify("dev/turboism/sdk/cubism/model/Drawable", "locked", "()Z"))
        self.assertTrue(classify("dev/turboism/sdk/cubism/model/Part", "index", "()I"))
        self.assertTrue(
            classify("dev/turboism/sdk/cubism/model/Part", "name", "()Ljava/util/Optional;")
        )

        # Non-void mutating, dialog, and Registration-returning methods remain read_only=False
        self.assertFalse(classify(drawable_cls.name, "autoGenerateMesh", "(Ljava/lang/String;)Z"))
        self.assertFalse(classify(attr_cls.name, "offsetKeyframes", "(I)I"))
        self.assertFalse(classify(attr_cls.name, "quantizeKeyframes", "(I)I"))
        self.assertFalse(
            classify(
                facade_cls.name,
                "controlModelTab",
                "(Ljava/lang/String;Ljava/lang/String;Ldev/turboism/sdk/cubism/CubismFacade$ModelTabAction;)Z",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/ui/UiHostCapabilityService",
                "confirmDialog",
                "(Ldev/turboism/sdk/ui/DialogRequest;)Z",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/guide/ModelingGuideService",
                "observe",
                "(Ljava/util/function/Consumer;)Ldev/turboism/sdk/plugin/Registration;",
            )
        )
        self.assertFalse(
            classify(
                "dev/turboism/sdk/cubism/temporarydeform/TemporaryDeformToolRegistry",
                "activate",
                "(Ljava/lang/String;)Z",
            )
        )
        # Void methods always fail closed as read_only=False
        self.assertFalse(classify(part_cls.name, "setVisible", "(Z)V"))

        # Verify READ_ONLY_BITS and isReadOnly(int) emission in GeneratedSdkDispatcher.java
        m_ro = _make_member(0, model_cls.name, "editLevel", "()Ljava/lang/String;")
        m_ro.is_read_only = True
        m_rw = _make_member(1, part_cls.name, "setVisible", "(Z)V")
        m_rw.is_read_only = False
        with tempfile.TemporaryDirectory() as tmp:
            java_out = Path(tmp) / "GeneratedSdkDispatcher.java"
            gen.render_java_dispatcher([model_cls, part_cls], [m_ro, m_rw], java_out)
            java_src = java_out.read_text(encoding="utf-8")
            self.assertIn(
                "private static final long[] READ_ONLY_BITS = new long[] {0x0000000000000001L};",
                java_src,
            )
            self.assertIn("public boolean isReadOnly(final int methodId)", java_src)
            self.assertIn("if (methodId < 0 || methodId >= MEMBER_COUNT)", java_src)

    def test_jvm_generic_signature_parser_grammar_and_fallback(self) -> None:
        # Class-level type parameters: unbounded, interface-only (::), F-bounded
        self.assertEqual(
            {"T": (gen.JvmClassSig("java/lang/Object"),)},
            gen.parse_class_type_params("<T:Ljava/lang/Object;>Ljava/lang/Record;"),
        )
        self.assertEqual(
            {"T": (gen.JvmClassSig("dev/turboism/sdk/event/EventBus$TurboismEvent"),)},
            gen.parse_class_type_params(
                "<T::Ldev/turboism/sdk/event/EventBus$TurboismEvent;>Ljava/lang/Object;"
            ),
        )
        self.assertEqual(
            {"E": (gen.JvmClassSig("java/lang/Enum", (gen.JvmTypeVarSig("E"),)),)},
            gen.parse_class_type_params("<E:Ljava/lang/Enum<TE;>;>Ljava/lang/Object;"),
        )
        self.assertEqual({}, gen.parse_class_type_params(None))
        self.assertEqual({}, gen.parse_class_type_params("Ljava/lang/Object;"))
        self.assertEqual({}, gen.parse_class_type_params("<T:broken"))

        # Field signatures: nested generics, inner class dot suffix, arrays, wildcards
        nested = gen.parse_field_signature(
            "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<+Ldev/turboism/sdk/A;>;>;"
        )
        self.assertEqual(
            gen.JvmClassSig(
                "java/util/Map",
                (
                    gen.JvmClassSig("java/lang/String"),
                    gen.JvmClassSig(
                        "java/util/List",
                        (gen.JvmWildcardSig("+", gen.JvmClassSig("dev/turboism/sdk/A")),),
                    ),
                ),
            ),
            nested,
        )
        inner = gen.parse_field_signature(
            "Ldev/turboism/sdk/Outer<Ljava/lang/String;>.Inner<Ljava/lang/Integer;>;"
        )
        self.assertEqual(
            gen.JvmClassSig(
                "dev/turboism/sdk/Outer$Inner", (gen.JvmClassSig("java/lang/Integer"),)
            ),
            inner,
        )
        arr = gen.parse_field_signature("[Ljava/util/Optional<Ljava/lang/String;>;")
        self.assertEqual(
            gen.JvmArraySig(
                gen.JvmClassSig("java/util/Optional", (gen.JvmClassSig("java/lang/String"),))
            ),
            arr,
        )
        self.assertIsNone(gen.parse_field_signature(None))
        self.assertIsNone(gen.parse_field_signature("Ljava/util/List<"))
        self.assertIsNone(gen.parse_field_signature("Ljava/lang/String;EXTRA"))

        # Method signature with formal type params, wildcards, primitive array, and throws clause
        msig = gen.parse_method_signature(
            "<X:Ljava/lang/Exception;>(Ljava/io/InputStream;JLjava/util/function/Supplier<+TX;>;)[B^Ljava/io/IOException;^TX;",
            expected_param_count=3,
        )
        assert msig is not None
        self.assertEqual({"X": (gen.JvmClassSig("java/lang/Exception"),)}, msig.type_params)
        self.assertEqual(3, len(msig.params))
        self.assertEqual(gen.JvmArraySig(gen.JvmPrimitiveSig("B")), msig.return_type)
        # Arity mismatch and malformed signatures fall back cleanly to None
        self.assertIsNone(
            gen.parse_method_signature("(Ljava/lang/String;)V", expected_param_count=2)
        )
        self.assertIsNone(gen.parse_method_signature("(Ljava/lang/String;V"))
        self.assertIsNone(gen.parse_method_signature(None, expected_param_count=0))

    def test_generic_python_type_hints_and_stub_rendering(self) -> None:
        param_id = _make_class("dev/turboism/sdk/cubism/id/ParameterId")
        model = _make_class("dev/turboism/sdk/cubism/model/Model")
        event_iface = _make_class("dev/turboism/sdk/event/TurboismEvent")
        rec_cls = ClassInfo(
            name="dev/turboism/sdk/cubism/model/ModelSummary",
            access=ACC_PUBLIC,
            super_name="java/lang/Record",
            interfaces=[],
            attributes=Attributes(
                signature="<T:Ljava/lang/Object;>Ljava/lang/Record;",
                record_components=[
                    RecordComponent(
                        name="label",
                        descriptor="Ljava/util/Optional;",
                        attributes=Attributes(signature="Ljava/util/Optional<Ljava/lang/String;>;"),
                        declaration_index=0,
                    ),
                    RecordComponent(
                        name="parameterIds",
                        descriptor="Ljava/util/List;",
                        attributes=Attributes(
                            signature="Ljava/util/List<Ldev/turboism/sdk/cubism/id/ParameterId;>;"
                        ),
                        declaration_index=1,
                    ),
                    RecordComponent(
                        name="weights",
                        descriptor="Ljava/util/Map;",
                        attributes=Attributes(
                            signature="Ljava/util/Map<Ljava/lang/String;Ljava/lang/Double;>;"
                        ),
                        declaration_index=2,
                    ),
                    RecordComponent(
                        name="payload",
                        descriptor="Ljava/lang/Object;",
                        attributes=Attributes(signature="TT;"),
                        declaration_index=3,
                    ),
                ],
            ),
            fields=[],
            methods=[
                MethodInfo(
                    access=ACC_PUBLIC,
                    name="<init>",
                    descriptor="(Ljava/util/Optional;Ljava/util/List;Ljava/util/Map;Ljava/lang/Object;)V",
                    attributes=Attributes(
                        method_parameters=[
                            ("label", 0),
                            ("parameterIds", 0),
                            ("weights", 0),
                            ("payload", 0),
                        ]
                    ),
                ),
            ],
            effective_access=ACC_PUBLIC,
            package_name="dev.turboism.sdk.cubism.model",
            is_record=True,
        )
        admitted = [param_id, model, event_iface, rec_cls]
        index = gen.build_sdk_type_index(admitted)

        imports: dict[str, str] = {}

        def _hint(
            desc: str,
            sig: str | None,
            bounds: dict[str, tuple[gen.JvmTypeSig, ...]] | None = None,
        ) -> str:
            jt, _ = gen.parse_type(desc)
            gs = gen.parse_field_signature(sig)
            return gen.python_type_hint(
                jt,
                index,
                "cubism.model",
                imports,
                generic_type=gs,
                type_var_bounds=bounds,
            )

        self.assertEqual(
            "str | None",
            _hint("Ljava/util/Optional;", "Ljava/util/Optional<Ljava/lang/String;>;"),
        )
        self.assertEqual(
            "None",
            _hint("Ljava/util/Optional;", "Ljava/util/Optional<Ljava/lang/Void;>;"),
        )
        self.assertEqual("int | None", _hint("Ljava/util/OptionalInt;", None))
        self.assertEqual("int | None", _hint("Ljava/util/OptionalLong;", None))
        self.assertEqual("float | None", _hint("Ljava/util/OptionalDouble;", None))
        self.assertEqual(
            "list[_sdk_cubism_id.ParameterId]",
            _hint(
                "Ljava/util/List;",
                "Ljava/util/List<Ldev/turboism/sdk/cubism/id/ParameterId;>;",
            ),
        )
        self.assertEqual(
            "set[str] | list[str]",
            _hint("Ljava/util/Set;", "Ljava/util/Set<Ljava/lang/String;>;"),
        )
        self.assertEqual(
            "dict[str, list[_sdk_cubism_id.ParameterId]]",
            _hint(
                "Ljava/util/Map;",
                "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Ldev/turboism/sdk/cubism/id/ParameterId;>;>;",
            ),
        )
        self.assertEqual(
            "Callable[[Model], None]",
            _hint(
                "Ljava/util/function/Consumer;",
                "Ljava/util/function/Consumer<Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual(
            "Callable[[str, int], None]",
            _hint(
                "Ljava/util/function/BiConsumer;",
                "Ljava/util/function/BiConsumer<Ljava/lang/String;Ljava/lang/Integer;>;",
            ),
        )
        self.assertEqual(
            "Callable[[_sdk_cubism_id.ParameterId], str | None]",
            _hint(
                "Ljava/util/function/Function;",
                "Ljava/util/function/Function<Ldev/turboism/sdk/cubism/id/ParameterId;Ljava/util/Optional<Ljava/lang/String;>;>;",
            ),
        )
        self.assertEqual(
            "Callable[[Model], bool]",
            _hint(
                "Ljava/util/function/Predicate;",
                "Ljava/util/function/Predicate<Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual(
            "Callable[[], list[str]]",
            _hint(
                "Ljava/util/function/Supplier;",
                "Ljava/util/function/Supplier<Ljava/util/List<Ljava/lang/String;>;>;",
            ),
        )
        self.assertEqual(
            "type[Model] | str",
            _hint(
                "Ljava/lang/Class;",
                "Ljava/lang/Class<Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual(
            "SdkFuture[Model]",
            _hint(
                "Ljava/util/concurrent/CompletionStage;",
                "Ljava/util/concurrent/CompletionStage<Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual(
            "SdkFuture[_sdk_cubism_id.ParameterId | None]",
            _hint(
                "Ljava/util/concurrent/CompletableFuture;",
                "Ljava/util/concurrent/CompletableFuture<Ljava/util/Optional<Ldev/turboism/sdk/cubism/id/ParameterId;>;>;",
            ),
        )
        self.assertEqual(
            "SdkFuture[None]",
            _hint(
                "Ljava/util/concurrent/CompletionStage;",
                "Ljava/util/concurrent/CompletionStage<Ljava/lang/Void;>;",
            ),
        )
        # Wildcards: + extends, - super, * unbounded
        self.assertEqual(
            "list[Model]",
            _hint(
                "Ljava/util/List;",
                "Ljava/util/List<+Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual(
            "Callable[[Model], None]",
            _hint(
                "Ljava/util/function/Consumer;",
                "Ljava/util/function/Consumer<-Ldev/turboism/sdk/cubism/model/Model;>;",
            ),
        )
        self.assertEqual("list[Any]", _hint("Ljava/util/List;", "Ljava/util/List<*>;"))
        # Type variables: unbounded, class-bounded, interface-bounded, F-bounded
        self.assertEqual(
            "Any",
            _hint(
                "Ljava/lang/Object;",
                "TT;",
                gen.parse_class_type_params("<T:Ljava/lang/Object;>Ljava/lang/Object;"),
            ),
        )
        self.assertEqual(
            "Callable[[], BaseException]",
            _hint(
                "Ljava/util/function/Supplier;",
                "Ljava/util/function/Supplier<+TX;>;",
                gen.parse_class_type_params("<X:Ljava/lang/Exception;>Ljava/lang/Object;"),
            ),
        )
        self.assertEqual(
            "type[_sdk_event.TurboismEvent] | str",
            _hint(
                "Ljava/lang/Class;",
                "Ljava/lang/Class<TT;>;",
                gen.parse_class_type_params(
                    "<T::Ldev/turboism/sdk/event/TurboismEvent;>Ljava/lang/Object;"
                ),
            ),
        )
        self.assertEqual(
            "type[SdkEnum] | str",
            _hint(
                "Ljava/lang/Class;",
                "Ljava/lang/Class<TE;>;",
                gen.parse_class_type_params("<E:Ljava/lang/Enum<TE;>;>Ljava/lang/Object;"),
            ),
        )
        # Malformed signature falls back to erased descriptor
        self.assertEqual("list[Any]", _hint("Ljava/util/List;", "Ljava/util/List<broken"))
        self.assertEqual(
            {"_sdk_cubism_id": "turboism.cubism.id", "_sdk_event": "turboism.event"},
            imports,
        )

        # End-to-end package rendering with generic method, static constant, and record components
        msig_async = gen.parse_method_signature(
            "<T::Ldev/turboism/sdk/event/TurboismEvent;>(Ljava/lang/Class<TT;>;Ljava/util/function/Consumer<TT;>;)Ljava/util/concurrent/CompletionStage<Ljava/lang/Void;>;",
            expected_param_count=2,
        )
        assert msig_async is not None
        subscribe_member = _make_member(
            0,
            model.name,
            "subscribeAsync",
            "(Ljava/lang/Class;Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletionStage;",
            param_names=["event_type", "handler"],
        )
        subscribe_member.generic_params = msig_async.params
        subscribe_member.generic_return_type = msig_async.return_type
        subscribe_member.type_var_bounds = msig_async.type_params

        const_tags = gen.AdmittedConstant(
            owner_internal=model.name,
            name="KNOWN_TAGS",
            python_name="KNOWN_TAGS",
            descriptor="Ljava/util/Set;",
            jvm_type=gen.parse_type("Ljava/util/Set;")[0],
            literal_expr=None,
            method_id=1,
            generic_type=gen.parse_field_signature("Ljava/util/Set<Ljava/lang/String;>;"),
        )

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(
                admitted, [subscribe_member], {model.name: [const_tags]}, out_dir
            )
            model_pyi = (out_dir / "turboism/cubism/model/__init__.pyi").read_text(encoding="utf-8")
            ast.parse(model_pyi)
            self.assertIn("import turboism.cubism.id as _sdk_cubism_id", model_pyi)
            self.assertIn("import turboism.event as _sdk_event", model_pyi)
            self.assertIn("    KNOWN_TAGS: Final[set[str] | list[str]]", model_pyi)
            self.assertIn(
                "    def subscribe_async(self, event_type: type[_sdk_event.TurboismEvent] | str, handler: Callable[[_sdk_event.TurboismEvent], None]) -> SdkFuture[None]: ...",
                model_pyi,
            )
            self.assertIn("    label: str | None = ...", model_pyi)
            self.assertIn("    parameter_ids: list[_sdk_cubism_id.ParameterId] = ...", model_pyi)
            self.assertIn("    weights: dict[str, float] = ...", model_pyi)
            self.assertIn("    payload: Any = ...", model_pyi)

    def test_sdk_future_generic_parameterization(self) -> None:
        runtime_path = ROOT / "scripts/python_sdk_template/_runtime.py"
        spec = importlib.util.spec_from_file_location("_test_runtime_generic", runtime_path)
        assert spec is not None and spec.loader is not None
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        future_int = mod.SdkFuture[int]
        future_none = mod.SdkFuture[None]
        self.assertIs(future_int.__origin__, mod.SdkFuture)
        self.assertEqual((int,), future_int.__args__)
        self.assertIs(future_none.__origin__, mod.SdkFuture)
        self.assertEqual((type(None),), future_none.__args__)

    def test_authoring_transaction_transfers_handle_ownership_across_gc(self) -> None:
        runtime_path = ROOT / "scripts/python_sdk_template/_runtime.py"
        spec = importlib.util.spec_from_file_location("_test_runtime_tx_ownership", runtime_path)
        assert spec is not None and spec.loader is not None
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)

        conn = mod.BridgeConnection(
            io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO())
        )
        committed_hid = 777

        def fake_commit(label: str, ops: list[dict[str, object]]) -> object:
            self.assertEqual(label, "Create Handle")
            self.assertEqual(len(ops), 1)
            decoded = conn.from_wire(
                {"$h": committed_hid, "$t": "dev.turboism.sdk.cubism.model.Part"}
            )
            return types.SimpleNamespace(value=[decoded])

        conn.commit_transaction_batch = fake_commit  # type: ignore[method-assign]
        mod._THREAD_STATE.connection = conn
        try:
            with mod.authoring_transaction("Create Handle") as tx:
                handle = tx.record_call(
                    method_id=1,
                    handle_id=10,
                    args=(),
                    return_type="dev.turboism.sdk.cubism.model.Part",
                )
                self.assertTrue(handle._is_uncommitted_tx_handle())

            # Temporary proxy decoded in fake_commit is collected without releasing the host handle
            gc.collect()
            self.assertEqual(conn._drain_releases(), [])
            self.assertEqual(handle._handle_id, committed_hid)
            self.assertFalse(handle._is_uncommitted_tx_handle())
            self.assertIs(conn._handle_proxies.get(committed_hid), handle)
            self.assertIs(tx.result.value[0], handle)

            # Dropping the bound caller handle and transaction result releases the host handle exactly once
            del handle
            del tx
            gc.collect()
            self.assertEqual(conn._drain_releases(), [committed_hid])
            self.assertIsNone(conn._handle_proxies.get(committed_hid))
            gc.collect()
            self.assertEqual(conn._drain_releases(), [])
        finally:
            mod._THREAD_STATE.connection = None

    def test_compiled_sdk_generic_stub_parity(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, by_name = gen.collect_sdk_model(sdk_dir)
        sdk_type_index = gen.build_sdk_type_index(admitted)

        parameterized_containers = {
            "java/util/Optional",
            "java/util/List",
            "java/util/Set",
            "java/util/Map",
            "java/util/function/Consumer",
            "java/util/function/BiConsumer",
            "java/util/function/Function",
            "java/util/function/Predicate",
            "java/util/function/Supplier",
            "java/lang/Class",
            "java/util/concurrent/CompletionStage",
            "java/util/concurrent/CompletableFuture",
        }
        erased_hints = {
            "Any | None",
            "list[Any]",
            "set[Any] | list[Any]",
            "dict[Any, Any]",
            "Callable[[Any], None]",
            "Callable[[Any, Any], None]",
            "Callable[[Any], Any]",
            "Callable[[Any], bool]",
            "Callable[[], Any]",
            "type[Any] | str",
            "SdkFuture",
            "SdkFuture[Any]",
        }

        def _has_concrete_arg(
            sig: gen.JvmTypeSig, bounds: dict[str, tuple[gen.JvmTypeSig, ...]] | None
        ) -> bool:
            if (
                not isinstance(sig, gen.JvmClassSig)
                or sig.internal_name not in parameterized_containers
            ):
                return False
            for arg in sig.type_args:
                if isinstance(arg, gen.JvmWildcardSig):
                    if arg.variance == "*" or arg.bound is None:
                        continue
                    arg = arg.bound
                if isinstance(arg, gen.JvmTypeVarSig):
                    tbounds = (bounds or {}).get(arg.name, ())
                    if not any(
                        not (
                            isinstance(b, gen.JvmClassSig) and b.internal_name == "java/lang/Object"
                        )
                        for b in tbounds
                    ):
                        continue
                if isinstance(arg, gen.JvmClassSig) and arg.internal_name == "java/lang/Object":
                    continue
                return True
            return False

        # Every Signature-bearing method, constant, and record component must parse and resolve concrete generics
        unexpected_erased: list[tuple[str, str, str, str]] = []
        for m in members:
            if m.is_field_getter:
                continue
            cls = by_name[m.owner_internal]
            raw_m = next(
                (x for x in cls.methods if x.name == m.name and x.descriptor == m.descriptor),
                None,
            )
            if raw_m is not None and raw_m.attributes.signature:
                self.assertIsNotNone(
                    m.generic_return_type,
                    f"Failed to parse signature on {m.owner_internal}.{m.name}",
                )
                assert m.generic_params is not None and m.generic_return_type is not None
                for pt, gp in zip(m.params, m.generic_params, strict=False):
                    hint = gen.python_type_hint(
                        pt,
                        sdk_type_index,
                        "",
                        None,
                        generic_type=gp,
                        type_var_bounds=m.type_var_bounds,
                    )
                    if hint in erased_hints and _has_concrete_arg(gp, m.type_var_bounds):
                        unexpected_erased.append(("param", m.owner_internal, m.name, hint))
                ret_hint = gen.python_type_hint(
                    m.return_type,
                    sdk_type_index,
                    "",
                    None,
                    generic_type=m.generic_return_type,
                    type_var_bounds=m.type_var_bounds,
                )
                if ret_hint in erased_hints and _has_concrete_arg(
                    m.generic_return_type, m.type_var_bounds
                ):
                    unexpected_erased.append(("return", m.owner_internal, m.name, ret_hint))

        for owner, consts in constants_by_owner.items():
            cls = by_name[owner]
            for const in consts:
                raw_f = next(
                    (
                        x
                        for x in cls.fields
                        if x.name == const.name and x.descriptor == const.descriptor
                    ),
                    None,
                )
                if raw_f is not None and raw_f.attributes.signature:
                    self.assertIsNotNone(
                        const.generic_type,
                        f"Failed to parse field signature on {owner}.{const.name}",
                    )
                    assert const.generic_type is not None
                    hint = gen.python_type_hint(
                        const.jvm_type,
                        sdk_type_index,
                        "",
                        None,
                        generic_type=const.generic_type,
                        type_var_bounds=const.type_var_bounds,
                    )
                    if hint in erased_hints and _has_concrete_arg(
                        const.generic_type, const.type_var_bounds
                    ):
                        unexpected_erased.append(("constant", owner, const.name, hint))

        for cls in admitted:
            if not cls.is_record:
                continue
            rec_bounds = gen.parse_class_type_params(cls.attributes.signature) or None
            for rc in cls.attributes.record_components:
                if not rc.attributes.signature:
                    continue
                gs = gen.parse_field_signature(rc.attributes.signature)
                self.assertIsNotNone(
                    gs,
                    f"Failed to parse record component signature on {cls.name}.{rc.name}",
                )
                assert gs is not None
                jt, _ = gen.parse_type(rc.descriptor)
                hint = gen.python_type_hint(
                    jt,
                    sdk_type_index,
                    "",
                    None,
                    generic_type=gs,
                    type_var_bounds=rec_bounds,
                )
                if hint in erased_hints and _has_concrete_arg(gs, rec_bounds):
                    unexpected_erased.append(("record", cls.name, rc.name, hint))

        self.assertEqual([], unexpected_erased)

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, members, constants_by_owner, out_dir)
            pyi_files = sorted(out_dir.rglob("*.pyi"))
            self.assertGreater(len(pyi_files), 0)
            for pyi_path in pyi_files:
                ast.parse(pyi_path.read_text(encoding="utf-8"))

            perm_pyi = (out_dir / "turboism/permission/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("KNOWN_IDS: Final[set[str] | list[str]]", perm_pyi)
            runtime_pyi = (out_dir / "turboism/runtime/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("LOCALE_OPTIONS: ClassVar[list[str]]", runtime_pyi)
            config_pyi = (out_dir / "turboism/config/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("-> SdkFuture[None]: ...", config_pyi)
            self.assertIn("-> SdkFuture[ConfigReadResult]: ...", config_pyi)
            action_pyi = (out_dir / "turboism/action/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("default_shortcut: str | None = ...", action_pyi)
            event_pyi = (out_dir / "turboism/event/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn('_E = TypeVar("_E", bound="EventBus.TurboismEvent")', event_pyi)
            self.assertRegex(
                event_pyi,
                r"def subscribe\(self, \w+: type\[_E\] \| str, "
                r"\w+: Callable\[\[_E\], None\]\) -> _sdk_plugin\.Registration: \.\.\.",
            )
            self.assertIn("class EventSubscriberHandler(SdkObject, Generic[_E]):", event_pyi)
            self.assertRegex(
                event_pyi,
                r"def register\(self, \w+: type\[_E\] \| str, .*, "
                r"\w+: EventSubscriberHandler\[_E\]\) -> None: \.\.\.",
            )

    def test_format_docstring_escaping_and_sections(self) -> None:
        tricky_texts = [
            'Simple summary with "quotes".',
            'Contains triple """ quotes inside.',
            'Ends with quote"',
            r"Contains backslash \n and trailing \\",
            'Multi-line summary.\n\nSecond paragraph with """ and \\.',
        ]
        for text in tricky_texts:
            lines = gen._format_docstring_lines(text, "    ")
            snippet = "def f():\n" + "\n".join(lines) + "\n    pass\n"
            tree = ast.parse(snippet)
            fn = tree.body[0]
            self.assertIsInstance(fn, ast.FunctionDef)
            doc = ast.get_docstring(fn)
            self.assertIsNotNone(doc)
            assert doc is not None
            self.assertGreater(len(doc.strip()), 0)

        cls = _make_class(
            "dev/turboism/sdk/demo/SampleRecord",
            is_record=True,
            record_components=[("modelId", "Ljava/lang/String;"), ("maxDepth", "I")],
        )
        catalog = {
            "packages": {"dev.turboism.sdk.demo": {"summary": "Demo package overview."}},
            "types": {
                "dev/turboism/sdk/demo/SampleRecord": {
                    "summary": "A sample record.",
                    "params": {
                        "modelId": "the target model ID",
                        "maxDepth": "maximum traversal depth",
                    },
                    "deprecated": "Use `NewSampleRecord` instead.",
                }
            },
            "methods": {},
            "fields": {},
        }
        cls_doc = gen._format_class_docstring(cls, catalog, is_rec=True)
        self.assertIsNotNone(cls_doc)
        assert cls_doc is not None
        self.assertIn("A sample record.", cls_doc)
        self.assertIn("Attributes:", cls_doc)
        self.assertIn("model_id: the target model ID", cls_doc)
        self.assertIn("max_depth: maximum traversal depth", cls_doc)
        self.assertIn("Deprecated:", cls_doc)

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


class PluginCliAndWheelTests(unittest.TestCase):
    """Tests for the built-in ``turboism-plugin`` CLI and wheel ``entry_points.txt``."""

    def test_wheel_contains_plugin_cli_and_entry_points(self) -> None:
        import json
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
        import json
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
        import json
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

    def test_plugin_cli_shared_contract_and_permission_anti_drift(self) -> None:
        import ast
        import json
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        contract_path = ROOT / "scripts" / "python_sdk_template" / "publish-contract.json"
        perm_ids_path = (
            ROOT
            / "sdk"
            / "src"
            / "main"
            / "resources"
            / "dev"
            / "turboism"
            / "sdk"
            / "permission"
            / "permission-ids.txt"
        )
        contract_doc = json.loads(contract_path.read_text(encoding="utf-8"))
        contract_py = contract_doc["artifacts"]["python"]
        expected_perms = frozenset(
            line.strip()
            for line in perm_ids_path.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")
        )

        # Ensure plugin_cli.py only imports Python stdlib modules (plus optional relative _plugin_cli_data).
        tree = ast.parse(cli_path.read_text(encoding="utf-8"), filename=str(cli_path))
        stdlib = set(sys.stdlib_module_names)
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    top = alias.name.split(".", 1)[0]
                    self.assertIn(top, stdlib, f"Non-stdlib import in plugin_cli.py: {alias.name}")
            elif isinstance(node, ast.ImportFrom) and node.level == 0 and node.module:
                top = node.module.split(".", 1)[0]
                self.assertIn(top, stdlib, f"Non-stdlib import in plugin_cli.py: {node.module}")

        spec = importlib.util.spec_from_file_location("test_plugin_cli_contract_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            gradle_common_path = ROOT / "gradle" / "common-java.gradle.kts"
            framework_version_match = re.search(
                r'turboismFrameworkVersion"\]\s*=\s*"((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))"',
                gradle_common_path.read_text(encoding="utf-8"),
            )
            self.assertIsNotNone(
                framework_version_match,
                f"Expected turboismFrameworkVersion in {gradle_common_path}",
            )
            assert framework_version_match is not None
            expected_framework_version = framework_version_match.group(1)
            self.assertEqual(cli.DEFAULT_SDK_VERSION, expected_framework_version)
            self.assertEqual(cli._load_fallback_sdk_version(), expected_framework_version)
            with tempfile.TemporaryDirectory() as ver_tmp:
                ver_tmp_path = Path(ver_tmp)
                custom_gradle = ver_tmp_path / "common-java.gradle.kts"
                custom_gradle.write_text(
                    'rootProject.extra["turboismFrameworkVersion"] = "1.2.3"\n',
                    encoding="utf-8",
                )
                self.assertEqual(cli._load_fallback_sdk_version(custom_gradle), "1.2.3")

                missing_gradle = ver_tmp_path / "missing.gradle.kts"
                self.assertEqual(
                    cli._load_fallback_sdk_version(missing_gradle), cli._FALLBACK_SDK_VERSION
                )

                malformed_gradle = ver_tmp_path / "malformed.gradle.kts"
                malformed_gradle.write_text(
                    'rootProject.extra["turboismFrameworkVersion"] = "not-a-semver"\n',
                    encoding="utf-8",
                )
                self.assertEqual(
                    cli._load_fallback_sdk_version(malformed_gradle), cli._FALLBACK_SDK_VERSION
                )

                empty_gradle = ver_tmp_path / "empty.gradle.kts"
                empty_gradle.write_text("// no version declared\n", encoding="utf-8")
                self.assertEqual(
                    cli._load_fallback_sdk_version(empty_gradle), cli._FALLBACK_SDK_VERSION
                )

            self.assertEqual(cli.MAX_MANIFEST_BYTES, contract_py["maxDescriptorBytes"])
            self.assertEqual(cli.MAX_PERMISSIONS, contract_py["maxPermissions"])
            self.assertEqual(cli.MAX_PERMISSIONS, 100)
            self.assertEqual(cli.MAX_SIDECAR_VERSIONS, contract_py["maxCubismVersions"])
            self.assertEqual(cli.MAX_SIDECAR_VERSIONS, 256)
            self.assertEqual(cli.MAX_ZIP_BYTES, contract_py["maxCompressedBytes"])
            self.assertEqual(cli.MAX_UNCOMPRESSED_BYTES, contract_py["maxUncompressedBytes"])
            self.assertEqual(cli.MAX_ENTRIES, contract_py["maxEntries"])
            self.assertEqual(cli.MAX_COMPRESSION_RATIO, float(contract_py["maxCompressionRatio"]))
            self.assertEqual(cli.MAX_COMPRESSION_RATIO, 100.0)
            self.assertFalse(hasattr(cli, "CUBISM_SIDECAR_FALLBACK_PATH"))
            # Deprecated DEFAULT_* constants remain exported for Python SDK API backward
            # compatibility, while runtime values come strictly from publish-contract.json.
            self.assertEqual(cli.DEFAULT_MAX_SIDECAR_VERSIONS, 100)
            self.assertEqual(cli.DEFAULT_MAX_COMPRESSION_RATIO, 100.0)
            self.assertEqual(
                cli.DEFAULT_CUBISM_SIDECAR_FALLBACK_PATH,
                "META-INF/turboism/cubism-versions.json",
            )
            self.assertEqual(
                cli.DEFAULT_DISALLOWED_ARCHIVE_EXTENSIONS,
                frozenset({".pyc", ".pyo", ".whl", ".egg"}),
            )
            self.assertEqual(
                cli.DEFAULT_NATIVE_EXTENSION_SUFFIXES,
                (".so", ".pyd", ".dll", ".dylib"),
            )
            self.assertNotEqual(cli.MAX_SIDECAR_VERSIONS, cli.DEFAULT_MAX_SIDECAR_VERSIONS)
            self.assertNotIn("cubismSidecarFallbackPath", contract_py)
            self.assertEqual(
                cli.DISALLOWED_ARCHIVE_EXTENSIONS,
                frozenset(contract_py["disallowedArchiveExtensions"]),
            )
            self.assertEqual(
                cli.EXCLUDED_FILE_SUFFIXES,
                frozenset({".pyc", ".pyo", ".whl", ".egg"}),
            )
            self.assertEqual(
                cli.NATIVE_EXTENSION_SUFFIXES, tuple(contract_py["nativeExtensionSuffixes"])
            )
            self.assertEqual(
                cli.ALLOWED_SCHEMA_VERSIONS, frozenset(contract_py["admittedSchemaVersions"])
            )
            self.assertEqual(cli.ALLOWED_LANGUAGES, frozenset(contract_py["allowedLanguages"]))
            self.assertFalse(hasattr(cli, "_FALLBACK_PYTHON_CONTRACT"))

            # Malformed or incomplete publish-contract.json must fail loudly rather than being swallowed.
            with tempfile.TemporaryDirectory() as bad_tmp:
                bad_json = Path(bad_tmp) / "bad.json"
                bad_json.write_text("{not valid json", encoding="utf-8")
                with self.assertRaises(json.JSONDecodeError):
                    cli._load_python_publish_contract(bad_json)

                incomplete_json = Path(bad_tmp) / "incomplete.json"
                incomplete_json.write_text(
                    json.dumps({"artifacts": {"python": {"maxEntries": 10}}}), encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "missing artifacts.python keys"):
                    cli._load_python_publish_contract(incomplete_json)

                for required_key in (
                    "maxPermissions",
                    "maxCubismVersions",
                    "maxCompressionRatio",
                    "disallowedArchiveExtensions",
                    "nativeExtensionSuffixes",
                ):
                    partial_py = dict(contract_py)
                    partial_py.pop(required_key, None)
                    partial_json = Path(bad_tmp) / f"missing-{required_key}.json"
                    partial_json.write_text(
                        json.dumps({"artifacts": {"python": partial_py}}), encoding="utf-8"
                    )
                    with self.assertRaisesRegex(ValueError, required_key):
                        cli._load_python_publish_contract(partial_json)

            # Fallback permission table and direct-source loader must both match permission-ids.txt 100%.
            self.assertEqual(cli._FALLBACK_PERMISSION_IDS, expected_perms)
            self.assertEqual(cli.KNOWN_PERMISSION_IDS, expected_perms)

            # Fallback retired plugin ID table and direct-source loader must both match retired-plugins.txt 100%.
            expected_retired = frozenset(
                line.strip()
                for line in (ROOT / "packaging" / "retired-plugins.txt")
                .read_text(encoding="utf-8")
                .splitlines()
                if line.strip()
            )
            self.assertEqual(cli._FALLBACK_RETIRED_PLUGIN_IDS, expected_retired)
            self.assertEqual(cli.RETIRED_PLUGIN_IDS, expected_retired)

            from python_sdk_gen import packaging as sdk_packaging

            with tempfile.TemporaryDirectory() as bad_retired_tmp:
                bad_retired_dir = Path(bad_retired_tmp)
                with self.assertRaises(FileNotFoundError):
                    sdk_packaging._load_retired_plugin_ids(bad_retired_dir / "missing.txt")

                empty_retired = bad_retired_dir / "empty.txt"
                empty_retired.write_text("", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "empty"):
                    sdk_packaging._load_retired_plugin_ids(empty_retired)

                invalid_retired = bad_retired_dir / "invalid.txt"
                invalid_retired.write_text("com.example.not-retired\n", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "invalid entry"):
                    sdk_packaging._load_retired_plugin_ids(invalid_retired)

                unsorted_retired = bad_retired_dir / "unsorted.txt"
                unsorted_retired.write_text(
                    "dev.turboism.plugin.zeta\ndev.turboism.plugin.alpha\n", encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "unique and ASCII-sorted"):
                    sdk_packaging._load_retired_plugin_ids(unsorted_retired)

                dup_retired = bad_retired_dir / "dup.txt"
                dup_retired.write_text(
                    "dev.turboism.plugin.alpha\ndev.turboism.plugin.alpha\n", encoding="utf-8"
                )
                with self.assertRaisesRegex(ValueError, "unique and ASCII-sorted"):
                    sdk_packaging._load_retired_plugin_ids(dup_retired)

            runtime_gradle = (ROOT / "runtime" / "build.gradle.kts").read_text(encoding="utf-8")
            gen_task_start = runtime_gradle.index("val generatePythonSdkBindings by")
            gen_task_end = runtime_gradle.index("outputs.cacheIf", gen_task_start)
            self.assertIn(
                'rootProject.file("packaging/retired-plugins.txt")',
                runtime_gradle[gen_task_start:gen_task_end],
            )
            for intercept_perm in (
                "turboism.cubism.project.intercept",
                "turboism.cubism.archive.intercept",
                "turboism.cubism.editor.intercept",
                "turboism.cubism.history.intercept",
                "turboism.cubism.clipboard.intercept",
                "turboism.cubism.texture-atlas.intercept",
                "turboism.cubism.edit-session.intercept",
                "turboism.cubism.temporary-deform.intercept",
                "turboism.cubism.model-object.intercept",
                "turboism.cubism.authoring-transaction.intercept",
                "turboism.cubism.physics-settings.intercept",
                "turboism.cubism.physics-bake.intercept",
                "turboism.cubism.model-template.intercept",
                "turboism.cubism.mesh-edit.intercept",
                "turboism.cubism.psd-replace.intercept",
                "turboism.cubism.animation-resource.intercept",
                "turboism.cubism.parameter-structure.intercept",
                "turboism.cubism.shape-copy-paste.intercept",
                "turboism.cubism.animation-parameter-bookmark.intercept",
                "turboism.cubism.ow-viewer.intercept",
                "turboism.cubism.mirror-relation.intercept",
                "turboism.cubism.deform-brush.intercept",
                "turboism.cubism.modeling-guide.intercept",
                "turboism.cubism.art-mesh-mirror.intercept",
                "turboism.cubism.backup.intercept",
                "turboism.cubism.export.intercept",
                "turboism.cubism.external-app-link.intercept",
                "turboism.action.invocation.intercept",
                "turboism.ui.workspace.intercept",
            ):
                self.assertIn(intercept_perm, cli.KNOWN_PERMISSION_IDS)

            # Verify render_pyproject_dist injects identical metadata into _plugin_cli_data.py.
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                src_pkg = tmp_path / "pkg"
                (src_pkg / "turboism").mkdir(parents=True)
                (src_pkg / "turboism" / "__init__.py").write_text('"""SDK."""\n', encoding="utf-8")
                (src_pkg / "turboism" / "py.typed").write_text("", encoding="utf-8")
                dist_dir = tmp_path / "dist-root"
                gen.render_pyproject_dist(dist_dir, src_pkg, "0.70.19")

                wheel_path = dist_dir / "dist" / "turboism_sdk-0.70.19-py3-none-any.whl"
                with zipfile.ZipFile(wheel_path, "r") as zf:
                    cli_data_src = zf.read("turboism/_plugin_cli_data.py").decode("utf-8")
                ns: dict[str, object] = {}
                exec(compile(cli_data_src, "_plugin_cli_data.py", "exec"), ns)
                self.assertEqual(ns["KNOWN_PERMISSION_IDS"], expected_perms)
                self.assertEqual(ns["RETIRED_PLUGIN_IDS"], expected_retired)
                self.assertEqual(ns["MAX_MANIFEST_BYTES"], contract_py["maxDescriptorBytes"])
                self.assertEqual(ns["MAX_PERMISSIONS"], contract_py["maxPermissions"])
                self.assertEqual(ns["MAX_PERMISSIONS"], 100)
                self.assertEqual(ns["MAX_ZIP_BYTES"], contract_py["maxCompressedBytes"])
                self.assertEqual(ns["MAX_UNCOMPRESSED_BYTES"], contract_py["maxUncompressedBytes"])
                self.assertEqual(ns["MAX_ENTRIES"], contract_py["maxEntries"])
                self.assertEqual(ns["MAX_SIDECAR_VERSIONS"], contract_py["maxCubismVersions"])
                self.assertEqual(
                    ns["MAX_COMPRESSION_RATIO"], float(contract_py["maxCompressionRatio"])
                )
                self.assertEqual(
                    ns["DISALLOWED_ARCHIVE_EXTENSIONS"],
                    tuple(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    ns["NATIVE_EXTENSION_SUFFIXES"], tuple(contract_py["nativeExtensionSuffixes"])
                )
                self.assertNotIn("CUBISM_SIDECAR_FALLBACK_PATH", ns)
                self.assertEqual(
                    ns["ALLOWED_SCHEMA_VERSIONS"], tuple(contract_py["admittedSchemaVersions"])
                )
                self.assertEqual(ns["ALLOWED_LANGUAGES"], tuple(contract_py["allowedLanguages"]))
                # Cross-surface anti-drift: publish-contract.json, Java PythonPluginManifestReader,
                # PluginCatalogVerifier, CLI constant, generated _plugin_cli_data, and MCP guide doc.
                java_reader_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "script"
                    / "host"
                    / "PythonPluginManifestReader.java"
                ).read_text(encoding="utf-8")
                java_reader_match = re.search(
                    r"public static final int MAX_PERMISSIONS\s*=\s*(\d+)\s*;", java_reader_src
                )
                self.assertIsNotNone(
                    java_reader_match,
                    "Expected public static final int MAX_PERMISSIONS in PythonPluginManifestReader.java",
                )
                assert java_reader_match is not None
                java_reader_limit = int(java_reader_match.group(1))

                catalog_verifier_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "pluginmanagement"
                    / "PluginCatalogVerifier.java"
                ).read_text(encoding="utf-8")
                catalog_verifier_match = re.search(
                    r"public static final int MAX_PERMISSIONS\s*=\s*(\d+)\s*;",
                    catalog_verifier_src,
                )
                self.assertIsNotNone(catalog_verifier_match)
                assert catalog_verifier_match is not None
                catalog_verifier_limit = int(catalog_verifier_match.group(1))

                guide_doc_src = (
                    ROOT
                    / "plugins"
                    / "mcp"
                    / "src"
                    / "main"
                    / "resources"
                    / "META-INF"
                    / "turboism"
                    / "guides"
                    / "plugin-development.md"
                ).read_text(encoding="utf-8")
                guide_doc_match = re.search(
                    r"\|\s*`permissions`\s*\|[^|]*\|[^|]*\|\s*Up to (\d+) canonical\b",
                    guide_doc_src,
                )
                self.assertIsNotNone(
                    guide_doc_match,
                    "Expected permissions row documenting 'Up to <N> canonical' in plugin-development.md",
                )
                assert guide_doc_match is not None
                guide_doc_limit = int(guide_doc_match.group(1))

                self.assertEqual(java_reader_limit, contract_py["maxPermissions"])
                self.assertEqual(catalog_verifier_limit, contract_py["maxPermissions"])
                self.assertEqual(cli.MAX_PERMISSIONS, java_reader_limit)
                self.assertEqual(ns["MAX_PERMISSIONS"], java_reader_limit)
                self.assertEqual(guide_doc_limit, java_reader_limit)

                zip_installer_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "pluginmanagement"
                    / "PythonPluginZipInstaller.java"
                ).read_text(encoding="utf-8")
                disallowed_match = re.search(
                    r"DISALLOWED_ARCHIVE_EXTENSIONS\s*=\s*(?:List|Set)\.of\(([^)]+)\)",
                    zip_installer_src,
                    re.DOTALL,
                )
                self.assertIsNotNone(
                    disallowed_match,
                    "Expected DISALLOWED_ARCHIVE_EXTENSIONS constant in PythonPluginZipInstaller.java",
                )
                assert disallowed_match is not None
                java_disallowed_exts = tuple(re.findall(r'"([^"]+)"', disallowed_match.group(1)))

                native_match = re.search(
                    r"NATIVE_EXTENSION_SUFFIXES\s*=\s*(?:List|Set)\.of\(([^)]+)\)",
                    zip_installer_src,
                    re.DOTALL,
                )
                self.assertIsNotNone(
                    native_match,
                    "Expected NATIVE_EXTENSION_SUFFIXES constant in PythonPluginZipInstaller.java",
                )
                assert native_match is not None
                java_native_suffixes = tuple(re.findall(r'"([^"]+)"', native_match.group(1)))

                self.assertEqual(
                    frozenset(java_disallowed_exts),
                    frozenset(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    java_disallowed_exts,
                    tuple(contract_py["disallowedArchiveExtensions"]),
                )
                self.assertEqual(
                    frozenset(java_native_suffixes),
                    frozenset(contract_py["nativeExtensionSuffixes"]),
                )
                self.assertEqual(
                    java_native_suffixes,
                    tuple(contract_py["nativeExtensionSuffixes"]),
                )

                # Cross-surface anti-drift for MAX_CUBISM_VERSIONS and lockfile integrity.
                verifier_cubism_match = re.search(
                    r"public static final int MAX_CUBISM_VERSIONS\s*=\s*(\d+)\s*;",
                    catalog_verifier_src,
                )
                self.assertIsNotNone(
                    verifier_cubism_match,
                    "Expected public static final int MAX_CUBISM_VERSIONS in PluginCatalogVerifier.java",
                )
                assert verifier_cubism_match is not None
                verifier_cubism_limit = int(verifier_cubism_match.group(1))

                sidecar_src = (
                    ROOT
                    / "runtime"
                    / "src"
                    / "main"
                    / "java"
                    / "dev"
                    / "turboism"
                    / "core"
                    / "descriptor"
                    / "CubismVersionSidecar.java"
                ).read_text(encoding="utf-8")
                sidecar_cubism_match = re.search(
                    r"(?:(?:public|private|protected)\s+)?static\s+final\s+int\s+MAX_VERSIONS\s*=\s*(\d+)\s*;",
                    sidecar_src,
                )
                self.assertIsNotNone(
                    sidecar_cubism_match,
                    "Expected static final int MAX_VERSIONS in CubismVersionSidecar.java",
                )
                assert sidecar_cubism_match is not None
                sidecar_cubism_limit = int(sidecar_cubism_match.group(1))

                self.assertEqual(verifier_cubism_limit, contract_py["maxCubismVersions"])
                self.assertEqual(sidecar_cubism_limit, contract_py["maxCubismVersions"])
                self.assertEqual(cli.MAX_SIDECAR_VERSIONS, verifier_cubism_limit)
                self.assertEqual(ns["MAX_SIDECAR_VERSIONS"], verifier_cubism_limit)

                cubism_channels = contract_doc.get(
                    "desktopCatalogVerifierMaxCubismVersionsByChannel"
                )
                self.assertIsInstance(cubism_channels, dict)
                assert isinstance(cubism_channels, dict)
                self.assertEqual(cubism_channels["stable"]["maxCubismVersions"], 100)
                self.assertEqual(
                    cubism_channels["beta"]["maxCubismVersions"],
                    contract_py["maxCubismVersions"],
                )

                import scripts.check_publish_contract_sync as contract_sync

                self.assertEqual(contract_sync.check_sync(), [])

                # Verify permission count boundary: 65, 70, and all distinct known IDs pass;
                # duplicate permission IDs fail closed; 100 distinct pass and 101 fail.
                sorted_perms = sorted(expected_perms)
                self.assertGreaterEqual(len(sorted_perms), 70)
                base_manifest = {
                    "format": "turboism.plugin.meta",
                    "schemaVersion": 5,
                    "id": "dev.example.perm-limit",
                    "name": "Permission Limit Test",
                    "version": "1.0.0",
                    "description": "Tests CLI permission count limit.",
                    "language": "py",
                    "entry": "main.py",
                    "turboismApi": "[0.70.19,)",
                    "category": "workflow",
                    "environment": {"requiresCubism": False, "ui": "none"},
                }
                rel_files = {"plugin.json": b"{}", "main.py": b"def init(ctx): pass\n"}
                for count in (65, 70, len(sorted_perms)):
                    perms_list = [
                        {
                            "id": sorted_perms[i],
                            "scope": "application",
                            "reason": f"Needed capability #{i + 1}",
                        }
                        for i in range(count)
                    ]
                    issues = cli._validate_manifest_dict(
                        dict(base_manifest, permissions=perms_list),
                        rel_files,
                        set(),
                    )
                    self.assertEqual(
                        issues,
                        [],
                        f"Expected {count} distinct permissions to pass CLI validation, got {issues}",
                    )

                # Duplicate permission IDs must be rejected fail-closed (v5 object & v2 string).
                dup_v5_issues = cli._validate_manifest_dict(
                    dict(
                        base_manifest,
                        permissions=[
                            {
                                "id": sorted_perms[0],
                                "scope": "application",
                                "reason": "First declaration",
                            },
                            {
                                "id": sorted_perms[0],
                                "scope": "application",
                                "reason": "Duplicate declaration",
                            },
                        ],
                    ),
                    rel_files,
                    set(),
                )
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_DUPLICATE_PERMISSION" for issue in dup_v5_issues
                    ),
                    f"Expected PLUGIN_META_DUPLICATE_PERMISSION for v5 duplicate, got {dup_v5_issues}",
                )
                v2_manifest = {
                    "schemaVersion": 2,
                    "id": "dev.example.perm-dup-v2",
                    "name": "Duplicate V2 Test",
                    "version": "1.0.0",
                    "language": "py",
                    "entry": "main.py",
                    "turboismApi": "[0.70.19,)",
                    "environment": {"requiresCubism": False, "ui": "none"},
                    "permissions": [sorted_perms[0], f" {sorted_perms[0]} "],
                }
                dup_v2_issues = cli._validate_manifest_dict(v2_manifest, rel_files, set())
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_DUPLICATE_PERMISSION" for issue in dup_v2_issues
                    ),
                    f"Expected PLUGIN_META_DUPLICATE_PERMISSION for v2 duplicate, got {dup_v2_issues}",
                )

                # Exact distinct-permission cap: 100 distinct IDs pass, 101 fail with TOO_MANY_PERMISSIONS.
                synthetic_101 = [f"turboism.test.perm-{i:03d}" for i in range(101)]
                orig_known = cli.KNOWN_PERMISSION_IDS
                try:
                    cli.KNOWN_PERMISSION_IDS = frozenset(synthetic_101)
                    exact_100_perms = [
                        {
                            "id": synthetic_101[i],
                            "scope": "application",
                            "reason": f"Needed capability #{i + 1}",
                        }
                        for i in range(100)
                    ]
                    self.assertEqual(
                        cli._validate_manifest_dict(
                            dict(base_manifest, permissions=exact_100_perms),
                            rel_files,
                            set(),
                        ),
                        [],
                    )
                finally:
                    cli.KNOWN_PERMISSION_IDS = orig_known

                over_limit_perms = [
                    {
                        "id": sorted_perms[i % len(sorted_perms)],
                        "scope": "application",
                        "reason": f"Needed capability #{i + 1}",
                    }
                    for i in range(101)
                ]
                over_issues = cli._validate_manifest_dict(
                    dict(base_manifest, permissions=over_limit_perms),
                    rel_files,
                    set(),
                )
                self.assertTrue(
                    any(
                        issue.code == "PLUGIN_META_TOO_MANY_PERMISSIONS" and "100" in issue.message
                        for issue in over_issues
                    ),
                    f"Expected PLUGIN_META_TOO_MANY_PERMISSIONS for 101 entries, got {over_issues}",
                )

                ast_rules_path = ROOT / "scripts" / "python_sdk_template" / "python-ast-rules.json"
                expected_ast_rules = json.loads(ast_rules_path.read_text(encoding="utf-8"))
                self.assertEqual(ns["PYTHON_AST_RULES"], expected_ast_rules)
                self.assertEqual(cli._PYTHON_AST_RULES, expected_ast_rules)

            # Malformed or incomplete python-ast-rules.json must fail loudly.
            with tempfile.TemporaryDirectory() as bad_rules_tmp:
                bad_rules = Path(bad_rules_tmp) / "bad-rules.json"
                bad_rules.write_text("{invalid", encoding="utf-8")
                with self.assertRaises(json.JSONDecodeError):
                    cli._load_python_ast_rules(bad_rules)

                incomplete_rules = Path(bad_rules_tmp) / "incomplete-rules.json"
                incomplete_rules.write_text(
                    json.dumps(
                        {
                            "format": "turboism.python.ast-rules",
                            "schemaVersion": 1,
                            "quotas": {"maxPythonFiles": 10},
                            "capabilities": {},
                            "rules": {},
                        }
                    ),
                    encoding="utf-8",
                )
                with self.assertRaisesRegex(ValueError, "missing quotas keys"):
                    cli._load_python_ast_rules(incomplete_rules)

                for required_rule_key in (
                    "namespaceReflectionBuiltins",
                    "allowedPep263Encodings",
                    "partialSensitiveModules",
                    "asyncioNetworkAttrs",
                    "sysDynamicAttrs",
                    "operatorDynamicAttrs",
                    "sensitiveFrameAttrs",
                ):
                    missing_key_doc = json.loads(ast_rules_path.read_text(encoding="utf-8"))
                    del missing_key_doc["rules"][required_rule_key]
                    missing_key_path = Path(bad_rules_tmp) / f"missing-{required_rule_key}.json"
                    missing_key_path.write_text(json.dumps(missing_key_doc), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, required_rule_key):
                        cli._load_python_ast_rules(missing_key_path)
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_requires_cubism_sidecar_enforcement_and_fallback(self) -> None:
        import json
        import zipfile

        cli_path = ROOT / "scripts" / "python_sdk_template" / "plugin_cli.py"
        spec = importlib.util.spec_from_file_location("test_plugin_cli_req_cubism_mod", cli_path)
        assert spec is not None and spec.loader is not None
        cli = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = cli
        try:
            spec.loader.exec_module(cli)
            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                plugin_dir = tmp_path / "cubism-req"
                rc = cli.main(
                    [
                        "init",
                        "--dir",
                        str(plugin_dir),
                        "--id",
                        "com.example.cubism-req",
                        "--requires-cubism",
                        "true",
                        "--non-interactive",
                    ]
                )
                self.assertEqual(rc, 0)
                sidecar_bytes = (plugin_dir / "cubism-versions.json").read_bytes()

                # Removing cubism-versions.json must fail validate_directory and validate_zip.
                (plugin_dir / "cubism-versions.json").unlink()
                dir_codes = {i.code for i in cli.validate_directory(plugin_dir)}
                self.assertIn("CUBISM_SIDECAR_MISSING", dir_codes)

                missing_zip = tmp_path / "missing-sidecar.zip"
                with zipfile.ZipFile(missing_zip, "w") as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("vendor/", b"")
                zip_codes = {i.code for i in cli.validate_zip(missing_zip)}
                self.assertIn("CUBISM_SIDECAR_MISSING", zip_codes)

                # Providing META-INF/turboism/cubism-versions.json without root cubism-versions.json
                # must be rejected with an actionable migration error in both dir and zip.
                fallback_path = plugin_dir / "META-INF" / "turboism" / "cubism-versions.json"
                fallback_path.parent.mkdir(parents=True, exist_ok=True)
                fallback_path.write_bytes(sidecar_bytes)
                dir_issues = cli.validate_directory(plugin_dir)
                self.assertIn("CUBISM_SIDECAR_MISPLACED", {i.code for i in dir_issues})
                self.assertTrue(
                    any("cubism-versions.json" in i.message for i in dir_issues),
                    dir_issues,
                )

                fallback_zip = tmp_path / "fallback-sidecar.zip"
                with zipfile.ZipFile(fallback_zip, "w") as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("vendor/", b"")
                    zf.writestr("META-INF/turboism/cubism-versions.json", sidecar_bytes)
                zip_issues = cli.validate_zip(fallback_zip)
                self.assertIn("CUBISM_SIDECAR_MISPLACED", {i.code for i in zip_issues})
                self.assertTrue(
                    any("cubism-versions.json" in i.message for i in zip_issues),
                    zip_issues,
                )

                # Clean up misplaced sidecar and restore root cubism-versions.json for boundary tests.
                fallback_path.unlink()
                root_sidecar = plugin_dir / "cubism-versions.json"

                # Boundary: 256 versions passes, 257 versions fails.
                ok_256 = json.dumps(
                    {
                        "format": "turboism.plugin-cubism-versions/v1",
                        "plugin": "com.example.cubism-req",
                        "supportedVersions": [f"5.{i // 100}.{i % 100:02d}" for i in range(256)],
                    }
                ).encode("utf-8")
                root_sidecar.write_bytes(ok_256)
                self.assertEqual(cli.validate_directory(plugin_dir), [])

                bad_257 = json.dumps(
                    {
                        "format": "turboism.plugin-cubism-versions/v1",
                        "plugin": "com.example.cubism-req",
                        "supportedVersions": [f"5.{i // 100}.{i % 100:02d}" for i in range(257)],
                    }
                ).encode("utf-8")
                root_sidecar.write_bytes(bad_257)
                self.assertIn(
                    "CUBISM_SIDECAR_TOO_MANY_VERSIONS",
                    {i.code for i in cli.validate_directory(plugin_dir)},
                )

                # Boundary: compression ratio > 100:1 is rejected by validate_zip.
                bomb_zip = tmp_path / "ratio-bomb.zip"
                with zipfile.ZipFile(bomb_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                    zf.writestr("plugin.json", (plugin_dir / "plugin.json").read_bytes())
                    zf.writestr("main.py", (plugin_dir / "main.py").read_bytes())
                    zf.writestr("cubism-versions.json", sidecar_bytes)
                    zf.writestr("bomb.txt", b"A" * (256 * 1024))
                self.assertIn(
                    "ARCHIVE_COMPRESSION_RATIO",
                    {i.code for i in cli.validate_zip(bomb_zip)},
                )
        finally:
            sys.modules.pop(spec.name, None)

    def test_plugin_cli_disallowed_extensions_native_warnings_and_compression_ratio(self) -> None:
        import contextlib
        import io
        import json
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
        import io
        import json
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
        import io
        import json
        import os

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

    def test_plugin_cli_python_ast_security_parity_bypass_and_hardening(self) -> None:
        import ast
        import contextlib
        import copy
        import io
        import json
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
            self.assertIn('event_type="upstream-python-ast-rules-updated"', sync_wf_text)
            self.assertRegex(sync_wf_text, r"actions/create-github-app-token@[0-9a-f]{40}\b")
            self.assertIn("PERMISSION_SYNC_APP_ID", sync_wf_text)
            self.assertIn("PERMISSION_SYNC_APP_PRIVATE_KEY", sync_wf_text)
            self.assertIn("GH_TOKEN: ${{ steps.app_token.outputs.token }}", sync_wf_text)
            self.assertNotIn("PLUGIN_DIRECTORY_DISPATCH_TOKEN", sync_wf_text)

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
        import json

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
        import json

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

    def test_plugin_cli_manifest_validation_parity_category_retired_id_and_sidecar_fallback(
        self,
    ) -> None:
        import json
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


class RuntimeDeprecationWarningTest(unittest.TestCase):
    """Verify generated deprecated Python SDK types, methods, and static fields emit DeprecationWarning."""

    def test_generated_deprecated_record_methods_and_static_field_emit_warnings(
        self,
    ) -> None:
        import warnings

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
        import warnings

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
                    e["owner"] == "dev/turboism/sdk/cubism/model/AnimationDocument"
                    and e["method"] == "relinkResource"
                )
            ]
            missing_path = Path(tmp) / "missing.json"
            missing_path.write_text(json.dumps(missing_manifest), encoding="utf-8")
            with self.assertRaisesRegex(
                ValueError,
                r"(?s)Unclassified non-void dev\.turboism\.sdk\.cubism\.\* methods.*AnimationDocument#relinkResource",
            ):
                gen.collect_sdk_model(
                    sdk_dir,
                    read_only_manifest=missing_path,
                    validate_manifest=True,
                )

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
        ]

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)

            # Valid manifest passes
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
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            valid_manifest = gen.load_static_permission_manifest(valid_path)
            gen.validate_static_permission_manifest(members, by_name, valid_manifest)

            # Missing entry for privileged static method fails closed
            empty_path = tmp_path / "empty.json"
            empty_path.write_text(
                json.dumps({"schemaVersion": 1, "entries": []}),
                encoding="utf-8",
            )
            empty_manifest = gen.load_static_permission_manifest(empty_path)
            with self.assertRaises(ValueError) as missing_ctx:
                gen.validate_static_permission_manifest(members, by_name, empty_manifest)
            self.assertIn("RuntimeExportPreflightEngine#evaluate", str(missing_ctx.exception))

            # Stale entry pointing to nonexistent method fails closed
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

    def test_polymorphic_lifecycle_events_and_model_object_snapshot_runtime_and_mypy(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            pkg_out = tmp_path / "pkg"
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)

            # 1. Runtime polymorphism across 3 lifecycle event families (Before/BeforeVeto/On/After)
            #    plus ModelObjectSnapshot, verifying RPC dispatch and read-only enforcement.
            runtime_check = tmp_path / "poly_runtime_check.py"
            runtime_check.write_text(
                """
import dataclasses
import sys
from unittest import mock

from turboism import SdkObject
from turboism.action import ActionRegistry
from turboism.cubism import ArtMeshSnapshot, ModelObjectSnapshot
from turboism.cubism.event import (
    AuthoringTransactionLifecycleEvent,
    EditSessionLifecycleEvent,
    ModelObjectLifecycleEvent,
)
from turboism.cubism.model import Canvas


class _StubConn:
    def enqueue_release(self, _handle_id: int) -> None:
        pass


_STUB_CONN = _StubConn()


def _make_proxy(cls, handle_id: int):
    obj = cls.__new__(cls)
    SdkObject.__init__(obj, handle_id, connection=_STUB_CONN)
    return obj


def read_edit_session(event: EditSessionLifecycleEvent) -> tuple[object, object, str]:
    return (event.kind, event.document, event.plugin_id)


def read_authoring_tx(event: AuthoringTransactionLifecycleEvent) -> tuple[object, str, str]:
    return (event.kind, event.label, event.plugin_id)


def read_model_obj(event: ModelObjectLifecycleEvent) -> tuple[object, object, object]:
    return (event.operation, event.kind, event.target)


def read_snapshot(item: ModelObjectSnapshot) -> tuple[str, str]:
    return (item.id, item.name)


# --- 1. EditSessionLifecycleEvent (Before, BeforeVeto, On, After) ---
es_before = EditSessionLifecycleEvent.Before(
    kind="BEGIN", document="doc-1", plugin_id="plug.es"
)
es_on = EditSessionLifecycleEvent.On(
    kind="BEGIN", document="doc-1", plugin_id="plug.es"
)
es_after = EditSessionLifecycleEvent.After(
    kind="BEGIN", document="doc-1", plugin_id="plug.es", succeeded=True
)
es_veto = _make_proxy(EditSessionLifecycleEvent.BeforeVeto, 101)
es_calls = []
def _es_invoke(method_id, args, *, read_only=False, return_type=""):
    es_calls.append((method_id, args, read_only))
    return ["BEGIN", "doc-1", "plug.es"][(len(es_calls) - 1) % 3]

with mock.patch.object(es_veto, "_invoke", side_effect=_es_invoke):
    assert read_edit_session(es_before) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_veto) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_on) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_after) == ("BEGIN", "doc-1", "plug.es")
    # Second read must hit RPC again (no stale caching)
    assert read_edit_session(es_veto) == ("BEGIN", "doc-1", "plug.es")
    assert len(es_calls) == 6
    assert all(args == () for _, args, _ in es_calls)

# --- 2. AuthoringTransactionLifecycleEvent (Before, BeforeVeto, On, After) ---
tx_before = AuthoringTransactionLifecycleEvent.Before(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1"
)
tx_on = AuthoringTransactionLifecycleEvent.On(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1", outcome="COMMITTED"
)
tx_after = AuthoringTransactionLifecycleEvent.After(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1",
    succeeded=True, outcome="COMMITTED",
)
tx_veto = _make_proxy(AuthoringTransactionLifecycleEvent.BeforeVeto, 102)
tx_calls = []
def _tx_invoke(method_id, args, *, read_only=False, return_type=""):
    tx_calls.append((method_id, args, read_only))
    return ["EXECUTE", "Move", "plug.tx"][len(tx_calls) - 1]

with mock.patch.object(tx_veto, "_invoke", side_effect=_tx_invoke):
    assert read_authoring_tx(tx_before) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_veto) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_on) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_after) == ("EXECUTE", "Move", "plug.tx")
    assert len(tx_calls) == 3

# --- 3. ModelObjectLifecycleEvent (Before, BeforeVeto, On, After) ---
mo_before = ModelObjectLifecycleEvent.Before(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None
)
mo_on = ModelObjectLifecycleEvent.On(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None
)
mo_after = ModelObjectLifecycleEvent.After(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None,
    succeeded=True,
)
mo_veto = _make_proxy(ModelObjectLifecycleEvent.BeforeVeto, 103)
mo_calls = []
def _mo_invoke(method_id, args, *, read_only=False, return_type=""):
    mo_calls.append((method_id, args, read_only))
    return ["CREATE", "ART_MESH", "mesh-1"][len(mo_calls) - 1]

with mock.patch.object(mo_veto, "_invoke", side_effect=_mo_invoke):
    assert read_model_obj(mo_before) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_veto) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_on) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_after) == ("CREATE", "ART_MESH", "mesh-1")
    assert len(mo_calls) == 3

# --- 4. ModelObjectSnapshot (record + remote proxy) ---
snap_rec = ArtMeshSnapshot(id="m-1", name="Hair")
snap_proxy = _make_proxy(ModelObjectSnapshot, 104)
snap_calls = []
def _snap_invoke(method_id, args, *, read_only=False, return_type=""):
    snap_calls.append((method_id, args, read_only))
    return ["m-2", "Face"][len(snap_calls) - 1]

with mock.patch.object(snap_proxy, "_invoke", side_effect=_snap_invoke):
    assert read_snapshot(snap_rec) == ("m-1", "Hair")
    assert read_snapshot(snap_proxy) == ("m-2", "Face")
    assert len(snap_calls) == 2

# --- 5. Read-only contract on both records and proxies ---
for obj, attr in ((es_before, "kind"), (es_veto, "kind"), (snap_rec, "id"), (snap_proxy, "id")):
    try:
        setattr(obj, attr, "mutated")
    except (AttributeError, dataclasses.FrozenInstanceError):
        pass
    else:
        raise AssertionError(f"Expected read-only failure setting {attr} on {type(obj)}")

# --- 6. Parameterized/side-effect methods remain methods ---
assert callable(es_veto.cancel)
assert isinstance(ActionRegistry.Action.id, property)
assert isinstance(Canvas.width_pixels, property)
print("POLY_RUNTIME_OK")
""",
                encoding="utf-8",
            )
            env = dict(sys.modules["os"].environ, PYTHONPATH=str(pkg_out))
            proc = subprocess.run(
                [sys.executable, str(runtime_check)],
                capture_output=True,
                text=True,
                env=env,
                check=False,
            )
            self.assertEqual(
                proc.returncode,
                0,
                f"Polymorphic runtime check failed:\nstdout={proc.stdout}\nstderr={proc.stderr}",
            )
            self.assertIn("POLY_RUNTIME_OK", proc.stdout)

            # 2. Static type-checking under mypy --strict (fail-closed if mypy is absent)
            import shutil

            mypy_bin = shutil.which("mypy")
            if mypy_bin is None:
                self.fail(
                    "mypy is required for Python SDK stub type checking; "
                    'install with: python3 -m pip install "mypy==2.4.1"'
                )
            if mypy_bin:
                mypy_check = tmp_path / "poly_mypy_check.py"
                mypy_check.write_text(
                    """
from turboism.action import ActionRegistry
from turboism.cubism import ArtMeshSnapshot, ModelObjectSnapshot
from turboism.cubism.event import (
    AuthoringTransactionLifecycleEvent,
    EditSessionLifecycleEvent,
    ModelObjectLifecycleEvent,
)
from turboism.cubism.model import Canvas


def handle_edit(event: EditSessionLifecycleEvent) -> tuple[object, object, str]:
    return (event.kind, event.document, event.plugin_id)


def handle_tx(event: AuthoringTransactionLifecycleEvent) -> tuple[object, str, str]:
    return (event.kind, event.label, event.plugin_id)


def handle_model_obj(event: ModelObjectLifecycleEvent) -> tuple[object, object, object]:
    return (event.operation, event.kind, event.target)


def handle_snapshot(item: ModelObjectSnapshot) -> tuple[str, str]:
    return (item.id, item.name)


def handle_action(action: ActionRegistry.Action) -> tuple[str, str]:
    return (action.id, action.label)


def handle_canvas(canvas: Canvas) -> tuple[float, float]:
    return (canvas.width_pixels, canvas.height_pixels)


def verify_all(
    es_b: EditSessionLifecycleEvent.Before,
    es_v: EditSessionLifecycleEvent.BeforeVeto,
    es_o: EditSessionLifecycleEvent.On,
    es_a: EditSessionLifecycleEvent.After,
    tx_b: AuthoringTransactionLifecycleEvent.Before,
    tx_v: AuthoringTransactionLifecycleEvent.BeforeVeto,
    tx_o: AuthoringTransactionLifecycleEvent.On,
    tx_a: AuthoringTransactionLifecycleEvent.After,
    mo_b: ModelObjectLifecycleEvent.Before,
    mo_v: ModelObjectLifecycleEvent.BeforeVeto,
    mo_o: ModelObjectLifecycleEvent.On,
    mo_a: ModelObjectLifecycleEvent.After,
    snap_r: ArtMeshSnapshot,
    snap_p: ModelObjectSnapshot,
) -> None:
    handle_edit(es_b)
    handle_edit(es_v)
    handle_edit(es_o)
    handle_edit(es_a)
    handle_tx(tx_b)
    handle_tx(tx_v)
    handle_tx(tx_o)
    handle_tx(tx_a)
    handle_model_obj(mo_b)
    handle_model_obj(mo_v)
    handle_model_obj(mo_o)
    handle_model_obj(mo_a)
    handle_snapshot(snap_r)
    handle_snapshot(snap_p)
""",
                    encoding="utf-8",
                )
                mypy_env = dict(sys.modules["os"].environ, MYPYPATH=str(pkg_out))
                mypy_proc = subprocess.run(
                    [
                        mypy_bin,
                        "--strict",
                        "--follow-imports=silent",
                        "--cache-dir",
                        str(tmp_path / ".mypy_cache"),
                        str(mypy_check),
                    ],
                    capture_output=True,
                    text=True,
                    env=mypy_env,
                    check=False,
                )
                error_lines = [line for line in mypy_proc.stdout.splitlines() if ": error:" in line]
                consumer_errors = [line for line in error_lines if str(mypy_check) in line]
                event_stub_errors = [
                    line
                    for line in error_lines
                    if "turboism/cubism/event/__init__.pyi" in line or "ModelObjectSnapshot" in line
                ]
                self.assertEqual(
                    consumer_errors,
                    [],
                    "mypy --strict failed on polymorphic handlers:\n" + "\n".join(consumer_errors),
                )
                self.assertEqual(
                    event_stub_errors,
                    [],
                    "mypy --strict failed on lifecycle event / snapshot stubs:\n"
                    + "\n".join(event_stub_errors),
                )

    def test_overload_kwargs_binding_mixed_errors_disambiguation_and_bake_motion_sync_alignment(
        self,
    ) -> None:
        from sdk_api_compat_python import extract_python_package_surface

        event_bus = _make_class("dev/turboism/sdk/event/EventBus")
        action_outer = _make_class("dev/turboism/sdk/action/ActionRegistry")
        action_cls = _make_class("dev/turboism/sdk/action/ActionRegistry$Action")
        cmd_svc = _make_class("dev/turboism/sdk/cubism/command/EditorCommandService")
        anim_attr = _make_class("dev/turboism/sdk/cubism/model/AnimationAttribute")
        mesh_ed = _make_class("dev/turboism/sdk/cubism/mesh/MeshEditor")
        cubism_model = _make_class("dev/turboism/sdk/cubism/model/CubismModel")
        ms_settings = _make_class("dev/turboism/sdk/cubism/model/MotionSyncSettings")
        ms_bake_req = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeRequest",
            is_record=True,
            record_components=[("settingId", "Ljava/lang/String;")],
        )
        ms_user_req = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest",
            is_record=True,
            record_components=[("settingId", "Ljava/lang/String;")],
        )
        ms_bake_res = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult",
            is_record=True,
            record_components=[("ok", "Z")],
        )
        ctor_cls = _make_class("dev/turboism/sdk/event/OverloadedWidget")

        admitted = [
            event_bus,
            action_outer,
            action_cls,
            cmd_svc,
            anim_attr,
            mesh_ed,
            cubism_model,
            ms_settings,
            ms_bake_req,
            ms_user_req,
            ms_bake_res,
            ctor_cls,
        ]
        members_by_owner = {
            ctor_cls.name: [
                _make_member(
                    1,
                    ctor_cls.name,
                    "<init>",
                    "(Ljava/lang/String;)V",
                    is_constructor=True,
                    param_names=["label"],
                ),
                _make_member(
                    2,
                    ctor_cls.name,
                    "<init>",
                    "(Ljava/lang/String;I)V",
                    is_constructor=True,
                    param_names=["label", "width"],
                ),
            ],
            event_bus.name: [
                _make_member(
                    10,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "priority", "thread_affinity", "listener"],
                ),
                _make_member(
                    11,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "priority", "listener"],
                ),
                _make_member(
                    12,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;ILjava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "thread_affinity", "listener"],
                ),
                _make_member(
                    13,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "listener"],
                ),
                _make_member(
                    14,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=[
                        "provider_id",
                        "event_id",
                        "priority",
                        "thread_affinity",
                        "listener",
                    ],
                ),
                _make_member(
                    15,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "priority", "listener"],
                ),
                _make_member(
                    16,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "thread_affinity", "listener"],
                ),
                _make_member(
                    17,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "listener"],
                ),
            ],
            action_cls.name: [
                _make_member(
                    20,
                    action_cls.name,
                    "of",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ldev/turboism/sdk/action/ActionRegistry$Action;",
                    is_static=True,
                    param_names=["id", "label", "default_shortcut", "handler"],
                ),
                _make_member(
                    21,
                    action_cls.name,
                    "of",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ldev/turboism/sdk/action/ActionRegistry$Action;",
                    is_static=True,
                    param_names=["id", "label", "handler"],
                ),
            ],
            cmd_svc.name: [
                _make_member(
                    30,
                    cmd_svc.name,
                    "execute",
                    "(Ljava/lang/String;)Ljava/lang/Object;",
                    param_names=["command"],
                ),
                _make_member(
                    31,
                    cmd_svc.name,
                    "execute",
                    "(I)Ljava/lang/Object;",
                    param_names=["request"],
                ),
                _make_member(
                    32,
                    cmd_svc.name,
                    "execute",
                    "(D)Ljava/lang/Object;",
                    param_names=["request"],
                ),
            ],
            anim_attr.name: [
                _make_member(
                    40,
                    anim_attr.name,
                    "setKeyframe",
                    "(ID)V",
                    param_names=["frame", "value"],
                ),
                _make_member(
                    41,
                    anim_attr.name,
                    "setKeyframe",
                    "(IDLjava/lang/String;)V",
                    param_names=["frame", "value", "curve_type"],
                ),
                _make_member(
                    42,
                    anim_attr.name,
                    "setKeyframe",
                    "(IDD)V",
                    param_names=["frame", "x", "y"],
                ),
            ],
            mesh_ed.name: [
                _make_member(
                    50,
                    mesh_ed.name,
                    "select",
                    "(Ljava/lang/Object;)V",
                    param_names=["selection"],
                ),
                _make_member(
                    51,
                    mesh_ed.name,
                    "select",
                    "(Ljava/lang/Object;Ljava/lang/String;)V",
                    param_names=["selection", "mode"],
                ),
            ],
            cubism_model.name: [
                _make_member(
                    60,
                    cubism_model.name,
                    "bakeMotionSync",
                    "(Ldev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest;)Ldev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult;",
                    param_names=["request"],
                ),
            ],
        }

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            all_members = [m for ms in members_by_owner.values() for m in ms]
            gen.render_python_sdk_package(admitted, all_members, {}, pkg_out)

            # Verify CubismModel.bake_motion_sync stub & runtime alignment has zero divergences.
            surface = extract_python_package_surface(pkg_out / "turboism")
            self.assertEqual(surface.get("stub_divergences", []), [])
            model_pyi = (pkg_out / "turboism/cubism/model/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                "def bake_motion_sync(self, request: MotionSyncSettings.BakeRequest) -> MotionSyncSettings.BakeResult: ...",
                model_pyi,
            )
            self.assertNotIn("arg_0", model_pyi)

            saved_mods = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_mods):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                rt = importlib.import_module("turboism._runtime")
                ev_mod = importlib.import_module("turboism.event")
                act_mod = importlib.import_module("turboism.action")
                cmd_mod = importlib.import_module("turboism.cubism.command")
                mdl_mod = importlib.import_module("turboism.cubism.model")
                mesh_mod = importlib.import_module("turboism.cubism.mesh")

                recorded: list[tuple[str, str, Any, tuple[Any, ...]]] = []

                class _FakeConn:
                    def enqueue_release(self, _hid: int) -> None:
                        pass

                    def invoke_overload(
                        self,
                        *,
                        owner: str,
                        member: str,
                        handle_id: Any,
                        args: tuple[Any, ...],
                    ) -> Any:
                        recorded.append((owner, member, handle_id, args))
                        return 99 if member == "<init>" else ("ok", member, args)

                conn = _FakeConn()
                rt._THREAD_STATE.connection = conn
                try:
                    # 1. Overloaded constructor: positional, pure keyword, mixed
                    w1 = ev_mod.OverloadedWidget("alpha")
                    self.assertEqual(w1._handle_id, 99)
                    w2 = ev_mod.OverloadedWidget(width=200, label="beta")
                    self.assertEqual(w2._handle_id, 99)
                    w3 = ev_mod.OverloadedWidget("gamma", width=300)
                    self.assertEqual(w3._handle_id, 99)
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [("alpha",), ("beta", 200), ("gamma", 300)],
                    )

                    # 2. EventBus.subscribe: positional, pure keyword, mixed, and same-trailing-name disambiguation
                    bus = ev_mod.EventBus(1, conn)
                    bus.subscribe("Ev", "fn")
                    bus.subscribe(listener="fn", type="Ev")
                    bus.subscribe(type="Ev", priority="HIGH", listener="fn")
                    bus.subscribe(type="Ev", thread_affinity="EDT", listener="fn")
                    bus.subscribe(listener="fn", thread_affinity="EDT", priority="HIGH", type="Ev")
                    bus.subscribe("Ev", "HIGH", listener="fn")
                    self.assertEqual(
                        [r[3] for r in recorded[-6:]],
                        [
                            ("Ev", "fn"),
                            ("Ev", "fn"),
                            ("Ev", "HIGH", "fn"),
                            ("Ev", "EDT", "fn"),
                            ("Ev", "HIGH", "EDT", "fn"),
                            ("Ev", "HIGH", "fn"),
                        ],
                    )

                    # 3. EventBus.subscribe_custom: positional, pure keyword, mixed
                    bus.subscribe_custom("p", "e", "fn")
                    bus.subscribe_custom(listener="fn", event_id="e", provider_id="p")
                    bus.subscribe_custom("p", "e", thread_affinity="EDT", listener="fn")
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [
                            ("p", "e", "fn"),
                            ("p", "e", "fn"),
                            ("p", "e", "EDT", "fn"),
                        ],
                    )

                    # 4. ActionRegistry.Action.of (static method): positional, pure keyword, mixed
                    act_mod.ActionRegistry.Action.of("a.id", "Label", "cb")
                    act_mod.ActionRegistry.Action.of(handler="cb", label="Label", id="a.id")
                    act_mod.ActionRegistry.Action.of(
                        "a.id", "Label", handler="cb", default_shortcut="Ctrl+K"
                    )
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [
                            ("a.id", "Label", "cb"),
                            ("a.id", "Label", "cb"),
                            ("a.id", "Label", "Ctrl+K", "cb"),
                        ],
                    )

                    # 5. EditorCommandService.execute: same-arity shared 'request' param name
                    svc = cmd_mod.EditorCommandService(2, conn)
                    svc.execute("cmd-obj")
                    svc.execute(command="cmd-obj")
                    svc.execute(request=42)
                    svc.execute(request=3.14)
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [("cmd-obj",), ("cmd-obj",), (42,), (3.14,)],
                    )

                    # 6. AnimationAttribute.set_keyframe: same-arity different param names
                    attr = mdl_mod.AnimationAttribute(3, conn)
                    attr.set_keyframe(10, 0.5)
                    attr.set_keyframe(value=0.5, frame=10)
                    attr.set_keyframe(10, curve_type="LINEAR", value=0.5)
                    attr.set_keyframe(frame=10, y=2.0, x=1.0)
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [(10, 0.5), (10, 0.5), (10, 0.5, "LINEAR"), (10, 1.0, 2.0)],
                    )

                    # 7. MeshEditor.select: positional, pure keyword, mixed
                    editor = mesh_mod.MeshEditor(4, conn)
                    editor.select("verts")
                    editor.select(selection="verts")
                    editor.select("verts", mode="ADD")
                    editor.select(mode="ADD", selection="verts")
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [("verts",), ("verts",), ("verts", "ADD"), ("verts", "ADD")],
                    )

                    # 8. Fast path: pure positional call must NOT invoke _bind_overload_args
                    bind_calls: list[str] = []
                    real_bind = ev_mod._bind_overload_args

                    def _spy_bind(
                        symbol: str,
                        overloads: tuple[tuple[tuple[str, ...], int], ...],
                        args: tuple[Any, ...],
                        kwargs: dict[str, Any],
                    ) -> tuple[Any, ...]:
                        bind_calls.append(symbol)
                        return real_bind(symbol, overloads, args, kwargs)

                    ev_mod._bind_overload_args = _spy_bind
                    try:
                        bus.subscribe("Ev", "fn")
                        self.assertEqual(bind_calls, [])
                        bus.subscribe("Ev", listener="fn")
                        self.assertEqual(bind_calls, ["EventBus.subscribe"])
                    finally:
                        ev_mod._bind_overload_args = real_bind

                    # 9. Diagnostic TypeError cases
                    with self.assertRaisesRegex(TypeError, "unexpected keyword argument.*'bogus'"):
                        bus.subscribe(type="Ev", bogus=1)

                    with self.assertRaisesRegex(TypeError, "multiple values for argument.*'type'"):
                        bus.subscribe("Ev", type="Ev", listener="fn")

                    with self.assertRaisesRegex(
                        TypeError, "multiple values for argument.*'selection'"
                    ):
                        editor.select("verts", selection="verts")

                    with self.assertRaisesRegex(TypeError, "no matching overload"):
                        attr.set_keyframe(frame=10, value=0.5, x=1.0)

                    with self.assertRaisesRegex(TypeError, "no matching overload"):
                        bus.subscribe(type="Ev")

                    with self.assertRaisesRegex(TypeError, "ambiguous across overloads"):
                        rt._bind_overload_args(
                            "Demo.ambig",
                            ((("a", "b"), 2), (("b", "a"), 2)),
                            (),
                            {"a": 1, "b": 2},
                        )
                finally:
                    rt._THREAD_STATE.connection = None
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_mods)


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
        import json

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


if __name__ == "__main__":
    unittest.main()
