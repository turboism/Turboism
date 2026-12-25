package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism MotionSync preset and Original Workflow (OW)
 * MotionSync selector evidence across all 21 reviewed Cubism Editor releases.
 *
 * <p>Each supported Cubism version is declared as its own {@link ReviewedSliceRecord}; every other
 * artifact fails closed.</p>
 */
public final class MotionSyncPresetsOwVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.1.03. */
    public static final String ADAPTER_SLICE_ID_V5_0 =
            "${record:cubism-5.0.00-motionsync-presets-ow.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.00–5.2.02. */
    public static final String ADAPTER_SLICE_ID_V5_2 =
            "${record:cubism-5.2.00-motionsync-presets-ow.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.03–5.3.03. */
    public static final String ADAPTER_SLICE_ID_V5_2_03 =
            "${record:cubism-5.2.03-motionsync-presets-ow.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.04–5.3.05. */
    public static final String ADAPTER_SLICE_ID_V5_3_04 =
            "${record:cubism-5.3.04-motionsync-presets-ow.json:adapterSliceId}";

    /** Capabilities admitted by the MotionSync presets & OW verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.motionsync.presets-ow");

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.00-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.00-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.01-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.01-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.02-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.02-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.03-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.03-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.04-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.04-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.05-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.05-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.0.06-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.0.06-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.1.00-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.1.00-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.1.01-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.1.01-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.1.02-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.1.02-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.1.03-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.1.03-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.2.00-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.2.00-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.2.01-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.2.01-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.2.02-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.2.02-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.2.03-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.2.03-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.00-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.00-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.01-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.01-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.02-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.02-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.03-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.03-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.04-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.04-motionsync-presets-ow.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-motionsync-presets-ow.json:verificationId}",
            "${record:cubism-5.3.05-motionsync-presets-ow.json:cubismVersion}",
            "${record:cubism-5.3.05-motionsync-presets-ow.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS_V5_0 = List.of(
            RECORD_5_0_00,
            RECORD_5_0_01,
            RECORD_5_0_02,
            RECORD_5_0_03,
            RECORD_5_0_04,
            RECORD_5_0_05,
            RECORD_5_0_06,
            RECORD_5_1_00,
            RECORD_5_1_01,
            RECORD_5_1_02,
            RECORD_5_1_03);

    private static final List<ReviewedSliceRecord> RECORDS_V5_2 = List.of(RECORD_5_2_00, RECORD_5_2_01, RECORD_5_2_02);

    private static final List<ReviewedSliceRecord> RECORDS_V5_2_03 =
            List.of(RECORD_5_2_03, RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03);

    private static final List<ReviewedSliceRecord> ALL_RECORDS = List.of(
            RECORD_5_0_00,
            RECORD_5_0_01,
            RECORD_5_0_02,
            RECORD_5_0_03,
            RECORD_5_0_04,
            RECORD_5_0_05,
            RECORD_5_0_06,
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

    /** Required selector aliases for Cubism 5.0.00–5.1.03. */
    public static final Set<String> REQUIRED_ALIASES_V5_0 = Set.of(
            "motionsync.json-codec.class",
            "motionsync.json-codec.singleton",
            "motionsync.ow-motion-sync.class",
            "motionsync.ow-motion-sync.get-file-path",
            "motionsync.ow-project.class",
            "motionsync.ow-project.get-motion-sync",
            "motionsync.preset-group.class",
            "motionsync.preset-id.class",
            "motionsync.preset-manager.class",
            "motionsync.preset-manager.get-by-id",
            "motionsync.preset.class",
            "motionsync.preset.get-id");

    /** Required selector aliases for Cubism 5.2.00–5.3.03. */
    public static final Set<String> REQUIRED_ALIASES_V5_2 = Set.of(
            "motionsync.json-codec.class",
            "motionsync.json-codec.singleton",
            "motionsync.ow-analyzed-result.class",
            "motionsync.ow-motion-sync.class",
            "motionsync.ow-motion-sync.get-analyzed-result",
            "motionsync.ow-motion-sync.get-file-path",
            "motionsync.ow-project.class",
            "motionsync.ow-project.get-motion-sync",
            "motionsync.preset-group.class",
            "motionsync.preset-id.class",
            "motionsync.preset-manager.class",
            "motionsync.preset-manager.get-by-id",
            "motionsync.preset.class",
            "motionsync.preset.get-id");

    /** Required selector aliases for Cubism 5.3.04–5.3.05. */
    public static final Set<String> REQUIRED_ALIASES_V5_3_04 = Set.of(
            "motionsync.json-codec.class",
            "motionsync.json-codec.singleton",
            "motionsync.json-parse-logger-holder.class",
            "motionsync.json-parse-logger-holder.get-logger",
            "motionsync.json-parse-logger.class",
            "motionsync.ow-analyzed-result.class",
            "motionsync.ow-motion-sync.class",
            "motionsync.ow-motion-sync.get-analyzed-result",
            "motionsync.ow-motion-sync.get-file-path",
            "motionsync.ow-project.class",
            "motionsync.ow-project.get-motion-sync",
            "motionsync.preset-group.class",
            "motionsync.preset-id.class",
            "motionsync.preset-manager.class",
            "motionsync.preset-manager.get-by-id",
            "motionsync.preset.class",
            "motionsync.preset.get-id");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "motionsync-presets-ow");
        if (RECORDS_V5_0.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_V5_0);
        }
        if (RECORDS_V5_2.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
        }
        if (RECORDS_V5_2_03.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2_03, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3_04, CAPABILITY_IDS, REQUIRED_ALIASES_V5_3_04);
    }

    private MotionSyncPresetsOwVerificationManifest() {}
}
