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
from turboism_dev.manifest_render_support import (
    set_of_raw_expr as _set_of_raw_expr,
)
from turboism_dev.slice_catalog_renderer import (
    SLICE_CATALOG_FORMAT,
    VALID_HOOK_CONTRACT_KINDS,
    render_slice_catalog,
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
    "render_manifest",
    "render_slice_catalog",
]


def _emit_validation_5303(spec: dict[str, Any], lines: list[str]) -> None:
    """Emit the 5.3.03 validation candidate constants and methods."""
    label = _require_str(spec, "label", "validation5303")
    prop = _require_str(spec, "property", "validation5303")
    token = _require_str(spec, "token", "validation5303")
    mode_prop = _require_str(spec, "modeProperty", "validation5303")
    mode = _require_str(spec, "mode", "validation5303")
    lines.extend(
        [
            f"    private static final String VALIDATION_PROPERTY = {_java_str(prop)};",
            f"    private static final String VALIDATION_TOKEN = {_java_str(token)};",
            '    private static final String VALIDATION_HOST_VERSION_PROPERTY = "turboism.validation.hostVersion";',
            '    private static final String VALIDATION_HOST_VERSION = "5303";',
            f"    private static final String VALIDATION_MODE_PROPERTY = {_java_str(mode_prop)};",
            f"    private static final String VALIDATION_MODE = {_java_str(mode)};",
            '    private static final String VALIDATION_RUN_ID_PROPERTY = "turboism.validation.runId";',
            "",
        ]
    )
    _ = label


def _emit_validation_5303_methods(spec: dict[str, Any], lines: list[str]) -> None:
    label = _require_str(spec, "label", "validation5303")
    lines.extend(
        [
            "    /**",
            f"     * Returns whether this JVM is the exact task-scoped 5.3.03 {label} validation lane.",
            "     *",
            f"     * @return {{@code true}} when the current JVM matches the exact 5.3.03 {label} validation lane",
            "     */",
            "    public static boolean admits5303ValidationCandidate() {",
            "        return admits5303ValidationCandidate(",
            "                System.getProperty(VALIDATION_PROPERTY),",
            "                System.getProperty(VALIDATION_HOST_VERSION_PROPERTY),",
            "                System.getProperty(VALIDATION_MODE_PROPERTY),",
            "                System.getProperty(VALIDATION_RUN_ID_PROPERTY));",
            "    }",
            "",
            "    static boolean admits5303ValidationCandidate(",
            "            final String token, final String hostVersion, final String mode, final String runId) {",
            "        return VALIDATION_TOKEN.equals(token)",
            "                && VALIDATION_HOST_VERSION.equals(hostVersion)",
            "                && VALIDATION_MODE.equals(mode)",
            "                && runId != null",
            "                && !runId.isBlank();",
            "    }",
            "",
        ]
    )


def _emit_admission_evidence(label: str, lines: list[str]) -> None:
    lines.extend(
        [
            "    /**",
            "     * Returns the reviewed admission evidence for an artifact.",
            "     *",
            "     * @param artifact the observed host artifact identity",
            "     * @return evidence carrying the reviewed version, artifact binding, slice and record digest",
            "     * @throws IllegalArgumentException when the artifact is not reviewed for this family",
            "     */",
            "    public static AdmissionEvidence admissionForArtifact(final HostArtifactDigest artifact) {",
            "        final PinnedVerifiedResolverWorkflow.Manifest manifest = forArtifact(artifact);",
            "        return new AdmissionEvidence(",
            "                manifest.cubismVersion(),",
            "                manifest.artifactSize(),",
            "                manifest.artifactSha256(),",
            "                manifest.adapterSliceId());",
            "    }",
            "",
            "    /**",
            f"     * Reviewed {label} admission evidence for one exact artifact.",
            "     *",
            "     * @param cubismVersion the reviewed Cubism version",
            "     * @param artifactSize the reviewed artifact byte size",
            "     * @param artifactSha256 the reviewed artifact SHA-256",
            "     * @param adapterSliceId the adapter slice identity",
            "     */",
            "    public record AdmissionEvidence(",
            "            String cubismVersion, long artifactSize, String artifactSha256, String adapterSliceId) {}",
            "",
        ]
    )


