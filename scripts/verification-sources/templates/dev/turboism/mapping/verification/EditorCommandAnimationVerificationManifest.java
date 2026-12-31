package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed animation command verification slice.
 *
 * <p>The typed animation creation command replays {@code CAnimation} construction, setup,
 * verification, and workspace opener selectors. Keeping this slice independent isolates
 * animation command verification failures from other command domains.</p>
 */
public final class EditorCommandAnimationVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 =
            "${record:cubism-5.0.00-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 =
            "${record:cubism-5.0.01-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 =
            "${record:cubism-5.0.02-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 =
            "${record:cubism-5.0.03-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 =
            "${record:cubism-5.0.04-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 =
            "${record:cubism-5.0.05-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 =
            "${record:cubism-5.0.06-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-editor-command-animation.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-editor-command-animation.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-command-animation.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-command-animation.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-command-animation.json:profileId}");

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

    /** Adapter slice identifier for animation command selectors. */
    public static final String ADAPTER_SLICE_ID =
            "${record:cubism-5.0.00-editor-command-animation.json:adapterSliceId}";
    /** Capability identifier owned by this verification slice. */
    public static final String CAPABILITY_ID = "cubism.editor-command.animation";
    /** Capability identifiers owned by this verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);
    /** Selector aliases required for animation command execution. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-command.animation.companion",
            "cubism.editor-command.animation.create",
            "cubism.editor-command.animation.setup",
            "cubism.editor-command.animation.verify",
            "cubism.editor-command.animation.opener-instance",
            "cubism.editor-command.animation.open-content",
            "cubism.editor-command.animation.scene-doc.edit-mode",
            "cubism.editor-command.animation.scene-doc.scene-source",
            "cubism.editor-command.animation.scene-doc.movie-info",
            "cubism.editor-command.animation.scene-source.movie-info",
            "cubism.editor-command.animation.scene-source.all-tracks",
            "cubism.editor-command.animation.scene-edit-mode.is-editing",
            "cubism.editor-command.animation.scene-edit-mode.begin-edit",
            "cubism.editor-command.animation.scene-edit-mode.end-edit",
            "cubism.editor-command.animation.movie-info.get-fade-in",
            "cubism.editor-command.animation.movie-info.set-fade-in",
            "cubism.editor-command.animation.movie-info.get-fade-out",
            "cubism.editor-command.animation.movie-info.set-fade-out",
            "cubism.editor-command.animation.model-track.get-lipsync",
            "cubism.editor-command.animation.model-track.set-lipsync",
            "cubism.editor-command.animation.lipsync.set-invert",
            "cubism.editor-command.animation.lipsync.set-relative",
            "cubism.editor-command.animation.scene-doc.mark-dirty",
            "cubism.editor-command.animation.track.get-name",
            "cubism.editor-command.animation.model-track.class",
            "cubism.editor-command.animation.model-track.get-key-param",
            "cubism.editor-command.animation.effect.get-attr-list",
            "cubism.editor-command.animation.attr.get-id",
            "cubism.editor-command.animation.attr.is-editable",
            "cubism.editor-command.animation.attr.get-option-param",
            "cubism.editor-command.animation.attr.set-option-param",
            "cubism.editor-command.animation.attr.option-key-fade-in-msec",
            "cubism.editor-command.animation.attr.option-key-fade-out-msec",
            "cubism.editor-command.animation.id.value",
            "cubism.editor-command.animation.carray-list.create",
            "cubism.editor-command.animation.lipsync.is-invert",
            "cubism.editor-command.animation.lipsync.is-relative",
            "cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids",
            "cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids",
            "cubism.editor-command.animation.group-undo.add-edit",
            "cubism.editor-command.animation.undo-factory.instance",
            "cubism.editor-command.animation.undo-factory.create",
            "cubism.editor-command.animation.sound-track.class",
            "cubism.editor-command.animation.track.get-guid",
            "cubism.editor-command.animation.lipsync.sync-track-guid",
            "cubism.editor-command.animation.lipsync.companion",
            "cubism.editor-command.animation.lipsync.attr-effect-level",
            "cubism.editor-command.animation.lipsync.attr-base",
            "cubism.editor-command.animation.lipsync.attr-scale",
            "cubism.editor-command.animation.lipsync.attr-sound-level",
            "cubism.editor-command.animation.effect.get-attr",
            "cubism.editor-command.animation.attr.get-value",
            "cubism.editor-command.animation.attr.set-value-auto",
            "cubism.editor-command.animation.java-sound-track.class",
            "cubism.editor-command.animation.scene-track.class",
            "cubism.editor-command.animation.java-sound-track.get-sound-level",
            "cubism.editor-command.animation.scene-track.get-sound-level",
            "cubism.editor-command.animation.sound-track.get-start-frame",
            "cubism.editor-command.animation.track.get-start",
            "cubism.editor-command.animation.track.get-end",
            "cubism.editor-command.animation.track.get-mute",
            "cubism.editor-command.animation.track.get-sound-effect",
            "cubism.editor-command.animation.sound-effect.attr-volume",
            "cubism.editor-command.animation.movie-info.get-fps",
            "cubism.editor-command.animation.movie-sound-level.get-level01",
            "cubism.editor-command.animation.progress.class",
            "cubism.editor-command.animation.attr-f.get-value-data",
            "cubism.editor-command.animation.attr-f.get-key-frames",
            "cubism.editor-command.animation.mutable-sequence.class",
            "cubism.editor-command.animation.mutable-sequence.remove-double-value-auto",
            "cubism.editor-command.animation.mutable-sequence.set-double-value-auto",
            "cubism.editor-command.animation.mutable-sequence.get-double-value",
            "cubism.editor-command.animation.mutable-sequence.force-update",
            "cubism.editor-command.animation.lipsync.volume-type-track-output",
            "cubism.editor-command.animation.lipsync.volume-type-sound-source",
            "cubism.editor-command.animation.mutable-sequence.companion",
            "cubism.editor-command.animation.mutable-sequence.optimize-curve",
            "cubism.editor-command.animation.mutable-sequence.create",
            "cubism.editor-command.animation.mutable-sequence.clear",
            "cubism.editor-command.animation.mutable-sequence.points",
            "cubism.editor-command.animation.mutable-sequence.point",
            "cubism.editor-command.animation.mutable-sequence.curve-type",
            "cubism.editor-command.animation.mutable-sequence.set-curve-type",
            "cubism.editor-command.animation.bezier-point.pos",
            "cubism.editor-command.animation.bezier-point.value",
            "cubism.editor-command.animation.bezier-point.prev",
            "cubism.editor-command.animation.bezier-point.next",
            "cubism.editor-command.animation.bezier-ctrl-point.pos",
            "cubism.editor-command.animation.bezier-ctrl-point.value",
            "cubism.editor-command.animation.bezier-ctrl-point.corner",
            "cubism.editor-command.animation.bezier-ctrl-point.set-pos",
            "cubism.editor-command.animation.bezier-ctrl-point.set-value",
            "cubism.editor-command.animation.bezier-ctrl-point.set-corner",
            "cubism.editor-command.animation.simple-undo.create");
    /** Version-gated selector aliases for Cubism 5.3.00+ fade-setting and cross-scene reflect-fade commands. */
    public static final Set<String> FADE_5_3_ALIASES = Set.of(
            "cubism.editor-command.animation.scene-doc.animation-content",
            "cubism.editor-command.animation.animation-content.scene-docs",
            "cubism.editor-command.animation.scene-source.scene-name",
            "cubism.editor-command.animation.scene-source.guid",
            "cubism.editor-command.animation.scene-source.timeline-info",
            "cubism.editor-command.animation.scene-source.get-track-source",
            "cubism.editor-command.animation.scene-edit-mode.selector",
            "cubism.editor-command.animation.track-selector.selected-guids",
            "cubism.editor-command.animation.track-guid.class",
            "cubism.editor-command.animation.live2d-model-track.class",
            "cubism.editor-command.animation.live2d-model-track.model-source-file",
            "cubism.editor-command.animation.timeline-info.active-track",
            "cubism.editor-command.animation.timeline-info.selected-attrs",
            "cubism.editor-command.animation.effect.companion",
            "cubism.editor-command.animation.effect.companion.key-attr-fade-in",
            "cubism.editor-command.animation.effect.companion.key-attr-fade-out");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-command-animation");
        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);
        if (record.cubismVersion().compareTo("5.3.00") >= 0) {
            aliases.addAll(FADE_5_3_ALIASES);
        }
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));
    }

    private EditorCommandAnimationVerificationManifest() {}
}
