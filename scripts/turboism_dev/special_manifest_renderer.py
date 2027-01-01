"""Template-free renderers for non-standard verification manifests.

Covers the six special manifests that do not follow the standard ``ReviewedSliceRecord``
matrix shape:

- ``core-public-api``: ``CorePublicApiVerificationManifest``
- ``context-menu``: ``ObjectContextMenuVerificationManifest``
- ``dual-resolver``: ``RecentPreviewVerificationManifest``
- ``runtime-scope``: ``ValidationLaneVerificationManifest``
- ``validation-lane``: ``NativeControlAppearancePersistenceVerificationManifest``
- ``texture-atlas-validation-lane``: ``TextureAtlasVerificationManifest``
"""

from __future__ import annotations

from typing import Any

from turboism_dev.manifest_render_support import (
    ManifestRenderError,
    family_version_records,
    java_str,
    record_field,
    require_str,
    set_of_expr,
    set_of_raw_expr,
)
from turboism_dev.version_sets import version_tag
from turboism_dev.versions import dotted_to_compact


def _format_java_long(value: int) -> str:
    """Format an integer as a Java underscore-grouped ``long`` literal (e.g. ``29_924L``)."""
    return f"{value:_}L"


def render_core_public_api_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render ``CorePublicApiVerificationManifest`` from bound ``core-model-read`` records."""
    class_name = require_str(spec, "className", "manifest")
    record_slug = require_str(spec, "recordSlug", "manifest")
    javadoc = (
        spec.get("javadoc")
        or "Runtime trust roots for the reviewed Cubism Core public read slices."
    )
    excluded_raw = spec.get("excludedVersions") or []
    if not isinstance(excluded_raw, list) or not all(
        isinstance(v, str) and v for v in excluded_raw
    ):
        raise ManifestRenderError(
            f"{class_name}: excludedVersions must be a list of non-empty strings"
        )
    excluded = set(excluded_raw)
    version_records = [
        item
        for item in family_version_records(family, records, record_slug)
        if item[0] not in excluded
    ]

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.CorePublicApiTrustRoots;",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;",
        "import java.util.Map;",
        "import java.util.Objects;",
        "",
        f"/** {javadoc} */",
        f"final class {class_name} {{",
        "",
        "    private static final Map<String, PinnedVerifiedResolverWorkflow.Manifest> MANIFESTS = Map.ofEntries(",
    ]
    for idx, (_version, filename, rec) in enumerate(version_records):
        cv = record_field(rec, "cubismVersion", filename)
        artifact = rec["document"].get("artifact") or {}
        size = artifact.get("size")
        sha256 = artifact.get("sha256")
        if not isinstance(size, int) or not isinstance(sha256, str) or not sha256:
            raise ManifestRenderError(f"{filename}: missing artifact size or sha256")
        suffix = "));" if idx == len(version_records) - 1 else "),"
        lines.extend(
            [
                "            Map.entry(",
                f"                    {java_str(cv)},",
                "                    manifest(",
                f"                            CorePublicApiTrustRoots.verificationId({java_str(cv)}),",
                f"                            {java_str(cv)},",
                f"                            {java_str(cv)},",
                f"                            {_format_java_long(size)},",
                f"                            {java_str(sha256)}){suffix}",
            ]
        )
    lines.extend(
        [
            "",
            f"    private {class_name}() {{}}",
            "",
            "    static PinnedVerifiedResolverWorkflow.Manifest require(final String profile) {",
            '        Objects.requireNonNull(profile, "profile");',
            "        final PinnedVerifiedResolverWorkflow.Manifest manifest = MANIFESTS.get(profile);",
            "        if (manifest == null) {",
            '            throw new IllegalArgumentException("unsupported Cubism Core profile: " + profile);',
            "        }",
            "        return manifest;",
            "    }",
            "",
            "    static String profileFor(final HostArtifactDigest artifact) {",
            '        Objects.requireNonNull(artifact, "artifact");',
            "        return MANIFESTS.entrySet().stream()",
            "                .filter(entry -> entry.getValue().artifactSize() == artifact.size()",
            "                        && entry.getValue().artifactSha256().equals(artifact.sha256()))",
            "                .map(Map.Entry::getKey)",
            "                .findFirst()",
            '                .orElseThrow(() -> new IllegalArgumentException("unsupported Cubism Core artifact identity"));',
            "    }",
            "",
            "    private static PinnedVerifiedResolverWorkflow.Manifest manifest(",
            "            final String verificationId,",
            "            final String exactVersion,",
            "            final String profile,",
            "            final long artifactSize,",
            "            final String artifactSha256) {",
            "        return new PinnedVerifiedResolverWorkflow.Manifest(",
            "                verificationId,",
            "                exactVersion,",
            '                "cubism-" + profile,',
            "                artifactSize,",
            "                artifactSha256,",
            "                CorePublicApiSelectorContract.ADAPTER_SLICE_ID,",
            "                CorePublicApiSelectorContract.capabilityIdsFor(profile).orElseThrow(),",
            "                CorePublicApiSelectorContract.requiredAliasesFor(profile).orElseThrow());",
            "    }",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_context_menu_manifest(spec: dict[str, Any]) -> str:
    """Render an extension manifest such as ``ObjectContextMenuVerificationManifest``."""
    class_name = require_str(spec, "className", "manifest")
    cap_id = require_str(spec, "capabilityId", f"{class_name}")
    aliases = spec.get("requiredAliases")
    if not isinstance(aliases, list) or not aliases or not all(isinstance(a, str) for a in aliases):
        raise ManifestRenderError(f"{class_name}: requiredAliases must be a non-empty string list")
    javadoc = (
        spec.get("javadoc")
        or "Exact selector extension used by typed object context-menu host operations."
    )
    lines = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.util.HashSet;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
        "    /** Capability identifier governed by this verification contract. */",
        f"    public static final String CAPABILITY_ID = {java_str(cap_id)};",
        "    /** Selector aliases required by this verification contract. */",
        f"    public static final Set<String> REQUIRED_ALIASES = {set_of_expr(aliases)};",
        "",
        f"    private {class_name}() {{}}",
        "",
        "    static Set<String> capabilities(final Set<String> current) {",
        "        final HashSet<String> values = new HashSet<>(current);",
        "        values.add(CAPABILITY_ID);",
        "        return Set.copyOf(values);",
        "    }",
        "",
        "    static Set<String> aliases(final Set<String> current) {",
        "        final HashSet<String> values = new HashSet<>(current);",
        "        values.addAll(REQUIRED_ALIASES);",
        "        return Set.copyOf(values);",
        "    }",
        "}",
        "",
    ]
    return "\n".join(lines)


def _require_non_empty_str_list(
    spec: dict[str, Any], field_name: str, class_name: str
) -> list[str]:
    """Return a validated non-empty list of strings from ``spec[field_name]``."""
    val = spec.get(field_name)
    if not isinstance(val, list) or not val or not all(isinstance(x, str) for x in val):
        raise ManifestRenderError(f"{class_name}: {field_name} must be a non-empty string list")
    return val


def render_dual_resolver_manifest(spec: dict[str, Any]) -> str:
    """Render a dual-resolver composite manifest such as ``RecentPreviewVerificationManifest``."""
    class_name = require_str(spec, "className", "manifest")
    adapter_slice_id = require_str(spec, "adapterSliceId", class_name)
    cap_ids = _require_non_empty_str_list(spec, "capabilityIds", class_name)
    project_member = _require_non_empty_str_list(spec, "projectMemberAliases", class_name)
    project_attest = _require_non_empty_str_list(spec, "projectAttestationClassAliases", class_name)
    panel_required = _require_non_empty_str_list(spec, "panelRequiredAliases", class_name)
    project_cap = require_str(spec, "projectCapabilityId", class_name)
    javadoc = (
        spec.get("javadoc") or "Combined runtime trust contract for the recent-files preview slice."
    )
    lines = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;",
        "import java.util.Objects;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
        "    /** Adapter slice identifier for this verification contract. */",
        f"    public static final String ADAPTER_SLICE_ID = {java_str(adapter_slice_id)};",
        "",
        "    /** Capability identifiers governed by this verification contract. */",
        f"    public static final Set<String> CAPABILITY_IDS = {set_of_expr(cap_ids)};",
        "",
        "    /** Member aliases used on the project-workspace plan (subset of its reviewed record). */",
        f"    public static final Set<String> PROJECT_MEMBER_ALIASES = {set_of_expr(project_member)};",
        "",
        "    /** Class attestation anchors this contract pins for the members it invokes. */",
        f"    public static final Set<String> PROJECT_ATTESTATION_CLASS_ALIASES = {set_of_expr(project_attest)};",
        "",
        "    /** Aliases used on the project-workspace plan (subset of its reviewed record). */",
        "    public static final Set<String> PROJECT_REQUIRED_ALIASES = projectRequiredAliases();",
        "",
        "    private static Set<String> projectRequiredAliases() {",
        "        final Set<String> aliases = new java.util.HashSet<>(PROJECT_MEMBER_ALIASES);",
        "        aliases.addAll(PROJECT_ATTESTATION_CLASS_ALIASES);",
        "        return Set.copyOf(aliases);",
        "    }",
        "",
        "    /** Aliases used on the embedded-panel plan (subset of its reviewed record). */",
        f"    public static final Set<String> PANEL_REQUIRED_ALIASES = {set_of_expr(panel_required)};",
        "",
        f"    private {class_name}() {{}}",
        "",
        "    /**",
        "     * Accepts only same-version reviewed resolver pairs on the same host artifact.",
        "     *",
        "     * @param projectResolver resolver backing the project/workspace slice",
        "     * @param panelResolver resolver backing the embedded-panel slice",
        "     * @return {@code true} when both resolvers authorize the recent-preview slice on the same host artifact",
        "     */",
        "    public static boolean authorizes(",
        "            final VerifiedMemberResolver projectResolver, final VerifiedMemberResolver panelResolver) {",
        "        if (projectResolver == null || panelResolver == null) {",
        "            return false;",
        "        }",
        "        final String projectVersion = projectResolver.cubismVersion();",
        "        final String panelVersion = panelResolver.cubismVersion();",
        "        final boolean reviewed =",
        "                projectVersion.equals(panelVersion) && ReviewedHostArtifacts.admitsFullRuntime(projectVersion);",
        "        if (!reviewed) {",
        "            return false;",
        "        }",
        "        if (projectResolver.hostClassLoader() != panelResolver.hostClassLoader()) {",
        "            return false;",
        "        }",
        "        return projectResolver.authorizesFeature(",
        "                        ProjectWorkspaceVerificationManifest.ADAPTER_SLICE_ID,",
        f"                        {java_str(project_cap)},",
        "                        PROJECT_REQUIRED_ALIASES)",
        "                && panelResolver.authorizesFeature(",
        "                        EmbeddedPanelVerificationManifest.ADAPTER_SLICE_ID,",
        "                        EmbeddedPanelVerificationManifest.CAPABILITY_ID,",
        "                        PANEL_REQUIRED_ALIASES);",
        "    }",
        "",
        "    /**",
        "     * Fails closed with an explicit message when the resolver pair is not authorized.",
        "     *",
        "     * @param projectResolver resolver backing the project/workspace slice",
        "     * @param panelResolver resolver backing the embedded-panel slice",
        "     */",
        "    public static void requireAuthorized(",
        "            final VerifiedMemberResolver projectResolver, final VerifiedMemberResolver panelResolver) {",
        "        if (!authorizes(",
        '                Objects.requireNonNull(projectResolver, "projectResolver"),',
        '                Objects.requireNonNull(panelResolver, "panelResolver"))) {',
        '            throw new IllegalArgumentException("resolvers do not authorize the complete recent-preview slice");',
        "        }",
        "    }",
        "}",
        "",
    ]
    return "\n".join(lines)


def render_runtime_scope_manifest(family: dict[str, Any], spec: dict[str, Any]) -> str:
    """Render ``ValidationLaneVerificationManifest`` from ``family['runtimeScopeVersions']``."""
    class_name = require_str(spec, "className", "manifest")
    versions = family.get("runtimeScopeVersions")
    if (
        not isinstance(versions, list)
        or not versions
        or not all(isinstance(v, str) for v in versions)
    ):
        raise ManifestRenderError(
            f"{class_name}: family.runtimeScopeVersions must be a non-empty string list"
        )
    javadoc = (
        spec.get("javadoc")
        or "Declarative runtime-scope version admission derived from {@code validation-lanes.json}."
    )
    lines = [
        "package dev.turboism.mapping.verification;",
        "",
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
        "import java.util.Objects;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
        "    /** Reviewed Cubism Editor versions admitted to optional validation-lane runtime scopes. */",
        f"    public static final Set<String> RUNTIME_SCOPE_VERSIONS = {set_of_expr(versions)};",
        "",
        "    /**",
        "     * Returns whether {@code artifact} is admitted to optional validation-lane runtime scopes.",
        "     *",
        "     * @param artifact the observed Cubism Editor artifact digest",
        "     * @return {@code true} only when {@code artifact} matches a declared validation-lane version",
        "     */",
        "    public static boolean admitsRuntimeScope(final HostArtifactDigest artifact) {",
        '        Objects.requireNonNull(artifact, "artifact");',
        "        return ReviewedHostArtifacts.cubismVersionOf(artifact)",
        "                .map(RUNTIME_SCOPE_VERSIONS::contains)",
        "                .orElse(false);",
        "    }",
        "",
        f"    private {class_name}() {{}}",
        "}",
        "",
    ]
    return "\n".join(lines)


def render_validation_lane_manifest(family: dict[str, Any], spec: dict[str, Any]) -> str:
    """Render ``NativeControlAppearancePersistenceVerificationManifest``."""
    class_name = require_str(spec, "className", "manifest")
    prop = require_str(spec, "property", class_name)
    token = require_str(spec, "token", class_name)
    mode_prop = require_str(spec, "modeProperty", class_name)
    modes = spec.get("modes")
    if not isinstance(modes, list) or not modes:
        raise ManifestRenderError(f"{class_name}: modes must be a non-empty list")
    versions = family.get("runtimeScopeVersions")
    if (
        not isinstance(versions, list)
        or not versions
        or not all(isinstance(v, str) for v in versions)
    ):
        raise ManifestRenderError(
            f"{class_name}: family.runtimeScopeVersions must be a non-empty string list"
        )
    compact_versions = [dotted_to_compact(v) for v in versions]
    javadoc = (
        spec.get("javadoc")
        or "Task-only 5.3.03+ admission for native control-appearance persistence phases."
    )
    lines = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
        "    /** System property name for validation gate {@code PROPERTY}. */",
        f"    public static final String PROPERTY = {java_str(prop)};",
        "    /** Validation gate token constant {@code TOKEN}. */",
        f"    public static final String TOKEN = {java_str(token)};",
    ]
    mode_names: list[str] = []
    for entry in modes:
        mname = require_str(entry, "name", f"{class_name}.modes")
        mval = require_str(entry, "value", f"{class_name}.modes")
        lines.append(f"    /** Validation mode constant {{@code {mname}}}. */")
        lines.append(f"    public static final String {mname} = {java_str(mval)};")
        mode_names.append(mname)
    lines.extend(
        [
            "    /** Admitted validation mode set {@code MODES}. */",
            f"    public static final Set<String> MODES = {set_of_raw_expr(mode_names)};",
            "",
            "    /**",
            "     * Reports whether this process is admitted to a native 5.3.03+ validation phase.",
            "     *",
            "     * @return {@code true} when the current JVM matches a native 5.3.03+ validation phase",
            "     */",
            "    public static boolean admits5303ValidationCandidate() {",
            "        return admits5303ValidationCandidate(",
            "                System.getProperty(PROPERTY),",
            '                System.getProperty("turboism.validation.hostVersion"),',
            f"                System.getProperty({java_str(mode_prop)}),",
            '                System.getProperty("turboism.validation.runId"));',
            "    }",
            "",
            "    static boolean admits5303ValidationCandidate(",
            "            final String token, final String hostVersion, final String mode, final String runId) {",
            "        return TOKEN.equals(token)",
            "                && admitsHostVersion(hostVersion)",
            "                && MODES.contains(mode)",
            "                && runId != null",
            "                && !runId.isBlank();",
            "    }",
            "",
            "    private static boolean admitsHostVersion(final String hostVersion) {",
            "        return "
            + " || ".join(f"{java_str(cv)}.equals(hostVersion)" for cv in compact_versions)
            + ";",
            "    }",
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


def render_texture_atlas_validation_lane_manifest(
    family: dict[str, Any], spec: dict[str, Any]
) -> str:
    """Render ``TextureAtlasVerificationManifest`` from declarative lane definitions."""
    class_name = require_str(spec, "className", "manifest")
    prop = require_str(spec, "property", class_name)
    mode_prop = require_str(spec, "modeProperty", class_name)
    lanes = spec.get("lanes")
    if not isinstance(lanes, list) or not lanes:
        raise ManifestRenderError(f"{class_name}: lanes must be a non-empty list")
    versions = family.get("runtimeScopeVersions")
    if (
        not isinstance(versions, list)
        or not versions
        or not all(isinstance(v, str) for v in versions)
    ):
        raise ManifestRenderError(
            f"{class_name}: family.runtimeScopeVersions must be a non-empty string list"
        )
    compact_versions = [dotted_to_compact(v) for v in versions]
    javadoc = (
        spec.get("javadoc")
        or "Task-scoped runtime admission for reviewed 5.3.03+ texture-atlas Hook validation."
    )

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
    ]
    for ver in versions:
        vt = version_tag(ver)
        lines.append(f"    /** Reviewed Cubism version string for {ver}. */")
        lines.append(f"    public static final String CUBISM_VERSION_{vt} = {java_str(ver)};")
    lines.extend(
        [
            "",
            f"    private static final String VALIDATION_PROPERTY = {java_str(prop)};",
            '    private static final String VALIDATION_HOST_VERSION_PROPERTY = "turboism.validation.hostVersion";',
            f"    private static final String VALIDATION_MODE_PROPERTY = {java_str(mode_prop)};",
            '    private static final String VALIDATION_RUN_ID_PROPERTY = "turboism.validation.runId";',
            "",
        ]
    )

    lane_checks: list[str] = []
    named_methods: list[tuple[str, str, str]] = []
    for idx, lane in enumerate(lanes):
        token = require_str(lane, "token", f"{class_name}.lanes[{idx}]")
        modes = lane.get("modes")
        if not isinstance(modes, list) or not modes or not all(isinstance(m, str) for m in modes):
            raise ManifestRenderError(
                f"{class_name}.lanes[{idx}]: modes must be a non-empty string list"
            )
        mode_expr = " || ".join(f"{java_str(m)}.equals(mode)" for m in modes)
        if len(modes) > 1:
            mode_expr = f"({mode_expr})"
        check_expr = f"({java_str(token)}.equals(token) && {mode_expr})"
        lane_checks.append(check_expr)
        method_name = lane.get("methodName")
        if method_name:
            method_doc = lane.get("javadoc") or f"Returns whether this JVM matches {method_name}."
            named_methods.append((method_name, method_doc, check_expr))

    lines.extend(
        [
            "    /**",
            "     * Returns whether this JVM is the exact task-scoped 5.3.03 texture-atlas lane.",
            "     *",
            "     * @return {@code true} when the current JVM matches the exact 5.3.03 texture-atlas lane",
            "     */",
            "    public static boolean admits5303ValidationCandidate() {",
            "        return admits5303ValidationCandidate(",
            "                System.getProperty(VALIDATION_PROPERTY),",
            "                System.getProperty(VALIDATION_HOST_VERSION_PROPERTY),",
            "                System.getProperty(VALIDATION_MODE_PROPERTY),",
            "                System.getProperty(VALIDATION_RUN_ID_PROPERTY));",
            "    }",
            "",
        ]
    )

    for method_name, method_doc, _check_expr in named_methods:
        lines.extend(
            [
                "    /**",
                f"     * {method_doc}",
                "     *",
                f"     * @return {{@code true}} when the current JVM matches {method_name}",
                "     */",
                f"    public static boolean {method_name}() {{",
                f"        return {method_name}(",
                "                System.getProperty(VALIDATION_PROPERTY),",
                "                System.getProperty(VALIDATION_HOST_VERSION_PROPERTY),",
                "                System.getProperty(VALIDATION_MODE_PROPERTY),",
                "                System.getProperty(VALIDATION_RUN_ID_PROPERTY));",
                "    }",
                "",
            ]
        )

    lines.extend(
        [
            "    static boolean admits5303ValidationCandidate(",
            "            final String token, final String hostVersion, final String mode, final String runId) {",
            "        return (" + "\n                        || ".join(lane_checks) + ")",
            "                && exactTask(hostVersion, runId);",
            "    }",
            "",
        ]
    )

    for method_name, _method_doc, check_expr in named_methods:
        lines.extend(
            [
                f"    static boolean {method_name}(",
                "            final String token, final String hostVersion, final String mode, final String runId) {",
                f"        return {check_expr} && exactTask(hostVersion, runId);",
                "    }",
                "",
            ]
        )

    lines.extend(
        [
            "    private static boolean exactTask(final String hostVersion, final String runId) {",
            "        return ("
            + " || ".join(f"{java_str(cv)}.equals(hostVersion)" for cv in compact_versions)
            + ")",
            "                && runId != null",
            "                && !runId.isBlank();",
            "    }",
            "",
            f"    private {class_name}() {{}}",
            "}",
            "",
        ]
    )
    return "\n".join(lines)