def _emit_extra_alias_sets(
    class_name: str,
    spec: dict[str, Any],
    version_records: list[tuple[str, str, dict[str, Any]]],
    base_record: dict[str, Any],
    lines: list[str],
) -> set[str]:
    """Emit optional ``extraAliasSets`` constants and return their declared names."""
    declared: set[str] = set()
    extra_sets = spec.get("extraAliasSets") or []
    for extra in extra_sets:
        ename = _require_str(extra, "name", "extraAliasSets")
        evis = extra.get("visibility", "public")
        ealiases = extra.get("aliases")
        if ealiases is None and "diffFromVersion" in extra:
            target_v = extra["diffFromVersion"]
            matching = [r for v, _f, r in version_records if v == target_v]
            if not matching:
                raise ManifestRenderError(
                    f"{class_name}: diffFromVersion {target_v!r} not in family records"
                )
            diff_aliases = sorted(matching[0]["aliases"] - base_record["aliases"])
            prefixes = extra.get("prefixes")
            if prefixes is not None:
                if (
                    not isinstance(prefixes, list)
                    or not prefixes
                    or not all(isinstance(p, str) and p for p in prefixes)
                ):
                    raise ManifestRenderError(
                        f"{class_name}: extraAliasSet {ename!r} prefixes must be a non-empty list of strings"
                    )
                diff_aliases = [a for a in diff_aliases if any(a.startswith(p) for p in prefixes)]
            ealiases = diff_aliases
        if not isinstance(ealiases, list) or not ealiases:
            raise ManifestRenderError(f"{class_name}: extraAliasSet {ename!r} is empty")
        if evis == "public":
            lines.append(f"    /** {extra.get('javadoc', ename)} */")
            lines.append(f"    public static final Set<String> {ename} = {_set_of_expr(ealiases)};")
        else:
            lines.append(f"    static final Set<String> {ename} = {_set_of_expr(ealiases)};")
        lines.append("")
        declared.add(ename)
    return declared


def _emit_version_plus_aliases(
    class_name: str,
    spec: dict[str, Any],
    version_records: list[tuple[str, str, dict[str, Any]]],
    declared_extra_sets: set[str],
    lines: list[str],
) -> tuple[str, str] | None:
    """Emit optional ``versionPlusAliases`` helper method and return ``(since_version, method_name)``."""
    vpa = spec.get("versionPlusAliases")
    if vpa is None:
        return None
    if not isinstance(vpa, dict):
        raise ManifestRenderError(f"{class_name}: versionPlusAliases must be an object")
    since_version = _require_str(vpa, "sinceVersion", f"{class_name}.versionPlusAliases")
    if not any(v == since_version for v, _f, _r in version_records):
        raise ManifestRenderError(
            f"{class_name}: versionPlusAliases.sinceVersion {since_version!r} not in family records"
        )
    method_name = _require_str(vpa, "methodName", f"{class_name}.versionPlusAliases")
    alias_sets = vpa.get("aliasSets")
    if (
        not isinstance(alias_sets, list)
        or not alias_sets
        or not all(isinstance(s, str) and s for s in alias_sets)
    ):
        raise ManifestRenderError(
            f"{class_name}: versionPlusAliases.aliasSets must be a non-empty list of strings"
        )
    for set_name in alias_sets:
        if set_name not in declared_extra_sets:
            raise ManifestRenderError(
                f"{class_name}: versionPlusAliases references undeclared extraAliasSet {set_name!r}"
            )
    doc = vpa.get(
        "javadoc", f"Returns the full set of required aliases for Cubism {since_version} and later."
    )
    ret_doc = vpa.get("returnDoc", f"immutable set of verified aliases for Cubism {since_version}+")
    lines.extend(
        [
            "    /**",
            f"     * {doc}",
            "     *",
            f"     * @return {ret_doc}",
            "     */",
            f"    public static Set<String> {method_name}() {{",
            "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);",
            *(f"        aliases.addAll({set_name});" for set_name in alias_sets),
            "        return Set.copyOf(aliases);",
            "    }",
            "",
        ]
    )
    return since_version, method_name


