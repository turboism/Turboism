package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism native deformation brush setting selectors
 * across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05).
 */
public final class DeformBrushVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.2.03. */
    public static final String ADAPTER_SLICE_ID_V5_0 = "${record:cubism-5.0.00-deform-brush.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.00–5.3.03. */
    public static final String ADAPTER_SLICE_ID_V5_3_00 = "${record:cubism-5.3.00-deform-brush.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.04–5.3.05. */
    public static final String ADAPTER_SLICE_ID_V5_3_04 = "${record:cubism-5.3.04-deform-brush.json:adapterSliceId}";

    /** Base capability admitted across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05). */
    public static final String CAPABILITY_SETTINGS = "cubism.deform-brush.settings";
    /** Capability for expansion brush and brush shape/rotation controls (5.3.00–5.3.05). */
    public static final String CAPABILITY_EXPANSION_AND_SHAPES = "cubism.deform-brush.expansion-and-shapes";
    /** Capability for mesh editor deform brush settings (5.3.04–5.3.05). */
    public static final String CAPABILITY_MESH_EDITOR = "cubism.deform-brush.mesh-editor";

    /** Capabilities admitted on Cubism 5.0.00–5.2.03. */
    public static final Set<String> CAPABILITY_IDS_V5_0 = Set.of(CAPABILITY_SETTINGS);
    /** Capabilities admitted on Cubism 5.3.00–5.3.03. */
    public static final Set<String> CAPABILITY_IDS_V5_3_00 =
            Set.of(CAPABILITY_SETTINGS, CAPABILITY_EXPANSION_AND_SHAPES);
    /** Capabilities admitted on Cubism 5.3.04–5.3.05. */
    public static final Set<String> CAPABILITY_IDS_V5_3_04 =
            Set.of(CAPABILITY_SETTINGS, CAPABILITY_EXPANSION_AND_SHAPES, CAPABILITY_MESH_EDITOR);

    /** Reviewed slice record for Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-deform-brush.json:verificationId}",
            "${record:cubism-5.0.00-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.00-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-deform-brush.json:verificationId}",
            "${record:cubism-5.0.01-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.01-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-deform-brush.json:verificationId}",
            "${record:cubism-5.0.02-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.02-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-deform-brush.json:verificationId}",
            "${record:cubism-5.0.03-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.03-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-deform-brush.json:verificationId}",
            "${record:cubism-5.0.04-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.04-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-deform-brush.json:verificationId}",
            "${record:cubism-5.0.05-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.05-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-deform-brush.json:verificationId}",
            "${record:cubism-5.0.06-deform-brush.json:cubismVersion}",
            "${record:cubism-5.0.06-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-deform-brush.json:verificationId}",
            "${record:cubism-5.1.00-deform-brush.json:cubismVersion}",
            "${record:cubism-5.1.00-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-deform-brush.json:verificationId}",
            "${record:cubism-5.1.01-deform-brush.json:cubismVersion}",
            "${record:cubism-5.1.01-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-deform-brush.json:verificationId}",
            "${record:cubism-5.1.02-deform-brush.json:cubismVersion}",
            "${record:cubism-5.1.02-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-deform-brush.json:verificationId}",
            "${record:cubism-5.1.03-deform-brush.json:cubismVersion}",
            "${record:cubism-5.1.03-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-deform-brush.json:verificationId}",
            "${record:cubism-5.2.00-deform-brush.json:cubismVersion}",
            "${record:cubism-5.2.00-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-deform-brush.json:verificationId}",
            "${record:cubism-5.2.01-deform-brush.json:cubismVersion}",
            "${record:cubism-5.2.01-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-deform-brush.json:verificationId}",
            "${record:cubism-5.2.02-deform-brush.json:cubismVersion}",
            "${record:cubism-5.2.02-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-deform-brush.json:verificationId}",
            "${record:cubism-5.2.03-deform-brush.json:cubismVersion}",
            "${record:cubism-5.2.03-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-deform-brush.json:verificationId}",
            "${record:cubism-5.3.00-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.00-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-deform-brush.json:verificationId}",
            "${record:cubism-5.3.01-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.01-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-deform-brush.json:verificationId}",
            "${record:cubism-5.3.02-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.02-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-deform-brush.json:verificationId}",
            "${record:cubism-5.3.03-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.03-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-deform-brush.json:verificationId}",
            "${record:cubism-5.3.04-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.04-deform-brush.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-deform-brush.json:verificationId}",
            "${record:cubism-5.3.05-deform-brush.json:cubismVersion}",
            "${record:cubism-5.3.05-deform-brush.json:profileId}");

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
            RECORD_5_1_03,
            RECORD_5_2_00,
            RECORD_5_2_01,
            RECORD_5_2_02,
            RECORD_5_2_03);

    private static final List<ReviewedSliceRecord> RECORDS_V5_3_00 =
            List.of(RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03);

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

    /** Required selector aliases for Cubism 5.0.00–5.2.03. */
    public static final Set<String> REQUIRED_ALIASES_V5_0 = Set.of(
            "cubism.deform-brush.app-setting.instance",
            "cubism.deform-brush.app-setting.get-tool",
            "cubism.deform-brush.tool-setting.deform",
            "cubism.deform-brush.tool-setting.reshape-warp",
            "cubism.deform-brush.deform.class",
            "cubism.deform-brush.deform.get-size",
            "cubism.deform-brush.deform.set-size",
            "cubism.deform-brush.deform.get-hardness",
            "cubism.deform-brush.deform.set-hardness",
            "cubism.deform-brush.deform.get-level",
            "cubism.deform-brush.deform.set-level",
            "cubism.deform-brush.deform.is-pressure",
            "cubism.deform-brush.deform.set-pressure",
            "cubism.deform-brush.reshape-warp.class",
            "cubism.deform-brush.reshape-warp.get-size",
            "cubism.deform-brush.reshape-warp.set-size",
            "cubism.deform-brush.reshape-warp.get-hardness",
            "cubism.deform-brush.reshape-warp.set-hardness",
            "cubism.deform-brush.reshape-warp.get-level",
            "cubism.deform-brush.reshape-warp.set-level",
            "cubism.deform-brush.reshape-warp.is-pressure",
            "cubism.deform-brush.reshape-warp.set-pressure");

    /** Required selector aliases for Cubism 5.3.00–5.3.03. */
    public static final Set<String> REQUIRED_ALIASES_V5_3_00 = Set.of(
            "cubism.deform-brush.app-setting.instance",
            "cubism.deform-brush.app-setting.get-tool",
            "cubism.deform-brush.tool-setting.deform",
            "cubism.deform-brush.tool-setting.reshape-warp",
            "cubism.deform-brush.deform.class",
            "cubism.deform-brush.deform.get-size",
            "cubism.deform-brush.deform.set-size",
            "cubism.deform-brush.deform.get-hardness",
            "cubism.deform-brush.deform.set-hardness",
            "cubism.deform-brush.deform.get-level",
            "cubism.deform-brush.deform.set-level",
            "cubism.deform-brush.deform.is-pressure",
            "cubism.deform-brush.deform.set-pressure",
            "cubism.deform-brush.reshape-warp.class",
            "cubism.deform-brush.reshape-warp.get-size",
            "cubism.deform-brush.reshape-warp.set-size",
            "cubism.deform-brush.reshape-warp.get-hardness",
            "cubism.deform-brush.reshape-warp.set-hardness",
            "cubism.deform-brush.reshape-warp.get-level",
            "cubism.deform-brush.reshape-warp.set-level",
            "cubism.deform-brush.reshape-warp.is-pressure",
            "cubism.deform-brush.reshape-warp.set-pressure",
            "cubism.deform-brush.tool-setting.expansion",
            "cubism.deform-brush.shape-type.class",
            "cubism.deform-brush.shape-type.circle",
            "cubism.deform-brush.shape-type.square",
            "cubism.deform-brush.shape-type.line",
            "cubism.deform-brush.shape-type.value-of",
            "cubism.deform-brush.deform.get-shape",
            "cubism.deform-brush.deform.set-shape",
            "cubism.deform-brush.deform.get-rotate",
            "cubism.deform-brush.deform.set-rotate",
            "cubism.deform-brush.reshape-warp.get-shape",
            "cubism.deform-brush.reshape-warp.set-shape",
            "cubism.deform-brush.reshape-warp.get-rotate",
            "cubism.deform-brush.reshape-warp.set-rotate",
            "cubism.deform-brush.expansion.class",
            "cubism.deform-brush.expansion.get-size",
            "cubism.deform-brush.expansion.set-size",
            "cubism.deform-brush.expansion.get-level",
            "cubism.deform-brush.expansion.set-level",
            "cubism.deform-brush.default.class",
            "cubism.deform-brush.default.get-hardness",
            "cubism.deform-brush.default.set-hardness",
            "cubism.deform-brush.default.is-pressure",
            "cubism.deform-brush.default.set-pressure",
            "cubism.deform-brush.default.get-shape",
            "cubism.deform-brush.default.set-shape",
            "cubism.deform-brush.default.get-rotate",
            "cubism.deform-brush.default.set-rotate");

    /** Required selector aliases for Cubism 5.3.04–5.3.05. */
    public static final Set<String> REQUIRED_ALIASES_V5_3_04 = Set.of(
            "cubism.deform-brush.app-setting.instance",
            "cubism.deform-brush.app-setting.get-tool",
            "cubism.deform-brush.tool-setting.deform",
            "cubism.deform-brush.tool-setting.reshape-warp",
            "cubism.deform-brush.deform.class",
            "cubism.deform-brush.deform.get-size",
            "cubism.deform-brush.deform.set-size",
            "cubism.deform-brush.deform.get-hardness",
            "cubism.deform-brush.deform.set-hardness",
            "cubism.deform-brush.deform.get-level",
            "cubism.deform-brush.deform.set-level",
            "cubism.deform-brush.deform.is-pressure",
            "cubism.deform-brush.deform.set-pressure",
            "cubism.deform-brush.reshape-warp.class",
            "cubism.deform-brush.reshape-warp.get-size",
            "cubism.deform-brush.reshape-warp.set-size",
            "cubism.deform-brush.reshape-warp.get-hardness",
            "cubism.deform-brush.reshape-warp.set-hardness",
            "cubism.deform-brush.reshape-warp.get-level",
            "cubism.deform-brush.reshape-warp.set-level",
            "cubism.deform-brush.reshape-warp.is-pressure",
            "cubism.deform-brush.reshape-warp.set-pressure",
            "cubism.deform-brush.tool-setting.expansion",
            "cubism.deform-brush.shape-type.class",
            "cubism.deform-brush.shape-type.circle",
            "cubism.deform-brush.shape-type.square",
            "cubism.deform-brush.shape-type.line",
            "cubism.deform-brush.shape-type.value-of",
            "cubism.deform-brush.deform.get-shape",
            "cubism.deform-brush.deform.set-shape",
            "cubism.deform-brush.deform.get-rotate",
            "cubism.deform-brush.deform.set-rotate",
            "cubism.deform-brush.reshape-warp.get-shape",
            "cubism.deform-brush.reshape-warp.set-shape",
            "cubism.deform-brush.reshape-warp.get-rotate",
            "cubism.deform-brush.reshape-warp.set-rotate",
            "cubism.deform-brush.expansion.class",
            "cubism.deform-brush.expansion.get-size",
            "cubism.deform-brush.expansion.set-size",
            "cubism.deform-brush.expansion.get-level",
            "cubism.deform-brush.expansion.set-level",
            "cubism.deform-brush.default.class",
            "cubism.deform-brush.default.get-hardness",
            "cubism.deform-brush.default.set-hardness",
            "cubism.deform-brush.default.is-pressure",
            "cubism.deform-brush.default.set-pressure",
            "cubism.deform-brush.default.get-shape",
            "cubism.deform-brush.default.set-shape",
            "cubism.deform-brush.default.get-rotate",
            "cubism.deform-brush.default.set-rotate",
            "cubism.deform-brush.tool-setting.mesh-editor",
            "cubism.deform-brush.mesh-editor.class",
            "cubism.deform-brush.mesh-editor.get-size",
            "cubism.deform-brush.mesh-editor.set-size",
            "cubism.deform-brush.mesh-editor.get-hardness",
            "cubism.deform-brush.mesh-editor.set-hardness",
            "cubism.deform-brush.mesh-editor.get-level",
            "cubism.deform-brush.mesh-editor.set-level",
            "cubism.deform-brush.mesh-editor.get-shape",
            "cubism.deform-brush.mesh-editor.set-shape",
            "cubism.deform-brush.mesh-editor.get-rotate",
            "cubism.deform-brush.mesh-editor.set-rotate");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "deform-brush");
        if (RECORDS_V5_0.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS_V5_0, REQUIRED_ALIASES_V5_0);
        }
        if (RECORDS_V5_3_00.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_3_00, CAPABILITY_IDS_V5_3_00, REQUIRED_ALIASES_V5_3_00);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3_04, CAPABILITY_IDS_V5_3_04, REQUIRED_ALIASES_V5_3_04);
    }

    private DeformBrushVerificationManifest() {}
}
