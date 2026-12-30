package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for exact-version Cubism top-menu providers.
 *
 * <p>Each reviewed Cubism version is declared as its own {@link ReviewedSliceRecord}; every
 * other artifact fails closed.</p>
 */
public final class TopMenuVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-ui-top-menu.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-ui-top-menu.json:cubismVersion}";

    /** Reviewed Cubism version string for 5.3.05. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-ui-top-menu.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-ui-top-menu.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-ui-top-menu.json:profileId}");

    /** Verification contract constant {@code RECORD_5_3_05}. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-ui-top-menu.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-ui-top-menu.json:profileId}");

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
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-ui-top-menu.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-ui.top-menu";
    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.ui-top-menu.app-controller.instance",
            "cubism.ui-top-menu.app-controller.main-frame",
            "cubism.ui-top-menu.main-frame.window",
            "cubism.ui-top-menu.menu.add",
            "cubism.ui-top-menu.menu-bar.add",
            "cubism.ui-top-menu.menu-bar.menus",
            "cubism.ui-top-menu.menu-bar.swing",
            "cubism.ui-top-menu.menu.create",
            "cubism.ui-top-menu.menu-item.create",
            "cubism.ui-top-menu.menu.swing",
            "cubism.editor-command.canvas.begin-edit",
            "cubism.editor-command.canvas.canvas",
            "cubism.editor-command.canvas.companion",
            "cubism.editor-command.canvas.complete-pack",
            "cubism.editor-command.canvas.current-view-context",
            "cubism.editor-command.canvas.doc-size",
            "cubism.editor-command.canvas.edit-mode",
            "cubism.editor-command.canvas.edit-mode-main",
            "cubism.editor-command.canvas.end-edit-default",
            "cubism.editor-command.canvas.form-animation-view",
            "cubism.editor-command.canvas.group-add",
            "cubism.editor-command.canvas.group-undo",
            "cubism.editor-command.canvas.handler",
            "cubism.editor-command.canvas.is-editing",
            "cubism.editor-command.canvas.mark-dirty",
            "cubism.editor-command.canvas.model",
            "cubism.editor-command.canvas.model-source",
            "cubism.editor-command.canvas.modeling-doc",
            "cubism.editor-command.canvas.modeling-view",
            "cubism.editor-command.canvas.notify-size",
            "cubism.editor-command.canvas.pixel-height",
            "cubism.editor-command.canvas.pixel-width",
            "cubism.editor-command.canvas.scale-with-anchor",
            "cubism.editor-command.canvas.scene-doc",
            "cubism.editor-command.canvas.scene-view",
            "cubism.editor-command.canvas.set-pixel-height",
            "cubism.editor-command.canvas.set-pixel-width",
            "cubism.editor-command.canvas.simple-undo",
            "cubism.editor-command.canvas.size-height",
            "cubism.editor-command.canvas.size-width",
            "cubism.editor-command.canvas.undo",
            "cubism.editor-command.canvas.undo-manager",
            "cubism.editor-command.canvas.undo-pos",
            "cubism.editor-command.canvas.vector2",
            "cubism.editor-command.canvas.vector2-zero",
            "cubism.editor-command.config.instance",
            "cubism.editor-command.config.read",
            "cubism.editor-command.config.write",
            "cubism.editor-command.file.save-model",
            "cubism.editor-command.file.save-scene",
            "cubism.editor-command.file.scene-content",
            "cubism.editor-command.file.scene-document",
            "cubism.editor-command.grid.all-view-contexts",
            "cubism.editor-command.grid.color-create",
            "cubism.editor-command.grid.developer-setting",
            "cubism.editor-command.grid.entity",
            "cubism.editor-command.grid.entity-from-draw",
            "cubism.editor-command.grid.get-bold",
            "cubism.editor-command.grid.get-color",
            "cubism.editor-command.grid.get-jcolor",
            "cubism.editor-command.grid.get-spacing",
            "cubism.editor-command.grid.modeling-draw",
            "cubism.editor-command.grid.repaint-default",
            "cubism.editor-command.grid.set-color",
            "cubism.editor-command.grid.set-reset",
            "cubism.editor-command.grid.set-spacing",
            "cubism.editor-command.grid.update-manager",
            "cubism.editor-command.resize.guard",
            "cubism.editor-command.resize.guard-active",
            "cubism.editor-command.resize.guard-current",
            "cubism.editor-command.resize.scale-model",
            "cubism.ui-top-menu.widget.name",
            "cubism.ui-top-menu.widget.repaint",
            "cubism.ui-top-menu.widget.revalidate",
            "cubism.ui-top-menu.widget.set-name",
            "cubism.ui-top-menu.window.menu-bar");

    static final Set<String> PARAM_CONTROLLER_DISPLAY_SETTINGS_ALIASES = Set.of(
            "cubism.editor-command.param-ctrl-display.app-setting-instance",
            "cubism.editor-command.param-ctrl-display.get-tool",
            "cubism.editor-command.param-ctrl-display.get-setting",
            "cubism.editor-command.param-ctrl-display.is-show-marker-name",
            "cubism.editor-command.param-ctrl-display.set-show-marker-name",
            "cubism.editor-command.param-ctrl-display.is-show-marker-target-link",
            "cubism.editor-command.param-ctrl-display.set-show-marker-target-link",
            "cubism.editor-command.param-ctrl-display.is-show-move-area",
            "cubism.editor-command.param-ctrl-display.set-show-move-area",
            "cubism.editor-command.param-ctrl-display.is-show-when-play-scene",
            "cubism.editor-command.param-ctrl-display.set-show-when-play-scene",
            "cubism.editor-command.param-ctrl-display.is-show-when-hide-track",
            "cubism.editor-command.param-ctrl-display.set-show-when-hide-track");

    /**
     * Returns the full set of required top-menu aliases for Cubism 5.2.00 and later, including
     * Parameter Controller display setting selectors.
     *
     * @return immutable set of verified aliases for Cubism 5.2.00+
     */
    public static Set<String> cubism52PlusAliases() {
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(REQUIRED_ALIASES);
        aliases.addAll(PARAM_CONTROLLER_DISPLAY_SETTINGS_ALIASES);
        return Set.copyOf(aliases);
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "top-menu");
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(
                record.cubismVersion().compareTo("5.2.00") >= 0 ? cubism52PlusAliases() : REQUIRED_ALIASES);
        if (record.cubismVersion().compareTo(CUBISM_VERSION_5_3_03) >= 0) {
            aliases.add("cubism.editor-command.file.open-model");
        }
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));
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
     * Reviewed top-menu admission evidence for one exact artifact.
     *
     * @param cubismVersion the reviewed Cubism version
     * @param artifactSize the reviewed artifact byte size
     * @param artifactSha256 the reviewed artifact SHA-256
     * @param adapterSliceId the adapter slice identity
     */
    public record AdmissionEvidence(
            String cubismVersion, long artifactSize, String artifactSha256, String adapterSliceId) {}

    private TopMenuVerificationManifest() {}
}
