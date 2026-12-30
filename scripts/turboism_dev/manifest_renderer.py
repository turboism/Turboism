"""Template-free Java source renderers for CubismSliceCatalog and verification manifests.

Replaces the 13 version-matrix-rewritten Java templates with data-driven code
generation backed by declarative JSON descriptors and materialized verification
records under ``build/generated/verification/``.
"""

from __future__ import annotations

import re
from typing import Any

from turboism_dev.version_sets import version_set_methods, version_tag

VERIFICATION_PACKAGE_DIR = "dev/turboism/mapping/verification"
SLICE_CATALOG_RELPATH = f"{VERIFICATION_PACKAGE_DIR}/selector/CubismSliceCatalog.java"
SLICE_CATALOG_FORMAT = "turboism.slice-catalog/v1"
VALID_HOOK_CONTRACT_KINDS = frozenset(
    {"TRANSFORMED_TARGET", "DECLARED_GENERATION", "ARTIFACT_DIGEST"}
)
RECORD_FILE_RE = re.compile(r"^cubism-(\d+\.\d+\.\d+)-([a-z0-9-]+)\.json$")


class ManifestRenderError(Exception):
    """Raised when a declarative catalog or manifest spec fails validation."""


def _version_tuple(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def _escape(value: str) -> str:
    return value.replace("\\", "\\\\").replace('"', '\\"')


def _java_str(value: str) -> str:
    return f'"{_escape(value)}"'


def _set_of_expr(items: list[str], indent: str = "            ") -> str:
    if not items:
        return "Set.of()"
    if len(items) == 1:
        return f"Set.of({_java_str(items[0])})"
    joined = f",\n{indent}".join(_java_str(item) for item in items)
    return f"Set.of(\n{indent}{joined})"


def _set_of_raw_expr(exprs: list[str], indent: str = "            ") -> str:
    if not exprs:
        return "Set.of()"
    if len(exprs) == 1:
        return f"Set.of({exprs[0]})"
    joined = f",\n{indent}".join(exprs)
    return f"Set.of(\n{indent}{joined})"


def _require_str(obj: dict[str, Any], key: str, context: str) -> str:
    val = obj.get(key)
    if not isinstance(val, str) or not val:
        raise ManifestRenderError(f"{context}: missing or non-string {key!r}")
    return val


def _require_record(records: dict[str, dict[str, Any]], name: str, context: str) -> dict[str, Any]:
    rec = records.get(name)
    if rec is None:
        raise ManifestRenderError(f"{context}: missing materialized verification record {name!r}")
    return rec


def _record_field(rec: dict[str, Any], field: str, name: str) -> str:
    val = rec["document"].get(field)
    if not isinstance(val, str) or not val:
        raise ManifestRenderError(f"{name}: record field {field!r} must be a non-empty string")
    return val


def _family_version_records(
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
        rec = _require_record(records, name, context)
        rec_version = _record_field(rec, "cubismVersion", name)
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
        for version in sorted(by_version, key=_version_tuple)
    ]


def manifest_relpath(manifest_spec: dict[str, Any]) -> str:
    """Return the relative Java path owned by a family's ``manifest`` spec."""
    class_name = _require_str(manifest_spec, "className", "manifest")
    return f"{VERIFICATION_PACKAGE_DIR}/{class_name}.java"


def render_slice_catalog(
    catalog_spec: dict[str, Any],
    family: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render ``dev/turboism/mapping/verification/selector/CubismSliceCatalog.java``."""
    if catalog_spec.get("format") != SLICE_CATALOG_FORMAT:
        raise ManifestRenderError(f"slice-catalog.json: format must be {SLICE_CATALOG_FORMAT!r}")
    slices = catalog_spec.get("slices")
    if not isinstance(slices, list) or not slices or not all(isinstance(s, str) for s in slices):
        raise ManifestRenderError("slice-catalog.json: 'slices' must be a non-empty string list")
    if len(set(slices)) != len(slices):
        raise ManifestRenderError("slice-catalog.json: duplicate slice id in 'slices'")
    slice_set = set(slices)

    groups = catalog_spec.get("groups")
    if not isinstance(groups, dict):
        raise ManifestRenderError("slice-catalog.json: 'groups' must be an object")
    seen_grouped: set[str] = set()
    for group_name, members in groups.items():
        if not isinstance(group_name, str) or not isinstance(members, list) or not members:
            raise ManifestRenderError(
                f"slice-catalog.json: group {group_name!r} must map to a non-empty list"
            )
        for member in members:
            if member not in slice_set:
                raise ManifestRenderError(
                    f"slice-catalog.json: group {group_name!r} references unknown slice {member!r}"
                )
            if member in seen_grouped:
                raise ManifestRenderError(
                    f"slice-catalog.json: slice {member!r} appears in multiple groups"
                )
            seen_grouped.add(member)

    hook_contracts = catalog_spec.get("hookContracts")
    if not isinstance(hook_contracts, dict) or not hook_contracts:
        raise ManifestRenderError("slice-catalog.json: 'hookContracts' must be a non-empty object")
    for hook_id, kind in hook_contracts.items():
        if not isinstance(hook_id, str) or kind not in VALID_HOOK_CONTRACT_KINDS:
            raise ManifestRenderError(
                f"slice-catalog.json: invalid hook contract {hook_id!r} -> {kind!r}"
            )

    # Index family records by slice id
    family_records = family.get("records", [])
    by_slice: dict[str, list[tuple[str, str, dict[str, Any]]]] = {s: [] for s in slices}
    for name in family_records:
        match = RECORD_FILE_RE.match(name)
        if not match:
            continue
        version, slug = match.group(1), match.group(2)
        if slug not in by_slice:
            continue
        rec = _require_record(records, name, "slice-catalog")
        by_slice[slug].append((version, name, rec))

    for slug in slices:
        if not by_slice[slug]:
            raise ManifestRenderError(
                f"slice-catalog: slice {slug!r} has no verification records in family"
            )
        seen_versions: set[str] = set()
        for version, _name, _rec in by_slice[slug]:
            if version in seen_versions:
                raise ManifestRenderError(
                    f"slice-catalog: duplicate version {version!r} for slice {slug!r}"
                )
            seen_versions.add(version)
        by_slice[slug].sort(key=lambda item: _version_tuple(item[0]))

    lines: list[str] = [
        "package dev.turboism.mapping.verification.selector;",
        "",
        "import java.util.Collections;",
        "import java.util.LinkedHashMap;",
        "import java.util.List;",
        "import java.util.Map;",
        "import java.util.Objects;",
        "import java.util.Optional;",
        "",
        "/**",
        " * Generated candidate registry for compatibility probing of unreviewed Cubism hosts.",
        " *",
        " * <p>Candidate data is produced from the reviewed records under",
        " * {@code build/generated/verification/}; do not edit this file directly -",
        " * edit {@code scripts/verification-sources/slice-catalog.json} and rerun",
        " * the verification-source generator.</p>",
        " *",
        " * <p>Candidate order inside one slice is ascending reviewed version; the",
        " * resolver re-orders probes toward the declared host identity. Slices that",
        " * share host object graphs are grouped ({@link #groupOf}) so a host can never",
        " * bind mixed reviewed generations inside one group.</p>",
        " */",
        "public final class CubismSliceCatalog {",
        "",
        "    /**",
        "     * One reviewed contract candidate for one adapter slice.",
        "     *",
        '     * @param sliceId stable slice key such as {@code "editor-model"}',
        "     * @param cubismVersion reviewed Cubism version the record was authored against",
        "     * @param recordFileName embedded record resource under",
        "     *     {@code META-INF/turboism/verification/}",
        "     * @param verificationId the record's stable verification identity",
        "     * @param adapterSliceId the record's adapter-slice identity",
        "     * @param profileId the record's mapping profile identity",
        "     */",
        "    public record Candidate(",
        "            String sliceId,",
        "            String cubismVersion,",
        "            String recordFileName,",
        "            String verificationId,",
        "            String adapterSliceId,",
        "            String profileId) {",
        "        /**",
        "         * Validates that all candidate identity fields are non-null.",
        "         *",
        '         * @param sliceId stable slice key such as {@code "editor-model"}',
        "         * @param cubismVersion reviewed Cubism version the record was authored against",
        "         * @param recordFileName embedded record resource under"
        " {@code META-INF/turboism/verification/}",
        "         * @param verificationId the record's stable verification identity",
        "         * @param adapterSliceId the record's adapter-slice identity",
        "         * @param profileId the record's mapping profile identity",
        "         */",
        "        public Candidate {",
        '            Objects.requireNonNull(sliceId, "sliceId");',
        '            Objects.requireNonNull(cubismVersion, "cubismVersion");',
        '            Objects.requireNonNull(recordFileName, "recordFileName");',
        '            Objects.requireNonNull(verificationId, "verificationId");',
        '            Objects.requireNonNull(adapterSliceId, "adapterSliceId");',
        '            Objects.requireNonNull(profileId, "profileId");',
        "        }",
        "    }",
        "",
    ]

    # Emit Candidate constants + per-slice Candidate[] arrays
    for slug in slices:
        slug_upper = slug.upper().replace("-", "_")
        const_names: list[str] = []
        for version, filename, rec in by_slice[slug]:
            cname = f"C_{slug_upper}_{version_tag(version)}"
            const_names.append(cname)
            lines.extend(
                [
                    f"    private static final Candidate {cname} = new Candidate(",
                    f"            {_java_str(slug)},",
                    f"            {_java_str(_record_field(rec, 'cubismVersion', filename))},",
                    f"            {_java_str(filename)},",
                    f"            {_java_str(_record_field(rec, 'verificationId', filename))},",
                    f"            {_java_str(_record_field(rec, 'adapterSliceId', filename))},",
                    f"            {_java_str(_record_field(rec, 'profileId', filename))});",
                ]
            )
        lines.append("")
        lines.append(f"    private static final Candidate[] CANDIDATES_{slug_upper} = {{")
        for idx, cname in enumerate(const_names):
            comma = "," if idx < len(const_names) - 1 else ""
            lines.append(f"        {cname}{comma}")
        lines.append("    };")
        lines.append("")

    lines.extend(
        [
            "    private static final Map<String, Candidate[]> BY_SLICE = buildIndex();",
            "",
            "    private CubismSliceCatalog() {}",
            "",
            "    private static Map<String, Candidate[]> buildIndex() {",
            "        final Map<String, Candidate[]> index = new LinkedHashMap<>();",
        ]
    )
    for slug in slices:
        slug_upper = slug.upper().replace("-", "_")
        lines.append(f'        index.put("{slug}", CANDIDATES_{slug_upper});')
    lines.extend(
        [
            "        return Collections.unmodifiableMap(index);",
            "    }",
            "",
            "    /**",
            "     * Slices the catalog declares, in deterministic declaration order.",
            "     *",
            "     * @return immutable slice-id list",
            "     */",
            "    public static List<String> slices() {",
            "        return List.copyOf(BY_SLICE.keySet());",
            "    }",
            "",
            "    /**",
            "     * Candidates declared for one slice, ascending reviewed version.",
            "     *",
            "     * @param sliceId the slice key to look up",
            "     * @return immutable candidate list, empty for an unknown slice",
            "     */",
            "    public static List<Candidate> candidates(final String sliceId) {",
            "        final Candidate[] found = BY_SLICE.get(sliceId);",
            "        return found == null ? List.of() : List.of(found);",
            "    }",
            "",
            "    /**",
            "     * The shared adapter group a slice belongs to. Slices in one group bind a",
            "     * single reviewed generation; a group whose admitted slices resolve to",
            "     * different source versions is rejected rather than mixed.",
            "     *",
            "     * @param sliceId the slice key to look up",
            "     * @return the group name, or the slice id itself for ungrouped slices",
            "     */",
            "    public static String groupOf(final String sliceId) {",
            "        return switch (sliceId) {",
        ]
    )
    for group_name, members in groups.items():
        if len(members) == 1:
            lines.append(f'            case "{members[0]}" -> "{group_name}";')
        else:
            lines.append(f'            case "{members[0]}",')
            for member in members[1:-1]:
                lines.append(f'                    "{member}",')
            lines.append(f'                    "{members[-1]}" -> "{group_name}";')
    lines.extend(
        [
            "            default -> sliceId;",
            "        };",
            "    }",
            "",
            "    /**",
            "     * How one named hook contract is verified for compatibility admission.",
            "     */",
            "    public enum HookContractKind {",
            "        /**",
            "         * Selectors permit an installation attempt on any matched generation.",
            "         * The runtime installer must prove an actual target transformation before",
            "         * plugins load, and revoke the dependent capabilities if that proof fails.",
            "         */",
            "        TRANSFORMED_TARGET,",
            "        /**",
            "         * Runtime-installed hook (edit dispatch, physics editor, injected UI,",
            "         * lifecycle bridges). Its contract is satisfied when the slice bound",
            "         * the host's declared reviewed generation: the declared identity pins",
            "         * the generation and every selector in that generation's record was",
            "         * verified against the artifact, so the hook's selector tuple is the",
            "         * reviewed one for this host.",
            "         */",
            "        DECLARED_GENERATION,",
            "        /**",
            "         * Premain native-code patch whose installer digest-matches the loaded",
            "         * artifact's code source. Nothing weaker than the reviewed artifact",
            "         * itself satisfies it — repacked archives never qualify.",
            "         */",
            "        ARTIFACT_DIGEST",
            "    }",
            "",
            "    /**",
            "     * Named hook contracts a capability may require in its record",
            "     * {@code capabilityConditions}. The mapping from capability id to hook id",
            "     * lives in each verification record so support policy is versioned with",
            "     * the evidence instead of being a global rule.",
            "     */",
            "    private static final Map<String, HookContractKind> HOOK_CONTRACTS = Map.ofEntries(",
        ]
    )
    hook_items = list(hook_contracts.items())
    for idx, (hook_id, kind) in enumerate(hook_items):
        suffix = ");" if idx == len(hook_items) - 1 else ","
        lines.append(f'            Map.entry("{hook_id}", HookContractKind.{kind}){suffix}')
    lines.extend(
        [
            "",
            "    /**",
            "     * The verification kind of one named hook contract.",
            "     *",
            "     * @param hookId the hook contract id from a record's capability condition",
            "     * @return the contract kind, empty for an undeclared hook id",
            "     */",
            "    public static Optional<HookContractKind> hookContract(final String hookId) {",
            "        return Optional.ofNullable(HOOK_CONTRACTS.get(hookId));",
            "    }",
            "}",
            "",
        ]
    )
    return "\n".join(lines)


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


def _emit_record_constants(
    version_records: list[tuple[str, str, dict[str, Any]]],
    lines: list[str],
) -> None:
    for version, filename, rec in version_records:
        vt = version_tag(version)
        cv = _record_field(rec, "cubismVersion", filename)
        lines.append(f"    /** Reviewed Cubism version string for {version}. */")
        lines.append(f"    public static final String CUBISM_VERSION_{vt} = {_java_str(cv)};")
    lines.append("")
    for version, filename, rec in version_records:
        vt = version_tag(version)
        vid = _record_field(rec, "verificationId", filename)
        pid = _record_field(rec, "profileId", filename)
        lines.append(f"    /** Reviewed verification record for Cubism {version}. */")
        lines.append(
            f"    public static final ReviewedSliceRecord RECORD_{vt} = new ReviewedSliceRecord("
        )
        lines.append(f"            ReviewedHostArtifacts.CUBISM_{vt},")
        lines.append(f"            {_java_str(vid)},")
        lines.append(f"            CUBISM_VERSION_{vt},")
        lines.append(f"            {_java_str(pid)});")
    lines.append("")
    lines.append("    private static final List<ReviewedSliceRecord> RECORDS = List.of(")
    for idx, (version, _fn, _rec) in enumerate(version_records):
        suffix = ");" if idx == len(version_records) - 1 else ","
        lines.append(f"            RECORD_{version_tag(version)}{suffix}")
    lines.append("")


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

    # Optional extra alias set (e.g. ProjectWorkspace ANIMATION_RESOURCE_ALIASES)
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
            ealiases = sorted(matching[0]["aliases"] - first_rec["aliases"])
        if not isinstance(ealiases, list) or not ealiases:
            raise ManifestRenderError(f"{class_name}: extraAliasSet {ename!r} is empty")
        if evis == "public":
            lines.append(f"    /** {extra.get('javadoc', ename)} */")
            lines.append(f"    public static final Set<String> {ename} = {_set_of_expr(ealiases)};")
        else:
            lines.append(f"    static final Set<String> {ename} = {_set_of_expr(ealiases)};")
        lines.append("")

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

    # forArtifact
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
    else:
        lines.extend(
            [
                "    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {",
                f"        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, {_java_str(label)})",
                "                .toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);",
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


def _render_editor_model_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    class_name = _require_str(spec, "className", "manifest")
    record_slug = _require_str(spec, "recordSlug", "manifest")
    javadoc = (
        spec.get("javadoc") or "Runtime trust root for the Cubism Editor model read/write binding."
    )
    version_records = _family_version_records(family, records, record_slug)

    versions = [v for v, _f, _r in version_records]
    by_ver = {v: r for v, _f, r in version_records}
    for req_v in ("5.2.03", "5.3.02", "5.3.03"):
        if req_v not in by_ver:
            raise ManifestRenderError(
                f"{class_name}: required reference version {req_v!r} missing from family records"
            )

    _first_v, first_file, first_rec = version_records[0]
    adapter_slice_id = _record_field(first_rec, "adapterSliceId", first_file)

    caps_by_ver = {v: set(r["capabilityIds"]) for v, _f, r in version_records}
    aliases_by_ver = {v: set(r["aliases"]) for v, _f, r in version_records}

    cap_methods = version_set_methods(versions, caps_by_ver, "Capabilities")
    alias_methods = version_set_methods(versions, aliases_by_ver, "Aliases")

    excluded_5303_runtime = sorted(spec.get("cubism5303ExcludedRuntimeAliases") or [])
    base_cap_excluded = sorted(spec.get("baseExcludedCapabilities") or [])
    base_alias_excluded = sorted(spec.get("baseExcludedAliases") or [])
    read_caps = list(spec.get("cubism5303ReadCapabilities") or [])
    read_base_aliases = list(spec.get("cubism5303ReadBaseAliases") or [])
    read_alias_contracts = list(spec.get("cubism5303ReadAliasContracts") or [])
    semantic_history_aliases = list(spec.get("semanticHistoryValidationAliases") or [])
    simple_undo_50_contracts = list(spec.get("simpleUndo50Contracts") or [])
    texture_atlas_caps = list(spec.get("textureAtlasValidationCapabilities") or [])
    texture_atlas_aliases = list(spec.get("textureAtlasValidationAliases") or [])

    lines: list[str] = [
        "package dev.turboism.mapping.verification;",
        "",
        "import java.util.List;",
        "import java.util.Set;",
        "",
        f"/** {javadoc} */",
        f"public final class {class_name} {{",
        "",
    ]

    _emit_record_constants(version_records, lines)

    lines.extend(
        [
            "    /** Adapter slice identifier for this verification contract. */",
            f"    public static final String ADAPTER_SLICE_ID = {_java_str(adapter_slice_id)};",
            "",
            "    private static final Set<String> CUBISM_5303_EXCLUDED_RUNTIME_ALIASES =",
            f"            {_set_of_expr(excluded_5303_runtime, indent='                    ')};",
            "",
            "    /** Base capability identifiers governed by this verification contract. */",
            "    public static final Set<String> CAPABILITY_IDS = baseCapabilities();",
            "",
            "    /** Base selector aliases governed by this verification contract. */",
            "    public static final Set<String> REQUIRED_ALIASES = baseRequiredAliases();",
            "",
            "    private static Set<String> baseCapabilities() {",
            f"        return without(cubism5_3_03Capabilities(), {_set_of_expr(base_cap_excluded, indent='                ')});",
            "    }",
            "",
            "    private static Set<String> baseRequiredAliases() {",
            f"        return without(cubism5_3_03Aliases(), {_set_of_expr(base_alias_excluded, indent='                ')});",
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

    # Emit minimal-delta lazy static methods for all 21 versions
    lines.extend(cap_methods)
    lines.append("")
    lines.extend(alias_methods)
    lines.append("")

    # forArtifact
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
            f"                {_set_of_raw_expr(texture_atlas_caps, indent='                        ')},",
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
            f"        return {_set_of_raw_expr(read_caps, indent='                ')};",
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
            f"        final Set<String> baseAliases = {_set_of_expr(read_base_aliases, indent='                ')};",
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
