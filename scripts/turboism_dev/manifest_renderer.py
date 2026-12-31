"""Template-free Java source renderers for CubismSliceCatalog and verification manifests.

Replaces the 13 version-matrix-rewritten Java templates with data-driven code
generation backed by declarative JSON descriptors and materialized verification
records under ``build/generated/verification/``.
"""

from __future__ import annotations

from typing import Any

from turboism_dev.editor_model_manifest_renderer import (
    render_editor_model_manifest as _render_editor_model_manifest,
)
from turboism_dev.manifest_render_support import (
    RECORD_FILE_RE,
    SLICE_CATALOG_RELPATH,
    VERIFICATION_PACKAGE_DIR,
    ManifestRenderError,
    manifest_relpath,
    manifest_relpaths,
    manifest_specs,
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
from turboism_dev.record_manifest_renderer import (
    emit_extra_alias_sets as _emit_extra_alias_sets,
)
from turboism_dev.record_manifest_renderer import (
    emit_validation_5303 as _emit_validation_5303,
)
from turboism_dev.record_manifest_renderer import (
    emit_validation_5303_methods as _emit_validation_5303_methods,
)
from turboism_dev.record_manifest_renderer import (
    emit_version_alias_rules_body as _emit_version_alias_rules_body,
)
from turboism_dev.record_manifest_renderer import (
    render_record_manifest as _render_record_manifest,
)
from turboism_dev.slice_catalog_renderer import (
    SLICE_CATALOG_FORMAT,
    VALID_HOOK_CONTRACT_KINDS,
    render_slice_catalog,
)
from turboism_dev.special_manifest_renderer import (
    render_context_menu_manifest as _render_context_menu_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_core_public_api_manifest as _render_core_public_api_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_dual_resolver_manifest as _render_dual_resolver_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_runtime_scope_manifest as _render_runtime_scope_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_texture_atlas_validation_lane_manifest as _render_texture_atlas_validation_lane_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_validation_lane_manifest as _render_validation_lane_manifest,
)
from turboism_dev.tiered_manifest_renderer import (
    render_tiered_record_manifest as _render_tiered_record_manifest,
)
from turboism_dev.version_sets import version_tag

__all__ = [
    "ManifestRenderError",
    "RECORD_FILE_RE",
    "SLICE_CATALOG_FORMAT",
    "SLICE_CATALOG_RELPATH",
    "VALID_HOOK_CONTRACT_KINDS",
    "VERIFICATION_PACKAGE_DIR",
    "manifest_relpath",
    "manifest_relpaths",
    "manifest_specs",
    "render_manifest",
    "render_slice_catalog",
]


def _render_arm_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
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


def _render_autobackup_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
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


def _render_bounding_box_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    label = spec.get("label") or "overlay buttons"
    javadoc = spec.get("javadoc") or f"Runtime trust root for Cubism {label}."
    include_slice_method = bool(spec.get("includeAdapterSliceIdMethod", True))
    version_records = _family_version_records(family, records, record_slug)

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)
    cap_id = _require_str(spec, "capabilityId", "manifest")
    aliases = sorted(first_rec["aliases"])

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.nio.file.Path;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        f"    private {class_name}() {{}}",
        "",
        "    /** Adapter slice identifier for this verification contract. */",
        f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};",
        "    /** Capability identifier governed by this verification contract. */",
        f"    public static final String CAPABILITY_ID = {_java_str(cap_id)};",
        "    /** Capability identifiers governed by this verification contract. */",
        "    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);",
        "    /** Selector aliases required by this verification contract. */",
        f"    public static final Set<String> REQUIRED_ALIASES = {_set_of_expr(aliases)};",
        "",
        "    /**",
        "     * Returns the reviewed admission evidence for an artifact.",
        "     *",
        "     * @param artifact the observed host artifact identity",
        "     * @return evidence carrying the reviewed version and artifact binding",
        f"     * @throws IllegalArgumentException when the artifact is not reviewed for {label}",
        "     */",
        "    public static AdmissionEvidence admissionForArtifact(final HostArtifactDigest artifact) {",
    ]
    for version, _filename, _rec in version_records:
        vt = version_tag(version)
        lines.append(f"        if (ReviewedHostArtifacts.CUBISM_{vt}.equals(artifact)) {{")
        lines.append("            return new AdmissionEvidence(")
        lines.append(
            f"                    ReviewedHostArtifacts.CUBISM_{vt}_VERSION, artifact.size(), artifact.sha256());"
        )
        lines.append("        }")
    lines.extend(
        [
            f'        throw new IllegalArgumentException("Unsupported Cubism artifact for {label}");',
            "    }",
            "",
            "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
            "        final AdmissionEvidence admission = admissionForArtifact(artifact);",
            "        final String cubismVersion = admission.cubismVersion();",
            "        final String verificationId =",
            "                switch (cubismVersion) {",
        ]
    )
    for _version, filename, rec in version_records:
        cv = _record_field(rec, "cubismVersion", filename)
        vid = _record_field(rec, "verificationId", filename)
        lines.append(f"                    case {_java_str(cv)} ->")
        lines.append(f"                        {_java_str(vid)};")
    lines.extend(
        [
            "                    default ->",
            "                        throw new IllegalArgumentException(",
            f'                                "Unsupported Cubism version for {label}: " + cubismVersion);',
            "                };",
            "        return new PinnedVerifiedResolverWorkflow.Manifest(",
            "                verificationId,",
            "                cubismVersion,",
            '                "cubism-" + cubismVersion,',
            "                admission.artifactSize(),",
            "                admission.artifactSha256(),",
            "                ADAPTER_SLICE_ID,",
            "                CAPABILITY_IDS,",
            "                REQUIRED_ALIASES);",
            "    }",
            "",
            "    /**",
            "     * Resolves the verified record path for an admitted artifact.",
            "     *",
            "     * @param artifact digest of the host jar, which selects the profile",
            "     * @param directory directory the reviewed records live in",
            "     * @return the record file for that artifact's profile",
            "     * @throws IllegalArgumentException if the artifact is not reviewed",
            "     */",
            "    public static Path verifiedRecordForArtifact(final HostArtifactDigest artifact, final Path directory) {",
            "        final AdmissionEvidence admission = admissionForArtifact(artifact);",
            f'        return directory.resolve("cubism-" + admission.cubismVersion() + "-{record_slug}.json");',
            "    }",
            "",
            "    /**",
            "     * What was actually measured when the artifact was admitted.",
            "     *",
            "     * @param cubismVersion admitted version, as this manifest reports it",
            "     * @param artifactSize size in bytes of the admitted jar",
            "     * @param artifactSha256 SHA-256 of the admitted jar",
            "     */",
        ]
    )
    if include_slice_method:
        lines.extend(
            [
                "    public record AdmissionEvidence(String cubismVersion, long artifactSize, String artifactSha256) {",
                "        /**",
                "         * Returns the adapter slice this evidence admits.",
                "         *",
                f"         * @return always {{@code {adapter_slice_id}}}",
                "         */",
                "        public String adapterSliceId() {",
                "            return ADAPTER_SLICE_ID;",
                "        }",
                "    }",
                "}",
                "",
            ]
        )
    else:
        lines.extend(
            [
                "    public record AdmissionEvidence(String cubismVersion, long artifactSize, String artifactSha256) {}",
                "}",
                "",
            ]
        )
    return "\n".join(lines)


