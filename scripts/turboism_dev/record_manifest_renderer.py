"""Template-free renderer for ``ReviewedSliceRecord`` verification manifests.

Covers standard and extended ``style: "record"`` manifests, including optional
capability constants/sets, version-gated alias rules, ``reviewedCubismVersions``,
``authorizes``, ``versionForArtifact``, ``admissionForArtifact``, and 5.3.03
validation-lane admission methods.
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
)
from turboism_dev.version_sets import version_tag


def emit_validation_5303(spec: dict[str, Any], lines: list[str]) -> None:
    """Emit the 5.3.03 validation candidate constants."""
    _ = require_str(spec, "label", "validation5303")
    prop = require_str(spec, "property", "validation5303")
    token = require_str(spec, "token", "validation5303")
    mode_prop = require_str(spec, "modeProperty", "validation5303")
    mode = require_str(spec, "mode", "validation5303")
    lines.extend(
        [
            f"    private static final String VALIDATION_PROPERTY = {java_str(prop)};",
            f"    private static final String VALIDATION_TOKEN = {java_str(token)};",
            '    private static final String VALIDATION_HOST_VERSION_PROPERTY = "turboism.validation.hostVersion";',
            '    private static final String VALIDATION_HOST_VERSION = "5303";',
            f"    private static final String VALIDATION_MODE_PROPERTY = {java_str(mode_prop)};",
            f"    private static final String VALIDATION_MODE = {java_str(mode)};",
            '    private static final String VALIDATION_RUN_ID_PROPERTY = "turboism.validation.runId";',
            "",
        ]
    )


def emit_validation_5303_methods(spec: dict[str, Any], lines: list[str]) -> None:
    """Emit the 5.3.03 validation candidate admission methods."""
    label = require_str(spec, "label", "validation5303")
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


def emit_admission_evidence(label: str, lines: list[str]) -> None:
    """Emit ``admissionForArtifact`` and the nested ``AdmissionEvidence`` record."""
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


def emit_extra_alias_sets(
    class_name: str,
    spec: dict[str, Any],
    version_records: list[tuple[str, str, dict[str, Any]]],
    base_record: dict[str, Any],
    lines: list[str],
) -> set[str]:
    """Emit optional ``extraAliasSets`` constants and return their declared names."""
    declared: set[str] = set()
    extra_sets = spec.get("extraAliasSets") or []
    by_version = {v: r for v, _f, r in version_records}
    for extra in extra_sets:
        ename = require_str(extra, "name", "extraAliasSets")
        evis = extra.get("visibility", "public")
        ealiases = extra.get("aliases")
        if ealiases is None and "fromVersion" in extra:
            target_v = extra["fromVersion"]
            if target_v not in by_version:
                raise ManifestRenderError(
                    f"{class_name}: extraAliasSet {ename!r} fromVersion {target_v!r} not in family records"
                )
            ealiases = sorted(by_version[target_v]["aliases"])
        elif ealiases is None and "diffFromVersion" in extra:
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
            lines.append(f"    public static final Set<String> {ename} = {set_of_expr(ealiases)};")
        else:
            lines.append(f"    static final Set<String> {ename} = {set_of_expr(ealiases)};")
        lines.append("")
        declared.add(ename)
    return declared


def emit_version_alias_rules_body(
    rules: list[dict[str, Any]],
    version_expr: str,
    lines: list[str],
    *,
    class_name: str,
) -> None:
    """Emit ``if`` / ``else`` alias-addition statements driven by declarative version rules."""
    for idx, rule in enumerate(rules):
        cond_parts: list[str] = []
        if "minVersion" in rule:
            cond_parts.append(f"{version_expr}.compareTo({java_str(rule['minVersion'])}) >= 0")
        if "maxVersion" in rule:
            cond_parts.append(f"{version_expr}.compareTo({java_str(rule['maxVersion'])}) <= 0")
        if not cond_parts:
            raise ManifestRenderError(
                f"{class_name}.aliasRules[{idx}]: rule requires 'minVersion' and/or 'maxVersion'"
            )
        cond = " && ".join(cond_parts)
        add_sets = rule.get("addAliases") or []
        else_sets = rule.get("elseAddAliases") or []
        lines.append(f"        if ({cond}) {{")
        for s in add_sets:
            lines.append(f"            aliases.addAll({s});")
        if else_sets:
            lines.append("        } else {")
            for s in else_sets:
                lines.append(f"            aliases.addAll({s});")
        lines.append("        }")


def _emit_required_aliases_for_version(
    class_name: str,
    spec: dict[str, Any],
    lines: list[str],
) -> bool:
    """Emit optional ``public static Set<String> requiredAliasesForVersion(String)``."""
    cfg = spec.get("requiredAliasesForVersion")
    if not cfg:
        return False
    base_set = require_str(cfg, "baseAliasSet", f"{class_name}.requiredAliasesForVersion")
    rules = cfg.get("rules") or []
    lines.extend(
        [
            "    /**",
            "     * Returns the full set of verified selector aliases for the given reviewed Cubism version.",
            "     *",
            "     * @param cubismVersion reviewed Cubism version string",
            "     * @return immutable set of all verified aliases in the record for that version",
            "     */",
            "    public static Set<String> requiredAliasesForVersion(final String cubismVersion) {",
            f"        final java.util.HashSet<String> aliases = new java.util.HashSet<>({base_set});",
        ]
    )
    emit_version_alias_rules_body(rules, "cubismVersion", lines, class_name=class_name)
    lines.extend(["        return Set.copyOf(aliases);", "    }", ""])
    return True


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
    since_version = require_str(vpa, "sinceVersion", f"{class_name}.versionPlusAliases")
    if not any(v == since_version for v, _f, _r in version_records):
        raise ManifestRenderError(
            f"{class_name}: versionPlusAliases.sinceVersion {since_version!r} not in family records"
        )
    method_name = require_str(vpa, "methodName", f"{class_name}.versionPlusAliases")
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
    class_name: str,
    spec: dict[str, Any],
    label: str,
    version_plus: tuple[str, str] | None,
    has_req_aliases_for_version: bool,
    lines: list[str],
) -> None:
    """Emit ``forArtifact(...)`` for a record-style manifest."""
    if has_req_aliases_for_version:
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
                "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, requiredAliasesForVersion(record.cubismVersion()));",
                "    }",
                "",
            ]
        )
        return
    legacy_tier = spec.get("legacyAliasTier")
    if legacy_tier:
        max_ver = require_str(legacy_tier, "maxVersion", f"{class_name}.legacyAliasTier")
        legacy_const = require_str(legacy_tier, "aliasSet", f"{class_name}.legacyAliasTier")
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
                f"        final Set<String> aliases = record.cubismVersion().compareTo({java_str(max_ver)}) <= 0"
                f" ? {legacy_const} : REQUIRED_ALIASES;",
                "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, aliases);",
                "    }",
                "",
            ]
        )
        return
    cap_alias_tiers = spec.get("forArtifactTiers")
    if cap_alias_tiers:
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
                "        final String version = record.cubismVersion();",
            ]
        )
        if spec.get("forArtifactTierMode") == "select":
            for idx, tier in enumerate(cap_alias_tiers):
                cap_expr = require_str(
                    tier, "capabilities", f"{class_name}.forArtifactTiers[{idx}]"
                )
                alias_expr = require_str(tier, "aliases", f"{class_name}.forArtifactTiers[{idx}]")
                max_ver = tier.get("maxVersion")
                if max_ver is not None:
                    lines.append(f"        if (version.compareTo({java_str(max_ver)}) <= 0) {{")
                    lines.append(
                        f"            return record.toManifest(ADAPTER_SLICE_ID, {cap_expr}, {alias_expr});"
                    )
                    lines.append("        }")
                else:
                    lines.append(
                        f"        return record.toManifest(ADAPTER_SLICE_ID, {cap_expr}, {alias_expr});"
                    )
        else:
            lines.append(
                "        final java.util.LinkedHashSet<String> capabilities = new java.util.LinkedHashSet<>(CAPABILITY_IDS);"
            )
            lines.append(
                "        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);"
            )
            for idx, tier in enumerate(cap_alias_tiers):
                max_ver = tier.get("maxVersion")
                prefix = "if" if idx == 0 else "} else if"
                if max_ver is not None:
                    lines.append(
                        f"        {prefix} (version.compareTo({java_str(max_ver)}) <= 0) {{"
                    )
                else:
                    lines.append("        } else {")
                for c in tier.get("addCapabilities") or []:
                    lines.append(f"            capabilities.add({java_str(c)});")
                for a in tier.get("addAliases") or []:
                    lines.append(f"            aliases.addAll({a});")
            lines.append("        }")
            lines.append(
                "        return record.toManifest(ADAPTER_SLICE_ID, Set.copyOf(capabilities), Set.copyOf(aliases));"
            )
        lines.extend(["    }", ""])
        return
    alias_rules = spec.get("aliasRules")
    if alias_rules:
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
                "        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);",
            ]
        )
        emit_version_alias_rules_body(
            alias_rules, "record.cubismVersion()", lines, class_name=class_name
        )
        lines.extend(
            [
                "        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));",
                "    }",
                "",
            ]
        )
        return
    if spec.get("cubism52PlusAliasSet"):
        cond_alias = spec.get("conditionalAlias")
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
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
                    f"            aliases.add({java_str(cond_alias['alias'])});",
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
                f"        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)});",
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
            f"        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)})",
            "                .toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);",
            "    }",
            "",
        ]
    )


def _emit_record_capabilities(
    class_name: str,
    spec: dict[str, Any],
    version_records: list[tuple[str, str, dict[str, Any]]],
    first_rec: dict[str, Any],
    lines: list[str],
) -> None:
    """Emit capability ID constants and capability set constants for a record manifest."""
    cap_id = spec.get("capabilityId")
    if cap_id is not None:
        lines.append("    /** Capability identifier governed by this verification contract. */")
        lines.append(f"    public static final String CAPABILITY_ID = {java_str(cap_id)};")

    cap_constants = spec.get("capabilityConstants") or []
    value_to_cap_const: dict[str, str] = {}
    if cap_id is not None:
        value_to_cap_const[cap_id] = "CAPABILITY_ID"
    for entry in cap_constants:
        cname = require_str(entry, "name", f"{class_name}.capabilityConstants")
        cval = require_str(entry, "value", f"{class_name}.capabilityConstants")
        doc = entry.get("javadoc") or f"Capability identifier {{@code {cval}}}."
        lines.append(f"    /** {doc} */")
        lines.append(f"    public static final String {cname} = {java_str(cval)};")
        value_to_cap_const[cval] = cname

    mesh_contract = spec.get("meshToolbarContract")
    cap_sets_spec = spec.get("capabilitySets")
    if mesh_contract:
        lines.append("    /** Capability identifiers governed by this verification contract. */")
        lines.append("    public static final Set<String> CAPABILITY_IDS =")
        lines.append(f"            Set.of(CAPABILITY_ID, {mesh_contract}.CAPABILITY_ID);")
    elif cap_sets_spec:
        by_ver_map = {v: r for v, _f, r in version_records}
        for entry in cap_sets_spec:
            sname = require_str(entry, "name", f"{class_name}.capabilitySets")
            if "values" in entry:
                caps = list(entry["values"])
            else:
                from_v = require_str(entry, "fromVersion", f"{class_name}.capabilitySets")
                if from_v not in by_ver_map:
                    raise ManifestRenderError(
                        f"{class_name}: capabilitySets {sname!r} fromVersion {from_v!r} not in family records"
                    )
                caps = sorted(by_ver_map[from_v]["capabilityIds"])
            cap_exprs = [value_to_cap_const.get(c, java_str(c)) for c in caps]
            doc = entry.get("javadoc") or f"Capability identifiers for {sname}."
            lines.append(f"    /** {doc} */")
            lines.append(
                f"    public static final Set<String> {sname} = {set_of_raw_expr(cap_exprs)};"
            )
    else:
        caps = sorted(first_rec["capabilityIds"])
        cap_exprs = [value_to_cap_const.get(c, java_str(c)) for c in caps]
        lines.append("    /** Capability identifiers governed by this verification contract. */")
        lines.append(
            f"    public static final Set<String> CAPABILITY_IDS = {set_of_raw_expr(cap_exprs)};"
        )


def _emit_record_base_aliases(
    class_name: str,
    spec: dict[str, Any],
    version_records: list[tuple[str, str, dict[str, Any]]],
    first_rec: dict[str, Any],
    lines: list[str],
) -> None:
    """Emit the base ``REQUIRED_ALIASES`` (or custom-named) alias set constant."""
    req_aliases_name = spec.get("requiredAliasesName", "REQUIRED_ALIASES")
    mesh_contract = spec.get("meshToolbarContract")
    if "requiredAliases" in spec:
        base_aliases = list(spec["requiredAliases"])
    elif "requiredAliasesFromVersion" in spec:
        target_v = spec["requiredAliasesFromVersion"]
        matching = [r for v, _f, r in version_records if v == target_v]
        if not matching:
            raise ManifestRenderError(
                f"{class_name}: requiredAliasesFromVersion {target_v!r} not in family records"
            )
        base_aliases = sorted(matching[0]["aliases"])
    else:
        base_aliases = sorted(first_rec["aliases"])
    if mesh_contract:
        exclude_prefix = spec.get("meshToolbarExcludePrefix", "cubism.mesh-toolbar.")
        own_aliases = [a for a in base_aliases if not a.startswith(exclude_prefix)]
        lines.extend(
            [
                "    /** Selector aliases required by this verification contract. */",
                f"    public static final Set<String> {req_aliases_name} = java.util.stream.Stream.concat(",
                f"                    {mesh_contract}.REQUIRED_ALIASES.stream(),",
                f"                    {set_of_expr(own_aliases, indent='                            ')}.stream())",
                "            .collect(java.util.stream.Collectors.toUnmodifiableSet());",
                "",
            ]
        )
    else:
        lines.append("")
        lines.append("    /** Selector aliases required by this verification contract. */")
        lines.append(
            f"    public static final Set<String> {req_aliases_name} = {set_of_expr(base_aliases)};"
        )
        lines.append("")


def _emit_record_helper_methods(
    class_name: str,
    spec: dict[str, Any],
    label: str,
    lines: list[str],
) -> None:
    """Emit optional ``authorizes``, ``versionForArtifact``, and ``admissionForArtifact`` methods."""
    if spec.get("authorizesMethod"):
        legacy_tier = spec.get("legacyAliasTier")
        if legacy_tier:
            legacy_const = require_str(legacy_tier, "aliasSet", f"{class_name}.legacyAliasTier")
            auth_expr = (
                "reviewedVersion\n"
                "                && (resolver.authorizes(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES)\n"
                f"                        || resolver.authorizes(ADAPTER_SLICE_ID, CAPABILITY_IDS, {legacy_const}))"
            )
        else:
            auth_expr = "reviewedVersion && resolver.authorizes(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES)"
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
                f"        return {auth_expr};",
                "    }",
                "",
            ]
        )


def _emit_record_artifact_helpers(
    spec: dict[str, Any],
    label: str,
    lines: list[str],
) -> None:
    """Emit optional post-``forArtifact`` version and admission helpers."""
    if spec.get("versionForArtifactOptional"):
        lines.extend(
            [
                "    /**",
                f"     * Returns the reviewed Cubism version admitted for an observed {label} artifact, if any.",
                "     *",
                "     * @param artifact digest of the host jar actually loaded",
                "     * @return the reviewed Cubism version string, or empty when the artifact is not admitted",
                "     */",
                "    public static Optional<String> versionForArtifact(final HostArtifactDigest artifact) {",
                "        if (artifact == null) {",
                "            return Optional.empty();",
                "        }",
                "        return RECORDS.stream()",
                "                .filter(record -> record.artifact().equals(artifact))",
                "                .map(ReviewedSliceRecord::cubismVersion)",
                "                .findFirst();",
                "    }",
                "",
            ]
        )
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
                f"        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {java_str(label)})",
                "                .cubismVersion();",
                "    }",
                "",
            ]
        )
    if spec.get("admissionEvidence"):
        emit_admission_evidence(label, lines)


def render_record_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render a ``style: "record"`` verification manifest."""
    class_name = require_str(spec, "className", "manifest")
    record_slug = require_str(spec, "recordSlug", "manifest")
    label = require_str(spec, "label", "manifest")
    javadoc = spec.get("javadoc") or f"Runtime trust root for the Cubism {label} binding."
    version_records = family_version_records(family, records, record_slug)

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = record_field(first_rec, "adapterSliceId", first_file)
    has_reviewed_versions = bool(spec.get("reviewedVersionsSince"))
    has_optional_version = bool(spec.get("versionForArtifactOptional"))
    validation_spec = spec.get("validation5303")

    imports = []
    if has_reviewed_versions:
        imports.append("import dev.turboism.internal.ReviewedVersions;")
    imports.append("import dev.turboism.mapping.verification.contract.HostArtifactDigest;")
    imports.append("import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;")
    if spec.get("authorizesMethod"):
        imports.append("import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;")
    imports.append("import java.util.List;")
    if has_optional_version:
        imports.append("import java.util.Optional;")
    imports.append("import java.util.Set;")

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
        emit_validation_5303(validation_spec, lines)

    emit_record_constants(version_records, lines)

    lines.append("    /** Adapter slice identifier for this verification contract. */")
    lines.append(f"    public static final String ADAPTER_SLICE_ID = {java_str(adapter_slice_id)};")
    _emit_record_capabilities(class_name, spec, version_records, first_rec, lines)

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
                f"        return ReviewedVersions.since({java_str(since_ver)});",
                "    }",
            ]
        )
    if validation_spec:
        lines.append("")
        emit_validation_5303_methods(validation_spec, lines)

    _emit_record_base_aliases(class_name, spec, version_records, first_rec, lines)
    declared_extra_sets = emit_extra_alias_sets(class_name, spec, version_records, first_rec, lines)
    has_req_aliases_for_version = _emit_required_aliases_for_version(class_name, spec, lines)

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
    _emit_record_helper_methods(class_name, spec, label, lines)
    _emit_record_for_artifact(
        class_name, spec, label, version_plus, has_req_aliases_for_version, lines
    )
    _emit_record_artifact_helpers(spec, label, lines)

    lines.extend([f"    private {class_name}() {{}}", "}", ""])
    return "\n".join(lines)
