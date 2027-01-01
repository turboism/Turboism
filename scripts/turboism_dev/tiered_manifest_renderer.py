"""Template-free renderer for version-tiered ``ReviewedSliceRecord`` verification manifests.

Covers manifests that partition reviewed Cubism versions into ordered tiers,
each binding an adapter slice ID, capability set, and required alias set
derived directly from the materialized verification records.
"""

from __future__ import annotations

from typing import Any

from turboism_dev.manifest_render_support import (
    ManifestRenderError,
    emit_record_constants,
    family_version_records,
    java_str,
    record_field,
    require_str,
    set_of_expr,
    set_of_raw_expr,
    version_tuple,
)
from turboism_dev.version_sets import version_tag


def _require_version_record(
    by_version: dict[str, tuple[str, dict[str, Any]]],
    version: str,
    context: str,
) -> tuple[str, dict[str, Any]]:
    """Return ``(filename, record)`` for ``version`` or fail closed."""
    entry = by_version.get(version)
    if entry is None:
        raise ManifestRenderError(f"{context}: version {version!r} not in family records")
    return entry


def _emit_capability_declarations(
    spec: dict[str, Any],
    by_version: dict[str, tuple[str, dict[str, Any]]],
    first_rec: dict[str, Any],
    class_name: str,
    lines: list[str],
) -> None:
    """Emit optional named capability constants and capability set constants."""
    cap_constants = spec.get("capabilityConstants") or []
    value_to_const: dict[str, str] = {}
    for entry in cap_constants:
        cname = require_str(entry, "name", f"{class_name}.capabilityConstants")
        cval = require_str(entry, "value", f"{class_name}.capabilityConstants")
        doc = entry.get("javadoc") or f"Capability identifier {{@code {cval}}}."
        lines.append(f"    /** {doc} */")
        lines.append(f"    public static final String {cname} = {java_str(cval)};")
        value_to_const[cval] = cname
    if cap_constants:
        lines.append("")

    cap_sets = spec.get("capabilitySets")
    if cap_sets:
        for entry in cap_sets:
            sname = require_str(entry, "name", f"{class_name}.capabilitySets")
            from_v = require_str(entry, "fromVersion", f"{class_name}.capabilitySets")
            _fn, rec = _require_version_record(by_version, from_v, f"{class_name}.{sname}")
            caps = sorted(rec["capabilityIds"])
            doc = entry.get("javadoc") or f"Capability identifiers for {sname}."
            lines.append(f"    /** {doc} */")
            exprs = [value_to_const[c] if c in value_to_const else java_str(c) for c in caps]
            lines.append(f"    public static final Set<String> {sname} = {set_of_raw_expr(exprs)};")
    else:
        caps = sorted(first_rec["capabilityIds"])
        exprs = [value_to_const[c] if c in value_to_const else java_str(c) for c in caps]
        lines.append("    /** Capability identifiers governed by this verification contract. */")
        lines.append(
            f"    public static final Set<String> CAPABILITY_IDS = {set_of_raw_expr(exprs)};"
        )
    lines.append("")


def render_tiered_record_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render a version-tiered ``ReviewedSliceRecord`` verification manifest."""
    class_name = require_str(spec, "className", "manifest")
    record_slug = require_str(spec, "recordSlug", "manifest")
    label = require_str(spec, "label", "manifest")
    javadoc = spec.get("javadoc") or f"Runtime trust root for the Cubism {label} binding."
    version_records = family_version_records(family, records, record_slug)
    by_version = {v: (fn, rec) for v, fn, rec in version_records}
    _first_v, _first_fn, first_rec = version_records[0]

    slice_id_consts = spec.get("sliceIdConstants")
    if not isinstance(slice_id_consts, list) or not slice_id_consts:
        raise ManifestRenderError(f"{class_name}: tiered-record requires 'sliceIdConstants'")
    alias_sets = spec.get("aliasSets")
    if not isinstance(alias_sets, list) or not alias_sets:
        raise ManifestRenderError(f"{class_name}: tiered-record requires 'aliasSets'")
    tiers = spec.get("tiers")
    if not isinstance(tiers, list) or not tiers:
        raise ManifestRenderError(f"{class_name}: tiered-record requires 'tiers'")

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import java.util.List;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
    ]

    for entry in slice_id_consts:
        sname = require_str(entry, "name", f"{class_name}.sliceIdConstants")
        from_v = require_str(entry, "fromVersion", f"{class_name}.sliceIdConstants")
        fn, rec = _require_version_record(by_version, from_v, f"{class_name}.{sname}")
        sid = record_field(rec, "adapterSliceId", fn)
        doc = entry.get("javadoc") or f"Adapter slice identifier for {sname}."
        lines.append(f"    /** {doc} */")
        lines.append(f"    public static final String {sname} = {java_str(sid)};")
    lines.append("")

    _emit_capability_declarations(spec, by_version, first_rec, class_name, lines)

    emit_record_constants(version_records, lines, records_list_name=None)

    all_vis = spec.get("allRecordsVisibility", "private")
    if all_vis == "public":
        lines.append("    /** Every reviewed slice record admitted by this manifest. */")
        lines.append("    public static final List<ReviewedSliceRecord> ALL_RECORDS = List.of(")
    else:
        lines.append("    private static final List<ReviewedSliceRecord> ALL_RECORDS = List.of(")
    for idx, (version, _fn, _rec) in enumerate(version_records):
        suffix = ");" if idx == len(version_records) - 1 else ","
        lines.append(f"            RECORD_{version_tag(version)}{suffix}")
    lines.append("")

    for entry in alias_sets:
        aname = require_str(entry, "name", f"{class_name}.aliasSets")
        from_v = require_str(entry, "fromVersion", f"{class_name}.aliasSets")
        _fn, rec = _require_version_record(by_version, from_v, f"{class_name}.{aname}")
        aliases = sorted(rec["aliases"])
        doc = entry.get("javadoc") or f"Required selector aliases for {aname}."
        lines.append(f"    /** {doc} */")
        lines.append(f"    public static final Set<String> {aname} = {set_of_expr(aliases)};")
        lines.append("")

    lines.append(
        "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {"
    )
    lines.append(
        f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, {java_str(label)});"
    )
    lines.append("        final String version = record.cubismVersion();")
    for idx, tier in enumerate(tiers):
        slice_const = require_str(tier, "sliceId", f"{class_name}.tiers[{idx}]")
        cap_const = tier.get("capabilities", "CAPABILITY_IDS")
        alias_const = require_str(tier, "aliases", f"{class_name}.tiers[{idx}]")
        max_ver = tier.get("maxVersion")
        if max_ver is not None:
            if not isinstance(max_ver, str) or not max_ver:
                raise ManifestRenderError(
                    f"{class_name}.tiers[{idx}]: maxVersion must be a non-empty string"
                )
            # Validate version syntax
            version_tuple(max_ver)
            lines.append(f"        if (version.compareTo({java_str(max_ver)}) <= 0) {{")
            lines.append(
                f"            return record.toManifest({slice_const}, {cap_const}, {alias_const});"
            )
            lines.append("        }")
        else:
            lines.append(
                f"        return record.toManifest({slice_const}, {cap_const}, {alias_const});"
            )
    if tiers[-1].get("maxVersion") is not None:
        raise ManifestRenderError(
            f"{class_name}: final tier must omit 'maxVersion' so newer versions route cleanly"
        )
    lines.extend(["    }", "", f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)
