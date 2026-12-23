#!/usr/bin/env python3
"""Unit and integration tests for Java and Python SDK API backward-compatibility checks."""
from __future__ import annotations

import io
import json
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))
sys.path.insert(0, str(ROOT / "scripts"))

from sdk_api_baseline import canonical_dump  # noqa: E402
from sdk_api_compat_cli import main as compat_cli_main  # noqa: E402
from sdk_api_compat_java import check_java_compatibility, parse_java_surface  # noqa: E402
from sdk_api_compat_python import (  # noqa: E402
    check_python_compatibility,
    extract_python_module_from_source,
    extract_python_package_surface,
    serialize_python_surface,
)


def _compile_java_surface(tmp: Path, name: str, sources: dict[str, str]):
    """Compile Java sources with javac --release 17 and parse their canonical SDK API surface."""
    root = tmp / name
    src_dir = root / "src"
    cls_dir = root / "classes"
    cls_dir.mkdir(parents=True, exist_ok=True)
    files: list[str] = []
    for rel, content in sources.items():
        path = src_dir / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        files.append(str(path))
    subprocess.run(
        ["javac", "--release", "17", "-parameters", "-d", str(cls_dir), *sorted(files)],
        check=True,
        capture_output=True,
        text=True,
    )
    dump_bytes, _sha, _size = canonical_dump(cls_dir, "dev.turboism.sdk")
    return parse_java_surface(dump_bytes.decode("utf-8"))


BASE_JAVA_SOURCES: dict[str, str] = {
    "dev/turboism/sdk/Marker.java": """package dev.turboism.sdk;
public interface Marker {}
""",
    "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
}
""",
    "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
    "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
    "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { RED, GREEN }
""",
    "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y) {}
""",
    "dev/turboism/sdk/Event.java": """package dev.turboism.sdk;
public sealed interface Event permits Event.Opened {
    record Opened(String id) implements Event {}
}
""",
    "dev/turboism/sdk/Box.java": """package dev.turboism.sdk;
public class Box<T extends Number> {
    public T value;
}
""",
}


class JavaSdkCompatibilityTest(unittest.TestCase):
    """Verify Java SDK binary/source compatibility rules on real javac-compiled bytecode."""

    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp_ctx = tempfile.TemporaryDirectory()
        cls.tmp = Path(cls._tmp_ctx.name)
        cls.baseline = _compile_java_surface(cls.tmp, "base", BASE_JAVA_SOURCES)

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp_ctx.cleanup()

    def _check_variant(self, name: str, overrides: dict[str, str | None]):
        sources = dict(BASE_JAVA_SOURCES)
        for rel, content in overrides.items():
            if content is None:
                sources.pop(rel, None)
            else:
                sources[rel] = content
        current = _compile_java_surface(self.tmp, name, sources)
        return check_java_compatibility(self.baseline, current)

    def test_identical_surface_passes(self) -> None:
        self.assertEqual(check_java_compatibility(self.baseline, self.baseline), [])

    def test_additive_and_deprecated_shim_changes_pass(self) -> None:
        violations = self._check_variant(
            "safe-additive-and-deprecated",
            {
                "dev/turboism/sdk/NewFeature.java": """package dev.turboism.sdk;
public final class NewFeature {
    public String hello() { return "hi"; }
}
""",
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    @Deprecated(since = "0.71.0")
    String compute(String input) throws IOException;
    default String computeV2(String input) throws IOException { return compute(input); }
    default boolean available() { return true; }
    default int priority() { return 0; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    @Deprecated public int mutableCount;
    public BaseWidget() {}
    public BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    public void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { RED, GREEN, BLUE }
""",
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y, int z) {
    @Deprecated
    public Point(int x, int y) { this(x, y, 0); }
}
""",
                "dev/turboism/sdk/Event.java": """package dev.turboism.sdk;
