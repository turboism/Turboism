"""SDK API compatibility test cases."""

from __future__ import annotations

import io
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from sdk_api_compatibility_tests.common import (
    BASE_PYTHON_MODULE,
    ROOT,
    check_python_compatibility,
    compat_cli_main,
    extract_python_module_from_source,
    extract_python_package_surface,
    sdk_api_compat_python,
    serialize_python_surface,
)


class _PythonSdkCompatibilityBase(unittest.TestCase):
    """Verify Python SDK AST surface extraction and compatibility rules."""

    def setUp(self) -> None:
        self.baseline = extract_python_module_from_source("turboism._runtime", BASE_PYTHON_MODULE)

    def _check(self, updated_source: str):
        current = extract_python_module_from_source("turboism._runtime", updated_source)
        return check_python_compatibility(self.baseline, current)


class PythonSdkCompatibilityCoreTest(_PythonSdkCompatibilityBase):
    def test_additive_and_deprecated_shim_changes_pass(self) -> None:
        updated = """from __future__ import annotations
import warnings
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: int = 2
EXTRA_CONSTANT: str = "ok"

def active_context(
    timeout: float | int = 5.0,
    retry: int = 0,
    *,
    strict: bool = False,
    trace: bool = False,
) -> dict[str, Any]:
    warnings.warn("use active_context_v2", DeprecationWarning, stacklevel=2)
    return {}

def register_handler(name: str, callback: Any = None, *args: Any, **kwargs: Any) -> bool:
    return True

def brand_new_helper(x: int) -> int:
    return x

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None, *, dry_run: bool = False) -> str:
        return ""

    @staticmethod
    def from_id(item_id: str) -> SdkObject:
        return SdkObject()

    @property
    def handle_id(self) -> int:
        return 0

    def extra_method(self) -> None:
        pass

@dataclass(frozen=True)
class Point:
    x: int = 0
    y: int = 0
    z: int = 0
"""
        self.assertEqual(self._check(updated), [])

    def test_removed_function_class_method_field_and_constant_fail(self) -> None:
        updated = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

def register_handler(name: str, callback: Any, *args: Any, **kwargs: Any) -> bool:
    return True

@dataclass(frozen=True)
class Point:
    x: int = 0
