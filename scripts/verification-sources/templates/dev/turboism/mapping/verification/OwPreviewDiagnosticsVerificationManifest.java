package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism Original Workflow (OW) preview canvas, project state,
 * and render diagnostics selector evidence across all 21 reviewed Cubism Editor releases.
 *
 * <p>Each supported Cubism version is declared as its own {@link ReviewedSliceRecord}; every other
 * artifact fails closed.</p>
 */
public final class OwPreviewDiagnosticsVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.2.02 (legacy OWPreviewWidget). */
    public static final String ADAPTER_SLICE_ID_V5_0 =
            "${record:cubism-5.0.00-ow-preview-diagnostics.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.03 (modern OWPreviewWidget without OWRenderOrderWidget). */
    public static final String ADAPTER_SLICE_ID_V5_2_03 =
            "${record:cubism-5.2.03-ow-preview-diagnostics.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.00–5.3.05 (modern OWPreviewWidget + OWRenderOrderWidget). */
    public static final String ADAPTER_SLICE_ID_V5_3 =
            "${record:cubism-5.3.00-ow-preview-diagnostics.json:adapterSliceId}";

    /** Capabilities admitted by the OW preview and diagnostics verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.ow.preview-diagnostics");

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.00-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.00-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.01-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.01-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.02-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.02-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.03-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.03-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.04-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.04-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.05-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.05-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.0.06-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.0.06-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.1.00-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.1.00-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.1.01-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.1.01-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.1.02-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.1.02-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.1.03-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.1.03-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.2.00-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.2.00-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.2.01-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.2.01-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.2.02-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.2.02-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.2.03-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.2.03-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.00-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.00-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.01-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.01-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.02-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.02-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.03-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.03-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.04-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.04-ow-preview-diagnostics.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-ow-preview-diagnostics.json:verificationId}",
            "${record:cubism-5.3.05-ow-preview-diagnostics.json:cubismVersion}",
            "${record:cubism-5.3.05-ow-preview-diagnostics.json:profileId}");

    private static final Set<ReviewedSliceRecord> RECORDS_5_0_00_TO_5_0_06 = Set.of(
            RECORD_5_0_00, RECORD_5_0_01, RECORD_5_0_02, RECORD_5_0_03, RECORD_5_0_04, RECORD_5_0_05, RECORD_5_0_06);

    private static final Set<ReviewedSliceRecord> RECORDS_5_1_00_TO_5_1_03 =
            Set.of(RECORD_5_1_00, RECORD_5_1_01, RECORD_5_1_02, RECORD_5_1_03);

    private static final Set<ReviewedSliceRecord> RECORDS_5_2_00_TO_5_2_02 =
            Set.of(RECORD_5_2_00, RECORD_5_2_01, RECORD_5_2_02);

    private static final Set<ReviewedSliceRecord> RECORDS_5_3_00_TO_5_3_04 =
            Set.of(RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03, RECORD_5_3_04);

    /** All 21 reviewed Cubism Editor records in release order. */
    public static final List<ReviewedSliceRecord> ALL_RECORDS = List.of(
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

    /** Required selector aliases for Cubism 5.0.00–5.0.06. */
    public static final Set<String> REQUIRED_ALIASES_5_0_00_TO_5_0_06 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v1.get-camera-manager",
            "ow.preview-diagnostics.preview.v1.set-opaque-bg",
            "ow.preview-diagnostics.preview.v1.get-opaque-bg",
            "ow.preview-diagnostics.preview.v1.set-translucent-bg",
            "ow.preview-diagnostics.preview.v1.get-translucent-mode",
            "ow.preview-diagnostics.preview.v1.update-fps",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics");

    /** Required selector aliases for Cubism 5.1.00–5.1.03. */
    public static final Set<String> REQUIRED_ALIASES_5_1_00_TO_5_1_03 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v1.get-camera-manager",
            "ow.preview-diagnostics.preview.v1.set-opaque-bg",
            "ow.preview-diagnostics.preview.v1.get-opaque-bg",
            "ow.preview-diagnostics.preview.v1.set-translucent-bg",
            "ow.preview-diagnostics.preview.v1.get-translucent-mode",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics");

    /** Required selector aliases for Cubism 5.2.00–5.2.02. */
    public static final Set<String> REQUIRED_ALIASES_5_2_00_TO_5_2_02 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v1.get-camera-manager",
            "ow.preview-diagnostics.preview.v1.set-opaque-bg",
            "ow.preview-diagnostics.preview.v1.get-opaque-bg",
            "ow.preview-diagnostics.preview.v1.set-translucent-bg",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics");

    /** Required selector aliases for Cubism 5.2.03. */
    public static final Set<String> REQUIRED_ALIASES_5_2_03 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v2.set-normal-bg",
            "ow.preview-diagnostics.preview.v2.set-translucent-bg",
            "ow.preview-diagnostics.preview.v2.get-current-bg",
            "ow.preview-diagnostics.preview.v2.set-fps",
            "ow.preview-diagnostics.preview.v2.set-camera-scale",
            "ow.preview-diagnostics.preview.v2.show-full-model",
            "ow.preview-diagnostics.preview.v2.center-camera",
            "ow.preview-diagnostics.preview.v2.set-on-camera-scale-changed",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics");

    /** Required selector aliases for Cubism 5.3.00–5.3.04. */
    public static final Set<String> REQUIRED_ALIASES_5_3_00_TO_5_3_04 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v2.set-normal-bg",
            "ow.preview-diagnostics.preview.v2.set-translucent-bg",
            "ow.preview-diagnostics.preview.v2.get-current-bg",
            "ow.preview-diagnostics.preview.v2.set-fps",
            "ow.preview-diagnostics.preview.v2.set-camera-scale",
            "ow.preview-diagnostics.preview.v2.show-full-model",
            "ow.preview-diagnostics.preview.v2.center-camera",
            "ow.preview-diagnostics.preview.v2.set-on-camera-scale-changed",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics",
            "ow.preview-diagnostics.statistics.get-offscreen-depth",
            "ow.preview-diagnostics.render-order.class",
            "ow.preview-diagnostics.render-order.get-model-view",
            "ow.preview-diagnostics.render-order.get-table-data");

    /** Required selector aliases for Cubism 5.3.05. */
    public static final Set<String> REQUIRED_ALIASES_5_3_05 = Set.of(
            "ow.preview-diagnostics.preview.class",
            "ow.preview-diagnostics.preview.clear-mouse-motion",
            "ow.preview-diagnostics.preview.set-translucent",
            "ow.preview-diagnostics.preview.v2.set-normal-bg",
            "ow.preview-diagnostics.preview.v2.set-translucent-bg",
            "ow.preview-diagnostics.preview.v2.get-current-bg",
            "ow.preview-diagnostics.preview.v2.set-fps",
            "ow.preview-diagnostics.preview.v2.set-camera-scale",
            "ow.preview-diagnostics.preview.v2.get-camera-scale",
            "ow.preview-diagnostics.preview.v2.show-full-model",
            "ow.preview-diagnostics.preview.v2.center-camera",
            "ow.preview-diagnostics.preview.v2.set-on-camera-scale-changed",
            "ow.preview-diagnostics.project.get-model3-name",
            "ow.preview-diagnostics.project.is-dirty",
            "ow.preview-diagnostics.statistics.class",
            "ow.preview-diagnostics.statistics.get-statistics",
            "ow.preview-diagnostics.statistics.get-offscreen-depth",
            "ow.preview-diagnostics.render-order.class",
            "ow.preview-diagnostics.render-order.get-model-view",
            "ow.preview-diagnostics.render-order.get-table-data");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "ow-preview-diagnostics");
        if (RECORDS_5_0_00_TO_5_0_06.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_5_0_00_TO_5_0_06);
        }
        if (RECORDS_5_1_00_TO_5_1_03.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_5_1_00_TO_5_1_03);
        }
        if (RECORDS_5_2_00_TO_5_2_02.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_5_2_00_TO_5_2_02);
        }
        if (RECORD_5_2_03.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2_03, CAPABILITY_IDS, REQUIRED_ALIASES_5_2_03);
        }
        if (RECORDS_5_3_00_TO_5_3_04.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_3, CAPABILITY_IDS, REQUIRED_ALIASES_5_3_00_TO_5_3_04);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3, CAPABILITY_IDS, REQUIRED_ALIASES_5_3_05);
    }

    private OwPreviewDiagnosticsVerificationManifest() {}
}
