"""Java SDK binary and source backward-compatibility checker.

Compares a baseline canonical SDK API dump (as produced by ``sdk_api_baseline_cli.py dump`` and
committed in ``sdk/api-contracts/current.txt``) against a current canonical dump, reporting
structured breaking-change violations with actionable remediation hints while permitting safe
additive changes and ``@Deprecated`` backward-compatible shims.
"""
from __future__ import annotations

import re
import struct
from dataclasses import dataclass
from typing import Iterable


VISIBILITY_RANK = {
    "private": 0,
    "package": 1,
    "protected": 2,
    "public": 3,
}

TYPE_KIND_FLAGS = frozenset({"interface", "enum", "annotation", "record"})
DEPRECATED_DESCRIPTOR = "Ljava/lang/Deprecated;"
SEMVER_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?$")
DEFAULT_MIN_DEPRECATION_MINOR_WINDOW = 1


@dataclass(frozen=True)
class DeprecationMetadata:
    """Parsed ``java.lang.Deprecated`` annotation attributes from canonical SDK dumps."""

    since: str = ""
    for_removal: bool = False


@dataclass(frozen=True)
class CompatibilityViolation:
    """One detected breaking change in the public Java or Python SDK API surface."""

    surface: str  # "java" or "python"
    code: str
    symbol: str
    message: str
    remediation: str

    def format_line(self) -> str:
        return f"[{self.surface}:{self.code}] {self.symbol}: {self.message}\n    Fix: {self.remediation}"


@dataclass(frozen=True)
class JavaClassRecord:
    name: str
    flags: frozenset[str]
    super_name: str
    interfaces: tuple[str, ...]
    signature: str
    permitted: tuple[str, ...]
    annotations: str

    @property
    def display_name(self) -> str:
        return self.name.replace("/", ".")

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaFieldRecord:
    owner: str
    name: str
    descriptor: str
    flags: frozenset[str]
    signature: str
    constant: str
    enum_ordinal: str
    annotations: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}.{self.name}"

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaMethodRecord:
    owner: str
    name: str
    descriptor: str
    flags: frozenset[str]
    signature: str
    throws: tuple[str, ...]
    parameters: str
    annotations: str
    parameter_annotations: str
    annotation_default: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}#{self.name}{self.descriptor}"

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)

    @property
    def is_constructor(self) -> bool:
        return self.name == "<init>"


@dataclass(frozen=True)
class JavaRecordComponentRecord:
    owner: str
    name: str
    descriptor: str
    signature: str
    index: int
    annotations: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}.{self.name}"


@dataclass(frozen=True)
class JavaApiSurface:
    classes: dict[str, JavaClassRecord]
    fields: dict[tuple[str, str], JavaFieldRecord]
    methods: dict[tuple[str, str, str], JavaMethodRecord]
    record_components: dict[tuple[str, str], JavaRecordComponentRecord]

    def methods_of(self, owner: str) -> list[JavaMethodRecord]:
        return [m for (m_owner, _n, _d), m in self.methods.items() if m_owner == owner]

    def methods_by_owner_name(self, owner: str, name: str) -> list[JavaMethodRecord]:
        return [
            m
            for (m_owner, m_name, _d), m in self.methods.items()
            if m_owner == owner and m_name == name
        ]

    def supertypes_of(self, class_name: str) -> set[str]:
        """Return all transitive superclasses and superinterfaces reachable from ``class_name``."""
        visited: set[str] = set()
        stack: list[str] = [class_name]
        while stack:
            current = stack.pop()
            cls = self.classes.get(current)
            if cls is None:
                continue
            parents: list[str] = []
            if cls.super_name and cls.super_name != "-":
                parents.append(cls.super_name)
            parents.extend(cls.interfaces)
            for parent in parents:
                if parent not in visited:
                    visited.add(parent)
                    stack.append(parent)
        return visited

    def superclasses_of(self, class_name: str) -> set[str]:
        """Return all transitive superclasses reachable from ``class_name``."""
        visited: set[str] = set()
        current = class_name
        while current in self.classes:
            parent = self.classes[current].super_name
            if not parent or parent == "-" or parent in visited:
                break
            visited.add(parent)
            current = parent
        return visited


def _visibility_of(flags: frozenset[str]) -> str:
    for level in ("public", "protected", "private"):
        if level in flags:
            return level
    return "package"


