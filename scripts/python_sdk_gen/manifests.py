"""Read-only, UI-thread, and static permission manifest loading and validation."""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from python_sdk_gen.constants import ROOT
from python_sdk_gen.jvm_types import AdmittedMember, JvmType
from sdk_api_baseline_common import ACC_ENUM, ACC_INTERFACE
from sdk_api_baseline_model import ClassInfo

THREAD_AFFINITY_FORBIDS_UI_THREAD = "FORBIDS_UI_THREAD"
THREAD_AFFINITY_UI_THREAD_EXEMPT = "UI_THREAD_EXEMPT"
_VALID_THREAD_AFFINITIES: frozenset[str] = frozenset(
    {
        THREAD_AFFINITY_FORBIDS_UI_THREAD,
        THREAD_AFFINITY_UI_THREAD_EXEMPT,
    }
)


def method_forbids_ui_thread(
    owner_internal: str,
    method_name: str,
    is_static: bool,
    is_ctor: bool,
    *,
    descriptor: str | None = None,
    manifest: ThreadAffinityManifest | None = None,
) -> bool:
    """Return whether invoking the given SDK method on the Swing/Cubism UI thread is forbidden."""
    if is_ctor or is_static:
        return False
    active_manifest = manifest if manifest is not None else _DEFAULT_THREAD_AFFINITY_MANIFEST
    affinity, _matched = active_manifest.lookup(owner_internal, method_name, descriptor)
    return affinity == THREAD_AFFINITY_FORBIDS_UI_THREAD


def method_requires_ui_thread(
    owner_internal: str,
    method_name: str,
    is_static: bool,
    is_ctor: bool,
    *,
    descriptor: str | None = None,
    manifest: ThreadAffinityManifest | None = None,
) -> bool:
    """Return whether the given SDK method must be dispatched on the Cubism UI thread."""
    if is_ctor:
        return False
    active_manifest = manifest if manifest is not None else _DEFAULT_THREAD_AFFINITY_MANIFEST
    if not is_static:
        affinity, _matched = active_manifest.lookup(owner_internal, method_name, descriptor)
        if affinity in (THREAD_AFFINITY_FORBIDS_UI_THREAD, THREAD_AFFINITY_UI_THREAD_EXEMPT):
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
    "hotReload",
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
    "reload",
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


