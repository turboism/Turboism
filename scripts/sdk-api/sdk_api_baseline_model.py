"""Parsed class-file model for SDK API canonicalization."""

from __future__ import annotations

import struct
from dataclasses import dataclass, field
from typing import Any

from sdk_api_baseline_common import BaselineError, encode_list, encode_name


class Reader:
    """Bounds-checked big-endian binary reader for JVM class files."""

    def __init__(self, data: bytes, label: str):
        self.data = data
        self.label = label
        self.pos = 0

    def take(self, size: int) -> bytes:
        """Consume and return *size* bytes or raise ``BaselineError`` on truncation."""
        if size < 0 or self.pos + size > len(self.data):
            raise BaselineError(f"truncated class structure at offset {self.pos}: {self.label}")
        result = self.data[self.pos : self.pos + size]
        self.pos += size
        return result

    def u1(self) -> int:
        """Read an unsigned 8-bit integer."""
        return self.take(1)[0]

    def u2(self) -> int:
        """Read an unsigned 16-bit big-endian integer."""
        return struct.unpack(">H", self.take(2))[0]

    def u4(self) -> int:
        """Read an unsigned 32-bit big-endian integer."""
        return struct.unpack(">I", self.take(4))[0]


class ConstantPool:
    """Parsed JVM class-file constant pool with tag-checked lookups."""

    def __init__(self, reader: Reader):
        count = reader.u2()
        self.entries: list[Any] = [None] * count
        self._read_entries(reader, count)

    def _read_entries(self, reader: Reader, count: int) -> None:
        index = 1
        while index < count:
            tag = reader.u1()
            self.entries[index] = self._entry(reader, tag)
            index += 2 if tag in (5, 6) else 1

    @staticmethod
    def _entry(reader: Reader, tag: int) -> tuple[Any, ...]:
        if tag == 1:
            return tag, ConstantPool._utf_value(reader)
        if tag in (3, 4):
            return tag, reader.u4()
        if tag in (5, 6):
            return tag, (reader.u4() << 32) | reader.u4()
        if tag in (7, 8, 16, 19, 20):
            return tag, reader.u2()
        if tag in (9, 10, 11, 12, 17, 18):
            return tag, reader.u2(), reader.u2()
        if tag == 15:
            return tag, reader.u1(), reader.u2()
        raise BaselineError(f"unsupported constant-pool tag {tag}: {reader.label}")

    @staticmethod
    def _utf_value(reader: Reader) -> str:
        raw = reader.take(reader.u2())
        try:
            return raw.decode("utf-8")
        except UnicodeDecodeError:
            return raw.replace(b"\xc0\x80", b"\x00").decode("utf-8", "surrogatepass")

    def entry(self, index: int, expected: int | tuple[int, ...] | None = None) -> Any:
        """Return the constant-pool entry at *index*, optionally validating its tag."""
        if index <= 0 or index >= len(self.entries) or self.entries[index] is None:
            raise BaselineError(f"invalid constant-pool index {index}")
        value = self.entries[index]
        if expected is not None:
            allowed = (expected,) if isinstance(expected, int) else expected
            if value[0] not in allowed:
                raise BaselineError(
                    f"constant-pool index {index} has tag {value[0]}, expected {allowed}"
                )
        return value

    def utf(self, index: int) -> str:
        """Return the UTF-8 string value at constant-pool *index*."""
        return self.entry(index, 1)[1]

    def class_name(self, index: int) -> str:
        """Return the internal binary class name referenced by CONSTANT_Class *index*."""
        return self.utf(self.entry(index, 7)[1])


@dataclass(frozen=True)
class Annotation:
    """Decoded JVM annotation with sorted element-value pairs."""

    descriptor: str
    pairs: tuple[tuple[str, str], ...]

    def encode(self) -> str:
        """Render this annotation in canonical baseline format."""
        pairs = [f"{encode_name(name)}={value}" for name, value in self.pairs]
        return f"annotation:{len(self.descriptor)}:{self.descriptor}:" + encode_list(pairs)


@dataclass(frozen=True)
class TypeAnnotation:
    """Decoded JVM type-use annotation with target, path, and payload."""

    target: str
    path: str
    annotation: Annotation

    def encode(self) -> str:
        """Render this type annotation in canonical baseline format."""
        return f"type-annotation:target={self.target}:path={self.path}:value={self.annotation.encode()}"


@dataclass
class Attributes:
    """Aggregated class, field, method, or record-component JVM attributes."""

    signature: str | None = None
    constant_index: int | None = None
    exceptions: list[str] = field(default_factory=list)
    visible_annotations: list[Annotation] = field(default_factory=list)
    invisible_annotations: list[Annotation] = field(default_factory=list)
    visible_parameter_annotations: list[list[Annotation]] = field(default_factory=list)
    invisible_parameter_annotations: list[list[Annotation]] = field(default_factory=list)
    visible_type_annotations: list[TypeAnnotation] = field(default_factory=list)
    invisible_type_annotations: list[TypeAnnotation] = field(default_factory=list)
    annotation_default: str | None = None
    record_components: list[RecordComponent] = field(default_factory=list)
    permitted_subclasses: list[str] = field(default_factory=list)
    inner_classes: list[tuple[str | None, str | None, str | None, int]] = field(
        default_factory=list
    )
    method_parameters: list[tuple[str | None, int]] = field(default_factory=list)


@dataclass
class FieldInfo:
    """Decoded JVM class-file field declaration."""

    access: int
    name: str
    descriptor: str
    attributes: Attributes
    declaration_index: int


@dataclass
class MethodInfo:
    """Decoded JVM class-file method declaration."""

    access: int
    name: str
    descriptor: str
    attributes: Attributes


@dataclass
class RecordComponent:
    """Decoded JVM Java record component declaration."""

    name: str
    descriptor: str
    attributes: Attributes
    declaration_index: int


@dataclass
class ClassInfo:
    """Decoded JVM class-file header, members, and effective visibility."""

    name: str
    access: int
    super_name: str | None
    interfaces: list[str]
    attributes: Attributes
    fields: list[FieldInfo]
    methods: list[MethodInfo]
    effective_access: int
    package_name: str
    is_record: bool
    non_sealed: bool = False


@dataclass
class ParsedClass:
    """Pair of parsed ``ClassInfo`` and its owning ``ConstantPool``."""

    info: ClassInfo
    cp: ConstantPool