def decode_encoded_string(raw: str) -> str:
    """Decode ``string:<len>:<HHHH>-...`` produced by ``sdk_api_baseline_common.encode_string``."""
    if not raw.startswith("string:"):
        raise ValueError(f"Malformed encoded string: {raw!r}")
    rest = raw[len("string:"):]
    count_str, sep, body = rest.partition(":")
    if not sep:
        raise ValueError(f"Malformed encoded string: {raw!r}")
    expected_count = int(count_str)
    if expected_count == 0:
        if body:
            raise ValueError(f"Non-empty body for zero-length encoded string: {raw!r}")
        return ""
    units = [int(part, 16) for part in body.split("-")]
    if len(units) != expected_count:
        raise ValueError(f"Encoded string length mismatch: expected {expected_count}, got {len(units)}")
    raw_bytes = b"".join(struct.pack(">H", unit) for unit in units)
    return raw_bytes.decode("utf-16-be", "surrogatepass")


def parse_deprecation_metadata(annotations_raw: str) -> DeprecationMetadata | None:
    """Parse ``@Deprecated(since=..., forRemoval=...)`` from a canonical ``annotations=`` field."""
    if not annotations_raw or not annotations_raw.startswith("list:"):
        return None
    prefix = f"annotation:{len(DEPRECATED_DESCRIPTOR)}:{DEPRECATED_DESCRIPTOR}:"
    for entry in decode_encoded_list(annotations_raw):
        if entry.startswith("visible:"):
            payload = entry[len("visible:"):]
        elif entry.startswith("invisible:"):
            payload = entry[len("invisible:"):]
        else:
            continue
        if not payload.startswith(prefix):
            continue
        pairs_raw = payload[len(prefix):]
        since = ""
        for_removal = False
        for pair in decode_encoded_list(pairs_raw):
            key_raw, sep, value_raw = pair.partition("=")
            if not sep or not key_raw.startswith("string:"):
                continue
            key = decode_encoded_string(key_raw)
            if key == "since" and value_raw.startswith("string:"):
                since = decode_encoded_string(value_raw).strip()
            elif key == "forRemoval":
                for_removal = value_raw == "boolean:true"
        return DeprecationMetadata(since=since, for_removal=for_removal)
    return None


def _parse_semver(version: str) -> tuple[int, int, int] | None:
    match = SEMVER_RE.match(version.strip())
    if not match:
        return None
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def decode_encoded_list(raw: str) -> tuple[str, ...]:
    """Decode ``list:<count>:[<len>:<item>,...]`` produced by ``sdk_api_baseline_common.encode_list``."""
    if not raw.startswith("list:"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    rest = raw[len("list:"):]
    count_str, sep, body = rest.partition(":")
    if not sep or not body.startswith("[") or not body.endswith("]"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    expected_count = int(count_str)
    inner = body[1:-1]
    if expected_count == 0:
        if inner:
            raise ValueError(f"Non-empty body for zero-length encoded list: {raw!r}")
        return ()
    items: list[str] = []
    pos = 0
    total = len(inner)
    while pos < total:
        colon = inner.index(":", pos)
        length = int(inner[pos:colon])
        start = colon + 1
        end = start + length
        items.append(inner[start:end])
        pos = end
        if pos < total:
            if inner[pos] != ",":
                raise ValueError(f"Expected ',' at offset {pos} in encoded list: {raw!r}")
            pos += 1
    if len(items) != expected_count:
        raise ValueError(f"Encoded list count mismatch: expected {expected_count}, got {len(items)}")
    return tuple(items)


def _parse_kv(parts: list[str]) -> tuple[dict[str, str], list[str]]:
    kv: dict[str, str] = {}
    extras: list[str] = []
    for part in parts:
        if "=" in part:
            key, val = part.split("=", 1)
            kv[key] = val
        else:
            extras.append(part)
    return kv, extras


def _parse_flags(raw: str) -> frozenset[str]:
    if not raw or raw == "package":
        return frozenset()
    return frozenset(flag for flag in raw.split(",") if flag)


def parse_java_surface(text: str) -> JavaApiSurface:
    """Parse canonical Java SDK surface text into a structured ``JavaApiSurface``."""
    classes: dict[str, JavaClassRecord] = {}
    fields: dict[tuple[str, str], JavaFieldRecord] = {}
    methods: dict[tuple[str, str, str], JavaMethodRecord] = {}
    record_components: dict[tuple[str, str], JavaRecordComponentRecord] = {}

    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split("\t")
        kind = parts[0]
        if kind in ("sdk-api-schema", "sdk-api-generator", "package"):
            continue
        kv, extras = _parse_kv(parts[1:])
        if kind == "class":
            cls = JavaClassRecord(
                name=kv["name"],
                flags=_parse_flags(kv.get("flags", "")),
                super_name=kv.get("super", "-"),
                interfaces=decode_encoded_list(kv["interfaces"]) if "interfaces" in kv else (),
                signature=kv.get("signature", "-"),
                permitted=decode_encoded_list(kv["permitted"]) if "permitted" in kv else (),
                annotations=kv.get("annotations", ""),
            )
            classes[cls.name] = cls
        elif kind == "field":
            fld = JavaFieldRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                constant=kv.get("constant", "none"),
                enum_ordinal=kv.get("enum-ordinal", "-"),
                annotations=kv.get("annotations", ""),
            )
            fields[(fld.owner, fld.name)] = fld
        elif kind == "method":
            ann_default = next((item for item in extras if item.startswith("annotation-default:")), "annotation-default:none")
            meth = JavaMethodRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                throws=decode_encoded_list(kv["throws"]) if "throws" in kv else (),
                parameters=kv.get("parameters", ""),
                annotations=kv.get("annotations", ""),
                parameter_annotations=kv.get("parameter-annotations", ""),
                annotation_default=ann_default,
            )
            methods[(meth.owner, meth.name, meth.descriptor)] = meth
        elif kind == "record-component":
            comp = JavaRecordComponentRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                signature=kv.get("signature", "-"),
                index=int(kv.get("index", "0")),
                annotations=kv.get("annotations", ""),
            )
            record_components[(comp.owner, comp.name)] = comp

    return JavaApiSurface(
        classes=classes,
        fields=fields,
        methods=methods,
        record_components=record_components,
    )