def _emit_record_for_artifact(
    spec: dict[str, Any],
    label: str,
    version_plus: tuple[str, str] | None,
    lines: list[str],
) -> None:
    """Emit ``forArtifact(...)`` for a record-style manifest."""
    if spec.get("cubism52PlusAliasSet"):
        cond_alias = spec.get("conditionalAlias")
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {_java_str(label)});",
                "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(",
                '                record.cubismVersion().compareTo("5.2.00") >= 0'
                " ? cubism52PlusAliases() : REQUIRED_ALIASES);",
            ]
        )
        if cond_alias:
            since_tag = version_tag(cond_alias["sinceVersion"])
            lines.extend(
                [
                    f"        if (record.cubismVersion().compareTo(CUBISM_VERSION_{since_tag}) >= 0) {{",
                    f"            aliases.add({_java_str(cond_alias['alias'])});",
                    "        }",
                ]
            )
        lines.extend(
            [
                "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));",
                "    }",
                "",
            ]
        )
        return
    if version_plus is not None:
        since_version, method_name = version_plus
        since_tag = version_tag(since_version)
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {_java_str(label)});",
                "        final Set<String> aliases =",
                f"                record.cubismVersion().compareTo(CUBISM_VERSION_{since_tag}) >= 0"
                f" ? {method_name}() : REQUIRED_ALIASES;",
                "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, aliases);",
                "    }",
                "",
            ]
        )
        return
    lines.extend(
        [
            "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
            f"        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {_java_str(label)})",
            "                .toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);",
            "    }",
            "",
        ]
    )


