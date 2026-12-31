package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism modeling-view temporary snapshot selectors
 * across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05).
 */
public final class TempSnapshotVerificationManifest {

    /** Adapter slice identifier across all reviewed Cubism 5 releases. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-temp-snapshot.json:adapterSliceId}";

    /** Capability admitted across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05). */
    public static final String CAPABILITY_MODELING_VIEW = "cubism.temp-snapshot.modeling-view";

    /** Capabilities admitted across all 21 reviewed Cubism Editor releases. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_MODELING_VIEW);

    /** Reviewed slice record for Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.00-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.00-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.01-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.01-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.02-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.02-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.03-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.03-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.04-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.04-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.05-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.05-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.06-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.06-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.00-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.00-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.01-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.01-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.02-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.02-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.03-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.03-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.00-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.00-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.01-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.01-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.02-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.02-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.03-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.03-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.00-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.00-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.01-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.01-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.02-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.02-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.03-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.03-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.04-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.04-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.05-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.05-temp-snapshot.json:profileId}");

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

    /** Required selector aliases across all 21 reviewed Cubism Editor releases. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.temp-snapshot.app-controller.instance",
            "cubism.temp-snapshot.app-controller.current-view-context",
            "cubism.temp-snapshot.modeling-view.class",
            "cubism.temp-snapshot.view-context.get-data",
            "cubism.temp-snapshot.controller.class",
            "cubism.temp-snapshot.controller.instance",
            "cubism.temp-snapshot.controller.save",
            "cubism.temp-snapshot.controller.toggle-show",
            "cubism.temp-snapshot.data.class",
            "cubism.temp-snapshot.data.get-slots",
            "cubism.temp-snapshot.data.is-save-requested",
            "cubism.temp-snapshot.data.get-requested-slot",
            "cubism.temp-snapshot.slot-entry.class",
            "cubism.temp-snapshot.slot-entry.get-image-entity",
            "cubism.temp-snapshot.slot-entry.get-texture",
            "cubism.temp-snapshot.entity.get-enabled",
            "cubism.temp-snapshot.entity.set-enabled");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(ALL_RECORDS, artifact, "temp-snapshot");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private TempSnapshotVerificationManifest() {}
}
