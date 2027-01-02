"""Auto-backup verification manifest Java source renderer."""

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
    emit_validation_5303 as _emit_validation_5303,
)
from turboism_dev.record_manifest_renderer import (
    emit_validation_5303_methods as _emit_validation_5303_methods,
)
from turboism_dev.version_sets import version_tag


def render_autobackup_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render an auto-backup verification manifest Java class."""
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    javadoc = spec.get("javadoc") or "Runtime trust root for the Cubism auto-backup binding."
    version_records = _family_version_records(family, records, record_slug)

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)
    caps = sorted(first_rec["capabilityIds"])
    aliases = sorted(first_rec["aliases"])
    validation_spec = spec.get("validation5303")

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
    ]
    if validation_spec:
        _emit_validation_5303(validation_spec, lines)

    lines.append("    /** Adapter slice identifier for this verification contract. */")
    lines.append(
        f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};"
    )
    lines.append("    /** Capability identifiers governed by this verification contract. */")
    lines.append(f"    public static final Set<String> CAPABILITY_IDS = {_set_of_expr(caps)};")
    lines.append("")

    for version, filename, rec in version_records:
        vt = version_tag(version)
        vid = _record_field(rec, "verificationId", filename)
        cv = _record_field(rec, "cubismVersion", filename)
        pid = _record_field(rec, "profileId", filename)
        lines.extend(
            [
                f"    /** Reviewed verification identifier for Cubism {version}. */",
                f"    public static final String VERIFICATION_ID_{vt} = {_java_str(vid)};",
                f"    /** Reviewed Cubism version string for {version}. */",
                f"    public static final String CUBISM_VERSION_{vt} = {_java_str(cv)};",
                f"    /** Reviewed profile identifier for Cubism {version}. */",
                f"    public static final String PROFILE_ID_{vt} = {_java_str(pid)};",
                f"    /** Reviewed artifact byte size for Cubism {version}. */",
                f"    public static final long ARTIFACT_SIZE_{vt} = ReviewedHostArtifacts.CUBISM_{vt}.size();",
                f"    /** Reviewed artifact SHA-256 digest for Cubism {version}. */",
                f"    public static final String ARTIFACT_SHA256_{vt} = ReviewedHostArtifacts.CUBISM_{vt}.sha256();",
                "",
            ]
        )

    if validation_spec:
        _emit_validation_5303_methods(validation_spec, lines)

    lines.append("    /** Selector aliases required by this verification contract. */")
    lines.append(f"    public static final Set<String> REQUIRED_ALIASES = {_set_of_expr(aliases)};")
    lines.append("")
    lines.append(
        "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {"
    )
    for version, _filename, _rec in version_records:
        vt = version_tag(version)
        lines.append(f"        if (ReviewedHostArtifacts.CUBISM_{vt}.equals(artifact)) {{")
        lines.append(f"            return manifest{vt}();")
        lines.append("        }")
    lines.append(
        '        throw new IllegalArgumentException("host artifact is not a reviewed Cubism auto-backup artifact");'
    )
    lines.append("    }")
    lines.append("")

    for version, _filename, _rec in version_records:
        vt = version_tag(version)
        lines.extend(
            [
                f"    private static PinnedVerifiedResolverWorkflow.Manifest manifest{vt}() {{",
                "        return new PinnedVerifiedResolverWorkflow.Manifest(",
                f"                VERIFICATION_ID_{vt},",
                f"                CUBISM_VERSION_{vt},",
                f"                PROFILE_ID_{vt},",
                f"                ARTIFACT_SIZE_{vt},",
                f"                ARTIFACT_SHA256_{vt},",
                "                ADAPTER_SLICE_ID,",
                "                CAPABILITY_IDS,",
                "                REQUIRED_ALIASES);",
                "    }",
                "",
            ]
        )

    lines.extend([f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)
