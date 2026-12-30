package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed modeling-view solo mode verification slice across all 21
 * reviewed Cubism Editor releases (5.0.00-5.3.05).
 */
public final class ModelingSoloVerificationManifest {

    /** Adapter slice identifier for modeling-view solo mode. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-modeling-solo.json:adapterSliceId}";

    /** Read capability identifier owned by this verification slice. */
    public static final String READ_CAPABILITY_ID = "cubism.modeling-solo.read";
    /** Write capability identifier owned by this verification slice. */
    public static final String WRITE_CAPABILITY_ID = "cubism.modeling-solo.write";
    /** Display-controls capability identifier available on Cubism 5.3.00+. */
    public static final String DISPLAY_CONTROLS_CAPABILITY_ID = "cubism.modeling-solo.display-controls";

    /** Core capabilities admitted on Cubism 5.0.00-5.2.03. */
    public static final Set<String> CORE_CAPABILITY_IDS = Set.of(READ_CAPABILITY_ID, WRITE_CAPABILITY_ID);
    /** Complete capabilities admitted on Cubism 5.3.00-5.3.05. */
    public static final Set<String> FULL_CAPABILITY_IDS =
            Set.of(READ_CAPABILITY_ID, WRITE_CAPABILITY_ID, DISPLAY_CONTROLS_CAPABILITY_ID);

    /** Reviewed slice record for Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.00-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.00-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.01-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.01-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.02-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.02-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.03-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.03-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.04-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.04-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.05-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.05-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-modeling-solo.json:verificationId}",
            "${record:cubism-5.0.06-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.0.06-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-modeling-solo.json:verificationId}",
            "${record:cubism-5.1.00-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.1.00-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-modeling-solo.json:verificationId}",
            "${record:cubism-5.1.01-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.1.01-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-modeling-solo.json:verificationId}",
            "${record:cubism-5.1.02-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.1.02-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-modeling-solo.json:verificationId}",
            "${record:cubism-5.1.03-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.1.03-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-modeling-solo.json:verificationId}",
            "${record:cubism-5.2.00-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.2.00-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-modeling-solo.json:verificationId}",
            "${record:cubism-5.2.01-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.2.01-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-modeling-solo.json:verificationId}",
            "${record:cubism-5.2.02-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.2.02-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-modeling-solo.json:verificationId}",
            "${record:cubism-5.2.03-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.2.03-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.00-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.00-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.01-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.01-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.02-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.02-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.03-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.03-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.04-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.04-modeling-solo.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-modeling-solo.json:verificationId}",
            "${record:cubism-5.3.05-modeling-solo.json:cubismVersion}",
            "${record:cubism-5.3.05-modeling-solo.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS = List.of(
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

    /** Core selector aliases required across all 21 reviewed Cubism releases (5.0.00-5.3.05). */
    public static final Set<String> CORE_REQUIRED_ALIASES = Set.of(
            "cubism.modeling-solo.app-controller.instance",
            "cubism.modeling-solo.app-controller.current-view",
            "cubism.modeling-solo.modeling-view.class",
            "cubism.modeling-solo.modeling-view.get-model",
            "cubism.modeling-solo.modeling-view.is-solo",
            "cubism.modeling-solo.modeling-view.set-solo",
            "cubism.modeling-solo.modeling-view.get-solo-mask-color",
            "cubism.modeling-solo.modeling-view.set-solo-mask-color",
            "cubism.modeling-solo.modeling-view.get-solo-target-objects",
            "cubism.modeling-solo.modeling-view.update-solo-state",
            "cubism.modeling-solo.model.get-all-objects",
            "cubism.modeling-solo.controllable.get-id",
            "cubism.modeling-solo.controllable.get-source",
            "cubism.modeling-solo.controllable-source.get-temporary-lock-for-solo",
            "cubism.modeling-solo.controllable-source.set-temporary-lock-for-solo",
            "cubism.modeling-solo.id.get-id-string",
            "cubism.modeling-solo.color.ctor-rgba",
            "cubism.modeling-solo.color.get-red",
            "cubism.modeling-solo.color.get-green",
            "cubism.modeling-solo.color.get-blue",
            "cubism.modeling-solo.color.get-alpha");

    /** Additional selector aliases required for Cubism 5.3.00+ solo display controls. */
    public static final Set<String> DISPLAY_CONTROL_ALIASES = Set.of(
            "cubism.modeling-solo.modeling-view.get-enable-apply-opacity",
            "cubism.modeling-solo.modeling-view.set-enable-apply-opacity",
            "cubism.modeling-solo.modeling-view.get-enable-apply-color",
            "cubism.modeling-solo.modeling-view.set-enable-apply-color");

    /** Complete selector aliases required on Cubism 5.3.00+. */
    public static final Set<String> FULL_REQUIRED_ALIASES = Set.of(
            "cubism.modeling-solo.app-controller.instance",
            "cubism.modeling-solo.app-controller.current-view",
            "cubism.modeling-solo.modeling-view.class",
            "cubism.modeling-solo.modeling-view.get-model",
            "cubism.modeling-solo.modeling-view.is-solo",
            "cubism.modeling-solo.modeling-view.set-solo",
            "cubism.modeling-solo.modeling-view.get-solo-mask-color",
            "cubism.modeling-solo.modeling-view.set-solo-mask-color",
            "cubism.modeling-solo.modeling-view.get-solo-target-objects",
            "cubism.modeling-solo.modeling-view.update-solo-state",
            "cubism.modeling-solo.model.get-all-objects",
            "cubism.modeling-solo.controllable.get-id",
            "cubism.modeling-solo.controllable.get-source",
            "cubism.modeling-solo.controllable-source.get-temporary-lock-for-solo",
            "cubism.modeling-solo.controllable-source.set-temporary-lock-for-solo",
            "cubism.modeling-solo.id.get-id-string",
            "cubism.modeling-solo.color.ctor-rgba",
            "cubism.modeling-solo.color.get-red",
            "cubism.modeling-solo.color.get-green",
            "cubism.modeling-solo.color.get-blue",
            "cubism.modeling-solo.color.get-alpha",
            "cubism.modeling-solo.modeling-view.get-enable-apply-opacity",
            "cubism.modeling-solo.modeling-view.set-enable-apply-opacity",
            "cubism.modeling-solo.modeling-view.get-enable-apply-color",
            "cubism.modeling-solo.modeling-view.set-enable-apply-color");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "modeling-solo");
        final boolean hasDisplayControls = record.cubismVersion().startsWith("5.3.");
        return record.toManifest(
                ADAPTER_SLICE_ID,
                hasDisplayControls ? FULL_CAPABILITY_IDS : CORE_CAPABILITY_IDS,
                hasDisplayControls ? FULL_REQUIRED_ALIASES : CORE_REQUIRED_ALIASES);
    }

    private ModelingSoloVerificationManifest() {}
}
