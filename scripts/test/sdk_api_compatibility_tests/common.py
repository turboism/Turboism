#!/usr/bin/env python3
"""Unit and integration tests for Java and Python SDK API backward-compatibility checks."""

from __future__ import annotations

import ast
import io
import json
import re
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))
sys.path.insert(0, str(ROOT / "scripts"))

import sdk_api_compat_python  # noqa: E402
from sdk_api_baseline import canonical_dump  # noqa: E402
from sdk_api_compat_bridge import (  # noqa: E402
    PYTHON_BRIDGE_CONTRACT_REL,
    PYTHON_GATEWAY_SESSION_REL,
    PYTHON_HOST_MANAGER_REL,
    PYTHON_RUNTIME_REL,
    BridgeContractError,
    check_bridge_wire_compatibility,
    load_bridge_contract,
    load_java_package_sources,
    load_python_runtime_sources,
    parse_bridge_contract,
    validate_bridge_wire_contract,
)
from sdk_api_compat_cli import main as compat_cli_main  # noqa: E402
from sdk_api_compat_java import (  # noqa: E402
    COMPAT_POLICY_EXCEPTION_CEILINGS,
    ClosedSealedTypeEntry,
    CompatPolicy,
    CompatPolicyError,
    CubismNarrowingExceptionEntry,
    ExtensibleSealedTypeEntry,
    JavaApiSurface,
    JavaClassRecord,
    JavaNarrowingExceptionEntry,
    PythonConstantExceptionEntry,
    PythonPropertyPromotionExceptionEntry,
    PythonStubExceptionEntry,
    RetirementEntry,
    RetirementManifest,
    RetirementManifestError,
    check_java_compatibility,
    find_unhit_compat_policy_exceptions,
    load_compat_policy,
    load_retirement_manifest,
    load_reviewed_cubism_versions,
    parse_compat_policy,
    parse_cubism_editor_annotation,
    parse_java_surface,
    parse_retirement_manifest,
    resolve_effective_class_cubism_availability,
    resolve_effective_method_cubism_availability,
    validate_compat_policy,
    validate_compat_policy_ratchet,
    validate_retirement_manifest,
)
from sdk_api_compat_python import (  # noqa: E402
    check_python_compatibility,
    extract_python_module_from_source,
    extract_python_package_surface,
    find_record_interface_method_collisions,
    serialize_python_surface,
    validate_python_compat_policy,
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


CUBISM_ANNOTATION_SOURCE = """package dev.turboism.sdk;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface CubismEditor {
    String[] value() default {};
    String from() default "";
    String to() default "";
    String[] exclude() default {};
}
"""

SAMPLE_REVIEWED_VERSIONS: tuple[str, ...] = (
    "5.0.00",
    "5.0.01",
    "5.1.00",
    "5.2.00",
    "5.2.03",
    "5.3.00",
    "5.3.02",
    "5.3.05",
)


__all__ = [
    "BASE_JAVA_SOURCES",
    "BASE_PYTHON_MODULE",
    "BridgeContractError",
    "COMPAT_POLICY_EXCEPTION_CEILINGS",
    "CUBISM_ANNOTATION_SOURCE",
    "ClosedSealedTypeEntry",
    "CompatPolicy",
    "CompatPolicyError",
    "CubismNarrowingExceptionEntry",
    "ExtensibleSealedTypeEntry",
    "JavaApiSurface",
    "JavaClassRecord",
    "JavaNarrowingExceptionEntry",
    "PYTHON_BRIDGE_CONTRACT_REL",
    "PYTHON_GATEWAY_SESSION_REL",
    "PYTHON_HOST_MANAGER_REL",
    "PYTHON_RUNTIME_REL",
    "Path",
    "PythonConstantExceptionEntry",
    "PythonPropertyPromotionExceptionEntry",
    "PythonStubExceptionEntry",
    "ROOT",
    "RetirementEntry",
    "RetirementManifest",
    "RetirementManifestError",
    "SAMPLE_REVIEWED_VERSIONS",
    "_compile_java_surface",
    "ast",
    "canonical_dump",
    "check_bridge_wire_compatibility",
    "check_java_compatibility",
    "check_python_compatibility",
    "compat_cli_main",
    "extract_python_module_from_source",
    "extract_python_package_surface",
    "find_record_interface_method_collisions",
    "find_unhit_compat_policy_exceptions",
    "io",
    "json",
    "load_bridge_contract",
    "load_compat_policy",
    "load_java_package_sources",
    "load_python_runtime_sources",
    "load_retirement_manifest",
    "load_reviewed_cubism_versions",
    "parse_bridge_contract",
    "parse_compat_policy",
    "parse_cubism_editor_annotation",
    "parse_java_surface",
    "parse_retirement_manifest",
    "re",
    "redirect_stderr",
    "redirect_stdout",
    "resolve_effective_class_cubism_availability",
    "resolve_effective_method_cubism_availability",
    "sdk_api_compat_python",
    "serialize_python_surface",
    "subprocess",
    "sys",
    "tempfile",
    "unittest",
    "validate_bridge_wire_contract",
    "validate_compat_policy",
    "validate_compat_policy_ratchet",
    "validate_python_compat_policy",
    "validate_retirement_manifest",
]
