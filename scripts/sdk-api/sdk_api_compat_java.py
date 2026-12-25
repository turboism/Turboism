"""Java SDK binary and source backward-compatibility checker.

Compares a baseline canonical SDK API dump (as produced by ``sdk_api_baseline_cli.py dump`` and
committed in ``sdk/api-contracts/current.txt``) against a current canonical dump, reporting
structured breaking-change violations with actionable remediation hints while permitting safe
additive changes and ``@Deprecated`` backward-compatible shims.
"""

from __future__ import annotations

from dataclasses import dataclass
import re
from typing import Iterable


VISIBILITY_RANK = {
    "private": 0,
    "package": 1,
    "protected": 2,
    "public": 3,
}

TYPE_KIND_FLAGS = frozenset({"interface", "enum", "annotation", "record"})
DEPRECATED_DESCRIPTOR = "Ljava/lang/Deprecated;"
SEMVER_RE = re.compile(r"^(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)$")
MIN_DEPRECATION_MINOR_WINDOW = 1


@dataclass(frozen=True)
class DeprecatedInfo:
    """Decoded ``@java.lang.Deprecated`` metadata from a canonical SDK surface line."""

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


def decode_encoded_list(raw: str) -> tuple[str, ...]:
    """Decode ``list:<count>:[<len>:<item>,...]`` produced by ``sdk_api_baseline_common.encode_list``."""
    if not raw.startswith("list:"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    rest = raw[len("list:") :]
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
        raise ValueError(
            f"Encoded list count mismatch: expected {expected_count}, got {len(items)}"
        )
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
            ann_default = next(
                (item for item in extras if item.startswith("annotation-default:")),
                "annotation-default:none",
            )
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


def decode_encoded_string(raw: str) -> str:
    """Decode ``string:<units>:<XXXX>-...`` produced by ``sdk_api_baseline_common.encode_string``."""
    if not raw.startswith("string:"):
        raise ValueError(f"Malformed encoded string: {raw!r}")
    rest = raw[len("string:") :]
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
        raise ValueError(
            f"Encoded string length mismatch: expected {expected_count}, got {len(units)}"
        )
    raw_bytes = b"".join(unit.to_bytes(2, "big") for unit in units)
    return raw_bytes.decode("utf-16-be", "surrogatepass")


def parse_deprecated_annotation(raw_annotations: str) -> DeprecatedInfo | None:
    """Extract ``@Deprecated`` metadata from a canonical ``annotations=`` field, or ``None``."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != DEPRECATED_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        since = ""
        for_removal = False
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "since" and enc_val.startswith("string:"):
                since = decode_encoded_string(enc_val)
            elif attr_name == "forRemoval":
                for_removal = enc_val == "boolean:true"
        return DeprecatedInfo(since=since, for_removal=for_removal)
    return None


def _parse_semver(version: str) -> tuple[int, int, int] | None:
    if not SEMVER_RE.fullmatch(version):
        return None
    major, minor, patch = version.split(".")
    return int(major), int(minor), int(patch)


def _deprecation_window_elapsed(
    since_ver: tuple[int, int, int],
    current_ver: tuple[int, int, int],
    min_minor_window: int = MIN_DEPRECATION_MINOR_WINDOW,
) -> bool:
    if current_ver[0] > since_ver[0]:
        return True
    if current_ver[0] < since_ver[0]:
        return False
    return (current_ver[1] - since_ver[1]) >= min_minor_window


def check_java_compatibility(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    *,
    current_version: str | None = None,
) -> list[CompatibilityViolation]:
    """Compare ``baseline`` against ``current`` and return all breaking-change violations."""
    violations: list[CompatibilityViolation] = []
    _check_classes(baseline, current, violations)
    _check_fields(baseline, current, violations)
    _check_record_components(baseline, current, violations)
    _check_methods(baseline, current, violations)
    _check_added_abstract_methods(baseline, current, violations)
    _check_deprecation_lifecycle(baseline, current, violations, current_version=current_version)
    return violations


def _check_deprecation_lifecycle(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    *,
    current_version: str | None = None,
) -> None:
    cur_ver = _parse_semver(current_version) if current_version else None
    suggested_since = current_version if cur_ver is not None else "0.71.0"

    entries: list[tuple[str, str, str | None]] = []
    for name in sorted(current.classes):
        cls = current.classes[name]
        old_cls = baseline.classes.get(name)
        entries.append(
            (
                cls.display_name,
                cls.annotations,
                old_cls.annotations if old_cls is not None else None,
            )
        )
    for key in sorted(current.fields):
        fld = current.fields[key]
        old_fld = baseline.fields.get(key)
        entries.append(
            (
                fld.display_name,
                fld.annotations,
                old_fld.annotations if old_fld is not None else None,
            )
        )
    for key in sorted(current.record_components):
        comp = current.record_components[key]
        old_comp = baseline.record_components.get(key)
        entries.append(
            (
                comp.display_name,
                comp.annotations,
                old_comp.annotations if old_comp is not None else None,
            )
        )
    for key in sorted(current.methods):
        meth = current.methods[key]
        old_meth = baseline.methods.get(key)
        entries.append(
            (
                meth.display_name,
                meth.annotations,
                old_meth.annotations if old_meth is not None else None,
            )
        )

    for symbol, new_annotations, old_annotations in entries:
        new_dep = parse_deprecated_annotation(new_annotations)
        if new_dep is None:
            continue
        since_ver = _parse_semver(new_dep.since) if new_dep.since else None
        if not new_dep.since:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_MISSING_SINCE",
                    symbol=symbol,
                    message="@Deprecated annotation is missing a required 'since' SemVer attribute",
                    remediation=(
                        f'Declare @Deprecated(since = "{suggested_since}") and document the replacement '
                        "in the @deprecated Javadoc tag."
                    ),
                )
            )
        elif since_ver is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_INVALID_SINCE",
                    symbol=symbol,
                    message=f"@Deprecated(since = {new_dep.since!r}) is not a valid MAJOR.MINOR.PATCH SemVer version",
                    remediation=f'Use a canonical SemVer version such as @Deprecated(since = "{suggested_since}").',
                )
            )

        if not new_dep.for_removal:
            continue
        old_dep = (
            parse_deprecated_annotation(old_annotations) if old_annotations is not None else None
        )
        if old_dep is not None and old_dep.for_removal:
            continue
        if old_dep is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        "marked @Deprecated(forRemoval = true) without first shipping a non-removal "
                        "@Deprecated(since = ...) release"
                    ),
                    remediation=(
                        f'First deprecate with @Deprecated(since = "{suggested_since}") (forRemoval = false) '
                        f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) before promoting to forRemoval = true."
                    ),
                )
            )
        elif (
            cur_ver is not None
            and since_ver is not None
            and not _deprecation_window_elapsed(since_ver, cur_ver)
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        f"promoted to @Deprecated(forRemoval = true) in {current_version} before completing "
                        f"the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release deprecation window since {new_dep.since}"
                    ),
                    remediation=(
                        f'Keep @Deprecated(since = "{new_dep.since}") without forRemoval = true until at least '
                        f"{MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after {new_dep.since}."
                    ),
                )
            )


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

        if (
            old.annotation_default.startswith("annotation-default:value:")
            and new.annotation_default == "annotation-default:none"
        ):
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
            if (
                method.annotation_default == "annotation-default:none"
                and "abstract" in method.flags
            ):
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


def format_violations(violations: Iterable[CompatibilityViolation]) -> str:
    return "\n".join(v.format_line() for v in violations)