def check_java_compatibility(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    *,
    current_version: str | None = None,
    min_deprecation_minor_window: int = DEFAULT_MIN_DEPRECATION_MINOR_WINDOW,
) -> list[CompatibilityViolation]:
    """Compare ``baseline`` against ``current`` and return all breaking-change and lifecycle violations."""
    violations: list[CompatibilityViolation] = []
    _check_classes(baseline, current, violations)
    _check_fields(baseline, current, violations)
    _check_record_components(baseline, current, violations)
    _check_methods(baseline, current, violations)
    _check_added_abstract_methods(baseline, current, violations)
    _check_deprecation_lifecycle(
        baseline,
        current,
        violations,
        current_version=current_version,
        min_deprecation_minor_window=min_deprecation_minor_window,
    )
    return violations


def _check_classes(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for name in sorted(baseline.classes):
        old = baseline.classes[name]
        new = current.classes.get(name)
        if new is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_REMOVED",
                    symbol=old.display_name,
                    message="public/protected SDK type was removed or renamed",
                    remediation=(
                        "Restore the type or keep it as a @Deprecated backward-compatible shim/delegate "
                        "so third-party plugins continue to link and compile."
                    ),
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"type visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (deprecate if retiring).",
                )
            )

        old_kind = old.flags & TYPE_KIND_FLAGS
        new_kind = new.flags & TYPE_KIND_FLAGS
        if old_kind != new_kind:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_KIND_CHANGED",
                    symbol=old.display_name,
                    message=f"type kind changed from {sorted(old_kind) or ['class']} to {sorted(new_kind) or ['class']}",
                    remediation="Preserve the original type kind; introduce a new type instead of changing class/interface/enum/record/annotation kind.",
                )
            )

        if "final" not in old.flags and "final" in new.flags and "sealed" not in old.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_FINAL",
                    symbol=old.display_name,
                    message="non-final SDK class was made 'final', breaking external subclasses",
                    remediation="Remove 'final' or introduce a new final replacement type.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete SDK class was made 'abstract', breaking direct instantiation",
                    remediation="Keep the class concrete or provide a compatible replacement type.",
                )
            )

        if "sealed" not in old.flags and "sealed" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_SEALED",
                    symbol=old.display_name,
                    message="non-sealed SDK type was made 'sealed', breaking external implementations/subclasses",
                    remediation="Keep the type unsealed so existing third-party implementors remain valid.",
                )
            )

        if "$" in name and ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_NESTED_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="nested type changed between static and non-static",
                    remediation="Preserve the static modifier on public/protected nested types.",
                )
            )

        if old.super_name != new.super_name:
            # Inserting an intermediate superclass that still extends old.super_name is compatible.
            if old.super_name not in current.superclasses_of(name):
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_SUPERTYPE_CHANGED",
                        symbol=old.display_name,
                        message=f"superclass changed from '{old.super_name.replace('/', '.')}' to '{new.super_name.replace('/', '.')}'",
                        remediation="Preserve the previous superclass in the inheritance chain.",
                    )
                )

        new_supertypes = current.supertypes_of(name)
        removed_ifaces = [iface for iface in old.interfaces if iface not in new_supertypes]
        if removed_ifaces:
            formatted = ", ".join(i.replace("/", ".") for i in removed_ifaces)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_INTERFACE_REMOVED",
                    symbol=old.display_name,
                    message=f"no longer implements/extends required interface(s): {formatted}",
                    remediation="Keep implementing/extending all previously exposed interfaces.",
                )
            )

        if "sealed" in old.flags and "sealed" in new.flags:
            removed_permitted = sorted(set(old.permitted) - set(new.permitted))
            if removed_permitted:
                formatted = ", ".join(p.replace("/", ".") for p in removed_permitted)
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_PERMITTED_SUBCLASS_REMOVED",
                        symbol=old.display_name,
                        message=f"sealed type removed permitted subclass(es): {formatted}",
                        remediation="Keep previously permitted subclasses in the permits clause.",
                    )
                )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic type signature changed incompatibly",
                    remediation="Preserve the existing generic type parameters and bounds on the public type.",
                )
            )


