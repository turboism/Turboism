"""Arm-style verification manifest Java source renderer."""

from __future__ import annotations

from typing import Any

from turboism_dev.manifest_render_support import (
    family_version_records as _family_version_records,
)
from turboism_dev.manifest_render_support import (
    java_str as _java_str,
)
from turboism_dev.manifest_render_support import (
    record_field as _record_field,
)
from turboism_dev.manifest_render_support import (
    require_str as _require_str,
)
from turboism_dev.manifest_render_support import (
    set_of_expr as _set_of_expr,
)
from turboism_dev.record_manifest_renderer import (
    emit_extra_alias_sets as _emit_extra_alias_sets,
)
from turboism_dev.record_manifest_renderer import (
    emit_version_alias_rules_body as _emit_version_alias_rules_body,
)
from turboism_dev.version_sets import version_tag


def render_arm_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render an arm-style verification manifest Java class."""
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    label = _require_str(spec, "label", "manifest")
    with_slice = bool(spec.get("withSlice", False))
    javadoc = spec.get("javadoc") or f"Exact-version trust roots for Cubism {label}."
    version_records = _family_version_records(family, records, record_slug)

    _first_v, first_file, first_rec = version_records[0]
    caps = sorted(first_rec["capabilityIds"])
    aliases = (
        list(spec["requiredAliases"]) if "requiredAliases" in spec else sorted(first_rec["aliases"])
    )
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)
    emit_slice_const = spec.get("emitAdapterSliceId", not with_slice)

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
    ]
    if emit_slice_const:
        lines.append("    /** Adapter slice identifier for this verification contract. */")
        lines.append(
            f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};"
        )
    if spec.get("singleCapabilityConstant"):
        cap_id = spec["singleCapabilityConstant"]
        lines.append("    /** Capability identifier governed by this verification contract. */")
        lines.append(f"    public static final String CAPABILITY_ID = {_java_str(cap_id)};")
    else:
        lines.append("    /** Capability identifiers governed by this verification contract. */")
        lines.append(f"    public static final Set<String> CAPABILITY_IDS = {_set_of_expr(caps)};")

    lines.append("    /** Selector aliases required by this verification contract. */")
    lines.append(f"    public static final Set<String> REQUIRED_ALIASES = {_set_of_expr(aliases)};")
    lines.append("")
    _emit_extra_alias_sets(class_name, spec, version_records, first_rec, lines)
    lines.append(
        "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {"
    )
    for version, filename, rec in version_records:
        vt = version_tag(version)
        vid = _record_field(rec, "verificationId", filename)
        pid = _record_field(rec, "profileId", filename)
        lines.append(f"        if (ReviewedHostArtifacts.CUBISM_{vt}.equals(artifact)) {{")
        lines.append("            return manifest(")
        lines.append(f"                    {_java_str(vid)},")
        lines.append(f"                    ReviewedHostArtifacts.CUBISM_{vt}_VERSION,")
        lines.append(f"                    {_java_str(pid)},")
        lines.append(f"                    ReviewedHostArtifacts.CUBISM_{vt}.size(),")
        if with_slice:
            sid = _record_field(rec, "adapterSliceId", filename)
            lines.append("                    artifact.sha256(),")
            lines.append(f"                    {_java_str(sid)});")
        else:
            lines.append(f"                    ReviewedHostArtifacts.CUBISM_{vt}.sha256());")
        lines.append("        }")
    lines.append(
        f'        throw new IllegalArgumentException("host artifact is not a reviewed Cubism {label} artifact");'
    )
    lines.append("    }")
    lines.append("")
    always_add = spec.get("alwaysAddAliasSets") or []
    arm_alias_rules = spec.get("aliasRules") or []
    if with_slice:
        cap_arg = (
            "Set.of(CAPABILITY_ID)" if spec.get("singleCapabilityConstant") else "CAPABILITY_IDS"
        )
        lines.extend(
            [
                "    private static PinnedVerifiedResolverWorkflow.Manifest manifest(",
                "            final String verificationId,",
                "            final String version,",
                "            final String profile,",
                "            final long size,",
                "            final String artifactSha256,",
                "            final String sliceId) {",
            ]
        )
        if always_add or arm_alias_rules:
            lines.append(
                "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);"
            )
            for s in always_add:
                lines.append(f"        aliases.addAll({s});")
            _emit_version_alias_rules_body(arm_alias_rules, "version", lines, class_name=class_name)
            alias_arg = "Set.copyOf(aliases)"
        else:
            alias_arg = "REQUIRED_ALIASES"
        lines.extend(
            [
                "        return new PinnedVerifiedResolverWorkflow.Manifest(",
                "                verificationId,",
                "                version,",
                "                profile,",
                "                size,",
                "                artifactSha256,",
                "                sliceId,",
                f"                {cap_arg},",
                f"                {alias_arg});",
                "    }",
            ]
        )
    else:
        lines.extend(
            [
                "    private static PinnedVerifiedResolverWorkflow.Manifest manifest(",
                "            final String verificationId,",
                "            final String cubismVersion,",
                "            final String profileId,",
                "            final long artifactSize,",
                "            final String artifactSha256) {",
                "        return new PinnedVerifiedResolverWorkflow.Manifest(",
                "                verificationId,",
                "                cubismVersion,",
                "                profileId,",
                "                artifactSize,",
                "                artifactSha256,",
                "                ADAPTER_SLICE_ID,",
                "                CAPABILITY_IDS,",
                "                REQUIRED_ALIASES);",
                "    }",
            ]
        )
    lines.extend(["", f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)