DEFAULT_READ_ONLY_MANIFEST_PATH = ROOT / "scripts" / "python-sdk-read-only-manifest.json"
DEFAULT_STATIC_PERMISSION_MANIFEST_PATH = (
    ROOT / "scripts" / "python-sdk-static-permission-manifest.json"
)
DEFAULT_THREAD_AFFINITY_MANIFEST_PATH = (
    ROOT / "scripts" / "python-sdk-thread-affinity-manifest.json"
)
DEFAULT_PERMISSION_POLICY_PATH = (
    ROOT
    / "runtime"
    / "src"
    / "main"
    / "resources"
    / "dev"
    / "turboism"
    / "permissions"
    / "sdk-permission-policy.json"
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
    policy_by_owner_method: dict[tuple[str, str], bool] = field(default_factory=dict)

    def lookup(
        self,
        owner_internal: str,
        method_name: str,
        descriptor: str | None = None,
    ) -> tuple[bool | None, tuple[str, str, str | None] | None]:
        """Look up a read-only classification override by exact signature or class-member key."""
        if descriptor is not None:
            exact_key = (owner_internal, method_name, descriptor)
            if exact_key in self.by_owner_method_descriptor:
                return self.by_owner_method_descriptor[exact_key], exact_key
        base_key = (owner_internal, method_name)
        if base_key in self.by_owner_method:
            return self.by_owner_method[base_key], (owner_internal, method_name, None)
        if base_key in self.policy_by_owner_method:
            return self.policy_by_owner_method[base_key], None
        return None, None

    def all_keys(self) -> set[tuple[str, str, str | None]]:
        """Return the set of all exact and class-member keys declared in this manifest."""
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
        """Look up a static permission entry by exact signature or class-member key."""
        exact_key = (owner_internal, method_name, arg_count)
        if exact_key in self.by_owner_method_arity:
            return self.by_owner_method_arity[exact_key], exact_key
        base_key = (owner_internal, method_name)
        if base_key in self.by_owner_method:
            return self.by_owner_method[base_key], (owner_internal, method_name, None)
        return None, None

    def all_keys(self) -> set[tuple[str, str, int | None]]:
        """Return the set of all exact and class-member keys declared in this manifest."""
        keys: set[tuple[str, str, int | None]] = {
            (owner, method, None) for owner, method in self.by_owner_method
        }
        keys.update(self.by_owner_method_arity.keys())
        return keys


def _parse_static_permission_entries(
    entries: list[Any],
    source_label: str,
    source_path: Path | None = None,
) -> StaticPermissionManifest:
    by_owner_method: dict[tuple[str, str], StaticPermissionEntry] = {}
    by_owner_method_arity: dict[tuple[str, str, int], StaticPermissionEntry] = {}

    for idx, raw_entry in enumerate(entries):
        if not isinstance(raw_entry, dict):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} must be a JSON object"
            )
        owner = raw_entry.get("owner")
        method = raw_entry.get("method")
        if not isinstance(owner, str) or not owner.startswith("dev/turboism/sdk/"):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has invalid owner: {owner!r}"
            )
        if not isinstance(method, str) or not method:
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has invalid method: {method!r}"
            )
        arg_count = raw_entry.get("argCount")
        if arg_count is not None and (
            not isinstance(arg_count, int) or isinstance(arg_count, bool) or arg_count < 0
        ):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has invalid argCount: {arg_count!r}"
            )
        req_all = raw_entry.get("requiredAllPermissions", [])
        req_any = raw_entry.get("requiredAnyPermissions", [])
        deny_in_narrowed = raw_entry.get("denyInNarrowed", False)
        read_only = raw_entry.get("readOnly", True)
        if not isinstance(req_all, list) or not all(isinstance(p, str) and p for p in req_all):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has invalid requiredAllPermissions"
            )
        if not isinstance(req_any, list) or not all(isinstance(p, str) and p for p in req_any):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has invalid requiredAnyPermissions"
            )
        if not isinstance(deny_in_narrowed, bool):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has non-boolean denyInNarrowed"
            )
        if not isinstance(read_only, bool):
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} has non-boolean readOnly"
            )
        if not deny_in_narrowed and not req_all and not req_any:
            raise ValueError(
                f"Static permission manifest {source_label} entry #{idx} ({owner}#{method}) must declare "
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
        source_path=source_path,
    )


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
    return _parse_static_permission_entries(entries, str(path), source_path=path)


def serialize_static_permission_manifest(manifest: StaticPermissionManifest) -> str:
    """Serialize a validated StaticPermissionManifest to canonical JSON."""
    all_entries: list[StaticPermissionEntry] = sorted(
        list(manifest.by_owner_method.values()) + list(manifest.by_owner_method_arity.values()),
        key=lambda e: (e.owner, e.method, -1 if e.arg_count is None else e.arg_count),
    )
    rendered: list[dict[str, Any]] = []
    for entry in all_entries:
        item: dict[str, Any] = {"owner": entry.owner, "method": entry.method}
        if entry.arg_count is not None:
            item["argCount"] = entry.arg_count
        if entry.required_all_permissions:
            item["requiredAllPermissions"] = list(entry.required_all_permissions)
        if entry.required_any_permissions:
            item["requiredAnyPermissions"] = list(entry.required_any_permissions)
        if entry.deny_in_narrowed:
            item["denyInNarrowed"] = True
        item["readOnly"] = entry.read_only
        rendered.append(item)
    return json.dumps({"schemaVersion": 1, "entries": rendered}, indent=2) + "\n"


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


@dataclass(frozen=True)
class ThreadAffinityManifest:
    """Declarative UI-thread affinity exception manifest loaded from JSON."""

    by_owner_method: dict[tuple[str, str], str]
    by_owner_method_descriptor: dict[tuple[str, str, str], str]
    source_path: Path | None = None

    def lookup(
        self,
        owner_internal: str,
        method_name: str,
        descriptor: str | None = None,
    ) -> tuple[str | None, tuple[str, str, str | None] | None]:
        """Look up a thread-affinity override by exact signature or class-member key."""
        if descriptor is not None:
            exact_key = (owner_internal, method_name, descriptor)
            if exact_key in self.by_owner_method_descriptor:
                return self.by_owner_method_descriptor[exact_key], exact_key
        base_key = (owner_internal, method_name)
        if base_key in self.by_owner_method:
            return self.by_owner_method[base_key], (owner_internal, method_name, None)
        return None, None

    def all_keys(self) -> set[tuple[str, str, str | None]]:
        """Return the set of all exact and class-member keys declared in this manifest."""
        keys: set[tuple[str, str, str | None]] = {
            (owner, method, None) for owner, method in self.by_owner_method
        }
        keys.update(self.by_owner_method_descriptor.keys())
        return keys