def _find_inherited_field(surface: JavaApiSurface, owner: str, name: str) -> JavaFieldRecord | None:
    for parent in surface.supertypes_of(owner):
        candidate = surface.fields.get((parent, name))
        if candidate is not None:
            return candidate
    return None


def _check_fields(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(baseline.fields):
        old = baseline.fields[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED.
            continue
        new = current.fields.get(key)
        if new is None:
            new = _find_inherited_field(current, old.owner, old.name)
        if new is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_REMOVED",
                    symbol=old.display_name,
                    message=f"public/protected field (descriptor {old.descriptor}) was removed or renamed",
                    remediation="Restore the field or keep it as a @Deprecated backward-compatible alias.",
                )
            )
            continue

        if old.descriptor != new.descriptor:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"field type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve the original field type; add a new field/accessor if a different type is needed.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="field generic signature changed incompatibly",
                    remediation="Preserve the existing generic field type signature.",
                )
            )

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"field visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep field visibility at least '{old.visibility}'.",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="field changed between static and instance",
                    remediation="Preserve the static modifier on public/protected fields.",
                )
            )

        if "final" not in old.flags and "final" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_MADE_FINAL",
                    symbol=old.display_name,
                    message="mutable public/protected field was made 'final'",
                    remediation="Keep the field non-final so existing callers writing to it do not fail.",
                )
            )

        if old.constant != "none" and new.constant != old.constant:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_CONSTANT_VALUE_CHANGED",
                    symbol=old.display_name,
                    message=f"compile-time constant value changed from {old.constant} to {new.constant}",
                    remediation="Never change the value of a public compile-time constant (callers inline it); introduce a new constant.",
                )
            )

        if old.enum_ordinal != "-" and new.enum_ordinal != old.enum_ordinal:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ENUM_ORDINAL_CHANGED",
                    symbol=old.display_name,
                    message=f"enum constant ordinal shifted from {old.enum_ordinal} to {new.enum_ordinal}",
                    remediation="Append new enum constants at the end of the enum declaration to preserve existing ordinals.",
                )
            )


def _check_record_components(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(baseline.record_components):
        old = baseline.record_components[key]
        if old.owner not in current.classes:
            continue
        new = current.record_components.get(key)
        if new is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REMOVED",
                    symbol=old.display_name,
                    message=f"record component '{old.name}' ({old.descriptor}) was removed or renamed",
                    remediation="Preserve existing record components in order; append new components at the end with a delegating constructor for the old signature.",
                )
            )
            continue
        if old.descriptor != new.descriptor or old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"record component type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve existing record component types.",
                )
            )
        if old.index != new.index:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REORDERED",
                    symbol=old.display_name,
                    message=f"record component moved from position {old.index} to {new.index}",
                    remediation="Keep existing record components in their original positional order and append new ones at the end.",
                )
            )


def _find_inherited_method(
    surface: JavaApiSurface,
    owner: str,
    name: str,
    descriptor: str,
) -> JavaMethodRecord | None:
    if name == "<init>":
        return None
    for parent in surface.supertypes_of(owner):
        candidate = surface.methods.get((parent, name, descriptor))
        if candidate is not None and "static" not in candidate.flags:
            return candidate
    return None


