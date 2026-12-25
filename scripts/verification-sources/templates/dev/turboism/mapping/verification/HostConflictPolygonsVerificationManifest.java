package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed host conflict-polygon diagnostics verification slice.
 *
 * <p>Cubism Editor introduced native {@code ConflictPolygon} drawable tracking in 5.3.00. Keeping
 * this slice independent of warp-deform acceleration ensures read-only host conflict-polygon
 * diagnostics remain available even when warp-deform optimization is disabled, and fail closed
 * with explicit version-unsupported semantics on Cubism 5.0.00..5.2.03.</p>
 */
public final class HostConflictPolygonsVerificationManifest {

    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-host-conflict-polygons.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-host-conflict-polygons.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-host-conflict-polygons.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-host-conflict-polygons.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-host-conflict-polygons.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-host-conflict-polygons.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-host-conflict-polygons.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-host-conflict-polygons.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-host-conflict-polygons.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-host-conflict-polygons.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-host-conflict-polygons.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-host-conflict-polygons.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-host-conflict-polygons.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS =
            List.of(RECORD_5_3_00, RECORD_5_3_01, RECORD_5_3_02, RECORD_5_3_03, RECORD_5_3_04, RECORD_5_3_05);

    /** Adapter slice identifier for host conflict-polygon diagnostics. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.00-host-conflict-polygons.json:adapterSliceId}";
    /** Read-only capability identifier owned by this verification slice. */
    public static final String CAPABILITY_ID = "cubism.host-conflict-polygons.read";
    /** Read-only capability identifier alias for clarity alongside {@link #CONTROL_CAPABILITY_ID}. */
    public static final String READ_CAPABILITY_ID = CAPABILITY_ID;
    /** Control capability identifier for cache refresh/clear and viewport highlight writes. */
    public static final String CONTROL_CAPABILITY_ID = "cubism.host-conflict-polygons.control";
    /** Capability identifiers owned by this verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of(READ_CAPABILITY_ID, CONTROL_CAPABILITY_ID);
    /** Selector aliases required for read-only conflict-polygon diagnostics and highlight reads. */
    public static final Set<String> READ_REQUIRED_ALIASES = Set.of(
            "cubism.host-conflict-polygons.interface",
            "cubism.host-conflict-polygons.get-calc-count",
            "cubism.host-conflict-polygons.get-vertices",
            "cubism.host-conflict-polygons.highlight-settings.class",
            "cubism.host-conflict-polygons.highlight-settings.instance",
            "cubism.host-conflict-polygons.highlight-settings.is-enabled",
            "cubism.host-conflict-polygons.highlight-settings.get-color");
    /** Selector aliases required for conflict-polygon cache control and viewport highlight writes. */
    public static final Set<String> CONTROL_REQUIRED_ALIASES = Set.of(
            "cubism.host-conflict-polygons.interface",
            "cubism.host-conflict-polygons.update",
            "cubism.host-conflict-polygons.clear",
            "cubism.host-conflict-polygons.highlight-settings.class",
            "cubism.host-conflict-polygons.highlight-settings.instance",
            "cubism.host-conflict-polygons.highlight-settings.set-enabled",
            "cubism.host-conflict-polygons.highlight-settings.set-color");
    /** Selector aliases required for the complete host conflict-polygon verification slice. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.host-conflict-polygons.interface",
            "cubism.host-conflict-polygons.get-calc-count",
            "cubism.host-conflict-polygons.get-vertices",
            "cubism.host-conflict-polygons.update",
            "cubism.host-conflict-polygons.clear",
            "cubism.host-conflict-polygons.highlight-settings.class",
            "cubism.host-conflict-polygons.highlight-settings.instance",
            "cubism.host-conflict-polygons.highlight-settings.is-enabled",
            "cubism.host-conflict-polygons.highlight-settings.set-enabled",
            "cubism.host-conflict-polygons.highlight-settings.get-color",
            "cubism.host-conflict-polygons.highlight-settings.set-color");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "host-conflict-polygons");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private HostConflictPolygonsVerificationManifest() {}
}
