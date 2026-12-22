#!/usr/bin/env python3
"""Regression tests for scripts/generate_python_sdk.py."""
from __future__ import annotations

import ast
import dataclasses
import importlib.util
import sys
import tempfile
import types
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))

import generate_python_sdk as gen  # noqa: E402
from sdk_api_baseline_common import ACC_ENUM, ACC_PUBLIC, ACC_STATIC  # noqa: E402
from sdk_api_baseline_model import (  # noqa: E402
    Attributes,
    ClassInfo,
    FieldInfo,
    MethodInfo,
    RecordComponent,
)


def _make_class(
    name: str,
    *,
    access: int = ACC_PUBLIC,
    super_name: str = "java/lang/Object",
    is_record: bool = False,
    record_components: list[tuple[str, str]] | None = None,
    fields: list[FieldInfo] | None = None,
    methods: list[MethodInfo] | None = None,
) -> ClassInfo:
    comps = [
        RecordComponent(name=cname, descriptor=cdesc, attributes=Attributes(), declaration_index=idx)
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
        interfaces=[],
        attributes=Attributes(record_components=comps),
        fields=list(fields or []),
        methods=cls_methods,
        effective_access=access,
        package_name=pkg,
        is_record=is_record,
    )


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
    def test_sdk_type_hint_resolution_same_module_cross_module_nested_and_arrays(self) -> None:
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
            gen.python_type_hint(gen.parse_type("Ldev/turboism/sdk/cubism/model/Model;")[0], index, "cubism.model", imports),
        )
        self.assertEqual(
            "Model.Node",
            gen.python_type_hint(gen.parse_type("Ldev/turboism/sdk/cubism/model/Model$Node;")[0], index, "cubism.model", imports),
        )
        self.assertEqual({}, imports)

        # Cross-module reference uses private _sdk_* alias
        self.assertEqual(
            "_sdk_cubism_id.ParameterId",
            gen.python_type_hint(gen.parse_type("Ldev/turboism/sdk/cubism/id/ParameterId;")[0], index, "cubism.model", imports),
        )
        self.assertEqual(
            "_sdk_root.PluginContext",
            gen.python_type_hint(gen.parse_type("Ldev/turboism/sdk/PluginContext;")[0], index, "cubism.model", imports),
        )
        # Array of cross-module SDK type preserves element type
        self.assertEqual(
            "list[_sdk_cubism_id.ParameterId]",
            gen.python_type_hint(gen.parse_type("[Ldev/turboism/sdk/cubism/id/ParameterId;")[0], index, "cubism.model", imports),
        )
        # Unknown/unadmitted type still falls back to Any
        self.assertEqual(
            "Any",
            gen.python_type_hint(gen.parse_type("Ldev/turboism/sdk/Unadmitted;")[0], index, "cubism.model", imports),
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
            _make_member(0, svc.name, "<init>", "(Ljava/lang/String;)V", is_constructor=True, param_names=["name"]),
            _make_member(1, svc.name, "<init>", "(I)V", is_constructor=True, param_names=["capacity"]),
            # Overloaded instance method where int and long erase to identical Python param types
            # with differing return types -> deduplicated + unioned return, plus a distinct str overload
            _make_member(2, svc.name, "lookup", "(I)I", param_names=["index"]),
            _make_member(3, svc.name, "lookup", "(J)D", param_names=["index"]),
            _make_member(4, svc.name, "lookup", "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/HistorySnapshot;", param_names=["key"]),
            # Overloaded static method where all Java overloads collapse to 1 Python signature -> no @overload
            _make_member(5, svc.name, "of", "(I)Ldev/turboism/sdk/cubism/HistoryService;", is_static=True, param_names=["value"]),
            _make_member(6, svc.name, "of", "(J)Ldev/turboism/sdk/cubism/HistoryService;", is_static=True, param_names=["value"]),
            # Overloaded static method with 2 distinct signatures -> @overload above @staticmethod
            _make_member(7, svc.name, "parse", "(Ljava/lang/String;)Ldev/turboism/sdk/cubism/HistorySnapshot;", is_static=True, param_names=["raw"]),
            _make_member(8, svc.name, "parse", "(Ljava/lang/String;Z)Ldev/turboism/sdk/cubism/HistorySnapshot;", is_static=True, param_names=["raw", "strict"]),
        ]

        py_code, pyi_code = gen.render_module_files(
            "cubism",
            admitted,
            [],
            {},
            {svc.name: members},
            admitted,
        )
        ast.parse(py_code)
        ast.parse(pyi_code)

        self.assertIn("from typing import Any, Callable, ClassVar, Sequence, overload", pyi_code)
        # Runtime .py keeps *args dispatch
        self.assertIn("def __init__(self, *args: Any) -> None:", py_code)
        self.assertIn("def lookup(self, *args: Any) -> Any:", py_code)
        self.assertIn("def parse(*args: Any) -> Any:", py_code)

        # .pyi has no collapsed *args stubs
        self.assertNotIn("*args", pyi_code)
        # Constructor overloads
        self.assertIn("    @overload\n    def __init__(self, name: str) -> None: ...", pyi_code)
        self.assertIn("    @overload\n    def __init__(self, capacity: int) -> None: ...", pyi_code)
        # Deduplicated int/long -> unioned int | float
        self.assertIn("    @overload\n    def lookup(self, index: int) -> int | float: ...", pyi_code)
        self.assertIn("    @overload\n    def lookup(self, key: str) -> HistorySnapshot: ...", pyi_code)
        # Collapsed static method emits single non-overloaded @staticmethod
        self.assertIn("    @staticmethod\n    def of(value: int) -> HistoryService: ...", pyi_code)
        self.assertNotIn("    @overload\n    @staticmethod\n    def of(", pyi_code)
        # Multi-signature static method emits @overload above @staticmethod
        self.assertIn("    @overload\n    @staticmethod\n    def parse(raw: str) -> HistorySnapshot: ...", pyi_code)
        self.assertIn("    @overload\n    @staticmethod\n    def parse(raw: str, strict: bool) -> HistorySnapshot: ...", pyi_code)

    def test_five_colliding_records_and_secondary_collision_disambiguation(self) -> None:
        # Build synthetic versions of all 5 documented colliding records plus a secondary collision case
        # and an instance-method collision case (TexturePixels.uvToPixel).
        script_res = _make_class(
            "dev/turboism/sdk/script/ScriptRunResult",
            is_record=True,
            record_components=[("output", "Ljava/lang/String;"), ("failure", "Ljava/util/Optional;")],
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
            record_components=[("failure", "Ljava/lang/String;"), ("failureFactory", "Ljava/lang/String;")],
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
            _make_member(10, script_res.name, "failure", "(Ljava/lang/String;)Ldev/turboism/sdk/script/ScriptRunResult;", is_static=True, param_names=["code"]),
            _make_member(11, proj_res.name, "succeeded", "()Ldev/turboism/sdk/cubism/ProjectFileOperationResult;", is_static=True, param_names=[]),
            _make_member(12, settings_res.name, "succeeded", "(Ljava/lang/String;)Ldev/turboism/sdk/ui/settings/SettingsActionResult;", is_static=True, param_names=["msg"]),
            _make_member(13, bbox_icons.name, "normal", "(Ljava/lang/String;)Ldev/turboism/sdk/ui/BoundingBoxOverlayButton$IconVariants;", is_static=True, param_names=["path"]),
            _make_member(14, toolbar_icons.name, "normal", "(Ljava/lang/String;)Ldev/turboism/sdk/ui/toolbar/MainToolbarRegistry$IconVariants;", is_static=True, param_names=["path"]),
            # Record accessor (0-arg instance) should be skipped; 3-arg instance method should be renamed to uv_to_pixel_method
            _make_member(15, tex_pixels.name, "uvToPixel", "()[D", is_static=False, param_names=[]),
            _make_member(16, tex_pixels.name, "uvToPixel", "(DD[D)V", is_static=False, param_names=["u", "v", "out"]),
            # Secondary collision: failure_factory already exists as a field -> failure_factory_2 (overloaded to verify java_name preservation)
            _make_member(17, secondary.name, "failure", "(Ljava/lang/String;)Ldev/turboism/sdk/script/DoubleCollision;", is_static=True, param_names=["code"]),
            _make_member(18, secondary.name, "failure", "(Ljava/lang/String;Ljava/lang/String;)Ldev/turboism/sdk/script/DoubleCollision;", is_static=True, param_names=["code", "msg"]),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp)
            gen.render_python_sdk_package(admitted, members, out_dir)

            # Check all 5 colliding static factory renames + preserved method_id / java_name
            script_py = (out_dir / "turboism/script/__init__.py").read_text(encoding="utf-8")
            script_pyi = (out_dir / "turboism/script/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("    failure: Any = None", script_py)
            self.assertIn(
                '    def failure_factory(code) -> Any:\n'
                '        return _invoke_static(10, (code,), read_only=False, return_type="dev.turboism.sdk.script.ScriptRunResult")',
                script_py,
            )
            self.assertIn("    failure: Any | None = ...", script_pyi)
            self.assertIn("    def failure_factory(code: str) -> ScriptRunResult: ...", script_pyi)

            # Secondary collision avoids failure_factory and preserves original Java name "failure"
            self.assertIn(
                '    def failure_factory_2(*args: Any) -> Any:\n'
                '        return _invoke_overload("dev.turboism.sdk.script.DoubleCollision", "failure", None, args, read_only=False, return_type="dev.turboism.sdk.script.DoubleCollision")',
                script_py,
            )
            self.assertIn("    def failure_factory_2(code: str) -> DoubleCollision: ...", script_pyi)
            self.assertIn("    def failure_factory_2(code: str, msg: str) -> DoubleCollision: ...", script_pyi)

            cubism_py = (out_dir / "turboism/cubism/__init__.py").read_text(encoding="utf-8")
            cubism_pyi = (out_dir / "turboism/cubism/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                '    def succeeded_factory() -> Any:\n'
                '        return _invoke_static(11, (), read_only=False, return_type="dev.turboism.sdk.cubism.ProjectFileOperationResult")',
                cubism_py,
            )
            self.assertIn("    def succeeded_factory() -> ProjectFileOperationResult: ...", cubism_pyi)

            settings_pyi = (out_dir / "turboism/ui/settings/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("    def succeeded_factory(msg: str) -> SettingsActionResult: ...", settings_pyi)

            ui_pyi = (out_dir / "turboism/ui/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("        def normal_factory(path: str) -> BoundingBoxOverlayButton.IconVariants: ...", ui_pyi)

            toolbar_pyi = (out_dir / "turboism/ui/toolbar/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("        def normal_factory(path: str) -> MainToolbarRegistry.IconVariants: ...", toolbar_pyi)

            model_py = (out_dir / "turboism/cubism/model/__init__.py").read_text(encoding="utf-8")
            model_pyi = (out_dir / "turboism/cubism/model/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn("    uv_to_pixel: Any = None", model_py)
            self.assertIn(
                "    def uv_to_pixel_method(self, u, v, out) -> Any:\n"
                "        return self._invoke(16, (u, v, out), read_only=False)",
                model_py,
            )
            self.assertIn("    uv_to_pixel: Sequence[float | int] | Any = ...", model_pyi)
            self.assertIn("    def uv_to_pixel_method(self, u: float, v: float, out: Sequence[float | int] | Any) -> None: ...", model_pyi)

            # Verify runtime dataclass fields are intact when executing the generated .py module
            stub_runtime = types.ModuleType("turboism._runtime")
            stub_runtime.SdkEnum = type("SdkEnum", (), {})
            stub_runtime.SdkEnumValue = lambda t, n: (t, n)
            stub_runtime.SdkException = type("SdkException", (Exception,), {})
            stub_runtime.SdkObject = type("SdkObject", (), {})
            stub_runtime.SdkRecord = type("SdkRecord", (), {})
            stub_runtime._extract_handle = lambda h: h
            stub_runtime._invoke_overload = lambda *a, **_kw: a
            stub_runtime._invoke_static = lambda *a, **_kw: a
            stub_runtime.register_generated_class = lambda *a: None
            old_rt = sys.modules.get("turboism._runtime")
            sys.modules["turboism._runtime"] = stub_runtime
            try:
                spec = importlib.util.spec_from_file_location("test_gen_script_mod", out_dir / "turboism/script/__init__.py")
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
            gen.render_python_sdk_package(admitted, [], out_dir)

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


if __name__ == "__main__":
    unittest.main()
