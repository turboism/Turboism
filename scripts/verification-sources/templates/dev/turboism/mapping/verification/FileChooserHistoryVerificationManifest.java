package dev.turboism.mapping.verification;

import dev.turboism.internal.ReviewedVersions;
import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism file-chooser history hook selector evidence.
 *
 * <p>Each supported Cubism version (5.0.00 through 5.3.05) is declared as its own
 * {@link ReviewedSliceRecord}; every other artifact fails closed.</p>
 */
public final class FileChooserHistoryVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-file-chooser-history.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_00,
        "${record:cubism-5.0.00-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_00,
        "${record:cubism-5.0.00-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_01,
        "${record:cubism-5.0.01-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_01,
        "${record:cubism-5.0.01-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_02,
        "${record:cubism-5.0.02-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_02,
        "${record:cubism-5.0.02-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_03,
        "${record:cubism-5.0.03-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_03,
        "${record:cubism-5.0.03-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_04,
        "${record:cubism-5.0.04-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_04,
        "${record:cubism-5.0.04-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_05,
        "${record:cubism-5.0.05-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_05,
        "${record:cubism-5.0.05-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_06,
        "${record:cubism-5.0.06-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_0_06,
        "${record:cubism-5.0.06-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_00,
        "${record:cubism-5.1.00-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_1_00,
        "${record:cubism-5.1.00-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_01,
        "${record:cubism-5.1.01-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_1_01,
        "${record:cubism-5.1.01-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_02,
        "${record:cubism-5.1.02-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_1_02,
        "${record:cubism-5.1.02-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_03,
        "${record:cubism-5.1.03-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_1_03,
        "${record:cubism-5.1.03-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_00,
        "${record:cubism-5.2.00-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_2_00,
        "${record:cubism-5.2.00-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_01,
        "${record:cubism-5.2.01-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_2_01,
        "${record:cubism-5.2.01-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_02,
        "${record:cubism-5.2.02-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_2_02,
        "${record:cubism-5.2.02-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_03,
        "${record:cubism-5.2.03-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_2_03,
        "${record:cubism-5.2.03-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_00,
        "${record:cubism-5.3.00-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_00,
        "${record:cubism-5.3.00-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_01,
        "${record:cubism-5.3.01-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_01,
        "${record:cubism-5.3.01-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_02,
        "${record:cubism-5.3.02-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_02,
        "${record:cubism-5.3.02-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_03,
        "${record:cubism-5.3.03-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_03,
        "${record:cubism-5.3.03-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_04,
        "${record:cubism-5.3.04-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_04,
        "${record:cubism-5.3.04-file-chooser-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_05,
        "${record:cubism-5.3.05-file-chooser-history.json:verificationId}",
        CUBISM_VERSION_5_3_05,
        "${record:cubism-5.3.05-file-chooser-history.json:profileId}"
    );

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
        RECORD_5_3_05
    );

    /** Adapter slice identity for the file-chooser history hook family. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.03-file-chooser-history.json:adapterSliceId}";

    /** Capabilities the file-chooser history hook slice exposes. */
    public static final Set<String> CAPABILITY_IDS = Set.of("cubism.file-chooser.history");

    /** Selector aliases every reviewed version must authorise in full. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
        "cubism.file-chooser.dialog.class",
        "cubism.file-chooser.dialog.save-with-options",
        "cubism.file-chooser.dialog.save-generic",
        "cubism.file-chooser.exporter-context.class",
        "cubism.file-chooser.app-export-context.class"
    );

    /**
     * Reviewed exact Cubism versions this file-chooser trust root can serve.
     *
     * @return immutable set of reviewed Cubism version strings
     */
    public static Set<String> reviewedCubismVersions() {
        return ReviewedVersions.since("5.0.00");
    }

    /**
     * Returns whether {@code artifact} has a verified file-chooser history record.
     *
     * @param artifact host artifact digest to check
     * @return {@code true} if the digest matches a verified record
     */
    public static boolean isReviewedArtifact(final HostArtifactDigest artifact) {
        if (artifact == null) {
            return false;
        }
        for (ReviewedSliceRecord record : RECORDS) {
            if (record.artifact().equals(artifact)) {
                return true;
            }
        }
        return false;
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "file-chooser-history")
            .toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private FileChooserHistoryVerificationManifest() {
    }
}
