"""SDK API compatibility test cases."""

from __future__ import annotations

import ast
import json
import tempfile
from pathlib import Path

from sdk_api_compatibility_tests.bridge_wire_core_cases import _BridgeWireContractBase
from sdk_api_compatibility_tests.common import (
    PYTHON_RUNTIME_REL,
    ROOT,
    check_python_compatibility,
    load_python_runtime_sources,
    parse_compat_policy,
    validate_bridge_wire_contract,
    validate_python_compat_policy,
)


class BridgeWireContractPolicyTest(_BridgeWireContractBase):
    def test_bridge_contract_fail_closed_java_map_of_and_send_frame(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'active.worker().sendFrame(Map.of("t", "CANCEL", "execId", id.value()));'
        self.assertIn(anchor, host_src)

        # 1. Reordered Map.of("execId", "x", "t", "SNEAK") must be detected as undeclared frame
        reordered_host = host_src.replace(
            anchor,
            anchor
            + '\n                    active.worker().sendFrame(Map.of("execId", "x", "t", "SNEAK"));',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=reordered_host,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. Map.of with nested call/commas and undeclared field must be caught
        nested_comma_host = host_src.replace(
            anchor,
            'active.worker().sendFrame(Map.of("execId", String.join(",", "a", "b"), "t", "CANCEL", "extra", "1"));',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=nested_comma_host,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH", {item.code for item in v})

        # 3. Unclassified dynamic sendFrame(...) / Map.of(...) must fail closed
        for injected in (
            'active.worker().sendFrame(Map.of("t", dynamicType));',
            "active.worker().sendFrame(buildSneakFrame());",
            "active.worker().sendFrame(unknownMapVar);",
        ):
            mutated_host = host_src.replace(anchor, anchor + "\n" + injected, 1)
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=mutated_host,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for: {injected}",
            )

    def test_bridge_contract_fail_closed_python_non_literal_sends(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'self.send_frame({"t": "BYE"})'
        self.assertTrue(any(anchor in src for src in runtime_src))

        for injected in (
            'sneak = {}\n                    sneak["t"] = "SNEAK"\n                    self.send_frame(sneak)',
            'sneak = {}\n                    sneak.update({"t": "SNEAK"})\n                    self.send_frame(sneak)',
            "sneak = {}\n                    sneak.update(dynamic_payload)\n                    self.send_frame(sneak)",
            "self.send_frame(build_sneak_frame())",
            'self.request(dynamic_op, {"x": 1})',
            'self.request("INV", build_inv_body())',
        ):
            mutated_py = self._replace_runtime_source(
                runtime_src, anchor, anchor + "\n                    " + injected, 1
            )
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=mutated_py,
                host_manager_source=host_src,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for Python injection: {injected}",
            )

    def test_bridge_contract_fail_closed_java_receiver_type_comparisons(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = 'if ("CB_DIAG".equals(type)) {'
        self.assertIn(anchor, host_src)

        # 1. Reversed type.equals("SNEAK") branch reading frame.get("zzz")
        reversed_eq = host_src.replace(
            anchor,
            'if (type.equals("SNEAK")) {\n            frame.get("zzz");\n            return;\n        }\n        '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=reversed_eq,
            gateway_source=gateway_src,
        )
        self.assertIn("BRIDGE_RUNTIME_FRAMES_MISMATCH", {item.code for item in v})

        # 2. switch (type) colon and arrow case labels
        for switch_snippet in (
            'switch (type) { case "SNEAK": frame.get("zzz"); return; default: break; }',
            'switch (type) { case "SNEAK" -> { frame.get("zzz"); return; } default -> {} }',
            "switch (type) { case DYNAMIC_TYPE: return; default: break; }",
            "if (type.equals(dynamicType)) { return; }",
            'if (type.startsWith("SNEAK")) { return; }',
        ):
            mutated_host = host_src.replace(anchor, switch_snippet + "\n        " + anchor, 1)
            v = validate_bridge_wire_contract(
                contract,
                runtime_source=runtime_src,
                host_manager_source=mutated_host,
                gateway_source=gateway_src,
            )
            self.assertIn(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                {item.code for item in v},
                f"Expected fail-closed violation for Java receiver snippet: {switch_snippet}",
            )

    def test_bridge_contract_fail_closed_java_exception_fields(self) -> None:
        contract, runtime_src, host_src, gateway_src = self._load_repo_bridge_inputs()
        anchor = "if (failure instanceof EditCancelledException cancelled) {"
        self.assertIn(anchor, gateway_src)

        # 1. Unbound instanceof introducing an undeclared exception class
        unbound_exc = gateway_src.replace(
            anchor,
            'if (failure instanceof SneakException) {\n                    fields.put("sneak_code", "x");\n                }\n                '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=unbound_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 2. Unbraced instanceof branch must fail closed
        unbraced_exc = gateway_src.replace(
            anchor,
            'if (failure instanceof SneakException sneak) fields.put("sneak_code", sneak.code());\n                '
            + anchor,
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=unbraced_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

        # 3. Trailing else branch in encodeExceptionFields must fail closed
        else_target = (
            "if (failure instanceof EditCancelledException cancelled) {\n"
            '                    fields.put("source", session.toWire(cancelled.source()));\n'
            "                }"
        )
        self.assertIn(else_target, gateway_src)
        else_exc = gateway_src.replace(
            else_target,
            else_target
            + ' else {\n                    fields.put("fallback", "x");\n                }',
            1,
        )
        v = validate_bridge_wire_contract(
            contract,
            runtime_source=runtime_src,
            host_manager_source=host_src,
            gateway_source=else_exc,
        )
        self.assertIn("BRIDGE_EXCEPTION_FIELDS_MISMATCH", {item.code for item in v})

    def test_python_transitive_base_class_and_narrowing_exceptions(self) -> None:
        baseline = {
            "format": "turboism.python-sdk-api-surface",
            "schemaVersion": 3,
            "modules": {
                "turboism._runtime": {
                    "exports": ["SdkObject"],
                    "classes": {
                        "SdkObject": {
                            "bases": [],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "close": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "None",
                                    }
                                ],
                                "__enter__": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "Any",
                                    }
                                ],
                            },
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
                "turboism.plugin": {
                    "exports": ["Registration"],
                    "classes": {
                        "Registration": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
            },
            "stub_divergences": [],
        }
        current = {
            "format": "turboism.python-sdk-api-surface",
            "schemaVersion": 3,
            "modules": {
                "turboism._runtime": {
                    "exports": ["ClosableSdkObject", "SdkObject"],
                    "classes": {
                        "SdkObject": {
                            "bases": [],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        },
                        "ClosableSdkObject": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "close": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "None",
                                    }
                                ],
                                "__enter__": [
                                    {
                                        "is_async": False,
                                        "kind": "method",
                                        "params": [],
                                        "return_annotation": "_TClosable",
                                    }
                                ],
                            },
                        },
                    },
                    "functions": {},
                    "constants": {},
                },
                "turboism.plugin": {
                    "exports": ["Registration"],
                    "classes": {
                        "Registration": {
                            "bases": ["ClosableSdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {},
                        }
                    },
                    "functions": {},
                    "constants": {},
                },
            },
            "stub_divergences": [],
        }

        # Without policy: transitive base ClosableSdkObject(SdkObject) passes, only removed methods fail.
        violations_no_policy = check_python_compatibility(baseline, current)
        self.assertEqual(
            sorted((v.code, v.symbol) for v in violations_no_policy),
            [
                ("PY_METHOD_REMOVED", "turboism._runtime.SdkObject.__enter__"),
                ("PY_METHOD_REMOVED", "turboism._runtime.SdkObject.close"),
            ],
        )

        # With audited python_narrowing_exceptions: check passes and policy validation passes.
        policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_narrowing_exceptions": [
                    {
                        "symbol": "turboism._runtime.SdkObject.close",
                        "rationale": "Moved to ClosableSdkObject.",
                    },
                    {
                        "symbol": "turboism._runtime.SdkObject.__enter__",
                        "rationale": "Moved to ClosableSdkObject.",
                    },
                ],
            }
        )
        self.assertEqual(
            check_python_compatibility(baseline, current, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, current), [])

        # Stale narrowing exception (method still exists on target class) is rejected.
        stale_violations = validate_python_compat_policy(policy, baseline)
        self.assertEqual(
            sorted((v.code, v.symbol) for v in stale_violations),
            [
                ("PY_COMPAT_POLICY_INVALID", "turboism._runtime.SdkObject.__enter__"),
                ("PY_COMPAT_POLICY_INVALID", "turboism._runtime.SdkObject.close"),
            ],
        )

    def test_python_param_narrowing_exceptions_and_validation(self) -> None:
        base_surface = {
            "schema_version": 1,
            "modules": {
                "turboism.demo": {
                    "exports": ["Exporter"],
                    "constants": {},
                    "functions": {},
                    "classes": {
                        "Exporter": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "write_png": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "output",
                                                "kind": "pos_or_kw",
                                                "annotation": "Any",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                                "strict_op": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "value",
                                                "kind": "pos_or_kw",
                                                "annotation": "int",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                            },
                        }
                    },
                }
            },
            "stub_divergences": [],
        }
        narrowed_surface = {
            "schema_version": 1,
            "modules": {
                "turboism.demo": {
                    "exports": ["Exporter"],
                    "constants": {},
                    "functions": {},
                    "classes": {
                        "Exporter": {
                            "bases": ["SdkObject"],
                            "is_dataclass": False,
                            "fields": {},
                            "methods": {
                                "write_png": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "output",
                                                "kind": "pos_or_kw",
                                                "annotation": "SdkWritableStream",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                                "strict_op": [
                                    {
                                        "kind": "method",
                                        "is_async": False,
                                        "params": [
                                            {
                                                "name": "value",
                                                "kind": "pos_or_kw",
                                                "annotation": "int",
                                                "has_default": False,
                                            }
                                        ],
                                        "return_annotation": "None",
                                    }
                                ],
                            },
                        }
                    },
                }
            },
            "stub_divergences": [],
        }

        # Without policy: Any -> SdkWritableStream fails.
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in check_python_compatibility(base_surface, narrowed_surface)
            ],
            [("PY_METHOD_SIGNATURE_CHANGED", "turboism.demo.Exporter.write_png")],
        )

        # With audited policy: Any -> SdkWritableStream passes and validates cleanly.
        policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_param_narrowing_exceptions": [
                    {
                        "symbol": "turboism.demo.Exporter.write_png",
                        "rationale": "Mapped OutputStream from Any to SdkWritableStream.",
                    },
                    {
                        "symbol": "turboism.demo.Exporter.strict_op",
                        "rationale": "Test non-Any narrowing rejection.",
                    },
                ],
            }
        )
        self.assertEqual(
            check_python_compatibility(base_surface, narrowed_surface, compat_policy=policy),
            [],
        )
        self.assertEqual(validate_python_compat_policy(policy, narrowed_surface), [])

        # Non-Any parameter change (int -> str) is STILL rejected even when listed.
        bad_surface = json.loads(json.dumps(narrowed_surface))
        bad_surface["modules"]["turboism.demo"]["classes"]["Exporter"]["methods"]["strict_op"][0][
            "params"
        ][0]["annotation"] = "str"
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in check_python_compatibility(base_surface, bad_surface, compat_policy=policy)
            ],
            [("PY_METHOD_SIGNATURE_CHANGED", "turboism.demo.Exporter.strict_op")],
        )

        # Stale entry referring to non-existent callable is rejected.
        stale_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_param_narrowing_exceptions": [
                    {
                        "symbol": "turboism.demo.Exporter.missing_method",
                        "rationale": "Stale entry.",
                    }
                ],
            }
        )
        self.assertEqual(
            [
                (v.code, v.symbol)
                for v in validate_python_compat_policy(stale_policy, narrowed_surface)
            ],
            [("PY_COMPAT_POLICY_INVALID", "turboism.demo.Exporter.missing_method")],
        )

    def test_python_runtime_submodule_loader_fails_closed_on_missing_or_unexpected_submodule(
        self,
    ) -> None:
        from sdk_api_compat_bridge import (
            PYTHON_RUNTIME_SUBMODULE_FILENAMES,
            resolve_python_runtime_files,
        )

        # Ensure the shared manifest matches _runtime.py's _SUBMODULES tuple exactly.
        runtime_path = ROOT / PYTHON_RUNTIME_REL
        runtime_tree = ast.parse(runtime_path.read_text(encoding="utf-8"))
        submodules_tuple: tuple[str, ...] | None = None
        for node in runtime_tree.body:
            if (
                isinstance(node, ast.AnnAssign)
                and isinstance(node.target, ast.Name)
                and node.target.id == "_SUBMODULES"
                and isinstance(node.value, ast.Tuple)
            ):
                submodules_tuple = tuple(
                    f"{elt.value}.py"
                    for elt in node.value.elts
                    if isinstance(elt, ast.Constant) and isinstance(elt.value, str)
                )
                break
        self.assertEqual(submodules_tuple, PYTHON_RUNTIME_SUBMODULE_FILENAMES)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            (tmp_dir / "_runtime.py").write_text('"""Runtime facade."""\n', encoding="utf-8")
            for name in PYTHON_RUNTIME_SUBMODULE_FILENAMES:
                if name != "_runtime_sandbox.py":
                    (tmp_dir / name).write_text('"""Submodule."""\n', encoding="utf-8")
            with self.assertRaises(FileNotFoundError) as ctx:
                load_python_runtime_sources(tmp_dir / "_runtime.py")
            self.assertIn("_runtime_sandbox.py", str(ctx.exception))

            (tmp_dir / "_runtime_sandbox.py").write_text('"""Sandbox."""\n', encoding="utf-8")
            loaded = resolve_python_runtime_files(tmp_dir / "_runtime.py")
            self.assertEqual(
                [p.name for p in loaded],
                ["_runtime.py", *PYTHON_RUNTIME_SUBMODULE_FILENAMES],
            )

            (tmp_dir / "_runtime_extra.py").write_text('"""Extra."""\n', encoding="utf-8")
            with self.assertRaises(ValueError) as extra_ctx:
                resolve_python_runtime_files(tmp_dir / "_runtime.py")
            self.assertIn("_runtime_extra.py", str(extra_ctx.exception))
