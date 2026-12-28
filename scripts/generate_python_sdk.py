#!/usr/bin/env python3
"""Generate the static Java SDK dispatch table and Pythonic ``turboism`` SDK + ``.pyi`` stubs.

Single source of truth: the compiled ``:sdk`` classes (``dev.turboism.sdk.**``), parsed directly from
bytecode using ``scripts/sdk-api`` without runtime reflection.

Boundaries enforced at generation time:
- Only globally ``public`` types under ``dev.turboism.sdk.**`` are admitted.
- Raw JDK Swing/AWT/OpenGL window types under ``dev.turboism.sdk.ui.window.**`` (and any member
  whose descriptor exposes ``javax.swing.*`` or ``java.awt.*``) are excluded by architectural policy.
- ``dev.turboism.internal.**`` and ``com.live2d.**`` are physically unreachable.
"""

from __future__ import annotations

import argparse
import heapq
import json
import keyword
import math
import re
import struct
import sys
from collections import defaultdict
from collections.abc import Callable
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))

from sdk_api_baseline_common import (
    ACC_ABSTRACT,
    ACC_ANNOTATION,
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
)
from sdk_api_baseline_model import Attributes, ClassInfo, ConstantPool, MethodInfo
from sdk_api_baseline_parse import load_parsed_classes
from sdk_api_compat_java import DEPRECATED_DESCRIPTOR, decode_encoded_string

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
    s = CAMEL_1.sub(r"\1_\2", name)
    s = CAMEL_2.sub(r"\1_\2", s).lower()
    if s in PYTHON_RESERVED:
        return s + "_"
    return s


@dataclass(frozen=True)
class JvmType:
    descriptor: str
    array_dims: int
    base_kind: str  # 'V','Z','B','S','C','I','J','F','D','L'
    internal_name: str | None  # e.g. 'java/lang/String' when base_kind == 'L'

    @property
    def binary_name(self) -> str:
        if self.array_dims > 0:
            elem = JvmType(
                self.descriptor[self.array_dims :],
                0,
                self.base_kind,
                self.internal_name,
            )
            return elem.java_source_name + ("[]" * self.array_dims)
        return self.java_source_name

    @property
    def java_source_name(self) -> str:
        if self.array_dims > 0:
            elem = JvmType(
                self.descriptor[self.array_dims :],
                0,
                self.base_kind,
                self.internal_name,
            )
            return elem.java_source_name + ("[]" * self.array_dims)
        primitives = {
            "V": "void",
            "Z": "boolean",
            "B": "byte",
            "S": "short",
            "C": "char",
            "I": "int",
            "J": "long",
            "F": "float",
            "D": "double",
        }
        if self.base_kind in primitives:
            return primitives[self.base_kind]
        assert self.internal_name is not None
        return self.internal_name.replace("/", ".").replace("$", ".")

    @property
    def java_class_literal(self) -> str:
        return self.java_source_name + ".class"

    @property
    def java_boxed_name(self) -> str:
        if self.array_dims > 0:
            return self.java_source_name
        boxed = {
            "V": "Void",
            "Z": "Boolean",
            "B": "Byte",
            "S": "Short",
            "C": "Character",
            "I": "Integer",
            "J": "Long",
            "F": "Float",
            "D": "Double",
        }
        if self.base_kind in boxed:
            return boxed[self.base_kind]
        return self.java_source_name


def parse_type(desc: str, pos: int = 0) -> tuple[JvmType, int]:
    dims = 0
    start = pos
    while desc[pos] == "[":
        dims += 1
        pos += 1
    ch = desc[pos]
    if ch in "VZBSCIFJD":
        return JvmType(desc[start : pos + 1], dims, ch, None), pos + 1
    if ch == "L":
        semi = desc.index(";", pos)
        internal = desc[pos + 1 : semi]
        return JvmType(desc[start : semi + 1], dims, "L", internal), semi + 1
    raise ValueError(f"Invalid JVM type descriptor: {desc} at {pos}")


def parse_method_descriptor(desc: str) -> tuple[list[JvmType], JvmType]:
    assert desc[0] == "("
    pos = 1
    params: list[JvmType] = []
    while desc[pos] != ")":
        t, pos = parse_type(desc, pos)
        params.append(t)
    ret, end = parse_type(desc, pos + 1)
    assert end == len(desc)
    return params, ret


GENERIC_CONTAINER_ARITY: dict[str, int] = {
    "java/util/Optional": 1,
    "java/util/List": 1,
    "java/util/Set": 1,
    "java/util/Collection": 1,
    "java/lang/Iterable": 1,
    "java/util/Map": 2,
}

GENERIC_CALLBACK_INTERFACE_ARITY: dict[str, int] = {
    "java/util/function/Supplier": 1,
    "java/util/function/Consumer": 1,
    "java/util/function/BiConsumer": 2,
    "java/util/function/Predicate": 1,
    "java/util/function/BiPredicate": 2,
    "java/util/function/Function": 2,
    "java/util/function/BiFunction": 3,
    "java/util/function/UnaryOperator": 1,
    "java/util/function/BinaryOperator": 1,
    "java/util/function/IntFunction": 1,
    "java/util/function/LongFunction": 1,
    "java/util/function/DoubleFunction": 1,
    "java/util/function/ToIntFunction": 1,
    "java/util/function/ToLongFunction": 1,
    "java/util/function/ToDoubleFunction": 1,
    "java/util/function/ToIntBiFunction": 2,
    "java/util/function/ToLongBiFunction": 2,
    "java/util/function/ToDoubleBiFunction": 2,
    "java/util/function/ObjIntConsumer": 1,
    "java/util/function/ObjLongConsumer": 1,
    "java/util/function/ObjDoubleConsumer": 1,
    "java/util/concurrent/Callable": 1,
    "java/util/Comparator": 1,
}

_OBJECT_JVM_TYPE = JvmType("Ljava/lang/Object;", 0, "L", "java/lang/Object")


@dataclass(frozen=True)
class SigPrimitive:
    kind: str  # 'V','Z','B','S','C','I','J','F','D'


@dataclass(frozen=True)
class SigTypeVar:
    name: str


@dataclass(frozen=True)
class SigArray:
    component: SigType


@dataclass(frozen=True)
class SigWildcard:
    indicator: str  # '*', '+', '-'
    bound: SigType | None = None


@dataclass(frozen=True)
class SigClass:
    internal_name: str
    type_args: tuple[SigType, ...] = ()
    outer_type_args: tuple[SigType, ...] = ()


SigType = SigPrimitive | SigTypeVar | SigArray | SigWildcard | SigClass


@dataclass(frozen=True)
class SigTypeParam:
    name: str
    class_bound: SigType | None
    interface_bounds: tuple[SigType, ...]


@dataclass(frozen=True)
class ResolvedTypeDescriptor:
    raw_type: JvmType
    type_args: tuple[ResolvedTypeDescriptor, ...] = ()

    @property
    def is_parameterized(self) -> bool:
        return bool(self.type_args)


_OBJECT_DESCRIPTOR = ResolvedTypeDescriptor(_OBJECT_JVM_TYPE)
_SIG_IDENT_STOP = frozenset(".;[/<>:")


class _SignatureParser:
    """Strict recursive-descent parser for JVMS §4.7.9.1 generic signatures."""

    def __init__(self, sig: str) -> None:
        if not sig:
            raise ValueError("Malformed JVM signature: empty string")
        self.sig = sig
        self.pos = 0
        self.length = len(sig)

    def _peek(self) -> str | None:
        return self.sig[self.pos] if self.pos < self.length else None

    def _expect(self, ch: str) -> None:
        if self._peek() != ch:
            raise ValueError(
                f"Malformed JVM signature '{self.sig}': expected '{ch}' at offset {self.pos}"
            )
        self.pos += 1

    def _read_identifier(self) -> str:
        start = self.pos
        while self.pos < self.length and self.sig[self.pos] not in _SIG_IDENT_STOP:
            self.pos += 1
        if self.pos == start:
            raise ValueError(
                f"Malformed JVM signature '{self.sig}': expected identifier at offset {self.pos}"
            )
        return self.sig[start : self.pos]

    def parse_type_parameters(self) -> dict[str, SigTypeParam]:
        params: dict[str, SigTypeParam] = {}
        if self._peek() != "<":
            return params
        self.pos += 1
        if self._peek() == ">":
            raise ValueError(f"Malformed JVM signature '{self.sig}': empty type parameters '<>'")
        while self._peek() != ">":
            if self._peek() is None:
                raise ValueError(
                    f"Malformed JVM signature '{self.sig}': unclosed '<' in type parameters"
                )
            name = self._read_identifier()
            self._expect(":")
            class_bound: SigType | None = None
            nxt = self._peek()
            if nxt in ("L", "T", "["):
                class_bound = self.parse_reference_type()
            interface_bounds: list[SigType] = []
            while self._peek() == ":":
                self.pos += 1
                interface_bounds.append(self.parse_reference_type())
            params[name] = SigTypeParam(name, class_bound, tuple(interface_bounds))
        self.pos += 1  # consume '>'
        return params

    def parse_reference_type(self) -> SigType:
        ch = self._peek()
        if ch == "L":
            return self.parse_class_type()
        if ch == "T":
            return self.parse_type_variable()
        if ch == "[":
            self.pos += 1
            return SigArray(self.parse_java_type())
        raise ValueError(
            f"Malformed JVM signature '{self.sig}': expected reference type at offset {self.pos}"
        )

    def parse_java_type(self) -> SigType:
        ch = self._peek()
        if ch is None:
            raise ValueError(f"Malformed JVM signature '{self.sig}': unexpected end of signature")
        if ch in "ZBSCIJFD":
            self.pos += 1
            return SigPrimitive(ch)
        if ch in ("L", "T", "["):
            return self.parse_reference_type()
        raise ValueError(
            f"Malformed JVM signature '{self.sig}': unexpected type token '{ch}' at offset {self.pos}"
        )

    def parse_type_variable(self) -> SigTypeVar:
        self._expect("T")
        name = self._read_identifier()
        self._expect(";")
        return SigTypeVar(name)

    def parse_type_arguments(self) -> tuple[SigType, ...]:
        self._expect("<")
        if self._peek() == ">":
            raise ValueError(f"Malformed JVM signature '{self.sig}': empty type arguments '<>'")
        args: list[SigType] = []
        while self._peek() != ">":
            ch = self._peek()
            if ch is None:
                raise ValueError(
                    f"Malformed JVM signature '{self.sig}': unclosed '<' in type arguments"
                )
            if ch == "*":
                self.pos += 1
                args.append(SigWildcard("*"))
            elif ch in ("+", "-"):
                self.pos += 1
                args.append(SigWildcard(ch, self.parse_reference_type()))
            else:
                args.append(self.parse_reference_type())
        self.pos += 1  # consume '>'
        return tuple(args)

    def parse_class_type(self) -> SigClass:
        self._expect("L")
        parts = [self._read_identifier()]
        while self._peek() == "/":
            self.pos += 1
            parts.append(self._read_identifier())
        internal_name = "/".join(parts)
        current_args: tuple[SigType, ...] = ()
        outer_args: list[SigType] = []
        if self._peek() == "<":
            current_args = self.parse_type_arguments()
        while self._peek() == ".":
            self.pos += 1
            outer_args.extend(current_args)
            inner_ident = self._read_identifier()
            internal_name = f"{internal_name}${inner_ident}"
            current_args = self.parse_type_arguments() if self._peek() == "<" else ()
        self._expect(";")
        return SigClass(internal_name, current_args, tuple(outer_args))

    def ensure_eof(self) -> None:
        if self.pos != self.length:
            raise ValueError(
                f"Malformed JVM signature '{self.sig}': trailing characters at offset {self.pos}"
            )


def parse_class_signature(sig: str) -> dict[str, SigTypeParam]:
    parser = _SignatureParser(sig)
    type_params = parser.parse_type_parameters()
    parser.parse_class_type()  # superclass signature
    while parser._peek() == "L":
        parser.parse_class_type()  # superinterface signatures
    parser.ensure_eof()
    return type_params


def parse_strict_method_signature(
    sig: str,
) -> tuple[dict[str, SigTypeParam], list[SigType], SigType, list[SigType]]:
    parser = _SignatureParser(sig)
    type_params = parser.parse_type_parameters()
    parser._expect("(")
    params: list[SigType] = []
    while parser._peek() != ")":
        if parser._peek() is None:
            raise ValueError(f"Malformed JVM method signature '{sig}': unclosed '('")
        params.append(parser.parse_java_type())
    parser._expect(")")
    if parser._peek() == "V":
        parser.pos += 1
        ret: SigType = SigPrimitive("V")
    else:
        ret = parser.parse_java_type()
    throws: list[SigType] = []
    while parser._peek() == "^":
        parser.pos += 1
        ch = parser._peek()
        if ch == "L":
            throws.append(parser.parse_class_type())
        elif ch == "T":
            throws.append(parser.parse_type_variable())
        else:
            raise ValueError(
                f"Malformed JVM method signature '{sig}': invalid throws signature at offset {parser.pos}"
            )
    parser.ensure_eof()
    return type_params, params, ret, throws


def parse_strict_field_signature(sig: str) -> SigType:
    parser = _SignatureParser(sig)
    result = parser.parse_java_type()
    parser.ensure_eof()
    return result


def _iter_sig_class_names(sig_type: SigType) -> list[str]:
    names: list[str] = []
    stack: list[SigType] = [sig_type]
    while stack:
        cur = stack.pop()
        if isinstance(cur, SigClass):
            names.append(cur.internal_name)
            stack.extend(cur.outer_type_args)
            stack.extend(cur.type_args)
        elif isinstance(cur, SigArray):
            stack.append(cur.component)
        elif isinstance(cur, SigWildcard) and cur.bound is not None:
            stack.append(cur.bound)
    return names


def signature_types_allowed(
    sig_types: list[SigType],
    type_params: dict[str, SigTypeParam],
    by_name: dict[str, ClassInfo],
    admitted_set: set[str] | None = None,
) -> bool:
    to_check: list[SigType] = list(sig_types)
    for tp in type_params.values():
        if tp.class_bound is not None:
            to_check.append(tp.class_bound)
        to_check.extend(tp.interface_bounds)
    for st in to_check:
        for internal_name in _iter_sig_class_names(st):
            token = f"L{internal_name};"
            if any(forbidden in token for forbidden in FORBIDDEN_DESCRIPTOR_TOKENS):
                return False
            if internal_name.startswith(SDK_PREFIX):
                if admitted_set is not None:
                    if internal_name not in admitted_set:
                        return False
                else:
                    target = by_name.get(internal_name)
                    if target is None or not is_admitted_class(target, by_name):
                        return False
    return True


def _jvm_type_for_class(internal_name: str, array_dims: int = 0) -> JvmType:
    prefix = "[" * array_dims
    return JvmType(f"{prefix}L{internal_name};", array_dims, "L", internal_name)


def _jvm_type_for_primitive(kind: str, array_dims: int = 0) -> JvmType:
    prefix = "[" * array_dims
    return JvmType(f"{prefix}{kind}", array_dims, kind, None)


def _expected_generic_arity(
    internal_name: str,
    by_name: dict[str, ClassInfo] | None,
) -> int | None:
    expected = GENERIC_CONTAINER_ARITY.get(internal_name)
    if expected is not None:
        return expected
    expected = GENERIC_CALLBACK_INTERFACE_ARITY.get(internal_name)
    if expected is not None:
        return expected
    if by_name is not None:
        cls = by_name.get(internal_name)
        if cls is not None and (cls.access & ACC_INTERFACE) and cls.attributes.signature:
            type_params = parse_class_signature(cls.attributes.signature)
            if type_params:
                return len(type_params)
    return None


def resolve_sig_type(
    sig_type: SigType,
    type_env: dict[str, SigTypeParam],
    resolving: frozenset[str] = frozenset(),
    by_name: dict[str, ClassInfo] | None = None,
) -> ResolvedTypeDescriptor:
    if isinstance(sig_type, SigPrimitive):
        return ResolvedTypeDescriptor(_jvm_type_for_primitive(sig_type.kind))
    if isinstance(sig_type, SigWildcard):
        if sig_type.indicator == "+" and sig_type.bound is not None:
            return resolve_sig_type(sig_type.bound, type_env, resolving, by_name)
        return _OBJECT_DESCRIPTOR
    if isinstance(sig_type, SigTypeVar):
        if sig_type.name not in type_env:
            raise ValueError(f"Unknown type variable '{sig_type.name}' in JVM signature")
        if sig_type.name in resolving:
            return _OBJECT_DESCRIPTOR
        tp = type_env[sig_type.name]
        bound = (
            tp.class_bound
            if tp.class_bound is not None
            else (tp.interface_bounds[0] if tp.interface_bounds else None)
        )
        if bound is None:
            return _OBJECT_DESCRIPTOR
        return resolve_sig_type(bound, type_env, resolving | {sig_type.name}, by_name)
    if isinstance(sig_type, SigArray):
        dims = 0
        cur: SigType = sig_type
        while isinstance(cur, SigArray):
            dims += 1
            cur = cur.component
        base = resolve_sig_type(cur, type_env, resolving, by_name).raw_type
        total_dims = dims + base.array_dims
        if base.base_kind == "L":
            assert base.internal_name is not None
            return ResolvedTypeDescriptor(_jvm_type_for_class(base.internal_name, total_dims))
        return ResolvedTypeDescriptor(_jvm_type_for_primitive(base.base_kind, total_dims))
    assert isinstance(sig_type, SigClass)
    raw_jvm = _jvm_type_for_class(sig_type.internal_name)
    expected_arity = _expected_generic_arity(sig_type.internal_name, by_name)
    if expected_arity is not None and sig_type.type_args:
        if len(sig_type.type_args) != expected_arity:
            raise ValueError(
                f"Generic type {sig_type.internal_name} expected {expected_arity} "
                f"type argument(s), got {len(sig_type.type_args)}"
            )
        resolved_args = tuple(
            resolve_sig_type(arg, type_env, resolving, by_name) for arg in sig_type.type_args
        )
        return ResolvedTypeDescriptor(raw_jvm, resolved_args)
    return ResolvedTypeDescriptor(raw_jvm)


def resolve_class_type_env(
    cls: ClassInfo, by_name: dict[str, ClassInfo]
) -> dict[str, SigTypeParam]:
    chain: list[ClassInfo] = []
    cur_name: str | None = cls.name
    while cur_name is not None:
        info = by_name.get(cur_name)
        if info is not None:
            chain.append(info)
        cur_name = cur_name.rsplit("$", 1)[0] if "$" in cur_name else None
    env: dict[str, SigTypeParam] = {}
    for info in reversed(chain):
        if info.attributes.signature:
            env.update(parse_class_signature(info.attributes.signature))
    return env


def render_type_descriptor_expr(desc: ResolvedTypeDescriptor) -> str:
    if not desc.is_parameterized:
        return f"SdkTypeDescriptor.of({desc.raw_type.java_class_literal})"
    args = ", ".join(render_type_descriptor_expr(a) for a in desc.type_args)
    return f"SdkTypeDescriptor.of({desc.raw_type.java_class_literal}, {args})"


@dataclass(frozen=True)
class JvmPrimitiveSig:
    base_kind: str  # 'V','Z','B','S','C','I','J','F','D'


@dataclass(frozen=True)
class JvmArraySig:
    element: JvmTypeSig


@dataclass(frozen=True)
class JvmTypeVarSig:
    name: str


@dataclass(frozen=True)
class JvmWildcardSig:
    variance: str  # '*', '+', '-'
    bound: JvmTypeSig | None


@dataclass(frozen=True)
class JvmClassSig:
    internal_name: str
    type_args: tuple[JvmTypeSig, ...] = ()


JvmTypeSig = JvmPrimitiveSig | JvmArraySig | JvmTypeVarSig | JvmWildcardSig | JvmClassSig


@dataclass(frozen=True)
class JvmMethodSig:
    type_params: dict[str, tuple[JvmTypeSig, ...]]
    params: tuple[JvmTypeSig, ...]
    return_type: JvmTypeSig


class _JvmSignatureParser:
    """Recursive-descent parser for JVMS §4.7.9.1 generic Signature attributes."""

    def __init__(self, sig: str) -> None:
        self._sig = sig
        self._pos = 0
        self._len = len(sig)

    def _peek(self) -> str:
        if self._pos >= self._len:
            raise ValueError(f"Unexpected end of JVM signature: {self._sig!r}")
        return self._sig[self._pos]

    def _expect(self, ch: str) -> None:
        if self._peek() != ch:
            raise ValueError(f"Expected {ch!r} at {self._pos} in JVM signature {self._sig!r}")
        self._pos += 1

    def _read_identifier(self, stop_chars: str) -> str:
        start = self._pos
        while self._pos < self._len and self._sig[self._pos] not in stop_chars:
            self._pos += 1
        if self._pos == start:
            raise ValueError(f"Empty identifier at {start} in JVM signature {self._sig!r}")
        return self._sig[start : self._pos]

    def parse_type_parameters(self) -> dict[str, tuple[JvmTypeSig, ...]]:
        params: dict[str, tuple[JvmTypeSig, ...]] = {}
        if self._pos >= self._len or self._sig[self._pos] != "<":
            return params
        self._pos += 1
        while self._peek() != ">":
            name = self._read_identifier(":")
            bounds: list[JvmTypeSig] = []
            # ClassBound ::= ':' [ReferenceTypeSignature]
            self._expect(":")
            if self._pos < self._len and self._sig[self._pos] in "L[T":
                bounds.append(self.parse_reference_type())
            # {InterfaceBound} ::= {':' ReferenceTypeSignature}
            while self._pos < self._len and self._sig[self._pos] == ":":
                self._pos += 1
                bounds.append(self.parse_reference_type())
            params[name] = tuple(bounds)
        self._expect(">")
        return params

    def parse_type_arguments(self) -> tuple[JvmTypeSig, ...]:
        if self._pos >= self._len or self._sig[self._pos] != "<":
            return ()
        self._pos += 1
        args: list[JvmTypeSig] = []
        while self._peek() != ">":
            ch = self._peek()
            if ch == "*":
                self._pos += 1
                args.append(JvmWildcardSig("*", None))
            elif ch in "+-":
                self._pos += 1
                args.append(JvmWildcardSig(ch, self.parse_reference_type()))
            else:
                args.append(self.parse_reference_type())
        self._expect(">")
        return tuple(args)

    def parse_class_type(self) -> JvmClassSig:
        self._expect("L")
        internal_name = self._read_identifier("<;.")
        type_args = self.parse_type_arguments()
        while self._pos < self._len and self._sig[self._pos] == ".":
            self._pos += 1
            inner_name = self._read_identifier("<;.")
            internal_name = f"{internal_name}${inner_name}"
            type_args = self.parse_type_arguments()
        self._expect(";")
        return JvmClassSig(internal_name=internal_name, type_args=type_args)

    def parse_type_var(self) -> JvmTypeVarSig:
        self._expect("T")
        name = self._read_identifier(";")
        self._expect(";")
        return JvmTypeVarSig(name=name)

    def parse_reference_type(self) -> JvmTypeSig:
        ch = self._peek()
        if ch == "L":
            return self.parse_class_type()
        if ch == "T":
            return self.parse_type_var()
        if ch == "[":
            self._pos += 1
            return JvmArraySig(self.parse_java_type())
        raise ValueError(f"Unexpected reference type char {ch!r} at {self._pos} in {self._sig!r}")

    def parse_java_type(self) -> JvmTypeSig:
        ch = self._peek()
        if ch in "ZBSCIFJD":
            self._pos += 1
            return JvmPrimitiveSig(ch)
        return self.parse_reference_type()

    def parse_result(self) -> JvmTypeSig:
        if self._peek() == "V":
            self._pos += 1
            return JvmPrimitiveSig("V")
        return self.parse_java_type()

    def parse_method_signature(self) -> JvmMethodSig:
        type_params = self.parse_type_parameters()
        self._expect("(")
        params: list[JvmTypeSig] = []
        while self._peek() != ")":
            params.append(self.parse_java_type())
        self._expect(")")
        ret = self.parse_result()
        while self._pos < self._len and self._sig[self._pos] == "^":
            self._pos += 1
            if self._peek() == "T":
                self.parse_type_var()
            else:
                self.parse_class_type()
        if self._pos != self._len:
            raise ValueError(
                f"Trailing characters at {self._pos} in method signature {self._sig!r}"
            )
        return JvmMethodSig(type_params=type_params, params=tuple(params), return_type=ret)


def parse_class_type_params(sig: str | None) -> dict[str, tuple[JvmTypeSig, ...]]:
    """Parse formal class-level type parameters from a JVM ClassSignature, or ``{}`` if absent/malformed."""
    if not sig or not sig.startswith("<"):
        return {}
    try:
        return _JvmSignatureParser(sig).parse_type_parameters()
    except (ValueError, IndexError):
        return {}


def parse_field_signature(sig: str | None) -> JvmTypeSig | None:
    """Parse a JVM FieldSignature (or record component Signature), returning ``None`` if absent/malformed."""
    if not sig:
        return None
    try:
        parser = _JvmSignatureParser(sig)
        result = parser.parse_java_type()
        if parser._pos != parser._len:
            return None
        return result
    except (ValueError, IndexError):
        return None


def parse_method_signature(
    sig: str | None, expected_param_count: int | None = None
) -> JvmMethodSig | None:
    """Parse a JVM MethodSignature, returning ``None`` if absent, malformed, or arity-mismatched."""
    if not sig:
        return None
    try:
        parsed = _JvmSignatureParser(sig).parse_method_signature()
    except (ValueError, IndexError):
        return None
    if expected_param_count is not None and len(parsed.params) != expected_param_count:
        return None
    return parsed


@dataclass
class AdmittedMember:
    method_id: int
    owner_internal: str
    owner_binary: str
    owner_java: str
    owner_is_interface: bool
    name: str
    snake_name: str
    descriptor: str
    is_static: bool
    is_constructor: bool
    params: list[JvmType]
    param_names: list[str]
    return_type: JvmType
    requires_ui_thread: bool
    forbids_ui_thread: bool = False
    is_field_getter: bool = False
    is_read_only: bool = False
    param_type_descriptors: list[ResolvedTypeDescriptor] = field(default_factory=list)
    generic_params: tuple[JvmTypeSig, ...] | None = None
    generic_return_type: JvmTypeSig | None = None
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None
    deprecated: bool = False
    deprecated_since: str = ""
    deprecated_for_removal: bool = False

    def __post_init__(self) -> None:
        if not self.param_type_descriptors and self.params:
            self.param_type_descriptors = [ResolvedTypeDescriptor(p) for p in self.params]