def _parse_thread_affinity_entries(
    entries: list[Any],
    source_label: str,
    source_path: Path | None = None,
) -> ThreadAffinityManifest:
    by_owner_method: dict[tuple[str, str], str] = {}
    by_owner_method_descriptor: dict[tuple[str, str, str], str] = {}

    for idx, entry in enumerate(entries):
        if not isinstance(entry, dict):
            raise ValueError(
                f"Thread-affinity manifest {source_label} entry #{idx} must be a JSON object"
            )
        owner = entry.get("owner")
        method = entry.get("method")
        affinity = entry.get("affinity")
        descriptor = entry.get("descriptor")
        if not isinstance(owner, str) or not owner.startswith("dev/turboism/sdk/"):
            raise ValueError(
                f"Thread-affinity manifest {source_label} entry #{idx} has invalid 'owner': {owner!r}"
            )
        if not isinstance(method, str) or not method:
            raise ValueError(
                f"Thread-affinity manifest {source_label} entry #{idx} has invalid 'method': {method!r}"
            )
        if not isinstance(affinity, str) or affinity not in _VALID_THREAD_AFFINITIES:
            raise ValueError(
                f"Thread-affinity manifest {source_label} entry #{idx} has invalid 'affinity': "
                f"{affinity!r} (expected one of {sorted(_VALID_THREAD_AFFINITIES)})"
            )
        if descriptor is not None:
            if not isinstance(descriptor, str) or not descriptor.startswith("("):
                raise ValueError(
                    f"Thread-affinity manifest {source_label} entry #{idx} has invalid 'descriptor': "
                    f"{descriptor!r}"
                )
            exact_key = (owner, method, descriptor)
            if exact_key in by_owner_method_descriptor:
                raise ValueError(
                    f"Duplicate thread-affinity manifest entry in {source_label}: "
                    f"{owner}#{method}{descriptor}"
                )
            by_owner_method_descriptor[exact_key] = affinity
        else:
            base_key = (owner, method)
            if base_key in by_owner_method:
                raise ValueError(
                    f"Duplicate thread-affinity manifest entry in {source_label}: {owner}#{method}"
                )
            by_owner_method[base_key] = affinity

    for owner, method, descriptor in by_owner_method_descriptor:
        if (owner, method) in by_owner_method:
            raise ValueError(
                f"Ambiguous thread-affinity manifest entries in {source_label}: {owner}#{method} has both "
                f"descriptor-less and descriptor-specific ({descriptor}) entries"
            )

    return ThreadAffinityManifest(
        by_owner_method=by_owner_method,
        by_owner_method_descriptor=by_owner_method_descriptor,
        source_path=source_path,
    )


