package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Wave 2/3 extended parameterized command verification slice.
 *
 * <p>Keeping this slice independent from {@link EditorCommandModelingVerificationManifest} ensures
 * that any selector drift in Wave 2/3 commands fails closed only for extended commands without
 * affecting the existing verified command domains.</p>
 */
public final class EditorCommandExtendedVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 =
            "${record:cubism-5.0.00-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 =
            "${record:cubism-5.0.01-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 =
            "${record:cubism-5.0.02-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 =
            "${record:cubism-5.0.03-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 =
            "${record:cubism-5.0.04-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 =
            "${record:cubism-5.0.05-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 =
            "${record:cubism-5.0.06-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-editor-command-extended.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-editor-command-extended.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-command-extended.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-command-extended.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-command-extended.json:profileId}");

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

    /** Adapter slice identifier for extended parameterized command selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-editor-command-extended.json:adapterSliceId}";
    /** Capability identifier owned by this verification slice. */
    public static final String CAPABILITY_ID = "cubism.editor-command.extended";
    /** Capability identifiers owned by this verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);
    /** Baseline selector aliases required across all 21 reviewed Cubism 5.0–5.3 releases. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-command.extended.blend-shape",
            "cubism.editor-command.extended.convert-id-model",
            "cubism.editor-command.extended.main-frame.view-ctrl",
            "cubism.editor-command.extended.validate-deformer-dialog",
            "cubism.editor-command.extended.validate-parameter-mapping-dialog",
            "cubism.editor-command.extended.texture-atlas.get-name",
            "cubism.editor-command.extended.texture-atlas.set-name",
            "cubism.editor-command.extended.texture-atlas.get-width",
            "cubism.editor-command.extended.texture-atlas.set-width",
            "cubism.editor-command.extended.texture-atlas.get-height",
            "cubism.editor-command.extended.texture-atlas.set-height",
            "cubism.editor-command.extended.texture-atlas.get-lock-cached-atlas-image",
            "cubism.editor-command.extended.texture-atlas.set-lock-cached-atlas-image",
            "cubism.editor-command.extended.texture-atlas.set-dirty-cached-atlas-image",
            "cubism.editor-command.extended.texture-atlas.update-texture",
            "cubism.editor-command.extended.texture-atlas.setup-cache-image",
            "cubism.editor-command.extended.editor-texture.companion",
            "cubism.editor-command.extended.editor-texture.create-atlas",
            "cubism.editor-command.extended.editor-texture.auto-insert-visible",
            "cubism.editor-command.extended.editor-texture.layout-setting.ctor",
            "cubism.editor-command.extended.editor-texture.layout-setting.get-auto-layout",
            "cubism.editor-command.extended.texture-atlas.undo-create",
            "cubism.editor-command.extended.simple-undoable.force-redo",
            "cubism.editor-command.extended.undoable.add-listener",
            "cubism.editor-command.extended.undo-listener.class",
            "cubism.editor-command.extended.texture-manager.change-input-to-atlas",
            "cubism.editor-command.extended.texture-manager.change-input-to-model-image",
            "cubism.editor-command.extended.texture-manager.reinit-input",
            "cubism.editor-command.extended.texture-manager.remove-all-texture-atlas",
            "cubism.editor-command.extended.complete-pack.repaint-canvas",
            "cubism.editor-command.extended.parameter.get-name",
            "cubism.editor-command.extended.parameter.set-name",
            "cubism.editor-command.extended.parameter.get-min",
            "cubism.editor-command.extended.parameter.set-min",
            "cubism.editor-command.extended.parameter.get-default",
            "cubism.editor-command.extended.parameter.set-default",
            "cubism.editor-command.extended.parameter.get-max",
            "cubism.editor-command.extended.parameter.set-max",
            "cubism.editor-command.extended.parameter.is-repeat",
            "cubism.editor-command.extended.parameter.set-repeat",
            "cubism.editor-command.extended.parameter.get-decimal-places",
            "cubism.editor-command.extended.parameter.set-decimal-places",
            "cubism.editor-command.extended.parameter.get-description",
            "cubism.editor-command.extended.parameter.set-description",
            "cubism.editor-command.extended.parameter-group.get-name",
            "cubism.editor-command.extended.parameter-group.set-name",
            "cubism.editor-command.extended.parameter-group.get-description",
            "cubism.editor-command.extended.parameter-group.set-description",
            "cubism.editor-command.extended.morph-constraint-set.clear",
            "cubism.editor-command.extended.model-source.get-viewer-setting",
            "cubism.editor-command.extended.model-source.get-all-parameters",
            "cubism.editor-command.extended.viewer-setting.reorganize",
            "cubism.editor-command.extended.viewer-setting.get-track-cursor-settings",
            "cubism.editor-command.extended.track-cursor-setting.get-guid",
            "cubism.editor-command.extended.track-cursor-setting.get-value",
            "cubism.editor-command.extended.track-cursor-setting.get-weight",
            "cubism.editor-command.extended.app-setting.instance",
            "cubism.editor-command.extended.app-setting.animation",
            "cubism.editor-command.extended.animation-setting.parameter-bookmark",
            "cubism.editor-command.extended.bookmark.get-window-position-recall",
            "cubism.editor-command.extended.bookmark.set-window-position-recall",
            "cubism.editor-command.extended.bookmark.get-default-lock-pin",
            "cubism.editor-command.extended.bookmark.set-default-lock-pin",
            "cubism.editor-command.extended.bookmark.get-label-copy-with-track",
            "cubism.editor-command.extended.bookmark.set-label-copy-with-track",
            "cubism.editor-command.extended.bookmark.get-window-opacity",
            "cubism.editor-command.extended.bookmark.set-window-opacity",
            "cubism.editor-command.extended.bookmark.get-label-opacity",
            "cubism.editor-command.extended.bookmark.set-label-opacity",
            "cubism.editor-command.extended.bookmark.get-label-size-effect",
            "cubism.editor-command.extended.bookmark.set-label-size-effect",
            "cubism.editor-command.extended.bookmark.get-hide-label",
            "cubism.editor-command.extended.bookmark.set-hide-label",
            "cubism.editor-command.extended.modeling-statistics.set-auto-update",
            "cubism.editor-command.extended.id.get-id-string",
            "cubism.editor-command.extended.model-source.get-parameter-group-set",
            "cubism.editor-command.extended.parameter.get-guid",
            "cubism.editor-command.extended.parameter.get-id",
            "cubism.editor-command.extended.parameter-controllable-source.class",
            "cubism.editor-command.extended.parameter-controllable-source.get-morph-target-set",
            "cubism.editor-command.extended.parameter-group-set.get-groups",
            "cubism.editor-command.extended.parameter-group.get-id",
            "cubism.editor-command.extended.morph-target-set.get-constraint-set",
            "cubism.editor-command.extended.morph-constraint-set.try-add",
            "cubism.editor-command.extended.morph-constraint-set.find",
            "cubism.editor-command.extended.morph-constraint-set.remove",
            "cubism.editor-command.extended.convert-id-model.instance",
            "cubism.editor-command.extended.model-source.get-texture-manager",
            "cubism.editor-command.extended.texture-manager.get-texture-atlases",
            "cubism.editor-command.extended.texture-atlas.class",
            "cubism.editor-command.extended.id-converter.engine.instance",
            "cubism.editor-command.extended.id-converter.engine.convert-to-21",
            "cubism.editor-command.extended.id-converter.engine.convert-to-30",
            "cubism.editor-command.extended.model-source.get-all-parts",
            "cubism.editor-command.extended.model-source.get-all-deformers",
            "cubism.editor-command.extended.model-source.get-all-art-meshes",
            "cubism.editor-command.extended.model-source.get-all-art-paths",
            "cubism.editor-command.extended.model-source.get-handler",
            "cubism.editor-command.extended.model-source.update-instances",
            "cubism.editor-command.extended.model-handler.create-unique-id",
            "cubism.editor-command.extended.id-map.ctor",
            "cubism.editor-command.extended.id-map.register",
            "cubism.editor-command.extended.parameter.set-id",
            "cubism.editor-command.extended.parameter-id.ctor",
            "cubism.editor-command.extended.part.get-id",
            "cubism.editor-command.extended.part.set-id",
            "cubism.editor-command.extended.part-id.ctor",
            "cubism.editor-command.extended.deformer.get-id",
            "cubism.editor-command.extended.deformer.set-id",
            "cubism.editor-command.extended.deformer-id.ctor",
            "cubism.editor-command.extended.drawable.get-id",
            "cubism.editor-command.extended.drawable.set-id",
            "cubism.editor-command.extended.drawable-id.ctor",
            "cubism.editor-command.extended.parameter-group.set-id",
            "cubism.editor-command.extended.parameter-group-id.ctor",
            "cubism.editor-command.extended.view-context.get-complete-pack",
            "cubism.editor-command.extended.complete-pack.get-update-manager",
            "cubism.editor-command.extended.update-manager.update-part",
            "cubism.editor-command.extended.update-manager.update-deformer",
            "cubism.editor-command.extended.update-manager.update-parameter",
            "cubism.editor-command.extended.app-ctrl.show-viewer",
            "cubism.editor-command.extended.controllable.get-guid",
            "cubism.editor-command.extended.controllable.get-id",
            "cubism.editor-command.extended.model.get-object",
            "cubism.editor-command.extended.controllable-instance.get-current-keyform",
            "cubism.editor-command.extended.controllable-instance.get-calculated-form",
            "cubism.editor-command.extended.form.interpolate",
            "cubism.editor-command.extended.form.get-all-point-ref",
            "cubism.editor-command.extended.point-ref.get-pos",
            "cubism.editor-command.extended.vector2.get-x",
            "cubism.editor-command.extended.vector2.get-y",
            "cubism.editor-command.extended.rotation-deformer-form.class",
            "cubism.editor-command.extended.rotation-deformer-form.get-origin-x",
            "cubism.editor-command.extended.rotation-deformer-form.set-origin-x",
            "cubism.editor-command.extended.rotation-deformer-form.get-origin-y",
            "cubism.editor-command.extended.rotation-deformer-form.set-origin-y",
            "cubism.editor-command.extended.rotation-deformer-form.get-angle",
            "cubism.editor-command.extended.rotation-deformer-form.set-angle",
            "cubism.editor-command.extended.rotation-deformer-form.get-scale",
            "cubism.editor-command.extended.rotation-deformer-form.set-scale",
            "cubism.editor-command.extended.rotation-deformer-form.is-reflect-x",
            "cubism.editor-command.extended.rotation-deformer-form.set-reflect-x",
            "cubism.editor-command.extended.rotation-deformer-form.is-reflect-y",
            "cubism.editor-command.extended.rotation-deformer-form.set-reflect-y",
            "cubism.editor-command.extended.drawable-form.class",
            "cubism.editor-command.extended.drawable-form.get-draw-order",
            "cubism.editor-command.extended.drawable-form.set-draw-order",
            "cubism.editor-command.extended.drawable-form.get-opacity",
            "cubism.editor-command.extended.drawable-form.set-opacity",
            "cubism.editor-command.extended.drawable-form.get-multiply-color",
            "cubism.editor-command.extended.drawable-form.set-multiply-color",
            "cubism.editor-command.extended.drawable-form.get-screen-color",
            "cubism.editor-command.extended.drawable-form.set-screen-color",
            "cubism.editor-command.extended.deformer-form.class",
            "cubism.editor-command.extended.deformer-form.get-opacity",
            "cubism.editor-command.extended.deformer-form.set-opacity",
            "cubism.editor-command.extended.deformer-form.get-multiply-color",
            "cubism.editor-command.extended.deformer-form.set-multiply-color",
            "cubism.editor-command.extended.deformer-form.get-screen-color",
            "cubism.editor-command.extended.deformer-form.set-screen-color",
            "cubism.editor-command.extended.glue-form.class",
            "cubism.editor-command.extended.glue-form.get-intensity",
            "cubism.editor-command.extended.glue-form.set-intensity",
            "cubism.editor-command.extended.part-form.class",
            "cubism.editor-command.extended.part-form.get-draw-order",
            "cubism.editor-command.extended.part-form.set-draw-order",
            "cubism.editor-command.extended.float-color.get-r",
            "cubism.editor-command.extended.float-color.get-g",
            "cubism.editor-command.extended.float-color.get-b",
            "cubism.editor-command.extended.float-color.get-a",
            "cubism.editor-command.extended.float-color.set-rgba",
            "cubism.editor-command.extended.point-ref.move-to-on-local",
            "cubism.editor-command.extended.vector2.ctor",
            "cubism.editor-command.extended.complete-pack.get-clipboard",
            "cubism.editor-command.extended.clipboard-transferable.class",
            "cubism.editor-command.extended.clipboard-transferable.get-flavor",
            "cubism.editor-command.extended.clipboard-transferable.get-data",
            "cubism.editor-command.extended.clipboard-blend-shape.class",
            "cubism.editor-command.extended.clipboard-blend-shape.get-copy-data-list",
            "cubism.editor-command.extended.shape-copy-data.class",
            "cubism.editor-command.extended.shape-copy-data.get-guid",
            "cubism.editor-command.extended.shape-copy-data.is-compatible",
            "cubism.editor-command.extended.copy-paste.util-instance",
            "cubism.editor-command.extended.controllable-instance.get-interpolated-form",
            "cubism.editor-command.extended.copyable.copy-default",
            "cubism.editor-command.extended.form.property-enum",
            "cubism.editor-command.extended.form.apply-blending",
            "cubism.editor-command.extended.model-handler.validate-id",
            "cubism.editor-command.extended.model-handler.get-id-map",
            "cubism.editor-command.extended.model-handler.id-check-ok",
            "cubism.editor-command.extended.model-source.update-param-instance",
            "cubism.editor-command.extended.morph-target-utils.instance",
            "cubism.editor-command.extended.morph-target-utils.is-supported",
            "cubism.editor-command.extended.morph-target-parameter-utils.instance",
            "cubism.editor-command.extended.morph-target-parameter-utils.has-morph-target",
            "cubism.editor-command.extended.morph-constraint-set.create-undo-default",
            "cubism.editor-command.extended.morph-constraint-set.remove-entry",
            "cubism.editor-command.extended.morph-constraint.get-constraint-parameter-value",
            "cubism.editor-command.extended.morph-constraint.get-blend-weight",
            "cubism.editor-command.extended.editor-texture.auto-insert-all",
            "cubism.editor-command.extended.editor-texture.auto-insert-none",
            "cubism.editor-command.extended.atlas-auto-layout.set-margin",
            "cubism.editor-command.extended.atlas-auto-layout.set-allow-rotation",
            "cubism.editor-command.extended.atlas-auto-layout.set-use-model-image-bounds",
            "cubism.editor-command.extended.atlas-auto-layout.set-scale",
            "cubism.editor-command.extended.atlas-auto-layout.undo-manager.ctor",
            "cubism.editor-command.extended.atlas-auto-layout.page-state.ctor",
            "cubism.editor-command.extended.atlas-auto-layout.page-state.get-container",
            "cubism.editor-command.extended.atlas-auto-layout.target.ctor",
            "cubism.editor-command.extended.atlas-auto-layout.target.get-items",
            "cubism.editor-command.extended.atlas-auto-layout.item.ctor",
            "cubism.editor-command.extended.atlas-auto-layout.engine.ctor",
            "cubism.editor-command.extended.atlas-auto-layout.engine.execute",
            "cubism.editor-command.extended.atlas-auto-layout.cancel-flag.ctor",
            "cubism.editor-command.extended.texture-atlas.get-model-images",
            "cubism.editor-command.extended.model-image-entry.get-model-image",
            "cubism.editor-command.extended.model-image-entry.setup-transform",
            "cubism.editor-command.extended.edit-layer-model-image.ctor",
            "cubism.editor-command.extended.edit-layer-model-image.set-atlas",
            "cubism.editor-command.extended.edit-layer-model-image.set-entry",
            "cubism.editor-command.extended.edit-layer-model-image.set-model-image",
            "cubism.editor-command.extended.container-layer.add-child",
            "cubism.editor-command.extended.layer-ref.get-transform-to-parent",
            "cubism.editor-command.extended.caffine.ctor-awt");
    /** Version-gated selector aliases for AutoYure (Cubism 5.1.00+). */
    public static final Set<String> AUTO_YURE_ALIASES = Set.of(
            "cubism.editor-command.extended.auto-yure-config",
            "cubism.editor-command.extended.warp-deformer.class",
            "cubism.editor-command.extended.yure-deform-config.ctor",
            "cubism.editor-command.extended.yure-root-direction.value-of",
            "cubism.editor-command.extended.auto-yure-config.ctor",
            "cubism.editor-command.extended.auto-yure-config.is-sync-left-right",
            "cubism.editor-command.extended.auto-yure-config.get-root-direction",
            "cubism.editor-command.extended.auto-yure-config.is-flip",
            "cubism.editor-command.extended.auto-yure-extension.class",
            "cubism.editor-command.extended.auto-yure-extension.ctor",
            "cubism.editor-command.extended.auto-yure-extension.add-config",
            "cubism.editor-command.extended.auto-yure-extension.get-config",
            "cubism.editor-command.extended.controllable.get-extensions",
            "cubism.editor-command.extended.controllable.add-extension");
    /** Version-gated selector aliases for MultiPasteShape dialog toggle (Cubism 5.2.00+). */
    public static final Set<String> MULTI_PASTE_SHAPE_ALIASES = Set.of(
            "cubism.editor-command.extended.multi-paste-shape.instance",
            "cubism.editor-command.extended.multi-paste-shape.get-enabled",
            "cubism.editor-command.extended.multi-paste-shape.set-enabled");
    /** Version-gated selector aliases for paste-blend settings (Cubism 5.0.00–5.1.03). */
    public static final Set<String> PASTE_BLEND_V50_ALIASES = Set.of(
            "cubism.editor-command.extended.paste-blend.v50.setting-class",
            "cubism.editor-command.extended.paste-blend.v50.setting-ctor",
            "cubism.editor-command.extended.paste-blend.v50.setting-load",
            "cubism.editor-command.extended.paste-blend.v50.setting-save",
            "cubism.editor-command.extended.paste-blend.v50.get-blend-setting",
            "cubism.editor-command.extended.paste-blend.v50.get-weight100",
            "cubism.editor-command.extended.paste-blend.v50.set-weight100");
    /** Version-gated selector aliases for paste-blend settings (Cubism 5.2.00–5.3.05). */
    public static final Set<String> PASTE_BLEND_V52_ALIASES = Set.of(
            "cubism.editor-command.extended.paste-blend.v52.manager-instance",
            "cubism.editor-command.extended.paste-blend.v52.manager-get-data",
            "cubism.editor-command.extended.paste-blend.v52.data-get-weight",
            "cubism.editor-command.extended.paste-blend.v52.data-set-weight",
            "cubism.editor-command.extended.paste-blend.v52.data-get-overwrite",
            "cubism.editor-command.extended.paste-blend.v52.data-set-overwrite",
            "cubism.editor-command.extended.paste-blend.v52.state-field",
            "cubism.editor-command.extended.paste-blend.v52.state-get-weight",
            "cubism.editor-command.extended.paste-blend.v52.state-set-weight",
            "cubism.editor-command.extended.paste-blend.v52.state-get-flag",
            "cubism.editor-command.extended.paste-blend.v52.state-set-flag");
    /** Version-gated selector aliases for native clipboard blend-shape (Cubism 5.0.00–5.1.03). */
    public static final Set<String> BLEND_SHAPE_V50_ALIASES = Set.of(
            "cubism.editor-command.extended.copy-paste.v50.blend-shape-entry",
            "cubism.editor-command.extended.copy-paste.v50.blend-paste",
            "cubism.editor-command.extended.shape-copy-data.v50.set-dst-cache",
            "cubism.editor-command.extended.shape-copy-data.v50.set-dst-backup");
    /** Version-gated selector aliases for native clipboard blend-shape (Cubism 5.2.00–5.3.05). */
    public static final Set<String> BLEND_SHAPE_V52_ALIASES = Set.of(
            "cubism.editor-command.extended.copy-paste.v52.blend-shape-entry",
            "cubism.editor-command.extended.copy-paste.v52.apply-map",
            "cubism.editor-command.extended.copy-paste.v52.cache-entry-ctor");
    /** Version-gated selector aliases for CPartForm offscreen and CAliasForm properties (Cubism 5.3.00+). */
    public static final Set<String> FORM_SNAPSHOT_V53_ALIASES = Set.of(
            "cubism.editor-command.extended.part-form.get-opacity",
            "cubism.editor-command.extended.part-form.set-opacity",
            "cubism.editor-command.extended.part-form.get-multiply-color",
            "cubism.editor-command.extended.part-form.get-screen-color",
            "cubism.editor-command.extended.alias-form.class",
            "cubism.editor-command.extended.alias-form.get-draw-order",
            "cubism.editor-command.extended.alias-form.set-draw-order",
            "cubism.editor-command.extended.alias-form.get-opacity",
            "cubism.editor-command.extended.alias-form.set-opacity",
            "cubism.editor-command.extended.alias-form.get-multiply-color",
            "cubism.editor-command.extended.alias-form.get-screen-color");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-command-extended");
        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);
        if (record.cubismVersion().compareTo("5.1.00") >= 0) {
            aliases.addAll(AUTO_YURE_ALIASES);
        }
        if (record.cubismVersion().compareTo("5.2.00") >= 0) {
            aliases.addAll(MULTI_PASTE_SHAPE_ALIASES);
            aliases.addAll(PASTE_BLEND_V52_ALIASES);
            aliases.addAll(BLEND_SHAPE_V52_ALIASES);
        } else {
            aliases.addAll(PASTE_BLEND_V50_ALIASES);
            aliases.addAll(BLEND_SHAPE_V50_ALIASES);
        }
        if (record.cubismVersion().compareTo("5.3.00") >= 0) {
            aliases.addAll(FORM_SNAPSHOT_V53_ALIASES);
        }
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));
    }

    private EditorCommandExtendedVerificationManifest() {}
}