"""
        violations = self._check(updated)
        codes = {v.code for v in violations}
        self.assertIn("PY_CONSTANT_REMOVED", codes)
        self.assertIn("PY_FUNCTION_REMOVED", codes)
        self.assertIn("PY_CLASS_REMOVED", codes)
        self.assertIn("PY_FIELD_REMOVED", codes)

    def test_incompatible_python_signature_changes_fail(self) -> None:
        updated = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: str = "2"

async def active_context(timeout: float, *, strict: bool = False, extra_required: int) -> Any:
    return None

def register_handler(renamed: str, callback: Any) -> int:
    return 1

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None) -> int:
        return 0

    @classmethod
    def from_id(cls, item_id: str) -> SdkObject:
        return SdkObject()

    def handle_id(self) -> int:
        return 0

@dataclass(frozen=True)
class Point:
    x: str = ""
    y: int = 0
"""
        violations = self._check(updated)
        codes = {v.code for v in violations}
        self.assertIn("PY_CONSTANT_TYPE_CHANGED", codes)
        self.assertIn("PY_FUNCTION_SIGNATURE_CHANGED", codes)
        self.assertIn("PY_METHOD_SIGNATURE_CHANGED", codes)
        self.assertIn("PY_FIELD_TYPE_CHANGED", codes)

    def test_package_extraction_and_cli_integration(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(
                "from turboism._runtime import active_context\nclass Alpha:\n    def ping(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "from turboism._runtime import active_context as active_context\nclass Alpha:\n    def ping(self) -> str: ...\n",
                encoding="utf-8",
            )
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            baseline_json = tmp / "python-baseline.json"
            baseline_surface = extract_python_package_surface(pkg)
            baseline_json.write_text(serialize_python_surface(baseline_surface), encoding="utf-8")

            # Passing CLI invocation
            out = io.StringIO()
            err = io.StringIO()
            with redirect_stdout(out), redirect_stderr(err):
                rc = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(pkg),
                        "--python-snapshot",
                        str(baseline_json),
                    ]
                )
            self.assertEqual(rc, 0, err.getvalue())
            self.assertIn("passed", out.getvalue())

            # Breaking change: remove Alpha.ping -> CLI must exit non-zero with clear diagnostics
            (pkg / "__init__.py").write_text(
                "from turboism._runtime import active_context\nclass Alpha:\n    pass\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "from turboism._runtime import active_context as active_context\nclass Alpha:\n    pass\n",
                encoding="utf-8",
            )
            out2 = io.StringIO()
            err2 = io.StringIO()
            with redirect_stdout(out2), redirect_stderr(err2):
                rc2 = compat_cli_main(
                    [
                        "check",
                        "--no-git",
                        "--python-sdk-dir",
                        str(pkg),
                        "--python-snapshot",
                        str(baseline_json),
                    ]
                )
            self.assertEqual(rc2, 1)
            self.assertIn("PY_METHOD_REMOVED", err2.getvalue())
            self.assertIn("turboism.Alpha.ping", err2.getvalue())
            self.assertIn("DeprecationWarning", err2.getvalue())

    def test_generic_subtyping_for_generator_returns_and_callbacks(self) -> None:
        base_future = """from __future__ import annotations
from collections.abc import Callable, Iterator
from typing import Any

class SdkFuture:
    def add_done_callback(self, fn: Callable[[SdkFuture], Any]) -> None:
        pass

    def __await__(self) -> Iterator[Any]:
        return iter(())
"""
        generic_future = """from __future__ import annotations
from collections.abc import Callable, Generator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[_T]], Any]) -> None:
        pass

    def __await__(self) -> Generator[Any, None, _T]:
        yield None
        raise StopIteration
"""
        incompatible_future = """from __future__ import annotations
from collections.abc import Callable, Generator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[int]], Any]) -> None:
        pass

    def __await__(self) -> Generator[str, None, None]:
        yield ""
"""
        base_surface = extract_python_module_from_source("turboism._runtime", base_future)
        generic_surface = extract_python_module_from_source("turboism._runtime", generic_future)
        self.assertEqual(check_python_compatibility(base_surface, generic_surface), [])

        typed_base = extract_python_module_from_source(
            "turboism._runtime",
            """from __future__ import annotations
from collections.abc import Callable, Iterator
from typing import Any, Generic, TypeVar

_T = TypeVar("_T")

class SdkFuture(Generic[_T]):
    def add_done_callback(self, fn: Callable[[SdkFuture[_T]], Any]) -> None:
        pass

    def __await__(self) -> Iterator[int]:
        return iter(())
""",
        )
        bad_surface = extract_python_module_from_source("turboism._runtime", incompatible_future)
        violations = check_python_compatibility(typed_base, bad_surface)
        self.assertEqual(len(violations), 2)
        self.assertTrue(all(v.code == "PY_METHOD_SIGNATURE_CHANGED" for v in violations))

    def test_backup_open_stream_return_change_is_strictly_rejected_without_allowlist(self) -> None:
        self.assertFalse(hasattr(sdk_api_compat_python, "_ALLOWED_RETURN_TYPE_MIGRATIONS"))
        base_backup = extract_python_module_from_source(
            "turboism.cubism.backup",
            """from __future__ import annotations

class BackupArtifactHandle:
    def open_stream(self) -> bytes | bytearray | memoryview: ...
    def raw_bytes(self) -> bytes | bytearray | memoryview: ...
""",
        )
        changed_backup = extract_python_module_from_source(
            "turboism.cubism.backup",
            """from __future__ import annotations

class BackupArtifactHandle:
    def open_stream(self) -> SdkInputStream: ...
    def raw_bytes(self) -> bytes | bytearray | memoryview: ...
""",
        )
        violations = check_python_compatibility(base_backup, changed_backup)
        self.assertEqual(len(violations), 1)
        self.assertEqual(violations[0].code, "PY_METHOD_SIGNATURE_CHANGED")
        self.assertEqual(
            violations[0].symbol, "turboism.cubism.backup.BackupArtifactHandle.open_stream"
        )

        # Committed python-current.json already exposes SdkInputStream on BackupArtifactHandle.open_stream.
        snapshot_path = ROOT / "sdk" / "api-contracts" / "python-current.json"
        if snapshot_path.is_file():
            data = json.loads(snapshot_path.read_text(encoding="utf-8"))
            methods = (
                data["modules"]
                .get("turboism.cubism.backup", {})
                .get("classes", {})
                .get("BackupArtifactHandle", {})
                .get("methods", {})
            )
            if "open_stream" in methods:
                self.assertEqual(methods["open_stream"][0]["return_annotation"], "SdkInputStream")

    def test_stale_pyi_stub_cannot_mask_removed_runtime_symbols(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            py_base = """from __future__ import annotations
from turboism._runtime import active_context

SDK_VERSION: int = 1

def helper(x: int) -> int:
    return x

class Alpha:
    value: int = 0
    def ping(self) -> str:
        return "ok"

class _Nested__Alpha__Inner(Alpha):
    def inner_ping(self) -> str:
        return "inner"

Alpha.Inner = _Nested__Alpha__Inner
del _Nested__Alpha__Inner

class Beta:
    pass
"""
            pyi_base = """from __future__ import annotations
from turboism._runtime import active_context as active_context

SDK_VERSION: int

def helper(x: int) -> int: ...

class Alpha:
    value: int = ...
    class Inner(Alpha):
        def inner_ping(self) -> str: ...
    def ping(self) -> str: ...

class Beta:
    pass
"""
            (pkg / "__init__.py").write_text(py_base, encoding="utf-8")
            (pkg / "__init__.pyi").write_text(pyi_base, encoding="utf-8")
            (pkg / "_runtime.py").write_text(BASE_PYTHON_MODULE, encoding="utf-8")

            baseline = extract_python_package_surface(pkg)
            self.assertIn("Alpha.Inner", baseline["modules"]["turboism"]["classes"])

            # Drop symbols from __init__.py ONLY while leaving __init__.pyi completely unchanged (stale).
            (pkg / "__init__.py").write_text(
                """from __future__ import annotations

class Alpha:
    pass
""",
                encoding="utf-8",
            )
            current = extract_python_package_surface(pkg)
            violations = check_python_compatibility(baseline, current)
            by_code = {(v.code, v.symbol) for v in violations}
            self.assertIn(("PY_EXPORT_REMOVED", "turboism.active_context"), by_code)
            self.assertIn(("PY_CONSTANT_REMOVED", "turboism.SDK_VERSION"), by_code)
            self.assertIn(("PY_FUNCTION_REMOVED", "turboism.helper"), by_code)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.Beta"), by_code)
            self.assertIn(("PY_CLASS_REMOVED", "turboism.Alpha.Inner"), by_code)
            self.assertIn(("PY_METHOD_REMOVED", "turboism.Alpha.ping"), by_code)
            self.assertIn(("PY_FIELD_REMOVED", "turboism.Alpha.value"), by_code)

    def test_dataclass_field_order_defaults_and_required_fields(self) -> None:
        base_src = """from __future__ import annotations
from dataclasses import dataclass
from typing import ClassVar

@dataclass(frozen=True)
class Vec2:
    x: int
    y: int = 0

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        baseline = extract_python_module_from_source("turboism.geom", base_src)

        # Compatible: append optional dataclass field, add ClassVar, reorder non-dataclass/enum fields.
        compatible_src = """from __future__ import annotations
from dataclasses import dataclass
from typing import ClassVar

@dataclass(frozen=True)
class Vec2:
    VERSION: ClassVar[int]
    x: int
    y: int = 0
    z: int = 0

class PlainConfig:
    second: int = 2
    first: int = 1
    third: int

class Color:
    GREEN = "green"
    RED = "red"
    BLUE = "blue"
"""
        compatible_current = extract_python_module_from_source("turboism.geom", compatible_src)
        self.assertEqual(check_python_compatibility(baseline, compatible_current), [])

        # Breaking 1: reorder positional dataclass fields.
        reordered_src = """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True)
