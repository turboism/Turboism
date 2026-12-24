package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism Original Workflow (OW) expression, pose,
 * and preview-bridge selector evidence across all 21 reviewed Cubism Editor releases.
 *
 * <p>Each supported Cubism version is declared as its own {@link ReviewedSliceRecord}; every other
 * artifact fails closed.</p>
 */
public final class OwExpressionPoseVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.1.03 (Gen v1). */
    public static final String ADAPTER_SLICE_ID_V5_0 = "${record:cubism-5.0.00-ow-expression-pose.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.00–5.2.03 (Gen v2). */
    public static final String ADAPTER_SLICE_ID_V5_2 = "${record:cubism-5.2.00-ow-expression-pose.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.00–5.3.05 (Gen v2). */
    public static final String ADAPTER_SLICE_ID_V5_3 = "${record:cubism-5.3.00-ow-expression-pose.json:adapterSliceId}";

    /** Capabilities admitted by the OW expression and pose verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.ow.expression-pose");

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.00-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.00-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.01-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.01-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.02-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.02-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.03-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.03-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.04-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.04-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.05-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.05-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.0.06-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.0.06-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.1.00-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.1.00-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.1.01-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.1.01-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.1.02-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.1.02-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.1.03-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.1.03-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.2.00-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.2.00-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.2.01-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.2.01-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.2.02-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.2.02-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.2.03-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.2.03-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.00-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.00-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.01-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.01-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.02-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.02-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.03-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.03-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.04-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.04-ow-expression-pose.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-ow-expression-pose.json:verificationId}",
            "${record:cubism-5.3.05-ow-expression-pose.json:cubismVersion}",
            "${record:cubism-5.3.05-ow-expression-pose.json:profileId}");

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

    private static final List<ReviewedSliceRecord> RECORDS_V5_2 =
            List.of(RECORD_5_2_00, RECORD_5_2_01, RECORD_5_2_02, RECORD_5_2_03);

    private static final List<ReviewedSliceRecord> RECORDS_V5_3 = List.of(
            RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03, RECORD_5_3_04, RECORD_5_3_05);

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

    /** Required selector aliases for Cubism 5.0.00–5.1.03 (Gen v1). */
    public static final Set<String> REQUIRED_ALIASES_V5_0 = Set.of(
            "ow.drop-frame.singleton",
            "ow.drop-frame.ui-model-mgr",
            "ow.expr-widget.class",
            "ow.expression.save",
            "ow.main-frame.cframe",
            "ow.main-frame.preview-widget",
            "ow.pose-table-model.class",
            "ow.pose-widget.fade-slider",
            "ow.pose.sync",
            "ow.preview-widget.class",
            "ow.preview.set-expression",
            "ow.project.class",
            "ow.viewer.class");

    /** Required selector aliases for Cubism 5.2.00–5.3.05 (Gen v2). */
    public static final Set<String> REQUIRED_ALIASES_V5_2 = Set.of(
            "ow.drop-frame.singleton",
            "ow.drop-frame.ui-model-mgr",
            "ow.expr-widget.class",
            "ow.expression.save",
            "ow.main-frame.cframe",
            "ow.main-frame.preview-widget",
            "ow.pose-table-model.class",
            "ow.pose-widget.fade-slider",
            "ow.pose.sync",
            "ow.preview-widget.class",
            "ow.preview.set-expression",
            "ow.project.class",
            "ow.v2.expression.include-param",
            "ow.viewer.class");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "ow-expression-pose");
        if (RECORDS_V5_0.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_V5_0);
        }
        if (RECORDS_V5_2.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
    }

    private OwExpressionPoseVerificationManifest() {}
}
