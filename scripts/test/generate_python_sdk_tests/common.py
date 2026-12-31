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

ROOT = Path(__file__).resolve().parents[3]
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


__all__ = [
    "ACC_BRIDGE",
    "ACC_ENUM",
    "ACC_FINAL",
    "ACC_INTERFACE",
    "ACC_PUBLIC",
    "ACC_STATIC",
    "ACC_SYNTHETIC",
    "Any",
    "Attributes",
    "ClassInfo",
    "ConstantPool",
    "FieldInfo",
    "MethodInfo",
    "Path",
    "ROOT",
    "RecordComponent",
    "_FakeConstantPool",
    "_WINDOWS_ERROR_PRIVILEGE_NOT_HELD",
    "_find_compiled_sdk_dir",
    "_make_class",
    "_make_member",
    "ast",
    "dataclasses",
    "gc",
    "gen",
    "importlib",
    "inspect",
    "io",
    "json",
    "mock",
    "os",
    "pkgutil",
    "re",
    "shutil",
    "struct",
    "subprocess",
    "sys",
    "tempfile",
    "types",
    "unittest",
    "warnings",
]
