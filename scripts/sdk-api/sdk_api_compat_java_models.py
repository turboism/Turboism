"""Data models, constants, and exception types for Java SDK compatibility checks."""

from __future__ import annotations

import re
import sys
from dataclasses import dataclass, field, replace
from pathlib import Path
from typing import Any

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.versions import cubism_version_key

VISIBILITY_RANK = {
    "private": 0,
    "package": 1,
    "protected": 2,
    "public": 3,
}

TYPE_KIND_FLAGS = frozenset({"interface", "enum", "annotation", "record"})
DEPRECATED_DESCRIPTOR = "Ljava/lang/Deprecated;"
CUBISM_EDITOR_DESCRIPTOR = "Ldev/turboism/sdk/CubismEditor;"
TARGET_DESCRIPTOR = "Ljava/lang/annotation/Target;"
RETENTION_DESCRIPTOR = "Ljava/lang/annotation/Retention;"
RETENTION_POLICY_RANK = {
    "SOURCE": 0,
    "CLASS": 1,
    "RUNTIME": 2,
}
SEMVER_RE = re.compile(r"^(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)$")
MIN_DEPRECATION_MINOR_WINDOW = 1
RETIREMENT_MANIFEST_SCHEMA_VERSION = 1
RETIREMENT_KINDS = frozenset({"type", "field", "method", "constructor", "record_component"})
COMPAT_POLICY_SCHEMA_VERSION = 1
CUBISM_NARROWING_KINDS = frozenset({"type", "field", "method", "constructor", "record_component"})
REVIEWED_RELEASES_FORMAT = "turboism.reviewed-releases/v1"
_SKIPPED_PLUGIN_DIRS = frozenset({"build", ".gradle", ".git"})


class RetirementManifestError(ValueError):
    """Raised when a versioned SDK API retirement manifest is malformed or invalid."""


class CompatPolicyError(ValueError):
    """Raised when a versioned SDK API compatibility policy or reviewed releases file is invalid."""


@dataclass(frozen=True)
class ExtensibleSealedTypeEntry:
    """One public ``sealed`` SDK type explicitly allowed to add ``permitted`` subclasses."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class ClosedSealedTypeEntry:
    """One public ``sealed`` SDK type explicitly classified as closed (exhaustive switch safe)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class CubismNarrowingExceptionEntry:
    """One audited ``@CubismEditor`` support narrowing exception."""

    symbol: str
    kind: str  # one of CUBISM_NARROWING_KINDS
    removed_versions: frozenset[str]
    rationale: str
    allow_bound_narrowing: bool = False


@dataclass(frozen=True)
class PythonStubExceptionEntry:
    """One audited Python ``.py``/``.pyi`` stub divergence exception."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class PythonConstantExceptionEntry:
    """One audited Python module constant value transition exception."""

    symbol: str
    from_value: Any
    rationale: str
    to_value: Any = None
    to_non_literal: bool = False


@dataclass(frozen=True)
class PythonPropertyPromotionExceptionEntry:
    """One audited Python zero-arg ``method -> @property`` promotion exception."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class JavaNarrowingExceptionEntry:
    """One audited Java SDK surface narrowing exception (e.g. replacing mismatched native options)."""

    symbol: str
    kind: str  # one of {"method", "constructor", "record_component"}
    rationale: str


