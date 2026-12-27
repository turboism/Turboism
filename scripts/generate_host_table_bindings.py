#!/usr/bin/env python3
"""Validate all host mapping JSON tables and generate typed Java bindings.

Validates every JSON table under
``runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/`` plus
``runtime/src/main/resources/dev/turboism/mapping/host-symbols.json`` against
``turboism.host-table/v2`` (``schemaVersion: 2``), validates every functional-domain
``runtime/src/main/resources/dev/turboism/mapping/host-bindings/*.json`` table against
``turboism.host-bindings/v1`` (``schemaVersion: 1``), and generates strongly-typed
domain binding classes under ``dev.turboism.adapter.cubism.optimization`` plus
``dev.turboism.internal.HostTableVersions``.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev import class_pins
from turboism_dev.json_io import read_json

TARGET_CLASSES_REL = Path("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes")
HOST_BINDINGS_REL = Path("runtime/src/main/resources/dev/turboism/mapping/host-bindings")
HOST_SYMBOLS_REL = Path("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json")
OPTIMIZATION_BINDINGS_PACKAGE = "dev.turboism.adapter.cubism.optimization"
OPTIMIZATION_BINDINGS_PACKAGE_REL = Path("dev/turboism/adapter/cubism/optimization")
DOMAIN_HOST_BINDING_CLASSES: tuple[tuple[str, str], ...] = (
    ("animation-timeline-bindings", "AnimationTimelineBindings"),
    ("atlas-compositing-bindings", "AtlasCompositingBindings"),
    ("atlas-solver-bindings", "AtlasSolverBindings"),
    ("clip-mask-picker-bindings", "ClipMaskPickerBindings"),
    ("export-persistence-bindings", "ExportPersistenceBindings"),
    ("geometry-matrix-bindings", "GeometryMatrixBindings"),
    ("gl-shader-upload-bindings", "GlShaderUploadBindings"),
    ("interpolation-bindings", "InterpolationBindings"),
    ("memory-leak-bindings", "MemoryLeakBindings"),
    ("mesh-edit-bindings", "MeshEditBindings"),
    ("model-open-bindings", "ModelOpenBindings"),
    ("model-update-bindings", "ModelUpdateBindings"),
    ("modeling-ui-bindings", "ModelingUiBindings"),
    ("physics-acceleration-bindings", "PhysicsAccelerationBindings"),
    ("psd-import-bindings", "PsdImportBindings"),
    ("render-pass-bindings", "RenderPassBindings"),
    ("save-serialization-bindings", "SaveSerializationBindings"),
    ("triangulation-bindings", "TriangulationBindings"),
    ("warp-deform-bindings", "WarpDeformBindings"),
    ("warp-grid-bindings", "WarpGridBindings"),
)
GENERATED_VERSIONS_CLASS_REL = Path("dev/turboism/internal/HostTableVersions.java")
HOST_BINDINGS_FORMAT = "turboism.host-bindings/v1"
HOST_BINDINGS_ALLOWED_TOP_KEYS = frozenset(
    {"format", "schemaVersion", "supportedSince", "classes", "descriptors", "bindings"}
)
HOST_BINDINGS_ALLOWED_KINDS = frozenset(
    {"virtual", "staticCall", "construct", "getter", "setter", "field"}
)


class HostTableSchemaError(ValueError):
    """Raised when any host mapping JSON table violates schema v2."""


def _reject_duplicate_keys(pairs: list[tuple[str, object]]) -> dict[str, object]:
    """Fail closed when a JSON object declares duplicate keys."""
    result: dict[str, object] = {}
    for key, value in pairs:
        if key in result:
            raise HostTableSchemaError(f"duplicate JSON key '{key}'")
        result[key] = value
    return result


def reviewed_versions(repo_root: Path) -> list[str]:
    """Return all reviewed Cubism Editor versions in canonical order."""
    releases = load_releases(repo_root / SOURCE_RELATIVE)
    return [str(release["version"]) for release in releases]


def collect_table_paths(repo_root: Path) -> list[Path]:
    """Return all 57 host mapping JSON table paths in deterministic order."""
    target_dir = repo_root / TARGET_CLASSES_REL
    if not target_dir.is_dir():
        raise HostTableSchemaError(f"missing target-classes directory: {target_dir}")
    paths = sorted(target_dir.glob("*.json"))
    host_symbols = repo_root / HOST_SYMBOLS_REL
    if not host_symbols.is_file():
        raise HostTableSchemaError(f"missing host-symbols table: {host_symbols}")
    paths.append(host_symbols)
    return paths


def validate_all_tables(repo_root: Path) -> list[Path]:
    """Validate every host mapping table against schema v2; raise on any error."""
    versions = reviewed_versions(repo_root)
    paths = collect_table_paths(repo_root)
    errors: list[str] = []
    for path in paths:
        rel = path.relative_to(repo_root).as_posix()
        try:
            doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
            class_pins.expand(doc, versions, require_v2=True)
        except (OSError, ValueError, json.JSONDecodeError, class_pins.ClassPinError) as exc:
            errors.append(f"{rel}: {exc}")
    if errors:
        detail = "\n  ".join(errors)
        raise HostTableSchemaError(
            f"host table schema v2 validation failed ({len(errors)} error(s)):\n  {detail}"
        )
    return paths


def to_constant_name(key: str) -> str:
    """Convert a camelCase table value id to a SCREAMING_SNAKE_CASE Java constant."""
    step1 = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", key)
    step2 = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1_\2", step1)
    return step2.upper()


def is_valid_java_identifier(name: str) -> bool:
    """Return whether ``name`` is a simple ASCII Java identifier."""
    return bool(re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", name))


def _expand_version_selector(selector: str, versions: list[str], context: str) -> list[str]:
    if ".." in selector:
        start, end = selector.split("..", 1)
        if start not in versions or end not in versions:
            raise HostTableSchemaError(f"{context}: unknown version in range '{selector}'")
        si, ei = versions.index(start), versions.index(end)
        if si > ei:
            raise HostTableSchemaError(f"{context}: inverted version range '{selector}'")
        return versions[si : ei + 1]
    if selector not in versions:
        raise HostTableSchemaError(f"{context}: unreviewed version '{selector}'")
    return [selector]


def _versions_between(
    since: str | None, until: str | None, versions: list[str], context: str
) -> list[str]:
    si = 0
    ei = len(versions) - 1
    if since is not None:
        if since not in versions:
            raise HostTableSchemaError(f"{context}: unreviewed supportedSince '{since}'")
        si = versions.index(since)
    if until is not None:
        if until not in versions:
            raise HostTableSchemaError(f"{context}: unreviewed supportedUntil '{until}'")
        ei = versions.index(until)
    if si > ei:
        raise HostTableSchemaError(f"{context}: inverted supportedSince/supportedUntil")
    return versions[si : ei + 1]


def _to_pascal_case(name: str) -> str:
    if not name:
        return name
    return name[0].upper() + name[1:]


def _resolve_host_binding_doc(
    doc: dict[str, object], versions: list[str], rel: str
) -> tuple[
    list[str],
    dict[str, dict[str, str | None]],
    dict[str, dict[str, str | None]],
    dict[str, dict[str, tuple[str, str, str, str] | None]],
]:
    if doc.get("format") != HOST_BINDINGS_FORMAT:
        raise HostTableSchemaError(f"{rel}: format must be '{HOST_BINDINGS_FORMAT}'")
    if doc.get("schemaVersion") != 1:
        raise HostTableSchemaError(f"{rel}: schemaVersion must be 1")
    unknown = set(doc.keys()) - HOST_BINDINGS_ALLOWED_TOP_KEYS
    if unknown:
        raise HostTableSchemaError(f"{rel}: unknown top-level keys {sorted(unknown)}")

    table_since = doc.get("supportedSince")
    if table_since is not None and not isinstance(table_since, str):
        raise HostTableSchemaError(f"{rel}: supportedSince must be a string")
    supported = _versions_between(table_since, None, versions, rel)

    classes_resolved: dict[str, dict[str, str | None]] = {}
    raw_classes = doc.get("classes") or {}
    if not isinstance(raw_classes, dict):
        raise HostTableSchemaError(f"{rel}: classes must be an object")
    for alias, raw in raw_classes.items():
        if isinstance(raw, str):
            default_name: str | None = raw
            active = set(supported)
            overrides: dict[str, object] = {}
        elif isinstance(raw, dict):
            default_name = raw.get("default")
            active = set(
                _versions_between(
                    raw.get("supportedSince"),
                    raw.get("supportedUntil"),
                    versions,
                    f"{rel}:classes.{alias}",
                )
            ) & set(supported)
            overrides = raw.get("overrides") or {}
        else:
            raise HostTableSchemaError(f"{rel}: classes.{alias} must be string or object")
        expanded_ov: dict[str, object] = {}
        for sel, patch in overrides.items():
            for v in _expand_version_selector(sel, versions, f"{rel}:classes.{alias}"):
                expanded_ov[v] = patch
        per_ver: dict[str, str | None] = {}
        for v in supported:
            if v not in active:
                per_ver[v] = None
                continue
            val = default_name
            if v in expanded_ov:
                patch = expanded_ov[v]
                if patch is None:
                    val = None
                elif isinstance(patch, str):
                    val = patch
                elif isinstance(patch, dict):
                    if "name" in patch:
                        val = patch["name"]
                    elif "default" in patch:
                        val = patch["default"]
            per_ver[v] = val
        classes_resolved[alias] = per_ver

    descriptors_resolved: dict[str, dict[str, str | None]] = {}
    raw_descs = doc.get("descriptors") or {}
    if not isinstance(raw_descs, dict):
        raise HostTableSchemaError(f"{rel}: descriptors must be an object")
    for desc_id, raw in raw_descs.items():
        if isinstance(raw, str):
            default_desc: str | None = raw
            active = set(supported)
            overrides = {}
        elif isinstance(raw, dict):
            default_desc = raw.get("default")
            active = set(
                _versions_between(
                    raw.get("supportedSince"),
                    raw.get("supportedUntil"),
                    versions,
                    f"{rel}:descriptors.{desc_id}",
                )
            ) & set(supported)
            overrides = raw.get("overrides") or {}
        else:
            raise HostTableSchemaError(f"{rel}: descriptors.{desc_id} must be string or object")
        expanded_ov = {}
        for sel, patch in overrides.items():
            for v in _expand_version_selector(sel, versions, f"{rel}:descriptors.{desc_id}"):
                expanded_ov[v] = patch
        per_ver = {}
        for v in supported:
            if v not in active:
                per_ver[v] = None
                continue
            val = default_desc
            if v in expanded_ov:
                patch = expanded_ov[v]
                val = None if patch is None else str(patch)
            per_ver[v] = val
        descriptors_resolved[desc_id] = per_ver

    bindings_resolved: dict[str, dict[str, tuple[str, str, str, str] | None]] = {}
    raw_bindings = doc.get("bindings") or {}
    if not isinstance(raw_bindings, dict):
        raise HostTableSchemaError(f"{rel}: bindings must be an object")
    for bid, raw in raw_bindings.items():
        if not isinstance(raw, dict):
            raise HostTableSchemaError(f"{rel}: bindings.{bid} must be an object")
        default_owner = raw.get("owner")
        default_member = raw.get("member")
        default_desc = raw.get("descriptor")
        default_kind = raw.get("kind")
        active = set(
            _versions_between(
                raw.get("supportedSince"),
                raw.get("supportedUntil"),
                versions,
                f"{rel}:bindings.{bid}",
            )
        ) & set(supported)
        overrides = raw.get("overrides") or {}
        expanded_ov = {}
        for sel, patch in overrides.items():
            for v in _expand_version_selector(sel, versions, f"{rel}:bindings.{bid}"):
                expanded_ov[v] = patch
        per_ver_b: dict[str, tuple[str, str, str, str] | None] = {}
        for v in supported:
            if v not in active:
                per_ver_b[v] = None
                continue
            owner = default_owner
            member = default_member
            desc = default_desc
            kind = default_kind
            if v in expanded_ov:
                patch = expanded_ov[v]
                if patch is None:
                    per_ver_b[v] = None
                    continue
                if not isinstance(patch, dict):
                    raise HostTableSchemaError(f"{rel}: bindings.{bid}@{v} override must be object")
                if "owner" in patch:
                    owner = patch["owner"]
                if "member" in patch:
                    member = patch["member"]
                if "descriptor" in patch:
                    desc = patch["descriptor"]
                if "kind" in patch:
                    kind = patch["kind"]
            if kind not in HOST_BINDINGS_ALLOWED_KINDS:
                raise HostTableSchemaError(f"{rel}: bindings.{bid}@{v} invalid kind '{kind}'")
            resolved_owner = owner
            if isinstance(owner, str) and owner.startswith("@class:"):
                alias = owner[len("@class:") :]
                if alias not in classes_resolved:
                    raise HostTableSchemaError(
                        f"{rel}: bindings.{bid}@{v} references unknown @class:{alias}"
                    )
                resolved_owner = classes_resolved[alias].get(v)
                if resolved_owner is None:
                    per_ver_b[v] = None
                    continue
            if not isinstance(resolved_owner, str) or not resolved_owner:
                raise HostTableSchemaError(f"{rel}: bindings.{bid}@{v} missing owner")
            resolved_member = "<init>" if (kind == "construct" and not member) else member
            if not isinstance(resolved_member, str) or not resolved_member:
                raise HostTableSchemaError(f"{rel}: bindings.{bid}@{v} missing member")
            if not isinstance(desc, str) or not desc:
                raise HostTableSchemaError(f"{rel}: bindings.{bid}@{v} missing descriptor")
            per_ver_b[v] = (resolved_owner, resolved_member, desc, str(kind))
        bindings_resolved[bid] = per_ver_b

    return supported, classes_resolved, descriptors_resolved, bindings_resolved


def validate_host_binding_tables(repo_root: Path) -> list[Path]:
    """Validate every declarative host-bindings JSON table against schema v1."""
    versions = reviewed_versions(repo_root)
    bindings_dir = repo_root / HOST_BINDINGS_REL
    if not bindings_dir.is_dir():
        return []
    paths = sorted(bindings_dir.glob("*.json"))
    errors: list[str] = []
    for path in paths:
        rel = path.relative_to(repo_root).as_posix()
        try:
            doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
            _resolve_host_binding_doc(doc, versions, rel)
        except (OSError, ValueError, json.JSONDecodeError, HostTableSchemaError) as exc:
            errors.append(f"{rel}: {exc}")
    if errors:
        detail = "\n  ".join(errors)
        raise HostTableSchemaError(
            f"host binding table validation failed ({len(errors)} error(s)):\n  {detail}"
        )
    return paths


def render_domain_host_binding_class(repo_root: Path, table_name: str, class_name: str) -> str:
    """Render a strongly-typed immutable Java binding class from ``host-bindings/<table_name>.json``."""
    versions = reviewed_versions(repo_root)
    table_rel = HOST_BINDINGS_REL / f"{table_name}.json"
    table_path = repo_root / table_rel
    if not table_path.is_file():
        raise HostTableSchemaError(f"missing configured domain host-binding table: {table_rel}")
    doc = read_json(table_path, object_pairs_hook=_reject_duplicate_keys)
    supported, classes_resolved, descriptors_resolved, bindings_resolved = (
        _resolve_host_binding_doc(doc, versions, table_rel.as_posix())
    )

    lines: list[str] = [
        f"package {OPTIMIZATION_BINDINGS_PACKAGE};",
        "",
        "import dev.turboism.mapping.verification.HostBindingTable;",
        "import java.util.List;",
        "import java.util.Optional;",
        "import java.util.Set;",
        "",
        "/**",
        f" * Generated strongly-typed host bindings from {{@code mapping/host-bindings/{table_name}.json}}.",
        " *",
        f" * <p>Generated at build time from {{@code mapping/host-bindings/{table_name}.json}}",
        " * ({@code turboism.host-bindings/v1}). Invariant entries bind once at class initialization;",
        " * version-varying or version-scoped entries resolve through {@link HostBindingTable}.</p>",
        " */",
        f"public final class {class_name} {{",
        "",
        f"    /** Resource base name of the {{@code {table_name}}} host-binding table. */",
        f'    public static final String TABLE = "{table_name}";',
        "",
    ]

    seen_constants: set[str] = set()
    seen_methods: set[str] = set()

    for alias, per_ver in classes_resolved.items():
        vals = [per_ver.get(v) for v in supported]
        non_null = {v for v in vals if v is not None}
        all_present = all(v is not None for v in vals)
        if all_present and len(non_null) == 1:
            const_name = f"CLASS_{to_constant_name(alias)}"
            if not is_valid_java_identifier(const_name) or const_name in seen_constants:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate class constant '{const_name}'"
                )
            seen_constants.add(const_name)
            lines.append(
                f'    public static final String {const_name} = HostBindingTable.baselineClassName(TABLE, "{alias}");'
            )
        else:
            method_base = f"class{_to_pascal_case(alias)}"
            if not is_valid_java_identifier(method_base) or method_base in seen_methods:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate class accessor '{method_base}'"
                )
            seen_methods.add(method_base)
            lines.extend(
                [
                    f"    public static String {method_base}(final String version) {{",
                    f'        return HostBindingTable.className(TABLE, version, "{alias}");',
                    "    }",
                    "",
                    f"    public static Optional<String> {method_base}Optional(final String version) {{",
                    f'        return HostBindingTable.optionalClassName(TABLE, version, "{alias}");',
                    "    }",
                    "",
                    f"    public static String {method_base}Default() {{",
                    f'        return HostBindingTable.className(TABLE, "{alias}");',
                    "    }",
                    "",
                    f"    public static Set<String> {method_base}Values() {{",
                    f'        return HostBindingTable.classNameValues(TABLE, "{alias}");',
                    "    }",
                    "",
                ]
            )

    if descriptors_resolved:
        lines.append("")
    for desc_id, per_ver in descriptors_resolved.items():
        vals = [per_ver.get(v) for v in supported]
        non_null = {v for v in vals if v is not None}
        all_present = all(v is not None for v in vals)
        if all_present and len(non_null) == 1:
            const_name = f"DESC_{to_constant_name(desc_id)}"
            if not is_valid_java_identifier(const_name) or const_name in seen_constants:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate descriptor constant '{const_name}'"
                )
            seen_constants.add(const_name)
            lines.append(
                f'    public static final String {const_name} = HostBindingTable.descriptor(TABLE, "{desc_id}");'
            )
        else:
            method_base = f"desc{_to_pascal_case(desc_id)}"
            if not is_valid_java_identifier(method_base) or method_base in seen_methods:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate descriptor accessor '{method_base}'"
                )
            seen_methods.add(method_base)
            lines.extend(
                [
                    f"    public static String {method_base}(final String version) {{",
                    f'        return HostBindingTable.descriptor(TABLE, version, "{desc_id}");',
                    "    }",
                    "",
                    f"    public static Set<String> {method_base}Values() {{",
                    f'        return HostBindingTable.descriptorValues(TABLE, "{desc_id}");',
                    "    }",
                    "",
                ]
            )

    if bindings_resolved:
        lines.append("")
    for bid, per_ver_b in bindings_resolved.items():
        bvals = [per_ver_b.get(v) for v in supported]
        non_null_b = {v for v in bvals if v is not None}
        all_present_b = all(v is not None for v in bvals)
        if all_present_b and len(non_null_b) == 1:
            const_name = to_constant_name(bid)
            if not is_valid_java_identifier(const_name) or const_name in seen_constants:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate binding constant '{const_name}'"
                )
            seen_constants.add(const_name)
            lines.append(
                f"    public static final HostBindingTable.BindingSpec {const_name} = "
                f'HostBindingTable.baselineBinding(TABLE, "{bid}");'
            )
        else:
            if not is_valid_java_identifier(bid) or bid in seen_methods:
                raise HostTableSchemaError(
                    f"{table_rel}: invalid or duplicate binding accessor '{bid}'"
                )
            seen_methods.add(bid)
            lines.extend(
                [
                    f"    public static HostBindingTable.BindingSpec {bid}(final String version) {{",
                    f'        return HostBindingTable.binding(TABLE, version, "{bid}");',
                    "    }",
                    "",
                    f"    public static Optional<HostBindingTable.BindingSpec> {bid}Optional(final String version) {{",
                    f'        return HostBindingTable.optionalBinding(TABLE, version, "{bid}");',
                    "    }",
                    "",
                    f"    public static HostBindingTable.BindingSpec {bid}Default() {{",
                    f'        return HostBindingTable.bindingCandidates(TABLE, "{bid}").get(0);',
                    "    }",
                    "",
                    f"    public static List<HostBindingTable.BindingSpec> {bid}Candidates() {{",
                    f'        return HostBindingTable.bindingCandidates(TABLE, "{bid}");',
                    "    }",
                    "",
                ]
            )

    lines.extend(
        [
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_domain_host_binding_classes(repo_root: Path) -> dict[Path, str]:
    """Render every configured strongly-typed domain host-binding class."""
    rendered: dict[Path, str] = {}
    for table_name, class_name in DOMAIN_HOST_BINDING_CLASSES:
        rel_path = OPTIMIZATION_BINDINGS_PACKAGE_REL / f"{class_name}.java"
        rendered[rel_path] = render_domain_host_binding_class(repo_root, table_name, class_name)
    return rendered


def _java_string_literal(value: str) -> str:
    """Escape a Python string as a Java double-quoted string literal."""
    escaped = value.replace("\\", "\\\\").replace('"', '\\"')
    return f'"{escaped}"'


def render_host_table_versions(repo_root: Path) -> str:
    """Render ``dev.turboism.internal.HostTableVersions`` from all schema v2 host tables."""
    paths = collect_table_paths(repo_root)
    host_symbols_path = repo_root / HOST_SYMBOLS_REL
    table_entries: list[str] = []
    value_entries: list[str] = []

    seen_table_names: set[str] = set()
    for path in paths:
        doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
        table_name = "host-symbols" if path == host_symbols_path else path.stem
        seen_table_names.add(table_name)
        supported_since = doc.get(class_pins.SUPPORTED_SINCE_KEY)
        if isinstance(supported_since, str):
            table_entries.append(
                f"            Map.entry({_java_string_literal(table_name)}, "
                f"ReviewedVersions.since({_java_string_literal(supported_since)}))"
            )
        values = doc.get(class_pins.VALUES_KEY)
        if isinstance(values, dict):
            defaults = values.get(class_pins.DEFAULT_KEY)
            if isinstance(defaults, dict):
                for key, value in sorted(defaults.items()):
                    if key.endswith(".supportedSince") and isinstance(value, str):
                        composite = f"{table_name}:{key}"
                        value_entries.append(
                            f"            Map.entry({_java_string_literal(composite)}, "
                            f"ReviewedVersions.since({_java_string_literal(value)}))"
                        )

    bindings_dir = repo_root / HOST_BINDINGS_REL
    if bindings_dir.is_dir():
        for path in sorted(bindings_dir.glob("*.json")):
            table_name = path.stem
            if table_name in seen_table_names:
                continue
            doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
            supported_since = doc.get(class_pins.SUPPORTED_SINCE_KEY)
            if isinstance(supported_since, str):
                seen_table_names.add(table_name)
                table_entries.append(
                    f"            Map.entry({_java_string_literal(table_name)}, "
                    f"ReviewedVersions.since({_java_string_literal(supported_since)}))"
                )

    lines: list[str] = [
        "package dev.turboism.internal;",
        "",
        "import java.util.Map;",
        "import java.util.Objects;",
        "import java.util.Set;",
        "",
        "/**",
        " * Generated build-time supported-version sets derived from host mapping JSON tables.",
        " *",
        " * <p>Lives in {@code dev.turboism.internal} so lower-layer selector contracts can read",
        " * declarative {@code supportedSince} metadata without introducing a package cycle with",
        " * {@code dev.turboism.mapping.verification}.</p>",
        " */",
        "public final class HostTableVersions {",
        "",
        "    private static final Map<String, Set<String>> TABLE_VERSIONS = Map.ofEntries(",
        ",\n".join(table_entries),
        "    );",
        "",
        "    private static final Map<String, Set<String>> VALUE_VERSIONS = Map.ofEntries(",
        ",\n".join(value_entries),
        "    );",
        "",
        "    /**",
        "     * Returns the reviewed Cubism versions supported by a host mapping table.",
        "     *",
        "     * @param name the host mapping table name",
        "     * @return an immutable set of supported Cubism version strings",
        "     * @throws IllegalStateException if the table does not declare {@code supportedSince}",
        "     */",
        "    public static Set<String> supportedVersions(final String name) {",
        '        Objects.requireNonNull(name, "name");',
        "        final Set<String> versions = TABLE_VERSIONS.get(name);",
        "        if (versions == null) {",
        '            throw new IllegalStateException("host mapping table \'" + name + "\' does not declare supportedSince");',
        "        }",
        "        return versions;",
        "    }",
        "",
        "    /**",
        "     * Returns the reviewed Cubism versions supported by a named feature gate in a host mapping table.",
        "     *",
        "     * @param name the host mapping table name",
        "     * @param sinceValueId the value id whose baseline value names the first supported version",
        "     * @return an immutable set of supported Cubism version strings",
        "     * @throws IllegalStateException if the table or value id is not declared",
        "     */",
        "    public static Set<String> supportedVersions(final String name, final String sinceValueId) {",
        '        Objects.requireNonNull(name, "name");',
        '        Objects.requireNonNull(sinceValueId, "sinceValueId");',
        '        final Set<String> versions = VALUE_VERSIONS.get(name + ":" + sinceValueId);',
        "        if (versions == null) {",
        "            throw new IllegalStateException(",
        '                    "host mapping table \'" + name + "\' does not declare supportedSince value \'" + sinceValueId + "\'");',
        "        }",
        "        return versions;",
        "    }",
        "",
        "    private HostTableVersions() {}",
        "}",
        "",
    ]
    return "\n".join(lines)


def _write_if_changed(target_file: Path, content: str) -> None:
    target_file.parent.mkdir(parents=True, exist_ok=True)
    if not target_file.exists() or target_file.read_text(encoding="utf-8") != content:
        target_file.write_text(content, encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repo_root", type=Path, help="Repository root directory")
    subparsers = parser.add_subparsers(dest="command", required=True)

    subparsers.add_parser(
        "validate", help="Validate all host mapping JSON tables against schema v2"
    )

    render_parser = subparsers.add_parser(
        "render",
        help="Validate all host mapping JSON tables and generate domain *Bindings.java classes and HostTableVersions.java",
    )
    render_parser.add_argument(
        "--out", type=Path, required=True, help="Generated Java source root directory"
    )

    args = parser.parse_args(argv)
    repo_root = args.repo_root.resolve()
    try:
        paths = validate_all_tables(repo_root)
        binding_paths = validate_host_binding_tables(repo_root)
        if args.command == "render":
            rendered_bindings = render_domain_host_binding_classes(repo_root)
            expected_opt_files = {args.out / rel for rel in rendered_bindings}
            opt_out_dir = args.out / OPTIMIZATION_BINDINGS_PACKAGE_REL
            if opt_out_dir.is_dir():
                for existing in opt_out_dir.glob("*.java"):
                    if existing not in expected_opt_files:
                        existing.unlink()
            for rel_path, content in rendered_bindings.items():
                _write_if_changed(args.out / rel_path, content)
            _write_if_changed(
                args.out / GENERATED_VERSIONS_CLASS_REL, render_host_table_versions(repo_root)
            )
        print(
            f"Validated {len(paths)} host mapping tables (schema v2) and "
            f"{len(binding_paths)} host binding tables (schema v1)."
        )
        return 0
    except HostTableSchemaError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
