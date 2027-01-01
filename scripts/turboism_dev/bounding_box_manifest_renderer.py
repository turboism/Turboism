"""Bounding-box overlay button verification manifest Java source renderer."""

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
from turboism_dev.version_sets import version_tag


def render_bounding_box_manifest(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Render a bounding-box verification manifest Java class."""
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
        "import dev.turboism.mapping.verification.contract.HostArtifactDigest;",
        "import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;",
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