public sealed interface Event permits Event.Opened, Event.Closed {
    record Opened(String id) implements Event {}
    record Closed(String id) implements Event {}
}
""",
            },
        )
        self.assertEqual(violations, [])

    def test_removing_public_type_fails(self) -> None:
        violations = self._check_variant("remove-type", {"dev/turboism/sdk/ConcreteTool.java": None})
        codes = {v.code for v in violations}
        self.assertIn("JAVA_TYPE_REMOVED", codes)
        self.assertIn("@Deprecated", violations[0].remediation)

    def test_removing_or_renaming_method_fails(self) -> None:
        violations = self._check_variant(
            "remove-method",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String computeRenamed(String input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_METHOD_REMOVED", codes)

    def test_changing_method_parameter_or_return_type_fails(self) -> None:
        violations = self._check_variant(
            "change-sig",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    CharSequence compute(CharSequence input) throws IOException;
    default boolean available() { return true; }
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_METHOD_SIGNATURE_CHANGED", codes)

    def test_narrowing_visibility_fails(self) -> None:
        violations = self._check_variant(
            "narrow-vis",
            {
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    protected int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    protected String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    protected static class Nested {}
    public ConcreteTool(String name) {}
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_TYPE_VISIBILITY_NARROWED", codes)
        self.assertIn("JAVA_METHOD_VISIBILITY_NARROWED", codes)
        self.assertIn("JAVA_FIELD_VISIBILITY_NARROWED", codes)

    def test_adding_abstract_method_without_default_fails(self) -> None:
        violations = self._check_variant(
            "add-abstract",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service extends Marker {
    String VERSION = "1.0";
    String compute(String input) throws IOException;
    default boolean available() { return true; }
    int breakingNewMethod();
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public int mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) { this.mutableCount = initial; }
    public String label() { return "widget"; }
    protected void hook() {}
    public void tags(String... values) {}
    public static BaseWidget empty() { return null; }
    public abstract void mustImplement();
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
    @Override public void mustImplement() {}
}
""",
            },
        )
        abstract_violations = [v for v in violations if v.code == "JAVA_ABSTRACT_METHOD_ADDED"]
        self.assertEqual(len(abstract_violations), 2)

    def test_hierarchy_modifier_and_field_breaks_fail(self) -> None:
        violations = self._check_variant(
            "hierarchy-and-field-breaks",
            {
                "dev/turboism/sdk/Service.java": """package dev.turboism.sdk;
import java.io.IOException;
public interface Service {
    String VERSION = "2.0";
    String compute(String input) throws IOException, InterruptedException;
    default boolean available() { return true; }
}
""",
                "dev/turboism/sdk/BaseWidget.java": """package dev.turboism.sdk;
public abstract class BaseWidget {
    public long mutableCount;
    public BaseWidget() {}
    protected BaseWidget(int initial) {}
    public final String label() { return "widget"; }
    protected void hook() {}
    public void tags(String[] values) {}
    public static BaseWidget empty() { return null; }
}
""",
                "dev/turboism/sdk/ConcreteTool.java": """package dev.turboism.sdk;
public final class ConcreteTool extends BaseWidget implements Marker {
    public static class Nested {}
    public ConcreteTool(String name) {}
}
""",
                "dev/turboism/sdk/Color.java": """package dev.turboism.sdk;
public enum Color { GREEN, RED }
""",
                "dev/turboism/sdk/Box.java": """package dev.turboism.sdk;
public class Box<T extends Integer> {
    public T value;
}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_INTERFACE_REMOVED", codes)
        self.assertIn("JAVA_CONSTANT_VALUE_CHANGED", codes)
        self.assertIn("JAVA_METHOD_THROWS_ADDED", codes)
        self.assertIn("JAVA_FIELD_TYPE_CHANGED", codes)
        self.assertIn("JAVA_METHOD_MADE_FINAL", codes)
        self.assertIn("JAVA_METHOD_VARARGS_REMOVED", codes)
        self.assertIn("JAVA_TYPE_MADE_FINAL", codes)
        self.assertIn("JAVA_ENUM_ORDINAL_CHANGED", codes)
        self.assertIn("JAVA_TYPE_GENERIC_SIGNATURE_CHANGED", codes)

    def test_record_component_addition_without_delegating_ctor_fails(self) -> None:
        violations = self._check_variant(
            "record-no-shim",
            {
                "dev/turboism/sdk/Point.java": """package dev.turboism.sdk;
public record Point(int x, int y, int z) {}
""",
            },
        )
        codes = {v.code for v in violations}
        self.assertIn("JAVA_CONSTRUCTOR_REMOVED", codes)


BASE_PYTHON_MODULE = """from __future__ import annotations
from dataclasses import dataclass
from typing import Any

PROTOCOL_VERSION: int = 2

def active_context(timeout: float = 5.0, *, strict: bool = False) -> Any:
    return None

def register_handler(name: str, callback: Any, *args: Any, **kwargs: Any) -> bool:
    return True

class SdkObject:
    def invoke(self, name: str, payload: dict[str, Any] | None = None) -> str:
        return ""

    @staticmethod
    def from_id(item_id: str) -> SdkObject:
        return SdkObject()

    @property
    def handle_id(self) -> int:
        return 0

@dataclass(frozen=True)
class Point:
    x: int = 0
    y: int = 0
"""


class PythonSdkCompatibilityTest(unittest.TestCase):
    """Verify Python SDK AST surface extraction and compatibility rules."""

    def setUp(self) -> None:
        self.baseline = extract_python_module_from_source("turboism._runtime", BASE_PYTHON_MODULE)

    def _check(self, updated_source: str):
        current = extract_python_module_from_source("turboism._runtime", updated_source)
        return check_python_compatibility(self.baseline, current)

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
                rc = compat_cli_main([
                    "check",
                    "--no-git",
                    "--python-sdk-dir",
                    str(pkg),
                    "--python-snapshot",
                    str(baseline_json),
                ])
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
                rc2 = compat_cli_main([
                    "check",
                    "--no-git",
                    "--python-sdk-dir",
                    str(pkg),
                    "--python-snapshot",
                    str(baseline_json),
                ])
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

    def test_committed_python_snapshot_has_valid_schema(self) -> None:
        snapshot_path = ROOT / "sdk" / "api-contracts" / "python-current.json"
        if snapshot_path.is_file():
            data = json.loads(snapshot_path.read_text(encoding="utf-8"))
            self.assertEqual(data["format"], "turboism.python-sdk-api-surface")
            self.assertIn("turboism", data["modules"])
            self.assertIn("turboism._runtime", data["modules"])


if __name__ == "__main__":
    unittest.main()