@dataclass(frozen=True)
class PythonNarrowingExceptionEntry:
    """One audited Python SDK surface narrowing exception (e.g. moving misplaced base methods)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class PythonParamNarrowingExceptionEntry:
    """One audited Python parameter narrowing exception (narrowing an untyped ``Any`` fallback)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class CompatPolicy:
    """Parsed versioned SDK compatibility governance policy (``sdk/api-contracts/compat-policy.json``)."""

    schema_version: int = COMPAT_POLICY_SCHEMA_VERSION
    extensible_sealed_types: tuple[ExtensibleSealedTypeEntry, ...] = ()
    closed_sealed_types: tuple[ClosedSealedTypeEntry, ...] = ()
    cubism_narrowing_exceptions: tuple[CubismNarrowingExceptionEntry, ...] = ()
    python_stub_exceptions: tuple[PythonStubExceptionEntry, ...] = ()
    python_constant_exceptions: tuple[PythonConstantExceptionEntry, ...] = ()
    python_property_promotion_exceptions: tuple[PythonPropertyPromotionExceptionEntry, ...] = ()
    python_narrowing_exceptions: tuple[PythonNarrowingExceptionEntry, ...] = ()
    java_narrowing_exceptions: tuple[JavaNarrowingExceptionEntry, ...] = ()
    python_param_narrowing_exceptions: tuple[PythonParamNarrowingExceptionEntry, ...] = ()
    _hit_tracker: set[tuple[str, str]] | None = field(
        default=None, repr=False, compare=False, hash=False
    )

    def with_hit_tracking(self) -> tuple[CompatPolicy, set[tuple[str, str]]]:
        """Return a copy of this policy wired to record matched exception ``(category, symbol)`` pairs."""
        hits: set[tuple[str, str]] = set()
        return replace(self, _hit_tracker=hits), hits

    def _record_hit(self, category: str, symbol: str) -> None:
        if self._hit_tracker is not None:
            self._hit_tracker.add((category, symbol))

    def is_extensible_sealed_type(self, symbol: str) -> bool:
        """Return whether *symbol* is classified as an extensible sealed SDK type."""
        return any(entry.symbol == symbol for entry in self.extensible_sealed_types)

    def is_closed_sealed_type(self, symbol: str) -> bool:
        """Return whether *symbol* is classified as a closed sealed SDK type."""
        return any(entry.symbol == symbol for entry in self.closed_sealed_types)

    def find_cubism_narrowing_exception(
        self, symbol: str, kind: str
    ) -> CubismNarrowingExceptionEntry | None:
        """Look up a ``@CubismEditor`` narrowing exception matching *symbol* and *kind*."""
        for entry in self.cubism_narrowing_exceptions:
            if entry.symbol == symbol and entry.kind == kind:
                self._record_hit("cubism_narrowing_exceptions", entry.symbol)
                return entry
        return None

    def is_python_stub_exception(self, symbol: str) -> bool:
        """Return whether *symbol* has an audited Python ``.py``/``.pyi`` stub exception."""
        matched = any(entry.symbol == symbol for entry in self.python_stub_exceptions)
        if matched:
            self._record_hit("python_stub_exceptions", symbol)
        return matched

    def find_python_constant_exception(self, symbol: str) -> PythonConstantExceptionEntry | None:
        """Look up an audited Python constant transition exception for *symbol*."""
        for entry in self.python_constant_exceptions:
            if entry.symbol == symbol:
                self._record_hit("python_constant_exceptions", entry.symbol)
                return entry
        return None

    def is_python_property_promotion_exception(self, symbol: str) -> bool:
        """Return whether *symbol* has an audited Python ``@property`` promotion exception."""
        matched = any(entry.symbol == symbol for entry in self.python_property_promotion_exceptions)
        if matched:
            self._record_hit("python_property_promotion_exceptions", symbol)
        return matched

    def is_python_narrowing_exception(self, symbol: str) -> bool:
        """Return whether *symbol* has an audited Python SDK narrowing exception."""
        matched = any(entry.symbol == symbol for entry in self.python_narrowing_exceptions)
        if matched:
            self._record_hit("python_narrowing_exceptions", symbol)
        return matched

    def is_java_narrowing_exception(self, symbol: str, kind: str) -> bool:
        """Return whether *symbol* and *kind* have an audited Java SDK narrowing exception."""
        matched = any(
            entry.symbol == symbol and entry.kind == kind
            for entry in self.java_narrowing_exceptions
        )
        if matched:
            self._record_hit("java_narrowing_exceptions", symbol)
        return matched

    def is_python_param_narrowing_exception(self, symbol: str) -> bool:
        """Return whether *symbol* has an audited Python parameter narrowing exception."""
        matched = any(entry.symbol == symbol for entry in self.python_param_narrowing_exceptions)
        if matched:
            self._record_hit("python_param_narrowing_exceptions", symbol)
        return matched


@dataclass(frozen=True)
class RetirementEntry:
    """One explicitly approved major-version Java SDK symbol retirement."""

    symbol: str
    kind: str
    remove_in_major: int
    replacement: str
    rationale: str
    check_plugin_callers: bool = True


@dataclass(frozen=True)
class RetirementManifest:
    """Parsed versioned Java SDK retirement manifest (``sdk/api-contracts/retirements.json``)."""

    schema_version: int = RETIREMENT_MANIFEST_SCHEMA_VERSION
    entries: tuple[RetirementEntry, ...] = ()
    check_plugin_callers: bool = True

    def find(self, symbol: str, kind: str) -> RetirementEntry | None:
        """Return the retirement manifest entry matching *symbol* and *kind*, if any."""
        for entry in self.entries:
            if entry.symbol == symbol and entry.kind == kind:
                return entry
        return None


@dataclass(frozen=True)
class DeprecatedInfo:
    """Decoded ``@java.lang.Deprecated`` metadata from a canonical SDK surface line."""

    since: str = ""
    for_removal: bool = False