def _render_record_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    label = _require_str(spec, "label", "manifest")
    javadoc = spec.get("javadoc") or f"Runtime trust root for the Cubism {label} binding."
    version_records = _family_version_records(family, records, record_slug)

    # Pick canonical record for ADAPTER_SLICE_ID / base aliases
    first_version, first_file, first_rec = version_records[0]
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)
    has_reviewed_versions = bool(spec.get("reviewedVersionsSince"))
    validation_spec = spec.get("validation5303")

    imports = []
    if has_reviewed_versions:
        imports.append("import dev.turboism.internal.ReviewedVersions;")
    imports.extend(["import java.util.List;", "import java.util.Set;"])

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        *imports,
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
    ]
    if validation_spec:
        _emit_validation_5303(validation_spec, lines)

    _emit_record_constants(version_records, lines)

    lines.append("    /** Adapter slice identifier for this verification contract. */")
    lines.append(
        f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};"
    )

    cap_id = spec.get("capabilityId")
    if cap_id is not None:
        lines.append("    /** Capability identifier governed by this verification contract. */")
        lines.append(f"    public static final String CAPABILITY_ID = {_java_str(cap_id)};")

    mesh_contract = spec.get("meshToolbarContract")
    if mesh_contract:
        lines.append("    /** Capability identifiers governed by this verification contract. */")
        lines.append("    public static final Set<String> CAPABILITY_IDS =")
        lines.append(f"            Set.of(CAPABILITY_ID, {mesh_contract}.CAPABILITY_ID);")
    else:
        caps = sorted(first_rec["capabilityIds"])
        if cap_id is not None and cap_id in caps:
            cap_exprs = ["CAPABILITY_ID"] + [_java_str(c) for c in caps if c != cap_id]
            lines.append(
                "    /** Capability identifiers governed by this verification contract. */"
            )
            lines.append(
                f"    public static final Set<String> CAPABILITY_IDS = {_set_of_raw_expr(cap_exprs)};"
            )
        else:
            lines.append(
                "    /** Capability identifiers governed by this verification contract. */"
            )
            lines.append(
                f"    public static final Set<String> CAPABILITY_IDS = {_set_of_expr(caps)};"
            )

    if has_reviewed_versions:
        since_ver = spec["reviewedVersionsSince"]
        lines.extend(
            [
                "",
                "    /**",
                f"     * Reviewed exact Cubism versions this {label} trust root can serve.",
                "     *",
                "     * @return unmodifiable set of reviewed Cubism version strings",
                "     */",
                "    public static Set<String> reviewedCubismVersions() {",
                f"        return ReviewedVersions.since({_java_str(since_ver)});",
                "    }",
            ]
        )

    if validation_spec:
        lines.append("")
        _emit_validation_5303_methods(validation_spec, lines)

    # REQUIRED_ALIASES
    base_aliases = sorted(first_rec["aliases"])
    if mesh_contract:
        exclude_prefix = spec.get("meshToolbarExcludePrefix", "cubism.mesh-toolbar.")
        own_aliases = [a for a in base_aliases if not a.startswith(exclude_prefix)]
        lines.extend(
            [
                "    /** Selector aliases required by this verification contract. */",
                "    public static final Set<String> REQUIRED_ALIASES = java.util.stream.Stream.concat(",
                f"                    {mesh_contract}.REQUIRED_ALIASES.stream(),",
                f"                    {_set_of_expr(own_aliases, indent='                            ')}.stream())",
                "            .collect(java.util.stream.Collectors.toUnmodifiableSet());",
                "",
            ]
        )
    else:
        lines.append("")
        lines.append("    /** Selector aliases required by this verification contract. */")
        lines.append(
            f"    public static final Set<String> REQUIRED_ALIASES = {_set_of_expr(base_aliases)};"
        )
        lines.append("")

    declared_extra_sets = _emit_extra_alias_sets(
        class_name, spec, version_records, first_rec, lines
    )

    # Optional TopMenu cubism52PlusAliases()
    if spec.get("cubism52PlusAliasSet"):
        plus_set = spec["cubism52PlusAliasSet"]
        lines.extend(
            [
                "    /**",
                "     * Returns the full set of required aliases for Cubism 5.2.00 and later.",
                "     *",
                "     * @return immutable set of verified aliases for Cubism 5.2.00+",
                "     */",
                "    public static Set<String> cubism52PlusAliases() {",
                "        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);",
                f"        aliases.addAll({plus_set});",
                "        return Set.copyOf(aliases);",
                "    }",
                "",
            ]
        )

    version_plus = _emit_version_plus_aliases(
        class_name, spec, version_records, declared_extra_sets, lines
    )

    # Optional ProjectWorkspace authorizes()
    if spec.get("authorizesMethod"):
        lines.extend(
            [
                "    /**",
                f"     * Authorizes the complete {label} slice for an exact reviewed Cubism version.",
                "     *",
                "     * @param resolver the resolver to test, may be null",
                "     * @return {@code true} only when the resolver reports one reviewed version and authorises",
                "     *     the full slice, capability and alias set",
                "     */",
                "    public static boolean authorizes(final VerifiedMemberResolver resolver) {",
                "        if (resolver == null) {",
                "            return false;",
                "        }",
                "        final boolean reviewedVersion ="
                " reviewedCubismVersions().stream().anyMatch(resolver::isAdmittedCubismVersion);",
                "        return reviewedVersion && resolver.authorizes(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);",
                "    }",
                "",
            ]
        )

    _emit_record_for_artifact(spec, label, version_plus, lines)

    if spec.get("versionForArtifactMethod"):
        lines.extend(
            [
                "    /**",
                f"     * Returns the exact reviewed Cubism version for an admitted {label} artifact.",
                "     *",
                "     * @param artifact the observed host artifact identity",
                "     * @return the reviewed Cubism version string for that artifact",
                "     * @throws IllegalArgumentException when the artifact is not reviewed for this family",
                "     */",
                "    public static String versionForArtifact(final HostArtifactDigest artifact) {",
                f"        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {_java_str(label)})",
                "                .cubismVersion();",
                "    }",
                "",
            ]
        )

    if spec.get("admissionEvidence"):
        _emit_admission_evidence(label, lines)

    lines.extend([f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)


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
    aliases = sorted(first_rec["aliases"])
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
    ]
    if not with_slice:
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
                "        return new PinnedVerifiedResolverWorkflow.Manifest(",
                "                verificationId,",
                "                version,",
                "                profile,",
                "                size,",
                "                artifactSha256,",
                "                sliceId,",
                f"                {cap_arg},",
                "                REQUIRED_ALIASES);",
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
    javadoc = spec.get("javadoc") or "Runtime trust root for Cubism bounding-box overlay buttons."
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
        "    private BoundingBoxOverlayButtonVerificationManifest() {}",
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
        "     * @throws IllegalArgumentException when the artifact is not reviewed for overlay buttons",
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
            '        throw new IllegalArgumentException("Unsupported Cubism artifact for overlay buttons");',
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
            '                                "Unsupported Cubism version for overlay buttons: " + cubismVersion);',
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


def render_manifest(family: dict[str, Any], records: dict[str, dict[str, Any]]) -> str:
    """Dispatch a family's declarative ``manifest`` block to the appropriate renderer."""
    spec = family.get("manifest")
    if not isinstance(spec, dict):
        raise ManifestRenderError(f"{family.get('path', '<family>')}: missing 'manifest' object")
    style = _require_str(spec, "style", family.get("path", "manifest"))
    if style == "record":
        return _render_record_manifest(family, spec, records)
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
    raise ManifestRenderError(
        f"{family.get('path', '<family>')}: unsupported manifest style {style!r}"
    )