class Vec2:
    y: int = 0
    x: int = 0

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        reordered_violations = check_python_compatibility(
            baseline,
            extract_python_module_from_source("turboism.geom", reordered_src),
        )
        reordered_codes = {(v.code, v.symbol) for v in reordered_violations}
        self.assertIn(("PY_DATACLASS_FIELD_REORDERED", "turboism.geom.Vec2.x"), reordered_codes)
        self.assertIn(("PY_DATACLASS_FIELD_REORDERED", "turboism.geom.Vec2.y"), reordered_codes)
        self.assertTrue(all(v.remediation for v in reordered_violations))

        # Breaking 2: drop default value and add new required field without default.
        defaults_broken_src = """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True)
class Vec2:
    x: int
    y: int
    z: int

class PlainConfig:
    first: int = 1
    second: int = 2

class Color:
    RED = "red"
    GREEN = "green"
"""
        default_violations = check_python_compatibility(
            baseline,
            extract_python_module_from_source("turboism.geom", defaults_broken_src),
        )
        default_codes = {(v.code, v.symbol) for v in default_violations}
        self.assertIn(
            ("PY_DATACLASS_FIELD_DEFAULT_REMOVED", "turboism.geom.Vec2.y"),
            default_codes,
        )
        self.assertIn(("PY_DATACLASS_REQUIRED_FIELD_ADDED", "turboism.geom.Vec2.z"), default_codes)
        self.assertTrue(all(v.remediation for v in default_violations))

    def test_non_dataclass_to_dataclass_init_synthesis_scope(self) -> None:
        base_zero_arg = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations

class Req:
    def __init__(self) -> None: ...
""",
        )

        # Compatible: plain @dataclass with all-defaulted fields + field(init=False) excluded from __init__.
        compat_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass, field

@dataclass(frozen=True)
class Req:
    mode: str = "a"
    derived: int = field(init=False, default=0)
""",
        )
        self.assertEqual(check_python_compatibility(base_zero_arg, compat_dc), [])

        # Breaking: @dataclass(init=False) does not synthesize __init__.
        init_false_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True, init=False)
class Req:
    mode: str = "a"
""",
        )
        init_false_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_zero_arg, init_false_dc)
        }
        self.assertIn(("PY_METHOD_REMOVED", "turboism.cmd.Req.__init__"), init_false_codes)

        # Breaking: InitVar skips synthesis (fail-closed).
        initvar_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import InitVar, dataclass

@dataclass(frozen=True)
class Req:
    token: InitVar[str]
""",
        )
        initvar_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_zero_arg, initvar_dc)
        }
        self.assertIn(("PY_METHOD_REMOVED", "turboism.cmd.Req.__init__"), initvar_codes)

        # Breaking: positional param in old __init__ becomes kw_only via @dataclass(kw_only=True) or KW_ONLY.
        base_one_arg = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations

class Req:
    def __init__(self, mode: str = "a") -> None: ...
