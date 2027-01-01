"""Template-free Java source renderer for ``EditorModelVerificationManifest.java``."""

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
)
from turboism_dev.version_sets import version_set_methods, version_tag


def _emit_editor_model_for_artifact(versions: list[str], lines: list[str]) -> None:
    lines.extend(
        [
            "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
            '        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "Editor model");',
            "        if (RECORD_5_3_03.equals(record)) {",
            "            return record.toManifest(ADAPTER_SLICE_ID, cubism5303Capabilities(), cubism5303Aliases());",
            "        }",
        ]
    )
    for version in versions:
        if version == "5.3.03":
            continue
        vt = version_tag(version)
        lines.append(f"        if (RECORD_{vt}.equals(record)) {{")
        lines.append(
            f"            return record.toManifest(ADAPTER_SLICE_ID, cubism{vt}Capabilities(), cubism{vt}Aliases());"
        )
        lines.append("        }")
    lines.extend(
        [
            "        return record.toManifest(ADAPTER_SLICE_ID, cubism5302Capabilities(), cubism5302Aliases());",
            "    }",
            "",
            "    /**",
            "     * Returns the reviewed record admitting one exact Cubism version.",
            "     *",
            "     * @param cubismVersion the version an admitted resolver reports",
            "     * @return the record for that version, or empty when no reviewed record covers it",
            "     */",
            "    static java.util.Optional<ReviewedSliceRecord> recordForVersion(final String cubismVersion) {",
            '        java.util.Objects.requireNonNull(cubismVersion, "cubismVersion");',
            "        for (final ReviewedSliceRecord record : RECORDS) {",
            "            if (record.cubismVersion().equals(cubismVersion)) {",
            "                return java.util.Optional.of(record);",
            "            }",
            "        }",
            "        return java.util.Optional.empty();",
            "    }",
            "",
            "    private static Set<String> without(final Set<String> base, final Set<String> excluded) {",
            "        final java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>(base);",
            "        result.removeAll(excluded);",
            "        return Set.copyOf(result);",
            "    }",
            "",
            "    private static Set<String> union(final Set<String> left, final Set<String> right) {",
            "        final java.util.HashSet<String> values = new java.util.HashSet<>(left);",
            "        values.addAll(right);",
            "        return Set.copyOf(values);",
            "    }",
            "",
            "    @SafeVarargs",
            "    private static Set<String> unionAll(final Set<String>... sets) {",
            "        final java.util.HashSet<String> merged = new java.util.HashSet<>();",
            "        for (final Set<String> set : sets) {",
            "            merged.addAll(set);",
            "        }",
            "        return Set.copyOf(merged);",
            "    }",
            "",
        ]
    )


