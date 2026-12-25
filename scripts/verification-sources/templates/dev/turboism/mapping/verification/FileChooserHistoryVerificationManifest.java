package dev.turboism.mapping.verification;

import dev.turboism.internal.ReviewedVersions;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Runtime-owned allowlist for the reviewed file-chooser history hook evidence.
 *
 * <p>All admitted Cubism Editor builds are declared symmetrically as {@link ReviewedSliceRecord}
 * data; any unreviewed artifact or version fails closed.</p>
 */
public final class FileChooserHistoryVerificationManifest {

    /** Adapter slice the file-chooser history records prove. */
    public static final String ADAPTER_SLICE_ID = "adapter.cubism.file-chooser-history";

    /** The single capability the reviewed records admit. */
    public static final String CAPABILITY_ID = "cubism.file-chooser.history";

    /** Every capability the family admits. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);

    /** Selector aliases verified across every reviewed Cubism Editor generation. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.file-chooser.dialog.class",
            "cubism.file-chooser.dialog.save-typed",
            "cubism.file-chooser.dialog.save-generic",
            "cubism.file-chooser.export-context.exporter",
            "cubism.file-chooser.export-context.app-controller");

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 =
            "${record:cubism-5.0.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 =
            "${record:cubism-5.0.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 =
            "${record:cubism-5.0.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 =
            "${record:cubism-5.0.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 =
            "${record:cubism-5.0.04-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 =
            "${record:cubism-5.0.05-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 =
            "${record:cubism-5.0.06-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-file-chooser-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-file-chooser-history.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-file-chooser-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-file-chooser-history.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-file-chooser-history.json:profileId}");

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

    /**
     * Returns the reviewed Cubism versions admitted for file-chooser history.
     *
     * @return immutable set of exact reviewed version strings
     */
    public static Set<String> reviewedCubismVersions() {
        return ReviewedVersions.since("5.0.00");
    }

    /**
     * Returns the reviewed Cubism version admitted for an observed host artifact, if any.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the reviewed Cubism version string, or empty when the artifact is not admitted
     */
    public static Optional<String> versionForArtifact(final HostArtifactDigest artifact) {
        if (artifact == null) {
            return Optional.empty();
        }
        return RECORDS.stream()
                .filter(record -> record.artifact().equals(artifact))
                .map(ReviewedSliceRecord::cubismVersion)
                .findFirst();
    }

    /**
     * Authorizes the complete file-chooser history slice for an exact reviewed Cubism version.
     *
     * @param resolver the resolver to test, may be null
     * @return {@code true} only when the resolver reports one reviewed version and authorizes
     *     the full slice, capability, and alias set
     */
    public static boolean authorizes(final VerifiedMemberResolver resolver) {
        if (resolver == null) {
            return false;
        }
        final boolean reviewedVersion = reviewedCubismVersions().stream()
                .anyMatch(resolver::isAdmittedCubismVersion);
        return reviewedVersion && resolver.authorizes(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "file-chooser-history");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private FileChooserHistoryVerificationManifest() {}
}
