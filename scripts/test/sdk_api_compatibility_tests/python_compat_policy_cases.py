"""SDK API compatibility test cases."""

from __future__ import annotations

import io
import json
import subprocess
import tempfile
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    BASE_PYTHON_MODULE,
    CompatPolicy,
    CompatPolicyError,
    PythonStubExceptionEntry,
    check_python_compatibility,
    compat_cli_main,
    extract_python_module_from_source,
    extract_python_package_surface,
    parse_compat_policy,
    serialize_python_surface,
    validate_python_compat_policy,
)
from sdk_api_compatibility_tests.python_compat_core_cases import _PythonSdkCompatibilityBase


class PythonSdkCompatibilityPolicyTest(_PythonSdkCompatibilityBase):
    def test_bounded_typevar_generalization_is_backward_compatible(self) -> None:
        old_src = (
            "from typing import Callable\n"
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[EventBus.TurboismEvent] | str, "
            "listener: Callable[[EventBus.TurboismEvent], None]) -> None: ...\n"
        )
        new_compatible_src = (
            "from typing import Callable, TypeVar\n"
            '_E = TypeVar("_E", bound="EventBus.TurboismEvent")\n'
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[_E] | str, "
            "listener: Callable[[_E], None]) -> None: ...\n"
        )
        new_incompatible_src = (
            "from typing import Callable, TypeVar\n"
            '_E = TypeVar("_E", bound="int")\n'
            "class EventBus:\n"
            "    class TurboismEvent:\n"
            "        pass\n"
            "    def subscribe(self, type: type[_E] | str, "
            "listener: Callable[[_E], None]) -> None: ...\n"
        )
        old_surface = extract_python_module_from_source("turboism.event", old_src)
        compat_surface = extract_python_module_from_source("turboism.event", new_compatible_src)
        incompat_surface = extract_python_module_from_source("turboism.event", new_incompatible_src)

        self.assertEqual(check_python_compatibility(old_surface, compat_surface), [])
        violations = check_python_compatibility(old_surface, incompat_surface)
        self.assertEqual(len(violations), 1)
        self.assertEqual(violations[0].code, "PY_METHOD_SIGNATURE_CHANGED")

    def test_public_module_discovery_includes_plugin_cli_and_excludes_private_modules(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            (pkg / "sub").mkdir(parents=True)
            (pkg / "__init__.py").write_text("API_VERSION = 1\n", encoding="utf-8")
            (pkg / "_runtime.py").write_text("PROTOCOL_VERSION = 2\n", encoding="utf-8")
            (pkg / "plugin_cli.py").write_text(
                """MANIFEST_FILE = "plugin.json"

class ValidationIssue:
    message: str

def main(argv: list[str] | None = None) -> int:
    return 0
""",
                encoding="utf-8",
            )
            (pkg / "_plugin_cli_data.py").write_text("INTERNAL_SECRET = 42\n", encoding="utf-8")
            (pkg / "_dispatch_table.py").write_text("TABLE = {}\n", encoding="utf-8")
            (pkg / "sub" / "__init__.py").write_text("", encoding="utf-8")
            (pkg / "sub" / "helper.py").write_text(
                "def assist() -> None:\n    pass\n", encoding="utf-8"
            )
            (pkg / "sub" / "_internal.py").write_text(
                "def hidden() -> None:\n    pass\n", encoding="utf-8"
            )

            base_surface = extract_python_package_surface(pkg)
            self.assertIn("turboism.plugin_cli", base_surface["modules"])
            self.assertIn("turboism.sub.helper", base_surface["modules"])
            self.assertIn("turboism._runtime", base_surface["modules"])
            self.assertNotIn("turboism._plugin_cli_data", base_surface["modules"])
            self.assertNotIn("turboism._dispatch_table", base_surface["modules"])
            self.assertNotIn("turboism.sub._internal", base_surface["modules"])

            # Emptying plugin_cli.py MUST trigger breaking removal violations.
            (pkg / "plugin_cli.py").write_text("", encoding="utf-8")
            emptied_surface = extract_python_package_surface(pkg)
            violations = check_python_compatibility(base_surface, emptied_surface)
            codes = {(v.code, v.symbol) for v in violations}
            self.assertIn(("PY_CONSTANT_REMOVED", "turboism.plugin_cli.MANIFEST_FILE"), codes)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.plugin_cli.ValidationIssue"), codes)
            self.assertIn(("PY_FUNCTION_REMOVED", "turboism.plugin_cli.main"), codes)

    def test_constant_and_enum_literal_value_changes_detected_with_v1_v2_compat(self) -> None:
        base_src = """from __future__ import annotations
from enum import Enum

MANIFEST_FILE: str = "plugin.json"
PROTOCOL_VERSION = 2
NEGATIVE_OFFSET = -1
MAX_FRAME_BYTES = 16 * 1024 * 1024
ZIP_TS = (1980, 1, 1)
FLAG_ENABLED = True
OPTIONAL_MARKER = None

class Color(Enum):
    RED = "red"
    GREEN = 2

class AppearanceBase(SdkEnum):
    NATIVE: Any
    LIGHT: Any

AppearanceBase.NATIVE = AppearanceBase("dev.turboism.sdk.AppearanceBase", "NATIVE")
AppearanceBase.LIGHT = AppearanceBase("dev.turboism.sdk.AppearanceBase", "LIGHT")

class Outer:
    class Mode(SdkEnum):
        FAST: Any
    Mode.FAST = Mode("dev.turboism.sdk.Outer$Mode", "FAST")

class _Nested__Outer__Hidden(SdkEnum):
    ONLY: Any

_Nested__Outer__Hidden.ONLY = _Nested__Outer__Hidden("dev.turboism.sdk.Outer$Hidden", "ONLY")
Outer.Hidden = _Nested__Outer__Hidden
"""
        mutated_src = """from __future__ import annotations
from enum import Enum

MANIFEST_FILE: str = "manifest.json"
PROTOCOL_VERSION = True
NEGATIVE_OFFSET = -2
MAX_FRAME_BYTES = 8 * 1024 * 1024
ZIP_TS = (1981, 1, 1)
FLAG_ENABLED = False
OPTIONAL_MARKER = "set"

class Color(Enum):
    RED = "crimson"
    GREEN = 3

class AppearanceBase(SdkEnum):
    NATIVE: Any
    LIGHT: Any

AppearanceBase.NATIVE = AppearanceBase("dev.turboism.sdk.AppearanceBase", "DEFAULT")
AppearanceBase.LIGHT = AppearanceBase("dev.turboism.sdk.AppearanceBase", "LIGHT")

class Outer:
    class Mode(SdkEnum):
        FAST: Any
    Mode.FAST = Mode("dev.turboism.sdk.Outer$Mode", "TURBO")

class _Nested__Outer__Hidden(SdkEnum):
    ONLY: Any

_Nested__Outer__Hidden.ONLY = _Nested__Outer__Hidden("dev.turboism.sdk.Outer$Hidden", "CHANGED")
Outer.Hidden = _Nested__Outer__Hidden
"""
        base = extract_python_module_from_source("turboism.demo", base_src)
        mutated = extract_python_module_from_source("turboism.demo", mutated_src)

        self.assertEqual(base["schemaVersion"], 3)
        self.assertEqual(
            base["modules"]["turboism.demo"]["constants"]["MAX_FRAME_BYTES"]["value"],
            16 * 1024 * 1024,
        )
        self.assertEqual(
            base["modules"]["turboism.demo"]["constants"]["ZIP_TS"]["value"],
            [1980, 1, 1],
        )
        self.assertEqual(
            base["modules"]["turboism.demo"]["classes"]["Outer.Hidden"]["fields"]["ONLY"]["value"],
            ["dev.turboism.sdk.Outer$Hidden", "ONLY"],
        )

        violations = check_python_compatibility(base, mutated)
        codes = {(v.code, v.symbol) for v in violations}
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MANIFEST_FILE"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.NEGATIVE_OFFSET"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MAX_FRAME_BYTES"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.ZIP_TS"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.FLAG_ENABLED"), codes)
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.OPTIONAL_MARKER"), codes)

        # Audited python_constant_exceptions must pin the exact value transition (from -> to
        # or from -> to_non_literal) so later un-audited changes (e.g. 100 -> 500) still fail.
        const_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 2,
                        "to": True,
                        "rationale": "Audited constant update 2 -> True.",
                    }
                ],
            }
        )
        self.assertEqual(validate_python_compat_policy(const_policy, mutated), [])
        policy_violations = check_python_compatibility(base, mutated, compat_policy=const_policy)
        policy_codes = {(v.code, v.symbol) for v in policy_violations}
        self.assertNotIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"), policy_codes
        )
        self.assertIn(("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.MANIFEST_FILE"), policy_codes)

        # Negative test: changing the constant to an un-audited value (e.g. 500) must NOT be
        # suppressed by the 2 -> True exception entry and must fail both compat and policy validation.
        further_mutated_src = mutated_src.replace(
            "PROTOCOL_VERSION = True", "PROTOCOL_VERSION = 500"
        )
        further_mutated = extract_python_module_from_source("turboism.demo", further_mutated_src)
        further_policy_violations = validate_python_compat_policy(const_policy, further_mutated)
        self.assertEqual(
            {(v.code, v.symbol) for v in further_policy_violations},
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.PROTOCOL_VERSION")},
        )
        further_compat_violations = check_python_compatibility(
            base, further_mutated, compat_policy=const_policy
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in further_compat_violations},
        )

        # Negative test: wrong baseline 'from' value must NOT suppress PY_CONSTANT_VALUE_CHANGED.
        wrong_from_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 99,
                        "to": True,
                        "rationale": "Wrong baseline value.",
                    }
                ],
            }
        )
        wrong_from_violations = check_python_compatibility(
            base, mutated, compat_policy=wrong_from_policy
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in wrong_from_violations},
        )

        # Non-literal transition (e.g. hardcoded 64 -> contract-driven non-literal) passes only when
        # current is non-literal and baseline matches 'from'; later change back to literal 500 fails.
        non_literal_src = mutated_src.replace(
            "PROTOCOL_VERSION = True", "_PROTO = 100\nPROTOCOL_VERSION: int = _PROTO"
        )
        non_literal_surface = extract_python_module_from_source("turboism.demo", non_literal_src)
        non_literal_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.PROTOCOL_VERSION",
                        "from": 2,
                        "to_non_literal": True,
                        "rationale": "Transition from hardcoded literal to contract-driven value.",
                    }
                ],
            }
        )
        self.assertEqual(validate_python_compat_policy(non_literal_policy, non_literal_surface), [])
        non_literal_violations = check_python_compatibility(
            base, non_literal_surface, compat_policy=non_literal_policy
        )
        self.assertNotIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {(v.code, v.symbol) for v in non_literal_violations},
        )
        # If constant later becomes literal 500, to_non_literal exception rejects it.
        self.assertEqual(
            {
                (v.code, v.symbol)
                for v in validate_python_compat_policy(non_literal_policy, further_mutated)
            },
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.PROTOCOL_VERSION")},
        )
        self.assertIn(
            ("PY_CONSTANT_VALUE_CHANGED", "turboism.demo.PROTOCOL_VERSION"),
            {
                (v.code, v.symbol)
                for v in check_python_compatibility(
                    base, further_mutated, compat_policy=non_literal_policy
                )
            },
        )

        # Schema validation rejects missing 'from', missing 'to'/'to_non_literal', both set, or no-op.
        for bad_entry in (
            {"symbol": "turboism.demo.PROTOCOL_VERSION", "to": 2, "rationale": "Missing from."},
            {"symbol": "turboism.demo.PROTOCOL_VERSION", "from": 1, "rationale": "Missing target."},
            {
                "symbol": "turboism.demo.PROTOCOL_VERSION",
                "from": 1,
                "to": 2,
                "to_non_literal": True,
                "rationale": "Both to and to_non_literal.",
            },
            {
                "symbol": "turboism.demo.PROTOCOL_VERSION",
                "from": 1,
                "to": 1,
                "rationale": "No-op transition.",
            },
        ):
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "closed_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_constant_exceptions": [bad_entry],
                    }
                )

        stale_const_policy = parse_compat_policy(
            {
                "schema_version": 1,
                "extensible_sealed_types": [],
                "closed_sealed_types": [],
                "cubism_narrowing_exceptions": [],
                "python_constant_exceptions": [
                    {
                        "symbol": "turboism.demo.DOES_NOT_EXIST",
                        "from": 1,
                        "to": 2,
                        "rationale": "Stale entry test.",
                    }
                ],
            }
        )
        stale_violations = validate_python_compat_policy(stale_const_policy, mutated)
        self.assertEqual(
            {(v.code, v.symbol) for v in stale_violations},
            {("PY_COMPAT_POLICY_INVALID", "turboism.demo.DOES_NOT_EXIST")},
        )
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Color.RED"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Color.GREEN"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.AppearanceBase.NATIVE"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Outer.Mode.FAST"), codes)
        self.assertIn(("PY_ENUM_VALUE_CHANGED", "turboism.demo.Outer.Hidden.ONLY"), codes)

        # Historical Schema v1 and v2 baselines must NOT emit false-positive value-changed violations.
        for legacy_ver in (1, 2):
            legacy_base = json.loads(serialize_python_surface(base))
            legacy_base["schemaVersion"] = legacy_ver
            for cinfo in legacy_base["modules"]["turboism.demo"]["constants"].values():
                cinfo.pop("value", None)
            for cls in legacy_base["modules"]["turboism.demo"]["classes"].values():
                for fld in cls["fields"].values():
                    fld.pop("value", None)
            legacy_violations = check_python_compatibility(legacy_base, mutated)
            self.assertEqual(legacy_violations, [], f"unexpected violations for v{legacy_ver}")

    def test_dataclass_modifier_tightening_detected_with_v1_v2_compat(self) -> None:
        base_src = """from dataclasses import dataclass

@dataclass
class Point:
    x: float
    y: float

@dataclass(order=True)
class OrderedPair:
    a: int
    b: int

@dataclass(frozen=True, kw_only=True, slots=True)
class StrictBox:
    value: int
"""
        tightened_src = """from dataclasses import dataclass

@dataclass(frozen=True, kw_only=True, slots=True)
class Point:
    x: float
    y: float

@dataclass(init=False, eq=False, order=False)
class OrderedPair:
    a: int
    b: int

@dataclass(frozen=False, kw_only=False, slots=False, order=True)
class StrictBox:
    value: int
"""
        base = extract_python_module_from_source("turboism.geom", base_src)
        tightened = extract_python_module_from_source("turboism.geom", tightened_src)

        violations = check_python_compatibility(base, tightened)
        mod_violations = [v for v in violations if v.code == "PY_DATACLASS_MODIFIER_CHANGED"]
        point_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.Point"]
        pair_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.OrderedPair"]
        box_msgs = [v.message for v in mod_violations if v.symbol == "turboism.geom.StrictBox"]

        self.assertEqual(len(point_msgs), 3)
        self.assertTrue(any("frozen" in m for m in point_msgs))
        self.assertTrue(any("kw_only" in m for m in point_msgs))
        self.assertTrue(any("slots" in m for m in point_msgs))

        self.assertEqual(len(pair_msgs), 3)
        self.assertTrue(any("init" in m for m in pair_msgs))
        self.assertTrue(any("eq" in m for m in pair_msgs))
        self.assertTrue(any("order" in m for m in pair_msgs))

        # Relaxing frozen/kw_only/slots or enabling order is backward-compatible.
        self.assertEqual(box_msgs, [])

        # Historical Schema v1 and v2 baselines must NOT emit false-positive modifier violations.
        for legacy_ver in (1, 2):
            legacy_base = json.loads(serialize_python_surface(base))
            legacy_base["schemaVersion"] = legacy_ver
            for cls in legacy_base["modules"]["turboism.geom"]["classes"].values():
                cls.pop("dataclass_options", None)
            self.assertEqual(check_python_compatibility(legacy_base, tightened), [])

    def test_stub_runtime_ast_consistency_and_compat_policy_exceptions(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)

            def _build_pkg(name: str, py_src: str, pyi_src: str) -> tuple[Path, dict]:
                pkg = tmp / name / "turboism"
                pkg.mkdir(parents=True)
                (pkg / "__init__.py").write_text(py_src, encoding="utf-8")
                (pkg / "__init__.pyi").write_text(pyi_src, encoding="utf-8")
                return pkg, extract_python_package_surface(pkg)

            # 1. Valid runtime/stub patterns: *args/**kwargs dispatch, Generic[_T] stub base,
            #    and unannotated static descriptors matching ClassVar in .pyi produce 0 divergences.
            clean_py = """from dataclasses import dataclass
from typing import Any

class Base:
    pass

class Handler(Base):
    def dispatch(self, *args: Any, **kwargs: Any) -> Any:
        return None
    def overloaded(self, *args: Any) -> Any:
        return None

@dataclass(frozen=True)
class Record:
    x: int
    y: int
    EMPTY = object()
"""
            clean_pyi = """from dataclasses import dataclass
from typing import ClassVar, Generic, TypeVar, overload

_T = TypeVar("_T")

class Base: ...

class Handler(Base, Generic[_T]):
    @overload
    def dispatch(self, a: int) -> str: ...
    @overload
    def dispatch(self, a: str, *, flag: bool = False) -> str: ...
    @overload
    def overloaded(self, a: int) -> str: ...
    @overload
    def overloaded(self, a: str) -> str: ...

@dataclass(frozen=True)
class Record:
    x: int
    y: int
    EMPTY: ClassVar[Record]
"""
            _, clean_surface = _build_pkg("clean", clean_py, clean_pyi)
            self.assertNotIn("stub_divergences", clean_surface)
            self.assertEqual(check_python_compatibility(clean_surface, clean_surface), [])

            # 2. Tampering with runtime .py while leaving .pyi unchanged MUST fail with PY_STUB_RUNTIME_DIVERGENCE.
            diverged_py = """from dataclasses import dataclass
from typing import Any

class Base:
    pass

class Model:
    def bake_motion_sync(self, request) -> Any:
        return None
    def extra_req(self, a, b) -> Any:
        return None

@dataclass
class Record:
    y: int
    x: int
"""
            diverged_pyi = """from dataclasses import dataclass
from typing import overload

class Base: ...

class Model(Base):
    @overload
    def bake_motion_sync(self, request: int) -> int: ...
    @overload
    def bake_motion_sync(self, arg_0: str) -> int: ...
    def extra_req(self, a: int) -> int: ...

@dataclass(frozen=True)
class Record:
    x: int
    y: int
"""
            div_pkg, diverged_surface = _build_pkg("diverged", diverged_py, diverged_pyi)
            violations = check_python_compatibility(diverged_surface, diverged_surface)
            div_pairs = [
                (v.code, v.symbol, v.message)
                for v in violations
                if v.code == "PY_STUB_RUNTIME_DIVERGENCE"
            ]
            div_syms = {sym for _c, sym, _m in div_pairs}
            self.assertIn("turboism.Model.bake_motion_sync", div_syms)
            self.assertIn("turboism.Model.extra_req", div_syms)
            self.assertIn("turboism.Model", div_syms)
            self.assertIn("turboism.Record", div_syms)
            record_msgs = [m for _c, sym, m in div_pairs if sym == "turboism.Record"]
            self.assertTrue(any("modifiers diverge" in m for m in record_msgs))
            self.assertTrue(any("field order diverges" in m for m in record_msgs))

            # 3. Audited exception in compat-policy.json suppresses ONLY the registered symbol,
            #    and stale entries are rejected by validate_python_compat_policy.
            policy = CompatPolicy(
                python_stub_exceptions=(
                    PythonStubExceptionEntry(
                        symbol="turboism.Model.bake_motion_sync",
                        rationale="Audited legacy overload retained in .pyi.",
                    ),
                )
            )
            filtered = check_python_compatibility(
                diverged_surface, diverged_surface, compat_policy=policy
            )
            filtered_syms = {v.symbol for v in filtered if v.code == "PY_STUB_RUNTIME_DIVERGENCE"}
            self.assertNotIn("turboism.Model.bake_motion_sync", filtered_syms)
            self.assertIn("turboism.Model.extra_req", filtered_syms)

            self.assertEqual(validate_python_compat_policy(policy, diverged_surface), [])
            stale_violations = validate_python_compat_policy(policy, clean_surface)
            self.assertEqual(len(stale_violations), 1)
            self.assertEqual(stale_violations[0].code, "PY_COMPAT_POLICY_INVALID")

            # 4. CLI check with --compat-policy enforces python_stub_exceptions end-to-end.
            single_div_py = (
                "class Model:\n    def bake_motion_sync(self, request):\n        return None\n"
            )
            single_div_pyi = (
                "from typing import overload\n"
                "class Model:\n"
                "    @overload\n"
                "    def bake_motion_sync(self, request: int) -> int: ...\n"
                "    @overload\n"
                "    def bake_motion_sync(self, arg_0: str) -> int: ...\n"
            )
            single_pkg, single_surface = _build_pkg("single_div", single_div_py, single_div_pyi)
            snap_file = tmp / "single-snap.json"
            snap_file.write_text(serialize_python_surface(single_surface), encoding="utf-8")
            policy_file = tmp / "compat-policy.json"
            policy_file.write_text(
                json.dumps(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [
                            {
                                "symbol": "turboism.Model.bake_motion_sync",
                                "rationale": "Audited legacy overload.",
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                rc_no_policy = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(single_pkg),
                        "--python-snapshot",
                        str(snap_file),
                    ]
                )
            self.assertEqual(rc_no_policy, 1)

            err_with_policy = io.StringIO()
            with redirect_stdout(io.StringIO()), redirect_stderr(err_with_policy):
                rc_with_policy = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(single_pkg),
                        "--python-snapshot",
                        str(snap_file),
                        "--compat-policy",
                        str(policy_file),
                    ]
                )
            self.assertEqual(rc_with_policy, 0, err_with_policy.getvalue())

            # 5. Malformed python_stub_exceptions in compat-policy.json is rejected.
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [{"symbol": "turboism.A.b", "rationale": ""}],
                    }
                )
            with self.assertRaises(CompatPolicyError):
                parse_compat_policy(
                    {
                        "schema_version": 1,
                        "extensible_sealed_types": [],
                        "cubism_narrowing_exceptions": [],
                        "python_stub_exceptions": [
                            {"symbol": "turboism.A.b", "rationale": "ok"},
                            {"symbol": "turboism.A.b", "rationale": "dup"},
                        ],
                    }
                )

    def test_plugin_cli_explicit_all_narrows_surface_and_allows_legacy_transition(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir(parents=True)
            (pkg / "__init__.py").write_text("API_VERSION = 1\n", encoding="utf-8")
            for empty_sub in (
                "_plugin_cli_manifest_fields.py",
                "_plugin_cli_manifest.py",
                "_plugin_cli_ast_scan.py",
                "_plugin_cli_ast_audit.py",
                "_plugin_cli_validate.py",
                "_plugin_cli_package.py",
                "_plugin_cli_scaffold.py",
            ):
                (pkg / empty_sub).write_text("", encoding="utf-8")
            (pkg / "_plugin_cli_contracts.py").write_text(
                """MANIFEST_FILE = "plugin.json"
MAX_PERMISSIONS = 100

class ValidationIssue:
    message: str
""",
                encoding="utf-8",
            )
            (pkg / "_plugin_cli_commands.py").write_text(
                """def helper_internal() -> None:
    pass

def main(argv: list[str] | None = None) -> int:
    return 0
""",
                encoding="utf-8",
            )
            # Legacy plugin_cli.py without __all__ leaks all _plugin_cli_*.py symbols.
            (pkg / "plugin_cli.py").write_text(
                '_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            legacy_surface = extract_python_package_surface(pkg)
            legacy_cli = legacy_surface["modules"]["turboism.plugin_cli"]
            self.assertIn("ValidationIssue", legacy_cli["classes"])
            self.assertIn("MANIFEST_FILE", legacy_cli["constants"])
            self.assertIn("helper_internal", legacy_cli["functions"])
            self.assertIn("main", legacy_cli["functions"])

            # Declaring plain-assignment __all__ = ("main",) narrows surface strictly to main.
            (pkg / "plugin_cli.py").write_text(
                '__all__ = ("main",)\n_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            narrowed_surface = extract_python_package_surface(pkg)
            narrowed_cli = narrowed_surface["modules"]["turboism.plugin_cli"]
            self.assertEqual(narrowed_cli["exports"], ["main"])
            self.assertEqual(list(narrowed_cli["functions"].keys()), ["main"])
            self.assertEqual(narrowed_cli["classes"], {})
            self.assertEqual(narrowed_cli["constants"], {})

            # One-time narrowing from legacy leaked baseline to {"main"} is permitted.
            self.assertEqual(check_python_compatibility(legacy_surface, narrowed_surface), [])

            # Breaking main()'s signature during narrowing MUST still be rejected.
            (pkg / "_plugin_cli_commands.py").write_text(
                """def helper_internal() -> None:
    pass

def main(argv: list[str]) -> int:
    return 0
""",
                encoding="utf-8",
            )
            broken_main_surface = extract_python_package_surface(pkg)
            broken_violations = check_python_compatibility(legacy_surface, broken_main_surface)
            self.assertIn(
                ("PY_FUNCTION_SIGNATURE_CHANGED", "turboism.plugin_cli.main"),
                {(v.code, v.symbol) for v in broken_violations},
            )

            # Future non-legacy public additions to plugin_cli.py MUST NOT be silently removable.
            (pkg / "_plugin_cli_commands.py").write_text(
                """def main(argv: list[str] | None = None) -> int:
    return 0

def extra_public() -> int:
    return 1
""",
                encoding="utf-8",
            )
            (pkg / "plugin_cli.py").write_text(
                '__all__ = ("main", "extra_public")\n_SUBMODULES = ("_plugin_cli_contracts", "_plugin_cli_commands")\n',
                encoding="utf-8",
            )
            expanded_surface = extract_python_package_surface(pkg)
            regressed_violations = check_python_compatibility(expanded_surface, narrowed_surface)
            self.assertIn(
                ("PY_FUNCTION_REMOVED", "turboism.plugin_cli.extra_public"),
                {(v.code, v.symbol) for v in regressed_violations},
            )

    def test_synthetic_param_name_upgrade_allowed_but_semantic_renames_rejected(
        self,
    ) -> None:
        synthetic_base = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, arg_0: str, arg_1: int) -> str: ...
""",
        )
        semantic_upgraded = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, model_id: str, max_depth: int) -> str: ...
""",
        )
        # One-way migration from synthetic arg_N -> semantic name is allowed.
        self.assertEqual(check_python_compatibility(synthetic_base, semantic_upgraded), [])

        # Semantic -> different semantic rename MUST be rejected.
        semantic_renamed = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, target_id: str, max_depth: int) -> str: ...