""",
        )
        kw_only_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import dataclass

@dataclass(frozen=True, kw_only=True)
class Req:
    mode: str = "a"
""",
        )
        kw_only_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_one_arg, kw_only_dc)
        }
        self.assertIn(
            ("PY_METHOD_SIGNATURE_CHANGED", "turboism.cmd.Req.__init__"),
            kw_only_codes,
        )

        kw_sentinel_dc = extract_python_module_from_source(
            "turboism.cmd",
            """from __future__ import annotations
from dataclasses import KW_ONLY, dataclass

@dataclass(frozen=True)
class Req:
    _: KW_ONLY
    mode: str = "a"
""",
        )
        kw_sentinel_codes = {
            (v.code, v.symbol) for v in check_python_compatibility(base_one_arg, kw_sentinel_dc)
        }
        self.assertIn(
            ("PY_METHOD_SIGNATURE_CHANGED", "turboism.cmd.Req.__init__"),
            kw_sentinel_codes,
        )

    def test_verify_python_current_cli_passes_and_detects_drift(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)
            pkg = tmp / "turboism"
            pkg.mkdir()
            (pkg / "__init__.py").write_text(
                "class Alpha:\n    def ping(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class Alpha:\n    def ping(self) -> str: ...\n",
                encoding="utf-8",
            )
            snapshot = tmp / "python-current.json"

            # Missing snapshot fails with update instructions.
            out_missing = io.StringIO()
            err_missing = io.StringIO()
            with redirect_stdout(out_missing), redirect_stderr(err_missing):
                rc_missing = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_missing, 1)
            self.assertIn("updatePythonSdkApiCurrent", err_missing.getvalue())

            # Dump snapshot, then verify exact match exits 0.
            with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                rc_dump = compat_cli_main(
                    [
                        "dump-python",
                        "--python-sdk-dir",
                        str(pkg),
                        "--output",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_dump, 0)

            out_ok = io.StringIO()
            err_ok = io.StringIO()
            with redirect_stdout(out_ok), redirect_stderr(err_ok):
                rc_ok = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_ok, 0, err_ok.getvalue())
            self.assertIn("matches", out_ok.getvalue())

            # Add a compatible method without refreshing snapshot -> verify-python-current must fail with diff.
            (pkg / "__init__.py").write_text(
                "class Alpha:\n    def ping(self) -> str:\n        return 'ok'\n    def pong(self) -> str:\n        return 'ok'\n",
                encoding="utf-8",
            )
            (pkg / "__init__.pyi").write_text(
                "class Alpha:\n    def ping(self) -> str: ...\n    def pong(self) -> str: ...\n",
                encoding="utf-8",
            )
            out_drift = io.StringIO()
            err_drift = io.StringIO()
            with redirect_stdout(out_drift), redirect_stderr(err_drift):
                rc_drift = compat_cli_main(
                    [
                        "verify-python-current",
                        "--python-sdk-dir",
                        str(pkg),
                        "--current",
                        str(snapshot),
                    ]
                )
            self.assertEqual(rc_drift, 1)
            self.assertIn("differs", err_drift.getvalue())
            self.assertIn("pong", err_drift.getvalue())
            self.assertIn("./gradlew updatePythonSdkApiCurrent", err_drift.getvalue())

    def test_committed_python_snapshot_has_valid_schema(self) -> None:
        snapshot_path = ROOT / "sdk" / "api-contracts" / "python-current.json"
        if snapshot_path.is_file():
            data = json.loads(snapshot_path.read_text(encoding="utf-8"))
            self.assertEqual(data["format"], "turboism.python-sdk-api-surface")
            self.assertEqual(data["schemaVersion"], 3)
            self.assertIn("turboism", data["modules"])
            self.assertIn("turboism._runtime", data["modules"])
            self.assertIn("turboism.plugin_cli", data["modules"])
            self.assertNotIn("turboism._plugin_cli_data", data["modules"])
            self.assertNotIn("turboism._dispatch_table", data["modules"])
            cli_mod = data["modules"]["turboism.plugin_cli"]
            self.assertEqual(cli_mod["exports"], ["main"])
            self.assertEqual(list(cli_mod["functions"].keys()), ["main"])
            self.assertEqual(cli_mod["classes"], {})
            self.assertEqual(cli_mod["constants"], {})
            self.assertIn(
                "value", data["modules"]["turboism._runtime"]["constants"]["PROTOCOL_VERSION"]
            )
            # Every @dataclass in the committed v3 snapshot records dataclass_options.
            dc_classes = [
                cls
                for mod in data["modules"].values()
                for cls in mod["classes"].values()
                if cls.get("is_dataclass")
            ]
            self.assertGreater(len(dc_classes), 900)
            self.assertTrue(all("dataclass_options" in cls for cls in dc_classes))

    def test_python_deprecation_extraction_governance_and_v1_backward_compat(self) -> None:
        with tempfile.TemporaryDirectory() as raw_tmp:
            tmp = Path(raw_tmp)

            def _build_pkg(name: str, py_src: str, pyi_src: str) -> dict:
                pkg = tmp / name / "turboism"
                (pkg / "demo").mkdir(parents=True)
                (pkg / "__init__.py").write_text("", encoding="utf-8")
                (pkg / "demo" / "__init__.py").write_text(py_src, encoding="utf-8")
                (pkg / "demo" / "__init__.pyi").write_text(pyi_src, encoding="utf-8")
                return extract_python_package_surface(pkg)

            base_py = """from __future__ import annotations
from enum import Enum
from typing import Any

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        return ""
"""
            base_pyi = """from __future__ import annotations
from enum import Enum
from typing import overload

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            base_surface = _build_pkg("base", base_py, base_pyi)
            self.assertEqual(base_surface["schemaVersion"], 3)

            # 1. Missing since and invalid since must fail.
            bad_since_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant, _warn_deprecated

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="")

class Service:
    MAX_ITEMS: int = _SdkDeprecatedConstant(10, "Service.MAX_ITEMS", since="v0.70")
    def run(self, x: Any) -> str:
        _warn_deprecated("Service.run", since="")
        return ""
"""
            bad_since_pyi = """from __future__ import annotations
import sys
from enum import Enum
from typing import overload
if sys.version_info >= (3, 13):
    from warnings import deprecated
else:
    from typing_extensions import deprecated

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @deprecated("Service.run is deprecated.")
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            bad_surface = _build_pkg("bad-since", bad_since_py, bad_since_pyi)
            bad_violations = check_python_compatibility(
                base_surface, bad_surface, current_version="0.70.20"
            )
            bad_pairs = {(v.code, v.symbol) for v in bad_violations}
            self.assertIn(
                ("PY_DEPRECATED_MISSING_SINCE", "turboism.demo.Color.OLD_BLUE"), bad_pairs
            )
            self.assertIn(
                ("PY_DEPRECATED_INVALID_SINCE", "turboism.demo.Service.MAX_ITEMS"), bad_pairs
            )
            self.assertIn(
                ("PY_DEPRECATED_MISSING_SINCE", "turboism.demo.Service.run[overload#0]"), bad_pairs
            )

            # 2. Direct active -> for_removal=True must fail with PY_PREMATURE_FOR_REMOVAL.
            direct_rm_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant, _warn_deprecated_overload

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="0.70.20", for_removal=True)

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        _warn_deprecated_overload("Service.run", (x,), (("int",),), since="0.70.20", for_removal=True)
        return ""
"""
            direct_rm_pyi = """from __future__ import annotations
import sys
from enum import Enum
from typing import overload
if sys.version_info >= (3, 13):
    from warnings import deprecated
else:
    from typing_extensions import deprecated

class Color(Enum):
    RED = ...
    OLD_BLUE = ...

class Service:
    MAX_ITEMS: int
    @deprecated("Service.run is deprecated since 0.70.20 and is scheduled for removal.")
    @overload
    def run(self, x: int) -> str: ...
    @overload
    def run(self, x: str) -> str: ...
"""
            direct_rm_surface = _build_pkg("direct-rm", direct_rm_py, direct_rm_pyi)
            v_direct = check_python_compatibility(
                base_surface, direct_rm_surface, current_version="0.70.20"
            )
            self.assertIn(
                ("PY_PREMATURE_FOR_REMOVAL", "turboism.demo.Color.OLD_BLUE"),
                {(v.code, v.symbol) for v in v_direct},
            )
            self.assertIn(
                ("PY_PREMATURE_FOR_REMOVAL", "turboism.demo.Service.run[overload#0]"),
                {(v.code, v.symbol) for v in v_direct},
            )

            # 3. Soft deprecation in 0.70.19 -> for_removal in 0.70.20 fails; in 0.71.0 passes.
            soft_dep_py = """from __future__ import annotations
from enum import Enum
from typing import Any
from ._runtime import _SdkDeprecatedConstant

class Color(Enum):
    RED = "RED"
    OLD_BLUE = "OLD_BLUE"
Color.OLD_BLUE = _SdkDeprecatedConstant(Color.OLD_BLUE, "Color.OLD_BLUE", since="0.70.19")

class Service:
    MAX_ITEMS: int = 10
    def run(self, x: Any) -> str:
        return ""
"""
            soft_surface = _build_pkg("soft-dep", soft_dep_py, base_pyi)
            promoted_py = soft_dep_py.replace(
                'since="0.70.19")', 'since="0.70.19", for_removal=True)'
            )
            promoted_surface = _build_pkg("promoted", promoted_py, base_pyi)

            v_same_minor = check_python_compatibility(
                soft_surface, promoted_surface, current_version="0.70.20"
            )
            self.assertEqual([v.code for v in v_same_minor], ["PY_PREMATURE_FOR_REMOVAL"])

            v_next_minor = check_python_compatibility(
                soft_surface, promoted_surface, current_version="0.71.0"
            )
            self.assertEqual(v_next_minor, [])

            # 4. Backward compatibility with schemaVersion=1 baseline skips premature-for-removal transition errors.
            v1_baseline = json.loads(serialize_python_surface(base_surface))
            v1_baseline["schemaVersion"] = 1
            v_v1 = check_python_compatibility(
                v1_baseline, direct_rm_surface, current_version="0.70.20"
            )
            self.assertEqual(v_v1, [])
