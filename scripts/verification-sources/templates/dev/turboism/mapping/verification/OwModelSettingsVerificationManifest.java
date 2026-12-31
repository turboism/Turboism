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
public final class OwModelSettingsVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.1.03 (Gen v1). */
    public static final String ADAPTER_SLICE_ID_V5_0 = "${record:cubism-5.0.00-ow-model-settings.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.00–5.2.03 (Gen v2). */
    public static final String ADAPTER_SLICE_ID_V5_2 = "${record:cubism-5.2.00-ow-model-settings.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.00–5.3.05 (Gen v2). */
    public static final String ADAPTER_SLICE_ID_V5_3 = "${record:cubism-5.3.00-ow-model-settings.json:adapterSliceId}";

    /** Capabilities admitted by the OW expression and pose verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.ow.model-settings");

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.00-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.00-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.01-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.01-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.02-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.02-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.03-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.03-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.04-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.04-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.05-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.05-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-ow-model-settings.json:verificationId}",
            "${record:cubism-5.0.06-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.0.06-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-ow-model-settings.json:verificationId}",
            "${record:cubism-5.1.00-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.1.00-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-ow-model-settings.json:verificationId}",
            "${record:cubism-5.1.01-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.1.01-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-ow-model-settings.json:verificationId}",
            "${record:cubism-5.1.02-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.1.02-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-ow-model-settings.json:verificationId}",
            "${record:cubism-5.1.03-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.1.03-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-ow-model-settings.json:verificationId}",
            "${record:cubism-5.2.00-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.2.00-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-ow-model-settings.json:verificationId}",
            "${record:cubism-5.2.01-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.2.01-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-ow-model-settings.json:verificationId}",
            "${record:cubism-5.2.02-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.2.02-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-ow-model-settings.json:verificationId}",
            "${record:cubism-5.2.03-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.2.03-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.00-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.00-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.01-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.01-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.02-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.02-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.03-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.03-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.04-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.04-ow-model-settings.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-ow-model-settings.json:verificationId}",
            "${record:cubism-5.3.05-ow-model-settings.json:cubismVersion}",
            "${record:cubism-5.3.05-ow-model-settings.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS_V5_0_EARLY =
            List.of(RECORD_5_0_00, RECORD_5_0_01, RECORD_5_0_02);

    private static final List<ReviewedSliceRecord> RECORDS_V5_0_LATE = List.of(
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

    private static final List<ReviewedSliceRecord> RECORDS_V5_3 =
            List.of(RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03, RECORD_5_3_04, RECORD_5_3_05);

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

    /** Required selector aliases for Cubism 5.0.00–5.0.02 (Gen v1, no texture settings widget or edge-color helper). */
    public static final Set<String> REQUIRED_ALIASES_V5_0_EARLY = Set.of(
            "ow.model-settings.gpu-texture.load-texture",
            "ow.model-settings.gpu-texture.reinit-texture",
            "ow.model-settings.image-resource.init",
            "ow.model-settings.model.class",
            "ow.model-settings.model.reset-parts-opacity",
            "ow.model-settings.part-widget.class",
            "ow.model-settings.project.class",
            "ow.model-settings.project.get-base-dir",
            "ow.model-settings.setting.class",
            "ow.model-settings.texture.get-texture",
            "ow.model-settings.v1.physics.class",
            "ow.model-settings.v1.physics.controller.class",
            "ow.model-settings.v1.physics.controller.init",
            "ow.model-settings.v1.physics.controller.step",
            "ow.model-settings.v1.physics.copyable.copy",
            "ow.model-settings.v1.physics.get-file-path",
            "ow.model-settings.v1.physics.solver.class",
            "ow.model-settings.v1.preview-widget.physics-controller",
            "ow.model-settings.writable-image.companion",
            "ow.model-settings.writable-image.load-file");

    /** Required selector aliases for Cubism 5.0.03–5.1.03 (Gen v1, with texture settings widget and edge-color helper). */
    public static final Set<String> REQUIRED_ALIASES_V5_0_LATE = Set.of(
            "ow.model-settings.edge-color.extend",
            "ow.model-settings.edge-color.helper.instance",
            "ow.model-settings.gpu-texture.load-texture",
            "ow.model-settings.gpu-texture.reinit-texture",
            "ow.model-settings.image-resource.init",
            "ow.model-settings.model.class",
            "ow.model-settings.model.reset-parts-opacity",
            "ow.model-settings.part-widget.class",
            "ow.model-settings.project.class",
            "ow.model-settings.project.get-base-dir",
            "ow.model-settings.setting.class",
            "ow.model-settings.texture-widget.class",
            "ow.model-settings.texture.get-texture",
            "ow.model-settings.v1.physics.class",
            "ow.model-settings.v1.physics.controller.class",
            "ow.model-settings.v1.physics.controller.init",
            "ow.model-settings.v1.physics.controller.step",
            "ow.model-settings.v1.physics.copyable.copy",
            "ow.model-settings.v1.physics.get-file-path",
            "ow.model-settings.v1.physics.solver.class",
            "ow.model-settings.v1.preview-widget.physics-controller",
            "ow.model-settings.writable-image.companion",
            "ow.model-settings.writable-image.load-file");

    /** Required selector aliases for Cubism 5.2.00–5.3.05 (Gen v2). */
    public static final Set<String> REQUIRED_ALIASES_V5_2 = Set.of(
            "ow.model-settings.edge-color.extend",
            "ow.model-settings.edge-color.helper.instance",
            "ow.model-settings.gpu-texture.load-texture",
            "ow.model-settings.gpu-texture.reinit-texture",
            "ow.model-settings.image-resource.init",
            "ow.model-settings.model.class",
            "ow.model-settings.model.reset-parts-opacity",
            "ow.model-settings.part-widget.class",
            "ow.model-settings.project.class",
            "ow.model-settings.project.get-base-dir",
            "ow.model-settings.setting.class",
            "ow.model-settings.texture-widget.class",
            "ow.model-settings.texture.get-texture",
            "ow.model-settings.v2.physics.apply",
            "ow.model-settings.v2.physics.class",
            "ow.model-settings.v2.physics.get-fps",
            "ow.model-settings.writable-image.companion",
            "ow.model-settings.writable-image.load-file");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "ow-model-settings");
        if (RECORDS_V5_0_EARLY.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_V5_0_EARLY);
        }
        if (RECORDS_V5_0_LATE.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_V5_0_LATE);
        }
        if (RECORDS_V5_2.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
    }

    private OwModelSettingsVerificationManifest() {}
}
