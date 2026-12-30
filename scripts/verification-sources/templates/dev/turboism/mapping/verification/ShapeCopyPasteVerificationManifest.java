package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism headless shape copy/paste selector evidence
 * across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05).
 */
public final class ShapeCopyPasteVerificationManifest {

    /** Adapter slice identifier for Cubism 5.0.00–5.1.03. */
    public static final String ADAPTER_SLICE_ID_V5_0 = "${record:cubism-5.0.00-shape-copy-paste.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.2.00–5.2.03. */
    public static final String ADAPTER_SLICE_ID_V5_2 = "${record:cubism-5.2.00-shape-copy-paste.json:adapterSliceId}";
    /** Adapter slice identifier for Cubism 5.3.00–5.3.05. */
    public static final String ADAPTER_SLICE_ID_V5_3 = "${record:cubism-5.3.00-shape-copy-paste.json:adapterSliceId}";

    /** Capabilities admitted by the shape copy/paste verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.shape.copy-paste");

    /** Reviewed slice record for Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.00-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.00-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.01-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.01-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.02-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.02-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.03-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.03-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.04-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.04-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.05-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.05-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.0.06-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.0.06-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.1.00-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.1.00-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.1.01-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.1.01-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.1.02-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.1.02-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.1.03-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.1.03-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.2.00-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.2.00-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.2.01-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.2.01-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.2.02-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.2.02-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.2.03-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.2.03-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.00-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.00-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.01-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.01-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.02-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.02-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.03-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.03-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.04-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.04-shape-copy-paste.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-shape-copy-paste.json:verificationId}",
            "${record:cubism-5.3.05-shape-copy-paste.json:cubismVersion}",
            "${record:cubism-5.3.05-shape-copy-paste.json:profileId}");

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
            "shape.copypaste.util.instance",
            "shape.copypaste.util.copy-one",
            "shape.copypaste.copy-data.class",
            "shape.copypaste.controllable.class",
            "shape.copypaste.controllable.get-calculated-form",
            "shape.copypaste.controllable.get-guid",
            "shape.copypaste.controllable.get-current-keyform",
            "shape.copypaste.controllable.get-interpolated-form",
            "shape.copypaste.controllable.get-source",
            "shape.copypaste.controllable-source.get-handler",
            "shape.copypaste.controllable-handler.create-undo-keyform-edit",
            "shape.copypaste.copyable.copy-default",
            "shape.copypaste.form.get-all-point-ref",
            "shape.copypaste.copy-data.weight-list",
            "shape.copypaste.type.art-mesh",
            "shape.copypaste.type.art-path",
            "shape.copypaste.type.warp-deformer",
            "shape.copypaste.type.rotation-deformer",
            "shape.copypaste.v50.blend-paste",
            "shape.copypaste.v50.paste-setting-manager",
            "shape.copypaste.v50.blend-setting.class");

    /** Required selector aliases for Cubism 5.2.00–5.2.03. */
    public static final Set<String> REQUIRED_ALIASES_V5_2 = Set.of(
            "shape.copypaste.util.instance",
            "shape.copypaste.util.copy-one",
            "shape.copypaste.copy-data.class",
            "shape.copypaste.controllable.class",
            "shape.copypaste.controllable.get-calculated-form",
            "shape.copypaste.controllable.get-guid",
            "shape.copypaste.controllable.get-current-keyform",
            "shape.copypaste.controllable.get-interpolated-form",
            "shape.copypaste.controllable.get-source",
            "shape.copypaste.controllable-source.get-handler",
            "shape.copypaste.controllable-handler.create-undo-keyform-edit",
            "shape.copypaste.copyable.copy-default",
            "shape.copypaste.form.get-all-point-ref",
            "shape.copypaste.copy-data.weight-list",
            "shape.copypaste.type.art-mesh",
            "shape.copypaste.type.art-path",
            "shape.copypaste.type.warp-deformer",
            "shape.copypaste.type.rotation-deformer",
            "shape.copypaste.v52.apply-map",
            "shape.copypaste.v52.cache-entry.class",
            "shape.copypaste.v52.cache-entry.ctor",
            "shape.copypaste.v52.paste-setting-dialog.class",
            "shape.copypaste.v52.multi-paste-dialog.class",
            "shape.copypaste.v52.manager.instance",
            "shape.copypaste.v52.manager.get-data",
            "shape.copypaste.v52.state.field");

    /** Required selector aliases for Cubism 5.3.00–5.3.05. */
    public static final Set<String> REQUIRED_ALIASES_V5_3 = Set.of(
            "shape.copypaste.util.instance",
            "shape.copypaste.util.copy-one",
            "shape.copypaste.copy-data.class",
            "shape.copypaste.controllable.class",
            "shape.copypaste.controllable.get-calculated-form",
            "shape.copypaste.controllable.get-guid",
            "shape.copypaste.controllable.get-current-keyform",
            "shape.copypaste.controllable.get-interpolated-form",
            "shape.copypaste.controllable.get-source",
            "shape.copypaste.controllable-source.get-handler",
            "shape.copypaste.controllable-handler.create-undo-keyform-edit",
            "shape.copypaste.copyable.copy-default",
            "shape.copypaste.form.get-all-point-ref",
            "shape.copypaste.copy-data.weight-list",
            "shape.copypaste.type.art-mesh",
            "shape.copypaste.type.art-path",
            "shape.copypaste.type.warp-deformer",
            "shape.copypaste.type.rotation-deformer",
            "shape.copypaste.v52.apply-map",
            "shape.copypaste.v52.cache-entry.class",
            "shape.copypaste.v52.cache-entry.ctor",
            "shape.copypaste.v52.paste-setting-dialog.class",
            "shape.copypaste.v52.multi-paste-dialog.class",
            "shape.copypaste.v52.manager.instance",
            "shape.copypaste.v52.manager.get-data",
            "shape.copypaste.v52.state.field",
            "shape.copypaste.v53.type.part",
            "shape.copypaste.v53.type.alias",
            "shape.copypaste.v53.constraint-paste-dialog.class",
            "shape.copypaste.v53.constraint-set.get-constraints",
            "shape.copypaste.v53.constraint-set.clear",
            "shape.copypaste.v53.constraint-set.remove-all",
            "shape.copypaste.v53.constraint-set.try-add",
            "shape.copypaste.v53.constraint-set.create-undo",
            "shape.copypaste.v53.constraint.get-morph-param",
            "shape.copypaste.v53.constraint.get-constraint-param",
            "shape.copypaste.v53.constraint.get-constraint-value",
            "shape.copypaste.v53.constraint.get-blend-weight");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "shape-copy-paste");
        if (RECORDS_V5_0.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_0, CAPABILITY_IDS, REQUIRED_ALIASES_V5_0);
        }
        if (RECORDS_V5_2.contains(record)) {
            return record.toManifest(ADAPTER_SLICE_ID_V5_2, CAPABILITY_IDS, REQUIRED_ALIASES_V5_2);
        }
        return record.toManifest(ADAPTER_SLICE_ID_V5_3, CAPABILITY_IDS, REQUIRED_ALIASES_V5_3);
    }

    private ShapeCopyPasteVerificationManifest() {}
}