def load_thread_affinity_manifest(
    path: Path = DEFAULT_THREAD_AFFINITY_MANIFEST_PATH,
) -> ThreadAffinityManifest:
    """Load and validate a declarative JSON thread-affinity exception manifest."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"Thread-affinity manifest {path} must be a JSON object")
    schema_version = raw.get("schemaVersion")
    if isinstance(schema_version, bool) or schema_version != 1:
        raise ValueError(
            f"Unsupported thread-affinity manifest schemaVersion in {path}: {schema_version!r}"
        )
    entries = raw.get("entries")
    if not isinstance(entries, list):
        raise ValueError(f"Thread-affinity manifest {path} must contain an 'entries' array")
    return _parse_thread_affinity_entries(entries, str(path), source_path=path)


@dataclass(frozen=True)
class PermissionPolicyDerivedManifests:
    """Read-only, static-permission, and thread-affinity views derived from sdk-permission-policy.json."""

    read_only_overrides: dict[tuple[str, str], bool]
    static_permission_manifest: StaticPermissionManifest
    thread_affinity_manifest: ThreadAffinityManifest
    source_path: Path | None = None


def load_permission_policy_manifests(
    path: Path = DEFAULT_PERMISSION_POLICY_PATH,
) -> PermissionPolicyDerivedManifests:
    """Load and validate unified SDK permission policy rules for Python SDK generation."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"Permission policy {path} must be a JSON object")
    if raw.get("schemaVersion") != 1:
        raise ValueError(
            f"Unsupported permission policy schemaVersion in {path}: {raw.get('schemaVersion')!r}"
        )

    read_only_overrides: dict[tuple[str, str], bool] = {}

    def _record_read_only(owner: str, method: str, is_read_only: bool, context: str) -> None:
        key = (owner, method)
        existing = read_only_overrides.get(key)
        if existing is not None and existing != is_read_only:
            raise ValueError(
                f"Conflicting read-only classification in {path} for {owner}#{method} "
                f"({context}): {existing!r} vs {is_read_only!r}"
            )
        read_only_overrides[key] = is_read_only

    services = raw.get("services")
    if not isinstance(services, list):
        raise ValueError(f"Permission policy {path} must contain a 'services' array")
    for idx, svc in enumerate(services):
        if not isinstance(svc, dict) or not isinstance(svc.get("api"), str):
            raise ValueError(f"Permission policy {path} services[{idx}] missing 'api'")
        owner = svc["api"].replace(".", "/")
        methods = svc.get("methods", [])
        if not isinstance(methods, list):
            raise ValueError(f"Permission policy {path} services[{idx}].methods must be a list")
        for m in methods:
            if not isinstance(m, dict):
                raise ValueError(f"Permission policy {path} services[{idx}] method must be object")
            mname = m.get("method")
            access = m.get("access")
            perm_id = m.get("permissionId")
            if not isinstance(mname, str) or not mname:
                raise ValueError(f"Permission policy {path} services[{idx}] invalid method name")
            if access not in ("READ", "WRITE", "UNRESTRICTED"):
                raise ValueError(
                    f"Permission policy {path} {owner}#{mname} has invalid access {access!r}"
                )
            if access == "READ" and isinstance(perm_id, str) and perm_id.endswith(".write"):
                raise ValueError(
                    f"Permission policy {path} {owner}#{mname} declares access=READ with "
                    f"write-only permissionId {perm_id!r}"
                )
            _record_read_only(owner, mname, access in ("READ", "UNRESTRICTED"), "services")

    entities = raw.get("cubismEntities")
    if not isinstance(entities, list):
        raise ValueError(f"Permission policy {path} must contain a 'cubismEntities' array")
    for idx, ent in enumerate(entities):
        if not isinstance(ent, dict) or not isinstance(ent.get("api"), str):
            raise ValueError(f"Permission policy {path} cubismEntities[{idx}] missing 'api'")
        owner = ent["api"].replace(".", "/")
        methods = ent.get("methods", [])
        if not isinstance(methods, list):
            raise ValueError(
                f"Permission policy {path} cubismEntities[{idx}].methods must be a list"
            )
        for m in methods:
            if not isinstance(m, dict):
                raise ValueError(
                    f"Permission policy {path} cubismEntities[{idx}] method must be object"
                )
            mname = m.get("method")
            access = m.get("access")
            req_all = m.get("requiredAllPermissions", [])
            read_only_probe = bool(m.get("readOnlyProbe", False))
            if not isinstance(mname, str) or not mname:
                raise ValueError(
                    f"Permission policy {path} cubismEntities[{idx}] invalid method name"
                )
            if access not in ("READ", "WRITE"):
                raise ValueError(
                    f"Permission policy {path} {owner}#{mname} has invalid access {access!r}"
                )
            if access == "READ" and any(
                isinstance(p, str) and p.endswith(".write") for p in req_all
            ):
                raise ValueError(
                    f"Permission policy {path} {owner}#{mname} declares access=READ with "
                    f"write-only requiredAllPermissions {req_all!r}"
                )
            _record_read_only(
                owner, mname, (access == "READ") or read_only_probe, "cubismEntities"
            )

    def _normalize_owner_entries(items: list[Any]) -> list[Any]:
        normalized: list[Any] = []
        for item in items:
            if isinstance(item, dict) and isinstance(item.get("owner"), str):
                copy = dict(item)
                copy["owner"] = copy["owner"].replace(".", "/")
                normalized.append(copy)
            else:
                normalized.append(item)
        return normalized

    static_methods = raw.get("staticMethods")
    if not isinstance(static_methods, list):
        raise ValueError(f"Permission policy {path} must contain a 'staticMethods' array")
    static_manifest = _parse_static_permission_entries(
        _normalize_owner_entries(static_methods), f"{path}#staticMethods", source_path=path
    )

    thread_affinity = raw.get("threadAffinity")
    if not isinstance(thread_affinity, list):
        raise ValueError(f"Permission policy {path} must contain a 'threadAffinity' array")
    thread_affinity_manifest = _parse_thread_affinity_entries(
        _normalize_owner_entries(thread_affinity), f"{path}#threadAffinity", source_path=path
    )

    return PermissionPolicyDerivedManifests(
        read_only_overrides=read_only_overrides,
        static_permission_manifest=static_manifest,
        thread_affinity_manifest=thread_affinity_manifest,
        source_path=path,
    )