@dataclass(frozen=True)
class CubismEditorInfo:
    """Decoded ``@dev.turboism.sdk.CubismEditor`` metadata from a canonical SDK surface line."""

    value: tuple[str, ...] = ()
    from_version: str = ""
    to_version: str = ""
    exclude: tuple[str, ...] = ()

    @property
    def is_restrictive(self) -> bool:
        """Return whether this ``@CubismEditor`` annotation constrains supported versions."""
        return bool(self.value or self.from_version or self.to_version or self.exclude)


@dataclass(frozen=True)
class EffectiveCubismAvailability:
    """Resolved effective ``@CubismEditor`` availability for a public SDK type or method."""

    supported_reviewed: frozenset[str]
    is_exact: bool
    exact_versions: frozenset[str]
    lower_bound: str | None  # None means unbounded below (-inf) when not is_exact
    upper_bound: str | None  # None means unbounded above (+inf) when not is_exact
    excluded: frozenset[str]
    is_empty: bool = False

    def permits_version(self, version: str) -> bool:
        """Return whether *version* satisfies this resolved ``@CubismEditor`` availability."""
        if self.is_empty or version in self.excluded:
            return False
        if self.is_exact:
            return version in self.exact_versions
        key = cubism_version_key(version)
        if self.lower_bound is not None and key < cubism_version_key(self.lower_bound):
            return False
        if self.upper_bound is not None and key > cubism_version_key(self.upper_bound):
            return False
        return True


@dataclass(frozen=True)
class CompatibilityViolation:
    """One detected breaking change in the public Java or Python SDK API surface."""

    surface: str  # "java" or "python"
    code: str
    symbol: str
    message: str
    remediation: str

    def format_line(self) -> str:
        """Render this violation as a two-line human-readable diagnostic."""
        return f"[{self.surface}:{self.code}] {self.symbol}: {self.message}\n    Fix: {self.remediation}"


@dataclass(frozen=True)
class JavaClassRecord:
    """Parsed canonical ``class`` record from a Java SDK API surface dump."""

    name: str
    flags: frozenset[str]
    super_name: str
    interfaces: tuple[str, ...]
    signature: str
    permitted: tuple[str, ...]
    annotations: str

    @property
    def display_name(self) -> str:
        """Return the dotted Java class name for diagnostic output."""
        return self.name.replace("/", ".")

    @property
    def visibility(self) -> str:
        """Return the visibility modifier (``public``, ``protected``, ``package``, or ``private``)."""
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaFieldRecord:
    """Parsed canonical ``field`` record from a Java SDK API surface dump."""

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
        """Return the dotted ``Owner.field`` display name."""
        return f"{self.owner.replace('/', '.')}.{self.name}"

    @property
    def visibility(self) -> str:
        """Return the field visibility modifier."""
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaMethodRecord:
    """Parsed canonical ``method`` record from a Java SDK API surface dump."""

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
        """Return the dotted ``Owner#name(descriptor)`` display name."""
        return f"{self.owner.replace('/', '.')}#{self.name}{self.descriptor}"

    @property
    def visibility(self) -> str:
        """Return the method visibility modifier."""
        return _visibility_of(self.flags)

    @property
    def is_constructor(self) -> bool:
        """Return whether this method record represents a constructor (``<init>``)."""
        return self.name == "<init>"


@dataclass(frozen=True)
class JavaRecordComponentRecord:
    """Parsed canonical ``record-component`` record from a Java SDK API surface dump."""

    owner: str
    name: str
    descriptor: str
    signature: str
    index: int
    annotations: str

    @property
    def display_name(self) -> str:
        """Return the dotted ``Owner.component`` display name."""
        return f"{self.owner.replace('/', '.')}.{self.name}"


@dataclass(frozen=True)
class JavaApiSurface:
    """Indexed collection of classes, fields, methods, and record components in a Java SDK dump."""

    classes: dict[str, JavaClassRecord]
    fields: dict[tuple[str, str], JavaFieldRecord]
    methods: dict[tuple[str, str, str], JavaMethodRecord]
    record_components: dict[tuple[str, str], JavaRecordComponentRecord]

    def methods_of(self, owner: str) -> list[JavaMethodRecord]:
        """Return all methods declared directly on *owner*."""
        return [m for (m_owner, _n, _d), m in self.methods.items() if m_owner == owner]

    def methods_by_owner_name(self, owner: str, name: str) -> list[JavaMethodRecord]:
        """Return all overloads named *name* declared directly on *owner*."""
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
    if "public" in flags:
        return "public"
    if "protected" in flags:
        return "protected"
    return "package-private"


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