""",
        )
        v_sem = check_python_compatibility(semantic_upgraded, semantic_renamed)
        self.assertEqual(len(v_sem), 1)
        self.assertEqual(v_sem[0].code, "PY_METHOD_SIGNATURE_CHANGED")
        self.assertIn("model_id", v_sem[0].message)
        self.assertIn("target_id", v_sem[0].message)

        # Semantic -> synthetic arg_N revert MUST be rejected.
        v_revert = check_python_compatibility(semantic_upgraded, synthetic_base)
        self.assertEqual(len(v_revert), 1)
        self.assertEqual(v_revert[0].code, "PY_METHOD_SIGNATURE_CHANGED")

        # Synthetic arg_0 -> different synthetic arg_1 MUST be rejected.
        synthetic_shifted = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, arg_1: str, arg_2: int) -> str: ...
""",
        )
        v_shift = check_python_compatibility(synthetic_base, synthetic_shifted)
        self.assertEqual(len(v_shift), 1)
        self.assertEqual(v_shift[0].code, "PY_METHOD_SIGNATURE_CHANGED")

        # Synthetic -> semantic with incompatible type change MUST still be rejected.
        bad_type_upgrade = extract_python_module_from_source(
            "turboism.demo",
            """class Service:
    def find(self, model_id: int, max_depth: int) -> str: ...
""",
        )
        v_type = check_python_compatibility(synthetic_base, bad_type_upgrade)
        self.assertEqual(len(v_type), 1)
        self.assertEqual(v_type[0].code, "PY_METHOD_SIGNATURE_CHANGED")

    def test_multi_tag_python_baseline_backtracking_and_zero_sha_handling(self) -> None:
        def _git(cwd: Path, *args: str) -> str:
            res = subprocess.run(
                ["git", *args],
                cwd=cwd,
                check=True,
                capture_output=True,
                text=True,
            )
            return res.stdout.strip()

        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            repo = tmp / "repo"
            repo.mkdir()
            _git(repo, "init")
            _git(repo, "config", "user.email", "test@turboism.dev")
            _git(repo, "config", "user.name", "Test")

            runtime_file = repo / "scripts/python_sdk_template/_runtime.py"
            runtime_file.parent.mkdir(parents=True, exist_ok=True)
            runtime_file.write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            # Commit 1: stable v0.70.16 (no python-current.json)
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v0.70.16")
            _git(repo, "tag", "v0.70.16")

            # Build a generated package with 2 modules (turboism + turboism._runtime)
            pkg = tmp / "generated" / "turboism"
            pkg.mkdir(parents=True)
            (pkg / "__init__.py").write_text(
                "class GeneratedWidget:\n    def render(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class GeneratedWidget:\n    def render(self) -> str: ...\n",
                encoding="utf-8",
            )
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")
            full_surface = extract_python_package_surface(pkg)

            # Commit 2: v0.70.17-beta.1 HAS full python-current.json
            py_snap = repo / "sdk/api-contracts/python-current.json"
            py_snap.parent.mkdir(parents=True, exist_ok=True)
            py_snap.write_text(serialize_python_surface(full_surface), encoding="utf-8")
            _git(repo, "add", ".")
            _git(repo, "commit", "-m", "v0.70.17-beta.1")
            _git(repo, "tag", "v0.70.17-beta.1")

            # Commit 3: v0.70.18-beta.1 removes python-current.json (simulating tag without snapshot)
            py_snap.unlink()
            _git(repo, "add", "-A")
            _git(repo, "commit", "-m", "v0.70.18-beta.1")
            _git(repo, "tag", "v0.70.18-beta.1")

            # Passing check with all-zero base-ref: must backtrack to v0.70.17-beta.1 full snapshot and log module/class counts
            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--python-sdk-dir",
                        str(pkg),
                        "--base-ref",
                        "0" * 40,
                    ]
                )
            self.assertEqual(rc, 0, err.getvalue())
            stdout_text = out.getvalue()
            self.assertIn("v0.70.16", stdout_text)
            self.assertIn("v0.70.17-beta.1 (sdk/api-contracts/python-current.json)", stdout_text)
            self.assertIn("[2 modules, 3 classes]", stdout_text)

            # Breaking change in generated module (outside _runtime.py) MUST be caught via backtracked v0.70.17-beta.1
            (pkg / "__init__.py").write_text("class GeneratedWidget:\n    pass\n", encoding="utf-8")
            (pkg / "__init__.pyi").write_text(
                "class GeneratedWidget:\n    pass\n", encoding="utf-8"
            )
            out_fail = io.StringIO()
            err_fail = io.StringIO()
            with redirect_stdout(out_fail), redirect_stderr(err_fail):
                rc_fail = compat_cli_main(
                    [
                        "check",
                        "--repo-root",
                        str(repo),
                        "--python-sdk-dir",
                        str(pkg),
                        "--base-ref",
                        "0" * 40,
                    ]
                )
            self.assertEqual(rc_fail, 1)
            self.assertIn("PY_METHOD_REMOVED", err_fail.getvalue())
            self.assertIn("turboism.GeneratedWidget.render", err_fail.getvalue())
