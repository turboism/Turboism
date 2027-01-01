"""Protected-export verification manifest Java source renderer."""

from __future__ import annotations

from typing import Any

from turboism_dev.manifest_render_support import (
    ManifestRenderError,
)
from turboism_dev.manifest_render_support import (
    emit_record_constants as _emit_record_constants,
)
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
from turboism_dev.version_sets import version_tag


def render_protected_export_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render a protected-export verification manifest Java class."""
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    javadoc = spec.get("javadoc") or "Runtime trust root for the Cubism protected-export binding."
    version_records = _family_version_records(family, records, record_slug)

    by_ver = {v: rec for v, _f, rec in version_records}
    full_ver = _require_str(spec, "fullAliasesVersion", "manifest")
    v52_ver = _require_str(spec, "cubism52AliasesVersion", "manifest")
    v50_ver = _require_str(spec, "cubism50AliasesVersion", "manifest")
    for required_v in (full_ver, v52_ver, v50_ver):
        if required_v not in by_ver:
            raise ManifestRenderError(
                f"{class_name}: alias-tier version {required_v!r} not in family records"
            )

    full_aliases = by_ver[full_ver]["aliases"]
    v52_aliases = by_ver[v52_ver]["aliases"]
    v50_aliases = by_ver[v50_ver]["aliases"]
    only_53 = sorted(full_aliases - v52_aliases)
    omitted_50 = sorted(v52_aliases - v50_aliases)

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)
    caps = sorted(first_rec["capabilityIds"])

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import java.util.List;",
        "import java.util.Objects;",
        "import java.util.Optional;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
        "    /** Adapter slice identifier for this verification contract. */",
        f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};",
        "    /** Capability identifiers governed by this verification contract. */",
        f"    public static final Set<String> CAPABILITY_IDS = {_set_of_expr(caps)};",
        "",
    ]

    _emit_record_constants(version_records, lines)

    lines.extend(
        [
            f"    private static final Set<String> CUBISM_5_3_ONLY_ALIASES = {_set_of_expr(only_53)};",
            "",
            "    /** Full selector aliases required by this verification contract (Cubism 5.3+). */",
            f"    public static final Set<String> REQUIRED_ALIASES = {_set_of_expr(sorted(full_aliases))};",
            "",
            f"    private static final Set<String> CUBISM_5_0_OMITTED_ALIASES = {_set_of_expr(omitted_50)};",
            "",
            "    /**",
            "     * Exact selector roster carried by the reviewed 5.0.x records.",
            "     *",
            "     * @return the reviewed 5.0.x selector alias roster",
            "     */",
            "    public static Set<String> cubism50Aliases() {",
            "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(cubism52Aliases());",
            "        aliases.removeAll(CUBISM_5_0_OMITTED_ALIASES);",
            "        return Set.copyOf(aliases);",
            "    }",
            "",
            "    /**",
            "     * Exact selector roster carried by the reviewed 5.1.x-5.2.x records.",
            "     *",
            "     * @return unmodifiable set of selector aliases verified for Cubism 5.2.03",
            "     */",
            "    public static Set<String> cubism52Aliases() {",
            "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);",
            "        aliases.removeAll(CUBISM_5_3_ONLY_ALIASES);",
            "        return Set.copyOf(aliases);",
            "    }",
            "",
            "    /**",
            "     * Returns the exact required alias roster for a reviewed Cubism Editor version.",
            "     *",
            "     * @param cubismVersion exact Cubism Editor version string",
            "     * @return required alias set for {@code cubismVersion}, or empty when unreviewed",
            "     */",
            "    public static Optional<Set<String>> aliasesForVersion(final String cubismVersion) {",
            '        Objects.requireNonNull(cubismVersion, "cubismVersion");',
            "        return ReviewedHostArtifacts.artifactOf(cubismVersion)",
            "                .map(artifact -> forArtifact(artifact).requiredAliases());",
            "    }",
            "",
            "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
            '        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "protected-export");',
        ]
    )

    for version, _filename, rec in version_records:
        vt = version_tag(version)
        rec_aliases = rec["aliases"]
        if rec_aliases == v50_aliases:
            alias_expr = "cubism50Aliases()"
        elif rec_aliases == v52_aliases:
            alias_expr = "cubism52Aliases()"
        elif rec_aliases == full_aliases:
            alias_expr = "REQUIRED_ALIASES"
        else:
            raise ManifestRenderError(
                f"{class_name}: version {version!r} alias set does not match any declared tier"
            )
        lines.append(f"        if (RECORD_{vt}.equals(record)) {{")
        lines.append(
            f"            return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, {alias_expr});"
        )
        lines.append("        }")
    lines.extend(
        [
            "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);",
            "    }",
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )
    return "\n".join(lines)