@dataclass(frozen=True)
class AdmittedConstant:
    owner_internal: str
    name: str
    python_name: str
    descriptor: str
    jvm_type: JvmType
    literal_expr: str | None
    method_id: int | None
    generic_type: JvmTypeSig | None = None
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None
    deprecated: bool = False
    deprecated_since: str = ""
    deprecated_for_removal: bool = False


_EVENT_DELIVERY_DESCRIPTOR = "Ldev/turboism/sdk/event/TurboismEvent$Delivery;"
_EVENT_DELIVERY_MODE_DESCRIPTOR = "Ldev/turboism/sdk/event/TurboismEvent$DeliveryMode;"
_VALID_EVENT_DELIVERY_MODES: frozenset[str] = frozenset(
    {
        "ASYNC",
        "SYNCHRONOUS_OBSERVATION",
        "SYNCHRONOUS_LIFECYCLE_BARRIER",
        "SYNCHRONOUS_INTERCEPT",
    }
)


def _extract_event_delivery_mode(attributes: Attributes) -> str | None:
    """Return declared TurboismEvent.DeliveryMode constant name from bytecode annotations."""
    prefix = f"enum:{len(_EVENT_DELIVERY_MODE_DESCRIPTOR)}:{_EVENT_DELIVERY_MODE_DESCRIPTOR}:"
    for ann in attributes.visible_annotations:
        if ann.descriptor != _EVENT_DELIVERY_DESCRIPTOR:
            continue
        for attr_name, enc_val in ann.pairs:
            if attr_name == "value" and enc_val.startswith(prefix):
                rest = enc_val[len(prefix) :]
                const_name = (
                    decode_encoded_string(rest)
                    if rest.startswith("string:")
                    else rest.partition(":")[2]
                )
                if const_name in _VALID_EVENT_DELIVERY_MODES:
                    return const_name
                raise ValueError(f"Unsupported @TurboismEvent.Delivery value: {enc_val!r}")
    return None


def _extract_deprecation(attributes: Attributes) -> tuple[bool, str, bool]:
    """Return ``(is_deprecated, since, for_removal)`` from JVM bytecode annotations."""
    for ann in attributes.visible_annotations:
        if ann.descriptor != DEPRECATED_DESCRIPTOR:
            continue
        since = ""
        for_removal = False
        for attr_name, enc_val in ann.pairs:
            if attr_name == "since" and enc_val.startswith("string:"):
                since = decode_encoded_string(enc_val)
            elif attr_name == "forRemoval":
                for_removal = enc_val == "boolean:true"
        return True, since, for_removal
    return False, "", False


def _clean_deprecation_note(raw: str | None) -> str:
    if not raw:
        return ""
    return " ".join(str(raw).split())


def _format_deprecation_message(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    parts = [f"{symbol} is deprecated"]
    if since:
        parts.append(f"since {since}")
    if for_removal:
        parts.append("(scheduled for removal)")
    message = " ".join(parts) + "."
    if replacement:
        message = f"{message} {replacement}"
    return message


def _format_pyi_deprecated_decorator(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    msg = _format_deprecation_message(symbol, since, replacement, for_removal)
    return f"@deprecated({msg!r})"


def _jvm_type_to_overload_spec(jvm_type: JvmType) -> str | None:
    if jvm_type.array_dims == 1 and jvm_type.base_kind == "B":
        return "bytes"
    if jvm_type.array_dims > 0:
        return "seq"
    if jvm_type.base_kind == "Z":
        return "bool"
    if jvm_type.base_kind in ("B", "S", "I", "J"):
        return "int"
    if jvm_type.base_kind in ("F", "D"):
        return "float"
    if jvm_type.base_kind == "C":
        return "str"
    if jvm_type.base_kind == "L" and jvm_type.internal_name:
        cn = jvm_type.internal_name
        if cn in ("java/lang/String", "java/lang/CharSequence"):
            return "str"
        if cn in ("java/lang/Boolean",):
            return "bool"
        if cn in ("java/lang/Integer", "java/lang/Long", "java/lang/Short", "java/lang/Byte"):
            return "int"
        if cn in ("java/lang/Float", "java/lang/Double"):
            return "float"
        if cn in ("java/util/List", "java/util/Set", "java/util/Collection", "java/lang/Iterable"):
            return "seq"
        if cn == "java/util/Map":
            return "map"
        if cn.startswith(SDK_PREFIX):
            return cn.replace("/", ".")
    return None


def _format_warn_deprecated_call(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    args = [repr(symbol), repr(since), repr(replacement)]
    if for_removal:
        args.append("for_removal=True")
    args.append("stacklevel=3")
    return f"_warn_deprecated({', '.join(args)})"


def decode_constant_value(cp: ConstantPool, const_index: int, descriptor: str) -> str:
    tag, raw = cp.entry(const_index)
    if tag == 3:  # CONSTANT_Integer
        signed = raw - (1 << 32) if raw >= (1 << 31) else raw
        if descriptor == "Z":
            return "True" if signed != 0 else "False"
        if descriptor == "C":
            return repr(chr(raw & 0xFFFF))
        return str(signed)
    if tag == 4:  # CONSTANT_Float
        val = struct.unpack(">f", struct.pack(">I", raw))[0]
        if math.isnan(val):
            return 'float("nan")'
        if math.isinf(val):
            return 'float("inf")' if val > 0 else 'float("-inf")'
        return repr(val)
    if tag == 5:  # CONSTANT_Long
        signed = raw - (1 << 64) if raw >= (1 << 63) else raw
        return str(signed)
    if tag == 6:  # CONSTANT_Double
        val = struct.unpack(">d", struct.pack(">Q", raw))[0]
        if math.isnan(val):
            return 'float("nan")'
        if math.isinf(val):
            return 'float("inf")' if val > 0 else 'float("-inf")'
        return repr(val)
    if tag == 8:  # CONSTANT_String
        return repr(cp.utf(raw))
    raise ValueError(f"Unsupported ConstantValue pool tag {tag} for descriptor {descriptor}")


def is_globally_public(info: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    if not (info.effective_access & ACC_PUBLIC):
        return False
    cur = info.name
    while "$" in cur:
        cur = cur.rsplit("$", 1)[0]
        parent = by_name.get(cur)
        if parent is None or not (parent.effective_access & ACC_PUBLIC):
            return False
    return True


def is_admitted_class(info: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    if not info.name.startswith(SDK_PREFIX):
        return False
    if info.name.endswith("/package-info") or info.name.endswith("/module-info"):
        return False
    if any(info.name.startswith(p) for p in EXCLUDED_PREFIXES):
        return False
    if info.access & (ACC_SYNTHETIC | ACC_ANNOTATION):
        return False
    if not is_globally_public(info, by_name):
        return False
    if (
        info.is_record
        and info.name not in LEGACY_PYTHON_COMPAT_RECORDS
        and _record_contains_forbidden_param_type(info, by_name)
    ):
        return False
    return True


def _sig_contains_forbidden_param_type(
    sig_type: SigType,
    by_name: dict[str, ClassInfo],
    visited: set[str],
    *,
    allow_optional_leaf: bool = True,
) -> bool:
    if isinstance(sig_type, SigClass):
        if sig_type.internal_name in FORBIDDEN_PARAM_TYPES:
            return True
        if sig_type.internal_name == "java/util/Optional":
            for arg in sig_type.type_args:
                if (
                    allow_optional_leaf
                    and isinstance(arg, SigClass)
                    and arg.internal_name in FORBIDDEN_PARAM_TYPES
                    and not arg.type_args
                ):
                    continue
                if _sig_contains_forbidden_param_type(
                    arg, by_name, visited, allow_optional_leaf=allow_optional_leaf
                ):
                    return True
            return False
        for arg in sig_type.type_args:
            if _sig_contains_forbidden_param_type(
                arg, by_name, visited, allow_optional_leaf=allow_optional_leaf
            ):
                return True
        target = by_name.get(sig_type.internal_name)
        if target is not None and target.is_record:
            return _record_contains_forbidden_param_type(
                target, by_name, visited, allow_optional_leaf=allow_optional_leaf
            )
        return False
    if isinstance(sig_type, SigArray):
        return _sig_contains_forbidden_param_type(
            sig_type.component,
            by_name,
            visited,
            allow_optional_leaf=allow_optional_leaf,
        )
    if isinstance(sig_type, SigWildcard) and sig_type.bound is not None:
        return _sig_contains_forbidden_param_type(
            sig_type.bound, by_name, visited, allow_optional_leaf=allow_optional_leaf
        )
    return False


def _jvm_type_contains_forbidden_param_type(
    t: JvmType,
    by_name: dict[str, ClassInfo],
    visited: set[str],
    *,
    allow_optional_leaf: bool = True,
) -> bool:
    if t.base_kind == "L" and t.internal_name is not None:
        if t.internal_name in FORBIDDEN_PARAM_TYPES:
            return True
        target = by_name.get(t.internal_name)
        if target is not None and target.is_record:
            return _record_contains_forbidden_param_type(
                target, by_name, visited, allow_optional_leaf=allow_optional_leaf
            )
    return False


def _record_contains_forbidden_param_type(
    rc: ClassInfo,
    by_name: dict[str, ClassInfo],
    visited: set[str] | None = None,
    *,
    allow_optional_leaf: bool = True,
) -> bool:
    if visited is None:
        visited = set()
    if rc.name in visited:
        return False
    visited.add(rc.name)
    try:
        for comp in rc.attributes.record_components:
            t, _ = parse_type(comp.descriptor)
            if _jvm_type_contains_forbidden_param_type(
                t, by_name, visited, allow_optional_leaf=allow_optional_leaf
            ):
                return True
            if comp.attributes.signature:
                sig_type = parse_strict_field_signature(comp.attributes.signature)
                if _sig_contains_forbidden_param_type(
                    sig_type, by_name, visited, allow_optional_leaf=allow_optional_leaf
                ):
                    return True
        return False
    finally:
        visited.discard(rc.name)


def descriptor_allowed(desc: str, by_name: dict[str, ClassInfo]) -> bool:
    if any(tok in desc for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
        return False
    params, ret = (
        parse_method_descriptor(desc) if desc.startswith("(") else ([], parse_type(desc)[0])
    )
    for t in params:
        if _jvm_type_contains_forbidden_param_type(t, by_name, set()):
            return False
    for t in [*params, ret]:
        if (
            t.base_kind == "L"
            and t.internal_name is not None
            and t.internal_name.startswith(SDK_PREFIX)
        ):
            target = by_name.get(t.internal_name)
            if target is None or not is_admitted_class(target, by_name):
                return False
    return True


_FORBIDS_UI_THREAD_METHODS: frozenset[tuple[str, str]] = frozenset(
    {
        ("dev/turboism/sdk/cubism/model/CubismModel", "bakeMotionSync"),
        ("dev/turboism/sdk/cubism/model/CubismModel", "bakePhysics"),
    }
)


def method_forbids_ui_thread(
    owner_internal: str, method_name: str, is_static: bool, is_ctor: bool
) -> bool:
    if is_ctor or is_static:
        return False
    return (owner_internal, method_name) in _FORBIDS_UI_THREAD_METHODS


def method_requires_ui_thread(
    owner_internal: str, method_name: str, is_static: bool, is_ctor: bool
) -> bool:
    if is_ctor:
        return False
    if method_forbids_ui_thread(owner_internal, method_name, is_static, is_ctor):
        return False
    if is_static and method_name in (
        "unavailable",
        "of",
        "empty",
        "builder",
        "values",
        "valueOf",
        "fromId",
        "allow",
        "rejected",
        "acceptAll",
    ):
        return False
    # Value/metadata packages that are thread-safe without hopping to Swing EDT
    non_ui_prefixes = (
        "dev/turboism/sdk/geometry/",
        "dev/turboism/sdk/json/",
        "dev/turboism/sdk/io/",
        "dev/turboism/sdk/permission/",
        "dev/turboism/sdk/i18n/",
        "dev/turboism/sdk/storage/",
        "dev/turboism/sdk/config/",
        "dev/turboism/sdk/cubism/id/",
        "dev/turboism/sdk/cubism/event/",
    )
    if any(owner_internal.startswith(p) for p in non_ui_prefixes):
        return False
    # Cubism and UI authoring/query operations run safely on the Cubism UI thread
    return owner_internal.startswith(
        (
            "dev/turboism/sdk/cubism/",
            "dev/turboism/sdk/ui/",
            "dev/turboism/sdk/menu/",
            "dev/turboism/sdk/action/",
        )
    )


_MUTATING_VERBS = (
    "activate",
    "add",
    "adjust",
    "append",
    "apply",
    "assign",
    "attach",
    "autoCreate",
    "autoGenerate",
    "backup",
    "bake",
    "begin",
    "bind",
    "cancel",
    "capture",
    "change",
    "clear",
    "close",
    "commit",
    "configure",
    "connect",
    "contribute",
    "copy",
    "create",
    "delete",
    "deselect",
    "detach",
    "disable",
    "disconnect",
    "dispatch",
    "dispose",
    "duplicate",
    "edit",
    "emit",
    "enable",
    "end",
    "execute",
    "export",
    "fill",
    "flip",
    "flush",
    "focus",
    "hide",
    "import",
    "insert",
    "install",
    "invalidate",
    "invoke",
    "link",
    "load",
    "lock",
    "manage",
    "mark",
    "merge",
    "mirror",
    "modify",
    "move",
    "mutate",
    "notify",
    "offset",
    "open",
    "override",
    "paint",
    "participate",
    "paste",
    "pause",
    "perform",
    "pop",
    "post",
    "publish",
    "push",
    "put",
    "quantize",
    "rebind",
    "rebuild",
    "record",
    "redo",
    "refresh",
    "register",
    "release",
    "remove",
    "rename",
    "reparent",
    "replace",
    "request",
    "reset",
    "resize",
    "restore",
    "resume",
    "revert",
    "rollback",
    "rotate",
    "run",
    "save",
    "scale",
    "schedule",
    "select",
    "send",
    "set",
    "show",
    "split",
    "start",
    "stop",
    "store",
    "submit",
    "subscribe",
    "swap",
    "switch",
    "sync",
    "toggle",
    "transform",
    "translate",
    "trigger",
    "unbind",
    "undo",
    "uninstall",
    "unlink",
    "unlock",
    "unregister",
    "unsubscribe",
    "update",
    "upsert",
    "write",
)

_PURE_STATIC_FACTORIES = frozenset(
    {
        "unavailable",
        "of",
        "empty",
        "builder",
        "values",
        "valueOf",
        "fromId",
        "parseObject",
        "parseArray",
        "stringify",
        "bytes",
        "committed",
        "noChange",
        "rolledBack",
        "failed",
        "rejected",
        "rejectedStale",
        "readNBytes",
    }
)


DEFAULT_READ_ONLY_MANIFEST_PATH = (
    Path(__file__).resolve().parent / "python-sdk-read-only-manifest.json"
)
DEFAULT_STATIC_PERMISSION_MANIFEST_PATH = (
    Path(__file__).resolve().parent / "python-sdk-static-permission-manifest.json"
)
_UNPRIVILEGED_STATIC_PARAM_TYPES = frozenset(
    {
        "dev/turboism/sdk/action/ActionRegistry$ActionContext",
        "dev/turboism/sdk/cubism/model/AnimationKeyframe",
        "dev/turboism/sdk/diagnostics/DiagnosticReport",
        "dev/turboism/sdk/geometry/ConstrainedDelaunay$DomainFilter",
        "dev/turboism/sdk/hostread/AsyncHostReadValue",
        "dev/turboism/sdk/io/BoundedLineReader",
        "dev/turboism/sdk/plugin/CancellationToken",
        "dev/turboism/sdk/plugin/DisposableScope",
        "dev/turboism/sdk/plugin/PluginDescriptor",
        "dev/turboism/sdk/plugin/PluginLogger",
        "dev/turboism/sdk/plugin/PluginPaths",
        "dev/turboism/sdk/plugin/PluginPermission",
        "dev/turboism/sdk/plugin/Registration",
        "dev/turboism/sdk/ui/PanelView",
        "dev/turboism/sdk/ui/SelectionTableFooter",
        "dev/turboism/sdk/ui/UiInlineLabel",
        "dev/turboism/sdk/ui/UiInlineLabel$Run",
        "dev/turboism/sdk/ui/UiScheduler",
    }
)
_CUBISM_INTERNAL_PREFIX = "dev/turboism/sdk/cubism/"
_PURE_BUILDER_FORBIDDEN_PARAM_TYPES = frozenset(
    {
        "java/nio/file/Path",
        "java/io/File",
        "java/io/InputStream",
        "java/io/OutputStream",
        "dev/turboism/sdk/ui/UserFileHandle",
        "java/lang/Runnable",
        "java/util/concurrent/Callable",
    }
)
_PURE_BUILDER_FORBIDDEN_PARAM_PREFIXES = ("java/util/function/",)
_PURE_BUILDER_FORBIDDEN_RETURN_TYPES = frozenset(
    {
        "dev/turboism/sdk/plugin/Registration",
        "java/util/concurrent/CompletionStage",
        "java/util/concurrent/CompletableFuture",
    }
)
_CLOSABLE_INTERNAL_NAMES = frozenset({"java/lang/AutoCloseable", "java/io/Closeable"})


@dataclass(frozen=True)
class ReadOnlyManifest:
    """Declarative read-only classification manifest loaded from JSON."""

    by_owner_method: dict[tuple[str, str], bool]
    by_owner_method_descriptor: dict[tuple[str, str, str], bool]
    source_path: Path | None = None

    def lookup(
        self,
        owner_internal: str,
        method_name: str,
        descriptor: str | None = None,
    ) -> tuple[bool | None, tuple[str, str, str | None] | None]:
        if descriptor is not None:
            exact_key = (owner_internal, method_name, descriptor)
            if exact_key in self.by_owner_method_descriptor:
                return self.by_owner_method_descriptor[exact_key], exact_key
        base_key = (owner_internal, method_name)
        if base_key in self.by_owner_method:
            return self.by_owner_method[base_key], (owner_internal, method_name, None)
        return None, None

    def all_keys(self) -> set[tuple[str, str, str | None]]:
        keys: set[tuple[str, str, str | None]] = {
            (owner, method, None) for owner, method in self.by_owner_method
        }
        keys.update(self.by_owner_method_descriptor.keys())
        return keys


def load_read_only_manifest(
    path: Path = DEFAULT_READ_ONLY_MANIFEST_PATH,
) -> ReadOnlyManifest:
    """Load and validate a declarative JSON read-only classification manifest."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"Read-only manifest {path} must be a JSON object")
    if raw.get("schemaVersion") != 1:
        raise ValueError(
            f"Unsupported read-only manifest schemaVersion in {path}: {raw.get('schemaVersion')!r}"
        )
    entries = raw.get("entries")
    if not isinstance(entries, list):
        raise ValueError(f"Read-only manifest {path} must contain an 'entries' array")

    by_owner_method: dict[tuple[str, str], bool] = {}
    by_owner_method_descriptor: dict[tuple[str, str, str], bool] = {}

    for idx, entry in enumerate(entries):
        if not isinstance(entry, dict):
            raise ValueError(f"Manifest {path} entry #{idx} must be a JSON object")
        owner = entry.get("owner")
        method = entry.get("method")
        read_only = entry.get("readOnly")
        descriptor = entry.get("descriptor")
        if not isinstance(owner, str) or not owner:
            raise ValueError(f"Manifest {path} entry #{idx} has invalid 'owner': {owner!r}")
        if not isinstance(method, str) or not method:
            raise ValueError(f"Manifest {path} entry #{idx} has invalid 'method': {method!r}")
        if not isinstance(read_only, bool):
            raise ValueError(
                f"Manifest {path} entry #{idx} has non-boolean 'readOnly': {read_only!r}"
            )
        if descriptor is not None:
            if not isinstance(descriptor, str) or not descriptor.startswith("("):
                raise ValueError(
                    f"Manifest {path} entry #{idx} has invalid 'descriptor': {descriptor!r}"
                )
            exact_key = (owner, method, descriptor)
            if exact_key in by_owner_method_descriptor:
                raise ValueError(
                    f"Duplicate manifest entry in {path}: {owner}#{method}{descriptor}"
                )
            by_owner_method_descriptor[exact_key] = read_only
        else:
            base_key = (owner, method)
            if base_key in by_owner_method:
                raise ValueError(f"Duplicate manifest entry in {path}: {owner}#{method}")
            by_owner_method[base_key] = read_only

    for owner, method, descriptor in by_owner_method_descriptor:
        if (owner, method) in by_owner_method:
            raise ValueError(
                f"Ambiguous manifest entries in {path}: {owner}#{method} has both "
                f"descriptor-less and descriptor-specific ({descriptor}) entries"
            )

    return ReadOnlyManifest(
        by_owner_method=by_owner_method,
        by_owner_method_descriptor=by_owner_method_descriptor,
        source_path=path,
    )


@dataclass(frozen=True)
class StaticPermissionEntry:
    """One declarative static-method permission rule from JSON."""

    owner: str
    method: str
    arg_count: int | None
    required_all_permissions: tuple[str, ...]
    required_any_permissions: tuple[str, ...]
    deny_in_narrowed: bool
    read_only: bool


@dataclass(frozen=True)
class StaticPermissionManifest:
    """Declarative static-method permission manifest loaded from JSON."""

    by_owner_method: dict[tuple[str, str], StaticPermissionEntry]
    by_owner_method_arity: dict[tuple[str, str, int], StaticPermissionEntry]
    source_path: Path | None = None

    def lookup(
        self,
        owner_internal: str,
        method_name: str,
        arg_count: int,
    ) -> tuple[StaticPermissionEntry | None, tuple[str, str, int | None] | None]:
        exact_key = (owner_internal, method_name, arg_count)
        if exact_key in self.by_owner_method_arity:
            return self.by_owner_method_arity[exact_key], exact_key
        base_key = (owner_internal, method_name)
        if base_key in self.by_owner_method:
            return self.by_owner_method[base_key], (owner_internal, method_name, None)
        return None, None

    def all_keys(self) -> set[tuple[str, str, int | None]]:
        keys: set[tuple[str, str, int | None]] = {
            (owner, method, None) for owner, method in self.by_owner_method
        }
        keys.update(self.by_owner_method_arity.keys())
        return keys


def load_static_permission_manifest(
    path: Path = DEFAULT_STATIC_PERMISSION_MANIFEST_PATH,
) -> StaticPermissionManifest:
    """Load and validate a declarative JSON static-method permission manifest."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"Static permission manifest {path} must be a JSON object")
    if raw.get("schemaVersion") != 1:
        raise ValueError(
            f"Unsupported static permission manifest schemaVersion in {path}: "
            f"{raw.get('schemaVersion')!r}"
        )
    entries = raw.get("entries")
    if not isinstance(entries, list):
        raise ValueError(f"Static permission manifest {path} must contain an 'entries' array")

    by_owner_method: dict[tuple[str, str], StaticPermissionEntry] = {}
    by_owner_method_arity: dict[tuple[str, str, int], StaticPermissionEntry] = {}

    for idx, raw_entry in enumerate(entries):
        if not isinstance(raw_entry, dict):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} must be a JSON object"
            )
        owner = raw_entry.get("owner")
        method = raw_entry.get("method")
        if not isinstance(owner, str) or not owner.startswith("dev/turboism/sdk/"):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has invalid owner: {owner!r}"
            )
        if not isinstance(method, str) or not method:
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has invalid method: {method!r}"
            )
        arg_count = raw_entry.get("argCount")
        if arg_count is not None and (
            not isinstance(arg_count, int) or isinstance(arg_count, bool) or arg_count < 0
        ):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has invalid argCount: {arg_count!r}"
            )
        req_all = raw_entry.get("requiredAllPermissions", [])
        req_any = raw_entry.get("requiredAnyPermissions", [])
        deny_in_narrowed = raw_entry.get("denyInNarrowed", False)
        read_only = raw_entry.get("readOnly", True)
        if not isinstance(req_all, list) or not all(isinstance(p, str) and p for p in req_all):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has invalid requiredAllPermissions"
            )
        if not isinstance(req_any, list) or not all(isinstance(p, str) and p for p in req_any):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has invalid requiredAnyPermissions"
            )
        if not isinstance(deny_in_narrowed, bool):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has non-boolean denyInNarrowed"
            )
        if not isinstance(read_only, bool):
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} has non-boolean readOnly"
            )
        if not deny_in_narrowed and not req_all and not req_any:
            raise ValueError(
                f"Static permission manifest {path} entry #{idx} ({owner}#{method}) must declare "
                "requiredAllPermissions, requiredAnyPermissions, or denyInNarrowed=true"
            )
        parsed = StaticPermissionEntry(
            owner=owner,
            method=method,
            arg_count=arg_count,
            required_all_permissions=tuple(req_all),
            required_any_permissions=tuple(req_any),
            deny_in_narrowed=deny_in_narrowed,
            read_only=read_only,
        )
        if arg_count is not None:
            arity_key = (owner, method, arg_count)
            if arity_key in by_owner_method_arity:
                raise ValueError(
                    f"Duplicate static permission manifest entry for {owner}#{method}/{arg_count}"
                )
            by_owner_method_arity[arity_key] = parsed
        else:
            base_key = (owner, method)
            if base_key in by_owner_method:
                raise ValueError(f"Duplicate static permission manifest entry for {owner}#{method}")
            by_owner_method[base_key] = parsed

    return StaticPermissionManifest(
        by_owner_method=by_owner_method,
        by_owner_method_arity=by_owner_method_arity,
        source_path=path,
    )