def _render_protected_export_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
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


def render_manifest_spec(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Dispatch a single declarative manifest spec to the appropriate renderer."""
    context = family.get("path", "<family>")
    style = _require_str(spec, "style", context)
    if style == "record":
        return _render_record_manifest(family, spec, records)
    if style == "tiered-record":
        return _render_tiered_record_manifest(family, spec, records)
    if style == "arm":
        return _render_arm_manifest(family, spec, records)
    if style == "autobackup":
        return _render_autobackup_manifest(family, spec, records)
    if style == "bounding-box":
        return _render_bounding_box_manifest(family, spec, records)
    if style == "protected-export":
        return _render_protected_export_manifest(family, spec, records)
    if style == "editor-model":
        return _render_editor_model_manifest(family, spec, records)
    if style == "core-public-api":
        return _render_core_public_api_manifest(family, spec, records)
    if style == "context-menu":
        return _render_context_menu_manifest(spec)
    if style == "dual-resolver":
        return _render_dual_resolver_manifest(spec)
    if style == "runtime-scope":
        return _render_runtime_scope_manifest(family, spec)
    if style == "validation-lane":
        return _render_validation_lane_manifest(family, spec)
    if style == "texture-atlas-validation-lane":
        return _render_texture_atlas_validation_lane_manifest(family, spec)
    raise ManifestRenderError(f"{context}: unsupported manifest style {style!r}")


def render_manifest(
    family: dict[str, Any],
    records: dict[str, dict[str, Any]],
    *,
    relpath: str | None = None,
) -> str:
    """Dispatch a family's declarative ``manifest`` or ``manifests`` block to the renderer."""
    specs_by_path = manifest_relpaths(family)
    if not specs_by_path:
        raise ManifestRenderError(
            f"{family.get('path', '<family>')}: missing 'manifest' or 'manifests' declaration"
        )
    if relpath is not None:
        spec = specs_by_path.get(relpath)
        if spec is None:
            raise ManifestRenderError(
                f"{family.get('path', '<family>')}: no manifest spec declared for {relpath}"
            )
        return render_manifest_spec(family, spec, records)
    if len(specs_by_path) != 1:
        raise ManifestRenderError(
            f"{family.get('path', '<family>')}: multiple manifests declared; pass relpath"
        )
    spec = next(iter(specs_by_path.values()))
    return render_manifest_spec(family, spec, records)
