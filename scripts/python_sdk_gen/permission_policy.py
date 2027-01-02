"""Permission-policy-derived manifests for Python SDK generation."""

from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Any

from sdk_api_baseline_common import ACC_ENUM

if TYPE_CHECKING:
    from python_sdk_gen.jvm_types import AdmittedMember
    from python_sdk_gen.manifests import (
        ReadOnlyManifest,
        StaticPermissionManifest,
        ThreadAffinityManifest,
    )
    from sdk_api_baseline_model import ClassInfo


_CORE_PRIVILEGED_CONTEXT_TYPES = frozenset(
    {
        "dev.turboism.sdk.plugin.PluginContext",
        "dev.turboism.sdk.plugin.PluginServiceDirectory",
    }
)


def load_unprivileged_static_param_types(path: Path) -> frozenset[str]:
    """Load unprivileged SDK static/constructor parameter types from sdk-permission-policy.json."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"Permission policy {path} must be a JSON object")
    value_types = raw.get("unprivilegedValueTypes")
    infra_types = raw.get("unprivilegedInfrastructureTypes")
    if not isinstance(value_types, list) or not all(isinstance(t, str) and t for t in value_types):
        raise ValueError(
            f"Permission policy {path} must declare non-empty 'unprivilegedValueTypes'"
        )
    if not isinstance(infra_types, list) or not all(isinstance(t, str) and t for t in infra_types):
        raise ValueError(
            f"Permission policy {path} must declare non-empty 'unprivilegedInfrastructureTypes'"
        )
    top_level_services: set[str] = set(_CORE_PRIVILEGED_CONTEXT_TYPES)
    services = raw.get("services", [])
    if isinstance(services, list):
        for entry in services:
            if isinstance(entry, dict) and entry.get("topLevelService") is True:
                api = entry.get("api")
                if isinstance(api, str) and api:
                    top_level_services.add(api)

    allowed: set[str] = {name.replace(".", "/") for name in value_types}
    for name in infra_types:
        if name not in top_level_services:
            allowed.add(name.replace(".", "/"))
    return frozenset(allowed)


def serialize_static_permission_manifest(manifest: StaticPermissionManifest) -> str:
    """Serialize a validated StaticPermissionManifest to canonical JSON."""
    all_entries = sorted(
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


@dataclass(frozen=True)
class PermissionPolicyDerivedManifests:
    """Read-only, static-permission, and thread-affinity views derived from sdk-permission-policy.json."""

    read_only_overrides: dict[tuple[str, str], bool]
    static_permission_manifest: StaticPermissionManifest
    thread_affinity_manifest: ThreadAffinityManifest
    source_path: Path | None = None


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


def load_permission_policy_manifests(
    path: Path,
    *,
    parse_static_entries: Callable[..., StaticPermissionManifest],
    parse_thread_affinity_entries: Callable[..., ThreadAffinityManifest],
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
            _record_read_only(owner, mname, (access == "READ") or read_only_probe, "cubismEntities")

    static_methods = raw.get("staticMethods")
    if not isinstance(static_methods, list):
        raise ValueError(f"Permission policy {path} must contain a 'staticMethods' array")
    static_manifest = parse_static_entries(
        _normalize_owner_entries(static_methods), f"{path}#staticMethods", source_path=path
    )

    thread_affinity = raw.get("threadAffinity")
    if not isinstance(thread_affinity, list):
        raise ValueError(f"Permission policy {path} must contain a 'threadAffinity' array")
    thread_affinity_manifest = parse_thread_affinity_entries(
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
    *,
    read_only_manifest_cls: type[ReadOnlyManifest],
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
    return read_only_manifest_cls(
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