def _check_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(baseline.methods):
        old = baseline.methods[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED.
            continue
        new = current.methods.get(key)
        if new is None and "static" not in old.flags:
            new = _find_inherited_method(current, old.owner, old.name, old.descriptor)
        if new is None:
            same_name = current.methods_by_owner_name(old.owner, old.name)
            if old.is_constructor:
                code = "JAVA_CONSTRUCTOR_REMOVED"
                detail = (
                    "constructor signature changed or was removed (existing overloads: "
                    + ", ".join(m.descriptor for m in same_name[:3])
                    + ")"
                    if same_name
                    else "public/protected constructor was removed"
                )
                remediation = (
                    "Keep a @Deprecated delegating constructor with the previous parameter types "
                    "forwarding to the new constructor."
                )
            elif same_name:
                code = "JAVA_METHOD_SIGNATURE_CHANGED"
                detail = (
                    f"method signature {old.descriptor} no longer exists "
                    f"(found overloads: {', '.join(m.descriptor for m in same_name[:3])})"
                )
                remediation = (
                    "Keep the previous method signature as a @Deprecated delegating overload "
                    "forwarding to the new signature."
                )
            else:
                code = "JAVA_METHOD_REMOVED"
                detail = "public/protected method was removed or renamed"
                remediation = (
                    "Restore the method or keep it as a @Deprecated delegating method "
                    "forwarding to the replacement."
                )
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code=code,
                    symbol=old.display_name,
                    message=detail,
                    remediation=remediation,
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (mark @Deprecated if retiring).",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="member changed between static and instance",
                    remediation="Preserve the static modifier; add a new method if both forms are needed.",
                )
            )

        old_owner = baseline.classes[old.owner]
        if (
            "final" not in old.flags
            and "final" in new.flags
            and "final" not in old_owner.flags
            and "static" not in old.flags
            and not old.is_constructor
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_FINAL",
                    symbol=old.display_name,
                    message="overridable method on a non-final class was made 'final'",
                    remediation="Keep the method non-final so subclasses overriding it do not break.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete or default method was made 'abstract'",
                    remediation="Provide a concrete or default implementation.",
                )
            )

        if "varargs" in old.flags and "varargs" not in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VARARGS_REMOVED",
                    symbol=old.display_name,
                    message="varargs modifier ('...') was removed from method parameter",
                    remediation="Restore varargs ('...') on the final array parameter.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic method signature changed incompatibly",
                    remediation="Preserve the existing generic parameter/return signature or add a new method.",
                )
            )

        added_throws = sorted(set(new.throws) - set(old.throws))
        if added_throws:
            formatted = ", ".join(t.replace("/", ".") for t in added_throws)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_THROWS_ADDED",
                    symbol=old.display_name,
                    message=f"added new declared exception(s) in throws clause: {formatted}",
                    remediation="Do not add checked exceptions to an existing method's throws clause; add a new overload instead.",
                )
            )

        if old.annotation_default.startswith("annotation-default:value:") and new.annotation_default == "annotation-default:none":
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_DEFAULT_REMOVED",
                    symbol=old.display_name,
                    message="annotation member default value was removed",
                    remediation="Keep a default value on existing annotation members.",
                )
            )


def _has_accessible_constructor(surface: JavaApiSurface, class_name: str) -> bool:
    return any(
        m.is_constructor and m.visibility in ("public", "protected")
        for m in surface.methods_of(class_name)
    )


def _check_added_abstract_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(set(current.methods) - set(baseline.methods)):
        method = current.methods[key]
        old_owner = baseline.classes.get(method.owner)
        if old_owner is None:
            # Brand-new type — additive.
            continue

        if "annotation" in old_owner.flags:
            if method.annotation_default == "annotation-default:none" and "abstract" in method.flags:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ANNOTATION_MEMBER_WITHOUT_DEFAULT",
                        symbol=method.display_name,
                        message="added new annotation element without a default value",
                        remediation="Provide a 'default' value on newly added annotation elements.",
                    )
                )
            continue

        if "abstract" not in method.flags or "default" in method.flags or "static" in method.flags:
            continue

        if "sealed" in old_owner.flags:
            # External plugins cannot implement or subclass a sealed SDK type.
            continue

        if "interface" in old_owner.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ABSTRACT_METHOD_ADDED",
                    symbol=method.display_name,
                    message="added abstract method without 'default' implementation to existing non-sealed public interface",
                    remediation="Provide a 'default' implementation on the interface method so existing implementors remain source- and binary-compatible.",
                )
            )
        elif (
            "final" not in old_owner.flags
            and "enum" not in old_owner.flags
            and "record" not in old_owner.flags
            and _has_accessible_constructor(baseline, old_owner.name)
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ABSTRACT_METHOD_ADDED",
                    symbol=method.display_name,
                    message="added abstract method to existing extensible public/protected class",
                    remediation="Provide a concrete default implementation instead of an abstract method so existing subclasses do not break.",
                )
            )


