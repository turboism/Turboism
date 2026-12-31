package dev.turboism.mapping.verification;

import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed modeling command verification slice.
 *
 * <p>The typed modeling reflection command replays {@code CModelingEditMode_Main.reflect},
 * selection readback, and inspector refresh selectors. Keeping this slice independent ensures
 * any host mismatch fails only modeling transform commands instead of unrelated command domains.</p>
 */
public final class EditorCommandModelingVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 =
            "${record:cubism-5.0.00-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 =
            "${record:cubism-5.0.01-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 =
            "${record:cubism-5.0.02-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 =
            "${record:cubism-5.0.03-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 =
            "${record:cubism-5.0.04-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 =
            "${record:cubism-5.0.05-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 =
            "${record:cubism-5.0.06-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-editor-command-modeling.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-editor-command-modeling.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-command-modeling.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-command-modeling.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-command-modeling.json:profileId}");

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

    /** Adapter slice identifier for modeling command selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.0.00-editor-command-modeling.json:adapterSliceId}";
    /** Capability identifier owned by this verification slice. */
    public static final String CAPABILITY_ID = "cubism.editor-command.modeling";
    /** Capability identifiers owned by this verification slice. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_ID);
    /** Selector aliases required for modeling command execution. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-command.modeling.edit-mode",
            "cubism.editor-command.modeling.selector",
            "cubism.editor-command.modeling.selected-objects",
            "cubism.editor-command.modeling.update-manager",
            "cubism.editor-command.modeling.update-inspector",
            "cubism.editor-command.modeling.reflect",
            "cubism.editor-command.modeling.reflect-axis.horizontal",
            "cubism.editor-command.modeling.reflect-axis.vertical",
            "cubism.editor-command.modeling.reflect-axis.both",
            "cubism.editor-command.modeling.edit-mode.is-editing",
            "cubism.editor-command.modeling.edit-mode.begin-edit",
            "cubism.editor-command.modeling.edit-mode.end-edit",
            "cubism.editor-command.modeling.art-mesh.keyforms",
            "cubism.editor-command.modeling.drawable-form.get-draw-order",
            "cubism.editor-command.modeling.drawable-form.set-draw-order",
            "cubism.editor-command.modeling.drawable-form.get-opacity",
            "cubism.editor-command.modeling.drawable-form.set-opacity",
            "cubism.editor-command.modeling.controllable.keyform-grid",
            "cubism.editor-command.modeling.controllable.keyforms",
            "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter",
            "cubism.editor-command.modeling.keyform-grid.contains-parameter",
            "cubism.editor-command.modeling.mesh-generator.setting",
            "cubism.editor-command.modeling.mesh-generator.set-outer-density",
            "cubism.editor-command.modeling.mesh-generator.set-inner-density",
            "cubism.editor-command.modeling.mesh-generator.set-margin",
            "cubism.editor-command.modeling.mesh-generator.set-inner-margin",
            "cubism.editor-command.modeling.mesh-generator.set-min-margin",
            "cubism.editor-command.modeling.mesh-generator.set-density-scale",
            "cubism.editor-command.modeling.mesh-generator.set-min-bounds-pt",
            "cubism.editor-command.modeling.mesh-generator.set-threshold-alpha",
            "cubism.editor-command.modeling.mesh-generator.update-mesh",
            "cubism.editor-command.modeling.auto-blend.instance",
            "cubism.editor-command.modeling.auto-blend.setup-edit-data",
            "cubism.editor-command.modeling.auto-blend.apply-4-corner",
            "cubism.editor-command.modeling.extended-interp.instance",
            "cubism.editor-command.modeling.extended-interp.apply",
            "cubism.editor-command.modeling.extended-interp.type.linear",
            "cubism.editor-command.modeling.extended-interp.type.ellipse",
            "cubism.editor-command.modeling.extended-interp.type.sns-curve",
            "cubism.editor-command.modeling.param-utils.instance",
            "cubism.editor-command.modeling.param-utils.add-for-rotation-deformer",
            "cubism.editor-command.modeling.parameter.guid",
            "cubism.editor-command.modeling.parameter.id",
            "cubism.editor-command.modeling.parameter.is-repeat",
            "cubism.editor-command.modeling.art-mesh-form.all-point-ref",
            "cubism.editor-command.modeling.model-source.all-parameters",
            "cubism.editor-command.modeling.id.string",
            "cubism.editor-command.modeling.auto-blend.setting.ctor",
            "cubism.editor-command.modeling.auto-blend.setting.param-group",
            "cubism.editor-command.modeling.auto-blend.param-group.param1",
            "cubism.editor-command.modeling.auto-blend.param-group.param2",
            "cubism.editor-command.modeling.auto-blend.param-selection.set",
            "cubism.editor-command.modeling.auto-blend.setting.option-group",
            "cubism.editor-command.modeling.auto-blend.option-group.set-target-type",
            "cubism.editor-command.modeling.auto-blend.target-type.all-drawable",
            "cubism.editor-command.modeling.auto-blend.target-type.all-deformer",
            "cubism.editor-command.modeling.auto-blend.target-type.selected-object",
            "cubism.editor-command.modeling.auto-blend.setting.target-key-group",
            "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left",
            "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right",
            "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left",
            "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right",
            "cubism.editor-command.modeling.reflection.instance",
            "cubism.editor-command.modeling.reflection.reflect-data.ctor",
            "cubism.editor-command.modeling.reflection.setting.ctor",
            "cubism.editor-command.modeling.reflection.setting.main-setting",
            "cubism.editor-command.modeling.reflection.setting.option-setting",
            "cubism.editor-command.modeling.reflection.option-setting.set-skip-setup-culling",
            "cubism.editor-command.modeling.reflection.main-setting.set-reflect-h",
            "cubism.editor-command.modeling.reflection.main-setting.set-reflect-v",
            "cubism.editor-command.modeling.reflection.main-setting.params",
            "cubism.editor-command.modeling.reflection.param-selector.selected",
            "cubism.editor-command.modeling.reflection.apply",
            "cubism.editor-command.modeling.controllable.guid",
            "cubism.editor-command.modeling.rotation-deformer-source.class",
            "cubism.editor-command.modeling.deformer-source.guid",
            "cubism.editor-command.modeling.model.get-rotation-deformer",
            "cubism.editor-command.modeling.drawable-source.class",
            "cubism.editor-command.modeling.art-path-source.class",
            "cubism.editor-command.modeling.model-source.update-instances",
            "cubism.editor-command.modeling.art-mesh.class",
            "cubism.editor-command.modeling.art-mesh-form.get-positions",
            "cubism.editor-command.modeling.art-mesh-form.set-positions",
            "cubism.editor-command.modeling.model-source.all-art-meshes",
            "cubism.editor-command.modeling.controllable.get-extensions",
            "cubism.editor-command.modeling.controllable.add-extension",
            "cubism.editor-command.modeling.mesh-generator.class",
            "cubism.editor-command.modeling.mesh-generator.ctor",
            "cubism.editor-command.modeling.ui-event.updated-directly",
            "cubism.editor-command.modeling.edit-mode.mesh-editor.class",
            "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list",
            "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh",
            "cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager",
            "cubism.editor-command.modeling.edit-mode.base.begin-edit",
            "cubism.editor-command.modeling.edit-mode.base.end-edit",
            "cubism.editor-command.modeling.parameter-controllable-source.class",
            "cubism.editor-command.modeling.art-mesh-source.class",
            "cubism.editor-command.modeling.controllable.id",
            "cubism.editor-command.modeling.controllable.keyform",
            "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid",
            "cubism.editor-command.modeling.keyform-on-grid.access-key",
            "cubism.editor-command.modeling.keyform-on-grid.form-guid",
            "cubism.editor-command.modeling.keyform-grid-access-key.keys",
            "cubism.editor-command.modeling.key-on-parameter.guid",
            "cubism.editor-command.modeling.key-on-parameter.value",
            "cubism.editor-command.modeling.parameter.min-value",
            "cubism.editor-command.modeling.parameter.max-value",
            "cubism.editor-command.modeling.parameter.default-value",
            "cubism.editor-command.modeling.auto-blend.target-type.all-object",
            "cubism.editor-command.modeling.auto-blend.base-type.use-default-value",
            "cubism.editor-command.modeling.auto-blend.base-type.use-center",
            "cubism.editor-command.modeling.auto-blend.setting.base-group",
            "cubism.editor-command.modeling.auto-blend.base-group.set-base-selection",
            "cubism.editor-command.modeling.auto-blend.option-group.set-ignore-locked",
            "cubism.editor-command.modeling.auto-blend.option-group.set-ignore-invisible",
            "cubism.editor-command.modeling.auto-blend.edit-data.target-objects",
            "cubism.editor-command.modeling.controllable.get-handler",
            "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit",
            "cubism.editor-command.modeling.deformer-source.class",
            "cubism.editor-command.modeling.model-source.root-part",
            "cubism.editor-command.modeling.part-source.class",
            "cubism.editor-command.modeling.part-source.children",
            "cubism.editor-command.modeling.part-source.is-sketch",
            "cubism.editor-command.modeling.part-source.enable-draw-order-group",
            "cubism.editor-command.modeling.warp-deformer-source.class",
            "cubism.editor-command.modeling.drawable-form.class",
            "cubism.editor-command.modeling.drawable-form.get-multiply-color",
            "cubism.editor-command.modeling.drawable-form.get-screen-color",
            "cubism.editor-command.modeling.deformer-form.class",
            "cubism.editor-command.modeling.deformer-form.get-opacity",
            "cubism.editor-command.modeling.deformer-form.set-opacity",
            "cubism.editor-command.modeling.deformer-form.get-multiply-color",
            "cubism.editor-command.modeling.deformer-form.get-screen-color",
            "cubism.editor-command.modeling.part-form.class",
            "cubism.editor-command.modeling.part-form.get-draw-order",
            "cubism.editor-command.modeling.part-form.set-draw-order",
            "cubism.editor-command.modeling.float-color.get-r",
            "cubism.editor-command.modeling.float-color.get-g",
            "cubism.editor-command.modeling.float-color.get-b",
            "cubism.editor-command.modeling.float-color.get-a",
            "cubism.editor-command.modeling.float-color.set-r",
            "cubism.editor-command.modeling.float-color.set-g",
            "cubism.editor-command.modeling.float-color.set-b",
            "cubism.editor-command.modeling.float-color.set-a",
            "cubism.editor-command.modeling.float-color.clamp",
            "cubism.editor-command.modeling.parameter.is-normal",
            "cubism.editor-command.modeling.parameter.is-morph-target",
            "cubism.editor-command.modeling.controllable.morph-target-set",
            "cubism.editor-command.modeling.morph-target-set.list-for-parameter",
            "cubism.editor-command.modeling.morph-target.key-value",
            "cubism.editor-command.modeling.morph-target.keyform-guid",
            "cubism.editor-command.modeling.keyform-grid.find-keyform",
            "cubism.editor-command.modeling.keyform-grid.add-key",
            "cubism.editor-command.modeling.morph-target-utils.instance",
            "cubism.editor-command.modeling.morph-target-utils.add-key",
            "cubism.editor-command.modeling.morph-target-utils.active-list",
            "cubism.editor-command.modeling.controllable-handler.create-undo-grid-edit",
            "cubism.editor-command.modeling.controllable-handler.create-undo-morph-edit",
            "cubism.editor-command.modeling.controllable-handler.change-target-deformer",
            "cubism.editor-command.modeling.deformer-guid.companion",
            "cubism.editor-command.modeling.deformer-guid.root",
            "cubism.editor-command.modeling.art-mesh-source.indices",
            "cubism.editor-command.modeling.model.get-art-mesh",
            "cubism.editor-command.modeling.model.get-art-path",
            "cubism.editor-command.modeling.model.parameter-set",
            "cubism.editor-command.modeling.parameter-set.deep-copy",
            "cubism.editor-command.modeling.parameter-set.set-default-values",
            "cubism.editor-command.modeling.parameter-set.set-value",
            "cubism.editor-command.modeling.parameter-set.set-values-by-id",
            "cubism.editor-command.modeling.art-mesh.all-point-ref-ex",
            "cubism.editor-command.modeling.mesh-point-ref-ex.pos",
            "cubism.editor-command.modeling.art-path.all-point-ref-ex",
            "cubism.editor-command.modeling.art-path-point-ref-ex.pos",
            "cubism.editor-command.modeling.art-path-source.selection",
            "cubism.editor-command.modeling.controllable-selection.point-selector",
            "cubism.editor-command.modeling.point-selector.selected-points",
            "cubism.editor-command.modeling.art-path-form.all-point-ref",
            "cubism.editor-command.modeling.art-path-point-ref.source-point",
            "cubism.editor-command.modeling.art-path-point.curve-position",
            "cubism.editor-command.modeling.spline-curve-point.set-point",
            "cubism.editor-command.modeling.gvector2.get-x",
            "cubism.editor-command.modeling.gvector2.get-y",
            "cubism.editor-command.modeling.mesh-projector.ctor",
            "cubism.editor-command.modeling.mesh-projector.transform-points",
            "cubism.editor-command.modeling.view-updater.instance",
            "cubism.editor-command.modeling.view-updater.update-model",
            "cubism.editor-command.modeling.model-update-context.ctor",
            "cubism.editor-command.modeling.drawable-source.target-deformer-guid",
            "cubism.editor-command.modeling.model-source.all-objects",
            "cubism.editor-command.modeling.morph-target-set.contains-parameter",
            "cubism.editor-command.modeling.morph-target-utils.change-parameter",
            "cubism.editor-command.modeling.extended-interp.add-undo",
            "cubism.editor-command.modeling.extended-interp.sync-objects",
            "cubism.editor-command.modeling.model.get-object",
            "cubism.editor-command.modeling.controllable.current-keyform",
            "cubism.editor-command.modeling.warp-deformer-form.class",
            "cubism.editor-command.modeling.drawable-form.bounds-rect",
            "cubism.editor-command.modeling.grectf.ctor",
            "cubism.editor-command.modeling.grectf.get-center",
            "cubism.editor-command.modeling.caffine.ctor",
            "cubism.editor-command.modeling.caffine.translate",
            "cubism.editor-command.modeling.caffine.scale",
            "cubism.editor-command.modeling.affine-transform.ctor",
            "cubism.editor-command.modeling.acform.transform-default",
            "cubism.editor-command.modeling.copyable.copy-default",
            "cubism.editor-command.modeling.rotation-deformer-form.class",
            "cubism.editor-command.modeling.rotation-deformer-form.get-scale",
            "cubism.editor-command.modeling.rotation-deformer-form.set-scale");
    /** Version-gated selector aliases for AutoCreateDeformers (Cubism 5.1.00+). */
    public static final Set<String> AUTO_CREATE_DEFORMERS_ALIASES = Set.of(
            "cubism.editor-command.modeling.warp-deformer.ctor",
            "cubism.editor-command.modeling.controllable.set-local-name",
            "cubism.editor-command.modeling.controllable.get-local-name",
            "cubism.editor-command.modeling.controllable.is-visible",
            "cubism.editor-command.modeling.controllable.set-target-deformer-guid",
            "cubism.editor-command.modeling.controllable.get-target-deformer-guid",
            "cubism.editor-command.modeling.model-source.add-controllable",
            "cubism.editor-command.modeling.model-source.all-deformers");
    /** Version-gated selector aliases for rotation deformer pivot reflection option (Cubism 5.3.00+). */
    public static final Set<String> REFLECTION_ROT_DEFORMER_POSITION_ALIASES =
            Set.of("cubism.editor-command.modeling.reflection.option-setting.set-reflect-rot-deformer-position");
    /** Version-gated selector aliases for offscreen CPartSource/CPartForm multi-key edits (Cubism 5.3.00+). */
    public static final Set<String> OFFSCREEN_PART_MULTIKEY_ALIASES = Set.of(
            "cubism.editor-command.modeling.part-source.use-offscreen",
            "cubism.editor-command.modeling.part-form.get-opacity",
            "cubism.editor-command.modeling.part-form.set-opacity",
            "cubism.editor-command.modeling.part-form.get-multiply-color",
            "cubism.editor-command.modeling.part-form.get-screen-color",
            "cubism.editor-command.modeling.alias-source.class",
            "cubism.editor-command.modeling.alias-form.class",
            "cubism.editor-command.modeling.alias-form.get-opacity",
            "cubism.editor-command.modeling.alias-form.set-opacity",
            "cubism.editor-command.modeling.alias-form.get-draw-order",
            "cubism.editor-command.modeling.alias-form.set-draw-order",
            "cubism.editor-command.modeling.alias-form.get-multiply-color",
            "cubism.editor-command.modeling.alias-form.get-screen-color");

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-command-modeling");
        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);
        if (record.cubismVersion().compareTo("5.1.00") >= 0) {
            aliases.addAll(AUTO_CREATE_DEFORMERS_ALIASES);
        }
        if (record.cubismVersion().compareTo("5.3.00") >= 0) {
            aliases.addAll(REFLECTION_ROT_DEFORMER_POSITION_ALIASES);
            aliases.addAll(OFFSCREEN_PART_MULTIKEY_ALIASES);
        }
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));
    }

    private EditorCommandModelingVerificationManifest() {}
}
