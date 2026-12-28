"""JVM descriptor and generic signature parsing plus admitted SDK member data models."""

from __future__ import annotations

from dataclasses import dataclass, field

from python_sdk_gen.constants import (
    EXCLUDED_PREFIXES,
    FORBIDDEN_DESCRIPTOR_TOKENS,
    FORBIDDEN_PARAM_TYPES,
    LEGACY_PYTHON_COMPAT_RECORDS,
    SDK_PREFIX,
)
from sdk_api_baseline_common import ACC_ANNOTATION, ACC_INTERFACE, ACC_PUBLIC, ACC_SYNTHETIC
from sdk_api_baseline_model import ClassInfo


@dataclass(frozen=True)
class JvmType:
    """Parsed representation of a JVM field or return type descriptor."""

    descriptor: str
    array_dims: int
    base_kind: str  # 'V','Z','B','S','C','I','J','F','D','L'
    internal_name: str | None  # e.g. 'java/lang/String' when base_kind == 'L'

    @property
    def binary_name(self) -> str:
        """Return the JVM binary name corresponding to this type descriptor."""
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
        """Return the Java source-level type name for code generation."""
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
        """Return the Java ``.class`` literal expression for this type."""
        return self.java_source_name + ".class"

    @property
    def java_boxed_name(self) -> str:
        """Return the boxed Java reference type name for primitive or object types."""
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
    """Parse one JVM type descriptor starting at ``pos`` and return ``(JvmType, next_pos)``."""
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
    """Parse a JVM method descriptor into ``(param_types, return_type)``."""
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
    """Strict generic signature AST node for a JVM primitive type."""

    kind: str  # 'V','Z','B','S','C','I','J','F','D'


@dataclass(frozen=True)
class SigTypeVar:
    """Strict generic signature AST node for a JVM type variable reference."""

    name: str


@dataclass(frozen=True)
class SigArray:
    """Strict generic signature AST node for a JVM array type."""

    component: SigType


@dataclass(frozen=True)
class SigWildcard:
    """Strict generic signature AST node for a JVM wildcard type argument."""

    indicator: str  # '*', '+', '-'
    bound: SigType | None = None


@dataclass(frozen=True)
class SigClass:
    """Strict generic signature AST node for a parameterized or raw class type."""

    internal_name: str
    type_args: tuple[SigType, ...] = ()
    outer_type_args: tuple[SigType, ...] = ()


SigType = SigPrimitive | SigTypeVar | SigArray | SigWildcard | SigClass


@dataclass(frozen=True)
class SigTypeParam:
    """Strict generic signature AST node for a formal type parameter declaration."""

    name: str
    class_bound: SigType | None
    interface_bounds: tuple[SigType, ...]


@dataclass(frozen=True)
class ResolvedTypeDescriptor:
    """Resolved runtime type descriptor pairing an erased ``JvmType`` with generic type arguments."""

    raw_type: JvmType
    type_args: tuple[ResolvedTypeDescriptor, ...] = ()

    @property
    def is_parameterized(self) -> bool:
        """Return whether this descriptor carries resolved generic type arguments."""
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
        """Parse a formal ``<...>`` type parameter list if present at the current cursor."""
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
        """Parse a JVM reference type signature (class, array, or type variable)."""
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
        """Parse either a JVM base primitive type or a reference type signature."""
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
        """Parse a JVM ``T<name>;`` type variable signature."""
        self._expect("T")
        name = self._read_identifier()
        self._expect(";")
        return SigTypeVar(name)

    def parse_type_arguments(self) -> tuple[SigType, ...]:
        """Parse a ``<...>`` generic type argument list."""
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
        """Parse a JVM ``L...;`` class type signature including nested class segments."""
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
        """Raise ``ValueError`` if unconsumed characters remain in the signature."""
        if self.pos != self.length:
            raise ValueError(
                f"Malformed JVM signature '{self.sig}': trailing characters at offset {self.pos}"
            )


def parse_class_signature(sig: str) -> dict[str, SigTypeParam]:
    """Parse a class ``Signature`` attribute into its formal type parameters."""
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
    """Parse a method ``Signature`` attribute into ``(type_params, param_types, return_type)``."""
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
    """Parse a field or record-component ``Signature`` attribute into a ``SigType``."""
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
    """Return whether every class referenced by ``sig_types`` and ``type_params`` is admitted."""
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
    """Resolve a ``SigType`` against ``type_env`` into a ``ResolvedTypeDescriptor``."""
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
    """Build a type-variable substitution map for a class's formal type parameters."""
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
    """Render a Java expression constructing a ``TypeDescriptor`` for ``desc``."""
    if not desc.is_parameterized:
        return f"SdkTypeDescriptor.of({desc.raw_type.java_class_literal})"
    args = ", ".join(render_type_descriptor_expr(a) for a in desc.type_args)
    return f"SdkTypeDescriptor.of({desc.raw_type.java_class_literal}, {args})"


@dataclass(frozen=True)
class JvmPrimitiveSig:
    """Python-stub generic signature AST node for a primitive type."""

    base_kind: str  # 'V','Z','B','S','C','I','J','F','D'


@dataclass(frozen=True)
class JvmArraySig:
    """Python-stub generic signature AST node for an array type."""

    element: JvmTypeSig


@dataclass(frozen=True)
class JvmTypeVarSig:
    """Python-stub generic signature AST node for a type variable reference."""

    name: str


@dataclass(frozen=True)
class JvmWildcardSig:
    """Python-stub generic signature AST node for a wildcard type argument."""

    variance: str  # '*', '+', '-'
    bound: JvmTypeSig | None


@dataclass(frozen=True)
class JvmClassSig:
    """Python-stub generic signature AST node for a class type and its arguments."""

    internal_name: str
    type_args: tuple[JvmTypeSig, ...] = ()


JvmTypeSig = JvmPrimitiveSig | JvmArraySig | JvmTypeVarSig | JvmWildcardSig | JvmClassSig


@dataclass(frozen=True)
class JvmMethodSig:
    """Python-stub generic signature AST node for a method's type params, params, and return type."""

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
        """Parse formal type parameters and their upper bounds for stub rendering."""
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
        """Parse generic type arguments for stub rendering."""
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
        """Parse a JVM class signature for stub rendering."""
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
        """Parse a JVM type variable signature for stub rendering."""
        self._expect("T")
        name = self._read_identifier(";")
        self._expect(";")
        return JvmTypeVarSig(name=name)

    def parse_reference_type(self) -> JvmTypeSig:
        """Parse a JVM reference type signature for stub rendering."""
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
        """Parse a JVM primitive or reference type signature for stub rendering."""
        ch = self._peek()
        if ch in "ZBSCIFJD":
            self._pos += 1
            return JvmPrimitiveSig(ch)
        return self.parse_reference_type()

    def parse_result(self) -> JvmTypeSig:
        """Parse a JVM method return type (including ``V`` void) for stub rendering."""
        if self._peek() == "V":
            self._pos += 1
            return JvmPrimitiveSig("V")
        return self.parse_java_type()

    def parse_method_signature(self) -> JvmMethodSig:
        """Parse a JVM method signature into a ``JvmMethodSig`` for stub rendering."""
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
    """Metadata describing one admitted SDK method, constructor, or static field getter."""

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
    """Metadata describing one admitted SDK static final constant field."""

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


def is_globally_public(info: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    """Return whether ``info`` and all of its enclosing classes are ``public`` and non-synthetic."""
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
    """Return whether a parsed SDK class passes all public-surface admission boundaries."""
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
