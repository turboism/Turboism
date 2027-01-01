"""Shared constants, naming helpers, and compatibility tables for Python SDK generation."""

from __future__ import annotations

import keyword
import re
import sys
from pathlib import Path

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
_SDK_API_DIR = str(ROOT / "scripts" / "sdk-api")
if _SDK_API_DIR not in sys.path:
    sys.path.insert(0, _SDK_API_DIR)

SDK_PREFIX = "dev/turboism/sdk/"
EXCLUDED_PREFIXES = ("dev/turboism/sdk/ui/window/",)
FORBIDDEN_DESCRIPTOR_TOKENS = (
    "Ljavax/swing/",
    "Ljava/awt/",
    "Lcom/live2d/",
    "Ldev/turboism/internal/",
)
FORBIDDEN_PARAM_TYPES = ("java/nio/file/Path",)
# Records that were already published as Python @dataclass(SdkRecord) types in
# sdk/api-contracts/python-current.json before transitive FORBIDDEN_PARAM_TYPES
# filtering was added. Kept as Python dataclasses solely for SDK API backward
# compatibility; they remain excluded from GeneratedSdkDispatcher.java so they
# cannot be decoded or dispatched over the gateway.
LEGACY_PYTHON_COMPAT_RECORDS: frozenset[str] = frozenset(
    {
        "dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeRequest",
    }
)
# Deprecated .pyi overloads retained solely for SDK API backward compatibility
# with sdk/api-contracts/python-current.json when a pre-existing method's only
# parameter type was replaced by a capability-safe overload. The runtime .py
# wrapper and GeneratedSdkDispatcher.java still dispatch only admitted overloads.
LEGACY_PYTHON_COMPAT_PYI_OVERLOADS: dict[tuple[str, str], tuple[str, ...]] = {
    ("dev/turboism/sdk/cubism/model/CubismModel", "bake_motion_sync"): (
        "def bake_motion_sync(self, request: MotionSyncSettings.BakeRequest) -> MotionSyncSettings.BakeResult: ...",
    ),
}
# Zero-component Java records originally emitted as non-dataclass proxy classes
# (which exposed equals/hash_code/to_string) before gaining record components.
# Keep those Object methods on the evolved @dataclass(SdkRecord) for Python SDK
# backward compatibility.
LEGACY_PYTHON_COMPAT_RECORD_OBJECT_METHODS: frozenset[str] = frozenset(
    {
        "dev/turboism/sdk/cubism/command/EditorConvertIdModelRequest",
    }
)

PYTHON_RESERVED = set(keyword.kwlist) | {"None", "True", "False", "self", "cls"}

CAMEL_1 = re.compile(r"([A-Z]+)([A-Z][a-z])")
CAMEL_2 = re.compile(r"([a-z0-9])([A-Z])")


def to_snake_case(name: str) -> str:
    """Convert a Java camelCase or PascalCase identifier into a valid Python snake_case name."""
    s = CAMEL_1.sub(r"\1_\2", name)
    s = CAMEL_2.sub(r"\1_\2", s).lower()
    if s in PYTHON_RESERVED:
        return s + "_"
    return s
