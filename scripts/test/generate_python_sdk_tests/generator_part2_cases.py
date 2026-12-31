"""Generated Python SDK test cases."""

from __future__ import annotations

import ast
import gc
import importlib
import importlib.util
import io
import tempfile
import types
from pathlib import Path

from generate_python_sdk_tests.common import (
    ACC_PUBLIC,
    ROOT,
    Attributes,
    ClassInfo,
    MethodInfo,
    RecordComponent,
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.generator_base import _GeneratePythonSdkBase


class GeneratePythonSdkPart2Test(_GeneratePythonSdkBase):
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