def _check_deprecation_lifecycle(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    *,
    current_version: str | None,
    min_deprecation_minor_window: int,
) -> None:
    """Enforce ``since`` SemVer metadata and minimum minor-version windows on ``@Deprecated`` symbols."""
    cur_ver = _parse_semver(current_version) if current_version else None
    suggested_version = current_version.strip() if current_version and current_version.strip() else "X.Y.Z"

    records: list[tuple[str, str, str]] = []
    for name in sorted(current.classes):
        cls = current.classes[name]
        old_cls = baseline.classes.get(name)
        records.append((cls.display_name, old_cls.annotations if old_cls is not None else "", cls.annotations))
    for key in sorted(current.fields):
        fld = current.fields[key]
        old_fld = baseline.fields.get(key)
        records.append((fld.display_name, old_fld.annotations if old_fld is not None else "", fld.annotations))
    for key in sorted(current.record_components):
        comp = current.record_components[key]
        old_comp = baseline.record_components.get(key)
        records.append((comp.display_name, old_comp.annotations if old_comp is not None else "", comp.annotations))
    for key in sorted(current.methods):
        meth = current.methods[key]
        old_meth = baseline.methods.get(key)
        records.append((meth.display_name, old_meth.annotations if old_meth is not None else "", meth.annotations))

    for symbol, old_annotations, new_annotations in records:
        new_dep = parse_deprecation_metadata(new_annotations)
        if new_dep is None:
            continue

        if not new_dep.since:
            for_rem_attr = ", forRemoval = true" if new_dep.for_removal else ""
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATION_SINCE_MISSING",
                    symbol=symbol,
                    message="@Deprecated annotation is missing required 'since' SemVer version",
                    remediation=(
                        f"Add a valid SemVer 'since' attribute such as @Deprecated(since = \"{suggested_version}\"{for_rem_attr}) "
                        "and document the replacement in the @deprecated Javadoc tag."
                    ),
                )
            )
            continue

        since_ver = _parse_semver(new_dep.since)
        if since_ver is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATION_SINCE_INVALID",
                    symbol=symbol,
                    message=f"@Deprecated(since = '{new_dep.since}') is not a valid SemVer version",
                    remediation="Specify a valid MAJOR.MINOR.PATCH version string in @Deprecated(since = \"X.Y.Z\").",
                )
            )
            continue

        old_dep = parse_deprecation_metadata(old_annotations)
        newly_for_removal = new_dep.for_removal and (old_dep is None or not old_dep.for_removal)
        if not newly_for_removal:
            continue

        if cur_ver is not None:
            elapsed_ok = (cur_ver[0] > since_ver[0]) or (
                cur_ver[0] == since_ver[0] and (cur_ver[1] - since_ver[1]) >= min_deprecation_minor_window
            )
            if not elapsed_ok:
                min_target = f"{since_ver[0]}.{since_ver[1] + min_deprecation_minor_window}.0"
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_DEPRECATION_FOR_REMOVAL_TOO_EARLY",
                        symbol=symbol,
                        message=(
                            f"@Deprecated(since = '{new_dep.since}', forRemoval = true) was promoted before the minimum "
                            f"{min_deprecation_minor_window}-minor-version deprecation window elapsed "
                            f"(current version: {current_version})"
                        ),
                        remediation=(
                            f"Keep @Deprecated(since = \"{new_dep.since}\") without forRemoval = true until at least "
                            f"version {min_target}."
                        ),
                    )
                )
        elif old_dep is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATION_FOR_REMOVAL_TOO_EARLY",
                    symbol=symbol,
                    message=(
                        "symbol was marked @Deprecated(forRemoval = true) without first completing a deprecation "
                        "window as @Deprecated(since = ...)"
                    ),
                    remediation=(
                        f"First deprecate with @Deprecated(since = \"{new_dep.since}\") without forRemoval = true "
                        f"for at least {min_deprecation_minor_window} minor release(s)."
                    ),
                )
            )


def format_violations(violations: Iterable[CompatibilityViolation]) -> str:
    return "\n".join(v.format_line() for v in violations)