def _emit_editor_model_scope_methods(
    class_name: str,
    spec: dict[str, Any],
    lines: list[str],
) -> None:
    read_caps = list(spec.get("cubism5303ReadCapabilities") or [])
    read_base_aliases = list(spec.get("cubism5303ReadBaseAliases") or [])
    read_alias_contracts = list(spec.get("cubism5303ReadAliasContracts") or [])
    semantic_history_aliases = list(spec.get("semanticHistoryValidationAliases") or [])
    simple_undo_50_contracts = list(spec.get("simpleUndo50Contracts") or [])
    texture_atlas_caps = list(spec.get("textureAtlasValidationCapabilities") or [])
    texture_atlas_aliases = list(spec.get("textureAtlasValidationAliases") or [])

    lines.extend(
        [
            "    /** Returns the capability set authorised for exact Cubism 5.2.03. @return immutable capability set */",
            "    public static Set<String> cubism52Capabilities() {",
            "        return cubism5_2_03Capabilities();",
            "    }",
            "",
            "    /** Returns the selector aliases authorised for exact Cubism 5.2.03. @return immutable alias set */",
            "    public static Set<String> cubism52Aliases() {",
            "        return cubism5_2_03Aliases();",
            "    }",
            "",
            "    /** Returns the capability set authorised for exact Cubism 5.3.02. @return immutable capability set */",
            "    public static Set<String> cubism5302Capabilities() {",
            "        return cubism5_3_02Capabilities();",
            "    }",
            "",
            "    /** Returns the selector aliases authorised for exact Cubism 5.3.02. @return immutable alias set */",
            "    public static Set<String> cubism5302Aliases() {",
            "        return cubism5_3_02Aliases();",
            "    }",
            "",
            "    static Set<String> cubism5303Capabilities() {",
            "        return cubism5_3_03Capabilities();",
            "    }",
            "",
            "    /** Returns the runtime selector roster authorised for exact Cubism 5.3.03. @return immutable alias set */",
            "    public static Set<String> cubism5303Aliases() {",
            "        return without(cubism5_3_03Aliases(), CUBISM_5303_EXCLUDED_RUNTIME_ALIASES);",
            "    }",
            "",
            "    /** Compatibility alias for {@link #cubism5303Aliases()}. @return immutable alias set */",
            "    public static Set<String> cubism5303StaticAliases() {",
            "        return cubism5303Aliases();",
            "    }",
            "",
            "    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303RuntimeScope() {",
            "        return new PinnedVerifiedResolverWorkflow.RuntimeScope(cubism5303Capabilities(), cubism5303Aliases());",
            "    }",
            "",
            "    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303ValidationScope(",
            "            final Set<String> extraCapabilities, final Set<String> extraAliases) {",
            "        return new PinnedVerifiedResolverWorkflow.RuntimeScope(",
            "                union(cubism5303ReadCapabilities(), extraCapabilities),",
            "                union(cubism5303ReadAliases(), extraAliases));",
            "    }",
            "",
            "    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303TextureAtlasValidationScope() {",
            "        final boolean persistence = TextureAtlasVerificationManifest.admits5303PersistenceValidationCandidate();",
            "        final Set<String> capabilities = union(",
            f"                {set_of_raw_expr(texture_atlas_caps, indent='                        ')},",
            "                persistence",
            "                        ? Set.of(dev.turboism.mapping.verification.selector"
            ".EditorHistoryMoveSelectorContract.CAPABILITY_ID)",
            "                        : Set.of());",
            "        final Set<String> aliases = unionAll(",
            ",\n".join(f"                {expr}" for expr in texture_atlas_aliases) + ",",
            "                persistence",
            "                        ? dev.turboism.mapping.verification.selector"
            ".EditorHistoryMoveSelectorContract.REQUIRED_ALIASES",
            "                        : Set.of());",
            "        return cubism5303ValidationScope(capabilities, aliases);",
            "    }",
            "",
            "    private static final Set<String> SIMPLE_UNDO_50_ALIASES = unionAll(",
            ",\n".join(f"            {expr}" for expr in simple_undo_50_contracts) + ");",
            "",
            "    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303SemanticHistoryValidationScope() {",
            "        return cubism5303ValidationScope(",
            "                Set.of(",
            "                        dev.turboism.mapping.verification.selector"
            ".EditorHistoryReadSelectorContract.CAPABILITY_ID,",
            "                        dev.turboism.mapping.verification.selector"
            ".EditorHistorySemanticSelectorContract.CAPABILITY_ID,",
            "                        dev.turboism.mapping.verification.selector"
            ".EditorHistoryMoveSelectorContract.CAPABILITY_ID),",
            "                unionAll(",
            ",\n".join(f"                        {expr}" for expr in semantic_history_aliases)
            + "));",
            "    }",
            "",
            "    /** Returns the capability-scoped exact 5.3.03 read set. @return unmodifiable capability set */",
            "    public static Set<String> cubism5303ReadCapabilities() {",
            f"        return {set_of_raw_expr(read_caps, indent='                ')};",
            "    }",
            "",
            "    /** Exact aliases required by the 5.3.03 model-statistics projection. @return unmodifiable alias set */",
            "    public static Set<String> cubism5303StatisticsReadAliases() {",
            "        return union(",
            "                dev.turboism.mapping.verification.selector"
            ".EditorObjectReadSelectorContract.STATISTICS_ALIASES,",
            "                dev.turboism.mapping.verification.selector"
            ".EditorObjectReadSelectorContract.OFFSCREEN_STATISTICS_ALIASES);",
            "    }",
            "",
            "    /** Returns the exact 5.3.03 static read alias subset admitted by this manifest. @return unmodifiable alias set */",
            "    public static Set<String> cubism5303ReadAliases() {",
            f"        final Set<String> baseAliases = {set_of_expr(read_base_aliases, indent='                ')};",
            "        return unionAll(",
            "                baseAliases,",
            ",\n".join(f"                {expr}" for expr in read_alias_contracts) + ");",
            "    }",
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )


def render_editor_model_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render ``EditorModelVerificationManifest.java`` from records and declarative spec."""
    class_name = require_str(spec, "className", "manifest")
    record_slug = require_str(spec, "recordSlug", "manifest")
    javadoc = (
        spec.get("javadoc") or "Runtime trust root for the Cubism Editor model read/write binding."
    )
    version_records = family_version_records(family, records, record_slug)

    versions = [v for v, _f, _r in version_records]
    by_ver = {v: r for v, _f, r in version_records}
    for req_v in ("5.2.03", "5.3.02", "5.3.03"):
        if req_v not in by_ver:
            raise ManifestRenderError(
                f"{class_name}: required reference version {req_v!r} missing from family records"
            )

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = record_field(first_rec, "adapterSliceId", first_file)

    caps_by_ver = {v: set(r["capabilityIds"]) for v, _f, r in version_records}
    aliases_by_ver = {v: set(r["aliases"]) for v, _f, r in version_records}
    cap_methods = version_set_methods(versions, caps_by_ver, "Capabilities")
    alias_methods = version_set_methods(versions, aliases_by_ver, "Aliases")

    excluded_5303_runtime = sorted(spec.get("cubism5303ExcludedRuntimeAliases") or [])
    base_cap_excluded = sorted(spec.get("baseExcludedCapabilities") or [])
    base_alias_excluded = sorted(spec.get("baseExcludedAliases") or [])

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

    emit_record_constants(version_records, lines)
    lines.extend(
        [
            "    /** Adapter slice identifier for this verification contract. */",
            f"    public static final String ADAPTER_SLICE_ID = {java_str(adapter_slice_id)};",
            "",
            "    private static final Set<String> CUBISM_5303_EXCLUDED_RUNTIME_ALIASES =",
            f"            {set_of_expr(excluded_5303_runtime, indent='                    ')};",
            "",
            "    /** Base capability identifiers governed by this verification contract. */",
            "    public static final Set<String> CAPABILITY_IDS = baseCapabilities();",
            "",
            "    /** Base selector aliases governed by this verification contract. */",
            "    public static final Set<String> REQUIRED_ALIASES = baseRequiredAliases();",
            "",
            "    private static Set<String> baseCapabilities() {",
            f"        return without(cubism5_3_03Capabilities(), {set_of_expr(base_cap_excluded, indent='                ')});",
            "    }",
            "",
            "    private static Set<String> baseRequiredAliases() {",
            f"        return without(cubism5_3_03Aliases(), {set_of_expr(base_alias_excluded, indent='                ')});",
            "    }",
            "",
            "    /**",
            "     * Returns the resource profile directory name for an admitted host artifact.",
            "     *",
            "     * @param artifact the observed host artifact identity",
            "     * @return the reviewed Cubism version string",
            "     */",
            "    public static String resourceProfileForArtifact(final HostArtifactDigest artifact) {",
            '        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "Editor model").cubismVersion();',
            "    }",
            "",
        ]
    )

    lines.extend(cap_methods)
    lines.append("")
    lines.extend(alias_methods)
    lines.append("")
    _emit_editor_model_for_artifact(versions, lines)
    _emit_editor_model_scope_methods(class_name, spec, lines)
    return "\n".join(lines)
