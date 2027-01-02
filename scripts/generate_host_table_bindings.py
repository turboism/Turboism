#!/usr/bin/env python3
"""Validate all host mapping JSON tables against schema v2 and generate typed Java bindings.

Validates every JSON table under
``runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/`` plus
``runtime/src/main/resources/dev/turboism/mapping/host-symbols.json`` against
``turboism.host-table/v2`` (``schemaVersion: 2``), and generates per-domain
``dev.turboism.adapter.cubism.optimization.Optimization*HostNames`` classes from the
configured ``optimization-*-host-names.json`` tables plus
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
HOST_SYMBOLS_REL = Path("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json")
OPTIMIZATION_BINDINGS_PACKAGE = "dev.turboism.adapter.cubism.optimization"
OPTIMIZATION_BINDINGS_PACKAGE_REL = Path("dev/turboism/adapter/cubism/optimization")
OPTIMIZATION_HOST_TABLE_BINDINGS: tuple[tuple[str, str], ...] = (
    ("optimization-animation-host-names", "OptimizationAnimationHostNames"),
    ("optimization-atlas-host-names", "OptimizationAtlasHostNames"),
    ("optimization-common-host-names", "OptimizationCommonHostNames"),
    ("optimization-deform-host-names", "OptimizationDeformHostNames"),
    ("optimization-mesh-host-names", "OptimizationMeshHostNames"),
    ("optimization-model-host-names", "OptimizationModelHostNames"),
    ("optimization-persistence-host-names", "OptimizationPersistenceHostNames"),
    ("optimization-render-host-names", "OptimizationRenderHostNames"),
)
GENERATED_VERSIONS_CLASS_REL = Path("dev/turboism/internal/HostTableVersions.java")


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
    """Return all host mapping JSON table paths (target-classes, host-symbols, base-tables, shards) in deterministic order."""
    target_dir = repo_root / TARGET_CLASSES_REL
    if not target_dir.is_dir():
        raise HostTableSchemaError(f"missing target-classes directory: {target_dir}")
    paths = sorted(target_dir.glob("*.json"))
    host_symbols = repo_root / HOST_SYMBOLS_REL
    if not host_symbols.is_file():
        raise HostTableSchemaError(f"missing host-symbols table: {host_symbols}")
    paths.append(host_symbols)
    mapping_root = repo_root / class_pins.MAPPING_DIR_REL
    for subdir_name in ("base-tables", "host-symbols"):
        subdir = mapping_root / subdir_name
        if subdir.is_dir():
            paths.extend(sorted(subdir.glob("*.json")))
    return paths


def validate_all_tables(repo_root: Path) -> list[Path]:
    """Validate every host mapping table against schema v2/v3; raise on any error."""
    versions = reviewed_versions(repo_root)
    paths = collect_table_paths(repo_root)
    mapping_root = repo_root / class_pins.MAPPING_DIR_REL
    errors: list[str] = []
    for path in paths:
        rel = path.relative_to(repo_root).as_posix()
        try:
            doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
            class_pins.expand(doc, versions, require_v2=True, mapping_root=mapping_root)
        except (OSError, ValueError, json.JSONDecodeError, class_pins.ClassPinError) as exc:
            errors.append(f"{rel}: {exc}")
    if errors:
        detail = "\n  ".join(errors)
        raise HostTableSchemaError(
            f"host table schema v2/v3 validation failed ({len(errors)} error(s)):\n  {detail}"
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


def render_host_name_binding(repo_root: Path, table_name: str, class_name: str) -> str:
    """Render a strongly-typed ``<class_name>.java`` from ``target-classes/<table_name>.json``."""
    versions = reviewed_versions(repo_root)
    table_rel = TARGET_CLASSES_REL / f"{table_name}.json"
    table_path = repo_root / table_rel
    if not table_path.is_file():
        raise HostTableSchemaError(f"missing configured host-name table: {table_rel}")
    mapping_root = repo_root / class_pins.MAPPING_DIR_REL
    doc = read_json(table_path, object_pairs_hook=_reject_duplicate_keys)
    expanded_values = class_pins.expand_values(doc, versions, mapping_root=mapping_root)
    defaults: dict[str, object] = {}
    if isinstance(doc.get(class_pins.VALUES_KEY), dict) and isinstance(
        doc[class_pins.VALUES_KEY].get(class_pins.DEFAULT_KEY), dict
    ):
        defaults.update(doc[class_pins.VALUES_KEY][class_pins.DEFAULT_KEY])
    elif expanded_values:
        defaults.update(expanded_values[versions[-1]])

    # Identify keys that vary across reviewed versions.
    varying_keys: set[str] = set()
    for key in defaults:
        distinct = {expanded_values[ver].get(key) for ver in versions}
        if len(distinct) > 1:
            varying_keys.add(key)

    lines: list[str] = [
        f"package {OPTIMIZATION_BINDINGS_PACKAGE};",
        "",
        "import dev.turboism.adapter.cubism.weaving.TargetClassTable;",
        "import java.util.ArrayList;",
        "import java.util.Collections;",
        "import java.util.LinkedHashSet;",
        "import java.util.List;",
        "import java.util.Set;",
        "",
        "/**",
        f" * Generated typed host-name bindings from {{@code target-classes/{table_name}.json}}.",
        " *",
        f" * <p>Generated at build time from {{@code target-classes/{table_name}.json}} (schema v2).",
        " * Invariant keys bind once at class initialization; version-varying keys resolve through",
        " * {@link TargetClassTable#value(String, String, String)} against the cached immutable table.</p>",
        " */",
        f"public final class {class_name} {{",
        "",
        f"    /** Resource base name of the {{@code {table_name}}} host-name table. */",
        f'    private static final String TABLE = "{table_name}";',
        "",
    ]

    seen_constants: set[str] = set()
    seen_methods: set[str] = set()
    for key in defaults:
        if "." in key:
            # Metadata keys such as feature supportedSince gates are read via TargetClassTable.supportedVersions.
            continue
        if key in varying_keys:
            if not is_valid_java_identifier(key):
                raise HostTableSchemaError(
                    f"{table_rel}: varying key '{key}' is not a valid Java method identifier"
                )
            if key in seen_methods:
                raise HostTableSchemaError(f"duplicate generated method '{key}' in {class_name}")
            seen_methods.add(key)
            lines.append(f"    public static String {key}(final String version) {{")
            lines.append(f'        return TargetClassTable.value(TABLE, version, "{key}");')
            lines.append("    }")
            lines.append("")
            lines.append(f"    public static String {key}Default() {{")
            lines.append(f'        return distinctValues("{key}").iterator().next();')
            lines.append("    }")
            lines.append("")
            lines.append(f"    public static Set<String> {key}Values() {{")
            lines.append(f'        return distinctValues("{key}");')
            lines.append("    }")
            lines.append("")
        else:
            const_name = to_constant_name(key)
            if not is_valid_java_identifier(const_name):
                raise HostTableSchemaError(
                    f"{table_rel}: constant '{const_name}' for key '{key}' is invalid"
                )
            if const_name in seen_constants:
                raise HostTableSchemaError(
                    f"duplicate generated constant '{const_name}' for key '{key}' in {class_name}"
                )
            seen_constants.add(const_name)
            lines.append(
                f'    public static final String {const_name} = TargetClassTable.baselineValue(TABLE, "{key}");'
            )

    lines.extend(
        [
            "",
            "    private static Set<String> distinctValues(final String id) {",
            "        final List<String> versions = new ArrayList<>(TargetClassTable.load(TABLE).keySet());",
            "        Collections.reverse(versions);",
            "        final Set<String> ordered = new LinkedHashSet<>();",
            "        for (final String version : versions) {",
            "            final String value = TargetClassTable.values(TABLE, version).get(id);",
            "            if (value != null) {",
            "                ordered.add(value);",
            "            }",
            "        }",
            "        return Collections.unmodifiableSet(ordered);",
            "    }",
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_optimization_host_name_bindings(repo_root: Path) -> dict[Path, str]:
    """Render every configured domain optimization host-name binding class."""
    rendered: dict[Path, str] = {}
    for table_name, class_name in OPTIMIZATION_HOST_TABLE_BINDINGS:
        rel_path = OPTIMIZATION_BINDINGS_PACKAGE_REL / f"{class_name}.java"
        rendered[rel_path] = render_host_name_binding(repo_root, table_name, class_name)
    return rendered


def _java_string_literal(value: str) -> str:
    """Escape a Python string as a Java double-quoted string literal."""
    escaped = value.replace("\\", "\\\\").replace('"', '\\"')
    return f'"{escaped}"'


def _collect_merged_value_defaults(
    doc: dict[str, object], mapping_root: Path, visiting: set[str] | None = None
) -> dict[str, str]:
    """Collect baseline ``values.default`` entries after expanding any v3 ``includes``."""
    seen = set() if visiting is None else set(visiting)
    merged: dict[str, str] = {}
    includes = doc.get(class_pins.INCLUDES_KEY)
    if isinstance(includes, list):
        for rel_inc in includes:
            if not isinstance(rel_inc, str) or rel_inc in seen:
                continue
            inc_path = mapping_root / rel_inc
            if not inc_path.is_file():
                continue
            inc_doc = read_json(inc_path, object_pairs_hook=_reject_duplicate_keys)
            if isinstance(inc_doc, dict):
                merged.update(
                    _collect_merged_value_defaults(inc_doc, mapping_root, seen | {rel_inc})
                )
    values = doc.get(class_pins.VALUES_KEY)
    if isinstance(values, dict):
        defaults = values.get(class_pins.DEFAULT_KEY)
        if isinstance(defaults, dict):
            for key, value in defaults.items():
                if isinstance(key, str) and isinstance(value, str):
                    merged[key] = value
    return merged


def render_host_table_versions(repo_root: Path) -> str:
    """Render ``dev.turboism.internal.HostTableVersions`` from all schema v2/v3 host tables."""
    target_dir = repo_root / TARGET_CLASSES_REL
    host_symbols_path = repo_root / HOST_SYMBOLS_REL
    mapping_root = repo_root / class_pins.MAPPING_DIR_REL
    paths = sorted(target_dir.glob("*.json"))
    paths.append(host_symbols_path)
    table_entries: list[str] = []
    value_entries: list[str] = []

    for path in paths:
        doc = read_json(path, object_pairs_hook=_reject_duplicate_keys)
        table_name = "host-symbols" if path == host_symbols_path else path.stem
        supported_since = doc.get(class_pins.SUPPORTED_SINCE_KEY)
        if isinstance(supported_since, str):
            table_entries.append(
                f"            Map.entry({_java_string_literal(table_name)}, "
                f"ReviewedVersions.since({_java_string_literal(supported_since)}))"
            )
        defaults = _collect_merged_value_defaults(doc, mapping_root)
        for key, value in sorted(defaults.items()):
            if key.endswith(".supportedSince"):
                composite = f"{table_name}:{key}"
                value_entries.append(
                    f"            Map.entry({_java_string_literal(composite)}, "
                    f"ReviewedVersions.since({_java_string_literal(value)}))"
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
    """CLI entry point for generate_host_table_bindings.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repo_root", type=Path, help="Repository root directory")
    subparsers = parser.add_subparsers(dest="command", required=True)

    subparsers.add_parser(
        "validate", help="Validate all host mapping JSON tables against schema v2"
    )

    render_parser = subparsers.add_parser(
        "render",
        help="Validate all host mapping JSON tables and generate domain Optimization*HostNames.java classes and HostTableVersions.java",
    )
    render_parser.add_argument(
        "--out", type=Path, required=True, help="Generated Java source root directory"
    )

    args = parser.parse_args(argv)
    repo_root = args.repo_root.resolve()
    try:
        paths = validate_all_tables(repo_root)
        if args.command == "render":
            rendered_bindings = render_optimization_host_name_bindings(repo_root)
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
        print(f"Validated {len(paths)} host mapping tables against schema v2.")
        return 0
    except HostTableSchemaError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