def _is_throwable_class(cls: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    cur: ClassInfo | None = cls
    seen: set[str] = set()
    while cur is not None and cur.name not in seen:
        seen.add(cur.name)
        if cur.super_name in {
            "java/lang/Throwable",
            "java/lang/Exception",
            "java/lang/RuntimeException",
            "java/lang/Error",
        }:
            return True
        cur = by_name.get(cur.super_name) if cur.super_name else None
    return False


def _is_privileged_static_param_internal_name(
    internal_name: str,
    by_name: dict[str, ClassInfo],
) -> bool:
    if not internal_name.startswith("dev/turboism/sdk/"):
        return False
    if internal_name in _UNPRIVILEGED_STATIC_PARAM_TYPES:
        return False
    cls = by_name.get(internal_name)
    if cls is None:
        return False
    if cls.is_record or bool(cls.access & ACC_ENUM):
        return False
    if _is_throwable_class(cls, by_name):
        return False
    return True


def _member_privileged_param_types(
    member: AdmittedMember,
    by_name: dict[str, ClassInfo],
) -> list[str]:
    found: list[str] = []
    for ptype in member.params:
        base = ptype.internal_name if hasattr(ptype, "internal_name") else None
        if base and _is_privileged_static_param_internal_name(base, by_name):
            found.append(base)
    return found


def validate_static_permission_manifest(
    members: list[AdmittedMember],
    by_name: dict[str, ClassInfo],
    manifest: StaticPermissionManifest,
) -> None:
    """Validate that every privileged static method is declared and no manifest entries are stale."""
    matched_keys: set[tuple[str, str, int | None]] = set()
    unregistered: list[str] = []

    for m in members:
        if not m.is_static or m.is_field_getter:
            continue
        entry, matched_key = manifest.lookup(m.owner_internal, m.name, len(m.params))
        if matched_key is not None:
            matched_keys.add(matched_key)
        privileged_params = _member_privileged_param_types(m, by_name)
        if privileged_params and entry is None:
            unregistered.append(
                f"{m.owner_internal}#{m.name}{m.descriptor} (privileged params: {', '.join(privileged_params)})"
            )

    errors: list[str] = []
    stale_keys = sorted(
        manifest.all_keys() - matched_keys,
        key=lambda item: (item[0], item[1], -1 if item[2] is None else item[2]),
    )
    if stale_keys:
        formatted_stale = "\n".join(
            f"  - {owner}#{method}" + (f"/{arity}" if arity is not None else "")
            for owner, method, arity in stale_keys
        )
        errors.append(
            f"Stale entries in static permission manifest ({len(stale_keys)}):\n{formatted_stale}"
        )
    if unregistered:
        formatted_missing = "\n".join(f"  - {sig}" for sig in sorted(unregistered))
        errors.append(
            "Unregistered static SDK methods accepting privileged handle parameters "
            f"({len(unregistered)}):\n{formatted_missing}\n"
            "Register each method in scripts/python-sdk-static-permission-manifest.json."
        )
    if errors:
        raise ValueError("\n\n".join(errors))


_DEFAULT_READ_ONLY_MANIFEST = load_read_only_manifest(DEFAULT_READ_ONLY_MANIFEST_PATH)
_READ_ONLY_OVERRIDES = frozenset(
    key for key, value in _DEFAULT_READ_ONLY_MANIFEST.by_owner_method.items() if value
)
_MUTATING_OVERRIDES = frozenset(
    key for key, value in _DEFAULT_READ_ONLY_MANIFEST.by_owner_method.items() if not value
)

# Nested class names that were previously unique in a Python module and therefore
# emitted as top-level module aliases. Pinning preserves backward compatibility
# when a later SDK addition introduces another nested class with the same leaf name.
_LEGACY_NESTED_ALIAS_PINS: dict[tuple[str, str], str] = {
    ("cubism.event", "Kind"): "HistoryLifecycleEvent.Kind",
    ("cubism.model", "BindingSpec"): "AutoYure.BindingSpec",
    ("cubism.model", "MorphKey"): "ArtMeshAuthoringSnapshot.MorphKey",
}


def _starts_with_camel_verb(method_name: str, verb: str) -> bool:
    if method_name == verb:
        return True
    if method_name.startswith(verb) and len(method_name) > len(verb):
        return method_name[len(verb)].isupper()
    return False


def _is_closable_class(cls: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    """Return True when cls transitively implements ``AutoCloseable`` or ``Closeable``."""
    visited: set[str] = set()
    queue: list[str] = list(cls.interfaces)
    if cls.super_name:
        queue.append(cls.super_name)
    while queue:
        cur = queue.pop()
        if cur in visited:
            continue
        visited.add(cur)
        if cur in _CLOSABLE_INTERNAL_NAMES:
            return True
        info = by_name.get(cur)
        if info is not None:
            queue.extend(info.interfaces)
            if info.super_name:
                queue.append(info.super_name)
    return False


def _is_pure_memory_builder_class(cls: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    """Return True when cls is a concrete nested *Builder class that holds no closeable host session."""
    if not cls.name.endswith("$Builder"):
        return False
    if cls.is_record or (cls.access & (ACC_INTERFACE | ACC_ENUM)):
        return False
    return not _is_closable_class(cls, by_name)


def _is_pure_memory_builder_method(
    params: list[JvmType] | None,
    return_type: JvmType,
) -> bool:
    """Return True when a *Builder method performs no I/O, callbacks, or host registrations."""
    if return_type.base_kind == "V" and return_type.array_dims == 0:
        return False
    if (
        return_type.array_dims == 0
        and return_type.base_kind == "L"
        and return_type.internal_name in _PURE_BUILDER_FORBIDDEN_RETURN_TYPES
    ):
        return False
    if params:
        for param in params:
            if param.base_kind != "L" or not param.internal_name:
                continue
            if param.internal_name in _PURE_BUILDER_FORBIDDEN_PARAM_TYPES:
                return False
            if any(
                param.internal_name.startswith(prefix)
                for prefix in _PURE_BUILDER_FORBIDDEN_PARAM_PREFIXES
            ):
                return False
    return True


def classify_method_read_only(
    owner_internal: str,
    method_name: str,
    is_static: bool,
    is_ctor: bool,
    return_type: JvmType,
    owner_is_value_type: bool,
    *,
    descriptor: str | None = None,
    params: list[JvmType] | None = None,
    owner_is_pure_builder: bool = False,
    manifest: ReadOnlyManifest | None = None,
) -> tuple[bool, bool, tuple[str, str, str | None] | None]:
    """Classify member read-only status.

    Returns ``(is_read_only, explicitly_classified, matched_manifest_key)``.
    For ``dev/turboism/sdk/cubism/*`` members not covered by deterministic safe
    default rules or the declarative manifest, fails closed with
    ``(False, False, None)``.
    """
    active_manifest = manifest if manifest is not None else _DEFAULT_READ_ONLY_MANIFEST
    manifest_value, matched_key = active_manifest.lookup(owner_internal, method_name, descriptor)

    if is_ctor:
        return (
            not method_requires_ui_thread(owner_internal, method_name, is_static, is_ctor),
            True,
            matched_key,
        )
    if return_type.base_kind == "V" and return_type.array_dims == 0:
        return False, True, matched_key
    if manifest_value is not None:
        return manifest_value, True, matched_key
    if owner_is_value_type:
        return True, True, None
    if is_static and method_name in _PURE_STATIC_FACTORIES:
        return True, True, None
    if (
        return_type.array_dims == 0
        and return_type.base_kind == "L"
        and return_type.internal_name == "dev/turboism/sdk/plugin/Registration"
    ):
        return False, True, None
    if owner_is_pure_builder and _is_pure_memory_builder_method(params, return_type):
        return True, True, None
    if owner_internal.startswith(_CUBISM_INTERNAL_PREFIX):
        return False, False, None
    return (
        not any(_starts_with_camel_verb(method_name, verb) for verb in _MUTATING_VERBS),
        True,
        None,
    )


def method_is_read_only(
    owner_internal: str,
    method_name: str,
    is_static: bool,
    is_ctor: bool,
    return_type: JvmType,
    owner_is_value_type: bool,
    *,
    descriptor: str | None = None,
    params: list[JvmType] | None = None,
    owner_is_pure_builder: bool = False,
    manifest: ReadOnlyManifest | None = None,
) -> bool:
    """Classify whether an admitted SDK member is read-only (safe to execute live inside a transaction)."""
    is_ro, _classified, _matched = classify_method_read_only(
        owner_internal,
        method_name,
        is_static,
        is_ctor,
        return_type,
        owner_is_value_type,
        descriptor=descriptor,
        params=params,
        owner_is_pure_builder=owner_is_pure_builder,
        manifest=manifest,
    )
    return is_ro


def _return_type_binary(return_type: JvmType) -> str:
    if return_type.array_dims == 0 and return_type.base_kind == "L" and return_type.internal_name:
        return return_type.internal_name.replace("/", ".")
    return ""


def sanitize_param_names(
    method: MethodInfo,
    count: int,
    fallback_names: list[str] | None = None,
) -> list[str]:
    raw = [name for name, _acc in method.attributes.method_parameters]
    result: list[str] = []
    used: set[str] = {"self", "cls"}
    for idx in range(count):
        src_name: str | None = None
        if idx < len(raw) and raw[idx]:
            src_name = raw[idx]
        elif fallback_names and idx < len(fallback_names) and fallback_names[idx]:
            src_name = fallback_names[idx]
        candidate = to_snake_case(src_name) if src_name else f"arg_{idx}"
        if not candidate.isidentifier() or candidate in PYTHON_RESERVED or candidate in used:
            base = candidate if candidate.isidentifier() else f"arg_{idx}"
            candidate = f"{base}_{idx}"
            while candidate in used or candidate in PYTHON_RESERVED:
                candidate = f"{candidate}_"
        used.add(candidate)
        result.append(candidate)
    return result


def collect_sdk_model(
    sdk_input: Path,
    *,
    javadoc_catalog: dict[str, Any] | None = None,
    read_only_manifest: ReadOnlyManifest | Path | None = None,
    validate_manifest: bool = False,
) -> tuple[
    list[ClassInfo],
    list[AdmittedMember],
    dict[str, list[AdmittedConstant]],
    dict[str, ClassInfo],
]:
    if isinstance(read_only_manifest, Path):
        active_manifest = load_read_only_manifest(read_only_manifest)
    elif read_only_manifest is not None:
        active_manifest = read_only_manifest
    else:
        active_manifest = _DEFAULT_READ_ONLY_MANIFEST

    parsed_list, _sha, _size = load_parsed_classes(sdk_input, "dev.turboism.sdk")
    parsed_by_name = {p.info.name: p for p in parsed_list}
    by_name: dict[str, ClassInfo] = {p.info.name: p.info for p in parsed_list}
    admitted_classes = sorted(
        (info for info in by_name.values() if is_admitted_class(info, by_name)),
        key=lambda c: c.name,
    )

    members: list[AdmittedMember] = []
    constants_by_owner: dict[str, list[AdmittedConstant]] = defaultdict(list)
    matched_manifest_keys: set[tuple[str, str, str | None]] = set()
    unclassified_cubism: list[str] = []
    next_id = 0
    object_methods = {
        ("equals", "(Ljava/lang/Object;)Z"),
        ("hashCode", "()I"),
        ("toString", "()Ljava/lang/String;"),
    }

    for cls in admitted_classes:
        owner_binary = cls.name.replace("/", ".")
        owner_java = owner_binary.replace("$", ".")
        is_iface = bool(cls.access & ACC_INTERFACE)
        is_abstract_cls = bool(cls.access & ACC_ABSTRACT) and not is_iface
        owner_is_pure_builder = _is_pure_memory_builder_class(cls, by_name)
        class_type_env = resolve_class_type_env(cls, by_name)
        class_type_params = parse_class_type_params(cls.attributes.signature)

        for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
            if not (m.access & ACC_PUBLIC):
                continue
            if m.access & (ACC_BRIDGE | ACC_SYNTHETIC):
                continue
            if m.name == "<clinit>":
                continue
            is_ctor = m.name == "<init>"
            if is_ctor and (is_iface or is_abstract_cls or (cls.access & ACC_ENUM)):
                continue
            if (m.name, m.descriptor) in object_methods and cls.is_record:
                continue
            if not descriptor_allowed(m.descriptor, by_name):
                continue
            params, ret = parse_method_descriptor(m.descriptor)
            if m.attributes.signature:
                m_tparams, sig_params, sig_ret, sig_throws = parse_strict_method_signature(
                    m.attributes.signature
                )
                if len(sig_params) != len(params):
                    raise ValueError(
                        f"Signature parameter count mismatch on {cls.name}.{m.name}{m.descriptor}: "
                        f"signature '{m.attributes.signature}' has {len(sig_params)} params"
                    )
                if not signature_types_allowed(
                    [*sig_params, sig_ret, *sig_throws],
                    m_tparams,
                    by_name,
                ):
                    continue
                if any(_sig_contains_forbidden_param_type(sp, by_name, set()) for sp in sig_params):
                    continue
                method_type_env = {**class_type_env, **m_tparams}
                param_type_descriptors = [
                    resolve_sig_type(sp, method_type_env, by_name=by_name) for sp in sig_params
                ]
            else:
                param_type_descriptors = [ResolvedTypeDescriptor(p) for p in params]
            method_sig = parse_method_signature(
                m.attributes.signature, expected_param_count=len(params)
            )
            merged_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None
            if class_type_params or (method_sig is not None and method_sig.type_params):
                merged_bounds = {
                    **class_type_params,
                    **(method_sig.type_params if method_sig else {}),
                }
            is_static = bool(m.access & ACC_STATIC)
            fallback_param_names: list[str] | None = None
            if params and javadoc_catalog is not None:
                has_all_bytecode_names = len(m.attributes.method_parameters) >= len(params) and all(
                    name for name, _acc in m.attributes.method_parameters[: len(params)]
                )
                if not has_all_bytecode_names:
                    doc_entry = _lookup_method_doc_for_sig(
                        owner_internal=cls.name,
                        java_name="<init>" if is_ctor else m.name,
                        params=params,
                        param_names=[],
                        is_constructor=is_ctor,
                        class_by_name=by_name,
                        javadoc_catalog=javadoc_catalog,
                    )
                    if doc_entry is not None:
                        doc_pnames = doc_entry.get("paramNames")
                        if isinstance(doc_pnames, list) and len(doc_pnames) == len(params):
                            fallback_param_names = [str(n) for n in doc_pnames]
            p_names = sanitize_param_names(m, len(params), fallback_names=fallback_param_names)
            snake = "__init__" if is_ctor else to_snake_case(m.name)
            owner_is_value = cls.is_record or bool(cls.access & ACC_ENUM)
            forbids_ui_thread = (
                False
                if owner_is_value
                else method_forbids_ui_thread(cls.name, m.name, is_static, is_ctor)
            )
            ui_thread = (
                False
                if (owner_is_value or forbids_ui_thread)
                else method_requires_ui_thread(cls.name, m.name, is_static, is_ctor)
            )
            read_only, explicitly_classified, matched_key = classify_method_read_only(
                cls.name,
                m.name,
                is_static,
                is_ctor,
                ret,
                owner_is_value,
                descriptor=m.descriptor,
                params=params,
                owner_is_pure_builder=owner_is_pure_builder,
                manifest=active_manifest,
            )
            if matched_key is not None:
                matched_manifest_keys.add(matched_key)
            if not explicitly_classified:
                unclassified_cubism.append(f"{cls.name}#{m.name}{m.descriptor}")
            m_dep, m_dep_since, m_dep_for_removal = _extract_deprecation(m.attributes)
            members.append(
                AdmittedMember(
                    method_id=next_id,
                    owner_internal=cls.name,
                    owner_binary=owner_binary,
                    owner_java=owner_java,
                    owner_is_interface=is_iface,
                    name=m.name,
                    snake_name=snake,
                    descriptor=m.descriptor,
                    is_static=is_static,
                    is_constructor=is_ctor,
                    params=params,
                    param_names=p_names,
                    return_type=ret,
                    requires_ui_thread=ui_thread,
                    forbids_ui_thread=forbids_ui_thread,
                    is_read_only=read_only,
                    param_type_descriptors=param_type_descriptors,
                    generic_params=method_sig.params if method_sig is not None else None,
                    generic_return_type=method_sig.return_type if method_sig is not None else None,
                    type_var_bounds=merged_bounds,
                    deprecated=m_dep,
                    deprecated_since=m_dep_since,
                    deprecated_for_removal=m_dep_for_removal,
                )
            )
            next_id += 1

        cp = parsed_by_name[cls.name].cp
        for f in sorted(cls.fields, key=lambda item: (item.declaration_index, item.name)):
            if not ((f.access & ACC_PUBLIC) and (f.access & ACC_STATIC) and (f.access & ACC_FINAL)):
                continue
            if f.access & (ACC_ENUM | ACC_SYNTHETIC):
                continue
            if not descriptor_allowed(f.descriptor, by_name):
                continue
            py_name = f.name + "_" if f.name in PYTHON_RESERVED else f.name
            ftype, _ = parse_type(f.descriptor)
            f_generic = parse_field_signature(f.attributes.signature)
            f_bounds = class_type_params or None
            f_dep, f_dep_since, f_dep_for_removal = _extract_deprecation(f.attributes)
            if f.attributes.constant_index is not None:
                literal_expr = decode_constant_value(cp, f.attributes.constant_index, f.descriptor)
                constants_by_owner[cls.name].append(
                    AdmittedConstant(
                        owner_internal=cls.name,
                        name=f.name,
                        python_name=py_name,
                        descriptor=f.descriptor,
                        jvm_type=ftype,
                        literal_expr=literal_expr,
                        method_id=None,
                        generic_type=f_generic,
                        type_var_bounds=f_bounds,
                        deprecated=f_dep,
                        deprecated_since=f_dep_since,
                        deprecated_for_removal=f_dep_for_removal,
                    )
                )
            else:
                field_method_id = next_id
                next_id += 1
                members.append(
                    AdmittedMember(
                        method_id=field_method_id,
                        owner_internal=cls.name,
                        owner_binary=owner_binary,
                        owner_java=owner_java,
                        owner_is_interface=is_iface,
                        name=f.name,
                        snake_name=py_name,
                        descriptor=f.descriptor,
                        is_static=True,
                        is_constructor=False,
                        params=[],
                        param_names=[],
                        return_type=ftype,
                        requires_ui_thread=False,
                        is_field_getter=True,
                        is_read_only=True,
                        generic_return_type=f_generic,
                        type_var_bounds=f_bounds,
                        deprecated=f_dep,
                        deprecated_since=f_dep_since,
                        deprecated_for_removal=f_dep_for_removal,
                    )
                )
                constants_by_owner[cls.name].append(
                    AdmittedConstant(
                        owner_internal=cls.name,
                        name=f.name,
                        python_name=py_name,
                        descriptor=f.descriptor,
                        jvm_type=ftype,
                        literal_expr=None,
                        method_id=field_method_id,
                        generic_type=f_generic,
                        type_var_bounds=f_bounds,
                        deprecated=f_dep,
                        deprecated_since=f_dep_since,
                        deprecated_for_removal=f_dep_for_removal,
                    )
                )

    if validate_manifest:
        errors: list[str] = []
        stale_keys = sorted(
            active_manifest.all_keys() - matched_manifest_keys,
            key=lambda item: (item[0], item[1], item[2] or ""),
        )
        if stale_keys:
            formatted_stale = "\n".join(
                f"  - {owner}#{method}{desc or ''}" for owner, method, desc in stale_keys
            )
            errors.append(
                f"Stale entries in read-only manifest ({len(stale_keys)}):\n{formatted_stale}"
            )
        if unclassified_cubism:
            formatted_unclassified = "\n".join(f"  - {sig}" for sig in sorted(unclassified_cubism))
            errors.append(
                "Unclassified non-void dev.turboism.sdk.cubism.* methods not covered by "
                f"safe default rules or read-only manifest ({len(unclassified_cubism)}):\n"
                f"{formatted_unclassified}\n"
                "Verify Java runtime permission checks (require*Read vs require*Write) and "
                "register each method in scripts/python-sdk-read-only-manifest.json."
            )
        if errors:
            raise ValueError("\n\n".join(errors))

    return admitted_classes, members, constants_by_owner, by_name


def canonical_member_key(member: AdmittedMember) -> str:
    """Return the canonical signature key for one admitted SDK callable or static field getter."""
    kind = "F" if member.is_field_getter else "M"
    return f"{member.owner_binary}#{member.name}:{member.descriptor}:{kind}"


def compute_dispatch_table_hash(members: list[AdmittedMember]) -> str:
    """Compute a deterministic SHA-256 hex digest over the ordered canonical member keys."""
    import hashlib

    payload = "\n".join(canonical_member_key(m) for m in members).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


#: Line budget for one generated dispatch class. ``javac`` caps a class constant pool at 65_534
#: entries (`too many constants`) and the emitted tables cost roughly one pool entry per line, so
#: bounded companion classes keep every generated class around 12k entries with room to grow.
JAVA_COMPANION_LINE_BUDGET = 12_000

#: Exact prefix every emitted dispatch helper method declaration starts with.
_JAVA_HELPER_DECLARATION = "    private static "

#: Primary dispatcher state that relocated helper families still read, qualified when moving them.
JAVA_COMPANION_BORROWED_STATE = ("TYPE_DESCRIPTORS",)


def split_java_helper_methods(block: list[str]) -> list[list[str]]:
    """Split emitted class-body lines into one block per generated helper method."""
    methods: list[list[str]] = []
    for line in block:
        if line.startswith(_JAVA_HELPER_DECLARATION):
            methods.append([line])
        elif methods:
            methods[-1].append(line)
        else:
            raise ValueError(f"Generated helper body starts without a declaration: {line!r}")
    return methods


def java_helper_method_name(method: list[str]) -> str:
    """Return the declared name of one emitted generated helper method."""
    match = re.match(r"    private static [\w.\[\]<>$,? ]+?(\w+)\(", method[0])
    if match is None:
        raise ValueError(f"Cannot parse a generated helper declaration: {method[0]!r}")
    return match.group(1)


def render_java_dispatcher(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    output_file: Path,
) -> None:
    CHUNK_SIZE = 200
    table_hash = compute_dispatch_table_hash(members)
    lines: list[str] = []
    # The generated tables and dispatch case bodies cost about one constant-pool entry per emitted
    # line, and one class cannot exceed 65_534 entries. Bulky helper families are therefore emitted
    # into bounded companion classes in this same file: each class keeps its own pool, the split
    # follows the SDK surface automatically, and the public dispatcher entry points stay unchanged.
    companions: list[list[str]] = []
    companion_by_method: dict[str, str] = {}
    companion_family = ""

    def detach(start: int) -> list[str]:
        """Cut the lines emitted since ``start`` out of the primary dispatcher body."""
        block = lines[start:]
        del lines[start:]
        return block

    def adopt(family: str, block: list[str]) -> None:
        """Move one emitted helper family into line-bounded companion classes."""
        nonlocal companion_family
        for method in split_java_helper_methods(block):
            name = java_helper_method_name(method)
            method[0] = method[0].replace(_JAVA_HELPER_DECLARATION, "    static ", 1)
            for index, line in enumerate(method):
                for state in JAVA_COMPANION_BORROWED_STATE:
                    line = line.replace(state + "[", "GeneratedSdkDispatcher." + state + "[")
                method[index] = line
            if (
                not companions
                or family != companion_family
                or len(companions[-1]) + len(method) > JAVA_COMPANION_LINE_BUDGET
            ):
                companions.append([])
                companion_family = family
            companions[-1].extend(method)
            companion_by_method[name] = f"GeneratedSdkDispatcherCompanion{len(companions) - 1}"

    lines.append("package dev.turboism.script.gateway;")
    lines.append("")
    lines.append("import java.util.Arrays;")
    lines.append("import java.util.LinkedHashMap;")
    lines.append("import java.util.List;")
    lines.append("import java.util.Map;")
    lines.append("import java.util.Objects;")
    lines.append("")
    lines.append("/**")
    lines.append(" * Generated overload candidate carried by the dispatch index tables.")
    lines.append(" */")
    lines.append("record Candidate(int methodId, Class<?>[] paramTypes) {}")
    lines.append("")
    lines.append("/**")
    lines.append(
        " * Build-time generated zero-reflection static dispatch table for the public {@code :sdk} surface."
    )
    lines.append(" */")
    lines.append('@SuppressWarnings({"unchecked", "rawtypes", "deprecation", "removal"})')
    lines.append("public final class GeneratedSdkDispatcher implements SdkDispatchTable {")
    lines.append("")
    lines.append("    /** Shared stateless singleton dispatcher. */")
    lines.append(
        "    public static final GeneratedSdkDispatcher INSTANCE = new GeneratedSdkDispatcher();"
    )
    lines.append("")
    lines.append("    /** Total admitted SDK callable members. */")
    lines.append(f"    public static final int MEMBER_COUNT = {len(members)};")
    lines.append("")
    lines.append(
        "    /** Deterministic SHA-256 hex digest of the ordered canonical member keys. */"
    )
    lines.append(f'    public static final String TABLE_HASH = "{table_hash}";')
    lines.append("")
    admitted_by_name = {c.name: c for c in admitted_classes}
    record_classes = [
        c
        for c in admitted_classes
        if c.is_record and descriptor_allowed_for_record(c, admitted_classes)
    ]

    # Pre-resolve record component descriptors and deduplicate all parameterized SdkTypeDescriptors
    record_comp_descriptors: dict[str, list[ResolvedTypeDescriptor]] = {}
    descriptor_index: dict[ResolvedTypeDescriptor, int] = {}
    ordered_descriptors: list[ResolvedTypeDescriptor] = []

    def register_descriptor(desc: ResolvedTypeDescriptor) -> int:
        existing = descriptor_index.get(desc)
        if existing is not None:
            return existing
        idx = len(ordered_descriptors)
        descriptor_index[desc] = idx
        ordered_descriptors.append(desc)
        return idx

    for m in members:
        for p_desc in m.param_type_descriptors:
            if p_desc.is_parameterized:
                register_descriptor(p_desc)

    for rc in record_classes:
        rc_type_env = resolve_class_type_env(rc, admitted_by_name)
        resolved_comps: list[ResolvedTypeDescriptor] = []
        for comp in rc.attributes.record_components:
            if comp.attributes.signature:
                comp_desc = resolve_sig_type(
                    parse_strict_field_signature(comp.attributes.signature),
                    rc_type_env,
                    by_name=admitted_by_name,
                )
            else:
                t, _ = parse_type(comp.descriptor)
                comp_desc = ResolvedTypeDescriptor(t)
            if comp_desc.is_parameterized:
                register_descriptor(comp_desc)
            resolved_comps.append(comp_desc)
        record_comp_descriptors[rc.name] = resolved_comps

    lines.append(
        "    private static final Map<String, Candidate[]> OVERLOAD_INDEX = buildOverloadIndex();"
    )
    lines.append(
        "    private static final Map<String, Integer> SIGNATURE_INDEX = buildSignatureIndex();"
    )
    lines.append("    private static final Map<String, Class<?>> SDK_CLASSES = buildClassIndex();")
    lines.append("    static final SdkTypeDescriptor[] TYPE_DESCRIPTORS = buildTypeDescriptors();")
    lines.append("")
    lines.append("    private GeneratedSdkDispatcher() {}")
    lines.append("")

    DESC_CHUNK = 200
    num_desc_chunks = (len(ordered_descriptors) + DESC_CHUNK - 1) // DESC_CHUNK
    lines.append("    private static SdkTypeDescriptor[] buildTypeDescriptors() {")
    lines.append(
        f"        final SdkTypeDescriptor[] descriptors = new SdkTypeDescriptor[{len(ordered_descriptors)}];"
    )
    for idx in range(num_desc_chunks):
        lines.append(f"        populateTypeDescriptors{idx}(descriptors);")
    lines.append("        return descriptors;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_desc_chunks):
        sub = ordered_descriptors[idx * DESC_CHUNK : (idx + 1) * DESC_CHUNK]
        lines.append(
            f"    private static void populateTypeDescriptors{idx}(final SdkTypeDescriptor[] descriptors) {{"
        )
        for offset, desc in enumerate(sub):
            tid = idx * DESC_CHUNK + offset
            lines.append(f"        descriptors[{tid}] = {render_type_descriptor_expr(desc)};")
        lines.append("    }")
        lines.append("")
    adopt("type-descriptors", detach(companion_start))

    # invoke(...) router
    lines.append("    @Override")
    lines.append("    public Object invoke(")
    lines.append("            final int methodId,")
    lines.append("            final Object receiver,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge)")
    lines.append("            throws Exception {")
    lines.append('        Objects.requireNonNull(args, "args");')
    lines.append('        Objects.requireNonNull(bridge, "bridge");')
    if not members:
        lines.append(
            '        throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
    else:
        lines.append(f"        switch (methodId / {CHUNK_SIZE}) {{")
        num_chunks = (len(members) + CHUNK_SIZE - 1) // CHUNK_SIZE
        for chunk_idx in range(num_chunks):
            lines.append(f"            case {chunk_idx} -> {{")
            lines.append(
                f"                return invokeChunk{chunk_idx}(methodId, receiver, args, bridge);"
            )
            lines.append("            }")
        lines.append(
            '            default -> throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
        lines.append("        }")
    lines.append("    }")
    lines.append("")

    # Chunk methods
    companion_start = len(lines)
    for chunk_idx in range((len(members) + CHUNK_SIZE - 1) // CHUNK_SIZE):
        slice_members = members[chunk_idx * CHUNK_SIZE : (chunk_idx + 1) * CHUNK_SIZE]
        lines.append(f"    private static Object invokeChunk{chunk_idx}(")
        lines.append("            final int methodId,")
        lines.append("            final Object receiver,")
        lines.append("            final Object[] args,")
        lines.append("            final SdkValueBridge bridge)")
        lines.append("            throws Exception {")
        lines.append("        switch (methodId) {")
        for m in slice_members:
            lines.append(f"            case {m.method_id} -> {{")
            arg_exprs: list[str] = []
            for p_idx, p_type in enumerate(m.params):
                p_desc = m.param_type_descriptors[p_idx]
                if p_desc.is_parameterized:
                    tid = descriptor_index[p_desc]
                    arg_exprs.append(
                        f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], TYPE_DESCRIPTORS[{tid}])"
                    )
                elif p_type.array_dims == 0 and p_type.base_kind in "ZBSCIJFD":
                    arg_exprs.append(
                        f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], {p_type.java_boxed_name}.class)"
                    )
                else:
                    arg_exprs.append(f"bridge.fromWire(args[{p_idx}], {p_type.java_class_literal})")
            joined_args = ", ".join(arg_exprs)
            if m.is_field_getter:
                call_expr = f"{m.owner_java}.{m.name}"
            elif m.is_constructor:
                call_expr = f"new {m.owner_java}({joined_args})"
            elif m.is_static:
                call_expr = f"{m.owner_java}.{m.name}({joined_args})"
            else:
                call_expr = f'(({m.owner_java}) Objects.requireNonNull(receiver, "receiver")).{m.name}({joined_args})'

            # Handle EventSubscriberHandler#handle throwing Throwable
            throws_throwable = (
                m.owner_internal == "dev/turboism/sdk/event/EventSubscriberHandler"
                and m.name == "handle"
            )
            if throws_throwable:
                lines.append("                try {")
                if m.return_type.base_kind == "V" and m.return_type.array_dims == 0:
                    lines.append(f"                    {call_expr};")
                    lines.append("                    return null;")
                else:
                    lines.append(f"                    return {call_expr};")
                lines.append("                } catch (ThreadDeath | VirtualMachineError fatal) {")
                lines.append("                    throw fatal;")
                lines.append("                } catch (Throwable failure) {")
                lines.append("                    if (failure instanceof Exception ex) {")
                lines.append("                        throw ex;")
                lines.append("                    }")
                lines.append("                    throw new RuntimeException(failure);")
                lines.append("                }")
            else:
                if (
                    not m.is_constructor
                    and m.return_type.base_kind == "V"
                    and m.return_type.array_dims == 0
                ):
                    lines.append(f"                {call_expr};")
                    lines.append("                return null;")
                else:
                    lines.append(f"                return {call_expr};")
            lines.append("            }")
        lines.append(
            '            default -> throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
        lines.append("        }")
        lines.append("    }")
        lines.append("")
    adopt("invoke-chunks", detach(companion_start))

    # requiresUiThread bitset
    words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if m.requires_ui_thread:
            words[m.method_id // 64] |= 1 << (m.method_id % 64)
    word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L"
        if w < (1 << 63)
        else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in words
    )
    lines.append(
        f"    private static final long[] UI_THREAD_BITS = new long[] {{{word_literals}}};"
    )
    lines.append("")
    lines.append("    @Override")
    lines.append("    public boolean requiresUiThread(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append("        return (UI_THREAD_BITS[methodId >>> 6] & (1L << (methodId & 63))) != 0L;")
    lines.append("    }")
    lines.append("")

    # forbidsUiThread bitset
    forbid_words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if m.forbids_ui_thread:
            forbid_words[m.method_id // 64] |= 1 << (m.method_id % 64)
    forbid_word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L"
        if w < (1 << 63)
        else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in forbid_words
    )
    lines.append(
        f"    private static final long[] FORBIDS_UI_THREAD_BITS = new long[] {{{forbid_word_literals}}};"
    )
    lines.append("")
    lines.append("    @Override")
    lines.append("    public boolean forbidsUiThread(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append(
        "        return (FORBIDS_UI_THREAD_BITS[methodId >>> 6] & (1L << (methodId & 63))) != 0L;"
    )
    lines.append("    }")
    lines.append("")

    # isReadOnly bitset
    ro_words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if m.is_read_only:
            ro_words[m.method_id // 64] |= 1 << (m.method_id % 64)
    ro_word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L"
        if w < (1 << 63)
        else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in ro_words
    )
    lines.append(
        f"    private static final long[] READ_ONLY_BITS = new long[] {{{ro_word_literals}}};"
    )
    lines.append("")
    lines.append("    @Override")
    lines.append("    public boolean isReadOnly(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append("        return (READ_ONLY_BITS[methodId >>> 6] & (1L << (methodId & 63))) != 0L;")
    lines.append("    }")
    lines.append("")

    # isStaticCall bitset
    static_words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if m.is_static:
            static_words[m.method_id // 64] |= 1 << (m.method_id % 64)
    static_word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L"
        if w < (1 << 63)
        else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in static_words
    )
    lines.append(
        f"    private static final long[] STATIC_CALL_BITS = new long[] {{{static_word_literals}}};"
    )
    lines.append("")
    lines.append("    @Override")
    lines.append("    public boolean isStaticCall(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append(
        "        return (STATIC_CALL_BITS[methodId >>> 6] & (1L << (methodId & 63))) != 0L;"
    )
    lines.append("    }")
    lines.append("")
    NAME_CHUNK = 500
    num_name_chunks = (len(members) + NAME_CHUNK - 1) // NAME_CHUNK
    lines.append("    private static final String[] MEMBER_NAMES = buildMemberNames();")
    lines.append("")
    lines.append("    private static String[] buildMemberNames() {")
    lines.append("        final String[] names = new String[MEMBER_COUNT];")
    for idx in range(num_name_chunks):
        lines.append(f"        populateMemberNames{idx}(names);")
    lines.append("        return names;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_name_chunks):
        sub = members[idx * NAME_CHUNK : (idx + 1) * NAME_CHUNK]
        lines.append(f"    private static void populateMemberNames{idx}(final String[] names) {{")
        for m in sub:
            lines.append(f'        names[{m.method_id}] = "{m.name}";')
        lines.append("    }")
        lines.append("")
    adopt("member-names", detach(companion_start))
    lines.append("    @Override")
    lines.append("    public String memberName(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append('            return "";')
    lines.append("        }")
    lines.append("        return MEMBER_NAMES[methodId];")
    lines.append("    }")
    lines.append("")
    lines.append("    private static final String[] OWNER_BINARY_NAMES = buildOwnerBinaryNames();")
    lines.append("")
    lines.append("    private static String[] buildOwnerBinaryNames() {")
    lines.append("        final String[] owners = new String[MEMBER_COUNT];")
    for idx in range(num_name_chunks):
        lines.append(f"        populateOwnerBinaryNames{idx}(owners);")
    lines.append("        return owners;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_name_chunks):
        sub = members[idx * NAME_CHUNK : (idx + 1) * NAME_CHUNK]
        lines.append(
            f"    private static void populateOwnerBinaryNames{idx}(final String[] owners) {{"
        )
        for m in sub:
            lines.append(f'        owners[{m.method_id}] = "{m.owner_binary}";')
        lines.append("    }")
        lines.append("")
    adopt("owner-binary-names", detach(companion_start))
    lines.append("    @Override")
    lines.append("    public String ownerBinaryName(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append('            return "";')
    lines.append("        }")
    lines.append("        return OWNER_BINARY_NAMES[methodId];")
    lines.append("    }")
    lines.append("")

    # Overload resolution
    lines.append("    @Override")
    lines.append("    public int resolveMethodId(")
    lines.append("            final String ownerBinaryName,")
    lines.append("            final String memberName,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge) {")
    lines.append(
        '        final Candidate[] candidates = OVERLOAD_INDEX.get(ownerBinaryName + "#" + memberName + "/" + args.length);'
    )
    lines.append("        if (candidates == null || candidates.length == 0) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        if (candidates.length == 1) {")
    lines.append("            return candidates[0].methodId();")
    lines.append("        }")
    lines.append("        int bestId = -1;")
    lines.append("        int bestScore = -1;")
    lines.append("        for (Candidate candidate : candidates) {")
    lines.append("            int total = 0;")
    lines.append("            boolean ok = true;")
    lines.append("            final Class<?>[] types = candidate.paramTypes();")
    lines.append("            for (int i = 0; i < types.length; i++) {")
    lines.append("                final int score = bridge.compatibilityScore(args[i], types[i]);")
    lines.append("                if (score < 0) {")
    lines.append("                    ok = false;")
    lines.append("                    break;")
    lines.append("                }")
    lines.append("                total += score;")
    lines.append("            }")
    lines.append("            if (ok && total > bestScore) {")
    lines.append("                bestScore = total;")
    lines.append("                bestId = candidate.methodId();")
    lines.append("            }")
    lines.append("        }")
    lines.append("        return bestId;")
    lines.append("    }")
    lines.append("")
    lines.append("    @Override")
    lines.append("    public int resolveMethodId(")
    lines.append("            final String ownerBinaryName,")
    lines.append("            final String memberName,")
    lines.append("            final Class<?>... parameterTypes) {")
    lines.append(
        "        if (ownerBinaryName == null || memberName == null || parameterTypes == null) {"
    )
    lines.append("            return -1;")
    lines.append("        }")
    lines.append(
        '        final Candidate[] candidates = OVERLOAD_INDEX.get(ownerBinaryName + "#" + memberName + "/" + parameterTypes.length);'
    )
    lines.append("        if (candidates == null) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        for (Candidate candidate : candidates) {")
    lines.append("            if (Arrays.equals(candidate.paramTypes(), parameterTypes)) {")
    lines.append("                return candidate.methodId();")
    lines.append("            }")
    lines.append("        }")
    lines.append("        return -1;")
    lines.append("    }")
    lines.append("")

    # Group overloads into chunks so no method exceeds JVM bytecode 64KB limit
    grouped: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        if m.is_field_getter:
            continue
        key = f"{m.owner_binary}#{m.name}/{len(m.params)}"
        grouped[key].append(m)
    grouped_items = sorted(grouped.items())
    INDEX_CHUNK = 250
    num_idx_chunks = (len(grouped_items) + INDEX_CHUNK - 1) // INDEX_CHUNK
    lines.append("    private static Map<String, Candidate[]> buildOverloadIndex() {")
    lines.append(
        f"        final Map<String, Candidate[]> map = new LinkedHashMap<>({len(grouped_items) * 2 + 16});"
    )
    for idx in range(num_idx_chunks):
        lines.append(f"        populateOverloadChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_idx_chunks):
        sub = grouped_items[idx * INDEX_CHUNK : (idx + 1) * INDEX_CHUNK]
        lines.append(
            f"    private static void populateOverloadChunk{idx}(final Map<String, Candidate[]> map) {{"
        )
        for key, cand_list in sub:
            cands_src = ", ".join(
                f"new Candidate({c.method_id}, new Class<?>[] {{{', '.join(p.java_class_literal for p in c.params)}}})"
                for c in cand_list
            )
            lines.append(f'        map.put("{key}", new Candidate[] {{{cands_src}}});')
        lines.append("    }")
        lines.append("")
    adopt("overload-index", detach(companion_start))

    lines.append("    @Override")
    lines.append("    public String tableHash() {")
    lines.append("        return TABLE_HASH;")
    lines.append("    }")
    lines.append("")
    lines.append("    @Override")
    lines.append("    public int resolveMethodIdByKey(final String memberKey) {")
    lines.append("        if (memberKey == null) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        return SIGNATURE_INDEX.getOrDefault(memberKey, -1);")
    lines.append("    }")
    lines.append("")
    SIG_CHUNK = 250
    num_sig_chunks = (len(members) + SIG_CHUNK - 1) // SIG_CHUNK
    lines.append("    private static Map<String, Integer> buildSignatureIndex() {")
    lines.append(
        f"        final Map<String, Integer> map = new LinkedHashMap<>({len(members) * 2 + 16});"
    )
    for idx in range(num_sig_chunks):
        lines.append(f"        populateSignatureChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_sig_chunks):
        sub = members[idx * SIG_CHUNK : (idx + 1) * SIG_CHUNK]
        lines.append(
            f"    private static void populateSignatureChunk{idx}(final Map<String, Integer> map) {{"
        )
        for m in sub:
            lines.append(f'        map.put("{canonical_member_key(m)}", {m.method_id});')
        lines.append("    }")
        lines.append("")
    adopt("signature-index", detach(companion_start))

    # Class index
    CLASS_CHUNK = 300
    num_cls_chunks = (len(admitted_classes) + CLASS_CHUNK - 1) // CLASS_CHUNK
    lines.append("    private static Map<String, Class<?>> buildClassIndex() {")
    lines.append(
        f"        final Map<String, Class<?>> map = new LinkedHashMap<>({len(admitted_classes) * 2 + 16});"
    )
    for idx in range(num_cls_chunks):
        lines.append(f"        populateClassChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_cls_chunks):
        sub = admitted_classes[idx * CLASS_CHUNK : (idx + 1) * CLASS_CHUNK]
        lines.append(
            f"    private static void populateClassChunk{idx}(final Map<String, Class<?>> map) {{"
        )
        for cls in sub:
            bname = cls.name.replace("/", ".")
            jname = bname.replace("$", ".")
            lines.append(f'        map.put("{bname}", {jname}.class);')
        lines.append("    }")
        lines.append("")
    adopt("class-index", detach(companion_start))

    lines.append("    @Override")
    lines.append("    public Class<?> resolveSdkClass(final String binaryTypeName) {")
    lines.append("        final Class<?> resolved = SDK_CLASSES.get(binaryTypeName);")
    lines.append("        if (resolved == null) {")
    lines.append(
        '            throw new IllegalArgumentException("Disallowed or unknown SDK class: " + binaryTypeName);'
    )
    lines.append("        }")
    lines.append("        return resolved;")
    lines.append("    }")
    lines.append("")

    # Record & Enum static value codecs (zero reflection!)
    REC_CHUNK = 120
    num_rec_chunks = (len(record_classes) + REC_CHUNK - 1) // REC_CHUNK
    lines.append("    @Override")
    lines.append(
        "    public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) throws Exception {"
    )
    lines.append("        if (!(value instanceof Record)) {")
    lines.append("            return null;")
    lines.append("        }")
    lines.append("        final String typeName = value.getClass().getName();")
    for idx in range(num_rec_chunks):
        lines.append(
            f"        final Object encoded{idx} = tryEncodeRecordChunk{idx}(typeName, value, bridge);"
        )
        lines.append(f"        if (encoded{idx} != null) {{")
        lines.append(f"            return encoded{idx};")
        lines.append("        }")
    lines.append("        return null;")
    lines.append("    }")
    lines.append("")

    companion_start = len(lines)
    for idx in range(num_rec_chunks):
        sub = record_classes[idx * REC_CHUNK : (idx + 1) * REC_CHUNK]
        lines.append(f"    private static Object tryEncodeRecordChunk{idx}(")
        lines.append(
            "            final String typeName, final Object value, final SdkValueBridge bridge) throws Exception {"
        )
        lines.append("        switch (typeName) {")
        for rc in sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f'            case "{bname}" -> {{')
            lines.append(f"                final {jname} rec = ({jname}) value;")
            lines.append(
                f"                final Map<String, Object> fields = new LinkedHashMap<>({len(comps) * 2 + 2});"
            )
            for comp in comps:
                snake_comp = to_snake_case(comp.name)
                lines.append(
                    f'                fields.put("{snake_comp}", bridge.toWire(rec.{comp.name}()));'
                )
            lines.append("                final Map<String, Object> wire = new LinkedHashMap<>(4);")
            lines.append(f'                wire.put("$r", "{bname}");')
            lines.append('                wire.put("f", fields);')
            lines.append("                return wire;")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")
        lines.append("")
    adopt("record-encode", detach(companion_start))

    lines.append("    @Override")
    lines.append("    public Object decodeValueType(")
    lines.append(
        "            final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge)"
    )
    lines.append("            throws Exception {")
    lines.append("        final Class<?> cls = SDK_CLASSES.get(binaryTypeName);")
    lines.append(
        "        if (cls != null && cls.isEnum() && wirePayload instanceof String constantName) {"
    )
    lines.append(
        "            return Enum.valueOf((Class<? extends Enum>) cls.asSubclass(Enum.class), constantName);"
    )
    lines.append("        }")
    lines.append("        if (wirePayload instanceof Map<?, ?> fieldMap) {")
    for idx in range(num_rec_chunks):
        lines.append(
            f"            final Object decoded{idx} = tryDecodeRecordChunk{idx}(binaryTypeName, fieldMap, bridge);"
        )
        lines.append(f"            if (decoded{idx} != null) {{")
        lines.append(f"                return decoded{idx};")
        lines.append("            }")
    lines.append("        }")
    lines.append(
        '        throw new IllegalArgumentException("Cannot decode SDK value type: " + binaryTypeName);'
    )
    lines.append("    }")
    lines.append("")

    companion_start = len(lines)
    for idx in range(num_rec_chunks):
        sub = record_classes[idx * REC_CHUNK : (idx + 1) * REC_CHUNK]
        lines.append(f"    private static Object tryDecodeRecordChunk{idx}(")
        lines.append(
            "            final String typeName, final Map<?, ?> fields, final SdkValueBridge bridge)"
        )
        lines.append("            throws Exception {")
        lines.append("        switch (typeName) {")
        for rc in sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f'            case "{bname}" -> {{')
            ctor_args: list[str] = []
            comp_descs = record_comp_descriptors[rc.name]
            for c_idx, comp in enumerate(comps):
                snake_comp = to_snake_case(comp.name)
                t, _ = parse_type(comp.descriptor)
                comp_desc = comp_descs[c_idx]
                raw_expr = f'fields.containsKey("{snake_comp}") ? fields.get("{snake_comp}") : fields.get("{comp.name}")'
                if comp_desc.is_parameterized:
                    tid = descriptor_index[comp_desc]
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, TYPE_DESCRIPTORS[{tid}])"
                    )
                elif t.array_dims == 0 and t.base_kind in "ZBSCIJFD":
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, {t.java_boxed_name}.class)"
                    )
                else:
                    ctor_args.append(f"bridge.fromWire({raw_expr}, {t.java_class_literal})")
            lines.append(f"                return new {jname}({', '.join(ctor_args)});")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")
    adopt("record-decode", detach(companion_start))

    lines.append("}")
    lines.append("")

    source = "\n".join(lines)
    for method_name, companion in companion_by_method.items():
        # Helper families are emitted unqualified, so bind the relocated ones at their call sites.
        source = source.replace(f"{method_name}(", f"{companion}.{method_name}(")
    for index, block in enumerate(companions):
        source += (
            "\n/**\n"
            f" * Generated constant-pool companion {index + 1} of {len(companions)} for"
            " {@code GeneratedSdkDispatcher}. The dispatch surface is spread over companion classes"
            " so no generated class approaches the JVM constant-pool limit.\n"
            " */\n"
            '@SuppressWarnings({"unchecked", "rawtypes", "deprecation", "removal"})\n'
            f"final class GeneratedSdkDispatcherCompanion{index} {{\n"
            "\n" + "\n".join(block) + "}\n"
        )
    output_file.parent.mkdir(parents=True, exist_ok=True)
    output_file.write_text(source, encoding="utf-8")


def descriptor_allowed_for_record(rc: ClassInfo, admitted_classes: list[ClassInfo]) -> bool:
    admitted_by_name = {c.name: c for c in admitted_classes}
    admitted_set = set(admitted_by_name)
    # Check canonical constructor exists and is public
    comp_desc = "(" + "".join(c.descriptor for c in rc.attributes.record_components) + ")V"
    has_public_canonical = any(
        m.name == "<init>" and m.descriptor == comp_desc and (m.access & ACC_PUBLIC)
        for m in rc.methods
    )
    if not has_public_canonical:
        return False
    rc_tparams = parse_class_signature(rc.attributes.signature) if rc.attributes.signature else {}
    if rc_tparams and not signature_types_allowed([], rc_tparams, admitted_by_name, admitted_set):
        return False
    for c in rc.attributes.record_components:
        if any(tok in c.descriptor for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
            return False
        t, _ = parse_type(c.descriptor)
        if (
            t.base_kind == "L"
            and t.internal_name is not None
            and t.internal_name.startswith(SDK_PREFIX)
            and t.internal_name not in admitted_set
        ):
            return False
        if c.attributes.signature:
            sig_type = parse_strict_field_signature(c.attributes.signature)
            if not signature_types_allowed([sig_type], {}, admitted_by_name, admitted_set):
                return False
    return not _record_contains_forbidden_param_type(rc, admitted_by_name)


def _escape_python_ident(name: str) -> str:
    return name + "_" if name in PYTHON_RESERVED else name


def sdk_module_alias(mod_key: str) -> str:
    if not mod_key:
        return "_sdk_root"
    return "_sdk_" + mod_key.replace("_", "__").replace(".", "_")


def build_sdk_type_index(
    admitted_classes: list[ClassInfo],
) -> dict[str, tuple[str, str]]:
    """Map admitted JVM internal names to ``(mod_key, python_qual_name)``."""
    admitted_by_name = {c.name: c for c in admitted_classes}
    index: dict[str, tuple[str, str]] = {}
    for cls in admitted_classes:
        chain: list[str] = []
        cur = cls.name
        while "$" in cur:
            outer, inner = cur.rsplit("$", 1)
            chain.append(_escape_python_ident(inner))
            if outer in admitted_by_name:
                cur = outer
            else:
                break
        else:
            chain.append(_escape_python_ident(cur.rsplit("/", 1)[-1]))
        rel = cur[len(SDK_PREFIX) :]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)
        qual_name = ".".join(reversed(chain))
        index[cls.name] = (mod_key, qual_name)
    return index


def _split_top_level_union(type_expr: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    start = 0
    for idx, ch in enumerate(type_expr):
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth = max(0, depth - 1)
        elif ch == "|" and depth == 0:
            part = type_expr[start:idx].strip()
            if part:
                parts.append(part)
            start = idx + 1
    tail = type_expr[start:].strip()
    if tail:
        parts.append(tail)
    return parts


def _merge_return_hints(existing: str, incoming: str) -> str:
    if existing == incoming:
        return existing
    merged: list[str] = []
    for expr in (existing, incoming):
        for part in _split_top_level_union(expr):
            if part not in merged:
                merged.append(part)
    return " | ".join(merged)


def deduplicate_overloads(
    overloads: list[AdmittedMember],
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    *,
    preserved_type_vars: dict[str, str] | None = None,
) -> list[tuple[list[tuple[str, str]], str, list[AdmittedMember]]]:
    """Collapse Java overloads that erase to identical Python parameter type tuples.

    Returns ``[(typed_params, return_hint, source_members), ...]`` where ``typed_params``
    is a list of ``(param_name, type_hint)`` pairs and ``source_members`` preserves the
    contributing ``AdmittedMember`` list for docstring provenance. When two Java overloads
    have identical erased Python parameter types, their return hints are unioned.
    """
    seen_order: list[tuple[str, ...]] = []
    by_param_types: dict[
        tuple[str, ...], tuple[list[tuple[str, str]], str, list[AdmittedMember]]
    ] = {}
    for m in overloads:
        param_hints = [
            python_type_hint(
                pt,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=m.generic_params[idx] if m.generic_params is not None else None,
                type_var_bounds=m.type_var_bounds,
                preserved_type_vars=preserved_type_vars,
            )
            for idx, pt in enumerate(m.params)
        ]
        key = tuple(param_hints)
        ret_hint = python_type_hint(
            m.return_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            generic_type=m.generic_return_type,
            type_var_bounds=m.type_var_bounds,
            preserved_type_vars=preserved_type_vars,
            is_return=True,
        )
        if key not in by_param_types:
            seen_order.append(key)
            by_param_types[key] = (list(zip(m.param_names, param_hints)), ret_hint, [m])
        else:
            existing_params, existing_ret, existing_sources = by_param_types[key]
            existing_sources.append(m)
            by_param_types[key] = (
                existing_params,
                _merge_return_hints(existing_ret, ret_hint),
                existing_sources,
            )
    return [by_param_types[k] for k in seen_order]


def _build_overload_bind_metadata(
    deduped: list[tuple[list[tuple[str, str]], str, list[AdmittedMember]]],
) -> tuple[tuple[tuple[str, ...], int], ...]:
    """Build deterministic deduplicated ``(param_names, required_count)`` metadata for runtime kwargs binding."""
    seen: set[tuple[tuple[str, ...], int]] = set()
    entries: list[tuple[tuple[str, ...], int]] = []
    for typed_param_list, _ret, _sources in deduped:
        pnames = tuple(pn for pn, _ in typed_param_list)
        entry = (pnames, len(pnames))
        if entry not in seen:
            seen.add(entry)
            entries.append(entry)
    return tuple(entries)


_PRIMITIVE_TYPE_HINTS: dict[str, str] = {
    "V": "None",
    "Z": "bool",
    "B": "int",
    "S": "int",
    "C": "str",
    "I": "int",
    "J": "int",
    "F": "float",
    "D": "float",
}

_NON_GENERIC_CLASS_HINTS: dict[str, str] = {
    "java/lang/Void": "None",
    "java/lang/String": "str",
    "java/lang/Boolean": "bool",
    "java/lang/Byte": "int",
    "java/lang/Short": "int",
    "java/lang/Character": "str",
    "java/lang/Integer": "int",
    "java/lang/Long": "int",
    "java/lang/Float": "float",
    "java/lang/Double": "float",
    "java/lang/Object": "Any",
    "java/lang/Enum": "SdkEnum",
    "java/util/OptionalInt": "int | None",
    "java/util/OptionalDouble": "float | None",
    "java/nio/file/Path": "str",
    "java/net/URI": "str",
    "java/time/Duration": "float",
    "java/time/Instant": "float",
    "java/util/Locale": "str",
    "java/lang/Runnable": "Callable[[], None]",
    "java/lang/AutoCloseable": "Callable[[], None]",
    "java/util/function/BooleanSupplier": "Callable[[], bool]",
    "java/lang/Throwable": "BaseException",
    "java/lang/Exception": "BaseException",
    "java/io/InputStream": "bytes | bytearray | memoryview",
    "java/io/Reader": "str | bytes",
}


# SDK classes emitted as Generic[_T] in .pyi stubs: internal_name -> (java_tv, py_tv, bound_expr).
_PYI_GENERIC_SDK_CLASSES: dict[str, tuple[str, str, str]] = {
    "dev/turboism/sdk/event/EventSubscriberHandler": (
        "T",
        "_E",
        "EventBus.TurboismEvent",
    ),
}

# Methods that preserve PEP 484 TypeVar bindings in .pyi stubs:
# (owner_internal_name, python_method_name) -> {java_tv_name: (py_tv_name, bound_expr)}.
_PYI_GENERIC_METHOD_TYPE_VARS: dict[tuple[str, str], dict[str, tuple[str, str]]] = {
    ("dev/turboism/sdk/event/EventBus", "subscribe"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
    ("dev/turboism/sdk/event/EventSubscriberRegistrar", "register"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
    ("dev/turboism/sdk/event/EventSubscriberHandler", "handle"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
}

# Single-overload methods whose ``payload`` parameter accepts ``dict[str, Any] | None = None``
# and must be validated/encoded with ``_wrap_custom_event_payload`` before bridge invocation.
_CUSTOM_EVENT_PAYLOAD_PARAM_METHODS: dict[tuple[str, str], str] = {
    ("dev/turboism/sdk/event/EventBus", "publish_custom"): "payload",
    ("dev/turboism/sdk/event/PluginCustomEvent", "sanitize_payload"): "payload",
}


def _render_class_hint(
    internal: str,
    type_args: tuple[JvmTypeSig, ...],
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None,
    resolving: frozenset[str],
    *,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    def _arg(idx: int, *, arg_is_return: bool = False) -> str:
        if idx < len(type_args):
            return _render_generic_type_hint(
                type_args[idx],
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                type_var_bounds,
                resolving,
                preserved_type_vars=preserved_type_vars,
                is_return=arg_is_return,
            )
        return "Any"

    if internal == "java/util/Optional":
        inner = _arg(0, arg_is_return=is_return)
        if inner == "None":
            return "None"
        if "None" in _split_top_level_union(inner):
            return inner
        return f"{inner} | None"
    if internal == "java/util/List":
        return f"list[{_arg(0, arg_is_return=is_return)}]"
    if internal == "java/util/Set":
        elem = _arg(0, arg_is_return=is_return)
        return f"set[{elem}] | list[{elem}]"
    if internal == "java/util/Map":
        return f"dict[{_arg(0)}, {_arg(1, arg_is_return=is_return)}]"
    if internal == "java/util/function/Consumer":
        return f"Callable[[{_arg(0)}], None]"
    if internal == "java/util/function/BiConsumer":
        return f"Callable[[{_arg(0)}, {_arg(1)}], None]"
    if internal == "java/util/function/Function":
        return f"Callable[[{_arg(0)}], {_arg(1)}]"
    if internal == "java/util/function/Predicate":
        return f"Callable[[{_arg(0)}], bool]"
    if internal == "java/util/function/Supplier":
        return f"Callable[[], {_arg(0)}]"
    if internal == "java/lang/Class":
        return f"type[{_arg(0)}] | str"
    if internal in (
        "java/util/concurrent/CompletionStage",
        "java/util/concurrent/CompletableFuture",
    ):
        return f"SdkFuture[{_arg(0, arg_is_return=is_return)}]"
    if internal == "java/io/InputStream":
        return "SdkInputStream" if is_return else "bytes | bytearray | memoryview"
    if internal in _NON_GENERIC_CLASS_HINTS:
        return _NON_GENERIC_CLASS_HINTS[internal]
    if sdk_type_index is not None and internal in sdk_type_index:
        target_mod_key, qual_name = sdk_type_index[internal]
        if target_mod_key == current_mod_key:
            rendered = qual_name
        else:
            alias = sdk_module_alias(target_mod_key)
            if pyi_imports is not None:
                full_mod = f"turboism.{target_mod_key}" if target_mod_key else "turboism"
                pyi_imports[alias] = full_mod
            rendered = f"{alias}.{qual_name}"
        if internal in _PYI_GENERIC_SDK_CLASSES and type_args:
            return f"{rendered}[{_arg(0)}]"
        return rendered
    return "Any"


def _render_generic_type_hint(
    sig: JvmTypeSig,
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None,
    resolving: frozenset[str] = frozenset(),
    *,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    if isinstance(sig, JvmPrimitiveSig):
        return _PRIMITIVE_TYPE_HINTS.get(sig.base_kind, "Any")
    if isinstance(sig, JvmArraySig):
        if isinstance(sig.element, JvmPrimitiveSig):
            if sig.element.base_kind == "B":
                return "bytes | bytearray | memoryview"
            if sig.element.base_kind in ("F", "D", "I"):
                return "Sequence[float | int] | Any"
        elem_hint = _render_generic_type_hint(
            sig.element,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
        return f"list[{elem_hint}]"
    if isinstance(sig, JvmWildcardSig):
        if sig.variance == "*" or sig.bound is None:
            return "Any"
        return _render_generic_type_hint(
            sig.bound,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    if isinstance(sig, JvmTypeVarSig):
        if preserved_type_vars and sig.name in preserved_type_vars:
            return preserved_type_vars[sig.name]
        if sig.name in resolving or not type_var_bounds:
            return "Any"
        bounds = type_var_bounds.get(sig.name)
        if not bounds:
            return "Any"
        chosen: JvmTypeSig | None = None
        for b in bounds:
            if isinstance(b, JvmClassSig) and b.internal_name == "java/lang/Object":
                continue
            chosen = b
            break
        if chosen is None:
            return "Any"
        return _render_generic_type_hint(
            chosen,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving | {sig.name},
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    return _render_class_hint(
        sig.internal_name,
        sig.type_args,
        sdk_type_index,
        current_mod_key,
        pyi_imports,
        type_var_bounds,
        resolving,
        preserved_type_vars=preserved_type_vars,
        is_return=is_return,
    )


def python_type_hint(
    t: JvmType,
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    current_mod_key: str = "",
    pyi_imports: dict[str, str] | None = None,
    *,
    generic_type: JvmTypeSig | None = None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    if generic_type is not None:
        return _render_generic_type_hint(
            generic_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    if t.array_dims > 0:
        if t.array_dims == 1 and t.base_kind == "B":
            return "bytes | bytearray | memoryview"
        if t.array_dims == 1 and t.base_kind in ("F", "D", "I"):
            return "Sequence[float | int] | Any"
        elem = JvmType(t.descriptor[1:], t.array_dims - 1, t.base_kind, t.internal_name)
        return f"list[{python_type_hint(elem, sdk_type_index, current_mod_key, pyi_imports, is_return=is_return)}]"
    if t.base_kind in _PRIMITIVE_TYPE_HINTS:
        return _PRIMITIVE_TYPE_HINTS[t.base_kind]
    internal = t.internal_name or "java/lang/Object"
    return _render_class_hint(
        internal,
        (),
        sdk_type_index,
        current_mod_key,
        pyi_imports,
        type_var_bounds,
        frozenset(),
        is_return=is_return,
    )


def _safe_ident(name: str) -> str:
    return name + "_" if name in PYTHON_RESERVED else name


def _simple_py_name(internal_name: str) -> str:
    return _safe_ident(internal_name.rsplit("/", 1)[-1].rsplit("$", 1)[-1])


def _top_level_internal(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    cur = internal_name
    while "$" in cur:
        outer = cur.rsplit("$", 1)[0]
        if outer not in admitted_by_name:
            break
        cur = outer
    return cur


def _module_key_for_class(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    top = _top_level_internal(internal_name, admitted_by_name)
    rel = top[len(SDK_PREFIX) :]
    return ".".join(rel.split("/")[:-1])


def _qual_name_in_module(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    parts: list[str] = []
    cur = internal_name
    while True:
        parts.append(_simple_py_name(cur))
        if "$" not in cur:
            break
        outer = cur.rsplit("$", 1)[0]
        if outer not in admitted_by_name:
            break
        cur = outer
    parts.reverse()
    return ".".join(parts)


def _classify_admitted_classes(
    admitted_classes: list[ClassInfo],
) -> dict[str, str]:
    kinds: dict[str, str] = {}
    for cls in admitted_classes:
        if cls.access & ACC_ENUM:
            kinds[cls.name] = "enum"
        elif cls.is_record and (
            descriptor_allowed_for_record(cls, admitted_classes)
            or cls.name in LEGACY_PYTHON_COMPAT_RECORDS
        ):
            kinds[cls.name] = "rec"
        elif (cls.super_name or "").endswith("Exception") or cls.name.endswith("Exception"):
            kinds[cls.name] = "exc"
        else:
            kinds[cls.name] = "obj"
    return kinds


def compute_emitted_bases(
    admitted_classes: list[ClassInfo],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
) -> dict[str, list[str]]:
    """Compute admitted Python base classes for every admitted SDK type.

    Enums inherit SdkEnum plus their admitted SDK interfaces in declaration order;
    frozen record dataclasses inherit SdkRecord plus their admitted SDK interfaces in
    declaration order; exceptions inherit only from admitted exception superclasses;
    SdkObject types inherit from their admitted Java superclass and superinterfaces
    in declaration order.
    """
    emitted: dict[str, list[str]] = {}
    for cls in admitted_classes:
        kind = kinds[cls.name]
        bases: list[str] = []
        if kind in ("enum", "rec"):
            for iface in cls.interfaces:
                if iface in admitted_by_name and kinds[iface] == "obj" and iface not in bases:
                    bases.append(iface)
        elif kind == "exc":
            if (
                cls.super_name
                and cls.super_name in admitted_by_name
                and kinds[cls.super_name] == "exc"
            ):
                bases.append(cls.super_name)
        else:
            if (
                cls.super_name
                and cls.super_name in admitted_by_name
                and kinds[cls.super_name] == "obj"
            ):
                bases.append(cls.super_name)
            for iface in cls.interfaces:
                if iface in admitted_by_name and kinds[iface] == "obj" and iface not in bases:
                    bases.append(iface)
        emitted[cls.name] = bases
    return emitted


def validate_c3_mro(
    admitted_classes: list[ClassInfo],
    emitted_bases: dict[str, list[str]],
    kinds: dict[str, str],
    closable_names: set[str] | None = None,
) -> dict[str, list[str]]:
    """Validate Python C3 Method Resolution Order at generation time for every admitted class."""
    root_for_kind = {
        "enum": "__SdkEnum__",
        "rec": "__SdkRecord__",
        "exc": "__SdkException__",
        "obj": "__SdkObject__",
    }
    cache: dict[str, list[str]] = {root: [root] for root in root_for_kind.values()}
    cache["__ClosableSdkObject__"] = ["__ClosableSdkObject__", "__SdkObject__"]
    visiting: set[str] = set()
    resolved_closable = closable_names or set()

    def c3_merge(seqs: list[list[str]], target: str) -> list[str]:
        work = [list(s) for s in seqs if s]
        out: list[str] = []
        while work:
            candidate: str | None = None
            for seq in work:
                head = seq[0]
                if not any(head in other[1:] for other in work):
                    candidate = head
                    break
            if candidate is None:
                raise ValueError(f"Python C3 MRO conflict for {target}: cannot linearize {work}")
            out.append(candidate)
            for seq in work:
                if seq[0] == candidate:
                    seq.pop(0)
            work = [s for s in work if s]
        return out

    def linearize(name: str) -> list[str]:
        if name in cache:
            return cache[name]
        if name in visiting:
            raise ValueError(f"Inheritance cycle detected involving {name}")
        visiting.add(name)
        kind = kinds[name]
        if kind in ("enum", "rec"):
            bases = [root_for_kind[kind], *emitted_bases.get(name, [])]
        elif kind == "obj":
            raw_bases = emitted_bases.get(name, [])
            is_closable = name in resolved_closable
            if raw_bases:
                if is_closable and not any(b in resolved_closable for b in raw_bases):
                    bases = [*raw_bases, "__ClosableSdkObject__"]
                else:
                    bases = list(raw_bases)
            else:
                bases = ["__ClosableSdkObject__"] if is_closable else ["__SdkObject__"]
        else:
            bases = emitted_bases.get(name) or [root_for_kind[kind]]
        seqs = [linearize(b) for b in bases] + [list(bases)]
        mro = [name, *c3_merge(seqs, name)]
        visiting.remove(name)
        cache[name] = mro
        return mro

    for cls in admitted_classes:
        linearize(cls.name)
    return cache


def topological_sort_classes(
    classes: list[ClassInfo],
    deps_fn: Callable[[ClassInfo], set[str]],
) -> list[ClassInfo]:
    """Deterministically topologically sort classes so every dependency precedes its dependents."""
    by_name = {c.name: c for c in classes}
    in_degree: dict[str, int] = {c.name: 0 for c in classes}
    dependents: dict[str, list[str]] = defaultdict(list)

    for c in classes:
        for dep in deps_fn(c):
            if dep in by_name and dep != c.name:
                in_degree[c.name] += 1
                dependents[dep].append(c.name)

    heap = [name for name, deg in in_degree.items() if deg == 0]
    heapq.heapify(heap)
    ordered: list[ClassInfo] = []
    while heap:
        cur = heapq.heappop(heap)
        ordered.append(by_name[cur])
        for nxt in dependents[cur]:
            in_degree[nxt] -= 1
            if in_degree[nxt] == 0:
                heapq.heappush(heap, nxt)

    if len(ordered) != len(classes):
        remaining = sorted(set(by_name) - {c.name for c in ordered})
        raise ValueError(f"Cyclic same-module inheritance among classes: {remaining}")
    return ordered


def _collect_record_inherited_methods(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> list[AdmittedMember]:
    """Collect non-overridden public instance methods inherited by a record from admitted interfaces."""
    direct_sigs = {
        (m.name, m.descriptor)
        for m in members_by_owner.get(cls.name, [])
        if not m.is_static and not m.is_constructor and not m.is_field_getter
    }
    inherited: list[AdmittedMember] = []
    seen_sigs = set(direct_sigs)
    visited_ifaces: set[str] = set()
    queue = [i for i in cls.interfaces if i in admitted_by_name]
    while queue:
        iface_name = queue.pop(0)
        if iface_name in visited_ifaces:
            continue
        visited_ifaces.add(iface_name)
        for m in members_by_owner.get(iface_name, []):
            if m.is_static or m.is_constructor or m.is_field_getter:
                continue
            sig = (m.name, m.descriptor)
            if sig not in seen_sigs:
                seen_sigs.add(sig)
                inherited.append(m)
        iface_cls = admitted_by_name[iface_name]
        for parent_iface in iface_cls.interfaces:
            if parent_iface in admitted_by_name and parent_iface not in visited_ifaces:
                queue.append(parent_iface)
    return inherited


JAVADOC_EXTRACTOR_SOURCE = ROOT / "scripts" / "sdk-api" / "java" / "SdkJavadocExtractor.java"
JAVADOC_EXTRACTOR_MAIN = "SdkJavadocExtractor"


def _resolve_jdk_executable(home: Path, name: str) -> Path | None:
    for filename in (name, f"{name}.exe"):
        candidate = home / "bin" / filename
        if candidate.is_file():
            return candidate
    return None


def _resolve_javadoc_jdk_home() -> Path:
    import os
    import shutil

    for env_var in (
        "TURBOISM_SDK_JAVADOC_JAVA_HOME",
        "TURBOISM_QUALITY_JAVA_HOME",
        "JAVA17_HOME",
        "JAVA_HOME",
    ):
        candidate = os.environ.get(env_var)
        if candidate and _resolve_jdk_executable(Path(candidate), "javac"):
            return Path(candidate)
    javac = shutil.which("javac")
    if javac:
        return Path(javac).resolve().parent.parent
    raise RuntimeError(
        "SDK Javadoc extraction requires a JDK 17+ toolchain with javac; "
        "set TURBOISM_SDK_JAVADOC_JAVA_HOME or JAVA_HOME"
    )


def extract_javadoc_catalog(
    sdk_source_dir: Path,
    catalog_output: Path | None = None,
) -> dict[str, Any]:
    """Run the JDK 17 DocTrees extractor over ``sdk_source_dir`` and return the parsed JSON catalog."""
    import json
    import subprocess
    import tempfile

    sources = sorted(sdk_source_dir.rglob("*.java"))
    if not sources:
        empty: dict[str, Any] = {
            "format": "turboism.sdk-javadoc-catalog.v1",
            "packages": {},
            "types": {},
            "methods": {},
            "fields": {},
        }
        if catalog_output is not None:
            catalog_output.parent.mkdir(parents=True, exist_ok=True)
            catalog_output.write_text(
                json.dumps(empty, indent=2, sort_keys=True) + "\n", encoding="utf-8"
            )
        return empty

    jdk_home = _resolve_javadoc_jdk_home()
    javac = _resolve_jdk_executable(jdk_home, "javac")
    java = _resolve_jdk_executable(jdk_home, "java")
    if javac is None or java is None:
        raise RuntimeError(f"Incomplete JDK at {jdk_home}: javac/java missing")

    with tempfile.TemporaryDirectory(prefix="turboism-sdk-javadoc-") as work:
        workdir = Path(work)
        classes_dir = workdir / "classes"
        classes_dir.mkdir()
        compile_proc = subprocess.run(
            [
                str(javac),
                "--release",
                "17",
                "-encoding",
                "UTF-8",
                "-d",
                str(classes_dir),
                str(JAVADOC_EXTRACTOR_SOURCE),
            ],
            capture_output=True,
            text=True,
            timeout=180,
        )
        if compile_proc.returncode != 0:
            raise RuntimeError(
                f"Failed to compile {JAVADOC_EXTRACTOR_SOURCE}: "
                f"{(compile_proc.stderr or compile_proc.stdout).strip()}"
            )

        list_file = workdir / "sources.txt"
        list_file.write_text(
            "".join(f"{src.resolve()}\n" for src in sources),
            encoding="utf-8",
        )
        out_json = catalog_output if catalog_output is not None else (workdir / "catalog.json")
        out_json.parent.mkdir(parents=True, exist_ok=True)
        run_proc = subprocess.run(
            [
                str(java),
                "-cp",
                str(classes_dir),
                JAVADOC_EXTRACTOR_MAIN,
                str(list_file),
                str(out_json),
            ],
            capture_output=True,
            text=True,
            timeout=300,
        )
        if run_proc.returncode != 0:
            raise RuntimeError(
                f"SdkJavadocExtractor failed (exit {run_proc.returncode}): "
                f"{(run_proc.stderr or run_proc.stdout).strip()}"
            )
        return json.loads(out_json.read_text(encoding="utf-8"))


def load_javadoc_catalog(path: Path) -> dict[str, Any]:
    """Load a pre-extracted JSON Javadoc catalog."""
    import json

    return json.loads(path.read_text(encoding="utf-8"))


def _escape_docstring_text(text: str) -> str:
    escaped = text.replace("\\", "\\\\").replace('"""', '\\"\\"\\"')
    if escaped.endswith('"'):
        escaped = escaped[:-1] + '\\"'
    return escaped


def _format_docstring_lines(text: str | None, indent: str) -> list[str]:
    if not text:
        return []
    cleaned = text.strip()
    if not cleaned:
        return []
    escaped = _escape_docstring_text(cleaned)
    raw_lines = escaped.splitlines()
    if len(raw_lines) == 1:
        return [f'{indent}"""{raw_lines[0]}"""']
    out = [f'{indent}"""{raw_lines[0]}']
    for line in raw_lines[1:]:
        out.append(f"{indent}{line}" if line else "")
    out.append(f'{indent}"""')
    return out


_ROOT_MODULE_DOCSTRING = """Python SDK for Turboism plugins and automation scripts.

The ``turboism`` package provides typed bindings organized into submodules such as
``turboism.plugin``, ``turboism.cubism``, ``turboism.event``, ``turboism.ui``,
``turboism.task``, and ``turboism.script``.

Top-level exports expose the core runtime helpers and SDK base classes shared by
both plugin entrypoints and standalone automation scripts:

- Runtime context and script arguments: ``active_context()``, ``script_args()``
- Atomic authoring batches: ``authoring_transaction()``, ``DeferredAuthoringTransaction``
- Event subscriptions: ``subscribe_event()``, ``register_event_subscribers()``
- Async futures, host streams, and shared numerical buffers: ``SdkFuture``,
  ``SdkInputStream``, ``SharedArrayView``
- SDK proxy and value base types: ``SdkObject``, ``ClosableSdkObject``, ``SdkRecord``,
  ``SdkEnum``, ``SdkEnumValue``, ``SdkException``"""

_ROOT_PUBLIC_BASE_EXPORTS: tuple[str, ...] = (
    "ClosableSdkObject",
    "SdkEnum",
    "SdkEnumValue",
    "SdkException",
    "SdkObject",
    "SdkRecord",
)

_ROOT_PUBLIC_RUNTIME_EXPORTS: tuple[str, ...] = (
    "DeferredAuthoringTransaction",
    "SdkFuture",
    "SdkInputStream",
    "SharedArrayView",
    "active_context",
    "authoring_transaction",
    "register_event_subscribers",
    "script_args",
    "subscribe_event",
)


def _format_module_docstring(mod_key: str, javadoc_catalog: dict[str, Any] | None) -> str:
    if not mod_key:
        return _ROOT_MODULE_DOCSTRING
    if javadoc_catalog:
        pkg_name = f"dev.turboism.sdk.{mod_key}"
        pkg_doc = (javadoc_catalog.get("packages") or {}).get(pkg_name)
        if isinstance(pkg_doc, dict):
            desc = (pkg_doc.get("description") or pkg_doc.get("summary") or "").strip()
            if desc:
                return desc
    return "Generated Pythonic Turboism SDK bindings."


def _format_class_docstring(
    cls: ClassInfo,
    javadoc_catalog: dict[str, Any] | None,
    *,
    is_rec: bool,
) -> str | None:
    if not javadoc_catalog:
        return None
    type_doc = (javadoc_catalog.get("types") or {}).get(cls.name)
    if not isinstance(type_doc, dict):
        return None
    sections: list[str] = []
    body = (type_doc.get("description") or type_doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    if is_rec and cls.attributes.record_components:
        raw_params = type_doc.get("params") or {}
        attr_lines: list[str] = []
        for comp in cls.attributes.record_components:
            pdesc = str(raw_params.get(comp.name, "")).strip()
            if pdesc:
                attr_lines.append(f"    {to_snake_case(comp.name)}: {pdesc}")
        if attr_lines:
            sections.append("Attributes:\n" + "\n".join(attr_lines))
    deprecated = str(type_doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _jvm_simple_type_name(jvm_type: JvmType | str) -> str:
    desc = jvm_type.descriptor if isinstance(jvm_type, JvmType) else str(jvm_type)
    if desc.startswith("["):
        return _jvm_simple_type_name(desc[1:]) + "[]"
    prim_map = {
        "Z": "boolean",
        "B": "byte",
        "C": "char",
        "S": "short",
        "I": "int",
        "J": "long",
        "F": "float",
        "D": "double",
        "V": "void",
    }
    if desc in prim_map:
        return prim_map[desc]
    if desc.startswith("L") and desc.endswith(";"):
        inner = desc[1:-1]
        return inner.rsplit("/", 1)[-1].rsplit("$", 1)[-1]
    return desc


def _source_simple_type_name(src_type: str) -> str:
    cleaned = src_type.strip()
    # Strip annotations and varargs
    if cleaned.endswith("..."):
        cleaned = cleaned[:-3].strip() + "[]"
    # Strip generic type arguments
    out: list[str] = []
    depth = 0
    for ch in cleaned:
        if ch == "<":
            depth += 1
        elif ch == ">":
            depth = max(0, depth - 1)
        elif depth == 0:
            out.append(ch)
    base = "".join(out).strip()
    arrays = ""
    while base.endswith("[]"):
        arrays += "[]"
        base = base[:-2].strip()
    return base.rsplit(".", 1)[-1] + arrays


def _format_field_docstring(
    owner_internal: str,
    java_field_name: str,
    javadoc_catalog: dict[str, Any] | None,
) -> str | None:
    if not javadoc_catalog:
        return None
    owner_fields = (javadoc_catalog.get("fields") or {}).get(owner_internal)
    if not isinstance(owner_fields, dict):
        return None
    field_doc = owner_fields.get(java_field_name)
    if not isinstance(field_doc, dict):
        return None
    sections: list[str] = []
    body = str(field_doc.get("description") or field_doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    deprecated = str(field_doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _match_method_doc_entry_for_sig(
    params: list[JvmType],
    param_names: list[str],
    candidates: list[dict[str, Any]],
) -> dict[str, Any] | None:
    if not candidates:
        return None
    arity = len(params)
    same_arity = [c for c in candidates if int(c.get("arity", -1)) == arity]
    if not same_arity:
        return candidates[0] if len(candidates) == 1 else None
    if len(same_arity) == 1:
        return same_arity[0]
    member_jvm_types = [_jvm_simple_type_name(pt) for pt in params]
    best: dict[str, Any] | None = None
    best_score = -1
    for cand in same_arity:
        score = 0
        cand_types = [_source_simple_type_name(t) for t in (cand.get("paramTypes") or [])]
        if cand_types == member_jvm_types:
            score += 100
        else:
            score += sum(2 for a, b in zip(cand_types, member_jvm_types) if a == b)
        cand_names = [to_snake_case(str(n)) for n in (cand.get("paramNames") or [])]
        score += sum(1 for a, b in zip(cand_names, param_names) if a == b)
        if score > best_score:
            best_score = score
            best = cand
    return best


def _match_method_doc_entry(
    member: AdmittedMember, candidates: list[dict[str, Any]]
) -> dict[str, Any] | None:
    return _match_method_doc_entry_for_sig(member.params, member.param_names, candidates)


def _lookup_method_doc_for_sig(
    *,
    owner_internal: str,
    java_name: str,
    params: list[JvmType],
    param_names: list[str],
    is_constructor: bool,
    class_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> dict[str, Any] | None:
    if not javadoc_catalog:
        return None
    methods_map = javadoc_catalog.get("methods") or {}

    visited: set[str] = set()
    queue = [owner_internal]
    while queue:
        owner = queue.pop(0)
        if owner in visited:
            continue
        visited.add(owner)
        owner_methods = methods_map.get(owner)
        if isinstance(owner_methods, dict):
            candidates = owner_methods.get(java_name)
            if isinstance(candidates, list) and candidates:
                matched = _match_method_doc_entry_for_sig(params, param_names, candidates)
                if matched is not None:
                    return matched
        if is_constructor:
            break
        cls_info = class_by_name.get(owner)
        if cls_info is not None:
            if cls_info.super_name and cls_info.super_name in class_by_name:
                queue.append(cls_info.super_name)
            for iface in cls_info.interfaces:
                if iface in class_by_name:
                    queue.append(iface)
    return None


def _lookup_method_doc(
    member: AdmittedMember,
    admitted_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> dict[str, Any] | None:
    return _lookup_method_doc_for_sig(
        owner_internal=member.owner_internal,
        java_name="<init>" if member.is_constructor else member.name,
        params=member.params,
        param_names=member.param_names,
        is_constructor=member.is_constructor,
        class_by_name=admitted_by_name,
        javadoc_catalog=javadoc_catalog,
    )


def _format_method_docstring(member: AdmittedMember, doc: dict[str, Any] | None) -> str | None:
    if not doc:
        return None
    sections: list[str] = []
    body = str(doc.get("description") or doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    raw_params = doc.get("params") or {}
    if isinstance(raw_params, dict) and raw_params:
        doc_param_names = list(doc.get("paramNames") or [])
        arg_lines: list[str] = []
        if len(doc_param_names) == len(member.param_names):
            for jname, pyname in zip(doc_param_names, member.param_names):
                pdesc = str(raw_params.get(jname, "")).strip()
                if pdesc:
                    arg_lines.append(f"    {pyname}: {pdesc}")
        else:
            for jname, pdesc in raw_params.items():
                cleaned = str(pdesc).strip()
                if cleaned:
                    arg_lines.append(f"    {to_snake_case(str(jname))}: {cleaned}")
        if arg_lines:
            sections.append("Args:\n" + "\n".join(arg_lines))
    returns = str(doc.get("returns") or "").strip()
    if returns and not member.is_constructor:
        sections.append(f"Returns:\n    {returns}")
    throws_list = doc.get("throws") or []
    if isinstance(throws_list, list) and throws_list:
        raise_lines: list[str] = []
        for item in throws_list:
            if isinstance(item, dict):
                exc_type = str(item.get("type") or "").strip()
                exc_desc = str(item.get("description") or "").strip()
                if exc_type and exc_desc:
                    raise_lines.append(f"    {exc_type}: {exc_desc}")
                elif exc_type:
                    raise_lines.append(f"    {exc_type}")
        if raise_lines:
            sections.append("Raises:\n" + "\n".join(raise_lines))
    deprecated = str(doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _format_overloaded_method_docstring(
    overloads: list[AdmittedMember],
    admitted_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> str | None:
    if not javadoc_catalog:
        return None
    docs: list[str] = []
    seen: set[str] = set()
    for m in overloads:
        doc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
        formatted = _format_method_docstring(m, doc)
        if formatted and formatted not in seen:
            seen.add(formatted)
            docs.append(formatted)
    if not docs:
        return None
    if len(docs) == 1:
        return docs[0]
    first_summary = docs[0].splitlines()[0]
    if all(d.splitlines()[0] == first_summary for d in docs):
        return docs[0]
    return "\n\n".join(docs)


def render_python_sdk_package(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    output_dir: Path,
    *,
    javadoc_catalog: dict[str, Any] | None = None,
    all_by_name: dict[str, ClassInfo] | None = None,
) -> None:
    """Render the complete ``turboism`` Python SDK package + ``.pyi`` stubs + embedded worker runtime."""
    pkg_root = output_dir / "turboism"
    pkg_root.mkdir(parents=True, exist_ok=True)
    (pkg_root / "py.typed").write_text("", encoding="utf-8")

    # Group top-level classes by Python subpackage (dev.turboism.sdk.<subpkg> -> turboism.<subpkg>)
    by_module: dict[str, list[ClassInfo]] = defaultdict(list)
    children_by_outer: dict[str, list[ClassInfo]] = defaultdict(list)
    members_by_owner: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        if not m.is_field_getter:
            members_by_owner[m.owner_internal].append(m)

    admitted_by_name = {c.name: c for c in admitted_classes}
    lookup_by_name = all_by_name if all_by_name is not None else admitted_by_name
    kinds = _classify_admitted_classes(admitted_classes)
    closable_names = {
        c.name
        for c in admitted_classes
        if kinds[c.name] == "obj" and _is_closable_class(c, lookup_by_name)
    }
    emitted_bases = compute_emitted_bases(admitted_classes, admitted_by_name, kinds)
    validate_c3_mro(admitted_classes, emitted_bases, kinds, closable_names=closable_names)
    sdk_type_index = build_sdk_type_index(admitted_classes)
    promoted_properties = collect_record_promoted_properties(
        admitted_classes, admitted_by_name, kinds, members_by_owner
    )
    for cls in admitted_classes:
        if "$" in cls.name:
            outer = cls.name.rsplit("$", 1)[0]
            if outer in admitted_by_name:
                children_by_outer[outer].append(cls)
                continue
        rel = cls.name[len(SDK_PREFIX) :]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)  # "" for root dev.turboism.sdk.*
        by_module[mod_key].append(cls)

    # Ensure every intermediate package directory has __init__.py and __init__.pyi
    all_mod_keys: set[str] = {""}
    for mod_key in list(by_module.keys()):
        if mod_key:
            parts = mod_key.split(".")
            for i in range(1, len(parts) + 1):
                all_mod_keys.add(".".join(parts[:i]))

    for mod_key in sorted(all_mod_keys):
        mod_dir = pkg_root if not mod_key else pkg_root / Path(*mod_key.split("."))
        mod_dir.mkdir(parents=True, exist_ok=True)
        classes_here = by_module.get(mod_key, [])
        child_submodules = sorted(
            {
                other.split(".")[len(mod_key.split(".")) if mod_key else 0]
                for other in all_mod_keys
                if other
                and (
                    (not mod_key and "." not in other)
                    or (
                        mod_key
                        and other.startswith(mod_key + ".")
                        and "." not in other[len(mod_key) + 1 :]
                    )
                )
            }
        )
        py_code, pyi_code = render_module_files(
            mod_key,
            classes_here,
            child_submodules,
            children_by_outer,
            members_by_owner,
            constants_by_owner,
            admitted_by_name,
            kinds,
            emitted_bases,
            sdk_type_index=sdk_type_index,
            javadoc_catalog=javadoc_catalog,
            promoted_properties=promoted_properties,
            closable_names=closable_names,
        )
        (mod_dir / "__init__.py").write_text(py_code, encoding="utf-8")
        (mod_dir / "__init__.pyi").write_text(pyi_code, encoding="utf-8")

    # Emit compact dispatch-table fingerprint, canonical member keys, and admitted TurboismEvent types
    table_hash = compute_dispatch_table_hash(members)
    event_types = _collect_turboism_event_types(admitted_by_name)
    event_delivery_modes = _collect_event_delivery_modes(admitted_by_name, event_types)
    dispatch_table_lines = [
        '"""Build-time generated dispatch table fingerprint and canonical member keys."""',
        "from __future__ import annotations",
        "",
        f"TABLE_HASH: str = {table_hash!r}",
        "MEMBER_KEYS: tuple[str, ...] = (",
        *[f"    {canonical_member_key(m)!r}," for m in members],
        ")",
        "EVENT_TYPES: frozenset[str] = frozenset((",
        *[f"    {et!r}," for et in event_types],
        "))",
        "EVENT_DELIVERY_MODES: dict[str, str] = {",
        *[f"    {et!r}: {mode!r}," for et, mode in event_delivery_modes.items()],
        "}",
        "",
    ]
    (pkg_root / "_dispatch_table.py").write_text("\n".join(dispatch_table_lines), encoding="utf-8")

    # Copy pure-Python runtime core and emit deterministic sdk-files.txt index
    runtime_src = ROOT / "scripts/python_sdk_template/_runtime.py"
    if runtime_src.is_file():
        (pkg_root / "_runtime.py").write_bytes(runtime_src.read_bytes())
    manifest_entries = sorted(
        path.relative_to(output_dir).as_posix() for path in pkg_root.rglob("*") if path.is_file()
    )
    (output_dir / "sdk-files.txt").write_text("\n".join(manifest_entries) + "\n", encoding="utf-8")


_TURBOISM_EVENT_ROOTS: frozenset[str] = frozenset(
    {
        "dev/turboism/sdk/event/EventBus$TurboismEvent",
        "dev/turboism/sdk/event/TurboismEvent",
    }
)


def _collect_turboism_event_types(
    admitted_by_name: dict[str, ClassInfo],
) -> tuple[str, ...]:
    """Return sorted JVM binary names of all admitted classes assignable to TurboismEvent."""
    memo: dict[str, bool] = {}

    def _is_event_type(internal_name: str, visiting: set[str]) -> bool:
        if internal_name in _TURBOISM_EVENT_ROOTS:
            return True
        if internal_name in memo:
            return memo[internal_name]
        if internal_name in visiting:
            return False
        cls = admitted_by_name.get(internal_name)
        if cls is None:
            return False
        visiting.add(internal_name)
        result = False
        if cls.super_name and _is_event_type(cls.super_name, visiting):
            result = True
        else:
            for iface in cls.interfaces:
                if _is_event_type(iface, visiting):
                    result = True
                    break
        visiting.remove(internal_name)
        memo[internal_name] = result
        return result

    event_types = [
        name.replace("/", ".") for name in admitted_by_name if _is_event_type(name, set())
    ]
    event_types.sort()
    return tuple(event_types)


def _collect_event_delivery_modes(
    admitted_by_name: dict[str, ClassInfo],
    event_types: tuple[str, ...],
) -> dict[str, str]:
    """Extract declared @TurboismEvent.Delivery modes for all concrete admitted SDK event types."""
    modes: dict[str, str] = {}
    missing: list[str] = []
    for binary_name in event_types:
        internal_name = binary_name.replace(".", "/")
        if internal_name in _TURBOISM_EVENT_ROOTS:
            continue
        cls = admitted_by_name.get(internal_name)
        if cls is None:
            continue
        if cls.access & (ACC_INTERFACE | ACC_ABSTRACT):
            continue
        mode = _extract_event_delivery_mode(cls.attributes)
        if mode is None:
            missing.append(binary_name)
        else:
            modes[binary_name] = mode
    if missing:
        raise ValueError(
            "Concrete SDK TurboismEvent classes missing @TurboismEvent.Delivery: "
            + ", ".join(missing)
        )
    return modes


def _resolve_base_expr(
    base_internal: str,
    current_mod: str,
    enclosing_chain: list[str],
    deferred_to_module_scope: bool,
    admitted_by_name: dict[str, ClassInfo],
    cross_mod_aliases: dict[str, str],
) -> str:
    base_mod = _module_key_for_class(base_internal, admitted_by_name)
    base_top = _top_level_internal(base_internal, admitted_by_name)
    qual = _qual_name_in_module(base_internal, admitted_by_name)
    if base_mod != current_mod:
        alias = cross_mod_aliases[base_top]
        if "." in qual:
            return alias + "." + qual.split(".", 1)[1]
        return alias
    if not deferred_to_module_scope and enclosing_chain and "$" in base_internal:
        parent = base_internal.rsplit("$", 1)[0]
        if parent == enclosing_chain[-1]:
            return _simple_py_name(base_internal)
    return qual


def _collect_admitted_ancestors(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
) -> set[str]:
    """Collect all admitted direct and transitive ancestor interfaces and superclasses of ``cls``."""
    ancestors: set[str] = set()
    queue: list[str] = [i for i in cls.interfaces if i in admitted_by_name]
    if cls.super_name and cls.super_name in admitted_by_name:
        queue.append(cls.super_name)
    while queue:
        anc_name = queue.pop(0)
        if anc_name in ancestors:
            continue
        ancestors.add(anc_name)
        anc_cls = admitted_by_name[anc_name]
        for parent_iface in anc_cls.interfaces:
            if parent_iface in admitted_by_name and parent_iface not in ancestors:
                queue.append(parent_iface)
        if (
            anc_cls.super_name
            and anc_cls.super_name in admitted_by_name
            and anc_cls.super_name not in ancestors
        ):
            queue.append(anc_cls.super_name)
    return ancestors


def _is_zero_arg_instance_accessor_group(overloads: list[AdmittedMember]) -> bool:
    """Return True if ``overloads`` is a single non-static, zero-arg, non-void instance method."""
    if len(overloads) != 1:
        return False
    m = overloads[0]
    if m.is_static or m.is_constructor or m.is_field_getter:
        return False
    if len(m.params) != 0:
        return False
    return m.return_type.descriptor != "V"


def collect_record_promoted_properties(
    admitted_classes: list[ClassInfo],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> dict[str, set[str]]:
    """Collect ``owner_internal -> {snake_name}`` methods to emit as read-only ``@property``.

    Whenever an admitted ``SdkRecord`` declares a record component whose Python ``snake_name``
    matches a zero-arg instance accessor method declared on any direct or transitive admitted
    ancestor interface, that accessor is promoted to a read-only ``@property`` on:
      - the declaring ancestor interface(s),
      - every admitted non-record subtype (e.g. ``BeforeVeto`` proxies, sub-interfaces) declaring
        a matching zero-arg instance accessor, and
      - any admitted record declaring a non-component zero-arg override of that accessor.

    Parameterized methods, static factory methods, void methods, and methods without a colliding
    admitted record component are never promoted.
    """
    grouped_by_owner: dict[str, dict[str, list[AdmittedMember]]] = {}
    for cls in admitted_classes:
        grouped: dict[str, list[AdmittedMember]] = defaultdict(list)
        for m in members_by_owner.get(cls.name, []):
            if m.is_constructor or m.is_field_getter:
                continue
            grouped[m.snake_name].append(m)
        grouped_by_owner[cls.name] = grouped

    ancestors_by_class: dict[str, set[str]] = {
        cls.name: _collect_admitted_ancestors(cls, admitted_by_name) for cls in admitted_classes
    }

    promoted_by_ancestor: dict[str, set[str]] = defaultdict(set)
    for cls in admitted_classes:
        if kinds.get(cls.name) != "rec":
            continue
        rec_fields = {to_snake_case(comp.name) for comp in cls.attributes.record_components}
        if not rec_fields:
            continue
        for anc_name in ancestors_by_class[cls.name]:
            anc_grouped = grouped_by_owner.get(anc_name, {})
            for snake_name in rec_fields:
                ovs = anc_grouped.get(snake_name)
                if ovs and _is_zero_arg_instance_accessor_group(ovs):
                    promoted_by_ancestor[anc_name].add(snake_name)

    if not promoted_by_ancestor:
        return {}

    promoted_by_owner: dict[str, set[str]] = defaultdict(set)
    for cls in admitted_classes:
        candidate_names: set[str] = set(promoted_by_ancestor.get(cls.name, ()))
        for anc_name in ancestors_by_class[cls.name]:
            if anc_name in promoted_by_ancestor:
                candidate_names.update(promoted_by_ancestor[anc_name])
        if not candidate_names:
            continue
        rec_fields = (
            {to_snake_case(comp.name) for comp in cls.attributes.record_components}
            if kinds.get(cls.name) == "rec"
            else set()
        )
        cls_grouped = grouped_by_owner.get(cls.name, {})
        for snake_name in candidate_names:
            if snake_name in rec_fields:
                continue
            ovs = cls_grouped.get(snake_name)
            if ovs and _is_zero_arg_instance_accessor_group(ovs):
                promoted_by_owner[cls.name].add(snake_name)

    return dict(promoted_by_owner)


def _collect_record_inherited_static_method_names(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> set[str]:
    """Collect Python snake_case names of static factory methods declared on admitted ancestor interfaces."""
    names: set[str] = set()
    for iface_name in _collect_admitted_ancestors(cls, admitted_by_name):
        for m in members_by_owner.get(iface_name, []):
            if m.is_constructor or m.is_field_getter or not m.is_static:
                continue
            names.add(m.snake_name)
    return names


def render_class_def(
    cls: ClassInfo,
    indent: str,
    current_mod: str,
    enclosing_chain: list[str],
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    emitted_bases: dict[str, list[str]],
    cross_mod_aliases: dict[str, str],
    *,
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    pyi_imports: dict[str, str] | None = None,
    pyi_type_vars: dict[str, str] | None = None,
    deferred_class_name: str | None = None,
    javadoc_catalog: dict[str, Any] | None = None,
    promoted_properties: dict[str, set[str]] | None = None,
    closable_names: set[str] | None = None,
) -> tuple[list[str], list[str], list[ClassInfo]]:
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(list(admitted_by_name.values()))
    if closable_names is None:
        closable_names = {
            c.name
            for c in admitted_by_name.values()
            if kinds.get(c.name) == "obj" and _is_closable_class(c, admitted_by_name)
        }
    current_mod_key = current_mod
    py_lines: list[str] = []
    pyi_lines: list[str] = []
    deferred_py_classes: list[ClassInfo] = []
    simple_name = _simple_py_name(cls.name)
    py_class_name = deferred_class_name or simple_name
    deferred_to_module_scope = deferred_class_name is not None
    bname = cls.name.replace("/", ".")
    cls_members = list(members_by_owner.get(cls.name, []))
    cls_constants = constants_by_owner.get(cls.name, [])

    # Topologically sort direct nested classes so sibling bases precede sibling subclasses
    raw_nested = children_by_outer.get(cls.name, [])
    nested_internal_names = {c.name for c in raw_nested}
    nested = topological_sort_classes(
        raw_nested,
        lambda c: {b for b in emitted_bases.get(c.name, []) if b in nested_internal_names},
    )
    nested_py_names: set[str] = {_simple_py_name(c.name) for c in nested}

    kind = kinds[cls.name]
    is_enum = kind == "enum"
    is_rec = kind == "rec"
    is_exc = kind == "exc"
    record_field_names: set[str] = set()

    if is_rec:
        cls_members.extend(
            _collect_record_inherited_methods(cls, admitted_by_name, members_by_owner)
        )

    # Determine which nested classes must be deferred in .py because they inherit from an enclosing
    # class (or from another already-deferred sibling).
    active_enclosing = set(enclosing_chain) | {cls.name}
    deferred_nested_set: set[str] = set()
    for child in nested:
        child_bases = emitted_bases.get(child.name, [])
        if any(b in active_enclosing or b in deferred_nested_set for b in child_bases):
            deferred_nested_set.add(child.name)

    enum_constants: list[tuple[str, bool, str, bool, str]] = []
    cls_deprecated, cls_dep_since, cls_dep_for_removal = _extract_deprecation(cls.attributes)
    cls_type_doc = ((javadoc_catalog or {}).get("types") or {}).get(cls.name)
    cls_dep_note = _clean_deprecation_note(
        cls_type_doc.get("deprecated") if isinstance(cls_type_doc, dict) else ""
    )
    cls_py_qual = _qual_name_in_module(cls.name, admitted_by_name)
    class_doc = _format_class_docstring(cls, javadoc_catalog, is_rec=is_rec)
    class_doc_lines = _format_docstring_lines(class_doc, indent + "    ")
    cls_pyi_dep = (
        _format_pyi_deprecated_decorator(
            cls_py_qual, cls_dep_since, cls_dep_note, cls_dep_for_removal
        )
        if cls_deprecated
        else None
    )

    def _with_deprecation_doc(
        base_doc: str | None,
        symbol: str,
        since: str,
        note: str,
        for_removal: bool,
    ) -> str:
        dep_line = _format_deprecation_message(symbol, since, note, for_removal)
        if base_doc:
            if "Deprecated:" in base_doc or dep_line in base_doc:
                return base_doc
            return f"{base_doc}\n\nDeprecated:\n    {dep_line}"
        return f"Deprecated:\n    {dep_line}"

    if is_enum:
        raw_bases = emitted_bases.get(cls.name, [])
        if raw_bases:
            py_base_list = ", ".join(
                [
                    "SdkEnum",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            deferred_to_module_scope,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
            pyi_base_list = ", ".join(
                [
                    "SdkEnum",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            False,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
        else:
            py_base_list = "SdkEnum"
            pyi_base_list = "SdkEnum"
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")
        owner_fields_doc = ((javadoc_catalog or {}).get("fields") or {}).get(cls.name)
        for f in cls.fields:
            if not ((f.access & ACC_ENUM) and (f.access & ACC_PUBLIC)):
                continue
            f_dep, f_since, f_for_removal = _extract_deprecation(f.attributes)
            fdoc = owner_fields_doc.get(f.name) if isinstance(owner_fields_doc, dict) else None
            f_note = _clean_deprecation_note(
                fdoc.get("deprecated") if isinstance(fdoc, dict) else ""
            )
            enum_constants.append((f.name, f_dep, f_since, f_for_removal, f_note))
        enum_type_ann = _qual_name_in_module(cls.name, admitted_by_name)
        for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
            safe_c = _safe_ident(c_name)
            field_doc = _format_field_docstring(cls.name, c_name, javadoc_catalog)
            if f_dep or cls_deprecated:
                use_since = f_since if f_dep else cls_dep_since
                use_note = f_note or (cls_dep_note if cls_deprecated else "")
                use_for_removal = f_for_removal if f_dep else cls_dep_for_removal
                field_doc = _with_deprecation_doc(
                    field_doc, f"{cls_py_qual}.{safe_c}", use_since, use_note, use_for_removal
                )
            field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
            py_lines.append(f"{indent}    {safe_c}: Any")
            py_lines.extend(field_doc_lines)
            pyi_lines.append(f"{indent}    {safe_c}: {enum_type_ann}")
            pyi_lines.extend(field_doc_lines)
        if not enum_constants and not nested and not cls_members and not cls_constants:
            py_lines.append(f"{indent}    pass")
    elif is_rec:
        raw_bases = emitted_bases.get(cls.name, [])
        if raw_bases:
            py_base_list = ", ".join(
                [
                    "SdkRecord",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            deferred_to_module_scope,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
            pyi_base_list = ", ".join(
                [
                    "SdkRecord",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            False,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
            inherited_static_method_names = _collect_record_inherited_static_method_names(
                cls, admitted_by_name, members_by_owner
            )
        else:
            py_base_list = "SdkRecord"
            pyi_base_list = "SdkRecord"
            inherited_static_method_names = set()
        comps = cls.attributes.record_components
        rec_type_params = parse_class_type_params(cls.attributes.signature) or None
        py_lines.append(f"{indent}@dataclass(frozen=True)")
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__: ClassVar[str] = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}@dataclass(frozen=True)")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")
        for comp in comps:
            sc = to_snake_case(comp.name)
            record_field_names.add(sc)
            t, _ = parse_type(comp.descriptor)
            comp_generic = parse_field_signature(comp.attributes.signature)
            hint = python_type_hint(
                t,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=comp_generic,
                type_var_bounds=rec_type_params,
            )
            py_lines.append(f"{indent}    {sc}: Any = None")
            if sc in inherited_static_method_names:
                pyi_lines.append(f"{indent}    {sc}: {hint} = ...  # type: ignore[assignment]")
            else:
                pyi_lines.append(f"{indent}    {sc}: {hint} = ...")
        if cls_deprecated:
            warn_call = _format_warn_deprecated_call(
                cls_py_qual, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
            py_lines.append(f"{indent}    def __post_init__(self) -> None:")
            py_lines.append(f"{indent}        {warn_call}")
        if cls.name in LEGACY_PYTHON_COMPAT_RECORD_OBJECT_METHODS:
            py_lines.append(f"{indent}    def equals(self, o: Any) -> bool:")
            py_lines.append(f"{indent}        return self == o")
            py_lines.append(f"{indent}    def hash_code(self) -> int:")
            py_lines.append(f"{indent}        return self._record_hash_code()")
            py_lines.append(f"{indent}    def to_string(self) -> str:")
            py_lines.append(f"{indent}        return repr(self)")
            pyi_lines.append(f"{indent}    def equals(self, o: Any) -> bool: ...")
            pyi_lines.append(f"{indent}    def hash_code(self) -> int: ...")
            pyi_lines.append(f"{indent}    def to_string(self) -> str: ...")
        if not comps and not nested and not cls_constants and not cls_deprecated:
            py_lines.append(f"{indent}    pass")
    else:
        raw_bases = emitted_bases.get(cls.name, [])
        is_closable_obj = (not is_exc) and (cls.name in closable_names)
        if raw_bases:
            py_base_parts = [
                _resolve_base_expr(
                    b,
                    current_mod,
                    enclosing_chain,
                    deferred_to_module_scope,
                    admitted_by_name,
                    cross_mod_aliases,
                )
                for b in raw_bases
            ]
            pyi_base_parts = [
                _resolve_base_expr(
                    b,
                    current_mod,
                    enclosing_chain,
                    False,
                    admitted_by_name,
                    cross_mod_aliases,
                )
                for b in raw_bases
            ]
            if is_closable_obj and not any(b in closable_names for b in raw_bases):
                py_base_parts.append("ClosableSdkObject")
                pyi_base_parts.append("ClosableSdkObject")
            py_base_list = ", ".join(py_base_parts)
            pyi_base_list = ", ".join(pyi_base_parts)
        else:
            py_base_list = (
                "SdkException"
                if is_exc
                else ("ClosableSdkObject" if is_closable_obj else "SdkObject")
            )
            pyi_base_list = py_base_list
        generic_cls_spec = _PYI_GENERIC_SDK_CLASSES.get(cls.name)
        if generic_cls_spec is not None:
            _java_tv, py_tv, bound_expr = generic_cls_spec
            if pyi_type_vars is not None:
                pyi_type_vars[py_tv] = bound_expr
            pyi_base_list = f"{pyi_base_list}, Generic[{py_tv}]"
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")

    # Emit public static final constants (compile-time literals and runtime-initialized descriptors)
    for const in cls_constants:
        hint = python_type_hint(
            const.jvm_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            generic_type=const.generic_type,
            type_var_bounds=const.type_var_bounds,
        )
        ann = f"ClassVar[{hint}]" if is_rec else f"Final[{hint}]"
        field_doc = _format_field_docstring(cls.name, const.name, javadoc_catalog)
        const_is_dep = const.deprecated or cls_deprecated
        const_dep_kwargs = ""
        if const_is_dep:
            owner_fields = ((javadoc_catalog or {}).get("fields") or {}).get(cls.name)
            fdoc = owner_fields.get(const.name) if isinstance(owner_fields, dict) else None
            f_note = _clean_deprecation_note(
                fdoc.get("deprecated") if isinstance(fdoc, dict) else ""
            )
            use_since = const.deprecated_since if const.deprecated else cls_dep_since
            use_note = f_note or (cls_dep_note if cls_deprecated else "")
            use_for_removal = (
                const.deprecated_for_removal if const.deprecated else cls_dep_for_removal
            )
            const_dep_kwargs = (
                f", deprecated_symbol={f'{cls_py_qual}.{const.python_name}'!r}"
                f", deprecated_since={use_since!r}"
                f", deprecated_replacement={use_note!r}"
                f", deprecated_for_removal={use_for_removal!r}"
            )
            field_doc = _with_deprecation_doc(
                field_doc,
                f"{cls_py_qual}.{const.python_name}",
                use_since,
                use_note,
                use_for_removal,
            )
        field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
        if const.literal_expr is not None:
            if const_is_dep:
                if is_rec:
                    py_lines.append(
                        f"{indent}    {const.python_name} = _SdkDeprecatedConstant({const.literal_expr}{const_dep_kwargs})"
                    )
                else:
                    py_lines.append(
                        f"{indent}    {const.python_name}: {ann} = _SdkDeprecatedConstant({const.literal_expr}{const_dep_kwargs})  # type: ignore[assignment]"
                    )
            else:
                py_lines.append(f"{indent}    {const.python_name}: {ann} = {const.literal_expr}")
        else:
            assert const.method_id is not None
            if is_rec:
                py_lines.append(
                    f"{indent}    {const.python_name} = _SdkStaticField({const.method_id}{const_dep_kwargs})"
                )
            else:
                py_lines.append(
                    f"{indent}    {const.python_name}: {ann} = _SdkStaticField({const.method_id}{const_dep_kwargs})  # type: ignore[assignment]"
                )
        py_lines.extend(field_doc_lines)
        pyi_lines.append(f"{indent}    {const.python_name}: {ann}")
        pyi_lines.extend(field_doc_lines)

    # Nested types: emit inline ones in .py and all nested ones in .pyi
    next_enclosing = [*enclosing_chain, cls.name]
    for child in nested:
        if child.name in deferred_nested_set:
            # In .pyi keep nested inside outer class; defer .py emission until after outer class body
            _skip_py, c_pyi, _sub_def = render_class_def(
                child,
                indent + "    ",
                current_mod,
                next_enclosing,
                children_by_outer,
                members_by_owner,
                constants_by_owner,
                admitted_by_name,
                kinds,
                emitted_bases,
                cross_mod_aliases,
                sdk_type_index=sdk_type_index,
                pyi_imports=pyi_imports,
                pyi_type_vars=pyi_type_vars,
                javadoc_catalog=javadoc_catalog,
                promoted_properties=promoted_properties,
                closable_names=closable_names,
            )
            pyi_lines.extend(c_pyi)
            deferred_py_classes.append(child)
        else:
            c_py, c_pyi, sub_deferred = render_class_def(
                child,
                indent + "    ",
                current_mod,
                next_enclosing,
                children_by_outer,
                members_by_owner,
                constants_by_owner,
                admitted_by_name,
                kinds,
                emitted_bases,
                cross_mod_aliases,
                sdk_type_index=sdk_type_index,
                pyi_imports=pyi_imports,
                pyi_type_vars=pyi_type_vars,
                javadoc_catalog=javadoc_catalog,
                promoted_properties=promoted_properties,
                closable_names=closable_names,
            )
            py_lines.extend(c_py)
            pyi_lines.extend(c_pyi)
            deferred_py_classes.extend(sub_deferred)

    # Group methods by snake_name
    grouped_methods: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in cls_members:
        if is_enum and m.name in ("values", "valueOf"):
            continue
        if (is_rec or is_exc) and m.is_constructor:
            continue
        if is_rec and not m.is_static and m.snake_name in record_field_names and len(m.params) == 0:
            continue
        grouped_methods[m.snake_name].append(m)

    used_names: set[str] = record_field_names | nested_py_names | set(grouped_methods.keys())

    def _append_pyi_def(signature: str, doc_text: str | None) -> None:
        doc_lines = _format_docstring_lines(doc_text, indent + "        ")
        if doc_lines:
            pyi_lines.append(signature)
            pyi_lines.extend(doc_lines)
            pyi_lines.append(f"{indent}        ...")
        else:
            pyi_lines.append(f"{signature} ...")

    def _overload_doc_for_stub(
        source_members: list[AdmittedMember],
    ) -> str | None:
        if not javadoc_catalog or not source_members:
            return None
        if len(source_members) == 1:
            m = source_members[0]
            return _format_method_docstring(
                m, _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
            )
        return _format_overloaded_method_docstring(
            source_members, admitted_by_name, javadoc_catalog
        )

    def _member_deprecation_call(
        member: AdmittedMember,
        emitted_symbol: str,
        doc: dict[str, Any] | None,
    ) -> str | None:
        if member.deprecated:
            note = _clean_deprecation_note(doc.get("deprecated") if isinstance(doc, dict) else "")
            return _format_warn_deprecated_call(
                emitted_symbol,
                member.deprecated_since,
                note,
                member.deprecated_for_removal,
            )
        if cls_deprecated:
            return _format_warn_deprecated_call(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _member_pyi_deprecated(
        member: AdmittedMember,
        emitted_symbol: str,
        doc: dict[str, Any] | None,
    ) -> str | None:
        if member.deprecated:
            note = _clean_deprecation_note(doc.get("deprecated") if isinstance(doc, dict) else "")
            return _format_pyi_deprecated_decorator(
                emitted_symbol, member.deprecated_since, note, member.deprecated_for_removal
            )
        if cls_deprecated:
            return _format_pyi_deprecated_decorator(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _overload_pyi_deprecated(
        source_members: list[AdmittedMember],
        emitted_symbol: str,
    ) -> str | None:
        if source_members and all(m.deprecated for m in source_members):
            first = source_members[0]
            first_doc = _lookup_method_doc(first, admitted_by_name, javadoc_catalog)
            note = _clean_deprecation_note(
                first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
            )
            return _format_pyi_deprecated_decorator(
                emitted_symbol,
                first.deprecated_since,
                note,
                all(m.deprecated_for_removal for m in source_members),
            )
        if cls_deprecated:
            return _format_pyi_deprecated_decorator(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _overloaded_deprecation_call(
        members_group: list[AdmittedMember],
        emitted_symbol: str,
    ) -> str | None:
        if members_group and all(m.deprecated for m in members_group):
            first = members_group[0]
            first_doc = _lookup_method_doc(first, admitted_by_name, javadoc_catalog)
            note = _clean_deprecation_note(
                first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
            )
            return _format_warn_deprecated_call(
                emitted_symbol,
                first.deprecated_since,
                note,
                all(m.deprecated_for_removal for m in members_group),
            )
        if cls_deprecated:
            return _format_warn_deprecated_call(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        dep_members = [m for m in members_group if m.deprecated]
        if dep_members:
            rules: list[tuple[tuple[str | None, ...], str, str, str, bool]] = []
            for m in dep_members:
                mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
                note = _clean_deprecation_note(
                    mdoc.get("deprecated") if isinstance(mdoc, dict) else ""
                )
                specs = tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
                rules.append(
                    (specs, emitted_symbol, m.deprecated_since, note, m.deprecated_for_removal)
                )
            active_specs = tuple(
                tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
                for m in members_group
                if not m.deprecated
            )
            return (
                f"_warn_deprecated_overload(args, {tuple(rules)!r}, {active_specs!r}, stacklevel=3)"
            )
        return None

    for snake_name, overloads in sorted(grouped_methods.items()):
        if snake_name == "__init__":
            if len(overloads) == 1:
                m = overloads[0]
                sig_params = ", ".join(["self", *m.param_names])
                arg_tuple = ", ".join(m.param_names)
                if len(m.param_names) == 1:
                    arg_tuple += ","
                raw_mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
                mdoc = _format_method_docstring(m, raw_mdoc)
                warn_call = _member_deprecation_call(m, cls_py_qual, raw_mdoc)
                py_lines.append(f"{indent}    def __init__({sig_params}) -> None:")
                py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f"{indent}        _h = _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r})"
                )
                py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
                typed_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds)}"
                            for idx, (pn, pt) in enumerate(zip(m.param_names, m.params))
                        ],
                    ]
                )
                pyi_dep = _member_pyi_deprecated(m, cls_py_qual, raw_mdoc)
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                _append_pyi_def(f"{indent}    def __init__({typed_params}) -> None:", mdoc)
            else:
                ctor_read_only = all(m.is_read_only for m in overloads)
                ov_doc = _format_overloaded_method_docstring(
                    overloads, admitted_by_name, javadoc_catalog
                )
                warn_call = _overloaded_deprecation_call(overloads, cls_py_qual)
                deduped = deduplicate_overloads(
                    overloads, sdk_type_index, current_mod_key, pyi_imports
                )
                ov_meta = _build_overload_bind_metadata(deduped)
                py_lines.append(
                    f"{indent}    def __init__(self, *args: Any, **kwargs: Any) -> None:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.__init__", {ov_meta!r}, args, kwargs)'
                )
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f'{indent}        _h = _invoke_overload("{bname}", "<init>", None, args, read_only={ctor_read_only!r})'
                )
                py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
                for typed_param_list, _ret, source_members in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if len(deduped) > 1:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_dep = _overload_pyi_deprecated(source_members, cls_py_qual)
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(f"{indent}    def __init__({typed_params}) -> None:", stub_doc)
            continue

        all_static = all(m.is_static for m in overloads)
        emitted_name = snake_name
        if is_rec and snake_name in record_field_names:
            suffix = "_factory" if all_static else "_method"
            candidate = f"{snake_name}{suffix}"
            counter = 2
            while candidate in used_names:
                candidate = f"{snake_name}{suffix}_{counter}"
                counter += 1
            emitted_name = candidate
            used_names.add(emitted_name)

        legacy_pyi_overloads = LEGACY_PYTHON_COMPAT_PYI_OVERLOADS.get((cls.name, emitted_name), ())
        method_tvar_spec = _PYI_GENERIC_METHOD_TYPE_VARS.get((cls.name, emitted_name))
        preserved_type_vars: dict[str, str] | None = None
        if method_tvar_spec is not None:
            preserved_type_vars = {}
            for java_tv, (py_tv, bound_expr) in method_tvar_spec.items():
                preserved_type_vars[java_tv] = py_tv
                if pyi_type_vars is not None:
                    pyi_type_vars[py_tv] = bound_expr
        if len(overloads) == 1:
            m = overloads[0]
            ret_hint = python_type_hint(
                m.return_type,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=m.generic_return_type,
                type_var_bounds=m.type_var_bounds,
                preserved_type_vars=preserved_type_vars,
                is_return=True,
            )
            ret_bin = _return_type_binary(m.return_type)
            ret_kw = f', return_type="{ret_bin}"' if (not m.is_read_only and ret_bin) else ""
            raw_mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
            mdoc = _format_method_docstring(m, raw_mdoc)
            warn_call = _member_deprecation_call(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
            if all_static:
                custom_payload_param = _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS.get(
                    (cls.name, emitted_name)
                )
                py_lines.append(f"{indent}    @staticmethod")
                sig_params = ", ".join(
                    f"{pn}: dict[str, Any] | None = None" if pn == custom_payload_param else pn
                    for pn in m.param_names
                )
                encoded_args = [
                    f"_wrap_custom_event_payload({pn})" if pn == custom_payload_param else pn
                    for pn in m.param_names
                ]
                arg_tuple = ", ".join(encoded_args) + ("," if len(encoded_args) == 1 else "")
                py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
                py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f"{indent}        return _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})"
                )
                typed_params = ", ".join(
                    f"{pn}: dict[str, Any] | None = None"
                    if pn == custom_payload_param
                    else f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
                    for idx, (pn, pt) in enumerate(zip(m.param_names, m.params))
                )
                if legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                pyi_dep = _member_pyi_deprecated(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                pyi_lines.append(f"{indent}    @staticmethod")
                _append_pyi_def(
                    f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                    mdoc,
                )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
            else:
                is_promoted_property = (
                    promoted_properties is not None
                    and emitted_name in promoted_properties.get(cls.name, ())
                    and len(m.params) == 0
                    and not legacy_pyi_overloads
                )
                custom_payload_param = _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS.get(
                    (cls.name, emitted_name)
                )
                sig_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: dict[str, Any] | None = None"
                            if pn == custom_payload_param
                            else pn
                            for pn in m.param_names
                        ],
                    ]
                )
                encoded_args = [
                    f"_wrap_custom_event_payload({pn})" if pn == custom_payload_param else pn
                    for pn in m.param_names
                ]
                arg_tuple = ", ".join(encoded_args) + ("," if len(encoded_args) == 1 else "")
                if is_promoted_property:
                    py_lines.append(f"{indent}    @property")
                py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
                py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                if is_exc and len(m.params) == 0:
                    if emitted_name == "message":
                        py_lines.append(
                            f'{indent}        return self._sdk_fields.get("message", str(self))'
                        )
                    else:
                        py_lines.append(
                            f'{indent}        return self._sdk_fields.get("{emitted_name}")'
                        )
                else:
                    py_lines.append(
                        f"{indent}        return self._invoke({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})"
                    )
                typed_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: dict[str, Any] | None = None"
                            if pn == custom_payload_param
                            else f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
                            for idx, (pn, pt) in enumerate(zip(m.param_names, m.params))
                        ],
                    ]
                )
                if legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                pyi_dep = _member_pyi_deprecated(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
                if is_promoted_property:
                    pyi_lines.append(f"{indent}    @property")
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                _append_pyi_def(
                    f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                    mdoc,
                )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
        else:
            java_name = overloads[0].name
            owner_bname = overloads[0].owner_binary
            ov_read_only = all(m.is_read_only for m in overloads)
            ret_bins = {_return_type_binary(m.return_type) for m in overloads}
            common_ret = next(iter(ret_bins)) if len(ret_bins) == 1 else ""
            ret_kw = f', return_type="{common_ret}"' if (not ov_read_only and common_ret) else ""
            deduped = deduplicate_overloads(
                overloads,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                preserved_type_vars=preserved_type_vars,
            )
            has_multi_pyi = len(deduped) + len(legacy_pyi_overloads) > 1
            ov_doc = _format_overloaded_method_docstring(
                overloads, admitted_by_name, javadoc_catalog
            )
            warn_call = _overloaded_deprecation_call(overloads, f"{cls_py_qual}.{emitted_name}")
            ov_meta = _build_overload_bind_metadata(deduped)
            if all_static:
                py_lines.append(f"{indent}    @staticmethod")
                py_lines.append(
                    f"{indent}    def {emitted_name}(*args: Any, **kwargs: Any) -> Any:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
                )
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f'{indent}        return _invoke_overload("{owner_bname}", "{java_name}", None, args, read_only={ov_read_only!r}{ret_kw})'
                )
                for typed_param_list, ret_hint, source_members in deduped:
                    typed_params = ", ".join(f"{pn}: {ph}" for pn, ph in typed_param_list)
                    if has_multi_pyi:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_dep = _overload_pyi_deprecated(
                        source_members, f"{cls_py_qual}.{emitted_name}"
                    )
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(
                        f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                        stub_doc,
                    )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if cls_pyi_dep:
                        pyi_lines.append(f"{indent}    {cls_pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
            else:
                py_lines.append(
                    f"{indent}    def {emitted_name}(self, *args: Any, **kwargs: Any) -> Any:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
                )
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f'{indent}        return self._invoke_overload("{owner_bname}", "{java_name}", args, read_only={ov_read_only!r}{ret_kw})'
                )
                for typed_param_list, ret_hint, source_members in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if has_multi_pyi:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_dep = _overload_pyi_deprecated(
                        source_members, f"{cls_py_qual}.{emitted_name}"
                    )
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(
                        f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                        stub_doc,
                    )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if cls_pyi_dep:
                        pyi_lines.append(f"{indent}    {cls_pyi_dep}")
                    pyi_lines.append(f"{indent}    {legacy_sig}")

    if is_enum:
        for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
            safe_c = _safe_ident(c_name)
            enum_val_expr = f'{py_class_name}("{bname}", "{c_name}")'
            if f_dep or cls_deprecated:
                use_since = f_since if f_dep else cls_dep_since
                use_note = f_note or (cls_dep_note if cls_deprecated else "")
                use_for_removal = f_for_removal if f_dep else cls_dep_for_removal
                py_lines.append(
                    f"{indent}{py_class_name}.{safe_c} = _SdkDeprecatedConstant("
                    f"{enum_val_expr}"
                    f", deprecated_symbol={f'{cls_py_qual}.{safe_c}'!r}"
                    f", deprecated_since={use_since!r}"
                    f", deprecated_replacement={use_note!r}"
                    f", deprecated_for_removal={use_for_removal!r}"
                    f")"
                )
            else:
                py_lines.append(f"{indent}{py_class_name}.{safe_c} = {enum_val_expr}")

    return py_lines, pyi_lines, deferred_py_classes


def render_module_files(
    mod_key: str,
    classes_here: list[ClassInfo],
    child_submodules: list[str],
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    emitted_bases: dict[str, list[str]],
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    javadoc_catalog: dict[str, Any] | None = None,
    promoted_properties: dict[str, set[str]] | None = None,
    closable_names: set[str] | None = None,
) -> tuple[str, str]:
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(list(admitted_by_name.values()))
    if promoted_properties is None:
        promoted_properties = collect_record_promoted_properties(
            list(admitted_by_name.values()), admitted_by_name, kinds, members_by_owner
        )
    if closable_names is None:
        closable_names = {
            c.name
            for c in admitted_by_name.values()
            if kinds.get(c.name) == "obj" and _is_closable_class(c, admitted_by_name)
        }

    def collect_subtree(c: ClassInfo) -> list[ClassInfo]:
        out = [c]
        for ch in children_by_outer.get(c.name, []):
            out.extend(collect_subtree(ch))
        return out

    mod_doc_lines = _format_docstring_lines(_format_module_docstring(mod_key, javadoc_catalog), "")
    custom_payload_owners = {owner for owner, _ in _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS}
    needs_custom_event_payload_wrapper = any(
        node.name in custom_payload_owners for cls in classes_here for node in collect_subtree(cls)
    )
    py_lines = [
        *mod_doc_lines,
        "from __future__ import annotations",
        "",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Final, Sequence",
        "",
        "from turboism._runtime import (",
        "    ClosableSdkObject,",
        "    SdkEnum,",
        "    SdkEnumValue,",
        "    SdkException,",
        "    SdkObject,",
        "    SdkRecord,",
        "    _extract_handle,",
        "    _invoke_overload,",
        "    _invoke_static,",
        "    _SdkStaticField,",
        *(("    _wrap_custom_event_payload,",) if needs_custom_event_payload_wrapper else ()),
        "    register_generated_class,",
        ")",
    ]
    pyi_lines = [
        *mod_doc_lines,
        "from __future__ import annotations",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Final, Sequence, overload",
    ]

    if not mod_key:
        py_lines.extend(
            [
                "from turboism._runtime import (",
                *(f"    {name}," for name in _ROOT_PUBLIC_RUNTIME_EXPORTS),
                ")",
            ]
        )
        root_pyi_reexports = sorted({*_ROOT_PUBLIC_BASE_EXPORTS, *_ROOT_PUBLIC_RUNTIME_EXPORTS})
        pyi_lines.extend(
            [
                "from turboism._runtime import (",
                *(f"    {name} as {name}," for name in root_pyi_reexports),
                ")",
            ]
        )
    else:
        pyi_lines.append(
            "from turboism._runtime import ClosableSdkObject, SdkEnum, SdkException, SdkFuture, SdkInputStream, SdkObject, SdkRecord"
        )

    # Collect explicit cross-module base imports needed by top-level or nested classes in this module
    local_top_names = {_simple_py_name(c.name) for c in classes_here}
    cross_mod_targets: dict[
        str, tuple[str, str]
    ] = {}  # base_top_internal -> (base_mod, base_top_simple)
    for cls in classes_here:
        for node in collect_subtree(cls):
            for base_internal in emitted_bases.get(node.name, []):
                base_mod = _module_key_for_class(base_internal, admitted_by_name)
                if base_mod != mod_key:
                    base_top = _top_level_internal(base_internal, admitted_by_name)
                    cross_mod_targets[base_top] = (base_mod, _simple_py_name(base_top))

    cross_mod_aliases: dict[str, str] = {}
    used_aliases = set(local_top_names)
    imports_by_mod: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for base_top, (base_mod, base_simple) in sorted(cross_mod_targets.items()):
        alias = base_simple
        if alias in used_aliases:
            alias = f"_base_{base_mod.replace('.', '_')}_{base_simple}"
        used_aliases.add(alias)
        cross_mod_aliases[base_top] = alias
        imports_by_mod[base_mod].append((base_simple, alias))

    for base_mod, items in sorted(imports_by_mod.items()):
        full_base_mod = f"turboism.{base_mod}" if base_mod else "turboism"
        for base_simple, alias in sorted(items):
            if alias == base_simple:
                py_lines.append(f"from {full_base_mod} import {base_simple}")
                pyi_lines.append(f"from {full_base_mod} import {base_simple}")
            else:
                py_lines.append(f"from {full_base_mod} import {base_simple} as {alias}")
                pyi_lines.append(f"from {full_base_mod} import {base_simple} as {alias}")

    # Topologically sort top-level classes so same-module base classes precede subclasses
    local_top_internals = {c.name for c in classes_here}

    def same_module_deps(c: ClassInfo) -> set[str]:
        deps: set[str] = set()
        for node in collect_subtree(c):
            for base_internal in emitted_bases.get(node.name, []):
                base_top = _top_level_internal(base_internal, admitted_by_name)
                if base_top in local_top_internals and base_top != c.name:
                    deps.add(base_top)
        return deps

    sorted_classes = topological_sort_classes(classes_here, same_module_deps)

    def collect_registrations(c: ClassInfo, prefix: str) -> list[tuple[str, str]]:
        sname = _simple_py_name(c.name)
        qual = f"{prefix}.{sname}" if prefix else sname
        regs = [(c.name.replace("/", "."), qual)]
        for ch in children_by_outer.get(c.name, []):
            regs.extend(collect_registrations(ch, qual))
        return regs

    pyi_imports: dict[str, str] = {}
    pyi_type_vars: dict[str, str] = {}
    body_py_lines: list[str] = []
    body_pyi_lines: list[str] = []

    def emit_deferred_nested(deferred_list: list[ClassInfo]) -> None:
        queue = list(deferred_list)
        while queue:
            dcls = queue.pop(0)
            qual = _qual_name_in_module(dcls.name, admitted_by_name)
            simple = _simple_py_name(dcls.name)
            tmp_name = "_Nested__" + qual.replace(".", "__")
            d_py, _d_pyi, more_deferred = render_class_def(
                dcls,
                "",
                mod_key,
                [],
                children_by_outer,
                members_by_owner,
                constants_by_owner,
                admitted_by_name,
                kinds,
                emitted_bases,
                cross_mod_aliases,
                sdk_type_index=sdk_type_index,
                pyi_imports=pyi_imports,
                pyi_type_vars=pyi_type_vars,
                deferred_class_name=tmp_name,
                javadoc_catalog=javadoc_catalog,
                promoted_properties=promoted_properties,
                closable_names=closable_names,
            )
            body_py_lines.extend(d_py)
            body_py_lines.append(f'{tmp_name}.__name__ = "{simple}"')
            body_py_lines.append(f'{tmp_name}.__qualname__ = "{qual}"')
            body_py_lines.append(f"{qual} = {tmp_name}")
            body_py_lines.append(f"del {tmp_name}")
            body_py_lines.append("")
            if more_deferred:
                queue = more_deferred + queue

    all_regs: list[tuple[str, str]] = []
    for cls in sorted_classes:
        c_py, c_pyi, deferred_nested = render_class_def(
            cls,
            "",
            mod_key,
            [],
            children_by_outer,
            members_by_owner,
            constants_by_owner,
            admitted_by_name,
            kinds,
            emitted_bases,
            cross_mod_aliases,
            sdk_type_index=sdk_type_index,
            pyi_imports=pyi_imports,
            pyi_type_vars=pyi_type_vars,
            javadoc_catalog=javadoc_catalog,
            promoted_properties=promoted_properties,
            closable_names=closable_names,
        )
        body_py_lines.extend(c_py)
        body_py_lines.append("")
        if deferred_nested:
            emit_deferred_nested(deferred_nested)
        body_pyi_lines.extend(c_pyi)
        body_pyi_lines.append("")
        all_regs.extend(collect_registrations(cls, ""))

    for alias, full_mod in sorted(pyi_imports.items()):
        pyi_lines.append(f"import {full_mod} as {alias}")

    if pyi_type_vars:
        typing_line_idx = pyi_lines.index(
            "from typing import Any, Callable, ClassVar, Final, Sequence, overload"
        )
        extra_typing = ["TypeVar"]
        if any("Generic[" in line for line in body_pyi_lines):
            extra_typing.insert(0, "Generic")
        pyi_lines[typing_line_idx] = (
            "from typing import Any, Callable, ClassVar, Final, "
            + ", ".join(extra_typing)
            + ", Sequence, overload"
        )
        pyi_lines.append("")
        for tv_name, bound_expr in sorted(pyi_type_vars.items()):
            pyi_lines.append(f'{tv_name} = TypeVar("{tv_name}", bound="{bound_expr}")')

    if any("_bind_overload_args(" in line for line in body_py_lines):
        idx = py_lines.index("    _extract_handle,")
        py_lines.insert(idx, "    _bind_overload_args,")
    if any("_SdkDeprecatedConstant(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _SdkDeprecatedConstant,")
    if any("_warn_deprecated(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _warn_deprecated,")
    if any("_warn_deprecated_overload(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _warn_deprecated_overload,")
    if any("@deprecated(" in line for line in body_pyi_lines):
        idx = pyi_lines.index("from __future__ import annotations") + 1
        pyi_lines[idx:idx] = [
            "import sys",
            "if sys.version_info >= (3, 13):",
            "    from warnings import deprecated",
            "else:",
            "    from typing_extensions import deprecated",
        ]

    py_lines.append("")
    pyi_lines.append("")
    py_lines.extend(body_py_lines)
    pyi_lines.extend(body_pyi_lines)

    top_level_names = {_simple_py_name(c.name) for c in sorted_classes} | set(child_submodules)
    nested_candidates: dict[str, list[str]] = defaultdict(list)
    for _bname, qual in all_regs:
        if "." in qual:
            leaf = qual.rsplit(".", 1)[-1]
            if leaf not in top_level_names and leaf not in (
                "On",
                "Before",
                "After",
                "Unavailable",
                "Builder",
                "Value",
            ):
                nested_candidates[leaf].append(qual)

    for bname, qual in all_regs:
        py_lines.append(f'register_generated_class("{bname}", {qual})')
    for leaf, quals in sorted(nested_candidates.items()):
        if len(quals) == 1:
            py_lines.append(f"{leaf} = {quals[0]}")
            pyi_lines.append(f"{leaf} = {quals[0]}")
        else:
            pinned = _LEGACY_NESTED_ALIAS_PINS.get((mod_key, leaf))
            if pinned is not None and pinned in quals:
                py_lines.append(f"{leaf} = {pinned}")
                pyi_lines.append(f"{leaf} = {pinned}")

    # Re-export child submodules AFTER top-level classes are defined to prevent circular imports
    if child_submodules:
        py_lines.append("")
        pyi_lines.append("")
    for sub in child_submodules:
        full_mod = f"turboism.{mod_key}.{sub}" if mod_key else f"turboism.{sub}"
        py_lines.append(f"from {full_mod} import *  # noqa: F401, F403")
        py_lines.append(f"import {full_mod} as {sub}  # noqa: F401")
        pyi_lines.append(f"from {full_mod} import *")
        pyi_lines.append(f"import {full_mod} as {sub}")

    if not mod_key:
        root_all_names = sorted(
            {
                *_ROOT_PUBLIC_BASE_EXPORTS,
                *_ROOT_PUBLIC_RUNTIME_EXPORTS,
                *(_simple_py_name(c.name) for c in sorted_classes),
                *child_submodules,
            }
        )
        all_block = [
            "",
            "__all__ = [",
            *(f'    "{name}",' for name in root_all_names),
            "]",
        ]
        py_lines.extend(all_block)
        pyi_lines.extend(all_block)

    py_lines.append("")
    pyi_lines.append("")
    return "\n".join(py_lines), "\n".join(pyi_lines)


def to_pep440_version(version: str) -> str:
    """Convert a Turboism SemVer/channel version string into a canonical PEP 440 version."""
    import re

    cleaned = version.strip()
    if cleaned.endswith("-SNAPSHOT"):
        return cleaned[: -len("-SNAPSHOT")] + ".dev0"
    nightly = re.fullmatch(r"(.+)-0\.nightly\.([1-9]\d*)", cleaned)
    if nightly:
        return f"{nightly.group(1)}.dev{nightly.group(2)}"
    pre = re.fullmatch(r"(.+)-(alpha|beta|rc)\.(0|[1-9]\d*)", cleaned)
    if pre:
        tag = {"alpha": "a", "beta": "b", "rc": "rc"}[pre.group(2)]
        return f"{pre.group(1)}{tag}{pre.group(3)}"
    return cleaned


def build_pure_python_wheel(
    dist_dir: Path,
    version: str,
    readme_text: str,
) -> Path:
    """Build a deterministic, PEP 427-compliant pure-Python wheel without external build deps."""
    import base64
    import csv
    import hashlib
    import io
    import zipfile

    pep440_version = to_pep440_version(version)
    wheel_dir = dist_dir / "dist"
    if wheel_dir.exists():
        import shutil

        shutil.rmtree(wheel_dir)
    wheel_dir.mkdir(parents=True, exist_ok=True)
    wheel_name = f"turboism_sdk-{pep440_version}-py3-none-any.whl"
    wheel_path = wheel_dir / wheel_name
    dist_info = f"turboism_sdk-{pep440_version}.dist-info"
    src_root = dist_dir / "src"

    metadata = (
        "Metadata-Version: 2.1\n"
        "Name: turboism-sdk\n"
        f"Version: {pep440_version}\n"
        "Summary: Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework\n"
        "Home-page: https://turboism.dev\n"
        "Author: Turboism Contributors\n"
        "License: AGPL-3.0-only\n"
        "Project-URL: Homepage, https://turboism.dev\n"
        "Project-URL: Repository, https://github.com/turboism/Turboism\n"
        "Project-URL: Issues, https://github.com/turboism/Turboism/issues\n"
        "Keywords: live2d,cubism,turboism,sdk,plugin,automation\n"
        "Classifier: Development Status :: 4 - Beta\n"
        "Classifier: Intended Audience :: Developers\n"
        "Classifier: License :: OSI Approved :: GNU Affero General Public License v3\n"
        "Classifier: Operating System :: Microsoft :: Windows\n"
        "Classifier: Operating System :: POSIX :: Linux\n"
        "Classifier: Programming Language :: Python :: 3\n"
        "Classifier: Programming Language :: Python :: 3.10\n"
        "Classifier: Programming Language :: Python :: 3.11\n"
        "Classifier: Programming Language :: Python :: 3.12\n"
        "Classifier: Programming Language :: Python :: 3.13\n"
        "Classifier: Typing :: Typed\n"
        "Requires-Python: >=3.10\n"
        "Description-Content-Type: text/markdown\n"
        "Provides-Extra: scientific\n"
        'Requires-Dist: numpy>=1.26; extra == "scientific"\n'
        "\n" + readme_text
    )
    wheel_meta = (
        "Wheel-Version: 1.0\n"
        "Generator: turboism-generate-python-sdk\n"
        "Root-Is-Purelib: true\n"
        "Tag: py3-none-any\n"
    )
    entry_points = "[console_scripts]\nturboism-plugin = turboism.plugin_cli:main\n"

    entries: list[tuple[str, bytes]] = []
    for file_path in sorted(p for p in (src_root / "turboism").rglob("*") if p.is_file()):
        arcname = file_path.relative_to(src_root).as_posix()
        entries.append((arcname, file_path.read_bytes()))
    entries.append((f"{dist_info}/METADATA", metadata.encode("utf-8")))
    entries.append((f"{dist_info}/WHEEL", wheel_meta.encode("utf-8")))
    entries.append((f"{dist_info}/entry_points.txt", entry_points.encode("utf-8")))

    record_rows: list[tuple[str, str, str]] = []
    with zipfile.ZipFile(wheel_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for arcname, payload in entries:
            info = zipfile.ZipInfo(arcname, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, payload)
            digest = (
                base64.urlsafe_b64encode(hashlib.sha256(payload).digest())
                .rstrip(b"=")
                .decode("ascii")
            )
            record_rows.append((arcname, f"sha256={digest}", str(len(payload))))

        record_arcname = f"{dist_info}/RECORD"
        record_rows.append((record_arcname, "", ""))
        buf = io.StringIO()
        writer = csv.writer(buf, lineterminator="\n")
        writer.writerows(record_rows)
        record_info = zipfile.ZipInfo(record_arcname, date_time=(1980, 1, 1, 0, 0, 0))
        record_info.compress_type = zipfile.ZIP_DEFLATED
        record_info.external_attr = 0o644 << 16
        zf.writestr(record_info, buf.getvalue().encode("utf-8"))

    return wheel_path


def _validate_python_ast_rules_document(data: object, source_path: Path) -> None:
    """Validate top-level and nested schema/types of python-ast-rules.json before embedding."""
    if not isinstance(data, dict):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): root must be object"
        )
    if data.get("format") != "turboism.python.ast-rules" or data.get("schemaVersion") != 1:
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): unexpected format/schemaVersion"
        )
    quotas = data.get("quotas")
    capabilities = data.get("capabilities")
    rules = data.get("rules")
    if (
        not isinstance(quotas, dict)
        or not isinstance(capabilities, dict)
        or not isinstance(rules, dict)
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): missing quotas/capabilities/rules"
        )

    def _is_pos_int(val: object) -> bool:
        return isinstance(val, int) and not isinstance(val, bool) and val > 0

    def _is_str_list(val: object, *, non_empty: bool = False) -> bool:
        return (
            isinstance(val, list)
            and (not non_empty or len(val) > 0)
            and all(isinstance(item, str) and bool(item) for item in val)
        )

    for key in (
        "maxPythonFileBytes",
        "maxTotalPythonBytes",
        "maxPythonFiles",
        "maxVendoredPythonFiles",
        "maxTotalVendoredPythonBytes",
        "maxAstDepth",
    ):
        if key not in quotas or not _is_pos_int(quotas[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid quotas.{key}"
            )
    if (
        not isinstance(quotas.get("defaultVendorDir"), str)
        or not quotas["defaultVendorDir"].strip()
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid quotas.defaultVendorDir"
        )
    if not _is_str_list(quotas.get("pythonSourceExtensions"), non_empty=True):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid quotas.pythonSourceExtensions"
        )

    nested_str_dicts: tuple[tuple[str, tuple[str, ...]], ...] = (
        (
            "categories",
            (
                "processExecution",
                "networkIo",
                "filesystemIo",
                "nativeOrUnsafe",
                "dynamicLoadingOrReflection",
            ),
        ),
        ("riskLevels", ("low", "medium", "high")),
        ("permissions", ("processRun", "networkFetch", "fileRead", "fileWrite", "hostUnsafe")),
    )
    for section_key, required_subkeys in nested_str_dicts:
        section = capabilities.get(section_key)
        if not isinstance(section, dict):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): missing capabilities.{section_key}"
            )
        for subkey in required_subkeys:
            if not isinstance(section.get(subkey), str) or not section[subkey]:
                raise ValueError(
                    f"Malformed Python AST rules document ({source_path}): invalid capabilities.{section_key}.{subkey}"
                )
    if not _is_str_list(capabilities.get("highRiskCategories")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.highRiskCategories"
        )
    if not _is_str_list(capabilities.get("undeclaredHighRiskCategories")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.undeclaredHighRiskCategories"
        )
    if not _is_pos_int(capabilities.get("undeclaredHighRiskCountThreshold")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.undeclaredHighRiskCountThreshold"
        )
    rec_perms = capabilities.get("recommendedPermissionsByCategory")
    if not isinstance(rec_perms, dict) or any(
        not isinstance(k, str) or not _is_str_list(v) for k, v in rec_perms.items()
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.recommendedPermissionsByCategory"
        )

    for key in (
        "processModules",
        "osLikeModules",
        "ioLikeModules",
        "ioOpenAttrs",
        "asyncioProcessAttrs",
        "tempfileWriteAttrs",
        "osProcessAttrs",
        "networkModules",
        "nativeUnsafeModules",
        "dynamicModules",
        "dynamicBuiltins",
        "reflectionBuiltins",
        "sensitiveDunderAttrs",
        "extraSensitiveBuiltins",
        "osWriteAttrs",
        "osReadAttrs",
        "shutilWriteAttrs",
        "pathlibWriteMethods",
        "pathlibReadMethods",
        "sensitiveWildcardExtraModules",
    ):
        if key not in rules or not _is_str_list(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid rules.{key}"
            )
    for key in ("maxAliasPasses", "maxAliasHops"):
        if key not in rules or not _is_pos_int(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid rules.{key}"
            )


def render_pyproject_dist(
    dist_dir: Path,
    package_source_dir: Path,
    version: str,
) -> None:
    """Emit a standalone PEP 621 PyPI-ready distribution layout and pure-Python wheel under ``dist_dir``."""
    import json
    import shutil

    dist_dir.mkdir(parents=True, exist_ok=True)
    src_pkg = dist_dir / "src" / "turboism"
    if src_pkg.exists():
        shutil.rmtree(src_pkg)
    shutil.copytree(package_source_dir / "turboism", src_pkg)

    cli_src = ROOT / "scripts/python_sdk_template/plugin_cli.py"
    if cli_src.is_file():
        (src_pkg / "plugin_cli.py").write_bytes(cli_src.read_bytes())

    perm_ids_path = ROOT / "sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt"
    perm_ids: list[str] = []
    if perm_ids_path.is_file():
        for raw_line in perm_ids_path.read_text(encoding="utf-8").splitlines():
            cleaned = raw_line.strip()
            if cleaned and not cleaned.startswith("#"):
                perm_ids.append(cleaned)
    reviewed_releases_path = ROOT / "compatibility/cubism/reviewed-releases.json"
    reviewed_cubism_versions: list[str] = []
    if reviewed_releases_path.is_file():
        reviewed_data = json.loads(reviewed_releases_path.read_text(encoding="utf-8"))
        for release in reviewed_data.get("releases", []):
            if isinstance(release, dict) and isinstance(release.get("version"), str):
                ver = release["version"].strip()
                if ver and ver not in reviewed_cubism_versions:
                    reviewed_cubism_versions.append(ver)
    publish_contract_path = ROOT / "scripts/python_sdk_template/publish-contract.json"
    if not publish_contract_path.is_file():
        raise FileNotFoundError(f"Missing shared publish contract: {publish_contract_path}")
    contract_doc = json.loads(publish_contract_path.read_text(encoding="utf-8"))
    artifacts = contract_doc.get("artifacts") if isinstance(contract_doc, dict) else None
    python_contract = artifacts.get("python") if isinstance(artifacts, dict) else None
    if not isinstance(python_contract, dict):
        raise ValueError(
            f"Malformed publish contract (missing artifacts.python object): {publish_contract_path}"
        )

    required_contract_keys = (
        "maxDescriptorBytes",
        "maxCompressedBytes",
        "maxUncompressedBytes",
        "maxEntries",
        "maxPermissions",
        "admittedSchemaVersions",
        "allowedLanguages",
    )
    missing_contract_keys = [key for key in required_contract_keys if key not in python_contract]
    if missing_contract_keys:
        raise ValueError(
            f"Malformed publish contract ({publish_contract_path}): "
            f"missing artifacts.python keys {', '.join(missing_contract_keys)}"
        )

    max_manifest_bytes = int(python_contract["maxDescriptorBytes"])
    max_zip_bytes = int(python_contract["maxCompressedBytes"])
    max_uncompressed_bytes = int(python_contract["maxUncompressedBytes"])
    max_entries = int(python_contract["maxEntries"])
    max_permissions = int(python_contract["maxPermissions"])
    allowed_schema_versions = tuple(int(ver) for ver in python_contract["admittedSchemaVersions"])
    allowed_languages = tuple(str(lang) for lang in python_contract["allowedLanguages"])

    cli_data_lines = [
        '"""Build-time metadata for the ``turboism-plugin`` CLI."""',
        "from __future__ import annotations",
        "",
        f"SDK_VERSION: str = {version!r}",
        "KNOWN_PERMISSION_IDS: frozenset[str] = frozenset(",
        "    {",
        *[f"        {pid!r}," for pid in sorted(set(perm_ids))],
        "    }",
        ")",
        "REVIEWED_CUBISM_VERSIONS: tuple[str, ...] = (",
        *[f"    {ver!r}," for ver in reviewed_cubism_versions],
        ")",
        f"MAX_MANIFEST_BYTES: int = {max_manifest_bytes!r}",
        f"MAX_ZIP_BYTES: int = {max_zip_bytes!r}",
        f"MAX_UNCOMPRESSED_BYTES: int = {max_uncompressed_bytes!r}",
        f"MAX_ENTRIES: int = {max_entries!r}",
        f"MAX_PERMISSIONS: int = {max_permissions!r}",
        f"ALLOWED_SCHEMA_VERSIONS: tuple[int, ...] = {allowed_schema_versions!r}",
        f"ALLOWED_LANGUAGES: tuple[str, ...] = {allowed_languages!r}",
    ]
    if "maxCubismVersions" in python_contract:
        cli_data_lines.append(
            f"MAX_SIDECAR_VERSIONS: int = {int(python_contract['maxCubismVersions'])!r}"
        )
    if "maxCompressionRatio" in python_contract:
        cli_data_lines.append(
            f"MAX_COMPRESSION_RATIO: float = {float(python_contract['maxCompressionRatio'])!r}"
        )
    if "cubismSidecarFallbackPath" in python_contract:
        cli_data_lines.append(
            "CUBISM_SIDECAR_FALLBACK_PATH: str = "
            f"{str(python_contract['cubismSidecarFallbackPath'])!r}"
        )
    if "disallowedArchiveExtensions" in python_contract:
        disallowed_exts = tuple(str(ext) for ext in python_contract["disallowedArchiveExtensions"])
        cli_data_lines.append(
            f"DISALLOWED_ARCHIVE_EXTENSIONS: tuple[str, ...] = {disallowed_exts!r}"
        )
    if "nativeExtensionSuffixes" in python_contract:
        native_exts = tuple(str(ext) for ext in python_contract["nativeExtensionSuffixes"])
        cli_data_lines.append(f"NATIVE_EXTENSION_SUFFIXES: tuple[str, ...] = {native_exts!r}")

    ast_rules_path = ROOT / "scripts/python_sdk_template/python-ast-rules.json"
    if not ast_rules_path.is_file():
        raise FileNotFoundError(f"Missing shared Python AST rules: {ast_rules_path}")
    ast_rules_doc = json.loads(ast_rules_path.read_text(encoding="utf-8"))
    _validate_python_ast_rules_document(ast_rules_doc, ast_rules_path)
    cli_data_lines.append(f"PYTHON_AST_RULES: dict[str, object] = {ast_rules_doc!r}")
    cli_data_lines.append("")
    (src_pkg / "_plugin_cli_data.py").write_text("\n".join(cli_data_lines), encoding="utf-8")

    pep440_version = to_pep440_version(version)
    pyproject = f"""[build-system]
requires = ["setuptools>=68.0"]
build-backend = "setuptools.build_meta"

[project]
name = "turboism-sdk"
version = "{pep440_version}"
description = "Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework"
readme = "README.md"
license = {{ text = "AGPL-3.0-only" }}
requires-python = ">=3.10"
authors = [{{ name = "Turboism Contributors" }}]
keywords = ["live2d", "cubism", "turboism", "sdk", "plugin", "automation"]
classifiers = [
    "Development Status :: 4 - Beta",
    "Intended Audience :: Developers",
    "License :: OSI Approved :: GNU Affero General Public License v3",
    "Operating System :: Microsoft :: Windows",
    "Operating System :: POSIX :: Linux",
    "Programming Language :: Python :: 3",
    "Programming Language :: Python :: 3.10",
    "Programming Language :: Python :: 3.11",
    "Programming Language :: Python :: 3.12",
    "Programming Language :: Python :: 3.13",
    "Typing :: Typed",
]
dependencies = []

[project.optional-dependencies]
scientific = ["numpy>=1.26"]

[project.scripts]
turboism-plugin = "turboism.plugin_cli:main"

[project.urls]
Homepage = "https://turboism.dev"
Repository = "https://github.com/turboism/Turboism"
Issues = "https://github.com/turboism/Turboism/issues"

[tool.setuptools.packages.find]
where = ["src"]

[tool.setuptools.package-data]
turboism = ["py.typed", "**/*.pyi"]
"""
    (dist_dir / "pyproject.toml").write_text(pyproject, encoding="utf-8")
    readme = f"""# turboism-sdk ({pep440_version})

Official Pythonic SDK, `.pyi` type stubs, and `turboism-plugin` CLI generated directly from `dev.turboism:sdk`.

## Installation

```bash
pip install turboism_sdk-{pep440_version}-py3-none-any.whl
# Optional zero-copy NumPy shared-memory array views:
pip install "turboism_sdk-{pep440_version}-py3-none-any.whl[scientific]"
```

## Plugin CLI

```bash
turboism-plugin init --id com.example.my-plugin --name "My Plugin"
turboism-plugin validate .
turboism-plugin package .
```

## Quick Example

```python
from turboism import active_context, authoring_transaction, script_args
from turboism.cubism.id import ParameterId

ctx = active_context()
args = script_args()
model = ctx.cubism().model().active()

with authoring_transaction("Batch Update Parameters"):
    param = model.parameters().find(ParameterId("ParamAngleX"))
    if param is not None:
        param.set_value(15.0)
```
"""
    (dist_dir / "README.md").write_text(readme, encoding="utf-8")
    build_pure_python_wheel(dist_dir, version, readme)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--sdk-input", type=Path, required=True, help="Compiled :sdk classes dir or JAR"
    )
    parser.add_argument(
        "--java-output",
        type=Path,
        required=True,
        help="Output GeneratedSdkDispatcher.java",
    )
    parser.add_argument(
        "--python-output-dir",
        type=Path,
        required=True,
        help="Output directory for turboism Python package",
    )
    parser.add_argument(
        "--pypi-dist-dir",
        type=Path,
        default=None,
        help="Optional output directory for standalone PEP 621 PyPI package",
    )
    parser.add_argument(
        "--version",
        type=str,
        default="0.70.17",
        help="SDK version string for pyproject.toml",
    )
    parser.add_argument(
        "--sdk-source-dir",
        type=Path,
        default=None,
        help="Optional :sdk/src/main/java directory for DocTrees Javadoc extraction",
    )
    parser.add_argument(
        "--javadoc-catalog",
        type=Path,
        default=None,
        help="Optional pre-extracted JSON Javadoc catalog",
    )
    parser.add_argument(
        "--javadoc-catalog-output",
        type=Path,
        default=None,
        help="Optional output path to persist extracted JSON Javadoc catalog",
    )
    parser.add_argument(
        "--read-only-manifest",
        type=Path,
        default=DEFAULT_READ_ONLY_MANIFEST_PATH,
        help="Declarative JSON manifest classifying SDK method read-only status",
    )
    parser.add_argument(
        "--static-permission-manifest",
        type=Path,
        default=DEFAULT_STATIC_PERMISSION_MANIFEST_PATH,
        help="Declarative JSON manifest declaring static SDK method permissions",
    )
    parser.add_argument(
        "--static-permission-manifest-output",
        type=Path,
        default=None,
        help="Optional output path to copy the validated static permission manifest resource",
    )
    args = parser.parse_args()

    javadoc_catalog: dict[str, Any] | None = None
    if args.javadoc_catalog is not None:
        javadoc_catalog = load_javadoc_catalog(args.javadoc_catalog)
    elif args.sdk_source_dir is not None:
        javadoc_catalog = extract_javadoc_catalog(args.sdk_source_dir, args.javadoc_catalog_output)

    admitted_classes, members, constants_by_owner, by_name = collect_sdk_model(
        args.sdk_input,
        javadoc_catalog=javadoc_catalog,
        read_only_manifest=args.read_only_manifest,
        validate_manifest=True,
    )
    static_manifest = load_static_permission_manifest(args.static_permission_manifest)
    validate_static_permission_manifest(members, by_name, static_manifest)
    if args.static_permission_manifest_output is not None:
        args.static_permission_manifest_output.parent.mkdir(parents=True, exist_ok=True)
        args.static_permission_manifest_output.write_text(
            args.static_permission_manifest.read_text(encoding="utf-8"),
            encoding="utf-8",
        )
    render_java_dispatcher(admitted_classes, members, args.java_output)
    render_python_sdk_package(
        admitted_classes,
        members,
        constants_by_owner,
        args.python_output_dir,
        javadoc_catalog=javadoc_catalog,
        all_by_name=by_name,
    )
    if args.pypi_dist_dir is not None:
        render_pyproject_dist(args.pypi_dist_dir, args.python_output_dir, args.version)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
