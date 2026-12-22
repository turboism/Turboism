#!/usr/bin/env python3
"""Validate all host mapping JSON tables against schema v2 and generate typed Java bindings.

Validates every JSON table under
``runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/`` plus
``runtime/src/main/resources/dev/turboism/mapping/host-symbols.json`` against
``turboism.host-table/v2`` (``schemaVersion: 2``), and generates
``dev.turboism.adapter.cubism.optimization.OptimizationHostNames`` from
``optimization-host-names.json``.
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
OPTIMIZATION_HOST_NAMES_REL = TARGET_CLASSES_REL / "optimization-host-names.json"
GENERATED_CLASS_REL = Path("dev/turboism/adapter/cubism/optimization/OptimizationHostNames.java")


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
        raise HostTableSchemaError(f"host table schema v2 validation failed ({len(errors)} error(s)):\n  {detail}")
    return paths


def to_constant_name(key: str) -> str:
    """Convert a camelCase table value id to a SCREAMING_SNAKE_CASE Java constant."""
    step1 = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", key)
    step2 = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1_\2", step1)
    return step2.upper()


def is_valid_java_identifier(name: str) -> bool:
    """Return whether ``name`` is a simple ASCII Java identifier."""
    return bool(re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", name))


def render_optimization_host_names(repo_root: Path) -> str:
    """Render ``OptimizationHostNames.java`` from ``optimization-host-names.json``."""
    versions = reviewed_versions(repo_root)
    table_path = repo_root / OPTIMIZATION_HOST_NAMES_REL
    doc = read_json(table_path, object_pairs_hook=_reject_duplicate_keys)
    expanded_values = class_pins.expand_values(doc, versions)
    defaults = doc[class_pins.VALUES_KEY][class_pins.DEFAULT_KEY]

    # Identify keys that vary across reviewed versions.
    varying_keys: set[str] = set()
    for key in defaults:
        distinct = {expanded_values[ver].get(key) for ver in versions}
        if len(distinct) > 1:
            varying_keys.add(key)

    lines: list[str] = [
        "package dev.turboism.adapter.cubism.optimization;",
        "",
        "import java.util.ArrayList;",
        "import java.util.Collections;",
        "import java.util.LinkedHashSet;",
        "import java.util.List;",
        "import java.util.Set;",
        "",
        "/**",
        " * Generated typed host-name bindings for the Cubism optimization subtree.",
        " *",
        " * <p>Generated at build time from {@code target-classes/optimization-host-names.json} (schema v2).",
        " * Invariant keys bind once at class initialization; version-varying keys resolve through",
        " * {@link TargetClassTable#value(String, String, String)} against the cached immutable table.</p>",
        " */",
        "public final class OptimizationHostNames {",
        "",
        "    /** Resource base name of the optimization host-name table. */",
        '    private static final String TABLE = "optimization-host-names";',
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
                    f"{OPTIMIZATION_HOST_NAMES_REL}: varying key '{key}' is not a valid Java method identifier"
                )
            if key in seen_methods:
                raise HostTableSchemaError(f"duplicate generated method '{key}'")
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
                    f"{OPTIMIZATION_HOST_NAMES_REL}: constant '{const_name}' for key '{key}' is invalid"
                )
            if const_name in seen_constants:
                raise HostTableSchemaError(f"duplicate generated constant '{const_name}' for key '{key}'")
            seen_constants.add(const_name)
            lines.append(f'    public static final String {const_name} = TargetClassTable.baselineValue(TABLE, "{key}");')

    lines.extend([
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
        "    private OptimizationHostNames() {}",
        "}",
        "",
    ])
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repo_root", type=Path, help="Repository root directory")
    subparsers = parser.add_subparsers(dest="command", required=True)

    subparsers.add_parser("validate", help="Validate all host mapping JSON tables against schema v2")

    render_parser = subparsers.add_parser(
        "render", help="Validate all host mapping JSON tables and generate OptimizationHostNames.java"
    )
    render_parser.add_argument("--out", type=Path, required=True, help="Generated Java source root directory")

    args = parser.parse_args(argv)
    repo_root = args.repo_root.resolve()
    try:
        paths = validate_all_tables(repo_root)
        if args.command == "render":
            rendered = render_optimization_host_names(repo_root)
            target_file = args.out / GENERATED_CLASS_REL
            target_file.parent.mkdir(parents=True, exist_ok=True)
            if not target_file.exists() or target_file.read_text(encoding="utf-8") != rendered:
                target_file.write_text(rendered, encoding="utf-8")
        print(f"Validated {len(paths)} host mapping tables against schema v2.")
        return 0
    except HostTableSchemaError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
