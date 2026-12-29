package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for exact-version Cubism native main-toolbar providers.
 *
 * <p>Each reviewed Cubism version is declared as its own {@link ReviewedSliceRecord}; every
 * other artifact fails closed.</p>
 */
public final class MainToolbarVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-ui-main-toolbar.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-ui-main-toolbar.json:cubismVersion}";

    /** Reviewed Cubism version string for 5.3.05. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-ui-main-toolbar.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-ui-main-toolbar.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-ui-main-toolbar.json:profileId}");

    /** Verification contract constant {@code RECORD_5_3_05}. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-ui-main-toolbar.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-ui-main-toolbar.json:profileId}");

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

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-ui-main-toolbar.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-ui.main-toolbar";
    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS =
            Set.of(CAPABILITY_ID, dev.turboism.ui.mesh.MeshToolbarSelectorContract.CAPABILITY_ID);
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = java.util.stream.Stream.concat(
                    dev.turboism.ui.mesh.MeshToolbarSelectorContract.REQUIRED_ALIASES.stream(),
                    Set.of(
                            "cubism.ui-main-toolbar.app-controller.class",
                            "cubism.ui-main-toolbar.app-controller.instance",
                            "cubism.ui-main-toolbar.app-controller.main-frame",
                            "cubism.ui-main-toolbar.main-frame.class",
                            "cubism.ui-main-toolbar.main-frame.view",
                            "cubism.ui-main-toolbar.main-frame-view.class",
                            "cubism.ui-main-toolbar.main-frame-view.home-button",
                            "cubism.ui-main-toolbar.main-frame-view.main-container",
                            "cubism.ui-main-toolbar.vbox.create",
                            "cubism.ui-main-toolbar.widget.class",
                            "cubism.ui-main-toolbar.widget.jcomponent",
                            "cubism.ui-main-toolbar.widget.parent",
                            "cubism.ui-main-toolbar.widget.name",
                            "cubism.ui-main-toolbar.widget.set-name",
                            "cubism.ui-main-toolbar.widget.set-tooltip",
                            "cubism.ui-main-toolbar.widget.set-pref-width",
                            "cubism.ui-main-toolbar.widget.set-pref-height",
                            "cubism.ui-main-toolbar.widget.revalidate",
                            "cubism.ui-main-toolbar.widget.repaint",
                            "cubism.ui-main-toolbar.container.class",
                            "cubism.ui-main-toolbar.container.children",
                            "cubism.ui-main-toolbar.container.add",
                            "cubism.ui-main-toolbar.container.remove",
                            "cubism.ui-main-toolbar.icon-button.class",
                            "cubism.ui-main-toolbar.icon-button.create",
                            "cubism.ui-main-toolbar.icon-button.set-rollover-icon",
                            "cubism.ui-main-toolbar.icon.class",
                            "cubism.ui-main-toolbar.icon.create")
                            .stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        return ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "main-toolbar")
                .toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    /**
     * Returns the reviewed admission evidence for an artifact.
     *
     * @param artifact the observed host artifact identity
     * @return evidence carrying the reviewed version, artifact binding, slice and record digest
     * @throws IllegalArgumentException when the artifact is not reviewed for this family
     */
    public static AdmissionEvidence admissionForArtifact(final HostArtifactDigest artifact) {
        final PinnedVerifiedResolverWorkflow.Manifest manifest = forArtifact(artifact);
        return new AdmissionEvidence(
                manifest.cubismVersion(),
                manifest.artifactSize(),
                manifest.artifactSha256(),
                manifest.adapterSliceId());
    }

    /**
     * Reviewed main-toolbar admission evidence for one exact artifact.
     *
     * @param cubismVersion the reviewed Cubism version
     * @param artifactSize the reviewed artifact byte size
     * @param artifactSha256 the reviewed artifact SHA-256
     * @param adapterSliceId the adapter slice identity
     */
    public record AdmissionEvidence(
            String cubismVersion, long artifactSize, String artifactSha256, String adapterSliceId) {}

    private MainToolbarVerificationManifest() {}
}
