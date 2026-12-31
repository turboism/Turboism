"""Shared helpers and validation utilities for template-free verification renderers."""

from __future__ import annotations

import re
from typing import Any

from turboism_dev.version_sets import version_tag

VERIFICATION_PACKAGE_DIR = "dev/turboism/mapping/verification"
SLICE_CATALOG_RELPATH = f"{VERIFICATION_PACKAGE_DIR}/selector/CubismSliceCatalog.java"
RECORD_FILE_RE = re.compile(r"^cubism-(\d+\.\d+\.\d+)-([a-z0-9-]+)\.json$")


class ManifestRenderError(Exception):
    """Raised when a declarative catalog or manifest spec fails validation."""


def version_tuple(version: str) -> tuple[int, ...]:
    """Parse a dotted Cubism version string into a sortable integer tuple."""
    return tuple(int(part) for part in version.split("."))


def escape_java(value: str) -> str:
    """Escape backslashes and double quotes for embedding in a Java string literal."""
    return value.replace("\\", "\\\\").replace('"', '\\"')


def java_str(value: str) -> str:
    """Format a Python string as a double-quoted Java string literal."""
    return f'"{escape_java(value)}"'


def set_of_expr(items: list[str], indent: str = "            ") -> str:
    """Render a Java ``Set.of(...)`` expression containing string literals."""
    if not items:
        return "Set.of()"
    if len(items) == 1:
        return f"Set.of({java_str(items[0])})"
    joined = f",\n{indent}".join(java_str(item) for item in items)
    return f"Set.of(\n{indent}{joined})"


def set_of_raw_expr(exprs: list[str], indent: str = "            ") -> str:
    """Render a Java ``Set.of(...)`` expression containing raw Java expressions."""
    if not exprs:
        return "Set.of()"
    if len(exprs) == 1:
        return f"Set.of({exprs[0]})"
    joined = f",\n{indent}".join(exprs)
    return f"Set.of(\n{indent}{joined})"


def require_str(obj: dict[str, Any], key: str, context: str) -> str:
    """Return a required non-empty string field or raise ``ManifestRenderError``."""
    val = obj.get(key)
    if not isinstance(val, str) or not val:
        raise ManifestRenderError(f"{context}: missing or non-string {key!r}")
    return val


def require_record(records: dict[str, dict[str, Any]], name: str, context: str) -> dict[str, Any]:
    """Return a required materialized verification record or raise ``ManifestRenderError``."""
    rec = records.get(name)
    if rec is None:
        raise ManifestRenderError(f"{context}: missing materialized verification record {name!r}")
    return rec


def record_field(rec: dict[str, Any], field: str, name: str) -> str:
    """Return a required non-empty string field from a record's JSON document."""
    val = rec["document"].get(field)
    if not isinstance(val, str) or not val:
        raise ManifestRenderError(f"{name}: record field {field!r} must be a non-empty string")
    return val


def family_version_records(
    family: dict[str, Any],
    records: dict[str, dict[str, Any]],
    record_slug: str,
) -> list[tuple[str, str, dict[str, Any]]]:
    """Return sorted ``[(version, filename, record), ...]`` for a family's slug."""
    context = family.get("path", family.get("family", "<family>"))
    by_version: dict[str, tuple[str, dict[str, Any]]] = {}
    for name in family.get("records", []):
        match = RECORD_FILE_RE.match(name)
        if not match:
            continue
        version, slug = match.group(1), match.group(2)
        if slug != record_slug:
            continue
        if version in by_version:
            raise ManifestRenderError(
                f"{context}: duplicate version {version!r} for slug {record_slug!r}"
            )
        rec = require_record(records, name, context)
        rec_version = record_field(rec, "cubismVersion", name)
        if rec_version != version:
            raise ManifestRenderError(
                f"{context}: record {name!r} cubismVersion {rec_version!r} != {version!r}"
            )
        by_version[version] = (name, rec)
    if not by_version:
        raise ManifestRenderError(
            f"{context}: no verification records found for slug {record_slug!r}"
        )
    return [
        (version, by_version[version][0], by_version[version][1])
        for version in sorted(by_version, key=version_tuple)
    ]


def emit_record_constants(
    version_records: list[tuple[str, str, dict[str, Any]]],
    lines: list[str],
    *,
    records_list_name: str | None = "RECORDS",
) -> None:
    """Emit ``CUBISM_VERSION_<V>``, ``RECORD_<V>``, and optional ``RECORDS`` constants."""
    for version, filename, rec in version_records:
        vt = version_tag(version)
        cv = record_field(rec, "cubismVersion", filename)
        lines.append(f"    /** Reviewed Cubism version string for {version}. */")
        lines.append(f"    public static final String CUBISM_VERSION_{vt} = {java_str(cv)};")
    lines.append("")
    for version, filename, rec in version_records:
        vt = version_tag(version)
        vid = record_field(rec, "verificationId", filename)
        pid = record_field(rec, "profileId", filename)
        lines.append(f"    /** Reviewed verification record for Cubism {version}. */")
        lines.append(
            f"    public static final ReviewedSliceRecord RECORD_{vt} = new ReviewedSliceRecord("
        )
        lines.append(f"            ReviewedHostArtifacts.CUBISM_{vt},")
        lines.append(f"            {java_str(vid)},")
        lines.append(f"            CUBISM_VERSION_{vt},")
        lines.append(f"            {java_str(pid)});")
    lines.append("")
    if records_list_name is not None:
        lines.append(
            f"    private static final List<ReviewedSliceRecord> {records_list_name} = List.of("
        )
        for idx, (version, _fn, _rec) in enumerate(version_records):
            suffix = ");" if idx == len(version_records) - 1 else ","
            lines.append(f"            RECORD_{version_tag(version)}{suffix}")
        lines.append("")


def manifest_relpath(manifest_spec: dict[str, Any]) -> str:
    """Return the relative Java path owned by a family's ``manifest`` spec."""
    class_name = require_str(manifest_spec, "className", "manifest")
    return f"{VERIFICATION_PACKAGE_DIR}/{class_name}.java"


def manifest_specs(family: dict[str, Any]) -> list[dict[str, Any]]:
    """Return all declarative manifest specs declared on ``family`` (``manifest`` or ``manifests``)."""
    context = family.get("path", family.get("family", "<family>"))
    single = family.get("manifest")
    multi = family.get("manifests")
    if single is not None and multi is not None:
        raise ManifestRenderError(f"{context}: declare either 'manifest' or 'manifests', not both")
    if single is not None:
        if not isinstance(single, dict):
            raise ManifestRenderError(f"{context}: 'manifest' must be a JSON object")
        return [single]
    if multi is not None:
        if not isinstance(multi, list) or not multi or not all(isinstance(m, dict) for m in multi):
            raise ManifestRenderError(
                f"{context}: 'manifests' must be a non-empty list of JSON objects"
            )
        return multi
    return []


def manifest_relpaths(family: dict[str, Any]) -> dict[str, dict[str, Any]]:
    """Map relative Java target path -> manifest spec for a family, rejecting duplicates."""
    context = family.get("path", family.get("family", "<family>"))
    result: dict[str, dict[str, Any]] = {}
    for spec in manifest_specs(family):
        rel = manifest_relpath(spec)
        if rel in result:
            raise ManifestRenderError(f"{context}: duplicate manifest target {rel}")
        result[rel] = spec
    return result
