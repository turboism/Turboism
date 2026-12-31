"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import dataclasses
import importlib
import importlib.util
import sys
import tempfile
import types
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_ENUM,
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


class GeneratePythonSdkPart1Test(_GeneratePythonSdkBase):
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
