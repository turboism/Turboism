package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed modeling-view temporary snapshot verification slice across
 * all 21 reviewed Cubism Editor releases (5.0.00-5.3.05).
 */
public final class ModelingTempSnapshotVerificationManifest {

    /** Adapter slice identifier for modeling-view temporary snapshots. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-modeling-temp-snapshot.json:adapterSliceId}";

    /** Read capability identifier owned by this verification slice. */
    public static final String READ_CAPABILITY_ID = "cubism.modeling-temp-snapshot.read";
    /** Write capability identifier owned by this verification slice. */
    public static final String WRITE_CAPABILITY_ID = "cubism.modeling-temp-snapshot.write";

    /** Capabilities admitted across all 21 reviewed Cubism releases (5.0.00-5.3.05). */
    public static final Set<String> REQUIRED_CAPABILITY_IDS = Set.of(READ_CAPABILITY_ID, WRITE_CAPABILITY_ID);

    /** Reviewed slice record for Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.00-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.00-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.01-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.01-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.02-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.02-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.03-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.03-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.04-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.04-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.05-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.05-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.0.06-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.0.06-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.00-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.00-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.01-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.01-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.02-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.02-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.1.03-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.1.03-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.00-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.00-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.01-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.01-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.02-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.02-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.2.03-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.2.03-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.00-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.00-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.01-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.01-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.02-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.02-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.03-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.03-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.04-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.04-modeling-temp-snapshot.json:profileId}");
    /** Reviewed slice record for Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-modeling-temp-snapshot.json:verificationId}",
            "${record:cubism-5.3.05-modeling-temp-snapshot.json:cubismVersion}",
            "${record:cubism-5.3.05-modeling-temp-snapshot.json:profileId}");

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

    /** Selector aliases required across all 21 reviewed Cubism releases (5.0.00-5.3.05). */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.modeling-temp-snapshot.app-controller.instance",
            "cubism.modeling-temp-snapshot.app-controller.current-view",
            "cubism.modeling-temp-snapshot.modeling-view.class",
            "cubism.modeling-temp-snapshot.view.get-temp-snapshot-data",
            "cubism.modeling-temp-snapshot.data.get-slots",
            "cubism.modeling-temp-snapshot.data.is-save-pending",
            "cubism.modeling-temp-snapshot.data.get-pending-slot",
            "cubism.modeling-temp-snapshot.slot.get-entity",
            "cubism.modeling-temp-snapshot.entity.get-enabled",
            "cubism.modeling-temp-snapshot.manager.instance",
            "cubism.modeling-temp-snapshot.manager.save",
            "cubism.modeling-temp-snapshot.manager.toggle-show");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "modeling-temp-snapshot");
        return record.toManifest(ADAPTER_SLICE_ID, REQUIRED_CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private ModelingTempSnapshotVerificationManifest() {}
}