def merge_read_only_manifest_with_policy(
    manifest: ReadOnlyManifest,
    policy: PermissionPolicyDerivedManifests,
) -> ReadOnlyManifest:
    """Merge supplemental read-only manifest with policy-derived classifications, failing closed on overlaps."""
    overlaps: list[str] = []
    for owner, method in manifest.by_owner_method:
        if (owner, method) in policy.read_only_overrides:
            overlaps.append(f"{owner}#{method}")
    for owner, method, descriptor in manifest.by_owner_method_descriptor:
        if (owner, method) in policy.read_only_overrides:
            overlaps.append(f"{owner}#{method}{descriptor}")
    if overlaps:
        formatted = "\n".join(f"  - {item}" for item in sorted(overlaps))
        raise ValueError(
            f"Read-only manifest {manifest.source_path} contains entries already governed by "
            f"permission policy {policy.source_path} ({len(overlaps)}):\n{formatted}\n"
            "Remove overlapping entries from scripts/python-sdk-read-only-manifest.json."
        )
    return ReadOnlyManifest(
        by_owner_method=dict(manifest.by_owner_method),
        by_owner_method_descriptor=dict(manifest.by_owner_method_descriptor),
        source_path=manifest.source_path,
        policy_by_owner_method=dict(policy.read_only_overrides),
    )


def validate_thread_affinity_manifest(
    members: list[AdmittedMember],
    manifest: ThreadAffinityManifest,
    by_name: dict[str, ClassInfo] | None = None,
) -> None:
    """Validate that every thread-affinity manifest entry matches at least one admitted instance method."""
    matched_keys: set[tuple[str, str, str | None]] = set()
    for m in members:
        if m.is_static or m.is_constructor or m.is_field_getter:
            continue
        if by_name is not None:
            cls = by_name.get(m.owner_internal)
            if cls is not None and (cls.is_record or bool(cls.access & ACC_ENUM)):
                continue
        _affinity, matched_key = manifest.lookup(m.owner_internal, m.name, m.descriptor)
        if matched_key is not None:
            matched_keys.add(matched_key)

    stale_keys = sorted(
        manifest.all_keys() - matched_keys,
        key=lambda item: (item[0], item[1], item[2] or ""),
    )
    if stale_keys:
        formatted_stale = "\n".join(
            f"  - {owner}#{method}{desc or ''}" for owner, method, desc in stale_keys
        )
        raise ValueError(
            f"Stale entries in thread-affinity manifest ({len(stale_keys)}):\n{formatted_stale}"
        )


_DEFAULT_PERMISSION_POLICY = load_permission_policy_manifests(DEFAULT_PERMISSION_POLICY_PATH)
_DEFAULT_READ_ONLY_MANIFEST = merge_read_only_manifest_with_policy(
    load_read_only_manifest(DEFAULT_READ_ONLY_MANIFEST_PATH),
    _DEFAULT_PERMISSION_POLICY,
)
_DEFAULT_THREAD_AFFINITY_MANIFEST = _DEFAULT_PERMISSION_POLICY.thread_affinity_manifest
_READ_ONLY_OVERRIDES = frozenset(
    key
    for key, value in {
        **_DEFAULT_READ_ONLY_MANIFEST.policy_by_owner_method,
        **_DEFAULT_READ_ONLY_MANIFEST.by_owner_method,
    }.items()
    if value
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
    if (
        return_type.array_dims == 0
        and return_type.base_kind == "L"
        and return_type.internal_name == "dev/turboism/sdk/plugin/Registration"
        and not owner_is_value_type
    ):
        return False, True, matched_key
    if manifest_value is not None:
        return manifest_value, True, matched_key
    if owner_is_value_type:
        return True, True, None
    if is_static and method_name in _PURE_STATIC_FACTORIES:
        return True, True, None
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
