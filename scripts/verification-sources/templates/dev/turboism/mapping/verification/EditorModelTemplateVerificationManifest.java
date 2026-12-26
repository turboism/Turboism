package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed native Model Template integration.
 *
 * <p>Cubism's native Model Template chooser and merge packages
 * ({@code com/live2d/cubism/doc/modeling/ui/template/*}) were introduced in Cubism 5.1.00.
 * Hosts prior to 5.1.00 fail closed for this slice without affecting other modeling slices.</p>
 *
 * <p>Each reviewed Cubism version is declared as its own {@link ReviewedSliceRecord}; every
 * other artifact fails closed.</p>
 */
public final class EditorModelTemplateVerificationManifest {

    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-editor-model-template.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-editor-model-template.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-model-template.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-model-template.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-model-template.json:profileId}");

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

    /** Adapter slice identifier for the native Model Template integration. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model-template.json:adapterSliceId}";

    /** Capability identifier for reading Model Template metadata and previews. */
    public static final String READ_CAPABILITY_ID = "cubism.editor-model.template.read";

    /** Capability identifier for mutating or applying Model Templates. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.template.write";

    /** Capability identifiers governed by this verification manifest. */
    public static final Set<String> CAPABILITY_IDS = Set.of(READ_CAPABILITY_ID, WRITE_CAPABILITY_ID);

    /** Selector aliases required for an artifact to be admitted for this slice. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.template.chooser-loader.class",
            "cubism.editor-model.template.chooser-loader.init",
            "cubism.editor-model.template.chooser-view.companion",
            "cubism.editor-model.template.chooser-view.local-directory",
            "cubism.editor-model.template.chooser-view.official-directory",
            "cubism.editor-model.template.id-merge-type.add",
            "cubism.editor-model.template.id-merge-type.class",
            "cubism.editor-model.template.id-merge-type.overwrite",
            "cubism.editor-model.template.label-merge-type.class",
            "cubism.editor-model.template.label-setting.init",
            "cubism.editor-model.template.merge-config.companion",
            "cubism.editor-model.template.merge-config.default",
            "cubism.editor-model.template.merge-config.init");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-model-template");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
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
     * Reviewed Model Template admission evidence for one exact artifact.
     *
     * @param cubismVersion the reviewed Cubism version
     * @param artifactSize the reviewed artifact byte size
     * @param artifactSha256 the reviewed artifact SHA-256
     * @param adapterSliceId the adapter slice identity
     */
    public record AdmissionEvidence(
            String cubismVersion, long artifactSize, String artifactSha256, String adapterSliceId) {}

    private EditorModelTemplateVerificationManifest() {}
}
