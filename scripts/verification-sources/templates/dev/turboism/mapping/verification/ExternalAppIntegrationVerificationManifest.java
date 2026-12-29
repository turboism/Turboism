package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed external-application WebSocket integration.
 *
 * <p>The typed external-application commands replay {@code com/live2d/cubism/doc/webSocket/*}
 * members. That package does not exist before Cubism 5.1.00, so this slice owns its own records
 * and a host that lacks the package fails only these commands instead of the whole top menu.</p>
 *
 * <p>Each reviewed Cubism version is declared as its own {@link ReviewedSliceRecord}; every
 * other artifact fails closed.</p>
 */
public final class ExternalAppIntegrationVerificationManifest {

    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-integration-external-app.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-integration-external-app.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-integration-external-app.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-integration-external-app.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-integration-external-app.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS = List.of(
            RECORD_5_1_00,
            RECORD_5_1_01,
            RECORD_5_1_02,
            RECORD_5_1_03,
            RECORD_5_2_00,
            RECORD_5_2_01,
            RECORD_5_2_02,
            RECORD_5_2_03,
            RECORD_5_3_00,
            RECORD_5_3_01,
            RECORD_5_3_02,
            RECORD_5_3_03,
            RECORD_5_3_04,
            RECORD_5_3_05);

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID =
            "${record:cubism-5.2.03-integration-external-app.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.integration.external-app.command";
    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-command.external-app.companion",
            "cubism.editor-command.external-app.connected",
            "cubism.editor-command.external-app.get-port",
            "cubism.editor-command.external-app.get-remote",
            "cubism.editor-command.external-app.instance",
            "cubism.editor-command.external-app.manager",
            "cubism.editor-command.external-app.set-port",
            "cubism.editor-command.external-app.set-remote",
            "cubism.editor-command.external-app.start",
            "cubism.editor-command.external-app.stop");

    /** Common verified selector aliases required by the external-application link service on Cubism 5.1.00+. */
    public static final Set<String> LINK_SERVICE_COMMON_ALIASES = Set.of(
            "cubism.editor-command.external-app.companion",
            "cubism.editor-command.external-app.connected",
            "cubism.editor-command.external-app.get-port",
            "cubism.editor-command.external-app.get-remote",
            "cubism.editor-command.external-app.instance",
            "cubism.editor-command.external-app.manager",
            "cubism.editor-command.external-app.set-port",
            "cubism.editor-command.external-app.set-remote",
            "cubism.editor-command.external-app.start",
            "cubism.editor-command.external-app.stop",
            "cubism.editor-command.external-app.sessions",
            "cubism.editor-command.external-app.set-callback",
            "cubism.editor-command.external-app.callback-field",
            "cubism.editor-command.external-app.auth-instance",
            "cubism.editor-command.external-app.auth-get-data",
            "cubism.editor-command.external-app.auth-data-get-apps",
            "cubism.editor-command.external-app.auth-save",
            "cubism.editor-command.external-app.auth-load",
            "cubism.editor-command.external-app.auth-clear",
            "cubism.editor-command.external-app.auth-clear-old",
            "cubism.editor-command.external-app.auth-exists",
            "cubism.editor-command.external-app.auth-entry-access-time",
            "cubism.editor-command.external-app.auth-entry-authorized",
            "cubism.editor-command.external-app.auth-entry-unauthorized",
            "cubism.editor-command.external-app.session-name",
            "cubism.editor-command.external-app.session-token",
            "cubism.editor-command.external-app.session-authorized",
            "cubism.editor-command.external-app.session-connected",
            "cubism.editor-command.external-app.session-id");

    /** V1 authorization selector aliases for Cubism 5.1.00–5.1.01 (token-only auth API). */
    public static final Set<String> AUTH_V1_ALIASES =
            Set.of("cubism.editor-command.external-app.auth-get-v1", "cubism.editor-command.external-app.auth-set-v1");

    /** V2 authorization selector aliases for Cubism 5.1.02+ (origin-scoped auth API and reset). */
    public static final Set<String> AUTH_V2_ALIASES = Set.of(
            "cubism.editor-command.external-app.auth-get-v2",
            "cubism.editor-command.external-app.auth-set-v2",
            "cubism.editor-command.external-app.auth-reset",
            "cubism.editor-command.external-app.auth-entry-origin",
            "cubism.editor-command.external-app.session-origin");

    /**
     * Returns the full set of verified selector aliases for the given reviewed Cubism version.
     *
     * @param cubismVersion reviewed Cubism version string (for example {@code 5.1.00} or {@code 5.2.03})
     * @return immutable set of all verified aliases in the record for that version
     */
    public static Set<String> requiredAliasesForVersion(final String cubismVersion) {
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(LINK_SERVICE_COMMON_ALIASES);
        if (CUBISM_VERSION_5_1_00.equals(cubismVersion) || CUBISM_VERSION_5_1_01.equals(cubismVersion)) {
            aliases.addAll(AUTH_V1_ALIASES);
        } else {
            aliases.addAll(AUTH_V2_ALIASES);
        }
        return Set.copyOf(aliases);
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "external-app-integration");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, requiredAliasesForVersion(record.cubismVersion()));
    }

    /**
     * Returns the reviewed admission evidence for an artifact.
     *
     * @param artifact the observed host artifact identity
     * @return evidence carrying the reviewed version, artifact binding, slice and record digest
     * @throws IllegalArgumentException when the artifact is not reviewed for this family
     */
    public static AdmissionEvidence admissionForArtifact(final HostArtifactDigest artifact) {
        final PinnedVerifiedResolverWorkflow.Manifest manifest = forArtifact(artifact);
        return new AdmissionEvidence(
                manifest.cubismVersion(),
                manifest.artifactSize(),
                manifest.artifactSha256(),
                manifest.adapterSliceId());
    }

    /**
     * Reviewed external-application admission evidence for one exact artifact.
     *
     * @param cubismVersion the reviewed Cubism version
     * @param artifactSize the reviewed artifact byte size
     * @param artifactSha256 the reviewed artifact SHA-256
     * @param adapterSliceId the adapter slice identity
     */
    public record AdmissionEvidence(
            String cubismVersion, long artifactSize, String artifactSha256, String adapterSliceId) {}

    private ExternalAppIntegrationVerificationManifest() {}
}
