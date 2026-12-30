package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationResourceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationSceneOperationSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtMeshEvaluationReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtMeshExtensionsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtMeshMorphSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathLineInfoPickSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathPointBindingSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoFaceWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorClipMaskReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDeformerInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditDeformerSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditParameterKeySelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditParameterStructureSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditSelectionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueWeightsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryMoveSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorInspectorDrawableWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorIntegrationSettingsDialogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorIntegrationWebSocketSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelEditLevelWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelInstanceReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelProfileSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorModelTargetVersionWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMorphTargetSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorNativeControlAppearanceReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorNativeControlAppearanceWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingBatchWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterCombinedWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerGroupBlendSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerSelectLockSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterGroupsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartBasicSettingsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorIdWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPhysicsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPsdSnapshotSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRenderPixelsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotate3DReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotate3DWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorSelectionReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorSourceTriangulationSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTemporaryMotionSyncWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTextureRelationsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the Cubism Editor model read/write binding.
 *
 * <p>All admitted Cubism versions are declared symmetrically as {@link ReviewedSliceRecord}
 * data. The versions deliberately authorise different capability and alias sets: 5.2.03
 * exposes a strict subset, and the family supplies that scope per record.</p>
 */
public final class EditorModelVerificationManifest {

    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-editor-model.json:cubismVersion}";

    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Cubism version reported for the reviewed 5.3.03 Editor records. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-editor-model.json:cubismVersion}";

    /** Reviewed Editor-model record admitted for exact Cubism 5.2.03. */
    // Record-byte pins must move with reviewed selector additions (including per-item q).
    // Static selector verification alone does not satisfy PinnedVerifiedResolverWorkflow admission.
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-model.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-model.json:profileId}");

    /** Reviewed Editor-model record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-model.json:profileId}");

    /**
     * Full 5.3.03 static selector record used by the exact admitted Editor runtime.
     * Capabilities and selectors are pinned independently from the 5.3.02 record.
     */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-model.json:profileId}");

    // <version-matrix:em-consts>
    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-editor-model.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-editor-model.json:cubismVersion}";

    /** Reviewed Cubism version string for 5.3.05. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-editor-model.json:cubismVersion}";
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-editor-model.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-model.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-model.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-model.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-model.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-model.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-model.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-model.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-model.json:profileId}");
    /** Reviewed Editor-model record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-model.json:profileId}");

    /** Verification contract constant {@code RECORD_5_3_05}. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-model.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-model.json:profileId}");
    // </version-matrix:em-consts>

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
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS = Set.of(
            dev.turboism.mapping.selector.ModelingSelectionSelectorContract.CAPABILITY_ID,
            dev.turboism.mapping.selector.MeshToolSessionSelectorContract.CAPABILITY_ID,
            "cubism.editor-model.read",
            EditorSelectionReadSelectorContract.CAPABILITY_ID,
            "cubism.editor-model.selection.write",
            "cubism.editor-model.parameter-selection.write",
            "cubism.editor-model.write",
            "cubism.editor-model.warp-mirror",
            EditorParameterDefinitionWriteSelectorContract.CAPABILITY_ID,
            EditorParameterCombinedWriteSelectorContract.CAPABILITY_ID,
            EditorParameterGroupsReadSelectorContract.CAPABILITY_ID,
            EditorNativeControlAppearanceReadSelectorContract.CAPABILITY_ID,
            EditorNativeControlAppearanceWriteSelectorContract.CAPABILITY_ID,
            EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
            EditorDefaultKeyformLockWriteSelectorContract.CAPABILITY_ID,
            EditorPartOpacitySelectorContract.CAPABILITY_ID,
            EditorPartNameSelectorContract.CAPABILITY_ID,
            EditorPartTreeSelectorContract.CAPABILITY_ID,
            EditorPartNameSelectorContract.WRITE_CAPABILITY_ID,
            EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID,
            EditorPartBasicSettingsSelectorContract.WRITE_CAPABILITY_ID,
            EditorObjectReadSelectorContract.CAPABILITY_ID,
            EditorObjectReadSelectorContract.STATISTICS_CAPABILITY_ID,
            EditorObjectReadSelectorContract.TEXTURE_PIXELS_CAPABILITY_ID,
            EditorPsdSnapshotSelectorContract.CAPABILITY_ID,
            EditorObjectWriteSelectorContract.ART_MESH_CAPABILITY_ID,
            EditorObjectWriteSelectorContract.CLIP_MASK_CAPABILITY_ID,
            EditorClipMaskReadSelectorContract.CAPABILITY_ID,
            EditorObjectWriteSelectorContract.WARP_CAPABILITY_ID,
            EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID,
            EditorHistoryReadSelectorContract.CAPABILITY_ID,
            EditorHistorySemanticSelectorContract.CAPABILITY_ID,
            EditorHistoryMoveSelectorContract.CAPABILITY_ID,
            EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
            EditorObjectHierarchyEditSelectorContract.RENAME_CAPABILITY_ID,
            EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID,
            EditorObjectHierarchyEditSelectorContract.APPLY_TO_CHILDREN_CAPABILITY_ID,
            ObjectContextMenuVerificationManifest.CAPABILITY_ID,
            EditorParameterBindingReadSelectorContract.CAPABILITY_ID,
            EditorParameterBindingWriteSelectorContract.ART_MESH_CAPABILITY_ID,
            EditorParameterBindingWriteSelectorContract.WARP_CAPABILITY_ID,
            EditorParameterBindingWriteSelectorContract.ROTATION_CAPABILITY_ID,
            EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID,
            EditorParameterBindingBatchWriteSelectorContract.INVERT_CAPABILITY_ID,
            EditorParameterBindingBatchWriteSelectorContract.TRANSFER_CAPABILITY_ID,
            EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID,
            EditorModelEditLevelReadSelectorContract.CAPABILITY_ID,
            EditorModelEditLevelWriteSelectorContract.CAPABILITY_ID,
            EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID,
            EditorModelTargetVersionWriteSelectorContract.CAPABILITY_ID,
            EditorPhysicsReadSelectorContract.CAPABILITY_ID,
            EditorPhysicsReadSelectorContract.WRITE_CAPABILITY_ID,
            EditorPhysicsBakeSelectorContract.CAPABILITY_ID,
            EditorAutoYureReadSelectorContract.CAPABILITY_ID,
            EditorAutoYureWriteSelectorContract.CAPABILITY_ID,
            EditorRotate3DReadSelectorContract.CAPABILITY_ID,
            EditorRotate3DWriteSelectorContract.CAPABILITY_ID,
            EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
            EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
            EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID,
            EditorAutoFaceWriteSelectorContract.CAPABILITY_ID,
            EditorEffectParameterGroupsReadSelectorContract.CAPABILITY_ID,
            EditorEffectParameterGroupsWriteSelectorContract.CAPABILITY_ID,
            EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
            EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
            EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
            EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID,
            EditorTemporaryMotionSyncWriteSelectorContract.CAPABILITY_ID,
            EditorAnimationReadSelectorContract.CAPABILITY_ID,
            EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
            EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
            EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID,
            EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID,
            EditorAnimationSceneOperationSelectorContract.EVAL_CAPABILITY_ID,
            EditorAnimationResourceSelectorContract.READ_CAPABILITY_ID,
            EditorAnimationResourceSelectorContract.WRITE_CAPABILITY_ID,
            EditorModelInstanceReadSelectorContract.CAPABILITY_ID,
            "cubism.texture-atlas.layout.write",
            "cubism.texture-atlas.data-model-hook",
            "cubism.texture-atlas.auto-layout-hook",
            "cubism.texture-atlas.native-layout-invocation",
            "cubism.texture-atlas.dialog-injection",
            "cubism.editor-model.model-name.write",
            "cubism.editor-model.model-profile.read",
            "cubism.editor-model.morph-target.read",
            "cubism.editor-model.morph-target.write",
            "cubism.editor-model.parameter-structure.write",
            "cubism.editor-model.part-structure.write",
            EditorTextureSelectorContract.READ_CAPABILITY_ID,
            EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
            "cubism.editor-model.part-inspector.write",
            "cubism.editor-model.deformer-inspector.write",
            "cubism.editor-model.glue-inspector.write",
            EditorGlueWeightsSelectorContract.CAPABILITY_ID,
            "cubism.editor-model.art-path-inspector.write",
            EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
            EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
            EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID,
            EditorParameterBindingWriteSelectorContract.ART_PATH_CAPABILITY_ID,
            EditorParameterInterpolationSelectorContract.ART_PATH_CAPABILITY_ID,
            EditorEditSelectionSelectorContract.GET_SELECTED_OBJECTS_CAPABILITY_ID,
            EditorEditSelectionSelectorContract.ADD_SELECTED_OBJECTS_CAPABILITY_ID,
            EditorEditSelectionSelectorContract.CLEAR_SELECTED_OBJECTS_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
            EditorEditSessionSelectorContract.GET_IS_EDIT_APPROVAL_CAPABILITY_ID,
            EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID,
            EditorEditSessionSelectorContract.EDIT_END_CAPABILITY_ID,
            EditorEditSessionSelectorContract.EDIT_SEND_LOG_CAPABILITY_ID,
            EditorEditSessionSelectorContract.EDIT_SEND_PROGRESS_CAPABILITY_ID,
            EditorEditSessionSelectorContract.NOTIFY_UNDO_CANCEL_CAPABILITY_ID,
            EditorEditSessionSelectorContract.UNDO_REVERT_CAPABILITY_ID,
            EditorEditParameterKeySelectorContract.ADD_PARAMETER_KEY_CAPABILITY_ID,
            EditorEditParameterKeySelectorContract.DELETE_PARAMETER_KEY_CAPABILITY_ID,
            EditorEditParameterKeySelectorContract.MOVE_PARAMETER_KEY_CAPABILITY_ID,
            EditorEditParameterKeySelectorContract.GET_PARAMETER_KEYS_CAPABILITY_ID,
            EditorEditParameterKeySelectorContract.GET_OBJECTS_BY_PARAMETER_KEYS_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.GET_PARAMETER_STRUCTURE_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.ADD_PARAMETER_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.ADD_PARAMETER_GROUP_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.EDIT_PARAMETER_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.EDIT_PARAMETER_GROUP_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.DELETE_PARAMETER_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.DELETE_PARAMETER_GROUP_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.MOVE_PARAMETER_CAPABILITY_ID,
            EditorEditParameterStructureSelectorContract.MOVE_PARAMETER_GROUP_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.GET_PART_STRUCTURE_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.DELETE_OBJECT_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.MOVE_OBJECT_ON_PARTS_PALETTE_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.ADD_PART_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.EDIT_ART_MESH_CAPABILITY_ID,
            EditorEditPartObjectSelectorContract.EDIT_GLUE_CAPABILITY_ID,
            EditorEditDeformerSelectorContract.GET_DEFORMER_STRUCTURE_CAPABILITY_ID,
            EditorEditDeformerSelectorContract.ADD_ROTATION_DEFORMER_CAPABILITY_ID,
            EditorEditDeformerSelectorContract.ADD_WARP_DEFORMER_CAPABILITY_ID,
            EditorEditDeformerSelectorContract.EDIT_ROTATION_DEFORMER_CAPABILITY_ID,
            EditorEditDeformerSelectorContract.EDIT_WARP_DEFORMER_CAPABILITY_ID,
            EditorIntegrationWebSocketSelectorContract.DISPATCH_CAPABILITY_ID,
            EditorIntegrationSettingsDialogSelectorContract.EDIT_TOGGLE_CAPABILITY_ID);

    private static final Set<String> STRUCTURE_ALIASES = Set.of(
            "cubism.editor-model.copy-helper.copy",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.form.set-updated",
            "cubism.editor-model.image-canvas.class",
            "cubism.editor-model.image-canvas.height",
            "cubism.editor-model.image-canvas.width",
            "cubism.editor-model.model-handler.class",
            "cubism.editor-model.model-handler.create-free-id-default",
            "cubism.editor-model.model-handler.move-parameter",
            "cubism.editor-model.model-handler.remove-objects",
            "cubism.editor-model.model-handler.remove-parameter",
            "cubism.editor-model.model-info.class",
            "cubism.editor-model.model-info.origin",
            "cubism.editor-model.model-info.pixels-per-unit",
            "cubism.editor-model.model-source.canvas",
            "cubism.editor-model.model-source.handler",
            "cubism.editor-model.model-source.model-info",
            "cubism.editor-model.model-source.parameter-source-set",
            "cubism.editor-model.model-source.root-part",
            "cubism.editor-model.model-source.set-name",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target-utils.instance",
            "cubism.editor-model.morph-target.change-parameter",
            "cubism.editor-model.morph-target.class",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.parameter-guid",
            "cubism.editor-model.morph-target.parameter-source",
            "cubism.editor-model.parameter-group-handler.add-group-child",
            "cubism.editor-model.parameter-group-handler.add-parameter-child",
            "cubism.editor-model.parameter-group-handler.class",
            "cubism.editor-model.parameter-group-handler.remove-descendant",
            "cubism.editor-model.parameter-group-guid.create",
            "cubism.editor-model.parameter-group-id.create",
            "cubism.editor-model.parameter-group.create",
            "cubism.editor-model.parameter-group.handler",
            "cubism.editor-model.parameter-group.set-description",
            "cubism.editor-model.parameter-group.set-folder-opened",
            "cubism.editor-model.parameter-group.set-name",
            "cubism.editor-model.parameter-id.class",
            "cubism.editor-model.parameter-id.create",
            "cubism.editor-model.parameter-source-set.class",
            "cubism.editor-model.parameter-source-set.get",
            "cubism.editor-model.parameter-source-set.get-by-id",
            "cubism.editor-model.parameter-source.create",
            "cubism.editor-model.parameter-source.param-type",
            "cubism.editor-model.parameter-source.set-decimal-places",
            "cubism.editor-model.parameter-source.set-description",
            "cubism.editor-model.parameter-source.set-id",
            "cubism.editor-model.parameter-source.set-repeat",
            "cubism.editor-model.parameter-source.type-morph-target",
            "cubism.editor-model.parameter-source.type-normal",
            "cubism.editor-model.part-guid.create",
            "cubism.editor-model.part-handler.add-part-child",
            "cubism.editor-model.part-id.create",
            "cubism.editor-model.part-source.children",
            "cubism.editor-model.part-source.create",
            "cubism.editor-model.part-source.set-guid",
            "cubism.editor-model.part-source.set-id",
            "cubism.editor-model.point.class",
            "cubism.editor-model.point.x",
            "cubism.editor-model.point.y");

    private static final Set<String> TEXTURE_ATLAS_ALIASES = union(
            union(
                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES,
                    union(
                            union(
                                    union(
                                            dev.turboism.adapter.cubism.textureatlas
                                                    .VerifiedTextureAtlasSelectorContract.HOOK_ALIASES,
                                            union(
                                                    dev.turboism.adapter.cubism.textureatlas
                                                            .VerifiedTextureAtlasSelectorContract
                                                            .AUTO_LAYOUT_HOOK_ALIASES,
                                                    dev.turboism.adapter.cubism.textureatlas
                                                            .VerifiedTextureAtlasSelectorContract
                                                            .NATIVE_INVOCATION_ALIASES)),
                                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                                            .DIALOG_INJECTION_ALIASES),
                            union(
                                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                                            .STATISTICS_ALIASES,
                                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                                            .PAGE_EDIT_ALIASES))),
            STRUCTURE_ALIASES);

    private static final Set<String> TEXTURE_ATLAS_ALIASES_52 = union(
            dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES,
            union(
                    union(
                            dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.HOOK_ALIASES,
                            union(
                                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                                            .AUTO_LAYOUT_HOOK_ALIASES,
                                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                                            .NATIVE_INVOCATION_ALIASES)),
                    dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract
                            .DIALOG_INJECTION_ALIASES));

    private static final Set<String> INSPECTOR_WRITE_ALIASES = union(
            union(
                    EditorDeformerInspectorSelectorContract.REQUIRED_ALIASES,
                    EditorPartInspectorSelectorContract.REQUIRED_ALIASES),
            union(
                    EditorGlueInspectorSelectorContract.REQUIRED_ALIASES,
                    union(
                            EditorArtPathSelectorContract.REQUIRED_ALIASES,
                            union(
                                    EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES,
                                    union(
                                            union(
                                                    EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES,
                                                    EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES),
                                            union(
                                                    EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES,
                                                    union(
                                                            EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES,
                                                            union(
                                                                    EditorArtPathDefaultBrushSelectorContract
                                                                            .WRITE_REQUIRED_ALIASES,
                                                                    union(
                                                                            EditorArtPathLineInfoPickSelectorContract
                                                                                    .REQUIRED_ALIASES,
                                                                            EditorArtPathPointBindingSelectorContract
                                                                                    .REQUIRED_ALIASES)))))))));

    /**
     * Declared type-relation selectors shared by every reviewed record: each
     * pins a direct superclass or interface the reviewed artifacts assert.
     * They verify structurally like any other selector, and a host whose type
     * graph diverged here cannot satisfy the contract at all.
     */
    private static final Set<String> TYPE_RELATION_ALIASES = Set.of(
            "cubism.editor-model.inherits.GroupUndo.extends.ACUndoable",
            "cubism.editor-model.inherits.GroupUndo.implements.ICTreeAccessible",
            "cubism.editor-model.inherits.ACUndoable.implements.ICTreeAccessible",
            "cubism.editor-model.inherits.CUndoManager.implements.ICTreeAccessible",
            "cubism.editor-model.inherits.CArtMesh.extends.ACDrawable",
            "cubism.editor-model.inherits.CArtMesh.implements.ICTreeAccessible",
            "cubism.editor-model.inherits.SimpleUndo.extends.ACUndoable",
            "cubism.editor-model.inherits.ListUndo.extends.ACUndoable",
            "cubism.editor-model.inherits.PropertyUndo.extends.ACUndoable");

    private static final Set<String> SIMPLE_UNDO_50_ALIASES = unionAll(
            EditorHistorySemanticSelectorContract.BASIC_DATA_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.ART_PATH_BRUSH_UNDO_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.SCENE_BASIC_DATA_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.SCENE_SELECTION_INFO_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.TRACK_BASIC_DATA_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.TRACK_FORM_ANIMATION_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.GESTURE_ACTIONS_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.MESH_EDITOR_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.MODELING_GUIDES_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.EXTENDED_INTERPOLATION_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.CANVAS_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.BLEND_SHAPE_CONSTRAINT_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.ART_PATH_BINDING_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.MODEL_VIEWER_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.MOTION_SYNC_EXTENDED_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.PARAMETER_SET_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.PARAMETER_SNAPSHOT_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.PARAMETER_GROUP_SNAPSHOT_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.ANIMATION_PARAMETER_BOOKMARK_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.TEMPORARY_HANDLER_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.WARP_BEZIER_EXTENSION_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.MESH_GENERATE_SETTING_DOMAIN_REQUIRED_ALIASES,
            EditorHistorySemanticSelectorContract.TEXTURE_RESOURCES_DOMAIN_REQUIRED_ALIASES,
            EditorTextureSelectorContract.TEXTURE_INPUT_MODE_REQUIRED_ALIASES,
            EditorTextureSelectorContract.PREVIEW_REDUCTION_RATIO_REQUIRED_ALIASES,
            EditorTextureSelectorContract.GENERATE_RAW_IMAGES_FROM_ATLAS_REQUIRED_ALIASES,
            Set.of(
                    "cubism.editor-model.layer-input-data.create",
                    "cubism.editor-model.model-image.memo",
                    "cubism.editor-model.model-image.reset",
                    "cubism.editor-model.model-image.set-memo"));

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = union(
            union(SIMPLE_UNDO_50_ALIASES, EditorArtMeshExtensionsSelectorContract.REQUIRED_ALIASES),
            union(
                    EditorGlueWeightsSelectorContract.REQUIRED_ALIASES,
                    union(
                            EditorTextureRelationsSelectorContract.REQUIRED_ALIASES,
                            union(
                                    union(
                                            union(
                                                    TYPE_RELATION_ALIASES,
                                                    dev.turboism.mapping.selector.MeshToolSessionSelectorContract
                                                            .REQUIRED_ALIASES),
                                            union(
                                                    dev.turboism.mapping.selector.ModelingSelectionSelectorContract
                                                            .REQUIRED_ALIASES,
                                                    dev.turboism.mapping.selector.ModelingSelectionSelectorContract
                                                            .VIEW_LISTENERS_EXTENSION_ALIASES)),
                                    union(
                                            union(
                                                    Set.of(
                                                            "cubism.editor-model.app-controller.class",
                                                            "cubism.editor-model.app-controller.instance",
                                                            "cubism.editor-model.app-controller.current-document",
                                                            "cubism.editor-model.modeling-document.class",
                                                            "cubism.editor-model.modeling-document.model-source",
                                                            "cubism.editor-model.modeling-view.class",
                                                            "cubism.editor-model.model-source.class",
                                                            "cubism.editor-model.model-source.name",
                                                            "cubism.editor-model.model-source.guid",
                                                            "cubism.editor-model.model-source.current-instance",
                                                            "cubism.editor-model.model-source.default-keyform-locked",
                                                            "cubism.editor-model.model-source.set-default-keyform-locked",
                                                            "cubism.editor-model.app-controller.edit-level",
                                                            "cubism.editor-model.app-controller.set-edit-level",
                                                            "cubism.editor-model.app-controller.art-path-enable-check",
                                                            "cubism.editor-model.complete-pack.update-inspector",
                                                            "cubism.editor-model.main-frame.view-context-changed",
                                                            "cubism.editor-model.model-source.set-target-version",
                                                            "cubism.editor-model.target-version.values",
                                                            "cubism.editor-model.model-source.root-parameter-group",
                                                            "cubism.editor-model.model.class",
                                                            "cubism.editor-model.model.parameter-set",
                                                            "cubism.editor-model.parameter-set.class",
                                                            "cubism.editor-model.parameter-set.parameters",
                                                            "cubism.editor-model.parameter.class",
                                                            "cubism.editor-model.parameter.id",
                                                            "cubism.editor-model.parameter.value",
                                                            "cubism.editor-model.parameter.source",
                                                            "cubism.editor-model.parameter-source.class",
                                                            "cubism.editor-model.parameter-source.minimum",
                                                            "cubism.editor-model.parameter-source.maximum",
                                                            "cubism.editor-model.parameter-source.default",
                                                            "cubism.editor-model.parameter-source.name",
                                                            "cubism.editor-model.parameter-source.decimal-places",
                                                            "cubism.editor-model.parameter-source.snap-epsilon",
                                                            "cubism.editor-model.parameter-source.interpolation-epsilon",
                                                            "cubism.editor-model.parameter-source.description",
                                                            "cubism.editor-model.parameter-source.set-name",
                                                            "cubism.editor-model.parameter-source.set-decimal-places",
                                                            "cubism.editor-model.parameter-source.set-description",
                                                            "cubism.editor-model.parameter-source.set-minimum",
                                                            "cubism.editor-model.parameter-source.set-maximum",
                                                            "cubism.editor-model.parameter-source.set-default",
                                                            "cubism.editor-model.parameter-source.repeat",
                                                            "cubism.editor-model.parameter-source.morph-target",
                                                            "cubism.editor-model.parameter-source.combined",
                                                            "cubism.editor-model.parameter-source.id",
                                                            "cubism.editor-model.id.class",
                                                            "cubism.editor-model.id.value",
                                                            "cubism.editor-model.guid.class",
                                                            "cubism.editor-model.guid.value",
                                                            "cubism.editor-model.complete-pack.class",
                                                            "cubism.editor-model.app-controller.complete-pack",
                                                            "cubism.editor-model.main-frame.class",
                                                            "cubism.editor-model.app-controller.main-frame",
                                                            "cubism.editor-model.main-frame.main-window",
                                                            "cubism.editor-model.main-frame.jframe",
                                                            "cubism.editor-model.main-frame.parameter-palette",
                                                            "cubism.editor-model.parameter-palette.class",
                                                            "cubism.editor-model.parameter-palette.view",
                                                            "cubism.editor-model.parameter-palette-view.class",
                                                            "cubism.editor-model.parameter-palette-view.operation",
                                                            "cubism.editor-model.parameter-operation.class",
                                                            "cubism.editor-model.parameter-operation.rows",
                                                            "cubism.editor-model.parameter-operation.clear-selection",
                                                            "cubism.editor-model.parameter-operation.select-row",
                                                            "cubism.editor-model.parameter-row.main-widget",
                                                            "cubism.editor-model.parameter-operation.row-layout",
                                                            "cubism.editor-model.parameter-row-container.children",
                                                            "cubism.editor-model.parameter-group-row.layout",
                                                            "cubism.editor-model.parameter-single-row.slider",
                                                            "cubism.editor-model.parameter-single-row.paint",
                                                            "cubism.editor-model.parameter-double-row.slider",
                                                            "cubism.editor-model.parameter-double-row.paint",
                                                            "cubism.editor-model.parameter-double-row.secondary-slider",
                                                            "cubism.editor-model.parameter-operation.set-value",
                                                            "cubism.editor-model.complete-pack.update-parameter",
                                                            "cubism.editor-model.complete-pack.repaint-canvas",
                                                            "cubism.editor-model.modeling-document.edit-mode",
                                                            "cubism.editor-model.modeling-document.mark-dirty",
                                                            "cubism.editor-model.edit-mode.class",
                                                            "cubism.editor-model.edit-mode.begin",
                                                            "cubism.editor-model.edit-mode.current-undo",
                                                            "cubism.editor-model.edit-mode.end",
                                                            "cubism.editor-model.undo.class",
                                                            "cubism.editor-model.undo.add",
                                                            "cubism.editor-model.undo.group-undo",
                                                            "cubism.editor-history.manager.revert",
                                                            "cubism.editor-model.undo.local-simple-factory-instance",
                                                            "cubism.editor-model.undo.local-simple-factory-create",
                                                            "cubism.editor-model.simple-undo.create",
                                                            "cubism.editor-model.parameter-operation.property-editor",
                                                            "cubism.editor-model.parameter-operation.validator",
                                                            "cubism.editor-model.parameter-operation.refresh",
                                                            "cubism.editor-model.parameter-property-editor.class",
                                                            "cubism.editor-model.parameter-property-editor.update-definition",
                                                            "cubism.editor-model.parameter-property-editor.rebuild-keep-value",
                                                            "cubism.editor-model.parameter-validator.class",
                                                            "cubism.editor-model.parameter-validator.valid-id",
                                                            "cubism.editor-model.parameter-validator.supports-type",
                                                            "cubism.editor-model.parameter-validator.reject-type-change",
                                                            "cubism.editor-model.parameter-validator.allow-repeat",
                                                            "cubism.editor-model.parameter-validator.keys-outside-range",
                                                            "cubism.editor-model.parameter-validator.default-change-affects-morph-target",
                                                            "cubism.editor-model.parameter-helper-owner.class",
                                                            "cubism.editor-model.parameter-helper.class",
                                                            "cubism.editor-model.parameter-helper.instance",
                                                            "cubism.editor-model.parameter-helper.morph-target-eligible",
                                                            "cubism.editor-model.parameter-source.model-source",
                                                            "cubism.editor-model.model-source.all-objects",
                                                            "cubism.editor-model.model-source.all-parameters",
                                                            "cubism.editor-model.parameter-controllable.class",
                                                            "cubism.editor-model.parameter-controllable.keyform-grid",
                                                            "cubism.editor-model.parameter-controllable.keyforms",
                                                            "cubism.editor-model.parameter-controllable.interpolated-form",
                                                            "cubism.editor-model.keyform-grid.class",
                                                            "cubism.editor-model.keyform-grid.contains-parameter",
                                                            "cubism.editor-model.parameter-controllable.morph-target-set",
                                                            "cubism.editor-model.morph-target-set.class",
                                                            "cubism.editor-model.morph-target-set.contains-parameter",
                                                            "cubism.editor-model.parameter-source.guid",
                                                            "cubism.editor-model.parameter-refresh-callback.create",
                                                            "cubism.editor-model.parameter-group.class",
                                                            "cubism.editor-model.parameter-group.id",
                                                            "cubism.editor-model.parameter-group.name",
                                                            "cubism.editor-model.parameter-group.parent",
                                                            "cubism.editor-model.parameter-group.label-color",
                                                            "cubism.editor-model.label-color.class",
                                                            "cubism.editor-model.label-color.color",
                                                            "cubism.editor-model.label-color.set-color",
                                                            "cubism.editor-model.label-color.set-label-type",
                                                            "cubism.editor-model.label-color-type.class",
                                                            "cubism.editor-model.label-color-type.custom",
                                                            "cubism.editor-model.label-color-type.undefined",
                                                            "cubism.editor-model.label-color-type.red",
                                                            "cubism.editor-model.label-color-type.orange",
                                                            "cubism.editor-model.label-color-type.yellow",
                                                            "cubism.editor-model.label-color-type.green",
                                                            "cubism.editor-model.label-color-type.blue",
                                                            "cubism.editor-model.label-color-type.purple",
                                                            "cubism.editor-model.label-color-type.gray",
                                                            "cubism.editor-model.label-color.label-type",
                                                            "cubism.editor-model.label-color.customized-color",
                                                            "cubism.editor-model.parameter-controllable-source.label-color",
                                                            "cubism.editor-model.deformer-source.class",
                                                            "cubism.editor-model.deformer-source.set-updated-flag",
                                                            "cubism.editor-model.color.class",
                                                            "cubism.editor-model.color.create",
                                                            "cubism.editor-model.color.red",
                                                            "cubism.editor-model.color.green",
                                                            "cubism.editor-model.color.blue",
                                                            "cubism.editor-model.color.alpha",
                                                            "cubism.editor-model.float-color.hex-rgb",
                                                            "cubism.editor-model.undo-listener.class",
                                                            "cubism.editor-model.parameter-source.set-combined",
                                                            "cubism.editor-model.parameter-source.parent-group",
                                                            "cubism.editor-model.parameter-group.children",
                                                            "cubism.editor-model.parameter-group.remove",
                                                            "cubism.editor-model.parameter-group.add",
                                                            "cubism.editor-model.undo.add-listener",
                                                            "cubism.editor-model.model-source.parts",
                                                            "cubism.editor-model.model-source.update-instances",
                                                            "cubism.editor-model.model-source.update-visible-lock-hierarchy",
                                                            "cubism.editor-model.update-manager.clear-selection",
                                                            "cubism.editor-model.update-manager.selection-guid-list",
                                                            "cubism.editor-model.model.parts",
                                                            "cubism.editor-model.part.class",
                                                            "cubism.editor-model.part.source",
                                                            "cubism.editor-model.part.current-keyform",
                                                            "cubism.editor-model.part-source.class",
                                                            "cubism.editor-model.part-source.id",
                                                            "cubism.editor-model.part-source.local-name",
                                                            "cubism.editor-model.part-source.set-local-name",
                                                            "cubism.editor-model.part-source.default-order",
                                                            "cubism.editor-model.part-source.set-default-order",
                                                            "cubism.editor-model.part-source.sketch",
                                                            "cubism.editor-model.part-source.set-sketch",
                                                            "cubism.editor-model.part-source.edit-color",
                                                            "cubism.editor-model.part-source.set-edit-color",
                                                            "cubism.editor-model.part-source.create-undo-for-basic-settings",
                                                            "cubism.editor-model.part-source.parent",
                                                            "cubism.editor-model.part-source.use-offscreen",
                                                            "cubism.editor-model.part-source.enable-draw-order-group",
                                                            "cubism.editor-model.part-source.invert-clipping-mask",
                                                            "cubism.editor-model.part-source.color-composition",
                                                            "cubism.editor-model.part-source.handler",
                                                            "cubism.editor-model.part-handler.class",
                                                            "cubism.editor-model.part-handler.create-undo-for-all-edit",
                                                            "cubism.editor-model.part-form.class",
                                                            "cubism.editor-model.part-form.draw-order",
                                                            "cubism.editor-model.part-form.opacity",
                                                            "cubism.editor-model.part-form.multiply-color",
                                                            "cubism.editor-model.part-form.screen-color",
                                                            "cubism.editor-model.part-form.set-opacity",
                                                            "cubism.editor-model.part-id.class",
                                                            "cubism.editor-model.part-id.value",
                                                            "cubism.editor-model.complete-pack.update-part-palette",
                                                            "cubism.editor-model.model-source.all-art-meshes",
                                                            "cubism.editor-model.model.all-art-meshes",
                                                            "cubism.editor-model.art-mesh-source.class",
                                                            "cubism.editor-model.art-mesh.class",
                                                            "cubism.editor-model.parameter-controllable-source.id",
                                                            "cubism.editor-model.parameter-controllable-source.local-name",
                                                            "cubism.editor-model.parameter-controllable-source.visible",
                                                            "cubism.editor-model.parameter-controllable-source.locked",
                                                            "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                                                            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                                                            "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                                            "cubism.editor-model.parameter-controllable-source.target-deformer-id",
                                                            "cubism.editor-model.parameter-controllable-source.name-or-id-string",
                                                            "cubism.editor-model.parameter-controllable-source.extensions",
                                                            "cubism.editor-model.art-mesh.source",
                                                            "cubism.editor-model.art-mesh.current-keyform",
                                                            "cubism.editor-model.drawable-form.opacity",
                                                            "cubism.editor-model.drawable-form.draw-order",
                                                            "cubism.editor-model.art-mesh-form.positions",
                                                            "cubism.editor-model.art-mesh-source.positions",
                                                            "cubism.editor-model.art-mesh-source.uvs",
                                                            "cubism.editor-model.art-mesh-source.indices",
                                                            "cubism.editor-model.art-mesh-source.culling",
                                                            "cubism.editor-model.art-mesh-source.user-data",
                                                            "cubism.editor-model.art-mesh-source.inverted-mask",
                                                            "cubism.editor-model.art-mesh-source.guid",
                                                            "cubism.editor-model.art-mesh-source.clip-guid-list",
                                                            "cubism.editor-model.art-mesh-source.color-composition",
                                                            "cubism.editor-model.art-mesh-source.alpha-composition",
                                                            "cubism.editor-model.art-mesh-source.texture",
                                                            "cubism.editor-model.texture.guid",
                                                            "cubism.editor-model.art-mesh-source.set-clip-guid-list",
                                                            "cubism.editor-model.art-mesh-source.set-inverted-mask",
                                                            "cubism.editor-model.c-array-list.class",
                                                            "cubism.editor-model.c-array-list.create",
                                                            "cubism.editor-model.model-source.texture-manager",
                                                            "cubism.editor-model.texture-manager.raw-images",
                                                            "cubism.editor-model.layered-image-wrapper.image",
                                                            "cubism.editor-model.layered-image.class",
                                                            "cubism.editor-model.layered-image-wrapper.class",
                                                            "cubism.editor-model.layered-image.guid",
                                                            "cubism.editor-model.layered-image.psd-file",
                                                            "cubism.editor-model.layered-image.children",
                                                            "cubism.editor-model.layer-entry.class",
                                                            "cubism.editor-model.layer-entry.guid",
                                                            "cubism.editor-model.layer-entry.name",
                                                            "cubism.editor-model.layer-entry.visible",
                                                            "cubism.editor-model.layer-entry.clipping",
                                                            "cubism.editor-model.layer-group.class",
                                                            "cubism.editor-model.layer-group.children",
                                                            "cubism.editor-model.art-mesh-source.texture-input-extension",
                                                            "cubism.editor-model.texture-input-extension.class",
                                                            "cubism.editor-model.texture-input-extension.model-image-input",
                                                            "cubism.editor-model.texture-input-model-image.class",
                                                            "cubism.editor-model.texture-input-model-image.model-image",
                                                            "cubism.editor-model.texture-input.cached-image",
                                                            "cubism.editor-model.model-image.class",
                                                            "cubism.editor-model.model-image.current-layer-input-data",
                                                            "cubism.editor-model.cached-image-param.default",
                                                            "cubism.editor-model.cached-image.raw01-to-cached01",
                                                            "cubism.editor-model.cached-image.resource",
                                                            "cubism.editor-model.cached-image.size",
                                                            "cubism.editor-model.caffine.matrix",
                                                            "cubism.editor-model.csize.height",
                                                            "cubism.editor-model.csize.width",
                                                            "cubism.editor-model.writable-image.height",
                                                            "cubism.editor-model.writable-image.int-buffer",
                                                            "cubism.editor-model.writable-image.jbuffered",
                                                            "cubism.editor-model.writable-image.width",
                                                            "cubism.editor-model.layer-input-data.class",
                                                            "cubism.editor-model.layer-input-data.layer",
                                                            "cubism.editor-model.model-source.all-glues",
                                                            "cubism.editor-model.glue-source.class",
                                                            "cubism.editor-model.glue-source.target-art-mesh-a",
                                                            "cubism.editor-model.glue-source.target-art-mesh-b",
                                                            "cubism.editor-model.model-source.all-deformers",
                                                            "cubism.editor-model.model.all-deformers",
                                                            "cubism.editor-model.warp-source.class",
                                                            "cubism.editor-model.warp.class",
                                                            "cubism.editor-model.rotation-source.class",
                                                            "cubism.editor-model.rotation.class",
                                                            "cubism.editor-model.deformer.source",
                                                            "cubism.editor-model.deformer.current-keyform",
                                                            "cubism.editor-model.deformer-form.opacity",
                                                            "cubism.editor-model.warp-source.row",
                                                            "cubism.editor-model.warp-source.col",
                                                            "cubism.editor-model.warp-source.quad-transform",
                                                            "cubism.editor-model.warp-form.positions",
                                                            "cubism.editor-model.warp-bezier-extension.class",
                                                            "cubism.editor-model.warp-bezier-extension.edit-level",
                                                            "cubism.editor-model.warp-bezier-extension.bezier-col",
                                                            "cubism.editor-model.warp-bezier-extension.bezier-row",
                                                            "cubism.editor-model.warp-bezier-extension.set-bezier-col",
                                                            "cubism.editor-model.warp-bezier-extension.set-bezier-row",
                                                            "cubism.editor-model.part-source.set-enable-draw-order-group",
                                                            "cubism.editor-model.part-source.set-use-offscreen",
                                                            "cubism.editor-model.part-source.set-invert-clipping-mask",
                                                            "cubism.editor-model.part-source.set-color-composition",
                                                            "cubism.editor-model.parameter-group.set-id",
                                                            "cubism.editor-model.rotation-source.base-angle",
                                                            "cubism.editor-model.rotation-form.angle",
                                                            "cubism.editor-model.rotation-form.origin-x",
                                                            "cubism.editor-model.rotation-form.origin-y",
                                                            "cubism.editor-model.rotation-form.scale",
                                                            "cubism.editor-model.rotation-form.reflect-x",
                                                            "cubism.editor-model.rotation-form.reflect-y",
                                                            "cubism.editor-model.parameter-controllable-source.handler",
                                                            "cubism.editor-model.parameter-controllable-handler.class",
                                                            "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                                                            "cubism.editor-model.parameter-controllable-source.set-visible",
                                                            "cubism.editor-model.parameter-controllable-source.set-locked",
                                                            "cubism.editor-model.drawable-form.set-opacity",
                                                            "cubism.editor-model.art-mesh-form.set-positions",
                                                            "cubism.editor-model.art-mesh-source.set-positions",
                                                            "cubism.editor-model.art-mesh-source.set-uvs",
                                                            "cubism.editor-model.art-mesh-source.set-indices",
                                                            "cubism.editor-model.deformer-form.set-opacity",
                                                            "cubism.editor-model.warp-source.set-row",
                                                            "cubism.editor-model.warp-source.set-col",
                                                            "cubism.editor-model.warp-source.set-quad-transform",
                                                            "cubism.editor-model.warp-form.set-positions",
                                                            "cubism.editor-model.rotation-source.set-base-angle",
                                                            "cubism.editor-model.rotation-form.set-angle",
                                                            "cubism.editor-model.rotation-form.set-origin-x",
                                                            "cubism.editor-model.rotation-form.set-origin-y",
                                                            "cubism.editor-model.rotation-form.set-scale",
                                                            "cubism.editor-model.rotation-form.set-reflect-x",
                                                            "cubism.editor-model.rotation-form.set-reflect-y",
                                                            "cubism.editor-model.complete-pack.update-deformer-palette",
                                                            "cubism.editor-history.document.class",
                                                            "cubism.editor-history.document.undo-manager",
                                                            "cubism.editor-history.manager.class",
                                                            "cubism.editor-history.manager.entries",
                                                            "cubism.editor-history.manager.position",
                                                            "cubism.editor-history.manager.set-position",
                                                            "cubism.editor-history.manager.can-undo",
                                                            "cubism.editor-history.manager.can-redo",
                                                            "cubism.editor-history.manager.add-edit",
                                                            "cubism.editor-history.manager.undo",
                                                            "cubism.editor-history.manager.redo",
                                                            "cubism.editor-history.manager.clear",
                                                            "cubism.editor-history.manager.create-group-undo-for-all-history",
                                                            "cubism.editor-history.manager.enabled-field",
                                                            "cubism.editor-history.manager.current-pos-field",
                                                            "cubism.editor-history.manager.undo-state-listener",
                                                            "cubism.editor-history.manager.undo-state-listener-remove",
                                                            "cubism.editor-history.undo-state-listener.class",
                                                            "cubism.editor-history.edit-mode.begin",
                                                            "cubism.editor-history.entry.class",
                                                            "cubism.editor-history.entry.presentation-name",
                                                            "cubism.editor-history.entry.significant",
                                                            "cubism.editor-history.manager.move-to",
                                                            "cubism.editor-history.semantic.group.class",
                                                            "cubism.editor-history.semantic.group.edits",
                                                            "cubism.editor-history.semantic.group.count",
                                                            "cubism.editor-history.semantic.property.class",
                                                            "cubism.editor-history.semantic.property.name",
                                                            "cubism.editor-history.semantic.property.object",
                                                            "cubism.editor-history.semantic.property.property",
                                                            "cubism.editor-history.semantic.property.can-redo",
                                                            "cubism.editor-history.semantic.property.previous",
                                                            "cubism.editor-history.semantic.property.post",
                                                            "cubism.editor-history.semantic.simple.class",
                                                            "cubism.editor-history.semantic.simple.target",
                                                            "cubism.editor-history.semantic.simple.undo",
                                                            "cubism.editor-history.semantic.simple.redo",
                                                            "cubism.editor-history.semantic.list.class",
                                                            "cubism.editor-history.semantic.list.target",
                                                            "cubism.editor-history.semantic.list.undo",
                                                            "cubism.editor-history.semantic.list.redo",
                                                            "cubism.editor-history.semantic.art-mesh-form.class",
                                                            "cubism.editor-history.semantic.art-mesh-form.source",
                                                            "cubism.editor-history.semantic.art-path-form.source",
                                                            "cubism.editor-history.semantic.warp-form.class",
                                                            "cubism.editor-history.semantic.rotation-form.class",
                                                            "cubism.editor-history.semantic.deformer-form.source",
                                                            "cubism.editor-history.semantic.form.guid",
                                                            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                                                            "cubism.editor-history.semantic.keyform-on-grid.class",
                                                            "cubism.editor-history.semantic.keyform-on-grid.access-key",
                                                            "cubism.editor-history.semantic.keyform-access-key.class",
                                                            "cubism.editor-history.semantic.keyform-access-key.coordinates",
                                                            "cubism.editor-history.semantic.key-on-parameter.class",
                                                            "cubism.editor-history.semantic.key-on-parameter.binding",
                                                            "cubism.editor-history.semantic.key-on-parameter.value",
                                                            "cubism.editor-history.semantic.keyform-binding.parameter",
                                                            "cubism.editor-history.semantic.add-remove.class",
                                                            "cubism.editor-history.semantic.add-remove.owner",
                                                            "cubism.editor-history.semantic.add-remove.index",
                                                            "cubism.editor-history.semantic.add-remove.is-add",
                                                            "cubism.editor-history.semantic.add-remove.parameter.class",
                                                            "cubism.editor-history.semantic.add-remove.parameter.item",
                                                            "cubism.editor-history.semantic.add-remove.part.class",
                                                            "cubism.editor-history.semantic.add-remove.part.item",
                                                            "cubism.editor-history.semantic.add-remove.drawable.class",
                                                            "cubism.editor-history.semantic.add-remove.drawable.item",
                                                            "cubism.editor-history.semantic.add-remove.deformer.class",
                                                            "cubism.editor-history.semantic.add-remove.deformer.item",
                                                            "cubism.editor-history.semantic.add-remove.parameter-group.class",
                                                            "cubism.editor-history.semantic.add-remove.parameter-group.item",
                                                            "cubism.editor-history.semantic.part-membership.class",
                                                            "cubism.editor-history.semantic.part-membership.part",
                                                            "cubism.editor-history.semantic.part-membership.child",
                                                            "cubism.editor-history.semantic.part-membership.index",
                                                            "cubism.editor-history.semantic.part-membership.is-add",
                                                            "cubism.editor-history.semantic.add-remove.affecter.class",
                                                            "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
                                                            "cubism.editor-history.semantic.add-remove.auto-deformer-node.class",
                                                            "cubism.editor-history.semantic.add-remove.child-layer.class",
                                                            "cubism.editor-history.semantic.add-remove.child-layer.item",
                                                            "cubism.editor-history.semantic.add-remove.extension.class",
                                                            "cubism.editor-history.semantic.add-remove.extension.item",
                                                            "cubism.editor-history.semantic.add-remove.layer-input.class",
                                                            "cubism.editor-history.semantic.add-remove.layer-input.guid",
                                                            "cubism.editor-history.semantic.add-remove.marker-attr.class",
                                                            "cubism.editor-history.semantic.add-remove.marker-attr.item",
                                                            "cubism.editor-history.semantic.add-remove.model-image-group.class",
                                                            "cubism.editor-history.semantic.add-remove.model-image-group.item",
                                                            "cubism.editor-history.semantic.add-remove.model-image-input.class",
                                                            "cubism.editor-history.semantic.add-remove.model-image-input.item",
                                                            "cubism.editor-history.semantic.add-remove.model-image.class",
                                                            "cubism.editor-history.semantic.add-remove.model-image.item",
                                                            "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
                                                            "cubism.editor-history.semantic.add-remove.param-ctrl-group.item",
                                                            "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
                                                            "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
                                                            "cubism.editor-history.semantic.add-remove.raw-image.class",
                                                            "cubism.editor-history.semantic.add-remove.raw-image.item",
                                                            "cubism.editor-history.semantic.add-remove.step-frame.class",
                                                            "cubism.editor-history.semantic.add-remove.step-frame.item",
                                                            "cubism.editor-history.semantic.add-remove.texture-atlas.class",
                                                            "cubism.editor-history.semantic.add-remove.texture-atlas.item",
                                                            "cubism.editor-history.semantic.add-remove.track.class",
                                                            "cubism.editor-history.semantic.add-remove.track.item",
                                                            "cubism.editor-history.semantic.art-path-brush-add-remove.brush",
                                                            "cubism.editor-history.semantic.art-path-brush-add-remove.class",
                                                            "cubism.editor-history.semantic.art-path-brush-add-remove.is-add",
                                                            "cubism.editor-history.semantic.atlas-update.after",
                                                            "cubism.editor-history.semantic.atlas-update.before",
                                                            "cubism.editor-history.semantic.atlas-update.class",
                                                            "cubism.editor-history.semantic.auto-face-slider.after",
                                                            "cubism.editor-history.semantic.auto-face-slider.before",
                                                            "cubism.editor-history.semantic.auto-face-slider.class",
                                                            "cubism.editor-history.semantic.auto-face-slider.obj",
                                                            "cubism.editor-history.semantic.auto-face-slider.slider",
                                                            "cubism.editor-history.semantic.auto-face-slider.slider-value",
                                                            "cubism.editor-history.semantic.auto-yure-manager.class",
                                                            "cubism.editor-history.semantic.auto-yure-manager.deformer",
                                                            "cubism.editor-history.semantic.auto-yure-manager.parameter",
                                                            "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                                                            "cubism.editor-history.semantic.auto-yure-manager.undo-status",
                                                            "cubism.editor-history.semantic.auto-yure-status-config.enabled",
                                                            "cubism.editor-history.semantic.auto-yure-status-config.entries",
                                                            "cubism.editor-history.semantic.auto-yure-status-config.flip",
                                                            "cubism.editor-history.semantic.auto-yure-status-config.root-direction",
                                                            "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right",
                                                            "cubism.editor-history.semantic.auto-yure-status.class",
                                                            "cubism.editor-history.semantic.auto-yure-status.parameter",
                                                            "cubism.editor-history.semantic.auto-yure-status.redo-config",
                                                            "cubism.editor-history.semantic.auto-yure-status.target-extensions",
                                                            "cubism.editor-history.semantic.auto-yure-status.undo-config",
                                                            "cubism.editor-history.semantic.custom-empty-undo.class",
                                                            "cubism.editor-history.semantic.custom-empty-undo.custom-id",
                                                            "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                                                            "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                                                            "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method",
                                                            "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                                                            "cubism.editor-history.semantic.deformer-original-shape.class",
                                                            "cubism.editor-history.semantic.deformer-original-shape.deformer",
                                                            "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                                                            "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                                                            "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                                                            "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                                                            "cubism.editor-history.semantic.editor-extension-add-remove.class",
                                                            "cubism.editor-history.semantic.editor-extension-add-remove.extension",
                                                            "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
                                                            "cubism.editor-history.semantic.extension.guid",
                                                            "cubism.editor-history.semantic.form-animation-all.class",
                                                            "cubism.editor-history.semantic.form-animation-all.form-animation-set",
                                                            "cubism.editor-history.semantic.form-animation-all.post-frames",
                                                            "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                                                            "cubism.editor-history.semantic.form-animation-all.prev-frames",
                                                            "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                                                            "cubism.editor-history.semantic.form-animation.class",
                                                            "cubism.editor-history.semantic.form-animation.form-animation-set",
                                                            "cubism.editor-history.semantic.form-animation.frame-pos",
                                                            "cubism.editor-history.semantic.form-animation.is-local",
                                                            "cubism.editor-history.semantic.form-animation.post-frames",
                                                            "cubism.editor-history.semantic.form-animation.prev-frames",
                                                            "cubism.editor-history.semantic.form-animation.selected-guids",
                                                            "cubism.editor-history.semantic.lambda-undo.class",
                                                            "cubism.editor-history.semantic.lambda-undo.redo-func",
                                                            "cubism.editor-history.semantic.lambda-undo.target-data",
                                                            "cubism.editor-history.semantic.lambda-undo.undo-func",
                                                            "cubism.editor-history.semantic.local-simple-undo.class",
                                                            "cubism.editor-history.semantic.local-simple-undo.on-redo",
                                                            "cubism.editor-history.semantic.local-simple-undo.on-undo",
                                                            "cubism.editor-history.semantic.morph-target-add.class",
                                                            "cubism.editor-history.semantic.morph-target-add.is-add",
                                                            "cubism.editor-history.semantic.morph-target-add.obj",
                                                            "cubism.editor-history.semantic.morph-target-base-param.class",
                                                            "cubism.editor-history.semantic.morph-target-base-param.new-entries",
                                                            "cubism.editor-history.semantic.morph-target-base-param.old-entries",
                                                            "cubism.editor-history.semantic.morph-target-param.class",
                                                            "cubism.editor-history.semantic.morph-target-param.new-value",
                                                            "cubism.editor-history.semantic.morph-target-param.old-value",
                                                            "cubism.editor-history.semantic.param-ctrl-element.element",
                                                            "cubism.editor-history.semantic.param-ctrl-element.get-guid",
                                                            "cubism.editor-history.semantic.param-ctrl-element.is-add",
                                                            "cubism.editor-history.semantic.param-ctrl-marker.class",
                                                            "cubism.editor-history.semantic.param-ctrl-point.class",
                                                            "cubism.editor-model.mv-param-ctrl-group.head-guid",
                                                            "cubism.editor-history.semantic.part-membership.handler.child",
                                                            "cubism.editor-history.semantic.part-membership.handler.class",
                                                            "cubism.editor-history.semantic.part-membership.handler.index",
                                                            "cubism.editor-history.semantic.part-membership.handler.is-add",
                                                            "cubism.editor-history.semantic.part-membership.handler.part",
                                                            "cubism.editor-history.semantic.undoable.can-redo",
                                                            "cubism.editor-history.semantic.undoable.class",
                                                            "cubism.editor-history.semantic.warp-deformer.source",
                                                            "cubism.editor-history.semantic.add-remove.affecter.item",
                                                            "cubism.editor-history.semantic.art-mesh-topology.class",
                                                            "cubism.editor-history.semantic.art-mesh-topology.culling",
                                                            "cubism.editor-history.semantic.art-mesh-topology.indices",
                                                            "cubism.editor-history.semantic.art-mesh-topology.original",
                                                            "cubism.editor-history.semantic.art-mesh-topology.positions",
                                                            "cubism.editor-history.semantic.art-mesh-topology.uvs",
                                                            "cubism.editor-history.semantic.basic-data.art-mesh.class",
                                                            "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                                                            "cubism.editor-history.semantic.basic-data.art-path.class",
                                                            "cubism.editor-history.semantic.basic-data.class",
                                                            "cubism.editor-history.semantic.basic-data.glue.class",
                                                            "cubism.editor-history.semantic.basic-data.local-name",
                                                            "cubism.editor-history.semantic.basic-data.locked",
                                                            "cubism.editor-history.semantic.basic-data.original",
                                                            "cubism.editor-history.semantic.basic-data.part.class",
                                                            "cubism.editor-history.semantic.basic-data.rotation.class",
                                                            "cubism.editor-history.semantic.basic-data.visible",
                                                            "cubism.editor-history.semantic.basic-data.warp.class",
                                                            "cubism.editor-history.semantic.basic-data.warp.col",
                                                            "cubism.editor-history.semantic.basic-data.warp.row",
                                                            "cubism.editor-history.semantic.entry.post-selection",
                                                            "cubism.editor-history.semantic.entry.pre-selection",
                                                            "cubism.editor-history.semantic.glue-form.source",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.after",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.before",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.class",
                                                            "cubism.editor-history.semantic.keyform-grid-undo.target",
                                                            "cubism.editor-history.semantic.selection.class",
                                                            "cubism.editor-history.semantic.art-mesh-selection.class",
                                                            "cubism.editor-history.semantic.art-mesh-selection.source",
                                                            "cubism.editor-history.semantic.art-mesh-selection.point-selector",
                                                            "cubism.editor-history.semantic.selection-snapshot.class",
                                                            "cubism.editor-history.semantic.selection-snapshot.copy",
                                                            "cubism.editor-history.gesture.view.action-manager",
                                                            "cubism.editor-history.gesture.action-manager.current-action",
                                                            "cubism.editor-history.gesture.box-action-kind.code",
                                                            "cubism.editor-history.gesture.point-hit.point",
                                                            "cubism.editor-history.gesture.modeling-selector.class",
                                                            "cubism.editor-history.gesture.mesh-point.source",
                                                            "cubism.editor-history.gesture.rotation-point.class",
                                                            "cubism.editor-history.gesture.rotation-point.source",
                                                            "cubism.editor-model.controller-extension.class",
                                                            "cubism.editor-model.controller-extension.control-points",
                                                            "cubism.editor-model.controller-extension.control-curves",
                                                            "cubism.editor-model.controller-extension.edit-level",
                                                            "cubism.editor-model.controller-extension.locking",
                                                            "cubism.editor-model.effect-parameter-groups.groups",
                                                            "cubism.editor-history.semantic.part-form.source",
                                                            "cubism.editor-history.semantic.morph-target-param.morph-target",
                                                            "cubism.editor-history.semantic.scene-basic-data.class",
                                                            "cubism.editor-history.semantic.scene-basic-data.original",
                                                            "cubism.editor-history.semantic.track-basic-data.class",
                                                            "cubism.editor-history.semantic.track-basic-data.original",
                                                            "cubism.editor-history.semantic.form-animation.selected-objects",
                                                            "object-context-menu.parameter.group-row.class",
                                                            "object-context-menu.parameter.group-row.source",
                                                            "object-context-menu.parameter.row-parameters",
                                                            "object-context-menu.workspace.selector",
                                                            "object-context-menu.workspace.selected",
                                                            "object-context-menu.workspace.selection.class",
                                                            "object-context-menu.workspace.selection-source",
                                                            "object-context-menu.warp.class",
                                                            "object-context-menu.rotation.class",
                                                            "object-context-menu.art-mesh.class",
                                                            "object-context-menu.part.class",
                                                            "object-context-menu.glue.class",
                                                            "object-context-menu.parameter.class",
                                                            "object-context-menu.parameter-group.class",
                                                            "object-context-menu.object-id",
                                                            "object-context-menu.parameter-id",
                                                            "object-context-menu.parameter-group-id",
                                                            "object-context-menu.id-value",
                                                            "object-context-menu.menu-item.create",
                                                            "object-context-menu.menu.append",
                                                            "object-context-menu.workspace.menu.append",
                                                            "object-context-menu.submenu.append",
                                                            "object-context-menu.menu-separator.create",
                                                            "object-context-menu.submenu.create",
                                                            "object-context-menu.menu.items",
                                                            "object-context-menu.menu-item.label",
                                                            "object-context-menu.parameter-point.guid-value",
                                                            "object-context-menu.menu.component",
                                                            "cubism.editor-model.keyform-grid.bindings",
                                                            "cubism.editor-model.keyform-grid.keyforms-on-grid",
                                                            "cubism.editor-model.keyform-on-grid.form-guid",
                                                            "cubism.editor-model.keyform-binding.class",
                                                            "cubism.editor-model.keyform-binding.parameter-id",
                                                            "cubism.editor-model.keyform-binding.parameter-guid",
                                                            "cubism.editor-model.keyform-binding.keys",
                                                            "cubism.editor-model.keyform-grid.find-binding",
                                                            "cubism.editor-model.keyform-grid.reverse-parameter",
                                                            "cubism.editor-model.keyform-grid.change-parameter",
                                                            "cubism.editor-model.keyform-grid.add-key",
                                                            "cubism.editor-model.keyform-grid-source.set-initial-keyform",
                                                            "cubism.editor-model.keyform-grid.remove-key",
                                                            "cubism.editor-model.keyform-grid.remove-all-key",
                                                            "cubism.editor-model.keyform-grid.rearrange-keys",
                                                            "cubism.editor-model.parameter-controllable.calculated-form",
                                                            "cubism.editor-model.parameter-controllable-source.default-key-form",
                                                            "cubism.editor-model.deformer.transform-local-to-canvas",
                                                            "cubism.editor-model.deformer.transform-canvas-to-local"),
                                                    union(
                                                            union(
                                                                    union(
                                                                            union(
                                                                                    EditorPhysicsReadSelectorContract
                                                                                            .REQUIRED_ALIASES,
                                                                                    EditorPhysicsBakeSelectorContract
                                                                                            .REQUIRED_ALIASES),
                                                                            union(
                                                                                    union(
                                                                                            EditorAutoYureReadSelectorContract
                                                                                                    .REQUIRED_ALIASES,
                                                                                            EditorAutoYureWriteSelectorContract
                                                                                                    .REQUIRED_ALIASES),
                                                                                    union(
                                                                                            union(
                                                                                                    union(
                                                                                                            EditorRotate3DReadSelectorContract
                                                                                                                    .REQUIRED_ALIASES,
                                                                                                            EditorRotate3DWriteSelectorContract
                                                                                                                    .REQUIRED_ALIASES),
                                                                                                    union(
                                                                                                            union(
                                                                                                                    union(
                                                                                                                            EditorParameterControllerReadSelectorContract
                                                                                                                                    .REQUIRED_ALIASES,
                                                                                                                            EditorParameterControllerWriteSelectorContract
                                                                                                                                    .REQUIRED_ALIASES),
                                                                                                                    EditorParameterControllerTimelineSelectorContract
                                                                                                                            .REQUIRED_ALIASES),
                                                                                                            EditorAutoFaceWriteSelectorContract
                                                                                                                    .REQUIRED_ALIASES)),
                                                                                            union(
                                                                                                    union(
                                                                                                            EditorEffectParameterGroupsReadSelectorContract
                                                                                                                    .REQUIRED_ALIASES,
                                                                                                            EditorEffectParameterGroupsWriteSelectorContract
                                                                                                                    .REQUIRED_ALIASES),
                                                                                                    union(
                                                                                                            EditorMotionSyncReadSelectorContract
                                                                                                                    .REQUIRED_ALIASES,
                                                                                                            union(
                                                                                                                    EditorMotionSyncWriteSelectorContract
                                                                                                                            .REQUIRED_ALIASES,
                                                                                                                    union(
                                                                                                                            EditorMotionSyncBakeSelectorContract
                                                                                                                                    .REQUIRED_ALIASES,
                                                                                                                            union(
                                                                                                                                    EditorTemporaryMotionSyncReadSelectorContract
                                                                                                                                            .REQUIRED_ALIASES,
                                                                                                                                    EditorTemporaryMotionSyncWriteSelectorContract
                                                                                                                                            .REQUIRED_ALIASES)))))))),
                                                                    union(
                                                                            union(
                                                                                    EditorAnimationReadSelectorContract
                                                                                            .REQUIRED_ALIASES,
                                                                                    union(
                                                                                            union(
                                                                                                    EditorAnimationTimelineReadSelectorContract
                                                                                                            .REQUIRED_ALIASES,
                                                                                                    union(
                                                                                                            EditorAnimationTimelineEditSelectorContract
                                                                                                                    .WRITE_REQUIRED_ALIASES,
                                                                                                            union(
                                                                                                                    EditorAnimationTimelineEditSelectorContract
                                                                                                                            .SET_VALUE_CURVE_EXTENSION_ALIASES,
                                                                                                                    EditorAnimationTimelineEditSelectorContract
                                                                                                                            .PASTE_PARAMETER_EXTENSION_ALIASES))),
                                                                                            union(
                                                                                                    EditorAnimationSceneOperationSelectorContract
                                                                                                            .PLAYBACK_REQUIRED_ALIASES,
                                                                                                    union(
                                                                                                            union(
                                                                                                                    union(
                                                                                                                            EditorAnimationSceneOperationSelectorContract
                                                                                                                                    .SCENE_EDIT_REQUIRED_ALIASES,
                                                                                                                            EditorAnimationSceneOperationSelectorContract
                                                                                                                                    .LOOP_MOTION_EDIT_ASSIST_EXTENSION_ALIASES),
                                                                                                                    EditorAnimationSceneOperationSelectorContract
                                                                                                                            .DURATION_LOCK_EXTENSION_ALIASES),
                                                                                                            EditorAnimationSceneOperationSelectorContract
                                                                                                                    .EVAL_REQUIRED_ALIASES)))),
                                                                            union(
                                                                                    EditorAnimationResourceSelectorContract
                                                                                            .WRITE_REQUIRED_ALIASES,
                                                                                    EditorAnimationResourceSelectorContract
                                                                                            .RESET_ALL_VIEW_CONTEXT_EXTENSION_ALIASES))),
                                                            EditorModelInstanceReadSelectorContract.REQUIRED_ALIASES)),
                                            union(
                                                    union(
                                                            INSPECTOR_WRITE_ALIASES,
                                                            union(
                                                                    TEXTURE_ATLAS_ALIASES,
                                                                    union(
                                                                            union(
                                                                                    EditorTextureSelectorContract
                                                                                            .WRITE_REQUIRED_ALIASES,
                                                                                    EditorTextureSelectorContract
                                                                                            .REMOVE_RAW_IMAGE_ALIASES),
                                                                            EditorInspectorDrawableWriteSelectorContract
                                                                                    .REQUIRED_ALIASES))),
                                                    union(
                                                            union(
                                                                    EditorObjectHierarchyEditSelectorContract
                                                                            .REQUIRED_ALIASES,
                                                                    EditorObjectHierarchyEditSelectorContract
                                                                            .APPLY_TO_CHILDREN_REQUIRED_ALIASES),
                                                            union(
                                                                    EditorObjectHierarchyEditSelectorContract
                                                                            .RENAME_REQUIRED_ALIASES,
                                                                    union(
                                                                            EditorObjectHierarchyEditSelectorContract
                                                                                    .ART_MESH_CREATE_REQUIRED_ALIASES,
                                                                            union(
                                                                                    EditorObjectHierarchyEditSelectorContract
                                                                                            .HIT_TEST_ART_MESH_CREATE_REQUIRED_ALIASES,
                                                                                    union(
                                                                                            EditorObjectReadSelectorContract
                                                                                                    .HIT_TEST_READ_ALIASES,
                                                                                            union(
                                                                                                    EditorObjectHierarchyEditSelectorContract
                                                                                                            .GLUE_CREATE_REQUIRED_ALIASES,
                                                                                                    union(
                                                                                                            TEXTURE_ATLAS_ALIASES,
                                                                                                            union(
                                                                                                                    EditorIntegrationWebSocketSelectorContract
                                                                                                                            .REQUIRED_ALIASES,
                                                                                                                    EditorIntegrationSettingsDialogSelectorContract
                                                                                                                            .BOUND_ALIASES))))))))))))));

    /**
     * Aliases exclusive to the Cubism 5.3.02 Part Inspector entries (clip
     * mask / alpha composition / instance-level part access); absent from the
     * 5.2 record, so they are removed from the 5.2 manifest alias set while
     * shared aliases (including the Glue drawable ArtMesh resolution aliases)
     * are preserved.
     */
    private static final Set<String> PART_INSPECTOR_5302_ONLY_ALIASES = Set.of(
            "cubism.editor-model.part.current-keyform",
            "cubism.editor-model.part-source.clip-guid-list",
            "cubism.editor-model.part-source.alpha-composition",
            "cubism.editor-model.part-source.set-alpha-composition",
            "cubism.editor-model.part-source.set-use-offscreen",
            "cubism.editor-model.part-source.set-invert-clipping-mask",
            "cubism.editor-model.part-source.set-color-composition",
            "cubism.editor-model.alpha-composition.class",
            "cubism.editor-model.alpha-composition.over",
            "cubism.editor-model.alpha-composition.atop",
            "cubism.editor-model.alpha-composition.out",
            "cubism.editor-model.alpha-composition.conjoint",
            "cubism.editor-model.alpha-composition.disjoint");

    private static final Set<String> PART_OPACITY_ADDITIVE_ALIASES = Set.of(
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.model.parts",
            "cubism.editor-model.part.class",
            "cubism.editor-model.part.source",
            "cubism.editor-model.part.current-keyform",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.parent",
            "cubism.editor-model.part-source.handler",
            "cubism.editor-model.part-handler.class",
            "cubism.editor-model.part-handler.create-undo-for-all-edit",
            "cubism.editor-model.part-form.class",
            "cubism.editor-model.part-form.opacity",
            "cubism.editor-model.part-form.set-opacity",
            "cubism.editor-model.part-id.class",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.complete-pack.update-part-palette");
    private static final Set<String> PART_NAME_ADDITIVE_ALIASES = Set.of(
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.model.parts",
            "cubism.editor-model.part.class",
            "cubism.editor-model.part.source",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.local-name",
            "cubism.editor-model.part-source.set-local-name",
            "cubism.editor-model.part-id.value");

    /**
     * GetObject extended read members that exist only on Cubism 5.3.02+ hosts
     * (offscreen/clipping/blend part reads, part-form visual reads, and the
     * alpha-composition enum carriers); absent from the 5.2 record, so they are
     * removed from the 5.2 manifest alias set and GetObject Part/ArtMesh reads
     * stay fail-closed there.
     */
    private static final Set<String> GET_OBJECT_5302_ONLY_ALIASES = Set.of(
            "cubism.editor-model.part-source.use-offscreen",
            "cubism.editor-model.part-source.clip-guid-list",
            "cubism.editor-model.part-source.invert-clipping-mask",
            "cubism.editor-model.part-source.color-composition",
            "cubism.editor-model.part-source.alpha-composition",
            "cubism.editor-model.art-mesh-source.alpha-composition",
            "cubism.editor-model.alpha-composition.values",
            "cubism.editor-model.part-form.class",
            "cubism.editor-model.part-form.opacity",
            "cubism.editor-model.part-form.multiply-color",
            "cubism.editor-model.part-form.screen-color");

    /**
     * @param artifact digest of the host jar
     * @return the profile suffix used to name this slice's bundled resources
     *     (for example {@code 5.3.02}), derived from the reviewed record rather
     *     than from any version the host reports
     * @throws IllegalArgumentException if the artifact is not a reviewed Editor
     *     model build
     */
    public static String resourceProfileForArtifact(final HostArtifactDigest artifact) {
        return forArtifact(artifact).profileId().substring("cubism-".length());
    }

    // <version-matrix:em-sets>
    private static Set<String> cubism5_0_00Capabilities() {
        return Set.of(
                "cubism.editor-history.move",
                "cubism.editor-history.read",
                "cubism.editor-history.semantic-read",
                "cubism.editor-model.animation-playback",
                "cubism.editor-model.animation-scene-edit",
                "cubism.editor-model.animation-timeline.read",
                "cubism.editor-model.animation-timeline.write",
                "cubism.editor-model.animation.read",
                "cubism.editor-model.art-mesh-clip-mask.read",
                "cubism.editor-model.art-mesh.evaluated-read",
                "cubism.editor-model.art-mesh.inspector-write",
                "cubism.editor-model.art-mesh.morph-authoring",
                "cubism.editor-model.art-mesh.parameter-bindings.write",
                "cubism.editor-model.art-mesh.parameter-interpolation.read",
                "cubism.editor-model.art-mesh.parameter-interpolation.write",
                "cubism.editor-model.art-mesh.write",
                "cubism.editor-model.clip-mask.write",
                "cubism.editor-model.default-keyform-lock.read",
                "cubism.editor-model.default-keyform-lock.write",
                "cubism.editor-model.deformer-inspector.write",
                "cubism.editor-model.edit-level.read",
                "cubism.editor-model.edit-level.write",
                "cubism.editor-model.edit.deformer.add-rotation-deformer",
                "cubism.editor-model.edit.deformer.add-warp-deformer",
                "cubism.editor-model.edit.deformer.edit-rotation-deformer",
                "cubism.editor-model.edit.deformer.edit-warp-deformer",
                "cubism.editor-model.edit.deformer.get-deformer-structure",
                "cubism.editor-model.edit.parameter-key.add-parameter-key",
                "cubism.editor-model.edit.parameter-key.delete-parameter-key",
                "cubism.editor-model.edit.parameter-key.get-objects-by-parameter-keys",
                "cubism.editor-model.edit.parameter-key.get-parameter-keys",
                "cubism.editor-model.edit.parameter-key.move-parameter-key",
                "cubism.editor-model.edit.parameter-structure.add-parameter",
                "cubism.editor-model.edit.parameter-structure.add-parameter-group",
                "cubism.editor-model.edit.parameter-structure.delete-parameter",
                "cubism.editor-model.edit.parameter-structure.delete-parameter-group",
                "cubism.editor-model.edit.parameter-structure.edit-parameter",
                "cubism.editor-model.edit.parameter-structure.edit-parameter-group",
                "cubism.editor-model.edit.parameter-structure.get-parameter-structure",
                "cubism.editor-model.edit.parameter-structure.move-parameter",
                "cubism.editor-model.edit.parameter-structure.move-parameter-group",
                "cubism.editor-model.edit.part-object.add-part",
                "cubism.editor-model.edit.part-object.delete-object",
                "cubism.editor-model.edit.part-object.edit-art-mesh",
                "cubism.editor-model.edit.part-object.edit-glue",
                "cubism.editor-model.edit.part-object.edit-part",
                "cubism.editor-model.edit.part-object.get-object",
                "cubism.editor-model.edit.part-object.get-part-structure",
                "cubism.editor-model.edit.part-object.move-object-on-parts-palette",
                "cubism.editor-model.edit.selection.add-selected-objects",
                "cubism.editor-model.edit.selection.clear-selected-objects",
                "cubism.editor-model.edit.selection.get-selected-objects",
                "cubism.editor-model.edit.session.edit-begin",
                "cubism.editor-model.edit.session.edit-end",
                "cubism.editor-model.edit.session.edit-send-log",
                "cubism.editor-model.edit.session.edit-send-progress",
                "cubism.editor-model.edit.session.get-is-edit-approval",
                "cubism.editor-model.edit.session.notify-undo-cancel",
                "cubism.editor-model.glue-inspector.write",
                "cubism.editor-model.glue-weights.write",
                "cubism.editor-model.glue.parameter-bindings.write",
                "cubism.editor-model.model-instance.read",
                "cubism.editor-model.model-name.write",
                "cubism.editor-model.model-profile.read",
                "cubism.editor-model.morph-target.read",
                "cubism.editor-model.morph-target.write",
                "cubism.editor-model.native-control-appearance.read",
                "cubism.editor-model.native-control-appearance.write",
                "cubism.editor-model.object-hierarchy.apply-deformer-to-children",
                "cubism.editor-model.object-hierarchy.art-mesh.create",
                "cubism.editor-model.object-hierarchy.edit",
                "cubism.editor-model.object-hierarchy.rename",
                "cubism.editor-model.objects.read",
                "cubism.editor-model.parameter-bindings.invert",
                "cubism.editor-model.parameter-bindings.read",
                "cubism.editor-model.parameter-bindings.transfer",
                "cubism.editor-model.parameter-combined.write",
                "cubism.editor-model.parameter-definition.write",
                "cubism.editor-model.parameter-groups.read",
                "cubism.editor-model.parameter-selection.write",
                "cubism.editor-model.parameter-structure.write",
                "cubism.editor-model.part-basic-settings.read",
                "cubism.editor-model.part-basic-settings.write",
                "cubism.editor-model.part-inspector.id-write",
                "cubism.editor-model.part-name.read",
                "cubism.editor-model.part-name.write",
                "cubism.editor-model.part-opacity.read",
                "cubism.editor-model.part-structure.write",
                "cubism.editor-model.part-tree.read",
                "cubism.editor-model.physics.read",
                "cubism.editor-model.physics.write",
                "cubism.editor-model.physics.bake",
                "cubism.editor-model.psd.raw-image.export",
                "cubism.editor-model.psd.raw-image.replace",
                "cubism.editor-model.psd.snapshot.read",
                "cubism.editor-model.read",
                "cubism.editor-model.render.read",
                "cubism.editor-model.rotation-deformer.parameter-bindings.write",
                "cubism.editor-model.rotation-deformer.write",
                "cubism.editor-model.selection.read",
                "cubism.editor-model.selection.write",
                "cubism.editor-model.source-triangulation.read",
                "cubism.editor-model.statistics.read",
                "cubism.editor-model.target-version.read",
                "cubism.editor-model.target-version.write",
                "cubism.editor-model.texture-pixels.read",
                "cubism.editor-model.texture.read",
                "cubism.editor-model.texture.register-bind",
                "cubism.editor-model.texture.write",
                "cubism.editor-model.undo.revert",
                "cubism.editor-model.warp-deformer.parameter-bindings.write",
                "cubism.editor-model.warp-deformer.write",
                "cubism.editor-model.warp-mirror",
                "cubism.editor-model.write",
                "cubism.mesh-tool.session",
                "cubism.modeling-tool.selection-brush",
                "cubism.editor-model.auto-face.write",
                "cubism.editor-model.moc-export.display-info",
                "cubism.editor-model.effect-parameter-groups.read",
                "cubism.editor-model.effect-parameter-groups.write",
                "cubism.editor-model.moc-export.read",
                "cubism.texture-atlas.auto-layout-hook",
                "cubism.texture-atlas.data-model-hook",
                "cubism.texture-atlas.dialog-injection",
                "cubism.texture-atlas.layout.write",
                "cubism.texture-atlas.native-layout-invocation",
                "ui.object-context-menu.contribute",
                "cubism.editor-model.animation-eval",
                "cubism.editor-model.art-path-inspector.write",
                "cubism.editor-model.motion-sync.bake",
                "cubism.editor-model.motion-sync.read",
                "cubism.editor-model.motion-sync.write",
                EditorTemporaryMotionSyncReadSelectorContract.CAPABILITY_ID,
                EditorTemporaryMotionSyncWriteSelectorContract.CAPABILITY_ID,
                EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID,
                EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID,
                EditorParameterBindingWriteSelectorContract.ART_PATH_CAPABILITY_ID,
                EditorParameterInterpolationSelectorContract.ART_PATH_CAPABILITY_ID,
                EditorAnimationResourceSelectorContract.READ_CAPABILITY_ID,
                EditorAnimationResourceSelectorContract.WRITE_CAPABILITY_ID);
    }

    private static Set<String> cubism5_0_01Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_0_02Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_0_03Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_0_04Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_0_05Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_0_06Capabilities() {
        return cubism5_0_00Capabilities();
    }

    private static Set<String> cubism5_1_00Capabilities() {
        return union(
                cubism5_0_00Capabilities(),
                Set.of(
                        "cubism.editor-model.auto-yure.read",
                        "cubism.editor-model.auto-yure.write",
                        "cubism.editor-model.rotate-3d.read",
                        "cubism.editor-model.rotate-3d.write",
                        "cubism.integration.edit-api-bridge.dispatch",
                        "cubism.integration.external-app-settings.edit-toggle"));
    }

    private static Set<String> cubism5_1_01Capabilities() {
        return cubism5_1_00Capabilities();
    }

    private static Set<String> cubism5_1_02Capabilities() {
        return cubism5_1_00Capabilities();
    }

    private static Set<String> cubism5_1_03Capabilities() {
        return cubism5_1_02Capabilities();
    }

    private static Set<String> cubism5_2_00Capabilities() {
        return union(
                cubism5_1_02Capabilities(),
                Set.of(
                        "cubism.editor-model.parameter-controller.read",
                        "cubism.editor-model.parameter-controller.write",
                        EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID));
    }

    private static Set<String> cubism5_2_01Capabilities() {
        return cubism5_2_00Capabilities();
    }

    private static Set<String> cubism5_2_02Capabilities() {
        return cubism5_2_00Capabilities();
    }

    private static Set<String> cubism5_3_00Capabilities() {
        return union(
                cubism5_2_00Capabilities(),
                Set.of(
                        "cubism.editor-model.part-inspector.write",
                        "cubism.editor-model.part-opacity.write",
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerSelectLockSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerGroupBlendSelectorContract.CAPABILITY_ID));
    }

    private static Set<String> cubism5_3_01Capabilities() {
        return cubism5_3_00Capabilities();
    }

    private static Set<String> cubism5_3_04Capabilities() {
        return cubism5_3_00Capabilities();
    }

    private static Set<String> cubism5_0_00Aliases() {
        return union(
                union(
                        SIMPLE_UNDO_50_ALIASES,
                        Set.of(
                                "cubism.editor-model.track-model-instance.model-instance",
                                "cubism.editor-model.track-motion-exportable.class",
                                "cubism.editor-model.track-model.eye-blink",
                                "cubism.editor-model.track-model.lip-sync",
                                "cubism.editor-model.track-model.form-edit",
                                "cubism.editor-model.effect-form-edit.class",
                                "cubism.editor-model.effect-form-edit.apply-edit-result",
                                "cubism.editor-model.effect-form-edit.set-apply-edit-result",
                                "cubism.editor-model.effect-form-edit.local-form-animation",
                                "cubism.editor-model.effect-form-edit.set-local-form-animation",
                                "cubism.editor-model.effect-form-edit.flatten-view",
                                "cubism.editor-model.effect-form-edit.set-flatten-view",
                                "cubism.editor-model.form-animation-set.reset-keyframe",
                                "cubism.editor-model.form-animation-set.is-same-topology",
                                "cubism.editor-model.form-key-forms.time-remapping",
                                "cubism.editor-model.form-key-forms.parent-deformer-guid",
                                "cubism.editor-model.form-key-forms.interpolated-form",
                                "cubism.editor-model.form-frame.original-form",
                                "cubism.editor-model.effect.active",
                                "cubism.editor-model.effect.set-active",
                                "cubism.editor-model.effect-eye-blink.class",
                                "cubism.editor-model.effect-eye-blink.name",
                                "cubism.editor-model.effect-eye-blink.set-name",
                                "cubism.editor-model.effect-eye-blink.param-attr-ids",
                                "cubism.editor-model.effect-eye-blink.set-param-attr-ids",
                                "cubism.editor-model.effect-eye-blink.invert",
                                "cubism.editor-model.effect-eye-blink.relative",
                                "cubism.editor-model.effect-lip-sync.class",
                                "cubism.editor-model.effect-lip-sync.name",
                                "cubism.editor-model.effect-lip-sync.set-name",
                                "cubism.editor-model.effect-lip-sync.param-attr-ids",
                                "cubism.editor-model.effect-lip-sync.set-param-attr-ids",
                                "cubism.editor-model.effect-lip-sync.invert",
                                "cubism.editor-model.effect-lip-sync.set-invert",
                                "cubism.editor-model.effect-lip-sync.relative",
                                "cubism.editor-model.effect-lip-sync.set-relative",
                                "cubism.editor-model.effect-lip-sync.sync-track-guid",
                                "cubism.editor-model.attr-id.create",
                                "cubism.editor-model.carray-list.create",
                                "cubism.editor-model.track-guid.from-uuid",
                                "cubism.editor-model.attr.get-option-param",
                                "cubism.editor-model.attr.set-option-param",
                                "cubism.editor-model.attr.option-param",
                                "cubism.editor-model.attr.option-key-fade-in-msec",
                                "cubism.editor-model.attr.option-key-fade-out-msec",
                                "cubism.editor-model.animation-template-data.class",
                                "cubism.editor-model.animation-template-data.create",
                                "cubism.editor-model.animation-template-data.rows",
                                "cubism.editor-model.animation-template-data.start",
                                "cubism.editor-model.animation-template-data.end",
                                "cubism.editor-model.selected-attr-row-info.class",
                                "cubism.editor-model.selected-attr-row-info.create",
                                "cubism.editor-model.selected-attr-row-info.attr-id",
                                "cubism.editor-model.selected-attr-row-info.keyframes",
                                "cubism.editor-model.selected-attr-row-info.values",
                                "cubism.editor-model.selected-attr-row-info.points",
                                "cubism.editor-model.selected-attr-row-info.types",
                                "cubism.editor-model.selected-attr-row-info.bezier-handles",
                                "cubism.editor-model.selected-attr-row-info.range-min",
                                "cubism.editor-model.selected-attr-row-info.range-max",
                                "cubism.editor-model.selected-attr-row-info.order-number",
                                "cubism.editor-command.canvas.edit-mode",
                                "cubism.editor-command.canvas.is-editing",
                                "cubism.editor-history.document.class",
                                "cubism.editor-history.document.undo-manager",
                                "cubism.editor-history.edit-mode.begin",
                                "cubism.editor-history.entry.class",
                                "cubism.editor-history.entry.presentation-name",
                                "cubism.editor-history.entry.significant",
                                "cubism.editor-history.manager.add-edit",
                                "cubism.editor-history.manager.can-redo",
                                "cubism.editor-history.manager.can-undo",
                                "cubism.editor-history.manager.class",
                                "cubism.editor-history.manager.clear",
                                "cubism.editor-history.manager.create-group-undo-for-all-history",
                                "cubism.editor-history.manager.current-pos-field",
                                "cubism.editor-history.manager.enabled-field",
                                "cubism.editor-history.manager.entries",
                                "cubism.editor-history.manager.move-to",
                                "cubism.editor-history.manager.position",
                                "cubism.editor-history.manager.redo",
                                "cubism.editor-history.manager.revert",
                                "cubism.editor-history.manager.set-position",
                                "cubism.editor-history.manager.undo",
                                "cubism.editor-history.manager.undo-state-listener",
                                "cubism.editor-history.manager.undo-state-listener-remove",
                                "cubism.editor-history.semantic.add-remove.class",
                                "cubism.editor-history.semantic.add-remove.deformer.class",
                                "cubism.editor-history.semantic.add-remove.deformer.item",
                                "cubism.editor-history.semantic.add-remove.drawable.class",
                                "cubism.editor-history.semantic.add-remove.drawable.item",
                                "cubism.editor-history.semantic.add-remove.index",
                                "cubism.editor-history.semantic.add-remove.is-add",
                                "cubism.editor-history.semantic.add-remove.owner",
                                "cubism.editor-history.semantic.add-remove.parameter-group.class",
                                "cubism.editor-history.semantic.add-remove.parameter-group.item",
                                "cubism.editor-history.semantic.add-remove.parameter.class",
                                "cubism.editor-history.semantic.add-remove.parameter.item",
                                "cubism.editor-history.semantic.add-remove.part.class",
                                "cubism.editor-history.semantic.add-remove.part.item",
                                "cubism.editor-history.semantic.art-mesh-form.class",
                                "cubism.editor-history.semantic.art-mesh-form.source",
                                "cubism.editor-history.semantic.art-path-form.source",
                                "cubism.editor-history.semantic.deformer-form.source",
                                "cubism.editor-history.semantic.form.guid",
                                "cubism.editor-history.semantic.group.class",
                                "cubism.editor-history.semantic.group.count",
                                "cubism.editor-history.semantic.group.edits",
                                "cubism.editor-history.semantic.key-on-parameter.binding",
                                "cubism.editor-history.semantic.key-on-parameter.class",
                                "cubism.editor-history.semantic.key-on-parameter.value",
                                "cubism.editor-history.semantic.keyform-access-key.class",
                                "cubism.editor-history.semantic.keyform-access-key.coordinates",
                                "cubism.editor-history.semantic.keyform-binding.parameter",
                                "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                                "cubism.editor-history.semantic.keyform-on-grid.access-key",
                                "cubism.editor-history.semantic.keyform-on-grid.class",
                                "cubism.editor-history.semantic.list.class",
                                "cubism.editor-history.semantic.list.redo",
                                "cubism.editor-history.semantic.list.target",
                                "cubism.editor-history.semantic.list.undo",
                                "cubism.editor-history.semantic.part-membership.child",
                                "cubism.editor-history.semantic.part-membership.class",
                                "cubism.editor-history.semantic.part-membership.index",
                                "cubism.editor-history.semantic.part-membership.is-add",
                                "cubism.editor-history.semantic.part-membership.part",
                                "cubism.editor-history.semantic.add-remove.affecter.class",
                                "cubism.editor-history.semantic.add-remove.affecter.item",
                                "cubism.editor-history.semantic.add-remove.child-layer.class",
                                "cubism.editor-history.semantic.add-remove.child-layer.item",
                                "cubism.editor-history.semantic.add-remove.extension.class",
                                "cubism.editor-history.semantic.add-remove.extension.item",
                                "cubism.editor-history.semantic.add-remove.layer-input.class",
                                "cubism.editor-history.semantic.add-remove.layer-input.guid",
                                "cubism.editor-history.semantic.add-remove.model-image-group.class",
                                "cubism.editor-history.semantic.add-remove.model-image-group.item",
                                "cubism.editor-history.semantic.add-remove.model-image-input.class",
                                "cubism.editor-history.semantic.add-remove.model-image-input.item",
                                "cubism.editor-history.semantic.add-remove.model-image.class",
                                "cubism.editor-history.semantic.add-remove.model-image.item",
                                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
                                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
                                "cubism.editor-history.semantic.add-remove.raw-image.class",
                                "cubism.editor-history.semantic.add-remove.raw-image.item",
                                "cubism.editor-history.semantic.add-remove.step-frame.class",
                                "cubism.editor-history.semantic.add-remove.step-frame.item",
                                "cubism.editor-history.semantic.add-remove.texture-atlas.class",
                                "cubism.editor-history.semantic.add-remove.texture-atlas.item",
                                "cubism.editor-history.semantic.add-remove.track.class",
                                "cubism.editor-history.semantic.add-remove.track.item",
                                "cubism.editor-history.semantic.art-path-brush-add-remove.brush",
                                "cubism.editor-history.semantic.art-path-brush-add-remove.class",
                                "cubism.editor-history.semantic.art-path-brush-add-remove.is-add",
                                "cubism.editor-history.semantic.atlas-update.after",
                                "cubism.editor-history.semantic.atlas-update.before",
                                "cubism.editor-history.semantic.atlas-update.class",
                                "cubism.editor-history.semantic.auto-face-slider.after",
                                "cubism.editor-history.semantic.auto-face-slider.before",
                                "cubism.editor-history.semantic.auto-face-slider.class",
                                "cubism.editor-history.semantic.auto-face-slider.obj",
                                "cubism.editor-history.semantic.auto-face-slider.slider",
                                "cubism.editor-history.semantic.auto-face-slider.slider-value",
                                "cubism.editor-history.semantic.custom-empty-undo.class",
                                "cubism.editor-history.semantic.custom-empty-undo.custom-id",
                                "cubism.editor-history.semantic.editor-extension-add-remove.class",
                                "cubism.editor-history.semantic.editor-extension-add-remove.extension",
                                "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
                                "cubism.editor-history.semantic.extension.guid",
                                "cubism.editor-history.semantic.form-animation-all.class",
                                "cubism.editor-history.semantic.form-animation-all.form-animation-set",
                                "cubism.editor-history.semantic.form-animation-all.post-frames",
                                "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                                "cubism.editor-history.semantic.form-animation-all.prev-frames",
                                "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                                "cubism.editor-history.semantic.form-animation.class",
                                "cubism.editor-history.semantic.form-animation.form-animation-set",
                                "cubism.editor-history.semantic.form-animation.frame-pos",
                                "cubism.editor-history.semantic.form-animation.is-local",
                                "cubism.editor-history.semantic.form-animation.post-frames",
                                "cubism.editor-history.semantic.form-animation.prev-frames",
                                "cubism.editor-history.semantic.form-animation.selected-guids",
                                "cubism.editor-history.semantic.lambda-undo.class",
                                "cubism.editor-history.semantic.lambda-undo.redo-func",
                                "cubism.editor-history.semantic.lambda-undo.target-data",
                                "cubism.editor-history.semantic.lambda-undo.undo-func",
                                "cubism.editor-history.semantic.local-simple-undo.class",
                                "cubism.editor-history.semantic.local-simple-undo.on-redo",
                                "cubism.editor-history.semantic.local-simple-undo.on-undo",
                                "cubism.editor-history.semantic.morph-target-add.class",
                                "cubism.editor-history.semantic.morph-target-add.is-add",
                                "cubism.editor-history.semantic.morph-target-add.obj",
                                "cubism.editor-history.semantic.morph-target-base-param.class",
                                "cubism.editor-history.semantic.morph-target-base-param.new-entries",
                                "cubism.editor-history.semantic.morph-target-base-param.old-entries",
                                "cubism.editor-history.semantic.morph-target-param.class",
                                "cubism.editor-history.semantic.morph-target-param.new-value",
                                "cubism.editor-history.semantic.morph-target-param.old-value",
                                "cubism.editor-history.semantic.part-membership.handler.child",
                                "cubism.editor-history.semantic.part-membership.handler.class",
                                "cubism.editor-history.semantic.part-membership.handler.index",
                                "cubism.editor-history.semantic.part-membership.handler.is-add",
                                "cubism.editor-history.semantic.part-membership.handler.part",
                                "cubism.editor-history.semantic.undoable.can-redo",
                                "cubism.editor-history.semantic.undoable.class",
                                "cubism.editor-history.semantic.warp-deformer.source",
                                "cubism.editor-history.semantic.art-mesh-topology.class",
                                "cubism.editor-history.semantic.art-mesh-topology.culling",
                                "cubism.editor-history.semantic.art-mesh-topology.indices",
                                "cubism.editor-history.semantic.art-mesh-topology.original",
                                "cubism.editor-history.semantic.art-mesh-topology.positions",
                                "cubism.editor-history.semantic.art-mesh-topology.uvs",
                                "cubism.editor-history.semantic.basic-data.art-mesh.class",
                                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                                "cubism.editor-history.semantic.basic-data.art-path.class",
                                "cubism.editor-history.semantic.basic-data.class",
                                "cubism.editor-history.semantic.basic-data.glue.class",
                                "cubism.editor-history.semantic.basic-data.local-name",
                                "cubism.editor-history.semantic.basic-data.locked",
                                "cubism.editor-history.semantic.basic-data.original",
                                "cubism.editor-history.semantic.basic-data.part.class",
                                "cubism.editor-history.semantic.basic-data.rotation.class",
                                "cubism.editor-history.semantic.basic-data.visible",
                                "cubism.editor-history.semantic.basic-data.warp.class",
                                "cubism.editor-history.semantic.basic-data.warp.col",
                                "cubism.editor-history.semantic.basic-data.warp.row",
                                "cubism.editor-history.semantic.entry.post-selection",
                                "cubism.editor-history.semantic.entry.pre-selection",
                                "cubism.editor-history.semantic.glue-form.source",
                                "cubism.editor-history.semantic.keyform-grid-undo.after",
                                "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                                "cubism.editor-history.semantic.keyform-grid-undo.before",
                                "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                                "cubism.editor-history.semantic.keyform-grid-undo.class",
                                "cubism.editor-history.semantic.keyform-grid-undo.target",
                                "cubism.editor-history.semantic.selection.class",
                                "cubism.editor-history.semantic.selection-snapshot.class",
                                "cubism.editor-history.semantic.selection-snapshot.copy",
                                "cubism.editor-history.semantic.art-mesh-selection.class",
                                "cubism.editor-history.semantic.art-mesh-selection.source",
                                "cubism.editor-history.semantic.art-mesh-selection.point-selector",
                                "cubism.editor-history.gesture.view.action-manager",
                                "cubism.editor-history.gesture.action-manager.current-action",
                                "cubism.editor-history.gesture.modeling-selector.class",
                                "cubism.editor-history.gesture.box-action-kind.code",
                                "cubism.editor-history.gesture.point-hit.point",
                                "cubism.editor-history.gesture.mesh-point.source",
                                "cubism.editor-history.gesture.rotation-point.class",
                                "cubism.editor-history.gesture.rotation-point.source",
                                "cubism.editor-history.semantic.property.can-redo",
                                "cubism.editor-history.semantic.property.class",
                                "cubism.editor-history.semantic.property.name",
                                "cubism.editor-history.semantic.property.object",
                                "cubism.editor-history.semantic.property.post",
                                "cubism.editor-history.semantic.property.previous",
                                "cubism.editor-history.semantic.property.property",
                                "cubism.editor-history.semantic.rotation-form.class",
                                "cubism.editor-history.semantic.simple.class",
                                "cubism.editor-history.semantic.simple.redo",
                                "cubism.editor-history.semantic.simple.target",
                                "cubism.editor-history.semantic.simple.undo",
                                "cubism.editor-history.semantic.warp-form.class",
                                "cubism.editor-history.undo-state-listener.class",
                                "cubism.editor-model.animation-file-content.add-scene",
                                "cubism.editor-model.animation-file-content.animation",
                                "cubism.editor-model.animation-file-content.class",
                                "cubism.editor-model.animation-file-content.current-scene-doc",
                                "cubism.editor-model.animation-file-content.delete-scene",
                                "cubism.editor-model.animation-file-content.scene-docs",
                                "cubism.editor-model.animation-file-content.set-current-scene-doc",
                                "cubism.editor-model.anim-target-version.for-ae-plugin",
                                "cubism.editor-model.anim-target-version.for-movie",
                                "cubism.editor-model.anim-target-version.for-sdk",
                                "cubism.editor-model.anim-target-version.for-unity-sdk",
                                "cubism.editor-model.anim-target-version.unselected",
                                "cubism.editor-model.animation.class",
                                "cubism.editor-model.animation.current-scene",
                                "cubism.editor-model.animation.name",
                                "cubism.editor-model.animation.raw-scenes",
                                "cubism.editor-model.animation.scenes",
                                "cubism.editor-model.animation.set-current-scene",
                                "cubism.editor-model.animation.set-smooth-curve-legacy-mode",
                                "cubism.editor-model.animation.set-target-version",
                                "cubism.editor-model.animation.smooth-curve-legacy-mode",
                                "cubism.editor-model.animation.target-version",
                                "cubism.editor-model.frame-index-type.one-index",
                                "cubism.editor-model.frame-index-type.zero-index",
                                "cubism.editor-model.effect-parts-visible.class",
                                "cubism.editor-model.lambda-undo.create",
                                "cubism.editor-model.app-controller.art-path-enable-check",
                                "cubism.editor-model.app-controller.class",
                                "cubism.editor-model.app-controller.command-delete",
                                "cubism.editor-model.app-controller.command-delete-deformer-and-set-param",
                                "cubism.editor-model.app-controller.complete-pack",
                                "cubism.editor-model.app-controller.current-document",
                                "cubism.editor-model.app-controller.current-project",
                                "cubism.editor-model.app-controller.current-view",
                                "cubism.editor-model.app-controller.edit-level",
                                "cubism.editor-model.app-controller.instance",
                                "cubism.editor-model.app-controller.main-frame",
                                "cubism.editor-model.app-controller.set-edit-level",
                                "cubism.editor-model.app-controller.setup-tool",
                                "cubism.editor-model.app-controller.tool-group",
                                "cubism.editor-model.app-controller.tool-mode",
                                "cubism.editor-model.app-controller.update-manager",
                                "cubism.editor-model.arrow-tool.instance",
                                "cubism.editor-model.art-mesh-form.create",
                                "cubism.editor-model.art-mesh-form.positions",
                                "cubism.editor-model.art-mesh-form.set-positions",
                                "cubism.editor-model.art-mesh-source.class",
                                "cubism.editor-model.art-mesh-source.clip-guid-list",
                                "cubism.editor-model.art-mesh-source.color-composition",
                                "cubism.editor-model.art-mesh-source.create",
                                "cubism.editor-model.art-mesh-source.culling",
                                "cubism.editor-model.art-mesh-source.guid",
                                "cubism.editor-model.art-mesh-source.indices",
                                "cubism.editor-model.art-mesh-source.inverted-mask",
                                "cubism.editor-model.art-mesh-source.keyforms",
                                "cubism.editor-model.art-mesh-source.positions",
                                "cubism.editor-model.art-mesh-source.set-clip-guid-list",
                                "cubism.editor-model.art-mesh-source.set-color-composition",
                                "cubism.editor-model.art-mesh-source.set-culling",
                                "cubism.editor-model.art-mesh-source.set-indices",
                                "cubism.editor-model.art-mesh-source.set-invert-clipping-mask",
                                "cubism.editor-model.art-mesh-source.set-inverted-mask",
                                "cubism.editor-model.art-mesh-source.set-positions",
                                "cubism.editor-model.art-mesh-source.set-texture",
                                "cubism.editor-model.art-mesh-source.set-texture-state",
                                "cubism.editor-model.art-mesh-source.set-user-data",
                                "cubism.editor-model.art-mesh-source.set-uvs",
                                "cubism.editor-model.art-mesh-source.texture",
                                "cubism.editor-model.art-mesh-source.texture-input-extension",
                                "cubism.editor-model.art-mesh-source.texture-state",
                                "cubism.editor-model.art-mesh-source.user-data",
                                "cubism.editor-model.art-mesh-source.uvs",
                                "cubism.editor-model.art-mesh.calculated-form",
                                "cubism.editor-model.art-mesh.class",
                                "cubism.editor-model.art-mesh.current-keyform",
                                "cubism.editor-model.art-mesh.interpolated-form",
                                "cubism.editor-model.art-mesh.setup-shader",
                                "cubism.editor-model.art-mesh.source",
                                "cubism.editor-model.attr-adapt-type.absolute",
                                "cubism.editor-model.attr-adapt-type.class",
                                "cubism.editor-model.attr-adapt-type.relative",
                                "cubism.editor-model.attr-adapt-type.undefined",
                                "cubism.editor-model.attr-f.class",
                                "cubism.editor-model.attr-f.range-max",
                                "cubism.editor-model.attr-f.range-min",
                                "cubism.editor-model.attr-f.read-only",
                                "cubism.editor-model.attr-f.repeat",
                                "cubism.editor-model.attr-f.repeat-max",
                                "cubism.editor-model.attr-f.repeat-min",
                                "cubism.editor-model.attr-f.set-read-only",
                                "cubism.editor-model.attr-f.set-repeat",
                                "cubism.editor-model.attr-f.set-repeat-max",
                                "cubism.editor-model.attr-f.set-repeat-min",
                                "cubism.editor-model.attr-f.value-data",
                                "cubism.editor-model.attr-f.set-value-data",
                                "cubism.editor-model.attr-i.class",
                                "cubism.editor-model.attr-i.set-value-auto",
                                "cubism.editor-model.attr-pt.class",
                                "cubism.editor-model.attr-pt.set-value-auto",
                                "cubism.editor-model.attr-pt.value-data",
                                "cubism.editor-model.attr.active",
                                "cubism.editor-model.attr.adapt-type",
                                "cubism.editor-model.attr.class",
                                "cubism.editor-model.attr.editable",
                                "cubism.editor-model.attr.freeze-mode",
                                "cubism.editor-model.attr.guid",
                                "cubism.editor-model.attr.id",
                                "cubism.editor-model.attr.key-frames",
                                "cubism.editor-model.attr.name",
                                "cubism.editor-model.attr.remove-value-auto",
                                "cubism.editor-model.attr.set-active",
                                "cubism.editor-model.attr.set-adapt-type",
                                "cubism.editor-model.attr.set-freeze-mode",
                                "cubism.editor-model.attr.set-shy-mode",
                                "cubism.editor-model.attr.set-value-auto",
                                "cubism.editor-model.attr.shy-mode",
                                "cubism.editor-model.attr.track",
                                "cubism.editor-model.attr.value",
                                "cubism.editor-model.bezier-ctrl-point.class",
                                "cubism.editor-model.bezier-ctrl-point.corner",
                                "cubism.editor-model.bezier-ctrl-point.pos",
                                "cubism.editor-model.bezier-ctrl-point.set-corner",
                                "cubism.editor-model.bezier-ctrl-point.set-pos",
                                "cubism.editor-model.bezier-ctrl-point.set-value",
                                "cubism.editor-model.bezier-ctrl-point.value",
                                "cubism.editor-model.bezier-point.class",
                                "cubism.editor-model.bezier-point.force-fix-smooth-handle",
                                "cubism.editor-model.bezier-point.next",
                                "cubism.editor-model.bezier-point.prev",
                                "cubism.editor-model.bezier-point.set-force-fix-smooth-handle",
                                "cubism.editor-model.blend.class",
                                "cubism.editor-model.blend.psd-value",
                                "cubism.editor-model.bounding-box.mark-dirty",
                                "cubism.editor-model.c-array-list.add",
                                "cubism.editor-model.c-array-list.class",
                                "cubism.editor-model.c-array-list.create",
                                "cubism.editor-model.cached-image-param.companion",
                                "cubism.editor-model.cached-image-param.default",
                                "cubism.editor-model.cached-image.raw01-to-cached01",
                                "cubism.editor-model.cached-image.resource",
                                "cubism.editor-model.cached-image.size",
                                "cubism.editor-model.cached-image.texture",
                                "cubism.editor-model.caffine.create",
                                "cubism.editor-model.caffine.matrix",
                                "cubism.editor-model.camera.document-to-component",
                                "cubism.editor-model.color-composition.values",
                                "cubism.editor-model.color.alpha",
                                "cubism.editor-model.color.blue",
                                "cubism.editor-model.color.class",
                                "cubism.editor-model.color.create",
                                "cubism.editor-model.color.green",
                                "cubism.editor-model.color.red",
                                "cubism.editor-model.complete-pack.class",
                                "cubism.editor-model.complete-pack.main-view",
                                "cubism.editor-model.complete-pack.repaint-canvas",
                                "cubism.editor-model.complete-pack.update-deformer-palette",
                                "cubism.editor-model.complete-pack.update-inspector",
                                "cubism.editor-model.complete-pack.update-manager",
                                "cubism.editor-model.complete-pack.update-parameter",
                                "cubism.editor-model.complete-pack.update-part-palette",
                                "cubism.editor-model.complete-pack.update-project",
                                "cubism.editor-model.const-value-connector.create",
                                "cubism.editor-model.coord-type.canvas",
                                "cubism.editor-model.coord-type.label",
                                "cubism.editor-model.copy-helper.copy",
                                "cubism.editor-model.csize.height",
                                "cubism.editor-model.csize.width",
                                "cubism.editor-model.curve-type.bezier",
                                "cubism.editor-model.curve-type.class",
                                "cubism.editor-model.curve-type.inverse-step",
                                "cubism.editor-model.curve-type.linear",
                                "cubism.editor-model.curve-type.smooth",
                                "cubism.editor-model.curve-type.step",
                                "cubism.editor-model.deformer-form.multiply-color",
                                "cubism.editor-model.deformer-form.opacity",
                                "cubism.editor-model.deformer-form.screen-color",
                                "cubism.editor-model.deformer-form.set-opacity",
                                "cubism.editor-model.deformer-guid.companion",
                                "cubism.editor-model.deformer-guid.root",
                                "cubism.editor-model.deformer-id.create",
                                "cubism.editor-model.deformer-source.class",
                                "cubism.editor-model.deformer-source.guid",
                                "cubism.editor-model.deformer-source.set-id",
                                "cubism.editor-model.deformer-source.set-local-name",
                                "cubism.editor-model.deformer-source.set-updated-flag",
                                "cubism.editor-model.deformer.current-keyform",
                                "cubism.editor-model.deformer.source",
                                "cubism.editor-model.deformer.transform-canvas-to-local",
                                "cubism.editor-model.deformer.transform-local-to-canvas",
                                "cubism.editor-model.drawable-form.coord-type",
                                "cubism.editor-model.drawable-form.draw-order",
                                "cubism.editor-model.drawable-form.multiply-color",
                                "cubism.editor-model.drawable-form.opacity",
                                "cubism.editor-model.drawable-form.screen-color",
                                "cubism.editor-model.drawable-form.set-draw-order",
                                "cubism.editor-model.drawable-form.set-opacity",
                                "cubism.editor-model.drawable-guid.class",
                                "cubism.editor-model.drawable-id.create",
                                "cubism.editor-model.drawable-source.set-id",
                                "cubism.editor-model.edit-mode-base.begin",
                                "cubism.editor-model.edit-mode-base.end",
                                "cubism.editor-model.edit-mode.begin",
                                "cubism.editor-model.edit-mode.class",
                                "cubism.editor-model.edit-mode.current-undo",
                                "cubism.editor-model.edit-mode.end",
                                "cubism.editor-model.editable-mesh-extension.class",
                                "cubism.editor-model.editable-mesh-extension.create",
                                "cubism.editor-model.editable-mesh-extension.locked",
                                "cubism.editor-model.editable-mesh-extension.mesh",
                                "cubism.editor-model.editable-mesh-extension.owner",
                                "cubism.editor-model.editable-mesh.class",
                                "cubism.editor-model.editable-mesh.coord-type",
                                "cubism.editor-model.editable-mesh.create",
                                "cubism.editor-model.editable-mesh.gl-indices-default",
                                "cubism.editor-model.editable-mesh.gl-positions",
                                "cubism.editor-model.editable-mesh.init-by-indices",
                                "cubism.editor-model.editable-mesh.point-count",
                                "cubism.editor-model.editable-mesh.point-ref",
                                "cubism.editor-model.editable-mesh.points",
                                "cubism.editor-model.editable-mesh.selection",
                                "cubism.editor-model.editable-mesh-point.uid",
                                "cubism.editor-model.effect-manager.class",
                                "cubism.editor-model.effect-manager.effects",
                                "cubism.editor-model.effect-parameter.add-attr",
                                "cubism.editor-model.effect-parameter.attr-by-param-id",
                                "cubism.editor-model.effect-parameter.class",
                                "cubism.editor-model.effect.attrs",
                                "cubism.editor-model.effect.class",
                                "cubism.editor-model.effect.id",
                                "cubism.editor-model.empty-filter.create",
                                "cubism.editor-model.entity.enabled-in-hierarchy",
                                "cubism.editor-model.entity.traverse-all",
                                "cubism.editor-model.eval-flags.create",
                                "cubism.editor-model.extended-interpolation.class",
                                "cubism.editor-model.extended-interpolation.create",
                                "cubism.editor-model.extended-interpolation.enabled",
                                "cubism.editor-model.extended-interpolation.forms",
                                "cubism.editor-model.extended-interpolation.grid",
                                "cubism.editor-model.extended-interpolation.morph-forms",
                                "cubism.editor-model.extended-interpolation.morph-set",
                                "cubism.editor-model.extended-interpolation.owner",
                                "cubism.editor-model.extended-interpolation.setup-forms",
                                "cubism.editor-model.extended-interpolation.update-forms",
                                "cubism.editor-model.extended-morph-set.bake",
                                "cubism.editor-model.extended-morph-set.class",
                                "cubism.editor-model.extended-morph-set.contains-illegal",
                                "cubism.editor-model.extended-morph-set.enabled",
                                "cubism.editor-model.extended-morph-set.extended-keys",
                                "cubism.editor-model.extended-morph-set.needs-setup",
                                "cubism.editor-model.extended-morph-set.remove-setting",
                                "cubism.editor-model.extended-morph-set.set-setting",
                                "cubism.editor-model.extended-morph-set.setting",
                                "cubism.editor-model.extended-morph-setting.class",
                                "cubism.editor-model.extended-morph-setting.illegal",
                                "cubism.editor-model.extended-morph-setting.insert-count",
                                "cubism.editor-model.extended-morph-setting.scale",
                                "cubism.editor-model.extended-morph-setting.type",
                                "cubism.editor-model.extended-type.ellipse",
                                "cubism.editor-model.extended-type.linear",
                                "cubism.editor-model.extended-type.sns-curve",
                                "cubism.editor-model.file-content.file",
                                "cubism.editor-model.filter-instance.set-input",
                                "cubism.editor-model.filter-set.add-filter",
                                "cubism.editor-model.filter-set.connect-env-output",
                                "cubism.editor-model.filter-set.verify",
                                "cubism.editor-model.filter-value.create",
                                "cubism.editor-model.filter-value.id",
                                "cubism.editor-model.float-color.alpha",
                                "cubism.editor-model.float-color.blue",
                                "cubism.editor-model.float-color.green",
                                "cubism.editor-model.float-color.hex-rgb",
                                "cubism.editor-model.float-color.red",
                                "cubism.editor-model.float-color.set-alpha",
                                "cubism.editor-model.float-color.set-blue",
                                "cubism.editor-model.float-color.set-green",
                                "cubism.editor-model.float-color.set-red",
                                "cubism.editor-model.form-guid.create",
                                "cubism.editor-model.form-guid.value",
                                "cubism.editor-model.form.name",
                                "cubism.editor-model.form.notes",
                                "cubism.editor-model.form.set-guid",
                                "cubism.editor-model.form.set-updated",
                                "cubism.editor-model.glue-form.class",
                                "cubism.editor-model.glue-form.create",
                                "cubism.editor-model.glue-form.intensity",
                                "cubism.editor-model.glue-form.set-intensity",
                                "cubism.editor-model.glue-id.create",
                                "cubism.editor-model.glue-source.bind-vertex-uids",
                                "cubism.editor-model.glue-source.cached-bind-vertex-indices",
                                "cubism.editor-model.glue-source.class",
                                "cubism.editor-model.glue-source.create",
                                "cubism.editor-model.glue-source.keyforms",
                                "cubism.editor-model.glue-source.local-name",
                                "cubism.editor-model.glue-source.set-bind-vertex-uids",
                                "cubism.editor-model.glue-source.set-id",
                                "cubism.editor-model.glue-source.set-local-name",
                                "cubism.editor-model.glue-source.set-target-art-mesh-a",
                                "cubism.editor-model.glue-source.set-target-art-mesh-b",
                                "cubism.editor-model.glue-source.set-updated",
                                "cubism.editor-model.glue-source.set-weights",
                                "cubism.editor-model.glue-source.target-art-mesh-a",
                                "cubism.editor-model.glue-source.target-art-mesh-b",
                                "cubism.editor-model.glue-source.weights",
                                "cubism.editor-model.glue.current-keyform",
                                "cubism.editor-model.group-undo.create",
                                "cubism.editor-model.gui-bounds.contains",
                                "cubism.editor-model.gui-button.class",
                                "cubism.editor-model.gui-button.component-bounds",
                                "cubism.editor-model.gui-button.on-component",
                                "cubism.editor-model.gui-icon-button.class",
                                "cubism.editor-model.guid.class",
                                "cubism.editor-model.guid.value",
                                "cubism.editor-model.id-list.add-all",
                                "cubism.editor-model.id-list.clear",
                                "cubism.editor-model.id-map.contains",
                                "cubism.editor-model.id.class",
                                "cubism.editor-model.id.value",
                                "cubism.editor-model.image-canvas.class",
                                "cubism.editor-model.image-canvas.height",
                                "cubism.editor-model.image-canvas.width",
                                "cubism.editor-model.image-color-type.int-argb",
                                "cubism.editor-model.image-resource.byte-data-bytes",
                                "cubism.editor-model.image-resource.create",
                                "cubism.editor-model.image-resource.height",
                                "cubism.editor-model.image-resource.image",
                                "cubism.editor-model.image-resource.loaded-bytes",
                                "cubism.editor-model.image-resource.loaded-count",
                                "cubism.editor-model.image-resource.width",
                                "cubism.editor-model.inherits.ACUndoable.implements.ICTreeAccessible",
                                "cubism.editor-model.inherits.CArtMesh.extends.ACDrawable",
                                "cubism.editor-model.inherits.CArtMesh.implements.ICTreeAccessible",
                                "cubism.editor-model.inherits.CUndoManager.implements.ICTreeAccessible",
                                "cubism.editor-model.inherits.GroupUndo.extends.ACUndoable",
                                "cubism.editor-model.inherits.GroupUndo.implements.ICTreeAccessible",
                                "cubism.editor-model.inherits.ListUndo.extends.ACUndoable",
                                "cubism.editor-model.inherits.PropertyUndo.extends.ACUndoable",
                                "cubism.editor-model.inherits.SimpleUndo.extends.ACUndoable",
                                "cubism.editor-model.keyform-binding.class",
                                "cubism.editor-model.keyform-binding.extended-scale",
                                "cubism.editor-model.keyform-binding.extended-type",
                                "cubism.editor-model.keyform-binding.illegal-extended",
                                "cubism.editor-model.keyform-binding.insert-count",
                                "cubism.editor-model.keyform-binding.keys",
                                "cubism.editor-model.keyform-binding.legacy-type",
                                "cubism.editor-model.keyform-binding.parameter-guid",
                                "cubism.editor-model.keyform-binding.parameter-id",
                                "cubism.editor-model.keyform-binding.set-extended-scale",
                                "cubism.editor-model.keyform-binding.set-extended-type",
                                "cubism.editor-model.keyform-binding.set-insert-count",
                                "cubism.editor-model.keyform-grid-row.guid",
                                "cubism.editor-model.keyform-grid-source.create",
                                "cubism.editor-model.keyform-grid-source.import-cubism21",
                                "cubism.editor-model.keyform-grid-source.set-initial-keyform",
                                "cubism.editor-model.keyform-grid.add-key",
                                "cubism.editor-model.keyform-grid.bindings",
                                "cubism.editor-model.keyform-grid.change-parameter",
                                "cubism.editor-model.keyform-grid.class",
                                "cubism.editor-model.keyform-grid.contains-parameter",
                                "cubism.editor-model.keyform-grid.find-binding",
                                "cubism.editor-model.keyform-grid.keyforms-on-grid",
                                "cubism.editor-model.keyform-grid.rearrange-keys",
                                "cubism.editor-model.keyform-grid.remove-all-key",
                                "cubism.editor-model.keyform-grid.remove-key",
                                "cubism.editor-model.keyform-grid.reverse-parameter",
                                "cubism.editor-model.keyform-grid.rows",
                                "cubism.editor-model.keyform-on-grid.form-guid",
                                "cubism.editor-model.label-color-type.blue",
                                "cubism.editor-model.label-color-type.class",
                                "cubism.editor-model.label-color-type.custom",
                                "cubism.editor-model.label-color-type.gray",
                                "cubism.editor-model.label-color-type.green",
                                "cubism.editor-model.label-color-type.orange",
                                "cubism.editor-model.label-color-type.purple",
                                "cubism.editor-model.label-color-type.red",
                                "cubism.editor-model.label-color-type.undefined",
                                "cubism.editor-model.label-color-type.yellow",
                                "cubism.editor-model.label-color.class",
                                "cubism.editor-model.label-color.color",
                                "cubism.editor-model.label-color.customized-color",
                                "cubism.editor-model.label-color.label-type",
                                "cubism.editor-model.label-color.set-color",
                                "cubism.editor-model.label-color.set-label-type",
                                "cubism.editor-model.layer-entry.blend",
                                "cubism.editor-model.layer-entry.class",
                                "cubism.editor-model.layer-entry.clipping",
                                "cubism.editor-model.layer-entry.guid",
                                "cubism.editor-model.layer-entry.name",
                                "cubism.editor-model.layer-entry.opacity",
                                "cubism.editor-model.layer-entry.visible",
                                "cubism.editor-model.layer-group.children",
                                "cubism.editor-model.layer-group.class",
                                "cubism.editor-model.layer-group.layer-identifier",
                                "cubism.editor-model.layer-identifier.class",
                                "cubism.editor-model.layer-identifier.id",
                                "cubism.editor-model.layer-input-data.affine",
                                "cubism.editor-model.layer-input-data.class",
                                "cubism.editor-model.layer-input-data.clipping-on-texture-px",
                                "cubism.editor-model.layer-input-data.layer",
                                "cubism.editor-model.layer-selector-map.class",
                                "cubism.editor-model.layer-selector-map.get",
                                "cubism.editor-model.layer-selector-map.image-to-layer-input",
                                "cubism.editor-model.layer.bounds",
                                "cubism.editor-model.layer.class",
                                "cubism.editor-model.layer.layer-identifier",
                                "cubism.editor-model.layered-image-wrapper.class",
                                "cubism.editor-model.layered-image-wrapper.create",
                                "cubism.editor-model.layered-image-wrapper.image",
                                "cubism.editor-model.layered-image-wrapper.import-time",
                                "cubism.editor-model.layered-image-wrapper.modified-time",
                                "cubism.editor-model.layered-image-wrapper.replaced",
                                "cubism.editor-model.layered-image.children",
                                "cubism.editor-model.layered-image.class",
                                "cubism.editor-model.layered-image.create",
                                "cubism.editor-model.layered-image.from-psd",
                                "cubism.editor-model.layered-image.guid",
                                "cubism.editor-model.layered-image.height",
                                "cubism.editor-model.layered-image.name",
                                "cubism.editor-model.layered-image.psd-doc",
                                "cubism.editor-model.layered-image.psd-file",
                                "cubism.editor-model.layered-image.save-psd",
                                "cubism.editor-model.layered-image.width",
                                "cubism.editor-model.list-undo.create",
                                "cubism.editor-model.main-frame-view.arrow-button",
                                "cubism.editor-model.main-frame-view.brush-selection-button",
                                "cubism.editor-model.main-frame.class",
                                "cubism.editor-model.main-frame.jframe",
                                "cubism.editor-model.main-frame.main-window",
                                "cubism.editor-model.main-frame.parameter-palette",
                                "cubism.editor-model.main-frame.tool-buttons",
                                "cubism.editor-model.main-frame.update-tool-buttons",
                                "cubism.editor-model.main-frame.view-context-changed",
                                "cubism.editor-model.mesh-coordinate-converter.create",
                                "cubism.editor-model.mesh-coordinate-converter.transform",
                                "cubism.editor-model.mesh-edit-data.art-mesh-source",
                                "cubism.editor-model.mesh-edit-data.class",
                                "cubism.editor-model.mesh-edit-data.editable-mesh",
                                "cubism.editor-model.mesh-editor.class",
                                "cubism.editor-model.mesh-editor.document",
                                "cubism.editor-model.mesh-editor.edit-data-for",
                                "cubism.editor-model.mesh-editor.end-mode",
                                "cubism.editor-model.mesh-editor.start-mode",
                                "cubism.editor-model.mesh-selection.class",
                                "cubism.editor-model.mesh-selection.point-selector",
                                "cubism.editor-model.model-handler.add-source-undo",
                                "cubism.editor-model.model-handler.class",
                                "cubism.editor-model.model-handler.create-free-id-default",
                                "cubism.editor-model.model-handler.id-map",
                                "cubism.editor-model.model-handler.move-parameter",
                                "cubism.editor-model.model-handler.remove-objects",
                                "cubism.editor-model.model-handler.remove-parameter",
                                "cubism.editor-model.model-image-filter-env.class",
                                "cubism.editor-model.model-image-filter-env.companion",
                                "cubism.editor-model.model-image-filter-env.current-image-guid",
                                "cubism.editor-model.model-image-filter-env.has-current-image-guid",
                                "cubism.editor-model.model-image-filter-env.has-layer-input-data",
                                "cubism.editor-model.model-image-filter-env.layer-input-data",
                                "cubism.editor-model.model-image-filter-env.output-image",
                                "cubism.editor-model.model-image-filter-env.output-transform",
                                "cubism.editor-model.model-image-filter-env.set-current-image-guid",
                                "cubism.editor-model.model-image-group.add-linked-layered-image",
                                "cubism.editor-model.model-image-group.class",
                                "cubism.editor-model.model-image-group.create",
                                "cubism.editor-model.model-image-group.group-name",
                                "cubism.editor-model.model-image-group.linked-raw-image-guids",
                                "cubism.editor-model.model-image-group.memo",
                                "cubism.editor-model.model-image-group.model-images",
                                "cubism.editor-model.model-image-guid.create",
                                "cubism.editor-model.model-image.class",
                                "cubism.editor-model.model-image.create",
                                "cubism.editor-model.model-image.current-layer-input-data",
                                "cubism.editor-model.model-image.guid",
                                "cubism.editor-model.model-image.height",
                                "cubism.editor-model.model-image.input-filter",
                                "cubism.editor-model.model-image.input-filter-env",
                                "cubism.editor-model.model-image.linked-raw-image-guids",
                                "cubism.editor-model.model-image.name",
                                "cubism.editor-model.model-image.width",
                                "cubism.editor-model.model-info.class",
                                "cubism.editor-model.model-info.origin",
                                "cubism.editor-model.model-info.pixels-per-unit",
                                "cubism.editor-model.model-instance.class",
                                "cubism.editor-model.model-instance.render-type",
                                "cubism.editor-model.model-source.all-art-meshes",
                                "cubism.editor-model.model-source.all-deformers",
                                "cubism.editor-model.model-source.all-glues",
                                "cubism.editor-model.model-source.all-objects",
                                "cubism.editor-model.model-source.all-parameters",
                                "cubism.editor-model.model-source.canvas",
                                "cubism.editor-model.model-source.class",
                                "cubism.editor-model.model-source.current-instance",
                                "cubism.editor-model.model-source.default-keyform-locked",
                                "cubism.editor-model.model-source.get-object",
                                "cubism.editor-model.model-source.get-rendered-image",
                                "cubism.editor-model.model-source.guid",
                                "cubism.editor-model.model-source.handler",
                                "cubism.editor-model.model-source.model-editing",
                                "cubism.editor-model.model-source.model-info",
                                "cubism.editor-model.model-source.model-instances",
                                "cubism.editor-model.model-source.name",
                                "cubism.editor-model.model-source.parameter-source-set",
                                "cubism.editor-model.model-source.parts",
                                "cubism.editor-model.model-source.physics-settings-source-set",
                                "cubism.editor-model.model-source.root-parameter-group",
                                "cubism.editor-model.model-source.root-part",
                                "cubism.editor-model.model-source.set-default-keyform-locked",
                                "cubism.editor-model.model-source.set-name",
                                "cubism.editor-model.model-source.set-target-version",
                                "cubism.editor-model.model-source.target-version",
                                "cubism.editor-model.model-source.texture-manager",
                                "cubism.editor-model.model-source.update-instances",
                                "cubism.editor-model.model-source.update-visible-lock-hierarchy",
                                "cubism.editor-model.model-source.verify",
                                "cubism.editor-model.model.all-art-meshes",
                                "cubism.editor-model.model.all-deformers",
                                "cubism.editor-model.model.class",
                                "cubism.editor-model.model.get-object",
                                "cubism.editor-model.model.last-updated-parameter-set",
                                "cubism.editor-model.model.last-updated-time",
                                "cubism.editor-model.model.parameter-set",
                                "cubism.editor-model.model.parts",
                                "cubism.editor-model.modeling-document.class",
                                "cubism.editor-model.modeling-document.current-edit-mode",
                                "cubism.editor-model.modeling-document.edit-mode",
                                "cubism.editor-model.modeling-document.last-active-view",
                                "cubism.editor-model.modeling-document.mark-dirty",
                                "cubism.editor-model.modeling-document.model-source",
                                "cubism.editor-model.modeling-document.selector",
                                "cubism.editor-model.modeling-document.set-edit-mode",
                                "cubism.editor-model.modeling-mesh-point.class",
                                "cubism.editor-model.modeling-mesh-point.index",
                                "cubism.editor-model.modeling-mesh-point.uid",
                                "cubism.editor-model.modeling-mode.class",
                                "cubism.editor-model.modeling-mode.is-editing",
                                "cubism.editor-model.modeling-mode.selector",
                                "cubism.editor-model.modeling-point-ex.canvas-position",
                                "cubism.editor-model.modeling-point-ex.class",
                                "cubism.editor-model.modeling-point.source",
                                "cubism.editor-model.modeling-selector.bounding-box",
                                "cubism.editor-model.modeling-selector.selected-objects",
                                "cubism.editor-model.modeling-tool.set-rollover-icon",
                                "cubism.editor-model.modeling-tool.toggle-create",
                                "cubism.editor-model.modeling-view.camera",
                                "cubism.editor-model.modeling-view.class",
                                "cubism.editor-model.modeling-view.current-view-mode",
                                "cubism.editor-model.modeling-view.editable-object",
                                "cubism.editor-model.modeling-view.mode-current-form",
                                "cubism.editor-model.modeling-view.mode-image",
                                "cubism.editor-model.modeling-view.mode-source",
                                "cubism.editor-model.modeling-view.model",
                                "cubism.editor-model.modeling-warp-point.class",
                                "cubism.editor-model.modeling-warp-point.index",
                                "cubism.editor-model.morph-authoring-utils.create-key",
                                "cubism.editor-model.morph-authoring-utils.instance",
                                "cubism.editor-model.morph-constraints.entries",
                                "cubism.editor-model.morph-target-edit-base-map.clear",
                                "cubism.editor-model.morph-target-edit-base-map.current-entries",
                                "cubism.editor-model.morph-target-edit-base-map.setup",
                                "cubism.editor-model.morph-target-edit-base-map.setup-exe",
                                "cubism.editor-model.morph-target-set.can-add-key",
                                "cubism.editor-model.morph-target-set.class",
                                "cubism.editor-model.morph-target-set.constraints",
                                "cubism.editor-model.morph-target-set.contains-parameter",
                                "cubism.editor-model.morph-target-set.create-undo",
                                "cubism.editor-model.morph-target-set.morph-targets",
                                "cubism.editor-model.morph-target-set.owner",
                                "cubism.editor-model.morph-target-set.remove",
                                "cubism.editor-model.morph-target-utils.instance",
                                "cubism.editor-model.morph-target.change-parameter",
                                "cubism.editor-model.morph-target.class",
                                "cubism.editor-model.morph-target.edit-base-parameter-map",
                                "cubism.editor-model.morph-target.key-value",
                                "cubism.editor-model.morph-target.keyform-guid",
                                "cubism.editor-model.morph-target.owner",
                                "cubism.editor-model.morph-target.parameter-guid",
                                "cubism.editor-model.morph-target.parameter-source",
                                "cubism.editor-model.movie-info.background",
                                "cubism.editor-model.movie-info.bezier-restricted",
                                "cubism.editor-model.movie-info.class",
                                "cubism.editor-model.movie-info.duration",
                                "cubism.editor-model.movie-info.fade-in-msec",
                                "cubism.editor-model.movie-info.fade-out-msec",
                                "cubism.editor-model.movie-info.fps",
                                "cubism.editor-model.movie-info.frame-index-type",
                                "cubism.editor-model.movie-info.height",
                                "cubism.editor-model.movie-info.loop-motion",
                                "cubism.editor-model.movie-info.set-background",
                                "cubism.editor-model.movie-info.set-bezier-restricted",
                                "cubism.editor-model.movie-info.set-duration",
                                "cubism.editor-model.movie-info.set-fade-in-msec",
                                "cubism.editor-model.movie-info.set-fade-out-msec",
                                "cubism.editor-model.movie-info.set-fps",
                                "cubism.editor-model.movie-info.set-frame-index-type",
                                "cubism.editor-model.movie-info.set-height",
                                "cubism.editor-model.movie-info.set-loop-motion",
                                "cubism.editor-model.movie-info.set-start-frame",
                                "cubism.editor-model.movie-info.set-width",
                                "cubism.editor-model.movie-info.set-workspace-end",
                                "cubism.editor-model.movie-info.set-workspace-start",
                                "cubism.editor-model.movie-info.start-frame",
                                "cubism.editor-model.movie-info.width",
                                "cubism.editor-model.movie-info.workspace-end",
                                "cubism.editor-model.movie-info.workspace-start",
                                "cubism.editor-model.mutable-sequence.class",
                                "cubism.editor-model.mutable-sequence.curve-type",
                                "cubism.editor-model.mutable-sequence.force-update",
                                "cubism.editor-model.mutable-sequence.point",
                                "cubism.editor-model.mutable-sequence.set-curve-type",
                                "cubism.editor-model.native-list.immutable",
                                "cubism.editor-model.official-export.set-format",
                                "cubism.editor-model.official-export.set-invisible-mesh",
                                "cubism.editor-model.official-export.set-invisible-part",
                                "cubism.editor-model.official-export.set-origin-x",
                                "cubism.editor-model.official-export.set-origin-y",
                                "cubism.editor-model.official-export.set-pixels-per-unit",
                                "cubism.editor-model.official-export.set-sketch-part",
                                "cubism.editor-model.official-export.settings-create",
                                "cubism.editor-model.parameter-controllable-handler.change-target-deformer",
                                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                "cubism.editor-model.parameter-controllable-handler.class",
                                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                                "cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting",
                                "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                                "cubism.editor-model.parameter-controllable-source.add-extension",
                                "cubism.editor-model.parameter-controllable-source.all-parent-deformers",
                                "cubism.editor-model.parameter-controllable-source.default-key-form",
                                "cubism.editor-model.parameter-controllable-source.editable-in-hierarchy",
                                "cubism.editor-model.parameter-controllable-source.extended-morph-set",
                                "cubism.editor-model.parameter-controllable-source.extensions",
                                "cubism.editor-model.parameter-controllable-source.guid",
                                "cubism.editor-model.parameter-controllable-source.handler",
                                "cubism.editor-model.parameter-controllable-source.id",
                                "cubism.editor-model.parameter-controllable-source.internal-set-parent",
                                "cubism.editor-model.parameter-controllable-source.label-color",
                                "cubism.editor-model.parameter-controllable-source.local-name",
                                "cubism.editor-model.parameter-controllable-source.locked",
                                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                                "cubism.editor-model.parameter-controllable-source.name-or-id-string",
                                "cubism.editor-model.parameter-controllable-source.selection",
                                "cubism.editor-model.parameter-controllable-source.set-keyform-grid-source",
                                "cubism.editor-model.parameter-controllable-source.set-local-name",
                                "cubism.editor-model.parameter-controllable-source.set-locked",
                                "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                                "cubism.editor-model.parameter-controllable-source.set-visible",
                                "cubism.editor-model.parameter-controllable-source.target-deformer-id",
                                "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                "cubism.editor-model.parameter-controllable-source.visible",
                                "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                                "cubism.editor-model.parameter-controllable.all-points",
                                "cubism.editor-model.parameter-controllable.calculated-form",
                                "cubism.editor-model.parameter-controllable.class",
                                "cubism.editor-model.parameter-controllable.interpolated-form",
                                "cubism.editor-model.parameter-controllable.keyform-grid",
                                "cubism.editor-model.parameter-controllable.keyforms",
                                "cubism.editor-model.parameter-controllable.morph-target-set",
                                "cubism.editor-model.parameter-controllable.source",
                                "cubism.editor-model.parameter-double-row.paint",
                                "cubism.editor-model.parameter-double-row.secondary-slider",
                                "cubism.editor-model.parameter-double-row.slider",
                                "cubism.editor-model.parameter-group-guid.create",
                                "cubism.editor-model.parameter-group-handler.add-group-child",
                                "cubism.editor-model.parameter-group-handler.add-parameter-child",
                                "cubism.editor-model.parameter-group-handler.class",
                                "cubism.editor-model.parameter-group-handler.remove-descendant",
                                "cubism.editor-model.parameter-group-id.create",
                                "cubism.editor-model.parameter-group-row.layout",
                                "cubism.editor-model.parameter-group.add",
                                "cubism.editor-model.parameter-group.children",
                                "cubism.editor-model.parameter-group.class",
                                "cubism.editor-model.parameter-group.create",
                                "cubism.editor-model.parameter-group.description",
                                "cubism.editor-model.parameter-group.guid",
                                "cubism.editor-model.parameter-group.handler",
                                "cubism.editor-model.parameter-group.id",
                                "cubism.editor-model.parameter-group.label-color",
                                "cubism.editor-model.parameter-group.name",
                                "cubism.editor-model.parameter-group.parent",
                                "cubism.editor-model.parameter-group.remove",
                                "cubism.editor-model.parameter-group.set-description",
                                "cubism.editor-model.parameter-group.set-folder-opened",
                                "cubism.editor-model.parameter-group.set-name",
                                "cubism.editor-model.parameter-helper-owner.class",
                                "cubism.editor-model.parameter-helper.class",
                                "cubism.editor-model.parameter-helper.instance",
                                "cubism.editor-model.parameter-helper.morph-target-eligible",
                                "cubism.editor-model.parameter-id.class",
                                "cubism.editor-model.parameter-id.create",
                                "cubism.editor-model.parameter-operation.class",
                                "cubism.editor-model.parameter-operation.clear-selection",
                                "cubism.editor-model.parameter-operation.property-editor",
                                "cubism.editor-model.parameter-operation.refresh",
                                "cubism.editor-model.parameter-operation.row-layout",
                                "cubism.editor-model.parameter-operation.rows",
                                "cubism.editor-model.parameter-operation.select-row",
                                "cubism.editor-model.parameter-operation.set-value",
                                "cubism.editor-model.parameter-operation.validator",
                                "cubism.editor-model.parameter-palette-view.class",
                                "cubism.editor-model.parameter-palette-view.operation",
                                "cubism.editor-model.parameter-palette.class",
                                "cubism.editor-model.parameter-palette.view",
                                "cubism.editor-model.parameter-property-editor.class",
                                "cubism.editor-model.parameter-property-editor.rebuild-keep-value",
                                "cubism.editor-model.parameter-property-editor.update-definition",
                                "cubism.editor-model.parameter-refresh-callback.create",
                                "cubism.editor-model.parameter-row-container.children",
                                "cubism.editor-model.parameter-row.main-widget",
                                "cubism.editor-model.parameter-selection.point-selector",
                                "cubism.editor-model.parameter-set.class",
                                "cubism.editor-model.parameter-set.parameters",
                                "cubism.editor-model.parameter-set.update-version",
                                "cubism.editor-model.parameter-single-row.paint",
                                "cubism.editor-model.parameter-single-row.slider",
                                "cubism.editor-model.parameter-source-set.class",
                                "cubism.editor-model.parameter-source-set.get",
                                "cubism.editor-model.parameter-source-set.get-by-id",
                                "cubism.editor-model.parameter-source.class",
                                "cubism.editor-model.parameter-source.combined",
                                "cubism.editor-model.parameter-source.create",
                                "cubism.editor-model.parameter-source.decimal-places",
                                "cubism.editor-model.parameter-source.default",
                                "cubism.editor-model.parameter-source.description",
                                "cubism.editor-model.parameter-source.guid",
                                "cubism.editor-model.parameter-source.id",
                                "cubism.editor-model.parameter-source.interpolation-epsilon",
                                "cubism.editor-model.parameter-source.maximum",
                                "cubism.editor-model.parameter-source.minimum",
                                "cubism.editor-model.parameter-source.model-source",
                                "cubism.editor-model.parameter-source.morph-target",
                                "cubism.editor-model.parameter-source.name",
                                "cubism.editor-model.parameter-source.param-type",
                                "cubism.editor-model.parameter-source.parent-group",
                                "cubism.editor-model.parameter-source.repeat",
                                "cubism.editor-model.parameter-source.set-combined",
                                "cubism.editor-model.parameter-source.set-decimal-places",
                                "cubism.editor-model.parameter-source.set-default",
                                "cubism.editor-model.parameter-source.set-description",
                                "cubism.editor-model.parameter-source.set-id",
                                "cubism.editor-model.parameter-source.set-maximum",
                                "cubism.editor-model.parameter-source.set-minimum",
                                "cubism.editor-model.parameter-source.set-name",
                                "cubism.editor-model.parameter-source.set-repeat",
                                "cubism.editor-model.parameter-source.snap-epsilon",
                                "cubism.editor-model.parameter-source.type-morph-target",
                                "cubism.editor-model.parameter-source.type-normal",
                                "cubism.editor-model.parameter-validator.allow-repeat",
                                "cubism.editor-model.parameter-validator.class",
                                "cubism.editor-model.parameter-validator.default-change-affects-morph-target",
                                "cubism.editor-model.parameter-validator.keys-outside-range",
                                "cubism.editor-model.parameter-validator.reject-type-change",
                                "cubism.editor-model.parameter-validator.supports-type",
                                "cubism.editor-model.parameter-validator.valid-id",
                                "cubism.editor-model.parameter.class",
                                "cubism.editor-model.parameter.id",
                                "cubism.editor-model.parameter.source",
                                "cubism.editor-model.parameter.value",
                                "cubism.editor-model.part-form.class",
                                "cubism.editor-model.part-form.create",
                                "cubism.editor-model.part-form.draw-order",
                                "cubism.editor-model.part-form.set-draw-order",
                                "cubism.editor-model.part-guid.create",
                                "cubism.editor-model.part-handler.add-part-child",
                                "cubism.editor-model.part-handler.class",
                                "cubism.editor-model.part-handler.create-undo-for-all-edit",
                                "cubism.editor-model.part-id.class",
                                "cubism.editor-model.part-id.create",
                                "cubism.editor-model.part-id.value",
                                "cubism.editor-model.part-source.add-child",
                                "cubism.editor-model.part-source.children",
                                "cubism.editor-model.part-source.class",
                                "cubism.editor-model.part-source.create",
                                "cubism.editor-model.part-source.create-undo-for-basic-settings",
                                "cubism.editor-model.part-source.default-order",
                                "cubism.editor-model.part-source.edit-color",
                                "cubism.editor-model.part-source.enable-draw-order-group",
                                "cubism.editor-model.part-source.handler",
                                "cubism.editor-model.part-source.id",
                                "cubism.editor-model.part-source.keyforms",
                                "cubism.editor-model.part-source.local-name",
                                "cubism.editor-model.part-source.parent",
                                "cubism.editor-model.part-source.remove-child",
                                "cubism.editor-model.part-source.set-default-order",
                                "cubism.editor-model.part-source.set-edit-color",
                                "cubism.editor-model.part-source.set-guid",
                                "cubism.editor-model.part-source.set-id",
                                "cubism.editor-model.part-source.set-local-name",
                                "cubism.editor-model.part-source.set-sketch",
                                "cubism.editor-model.part-source.sketch",
                                "cubism.editor-model.part.class",
                                "cubism.editor-model.part.current-keyform",
                                "cubism.editor-model.part.id",
                                "cubism.editor-model.part.parts-opacity",
                                "cubism.editor-model.part.source",
                                "cubism.editor-model.physics-settings-source-set.class",
                                "cubism.editor-model.physics-settings-source-set.gravity",
                                "cubism.editor-model.physics-settings-source-set.setting-fps",
                                "cubism.editor-model.physics-settings-source-set.sources",
                                "cubism.editor-model.physics-settings-source-set.wind",
                                "cubism.editor-model.physics-settings-source.class",
                                "cubism.editor-model.physics-settings-source.id",
                                "cubism.editor-model.physics-settings-source.inputs",
                                "cubism.editor-model.physics-settings-source.name",
                                "cubism.editor-model.physics-settings-source.outputs",
                                "cubism.editor-model.physics-settings-source.total-angle",
                                "cubism.editor-model.physics-settings-source.vertices",
                                "cubism.editor-model.point-ref.class",
                                "cubism.editor-model.point-ref.index",
                                "cubism.editor-model.point-ref.mesh",
                                "cubism.editor-model.point-selector.add",
                                "cubism.editor-model.point-selector.add-weighted",
                                "cubism.editor-model.point-selector.class",
                                "cubism.editor-model.point-selector.clear",
                                "cubism.editor-model.point-selector.remove",
                                "cubism.editor-model.point-selector.selected-points",
                                "cubism.editor-model.point-selector.weight",
                                "cubism.editor-model.point.class",
                                "cubism.editor-model.point.x",
                                "cubism.editor-model.point.y",
                                "cubism.editor-model.project.children",
                                "cubism.editor-model.project.class",
                                "cubism.editor-model.psd-blend.class",
                                "cubism.editor-model.psd-blend.key",
                                "cubism.editor-model.psd-document-companion.class",
                                "cubism.editor-model.psd-document.class",
                                "cubism.editor-model.psd-document.companion",
                                "cubism.editor-model.psd-document.parse-file",
                                "cubism.editor-model.psd-import-process.class",
                                "cubism.editor-model.psd-import-process.instance",
                                "cubism.editor-model.psd-import-process.replace",
                                "cubism.editor-model.psd-progress.class",
                                "cubism.editor-model.psd-progress.default",
                                "cubism.editor-model.pt-tns.class",
                                "cubism.editor-model.pt-tns.corner",
                                "cubism.editor-model.pt-tns.pos",
                                "cubism.editor-model.pt-tns.set-corner",
                                "cubism.editor-model.rect.class",
                                "cubism.editor-model.rect.height",
                                "cubism.editor-model.rect.width",
                                "cubism.editor-model.rect.x",
                                "cubism.editor-model.rect.y",
                                "cubism.editor-model.render-type.art-path",
                                "cubism.editor-model.render-type.art-path-illegal",
                                "cubism.editor-model.render-type.class",
                                "cubism.editor-model.render-type.normal",
                                "cubism.editor-model.render-type.psd-export",
                                "cubism.editor-model.resource-file.src-file",
                                "cubism.editor-model.rotation-form.angle",
                                "cubism.editor-model.rotation-form.create",
                                "cubism.editor-model.rotation-form.origin-x",
                                "cubism.editor-model.rotation-form.origin-y",
                                "cubism.editor-model.rotation-form.reflect-x",
                                "cubism.editor-model.rotation-form.reflect-y",
                                "cubism.editor-model.rotation-form.scale",
                                "cubism.editor-model.rotation-form.set-angle",
                                "cubism.editor-model.rotation-form.set-origin-x",
                                "cubism.editor-model.rotation-form.set-origin-y",
                                "cubism.editor-model.rotation-form.set-reflect-x",
                                "cubism.editor-model.rotation-form.set-reflect-y",
                                "cubism.editor-model.rotation-form.set-scale",
                                "cubism.editor-model.rotation-source.base-angle",
                                "cubism.editor-model.rotation-source.class",
                                "cubism.editor-model.rotation-source.create",
                                "cubism.editor-model.rotation-source.keyforms",
                                "cubism.editor-model.rotation-source.set-base-angle",
                                "cubism.editor-model.rotation.class",
                                "cubism.editor-model.scene-document.animation",
                                "cubism.editor-model.scene-document.class",
                                "cubism.editor-model.scene-document.complete-pack",
                                "cubism.editor-model.scene-document.current-edit-mode",
                                "cubism.editor-model.scene-document.height",
                                "cubism.editor-model.scene-document.scene-source",
                                "cubism.editor-model.scene-document.set-height",
                                "cubism.editor-model.scene-document.set-width",
                                "cubism.editor-model.scene-document.update-modified",
                                "cubism.editor-model.scene-document.view-contexts",
                                "cubism.editor-model.scene-document.width",
                                "cubism.editor-model.scene-graph.component-objects",
                                "cubism.editor-model.scene-handler.basic-undo",
                                "cubism.editor-model.scene-handler.create",
                                "cubism.editor-model.scene-instance.all-tracks",
                                "cubism.editor-model.scene-instance.class",
                                "cubism.editor-model.scene-instance.current-time",
                                "cubism.editor-model.scene-instance.root-track",
                                "cubism.editor-model.scene-guid.create",
                                "cubism.editor-model.scene-source.class",
                                "cubism.editor-model.scene-source.create",
                                "cubism.editor-model.scene-source.deep-copy",
                                "cubism.editor-model.scene-source.default-curve-type",
                                "cubism.editor-model.scene-source.default-part-curve-type",
                                "cubism.editor-model.scene-source.export-motion-file",
                                "cubism.editor-model.scene-source.fix-aspect",
                                "cubism.editor-model.scene-source.freeze-mode",
                                "cubism.editor-model.scene-source.freeze-pos",
                                "cubism.editor-model.scene-source.guid",
                                "cubism.editor-model.scene-source.lock-marker",
                                "cubism.editor-model.scene-source.marker",
                                "cubism.editor-model.scene-source.movie-info",
                                "cubism.editor-model.scene-source.root-track",
                                "cubism.editor-model.scene-source.scene-instances",
                                "cubism.editor-model.scene-source.scene-name",
                                "cubism.editor-model.scene-source.set-default-curve-type",
                                "cubism.editor-model.scene-source.set-default-part-curve-type",
                                "cubism.editor-model.scene-source.set-export-motion-file",
                                "cubism.editor-model.scene-source.set-fix-aspect",
                                "cubism.editor-model.scene-source.set-freeze-mode",
                                "cubism.editor-model.scene-source.set-freeze-pos",
                                "cubism.editor-model.scene-source.set-guid",
                                "cubism.editor-model.scene-source.set-lock-marker",
                                "cubism.editor-model.scene-source.set-marker",
                                "cubism.editor-model.scene-source.set-scene-name",
                                "cubism.editor-model.scene-source.set-tag",
                                "cubism.editor-model.scene-source.set-target-version",
                                "cubism.editor-model.scene-source.tag",
                                "cubism.editor-model.scene-time.frame",
                                "cubism.editor-model.scene-time.set-frame",
                                "cubism.editor-model.selector.replace-selected",
                                "cubism.editor-model.selector.selected",
                                "cubism.editor-model.simple-undo.create",
                                "cubism.editor-model.target-version.number",
                                "cubism.editor-model.target-version.values",
                                "cubism.editor-model.texture-atlas-guid",
                                "cubism.editor-model.texture-atlas.atlas-version",
                                "cubism.editor-model.texture-atlas.class",
                                "cubism.editor-model.texture-atlas.create",
                                "cubism.editor-model.texture-atlas.guid",
                                "cubism.editor-model.texture-atlas.height",
                                "cubism.editor-model.texture-atlas.model-images",
                                "cubism.editor-model.texture-atlas.name",
                                "cubism.editor-model.texture-atlas.width",
                                "cubism.editor-model.texture-handler.add-model-image-group",
                                "cubism.editor-model.texture-handler.add-texture-atlas",
                                "cubism.editor-model.texture-handler.remove-model-image",
                                "cubism.editor-model.texture-handler.remove-texture-atlas",
                                "cubism.editor-model.texture-input-extension.add-input",
                                "cubism.editor-model.texture-input-extension.class",
                                "cubism.editor-model.texture-input-extension.create",
                                "cubism.editor-model.texture-input-extension.current-input",
                                "cubism.editor-model.texture-input-extension.current-texture-input-data",
                                "cubism.editor-model.texture-input-extension.inputs",
                                "cubism.editor-model.texture-input-extension.model-image-input",
                                "cubism.editor-model.texture-input-extension.remove-input",
                                "cubism.editor-model.texture-input-extension.set-current-input",
                                "cubism.editor-model.texture-input-extension.texture-atlas-input",
                                "cubism.editor-model.texture-input-extension.texture-inputs",
                                "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs",
                                "cubism.editor-model.texture-input-model-image.cached-image",
                                "cubism.editor-model.texture-input-model-image.class",
                                "cubism.editor-model.texture-input-model-image.create",
                                "cubism.editor-model.texture-input-model-image.model-image",
                                "cubism.editor-model.texture-input-model-image.model-image-guid",
                                "cubism.editor-model.texture-input-texture-atlas-region.class",
                                "cubism.editor-model.texture-input-texture-atlas-region.create",
                                "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid",
                                "cubism.editor-model.texture-input.cached-image",
                                "cubism.editor-model.texture-manager.all-model-images",
                                "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups",
                                "cubism.editor-model.texture-manager.handler",
                                "cubism.editor-model.texture-manager.model-image-groups",
                                "cubism.editor-model.texture-manager.raw-images",
                                "cubism.editor-model.texture-manager.texture-atlases",
                                "cubism.editor-model.texture-state.model-image",
                                "cubism.editor-model.texture-state.texture-atlas",
                                "cubism.editor-model.texture-undo.force-redo",
                                "cubism.editor-model.texture-undo.layer-input.create",
                                "cubism.editor-model.texture-undo.raw-image.create",
                                "cubism.editor-model.texture-undo.undo",
                                "cubism.editor-model.texture.guid",
                                "cubism.editor-model.track-group.add-child",
                                "cubism.editor-model.track-group.children",
                                "cubism.editor-model.track-group.class",
                                "cubism.editor-model.track-group.create",
                                "cubism.editor-model.track-group.remove-child",
                                "cubism.editor-model.track-guid.create",
                                "cubism.editor-model.track-guide-image.class",
                                "cubism.editor-model.track-guide-image.create",
                                "cubism.editor-model.track-image.class",
                                "cubism.editor-model.track-image.create",
                                "cubism.editor-model.track-instance.source",
                                "cubism.editor-model.track-instance.update",
                                "cubism.editor-model.track-moc3.class",
                                "cubism.editor-model.track-moc3.create",
                                "cubism.editor-model.track-model-instance.class",
                                "cubism.editor-model.track-model.class",
                                "cubism.editor-model.track-model.create",
                                "cubism.editor-model.track-model.model",
                                "cubism.editor-model.track-model.resource-ref",
                                "cubism.editor-model.track-scene.class",
                                "cubism.editor-model.track-scene.create",
                                "cubism.editor-model.track-scene.resource-scene-guid",
                                "cubism.editor-model.track-sound.class",
                                "cubism.editor-model.track-sound.create",
                                "cubism.editor-model.track-source.class",
                                "cubism.editor-model.track-source.duration",
                                "cubism.editor-model.track-source.editable",
                                "cubism.editor-model.track-source.effect-manager",
                                "cubism.editor-model.track-source.guid",
                                "cubism.editor-model.track-source.guide",
                                "cubism.editor-model.track-source.internal-offset",
                                "cubism.editor-model.track-source.key-frames",
                                "cubism.editor-model.track-source.mute",
                                "cubism.editor-model.track-source.name",
                                "cubism.editor-model.track-source.origin-point",
                                "cubism.editor-model.track-source.parent",
                                "cubism.editor-model.track-source.repeat",
                                "cubism.editor-model.track-source.set-duration",
                                "cubism.editor-model.track-source.set-editable",
                                "cubism.editor-model.track-source.set-guid",
                                "cubism.editor-model.track-source.set-guide",
                                "cubism.editor-model.track-source.set-internal-offset",
                                "cubism.editor-model.track-source.set-mute",
                                "cubism.editor-model.track-source.set-name",
                                "cubism.editor-model.track-source.set-origin-point",
                                "cubism.editor-model.track-source.set-repeat",
                                "cubism.editor-model.track-source.set-solo-switch",
                                "cubism.editor-model.track-source.set-start",
                                "cubism.editor-model.track-source.set-user-data",
                                "cubism.editor-model.track-source.set-visible",
                                "cubism.editor-model.track-source.solo-or-visible",
                                "cubism.editor-model.track-source.solo-switch",
                                "cubism.editor-model.track-source.start",
                                "cubism.editor-model.track-source.user-data",
                                "cubism.editor-model.track-source.visible",
                                "cubism.editor-model.track-text.class",
                                "cubism.editor-model.track-text.create",
                                "cubism.editor-model.undo-add-remove-extension.create",
                                "cubism.editor-model.undo-add-remove-model-image-group.create",
                                "cubism.editor-model.undo-add-remove-model-image.create",
                                "cubism.editor-model.undo-add-remove-raw-image-wrapper.create",
                                "cubism.editor-model.undo-listener.class",
                                "cubism.editor-model.undo.add",
                                "cubism.editor-model.undo.add-listener",
                                "cubism.editor-model.undo.capture-selection",
                                "cubism.editor-model.undo.class",
                                "cubism.editor-model.undo.execute-undo",
                                "cubism.editor-model.undo.group-undo",
                                "cubism.editor-model.undo.local-simple-factory-create",
                                "cubism.editor-model.undo.local-simple-factory-instance",
                                "cubism.editor-model.update-manager.class",
                                "cubism.editor-model.update-manager.clear-selection",
                                "cubism.editor-model.update-manager.refresh-selection",
                                "cubism.editor-model.update-manager.selection-guid-list",
                                "cubism.editor-model.update-manager.set-selection",
                                "cubism.editor-model.update-manager.update-deformer",
                                "cubism.editor-model.update-manager.update-part",
                                "cubism.editor-model.uu-undo.instance",
                                "cubism.editor-model.uu-undo.local-simple-create",
                                "cubism.editor-model.vector.create",
                                "cubism.editor-model.vector.x",
                                "cubism.editor-model.vector.y",
                                "cubism.editor-model.vector2.class",
                                "cubism.editor-model.vector2.x",
                                "cubism.editor-model.vector2.y",
                                "cubism.editor-model.verify-collector.create",
                                "cubism.editor-model.view.complete-pack",
                                "cubism.editor-model.view.scene-graph",
                                "cubism.editor-model.warp-bezier-extension.bezier-col",
                                "cubism.editor-model.warp-bezier-extension.bezier-row",
                                "cubism.editor-model.warp-bezier-extension.class",
                                "cubism.editor-model.warp-bezier-extension.edit-level",
                                "cubism.editor-model.warp-form.create",
                                "cubism.editor-model.warp-form.positions",
                                "cubism.editor-model.warp-form.set-positions",
                                "cubism.editor-model.warp-source.class",
                                "cubism.editor-model.warp-source.col",
                                "cubism.editor-model.warp-source.create",
                                "cubism.editor-model.warp-source.keyforms",
                                "cubism.editor-model.warp-source.quad-transform",
                                "cubism.editor-model.warp-source.row",
                                "cubism.editor-model.warp-source.set-col",
                                "cubism.editor-model.warp-source.set-quad-transform",
                                "cubism.editor-model.warp-source.set-row",
                                "cubism.editor-model.warp.class",
                                "cubism.editor-model.widget.jcomponent",
                                "cubism.editor-model.writable-image.class",
                                "cubism.editor-model.writable-image.flush",
                                "cubism.editor-model.writable-image.height",
                                "cubism.editor-model.writable-image.int-buffer",
                                "cubism.editor-model.writable-image.j-buffered-image",
                                "cubism.editor-model.writable-image.jbuffered",
                                "cubism.editor-model.writable-image.width",
                                "cubism.editor-model.xy-tns-sequence.class",
                                "cubism.editor-model.xy-tns-sequence.points",
                                "cubism.editor-model.xy-tns-sequence.set-dirty",
                                "cubism.integration.external-app-settings.checkbox.jcheckbox",
                                "cubism.integration.external-app-settings.config.instance",
                                "cubism.integration.external-app-settings.config.read",
                                "cubism.integration.external-app-settings.config.write",
                                "cubism.texture-atlas.affine.class",
                                "cubism.texture-atlas.affine.create",
                                "cubism.texture-atlas.affine.translate",
                                "cubism.texture-atlas.atlas.class",
                                "cubism.texture-atlas.atlas.create",
                                "cubism.texture-atlas.atlas.entries",
                                "cubism.texture-atlas.atlas.height",
                                "cubism.texture-atlas.atlas.name",
                                "cubism.texture-atlas.atlas.update-texture",
                                "cubism.texture-atlas.atlas.width",
                                "cubism.texture-atlas.auto-layout.invoke",
                                "cubism.texture-atlas.data-model.class",
                                "cubism.texture-atlas.data-model.document",
                                "cubism.texture-atlas.data-model.model-source",
                                "cubism.texture-atlas.dialog.class",
                                "cubism.texture-atlas.dialog.init",
                                "cubism.texture-atlas.entry.class",
                                "cubism.texture-atlas.entry.create",
                                "cubism.texture-atlas.entry.image",
                                "cubism.texture-atlas.entry.transform",
                                "cubism.texture-atlas.group-undo.add",
                                "cubism.texture-atlas.image.class",
                                "cubism.texture-atlas.image.guid",
                                "cubism.texture-atlas.image.height",
                                "cubism.texture-atlas.image.local-to-canvas",
                                "cubism.texture-atlas.image.width",
                                "cubism.texture-atlas.model-image-list.class",
                                "cubism.texture-atlas.model-image-list.data-model",
                                "cubism.texture-atlas.model-image-list.init",
                                "cubism.texture-atlas.model-source.texture-manager",
                                "cubism.texture-atlas.native.affine.create",
                                "cubism.texture-atlas.native.container.children",
                                "cubism.texture-atlas.native.data.current-scale",
                                "cubism.texture-atlas.native.data.height",
                                "cubism.texture-atlas.native.data.impl",
                                "cubism.texture-atlas.native.data.items",
                                "cubism.texture-atlas.native.data.scale",
                                "cubism.texture-atlas.native.data.width",
                                "cubism.texture-atlas.native.edit-layer.draw-data-shapes",
                                "cubism.texture-atlas.native.editor-affine.create",
                                "cubism.texture-atlas.native.impl.container",
                                "cubism.texture-atlas.native.item.current-transform",
                                "cubism.texture-atlas.native.item.edit-layer",
                                "cubism.texture-atlas.native.item.height",
                                "cubism.texture-atlas.native.item.model-rect",
                                "cubism.texture-atlas.native.item.rect",
                                "cubism.texture-atlas.native.item.scale",
                                "cubism.texture-atlas.native.item.transform",
                                "cubism.texture-atlas.native.item.width",
                                "cubism.texture-atlas.native.layer-ref.layer",
                                "cubism.texture-atlas.native.layer-ref.set-transform",
                                "cubism.texture-atlas.native.layer-ref.transform",
                                "cubism.texture-atlas.native.receiver.class",
                                "cubism.texture-atlas.native.receiver.data",
                                "cubism.texture-atlas.native.receiver.overflow",
                                "cubism.texture-atlas.native.receiver.settings",
                                "cubism.texture-atlas.native.rect.height",
                                "cubism.texture-atlas.native.rect.width",
                                "cubism.texture-atlas.native.rect.x",
                                "cubism.texture-atlas.native.rect.y",
                                "cubism.texture-atlas.native.settings.margin",
                                "cubism.texture-atlas.native.settings.model-image",
                                "cubism.texture-atlas.native.settings.rotate",
                                "cubism.texture-atlas.native.settings.scale",
                                "cubism.texture-atlas.page-edit.command.add-listener",
                                "cubism.texture-atlas.page-edit.command.add.create",
                                "cubism.texture-atlas.page-edit.command.add.redo",
                                "cubism.texture-atlas.page-edit.command.delete.create",
                                "cubism.texture-atlas.page-edit.command.delete.redo",
                                "cubism.texture-atlas.page-edit.command.resize.create",
                                "cubism.texture-atlas.page-edit.command.resize.redo",
                                "cubism.texture-atlas.page-edit.command.set-can-redo",
                                "cubism.texture-atlas.page-edit.container.child-count",
                                "cubism.texture-atlas.page-edit.container.set-dirty",
                                "cubism.texture-atlas.page-edit.data-model.pages",
                                "cubism.texture-atlas.page-edit.data-model.undo-manager",
                                "cubism.texture-atlas.page-edit.page-state.create",
                                "cubism.texture-atlas.page-edit.page-state.height",
                                "cubism.texture-atlas.page-edit.page-state.resize",
                                "cubism.texture-atlas.page-edit.page-state.width",
                                "cubism.texture-atlas.page-edit.undo-manager.add-edit",
                                "cubism.texture-atlas.page-edit.view.rebuild-tabs",
                                "cubism.texture-atlas.scale-lock.edit-layer-image",
                                "cubism.texture-atlas.statistics.data-model.current-page",
                                "cubism.texture-atlas.statistics.page-state.atlas",
                                "cubism.texture-atlas.statistics.view-data-model",
                                "cubism.texture-atlas.statistics.view-init",
                                "cubism.texture-atlas.texture-input-relink.helper-instance",
                                "cubism.texture-atlas.texture-input-relink.rebuild",
                                "cubism.texture-atlas.texture-manager-handler.drawable-uses",
                                "cubism.texture-atlas.texture-manager.atlases",
                                "cubism.texture-atlas.texture-manager.change-input-to-atlas",
                                "cubism.texture-atlas.texture-manager.images",
                                "cubism.texture-atlas.texture-manager.reinit-input",
                                "cubism.texture-atlas.undo.create",
                                "cubism.texture-atlas.undo.force-redo",
                                "object-context-menu.art-mesh.class",
                                "object-context-menu.glue.class",
                                "object-context-menu.id-value",
                                "object-context-menu.menu-item.create",
                                "object-context-menu.menu-item.label",
                                "object-context-menu.menu-separator.create",
                                "object-context-menu.menu.append",
                                "object-context-menu.workspace.menu.append",
                                "object-context-menu.menu.component",
                                "object-context-menu.menu.items",
                                "object-context-menu.object-id",
                                "object-context-menu.parameter-group-id",
                                "object-context-menu.parameter-group.class",
                                "object-context-menu.parameter-id",
                                "object-context-menu.parameter-point.guid-value",
                                "object-context-menu.parameter.class",
                                "object-context-menu.parameter.group-row.class",
                                "object-context-menu.parameter.group-row.source",
                                "object-context-menu.parameter.row-parameters",
                                "object-context-menu.part.class",
                                "object-context-menu.rotation.class",
                                "object-context-menu.submenu.append",
                                "object-context-menu.submenu.create",
                                "object-context-menu.warp.class",
                                "object-context-menu.workspace.selected",
                                "object-context-menu.workspace.selection-source",
                                "cubism.editor-model.official-export.export",
                                "cubism.editor-model.official-export.exporter-create",
                                "cubism.editor-model.official-export.exporter-settings",
                                "cubism.editor-model.official-export.format-300",
                                "cubism.editor-model.official-export.format-330",
                                "cubism.editor-model.official-export.format-400",
                                "cubism.editor-model.official-export.format-420",
                                "cubism.editor-model.official-export.format-500",
                                "cubism.editor-model.official-export.moc-bytes",
                                "cubism.editor-model.official-export.model-json-create",
                                "cubism.editor-model.official-export.model-json-format",
                                "cubism.editor-model.official-export.model-json-format-v3",
                                "cubism.editor-model.official-export.model-json-set-display-info",
                                "cubism.editor-model.official-export.model-json-set-format",
                                "cubism.editor-model.official-export.model-json-set-moc",
                                "cubism.editor-model.effect-parameter-groups.add-all",
                                "cubism.editor-model.effect-parameter-groups.class",
                                "cubism.editor-model.effect-parameter-groups.clear",
                                "cubism.editor-model.effect-parameter-groups.get-group",
                                "cubism.editor-model.effect-parameter-groups.update",
                                "cubism.editor-model.effect-parameter-type.class",
                                "cubism.editor-model.effect-parameter-type.eye-blink",
                                "cubism.editor-model.effect-parameter-type.lipsync",
                                "cubism.editor-model.model-info.effect-parameter-groups",
                                "cubism.editor-model.official-export.model-json-set-effect-groups",
                                "cubism.editor-model.official-export.model-json-set-physics",
                                "cubism.editor-model.official-export.model-json-set-user-data",
                                "cubism.editor-model.official-export.model-json-textures",
                                "cubism.editor-model.official-export.physics-json-create",
                                "cubism.editor-model.official-export.physics-json-format",
                                "cubism.editor-model.official-export.physics-settings-set",
                                "cubism.editor-model.official-export.physics-verified-set",
                                "cubism.editor-model.official-export.user-data-json-create",
                                "cubism.editor-model.official-export.user-data-json-format",
                                "cubism.editor-model.official-export.display-info-create",
                                "cubism.editor-model.official-export.display-info-format",
                                "cubism.editor-model.official-export.export-type-nizima",
                                "cubism.editor-model.official-export.export-type-sdk",
                                "cubism.editor-model.official-export.exported-model",
                                "cubism.editor-model.official-export.model-viewer-setting",
                                "cubism.editor-model.official-export.texture-images",
                                "cubism.editor-model.official-export.track-cursor-guid",
                                "cubism.editor-model.official-export.track-cursor-settings",
                                "cubism.editor-model.official-export.track-cursor-value",
                                "cubism.editor-model.official-export.track-cursor-weight",
                                "cubism.editor-model.writable-image.create-reduced",
                                "object-context-menu.workspace.selection.class",
                                "cubism.editor-model.parameter-group.set-id",
                                "cubism.editor-model.part-source.set-enable-draw-order-group",
                                "cubism.editor-model.warp-bezier-extension.set-bezier-col",
                                "cubism.editor-model.warp-bezier-extension.set-bezier-row",
                                "cubism.editor-model.model-source.create-model-instance",
                                "cubism.editor-model.model.save-parameters",
                                "cubism.editor-model.model.load-parameters",
                                "cubism.editor-model.parameter.set-value",
                                "cubism.editor-model.physics-settings-source.enable",
                                "cubism.editor-model.physics-output.destination",
                                "cubism.editor-model.physics-controller.companion",
                                "cubism.editor-model.physics-controller.step",
                                "cubism.editor-model.physics-engine.create",
                                "cubism.editor-model.physics-bake.noop-callback",
                                "cubism.editor-model.mutable-sequence.companion",
                                "cubism.editor-model.mutable-sequence.optimize-curve",
                                "cubism.editor-model.mutable-sequence.simplify-curve",
                                "cubism.editor-model.mutable-sequence.clear",
                                "cubism.editor-model.mutable-sequence.double-value",
                                "cubism.editor-model.mutable-sequence.set-double-value-auto",
                                "cubism.editor-model.mutable-sequence.points",
                                "cubism.editor-model.mutable-sequence.create",
                                "cubism.editor-model.bezier-point.pos",
                                "cubism.editor-model.bezier-point.value",
                                "cubism.editor-model.auto-face-deformer-creator.create",
                                "cubism.editor-model.auto-face-deformer-creator.run",
                                "cubism.editor-model.auto-face-deformer-slot.class",
                                "cubism.editor-model.auto-face-deformer-slot.value-of",
                                "cubism.editor-model.auto-face-motion-context.create",
                                "cubism.editor-model.auto-face-motion-generator.apply",
                                "cubism.editor-model.auto-face-motion-generator.create",
                                "cubism.editor-model.auto-face-motion-slot.class",
                                "cubism.editor-model.auto-face-motion-slot.value-of",
                                "object-context-menu.workspace.selector",
                                "cubism.editor-model.form-animation-set.create-keyframe",
                                "cubism.editor-model.form-animation-set.form-map",
                                "cubism.editor-model.form-animation-set.prepare-undo",
                                "cubism.editor-model.form-animation-set.remove-keyframe",
                                "cubism.editor-model.form-animation-set.update-track-instance",
                                "cubism.editor-model.form-frame.pos",
                                "cubism.editor-model.form-frame.target-form",
                                "cubism.editor-model.form-key-forms.guid",
                                "cubism.editor-model.form-key-forms.keyframes",
                                "cubism.editor-model.form-key-forms.name",
                                "cubism.editor-model.form.all-point-ref",
                                "cubism.editor-model.param-controllable-guid.create",
                                "cubism.editor-model.point-ref.move-to-local",
                                "cubism.editor-model.point-ref.pos",
                                "cubism.editor-model.resource-linked-guide-images.create",
                                "cubism.editor-model.resource-linked-image.create",
                                "cubism.editor-model.resource-linked-moc3.create",
                                "cubism.editor-model.resource-linked-model.create",
                                "cubism.editor-model.resource-linked-sound.create",
                                "cubism.editor-model.scene-guid.from-string",
                                "cubism.editor-model.text-layer.create-sample",
                                "cubism.editor-model.text-layer.set-text",
                                "cubism.editor-model.text-layer.text",
                                "cubism.editor-model.track-guide-image.replace-resource",
                                "cubism.editor-model.track-image.replace-resource",
                                "cubism.editor-model.track-moc3.set-moc3",
                                "cubism.editor-model.track-model.form-animation-set",
                                "cubism.editor-model.track-model.set-model",
                                "cubism.editor-model.track-scene.replace-scene",
                                "cubism.editor-model.track-sound.replace-resource",
                                "cubism.editor-model.track-text.set-text-layer",
                                "cubism.editor-model.track-text.text-layer",
                                "cubism.editor-model.vector2.create",
                                "cubism.editor-model.art-path-form.class",
                                "cubism.editor-model.art-path-form.create",
                                "cubism.editor-model.art-path-form.positions",
                                "cubism.editor-model.art-path-form.set-positions",
                                "cubism.editor-model.art-path-brush-guid.create",
                                "cubism.editor-model.art-path-brush-setting.brushes",
                                "cubism.editor-model.art-path-brush-setting.class",
                                "cubism.editor-model.art-path-brush.class",
                                "cubism.editor-model.art-path-brush.drawing-curve-type",
                                "cubism.editor-model.art-path-brush.guid",
                                "cubism.editor-model.art-path-brush.id",
                                "cubism.editor-model.art-path-brush.name",
                                "cubism.editor-model.art-path-brush.width-coefficient",
                                "cubism.editor-model.art-path-line-algorithm.value-of",
                                "cubism.editor-model.art-path-point.class",
                                "cubism.editor-model.art-path-point.color",
                                "cubism.editor-model.art-path-point.corner",
                                "cubism.editor-model.art-path-point.create",
                                "cubism.editor-model.art-path-point.curve-position",
                                "cubism.editor-model.art-path-point.id",
                                "cubism.editor-model.art-path-point.opacity",
                                "cubism.editor-model.art-path-point.set-corner",
                                "cubism.editor-model.art-path-point.set-opacity",
                                "cubism.editor-model.art-path-point.set-width",
                                "cubism.editor-model.art-path-point.width",
                                "cubism.editor-model.art-path-source.brush-guid",
                                "cubism.editor-model.art-path-source.class",
                                "cubism.editor-model.art-path-source.closed",
                                "cubism.editor-model.art-path-source.create",
                                "cubism.editor-model.art-path-source.create-undo-for-basic-settings",
                                "cubism.editor-model.art-path-source.default-key-form",
                                "cubism.editor-model.art-path-source.keyforms",
                                "cubism.editor-model.art-path-source.line-algorithm",
                                "cubism.editor-model.art-path-source.set-brush-guid",
                                "cubism.editor-model.art-path-source.set-closed",
                                "cubism.editor-model.art-path-source.set-line-algorithm",
                                "cubism.editor-model.art-path.class",
                                "cubism.editor-model.art-path.current-keyform",
                                "cubism.editor-model.model-source.all-art-paths",
                                "cubism.editor-model.model-source.art-path-brushes-setting",
                                "cubism.editor-model.spline-curve-point.point",
                                "cubism.editor-model.spline-curve-point.set-point",
                                "cubism.editor-model.controller-extension.class",
                                "cubism.editor-model.controller-extension.control-points",
                                "cubism.editor-model.controller-extension.control-curves",
                                "cubism.editor-model.controller-extension.edit-level",
                                "cubism.editor-model.controller-extension.locking",
                                "cubism.editor-model.effect-parameter-groups.groups",
                                "cubism.editor-history.semantic.part-form.source",
                                "cubism.editor-history.semantic.morph-target-param.morph-target",
                                "cubism.editor-history.semantic.scene-basic-data.class",
                                "cubism.editor-history.semantic.scene-basic-data.original",
                                "cubism.editor-history.semantic.track-basic-data.class",
                                "cubism.editor-history.semantic.track-basic-data.original",
                                "cubism.editor-history.semantic.form-animation.selected-objects",
                                "cubism.editor-model.model-source.motion-sync-setting-source-set",
                                "cubism.editor-model.motion-sync-audio-param.audio-id",
                                "cubism.editor-model.motion-sync-audio-param.create",
                                "cubism.editor-model.motion-sync-audio-param.enabled",
                                "cubism.editor-model.motion-sync-audio-param.max",
                                "cubism.editor-model.motion-sync-audio-param.min",
                                "cubism.editor-model.motion-sync-audio-param.name",
                                "cubism.editor-model.motion-sync-audio-param.scale",
                                "cubism.editor-model.motion-sync-bake-setting.create",
                                "cubism.editor-model.motion-sync-bake-setting.set-adjust-tracks-len",
                                "cubism.editor-model.motion-sync-bake-setting.set-audio-level-effect-ratio",
                                "cubism.editor-model.motion-sync-bake-setting.set-audio-level-limit",
                                "cubism.editor-model.motion-sync-bake-setting.set-making-curve",
                                "cubism.editor-model.motion-sync-bake-setting.set-mic-input",
                                "cubism.editor-model.motion-sync-cri-analyzer.analyze",
                                "cubism.editor-model.motion-sync-cri-analyzer.create",
                                "cubism.editor-model.motion-sync-cri-analyzer.initial-params",
                                "cubism.editor-model.motion-sync-cri-analyzer.step-frame",
                                "cubism.editor-model.motion-sync-cubism-param.create",
                                "cubism.editor-model.motion-sync-cubism-param.damper",
                                "cubism.editor-model.motion-sync-cubism-param.max",
                                "cubism.editor-model.motion-sync-cubism-param.min",
                                "cubism.editor-model.motion-sync-cubism-param.name",
                                "cubism.editor-model.motion-sync-cubism-param.parameter-id",
                                "cubism.editor-model.motion-sync-cubism-param.smooth",
                                "cubism.editor-model.motion-sync-detail.audio-id",
                                "cubism.editor-model.motion-sync-id.create",
                                "cubism.editor-model.motion-sync-influency-detail.class",
                                "cubism.editor-model.motion-sync-influency-detail.create",
                                "cubism.editor-model.motion-sync-influency-detail.influence",
                                "cubism.editor-model.motion-sync-influency-detail.reverse",
                                "cubism.editor-model.motion-sync-influency-detail.scale",
                                "cubism.editor-model.motion-sync-mapping-item.audio-id",
                                "cubism.editor-model.motion-sync-mapping-item.create",
                                "cubism.editor-model.motion-sync-mapping-item.details",
                                "cubism.editor-model.motion-sync-mapping-item.set-type",
                                "cubism.editor-model.motion-sync-mapping-item.type",
                                "cubism.editor-model.motion-sync-mapping.audio-parameters",
                                "cubism.editor-model.motion-sync-mapping.create",
                                "cubism.editor-model.motion-sync-mapping.cubism-parameters",
                                "cubism.editor-model.motion-sync-mapping.mapping-map",
                                "cubism.editor-model.motion-sync-mapping.set-use-case",
                                "cubism.editor-model.motion-sync-mapping.sync-type",
                                "cubism.editor-model.motion-sync-mapping.use-case",
                                "cubism.editor-model.motion-sync-post-proc.blend-percentage",
                                "cubism.editor-model.motion-sync-post-proc.create",
                                "cubism.editor-model.motion-sync-post-proc.sample-rate",
                                "cubism.editor-model.motion-sync-post-proc.set-blend-percentage",
                                "cubism.editor-model.motion-sync-post-proc.set-sample-rate",
                                "cubism.editor-model.motion-sync-post-proc.set-smooth-amount",
                                "cubism.editor-model.motion-sync-post-proc.smooth-amount",
                                "cubism.editor-model.motion-sync-resampler.instance",
                                "cubism.editor-model.motion-sync-resampler.resample",
                                "cubism.editor-model.motion-sync-set.add-or-update-item",
                                "cubism.editor-model.motion-sync-set.class",
                                "cubism.editor-model.motion-sync-set.remove-all",
                                "cubism.editor-model.motion-sync-set.sources",
                                "cubism.editor-model.motion-sync-set.update-last-modified-state",
                                "cubism.editor-model.motion-sync-set.verified-sources-for-sdk",
                                "cubism.editor-model.motion-sync-setting-type.influency",
                                "cubism.editor-model.motion-sync-setting-type.shape",
                                "cubism.editor-model.motion-sync-shape-detail.class",
                                "cubism.editor-model.motion-sync-shape-detail.create",
                                "cubism.editor-model.motion-sync-shape-detail.target",
                                "cubism.editor-model.motion-sync-source.check-ready-for-analyze",
                                "cubism.editor-model.motion-sync-source.class",
                                "cubism.editor-model.motion-sync-source.create",
                                "cubism.editor-model.motion-sync-source.id",
                                "cubism.editor-model.motion-sync-source.mapping",
                                "cubism.editor-model.motion-sync-source.name",
                                "cubism.editor-model.motion-sync-source.post-proc-setting",
                                "cubism.editor-model.motion-sync-source.set-name",
                                "cubism.editor-model.motion-sync-sync-type.cri",
                                "cubism.editor-model.motion-sync-use-case.common",
                                "cubism.editor-model.motion-sync-use-case.mouth",
                                "cubism.editor-model.official-export.model-json-set-motion-sync",
                                "cubism.editor-model.official-export.motion-sync-json-format",
                                "cubism.editor-model.official-export.motion-sync-json-instance")),
                union(
                        union(
                                EditorArtPathSelectorContract.REQUIRED_ALIASES,
                                union(
                                        EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES,
                                        EditorArtPathPointBindingSelectorContract.REQUIRED_ALIASES)),
                        union(
                                EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES,
                                union(
                                        EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES,
                                        union(
                                                union(
                                                        EditorAnimationResourceSelectorContract.WRITE_REQUIRED_ALIASES,
                                                        EditorAnimationTimelineEditSelectorContract
                                                                .WRITE_REQUIRED_ALIASES),
                                                union(
                                                        EditorArtMeshExtensionsSelectorContract.REQUIRED_ALIASES,
                                                        union(
                                                                EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES,
                                                                union(
                                                                        EditorArtPathDefaultBrushSelectorContract
                                                                                .WRITE_REQUIRED_ALIASES,
                                                                        union(
                                                                                EditorArtPathLineInfoPickSelectorContract
                                                                                        .REQUIRED_ALIASES,
                                                                                union(
                                                                                        EditorObjectHierarchyEditSelectorContract
                                                                                                .HIT_TEST_ART_MESH_CREATE_REQUIRED_ALIASES,
                                                                                        union(
                                                                                                EditorObjectReadSelectorContract
                                                                                                        .HIT_TEST_READ_ALIASES,
                                                                                                union(
                                                                                                        EditorTemporaryMotionSyncReadSelectorContract
                                                                                                                .RECORD_ALIASES,
                                                                                                        EditorTemporaryMotionSyncWriteSelectorContract
                                                                                                                .RECORD_ALIASES))))))))))));
    }

    private static Set<String> cubism5_0_01Aliases() {
        return union(
                cubism5_0_00Aliases(),
                Set.of(
                        "cubism.editor-model.morph-target.set-parameter",
                        "cubism.editor-model.morph-target.set-parameter-and-key-value"));
    }

    private static Set<String> cubism5_0_02Aliases() {
        return cubism5_0_01Aliases();
    }

    private static Set<String> cubism5_0_03Aliases() {
        return union(cubism5_0_01Aliases(), Set.of("cubism.editor-model.official-export.set-extend-edge"));
    }

    private static Set<String> cubism5_0_04Aliases() {
        return cubism5_0_03Aliases();
    }

    private static Set<String> cubism5_0_05Aliases() {
        return union(cubism5_0_03Aliases(), Set.of("cubism.editor-history.semantic.basic-data.locked-in-hierarchy"));
    }

    private static Set<String> cubism5_0_06Aliases() {
        return cubism5_0_05Aliases();
    }

    private static Set<String> cubism5_1_00Aliases() {
        return union(
                cubism5_0_05Aliases(),
                Set.of(
                        "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
                        "cubism.editor-history.semantic.add-remove.auto-deformer-node.class",
                        "cubism.editor-history.semantic.auto-yure-manager.class",
                        "cubism.editor-history.semantic.auto-yure-manager.deformer",
                        "cubism.editor-history.semantic.auto-yure-manager.parameter",
                        "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                        "cubism.editor-history.semantic.auto-yure-manager.undo-status",
                        "cubism.editor-model.auto-yure-config-extension.add-config",
                        "cubism.editor-model.auto-yure-config-extension.class",
                        "cubism.editor-model.auto-yure-config-extension.create",
                        "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                        "cubism.editor-model.auto-yure-config-extension.remove-config",
                        "cubism.editor-model.auto-yure-config-root-direction.bottom",
                        "cubism.editor-model.auto-yure-config-root-direction.class",
                        "cubism.editor-model.auto-yure-config-root-direction.left",
                        "cubism.editor-model.auto-yure-config-root-direction.right",
                        "cubism.editor-model.auto-yure-config-root-direction.top",
                        "cubism.editor-model.auto-yure-config.class",
                        "cubism.editor-model.auto-yure-config.create",
                        "cubism.editor-model.auto-yure-config.flip",
                        "cubism.editor-model.auto-yure-config.left",
                        "cubism.editor-model.auto-yure-config.right",
                        "cubism.editor-model.auto-yure-config.root-direction",
                        "cubism.editor-model.auto-yure-config.sync-left-right",
                        "cubism.editor-model.auto-yure-creator.apply",
                        "cubism.editor-model.auto-yure-creator.create",
                        "cubism.editor-model.auto-yure-creator.key-values",
                        "cubism.editor-model.parameter-controllable-source.remove-extension",
                        "cubism.editor-model.rotate-3d-extension.camera-x",
                        "cubism.editor-model.rotate-3d-extension.camera-y",
                        "cubism.editor-model.rotate-3d-extension.center-x",
                        "cubism.editor-model.rotate-3d-extension.center-y",
                        "cubism.editor-model.rotate-3d-extension.class",
                        "cubism.editor-model.rotate-3d-extension.create",
                        "cubism.editor-model.rotate-3d-extension.depth-estimation-enabled",
                        "cubism.editor-model.rotate-3d-extension.keyform-filter-kind",
                        "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-0",
                        "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-1",
                        "cubism.editor-model.rotate-3d-extension.perspective",
                        "cubism.editor-model.rotate-3d-extension.reset-depth-buffer",
                        "cubism.editor-model.rotate-3d-extension.rotation-method",
                        "cubism.editor-model.rotate-3d-extension.rotation-range-x",
                        "cubism.editor-model.rotate-3d-extension.rotation-range-y",
                        "cubism.editor-model.rotate-3d-extension.set-camera-x",
                        "cubism.editor-model.rotate-3d-extension.set-camera-y",
                        "cubism.editor-model.rotate-3d-extension.set-center-x",
                        "cubism.editor-model.rotate-3d-extension.set-center-y",
                        "cubism.editor-model.rotate-3d-extension.set-depth-estimation-enabled",
                        "cubism.editor-model.rotate-3d-extension.set-keyform-filter-kind",
                        "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-0",
                        "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-1",
                        "cubism.editor-model.rotate-3d-extension.set-perspective",
                        "cubism.editor-model.rotate-3d-extension.set-rotation-method",
                        "cubism.editor-model.rotate-3d-extension.set-rotation-range-x",
                        "cubism.editor-model.rotate-3d-extension.set-rotation-range-y",
                        "cubism.editor-model.rotate-3d-extension.set-symmetry-x",
                        "cubism.editor-model.rotate-3d-extension.set-symmetry-y",
                        "cubism.editor-model.rotate-3d-extension.set-z-offset",
                        "cubism.editor-model.rotate-3d-extension.symmetry-x",
                        "cubism.editor-model.rotate-3d-extension.symmetry-y",
                        "cubism.editor-model.rotate-3d-extension.update-keyforms",
                        "cubism.editor-model.rotate-3d-extension.z-offset",
                        "cubism.editor-model.rotate-3d-keyform-filter.all-keyforms",
                        "cubism.editor-model.rotate-3d-keyform-filter.class",
                        "cubism.editor-model.rotate-3d-keyform-filter.corners",
                        "cubism.editor-model.rotate-3d-keyform-filter.x-direction",
                        "cubism.editor-model.rotate-3d-keyform-filter.y-direction",
                        "cubism.editor-model.rotate-3d-method.arbitrary-axis",
                        "cubism.editor-model.rotate-3d-method.class",
                        "cubism.editor-model.rotate-3d-method.xy-order",
                        "cubism.editor-model.rotate-3d-method.yx-order",
                        "cubism.editor-model.yure-deform-config.class",
                        "cubism.editor-model.yure-deform-config.create",
                        "cubism.editor-model.yure-deform-config.decay-level",
                        "cubism.editor-model.yure-deform-config.expand-scale",
                        "cubism.editor-model.yure-deform-config.scale-percent-x",
                        "cubism.editor-model.yure-deform-config.scale-percent-y",
                        "cubism.integration.external-app-settings.dialog.build",
                        "cubism.integration.external-app-settings.dialog.class",
                        "cubism.integration.external-app-settings.dialog.remote-checkbox",
                        "cubism.integration.external-app-settings.dialog.show",
                        "cubism.integration.websocket.dispatch.class",
                        "cubism.integration.websocket.dispatch.holder",
                        "cubism.integration.websocket.dispatch.holder-instance",
                        "cubism.integration.websocket.dispatch.instance",
                        "cubism.integration.websocket.dispatch.on-message",
                        "cubism.integration.websocket.dispatch.registry",
                        "cubism.integration.websocket.dispatch.session-lookup",
                        "cubism.integration.websocket.responder.class",
                        "cubism.integration.websocket.responder.send-error",
                        "cubism.integration.websocket.server.class",
                        "cubism.integration.websocket.session.approved",
                        "cubism.integration.websocket.session.class",
                        "cubism.integration.websocket.session.key",
                        "cubism.integration.websocket.session.registered",
                        "cubism.integration.websocket.session.socket"));
    }

    private static Set<String> cubism5_1_01Aliases() {
        return union(
                without(
                        cubism5_1_00Aliases(),
                        Set.of(
                                "cubism.editor-history.semantic.auto-yure-manager.class",
                                "cubism.editor-history.semantic.auto-yure-manager.deformer",
                                "cubism.editor-history.semantic.auto-yure-manager.parameter",
                                "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                                "cubism.editor-history.semantic.auto-yure-manager.undo-status")),
                Set.of(
                        "cubism.editor-history.semantic.auto-yure-status-config.enabled",
                        "cubism.editor-history.semantic.auto-yure-status-config.entries",
                        "cubism.editor-history.semantic.auto-yure-status-config.flip",
                        "cubism.editor-history.semantic.auto-yure-status-config.root-direction",
                        "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right",
                        "cubism.editor-history.semantic.auto-yure-status.class",
                        "cubism.editor-history.semantic.auto-yure-status.parameter",
                        "cubism.editor-history.semantic.auto-yure-status.redo-config",
                        "cubism.editor-history.semantic.auto-yure-status.target-extensions",
                        "cubism.editor-history.semantic.auto-yure-status.undo-config"));
    }

    private static Set<String> cubism5_1_02Aliases() {
        return cubism5_1_01Aliases();
    }

    private static Set<String> cubism5_1_03Aliases() {
        return cubism5_1_02Aliases();
    }

    private static Set<String> cubism5_2_00Aliases() {
        return unionAll(
                cubism5_1_02Aliases(),
                EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES,
                EditorAnimationResourceSelectorContract.RESET_ALL_VIEW_CONTEXT_EXTENSION_ALIASES,
                Set.of(
                        "cubism.editor-history.semantic.add-remove.marker-attr.class",
                        "cubism.editor-history.semantic.add-remove.marker-attr.item",
                        "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
                        "cubism.editor-history.semantic.add-remove.param-ctrl-group.item",
                        "cubism.editor-history.semantic.auto-yure-manager.class",
                        "cubism.editor-history.semantic.auto-yure-manager.deformer",
                        "cubism.editor-history.semantic.auto-yure-manager.parameter",
                        "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                        "cubism.editor-history.semantic.auto-yure-manager.undo-status",
                        "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                        "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                        "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method",
                        "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                        "cubism.editor-history.semantic.deformer-original-shape.class",
                        "cubism.editor-history.semantic.deformer-original-shape.deformer",
                        "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                        "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                        "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                        "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                        "cubism.editor-history.semantic.param-ctrl-element.element",
                        "cubism.editor-history.semantic.param-ctrl-element.get-guid",
                        "cubism.editor-history.semantic.param-ctrl-element.is-add",
                        "cubism.editor-history.semantic.param-ctrl-marker.class",
                        "cubism.editor-history.semantic.param-ctrl-point.class",
                        "cubism.editor-history.semantic.scene-basic-data.loop-motion-edit-assist",
                        "cubism.editor-model.mv-param-ctrl-group.head-guid",
                        "cubism.editor-model.app-controller.view-change-listeners",
                        "cubism.editor-model.art-mesh-param-ctrl-point.class",
                        "cubism.editor-model.art-mesh-param-ctrl-point.create",
                        "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id",
                        "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point",
                        "cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id",
                        "cubism.editor-model.art-mesh-param-ctrl-point.set-triangle",
                        "cubism.editor-model.art-mesh-param-ctrl-point.triangle",
                        "cubism.editor-model.attr-f.set-value-curve",
                        "cubism.editor-model.scene-source.loop-motion-edit-assist",
                        "cubism.editor-model.scene-source.set-loop-motion-edit-assist",
                        "cubism.editor-model.instant-drag-edit-point.canvas-pos",
                        "cubism.editor-model.instant-drag-edit-point.class",
                        "cubism.editor-model.instant-drag-edit-point.create",
                        "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
                        "cubism.editor-model.param-ctrl-bake-utils.instance",
                        "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
                        "cubism.editor-model.param-ctrl-calc-group-info.enabled",
                        "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
                        "cubism.editor-model.param-ctrl-calc-group-info.set-enabled",
                        "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
                        "cubism.editor-model.param-ctrl-calc-order-set.list",
                        "cubism.editor-model.param-ctrl-calc-order-set.refresh",
                        "cubism.editor-model.param-ctrl-calc-order-set.set-list",
                        "cubism.editor-model.param-ctrl-calc-order-set.undo",
                        "cubism.editor-model.param-ctrl-direction-assessor.class",
                        "cubism.editor-model.param-ctrl-direction-assessor.create",
                        "cubism.editor-model.param-ctrl-aim-assessor.class",
                        "cubism.editor-model.param-ctrl-aim-assessor.create",
                        "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact",
                        "cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact",
                        "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact",
                        "cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact",
                        "cubism.editor-model.param-ctrl-area-assessor.class",
                        "cubism.editor-model.param-ctrl-area-assessor.create",
                        "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact",
                        "cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact",
                        "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact",
                        "cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact",
                        "cubism.editor-model.param-ctrl-marker.point-color",
                        "cubism.editor-model.param-ctrl-single-assessor.class",
                        "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
                        "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
                        "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
                        "cubism.editor-model.param-ctrl-group-set.add-marker",
                        "cubism.editor-model.param-ctrl-group-set.add-point",
                        "cubism.editor-model.param-ctrl-group-set.class",
                        "cubism.editor-model.param-ctrl-group-set.markers",
                        "cubism.editor-model.param-ctrl-group-set.point",
                        "cubism.editor-model.param-ctrl-group-set.point-list",
                        "cubism.editor-model.param-ctrl-group-set.remove-marker",
                        "cubism.editor-model.param-ctrl-group-set.remove-point",
                        "cubism.editor-model.param-ctrl-group-set.set-dirty",
                        "cubism.editor-model.param-ctrl-group.head-guid",
                        "cubism.editor-model.param-ctrl-group.markers",
                        "cubism.editor-model.param-ctrl-json-serializer.companion",
                        "cubism.editor-model.param-ctrl-json-serializer.create",
                        "cubism.editor-model.param-ctrl-json-serializer.export",
                        "cubism.editor-model.param-ctrl-json-serializer.import",
                        "cubism.editor-model.param-ctrl-line-marker.class",
                        "cubism.editor-model.param-ctrl-line-marker.create",
                        "cubism.editor-model.param-ctrl-line-marker.create-with-points",
                        "cubism.editor-model.param-ctrl-line-marker.end-point-guid",
                        "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid",
                        "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid",
                        "cubism.editor-model.param-ctrl-line-marker.start-point-guid",
                        "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param",
                        "cubism.editor-model.param-ctrl-marker.class",
                        "cubism.editor-model.param-ctrl-marker.control-param-ids",
                        "cubism.editor-model.param-ctrl-marker.guid",
                        "cubism.editor-model.param-ctrl-marker.name",
                        "cubism.editor-model.param-ctrl-marker.point-guids",
                        "cubism.editor-model.param-ctrl-marker.set-name",
                        "cubism.editor-model.param-ctrl-marker.set-stand-alone",
                        "cubism.editor-model.param-ctrl-marker.set-target-assessor",
                        "cubism.editor-model.param-ctrl-marker.stand-alone",
                        "cubism.editor-model.param-ctrl-marker.target-assessor",
                        "cubism.editor-model.param-ctrl-marker.track-guid",
                        "cubism.editor-model.param-ctrl-point.can-use-effector",
                        "cubism.editor-model.param-ctrl-point.guid",
                        "cubism.editor-model.param-ctrl-single-assessor.create",
                        "cubism.editor-model.param-ctrl-single-marker.class",
                        "cubism.editor-model.param-ctrl-single-marker.create",
                        "cubism.editor-model.param-ctrl-single-marker.create-with-point",
                        "cubism.editor-model.param-ctrl-single-marker.point-guid",
                        "cubism.editor-model.param-ctrl-single-marker.set-point-guid",
                        "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
                        "cubism.editor-model.param-ctrl-track-source.class",
                        "cubism.editor-model.param-ctrl-track-source.group-effect",
                        "cubism.editor-model.param-ctrl-track-source.group-set",
                        "cubism.editor-model.param-ctrl-track-source.or-add-group-effect",
                        "cubism.editor-model.point-in-triangle.create",
                        "cubism.editor-model.point-in-triangle.pt-index-1",
                        "cubism.editor-model.point-in-triangle.pt-index-2",
                        "cubism.editor-model.point-in-triangle.pt-index-3",
                        "cubism.editor-model.point-in-triangle.weight-1",
                        "cubism.editor-model.point-in-triangle.weight-2",
                        "cubism.editor-model.point-in-triangle.weight-3",
                        "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
                        "cubism.editor-model.vector2.set"),
                EditorParameterControllerTimelineSelectorContract.REQUIRED_ALIASES);
    }

    private static Set<String> cubism5_2_01Aliases() {
        return cubism5_2_00Aliases();
    }

    private static Set<String> cubism5_2_02Aliases() {
        return cubism5_2_00Aliases();
    }

    private static Set<String> cubism5_3_00Aliases() {
        return unionAll(
                cubism5_2_00Aliases(),
                EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES,
                EditorHistorySemanticSelectorContract.ALIAS_FORM_REQUIRED_ALIASES,
                EditorPartKeyformSelectorContract.REQUIRED_ALIASES,
                EditorAliasSelectorContract.REQUIRED_ALIASES,
                EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES,
                EditorParameterControllerGroupBlendSelectorContract.REQUIRED_ALIASES,
                EditorAnimationSceneOperationSelectorContract.DURATION_LOCK_EXTENSION_ALIASES,
                Set.of(
                        "cubism.editor-history.semantic.basic-data.art-mesh.alpha-composition",
                        "cubism.editor-history.semantic.basic-data.part.clip-guid-list",
                        "cubism.editor-history.semantic.basic-data.part.color-composition",
                        "cubism.editor-history.semantic.basic-data.part.color-overlap",
                        "cubism.editor-history.semantic.basic-data.part.invert-clipping-mask",
                        "cubism.editor-history.semantic.basic-data.part.use-offscreen",
                        "cubism.editor-model.alpha-composition.atop",
                        "cubism.editor-model.alpha-composition.class",
                        "cubism.editor-model.alpha-composition.conjoint",
                        "cubism.editor-model.alpha-composition.disjoint",
                        "cubism.editor-model.alpha-composition.out",
                        "cubism.editor-model.alpha-composition.over",
                        "cubism.editor-model.alpha-composition.values",
                        "cubism.editor-model.art-mesh-source.alpha-composition",
                        "cubism.editor-model.art-mesh-source.set-alpha-composition",
                        "cubism.editor-model.layer-entry.transparency-shapes",
                        "cubism.editor-model.official-export.format-530",
                        "cubism.editor-model.official-export.set-invisible-alias",
                        "cubism.editor-model.part-form.multiply-color",
                        "cubism.editor-model.part-form.opacity",
                        "cubism.editor-model.part-form.screen-color",
                        "cubism.editor-model.part-form.set-opacity",
                        "cubism.editor-model.part-source.alpha-composition",
                        "cubism.editor-model.part-source.clip-guid-list",
                        "cubism.editor-model.part-source.color-composition",
                        "cubism.editor-model.part-source.invert-clipping-mask",
                        "cubism.editor-model.part-source.set-alpha-composition",
                        "cubism.editor-model.part-source.set-color-composition",
                        "cubism.editor-model.part-source.set-invert-clipping-mask",
                        "cubism.editor-model.part-source.set-use-offscreen",
                        "cubism.editor-model.part-source.use-offscreen",
                        "cubism.editor-model.render-type.onion-skin-for-modeling",
                        "cubism.editor-model.texture-handler.remove-raw-image"));
    }

    private static Set<String> cubism5_3_01Aliases() {
        return cubism5_3_00Aliases();
    }

    private static Set<String> cubism5_3_04Aliases() {
        return union(
                cubism5_3_00Aliases(),
                dev.turboism.mapping.verification.selector.TextureAtlasSelectorContract.SCALE_LOCK_ALIASES);
    }
    // </version-matrix:em-sets>

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "Editor model");
        // Each exact record owns its capability and alias scope. 5.3.03 reuses the mature
        // non-semantic 5.3.02 surface but does not claim unreviewed native semantic history.
        if (RECORD_5_2_03.equals(record)) {
            return record.toManifest(
                    ADAPTER_SLICE_ID,
                    ObjectContextMenuVerificationManifest.capabilities(cubism52Capabilities()),
                    ObjectContextMenuVerificationManifest.aliases(cubism52Aliases()));
        }
        if (RECORD_5_3_03.equals(record)) {
            return record.toManifest(
                    ADAPTER_SLICE_ID,
                    ObjectContextMenuVerificationManifest.capabilities(cubism5303Capabilities()),
                    ObjectContextMenuVerificationManifest.aliases(cubism5303Aliases()));
        }
        // <version-matrix:em-arms>
        if (RECORD_5_0_00.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_00Capabilities(), cubism5_0_00Aliases());
        }
        if (RECORD_5_0_01.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_01Capabilities(), cubism5_0_01Aliases());
        }
        if (RECORD_5_0_02.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_02Capabilities(), cubism5_0_02Aliases());
        }
        if (RECORD_5_0_03.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_03Capabilities(), cubism5_0_03Aliases());
        }
        if (RECORD_5_0_04.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_04Capabilities(), cubism5_0_04Aliases());
        }
        if (RECORD_5_0_05.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_05Capabilities(), cubism5_0_05Aliases());
        }
        if (RECORD_5_0_06.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_0_06Capabilities(), cubism5_0_06Aliases());
        }
        if (RECORD_5_1_00.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_1_00Capabilities(), cubism5_1_00Aliases());
        }
        if (RECORD_5_1_01.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_1_01Capabilities(), cubism5_1_01Aliases());
        }
        if (RECORD_5_1_02.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_1_02Capabilities(), cubism5_1_02Aliases());
        }
        if (RECORD_5_1_03.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_1_03Capabilities(), cubism5_1_03Aliases());
        }
        if (RECORD_5_2_00.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_2_00Capabilities(), cubism5_2_00Aliases());
        }
        if (RECORD_5_2_01.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_2_01Capabilities(), cubism5_2_01Aliases());
        }
        if (RECORD_5_2_02.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_2_02Capabilities(), cubism5_2_02Aliases());
        }
        if (RECORD_5_3_00.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_3_00Capabilities(), cubism5_3_00Aliases());
        }
        if (RECORD_5_3_01.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_3_01Capabilities(), cubism5_3_01Aliases());
        }
        if (RECORD_5_3_05.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_3_04Capabilities(), cubism5_3_04Aliases());
        }
        if (RECORD_5_3_04.equals(record)) {
            return record.toManifest(ADAPTER_SLICE_ID, cubism5_3_04Capabilities(), cubism5_3_04Aliases());
        }
        // </version-matrix:em-arms>
        return record.toManifest(
                ADAPTER_SLICE_ID,
                ObjectContextMenuVerificationManifest.capabilities(cubism5302Capabilities()),
                ObjectContextMenuVerificationManifest.aliases(cubism5302Aliases()));
    }

    /**
     * Returns the reviewed record admitting one exact Cubism version.
     *
     * @param cubismVersion the version an admitted resolver reports
     * @return the record for that version, or empty when no reviewed record covers it
     */
    static java.util.Optional<ReviewedSliceRecord> recordForVersion(final String cubismVersion) {
        java.util.Objects.requireNonNull(cubismVersion, "cubismVersion");
        for (final ReviewedSliceRecord record : RECORDS) {
            if (record.cubismVersion().equals(cubismVersion)) {
                return java.util.Optional.of(record);
            }
        }
        return java.util.Optional.empty();
    }

    private static Set<String> without(final Set<String> base, final Set<String> excluded) {
        final java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>(base);
        result.removeAll(excluded);
        return Set.copyOf(result);
    }

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final java.util.HashSet<String> values = new java.util.HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }

    static Set<String> cubism5303Capabilities() {
        return union(
                CAPABILITY_IDS,
                Set.of(
                        EditorSelectionReadSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID,
                        EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .READ_CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .CAPABILITY_ID,
                        EditorArtMeshEvaluationReadSelectorContract.CAPABILITY_ID,
                        EditorArtMeshMorphSelectorContract.CAPABILITY_ID,
                        EditorSourceTriangulationSelectorContract.CAPABILITY_ID,
                        EditorRenderPixelsSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID,
                        EditorTextureSelectorContract.REGISTER_BIND_CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerSelectLockSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerGroupBlendSelectorContract.CAPABILITY_ID));
    }

    private static final Set<String> CUBISM_5303_ONLY_ALIASES = Set.of(
            "cubism.editor-model.keyform-grid.keyforms-on-grid",
            "cubism.editor-model.keyform-on-grid.form-guid",
            "cubism.editor-model.undo.local-simple-factory-create",
            "cubism.editor-model.undo.local-simple-factory-instance");

    /**
     * Selector aliases statically verified on the exact 5.3.02 artifact that the authored
     * contract unions do not name. Folded in by record propagation; each entry holds a
     * VERIFIED_STATIC selector in the 5.3.02 record.
     */
    private static final Set<String> CUBISM_5302_PROPAGATED_ALIASES = Set.of(
            "cubism.editor-model.keyform-grid.keyforms-on-grid",
            "cubism.editor-model.keyform-on-grid.form-guid",
            "cubism.editor-model.layer-selector-map.get",
            "cubism.editor-model.morph-target-set.remove",
            "cubism.editor-model.morph-target.set-parameter",
            "cubism.editor-model.morph-target.set-parameter-and-key-value",
            "cubism.editor-model.parameter-controllable-source.internal-set-parent",
            "cubism.editor-model.parameter-group.guid",
            "cubism.editor-model.part-source.remove-child",
            "cubism.editor-model.part.id",
            "cubism.editor-model.part.parts-opacity",
            "cubism.editor-model.texture-undo.force-redo",
            "cubism.editor-model.texture-undo.layer-input.create",
            "cubism.editor-model.texture-undo.raw-image.create",
            "cubism.editor-model.undo.local-simple-factory-create",
            "cubism.editor-model.undo.local-simple-factory-instance");

    /**
     * Exact selector roster carried by the reviewed 5.3.02 static record.
     *
     * @return unmodifiable set of selector aliases verified for Cubism 5.3.02
     */
    public static Set<String> cubism5302Aliases() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(REQUIRED_ALIASES);
        values.addAll(dev.turboism.mapping.verification.selector.TextureAtlasSelectorContract.SCALE_LOCK_ALIASES);
        values.removeAll(CUBISM_5303_ONLY_ALIASES);
        values.addAll(dev.turboism.mapping.selector.MeshToolSessionSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorTextureRelationsSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorRawImagePsdSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorRawImagePsdReplaceSelectorContract.REQUIRED_ALIASES);
        // These four atlas calls are also present in the exact 5.3.02 JAR.
        // Omitting them silently prevents the 5.3.02 layout provider from connecting.
        values.addAll(Set.of(
                "cubism.texture-atlas.texture-input-relink.helper-instance",
                "cubism.texture-atlas.texture-input-relink.rebuild",
                "cubism.texture-atlas.texture-manager-handler.drawable-uses",
                "cubism.texture-atlas.texture-manager.change-input-to-atlas"));
        values.add("cubism.texture-atlas.texture-manager.reinit-input");
        values.addAll(EditorObjectHierarchyEditSelectorContract.EDITABLE_MESH_5302_ALIASES);
        values.addAll(EditorObjectHierarchyEditSelectorContract.ART_MESH_SELECT_5302_ALIASES);
        values.addAll(EditorArtMeshEvaluationReadSelectorContract.NEW_ALIASES);
        values.addAll(EditorArtMeshMorphSelectorContract.NEW_ALIASES);
        values.addAll(EditorTextureSelectorContract.REGISTER_BIND_REQUIRED_ALIASES);
        values.addAll(EditorTextureSelectorContract.DECODE_ORACLE_ALIASES);
        values.addAll(EditorTextureSelectorContract.TEXTURE_INPUT_OBSERVE_ALIASES);
        values.addAll(EditorTextureSelectorContract.REBIND_REQUIRED_ALIASES);
        values.addAll(EditorSourceTriangulationSelectorContract.NEW_ALIASES);
        values.addAll(EditorRenderPixelsSelectorContract.NEW_ALIASES);
        values.addAll(EditorMocExportSelectorContract.NEW_ALIASES);
        values.add(EditorMocExportSelectorContract.MODEL_JSON_SET_EFFECT_GROUPS_ALIAS);
        values.addAll(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .REQUIRED_ALIASES);
        values.addAll(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .MORPH_CACHE_ALIASES);
        values.addAll(CUBISM_5302_PROPAGATED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.BASIC_DATA_OPTIONAL_VERSIONED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.ALIAS_FORM_REQUIRED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES);
        values.addAll(EditorPartKeyformSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorAliasSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorParameterControllerGroupBlendSelectorContract.REQUIRED_ALIASES);
        return Set.copyOf(values);
    }

    /**
     * Exact PSD export/parse/replace capabilities admitted by the reviewed Cubism 5.3.02 record.
     *
     * @return unmodifiable set of capability identifiers admitted for Cubism 5.3.02
     */
    public static Set<String> cubism5302Capabilities() {
        return union(
                cubism5303Capabilities(),
                Set.of(
                        EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID,
                        EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID));
    }

    /**
     * Exact selector roster carried by the reviewed 5.3.03 static record.
     * Every selector verifies statically against the exact artifact.
     *
     * @return unmodifiable set of selector aliases verified for Cubism 5.3.03
     */
    public static Set<String> cubism5303Aliases() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(REQUIRED_ALIASES);
        values.addAll(dev.turboism.mapping.verification.selector.TextureAtlasSelectorContract.SCALE_LOCK_ALIASES);
        values.addAll(Set.of(
                "cubism.editor-model.modeling-document.last-active-view",
                "cubism.editor-model.modeling-view.model",
                "cubism.editor-model.morph-target-set.create-undo",
                "cubism.editor-model.morph-target-set.remove",
                "cubism.editor-model.morph-target.set-parameter",
                "cubism.editor-model.morph-target.set-parameter-and-key-value",
                "cubism.editor-model.parameter-controllable-source.internal-set-parent",
                "cubism.editor-model.parameter-group.guid",
                "cubism.editor-model.part-source.remove-child",
                "cubism.editor-model.part.id"));
        values.addAll(EditorTextureRelationsSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorRawImagePsdSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorRawImagePsdReplaceSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorObjectHierarchyEditSelectorContract.EDITABLE_MESH_5302_ALIASES);
        values.addAll(EditorObjectHierarchyEditSelectorContract.ART_MESH_SELECT_5302_ALIASES);
        values.addAll(EditorArtMeshEvaluationReadSelectorContract.NEW_ALIASES);
        values.addAll(EditorArtMeshMorphSelectorContract.NEW_ALIASES);
        values.addAll(EditorTextureSelectorContract.REGISTER_BIND_REQUIRED_ALIASES);
        values.addAll(EditorTextureSelectorContract.DECODE_ORACLE_ALIASES);
        values.addAll(EditorTextureSelectorContract.TEXTURE_INPUT_OBSERVE_ALIASES);
        values.addAll(EditorTextureSelectorContract.REBIND_REQUIRED_ALIASES);
        values.addAll(EditorSourceTriangulationSelectorContract.NEW_ALIASES);
        values.addAll(EditorRenderPixelsSelectorContract.NEW_ALIASES);
        values.addAll(EditorMocExportSelectorContract.NEW_ALIASES);
        values.addAll(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .REQUIRED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.BASIC_DATA_OPTIONAL_VERSIONED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.ALIAS_FORM_REQUIRED_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES);
        values.addAll(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .MORPH_CACHE_ALIASES);
        values.addAll(EditorPartKeyformSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorAliasSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES);
        values.addAll(EditorParameterControllerGroupBlendSelectorContract.REQUIRED_ALIASES);
        return Set.copyOf(values);
    }

    /**
     * Compatibility alias for {@link #cubism5303Aliases()}; older tests reference the
     * selector roster under its former name.
     *
     * @return unmodifiable set of selector aliases verified for Cubism 5.3.03
     */
    public static Set<String> cubism5303StaticAliases() {
        return cubism5303Aliases();
    }

    /**
     * Returns the mature Editor runtime scope for exact Cubism 5.3.03.
     *
     * <p>The native semantic-history capability and aliases are admitted from the reviewed
     * 5.3.03 record, whose selectors were verified directly against the reviewed artifact.
     * Other 5.3.03-only helper aliases remain recorded but are not required by mature feature
     * contracts.</p>
     */
    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303RuntimeScope() {
        return new PinnedVerifiedResolverWorkflow.RuntimeScope(cubism5303Capabilities(), cubism5303Aliases());
    }

    /** Builds a 5.3.03 validation scope from the read-only baseline plus candidate extras. */
    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303ValidationScope(
            final Set<String> extraCapabilities, final Set<String> extraAliases) {
        return new PinnedVerifiedResolverWorkflow.RuntimeScope(
                union(cubism5303ReadCapabilities(), extraCapabilities), union(cubism5303ReadAliases(), extraAliases));
    }

    @SafeVarargs
    private static Set<String> unionAll(final Set<String>... sets) {
        final java.util.HashSet<String> merged = new java.util.HashSet<>();
        for (final Set<String> set : sets) {
            merged.addAll(set);
        }
        return Set.copyOf(merged);
    }

    /**
     * Task-scoped candidate used only to validate the exact 5.3.03 texture-atlas data-model,
     * automatic-layout, dialog, statistics, and native-invocation Hook families. Within this
     * diagnostic scope, every unrelated write remains excluded.
     */
    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303TextureAtlasValidationScope() {
        final boolean persistence = TextureAtlasVerificationManifest.admits5303PersistenceValidationCandidate();
        final Set<String> capabilities = union(
                Set.of(
                        dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.CAPABILITY_ID,
                        "cubism.texture-atlas.data-model-hook",
                        "cubism.texture-atlas.auto-layout-hook",
                        "cubism.texture-atlas.native-layout-invocation",
                        "cubism.texture-atlas.dialog-injection"),
                persistence ? Set.of(EditorHistoryMoveSelectorContract.CAPABILITY_ID) : Set.of());
        final Set<String> aliases = unionAll(
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.REQUIRED_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.HOOK_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.AUTO_LAYOUT_HOOK_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.NATIVE_INVOCATION_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.DIALOG_INJECTION_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.STATISTICS_ALIASES,
                dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract.PAGE_EDIT_ALIASES,
                persistence ? EditorHistoryMoveSelectorContract.REQUIRED_ALIASES : Set.of());
        return cubism5303ValidationScope(capabilities, aliases);
    }

    /**
     * Task-scoped candidate used only to obtain exact-host evidence for the native
     * semantic-history read families on exact Cubism 5.3.03; no 5.3.03 write capability is admitted.
     */
    static PinnedVerifiedResolverWorkflow.RuntimeScope cubism5303SemanticHistoryValidationScope() {
        return cubism5303ValidationScope(
                Set.of(
                        EditorHistoryReadSelectorContract.CAPABILITY_ID,
                        EditorHistorySemanticSelectorContract.CAPABILITY_ID,
                        EditorHistoryMoveSelectorContract.CAPABILITY_ID),
                unionAll(
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES,
                        EditorHistoryMoveSelectorContract.REQUIRED_ALIASES,
                        EditorHistoryIngressSelectorContract.REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.GROUP_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ART_MESH_FORM_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.WARP_FORM_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ROTATION_FORM_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PART_FORM_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PART_FORM_53_OPTIONAL_ALIASES,
                        EditorHistorySemanticSelectorContract.ALIAS_FORM_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PARAMETER_SNAPSHOT_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PARAMETER_GROUP_SNAPSHOT_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_PART_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_DEFORMER_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_REQUIRED_ALIASES,
                        SIMPLE_UNDO_50_ALIASES,
                        EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.SELECTION_PROJECTION_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.GESTURE_BASE_REQUIRED_ALIASES,
                        EditorHistorySemanticSelectorContract.GESTURE_ACTIONS_REQUIRED_ALIASES));
    }

    /**
     * Returns the capability-scoped exact 5.3.03 read set; no write capability is included.
     *
     * @return unmodifiable set of read-only capability identifiers for Cubism 5.3.03
     */
    public static Set<String> cubism5303ReadCapabilities() {
        return Set.of(
                "cubism.editor-model.read",
                EditorTextureSelectorContract.READ_CAPABILITY_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                EditorObjectReadSelectorContract.STATISTICS_CAPABILITY_ID,
                EditorPsdSnapshotSelectorContract.CAPABILITY_ID,
                EditorPartNameSelectorContract.CAPABILITY_ID,
                EditorPartTreeSelectorContract.CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID,
                EditorModelProfileSelectorContract.PROFILE_READ_CAPABILITY_ID,
                EditorParameterGroupsReadSelectorContract.CAPABILITY_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                EditorModelEditLevelReadSelectorContract.CAPABILITY_ID,
                EditorModelTargetVersionReadSelectorContract.CAPABILITY_ID,
                EditorParameterBindingReadSelectorContract.CAPABILITY_ID,
                EditorMorphTargetSelectorContract.READ_CAPABILITY_ID,
                EditorAnimationReadSelectorContract.CAPABILITY_ID,
                EditorAutoYureReadSelectorContract.CAPABILITY_ID,
                EditorPhysicsReadSelectorContract.CAPABILITY_ID,
                EditorModelInstanceReadSelectorContract.CAPABILITY_ID,
                EditorNativeControlAppearanceReadSelectorContract.CAPABILITY_ID,
                EditorClipMaskReadSelectorContract.CAPABILITY_ID,
                EditorHistoryReadSelectorContract.CAPABILITY_ID);
    }

    /**
     * Exact aliases required by the 5.3.03 model-statistics projection.
     *
     * @return unmodifiable set of selector aliases for model statistics
     */
    public static Set<String> cubism5303StatisticsReadAliases() {
        return union(
                EditorObjectReadSelectorContract.STATISTICS_ALIASES,
                EditorObjectReadSelectorContract.OFFSCREEN_STATISTICS_ALIASES);
    }

    /**
     * Returns the exact 5.3.03 static read alias subset admitted by this manifest.
     *
     * @return unmodifiable set of read-only selector aliases for Cubism 5.3.03
     */
    public static Set<String> cubism5303ReadAliases() {
        final Set<String> baseAliases = Set.of(
                "cubism.editor-model.app-controller.class",
                "cubism.editor-model.app-controller.instance",
                "cubism.editor-model.app-controller.current-document",
                "cubism.editor-model.modeling-document.class",
                "cubism.editor-model.modeling-document.model-source",
                "cubism.editor-model.model-source.class",
                "cubism.editor-model.model-source.current-instance",
                "cubism.editor-model.model-source.guid",
                "cubism.editor-model.model.class",
                "cubism.editor-model.guid.class",
                "cubism.editor-model.guid.value",
                "cubism.editor-model.model-source.parts",
                "cubism.editor-model.model.parts",
                "cubism.editor-model.model-source.all-art-meshes",
                "cubism.editor-model.model.all-art-meshes",
                "cubism.editor-model.art-mesh-source.class",
                "cubism.editor-model.art-mesh.class",
                "cubism.editor-model.parameter.class",
                "cubism.editor-model.parameter.id",
                "cubism.editor-model.parameter.value",
                "cubism.editor-model.parameter-set.parameters",
                "cubism.editor-model.parameter-set.class",
                "cubism.editor-model.parameter-group.class",
                "cubism.editor-model.parameter-group.id",
                "cubism.editor-model.parameter-group.name",
                "cubism.editor-model.parameter-group.description",
                "cubism.editor-model.parameter-group.parent",
                "cubism.editor-model.parameter-group.children",
                "cubism.editor-model.parameter-source.class",
                "cubism.editor-model.parameter-source.id",
                "cubism.editor-model.parameter-source.name",
                "cubism.editor-model.parameter-source.decimal-places",
                "cubism.editor-model.parameter-source.snap-epsilon",
                "cubism.editor-model.parameter-source.interpolation-epsilon",
                "cubism.editor-model.parameter-source.description",
                "cubism.editor-model.parameter-source.minimum",
                "cubism.editor-model.parameter-source.default",
                "cubism.editor-model.parameter-source.maximum",
                "cubism.editor-model.parameter-source.morph-target",
                "cubism.editor-model.parameter-source.repeat");
        return union(
                union(
                        union(
                                union(baseAliases, EditorTextureSelectorContract.READ_REQUIRED_ALIASES),
                                EditorObjectReadSelectorContract.REQUIRED_ALIASES),
                        union(
                                EditorPartNameSelectorContract.REQUIRED_ALIASES,
                                union(
                                        union(
                                                EditorPartTreeSelectorContract.REQUIRED_ALIASES,
                                                EditorPartBasicSettingsSelectorContract.READ_REQUIRED_ALIASES),
                                        union(
                                                union(
                                                        EditorModelProfileSelectorContract
                                                                .PROFILE_READ_REQUIRED_ALIASES,
                                                        EditorParameterGroupsReadSelectorContract.REQUIRED_ALIASES),
                                                union(
                                                        union(
                                                                EditorDefaultKeyformLockReadSelectorContract
                                                                        .REQUIRED_ALIASES,
                                                                union(
                                                                        EditorModelEditLevelReadSelectorContract
                                                                                .REQUIRED_ALIASES,
                                                                        EditorModelTargetVersionReadSelectorContract
                                                                                .REQUIRED_ALIASES)),
                                                        union(
                                                                union(
                                                                        EditorParameterBindingReadSelectorContract
                                                                                .REQUIRED_ALIASES,
                                                                        EditorMorphTargetSelectorContract
                                                                                .READ_REQUIRED_ALIASES),
                                                                union(
                                                                        union(
                                                                                EditorAnimationReadSelectorContract
                                                                                        .REQUIRED_ALIASES,
                                                                                EditorAutoYureReadSelectorContract
                                                                                        .REQUIRED_ALIASES),
                                                                        union(
                                                                                union(
                                                                                        EditorPhysicsReadSelectorContract
                                                                                                .REQUIRED_ALIASES,
                                                                                        EditorModelInstanceReadSelectorContract
                                                                                                .REQUIRED_ALIASES),
                                                                                union(
                                                                                        EditorNativeControlAppearanceReadSelectorContract
                                                                                                .REQUIRED_ALIASES,
                                                                                        union(
                                                                                                EditorClipMaskReadSelectorContract
                                                                                                        .REQUIRED_ALIASES,
                                                                                                EditorHistoryReadSelectorContract
                                                                                                        .REQUIRED_ALIASES)))))))))),
                union(cubism5303StatisticsReadAliases(), EditorPsdSnapshotSelectorContract.REQUIRED_ALIASES));
    }

    private static Set<String> partNameOnlyCapabilities() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(CAPABILITY_IDS);
        values.remove(EditorPartOpacitySelectorContract.CAPABILITY_ID);
        return Set.copyOf(values);
    }

    /**
     * Returns the capability set the reviewed 5.2.03 Editor-model record authorises.
     *
     * <p>5.2.03 is not simply a subset of 5.3.02: three capabilities are <em>substituted</em>
     * rather than dropped, because part opacity, inspector drawable write and part inspector all
     * bind different members on that version. This is the single definition of that difference;
     * callers and tests must not restate it.</p>
     *
     * @return an immutable capability set for exact Cubism 5.2.03
     */
    public static Set<String> cubism52Capabilities() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(CAPABILITY_IDS);
        values.add(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .READ_CAPABILITY_ID);
        values.add(
                dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract.CAPABILITY_ID);
        values.add(EditorArtMeshEvaluationReadSelectorContract.CAPABILITY_ID);
        values.add(EditorArtMeshMorphSelectorContract.CAPABILITY_ID);
        values.add(EditorSourceTriangulationSelectorContract.CAPABILITY_ID);
        values.add(EditorRenderPixelsSelectorContract.CAPABILITY_ID);
        values.add(EditorTextureSelectorContract.REGISTER_BIND_CAPABILITY_ID);
        values.remove(EditorPartOpacitySelectorContract.CAPABILITY_ID);
        values.add(EditorPartOpacityReadSelectorContract.CAPABILITY_ID);
        values.remove(EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID);
        values.add(EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract.CAPABILITY_ID);
        values.remove(EditorPartInspectorSelectorContract.CAPABILITY_ID);
        values.add(EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID);
        // The 5.2.03 record admits the PSD export and replace seams reviewed on 5.3.
        values.add(EditorRawImagePsdSelectorContract.CAPABILITY_ID);
        values.add(EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID);
        values.add(EditorMocExportSelectorContract.CAPABILITY_ID);
        values.add(EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID);
        return Set.copyOf(values);
    }

    private static Set<String> withoutPartOpacityAliases() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(REQUIRED_ALIASES);
        values.removeAll(PART_OPACITY_ADDITIVE_ALIASES);
        values.addAll(PART_NAME_ADDITIVE_ALIASES);
        values.addAll(Set.of(
                "cubism.editor-model.model-source.update-instances",
                "cubism.editor-model.part-source.handler",
                "cubism.editor-model.part-handler.class",
                "cubism.editor-model.part-handler.create-undo-for-all-edit",
                "cubism.editor-model.complete-pack.update-part-palette"));
        return Set.copyOf(values);
    }

    /**
     * Selector aliases statically verified on the exact 5.2.03 artifact that the authored
     * contract unions do not name. Folded in by record propagation; each entry holds a
     * VERIFIED_STATIC selector in the 5.2.03 record.
     */
    private static final Set<String> CUBISM_52_PROPAGATED_ALIASES = Set.of(
            "cubism.editor-command.canvas.edit-mode",
            "cubism.editor-command.canvas.is-editing",
            "cubism.editor-model.app-controller.command-delete-deformer-and-set-param",
            "cubism.editor-model.blend.class",
            "cubism.editor-model.blend.psd-value",
            "cubism.editor-model.keyform-grid.keyforms-on-grid",
            "cubism.editor-model.keyform-on-grid.form-guid",
            "cubism.editor-model.layer-entry.blend",
            "cubism.editor-model.layer-entry.opacity",
            "cubism.editor-model.layer-group.layer-identifier",
            "cubism.editor-model.layer-identifier.class",
            "cubism.editor-model.layer-identifier.id",
            "cubism.editor-model.layer.bounds",
            "cubism.editor-model.layer.class",
            "cubism.editor-model.layer.layer-identifier",
            "cubism.editor-model.layered-image.from-psd",
            "cubism.editor-model.layered-image.save-psd",
            "cubism.editor-model.part-form.class",
            "cubism.editor-model.part.current-keyform",
            "cubism.editor-model.psd-blend.class",
            "cubism.editor-model.psd-blend.key",
            "cubism.editor-model.psd-document-companion.class",
            "cubism.editor-model.psd-document.class",
            "cubism.editor-model.psd-document.companion",
            "cubism.editor-model.psd-document.parse-file",
            "cubism.editor-model.psd-import-process.class",
            "cubism.editor-model.psd-import-process.instance",
            "cubism.editor-model.psd-import-process.replace",
            "cubism.editor-model.psd-progress.class",
            "cubism.editor-model.psd-progress.default",
            "cubism.editor-model.rect.class",
            "cubism.editor-model.rect.height",
            "cubism.editor-model.rect.width",
            "cubism.editor-model.rect.x",
            "cubism.editor-model.rect.y",
            "cubism.editor-model.undo.local-simple-factory-create",
            "cubism.editor-model.undo.local-simple-factory-instance",
            "cubism.texture-atlas.scale-lock.edit-layer-image",
            "cubism.texture-atlas.page-edit.command.add-listener",
            "cubism.texture-atlas.page-edit.command.add.create",
            "cubism.texture-atlas.page-edit.command.add.redo",
            "cubism.texture-atlas.page-edit.command.delete.create",
            "cubism.texture-atlas.page-edit.command.delete.redo",
            "cubism.texture-atlas.page-edit.command.resize.create",
            "cubism.texture-atlas.page-edit.command.resize.redo",
            "cubism.texture-atlas.page-edit.command.set-can-redo",
            "cubism.texture-atlas.page-edit.container.child-count",
            "cubism.texture-atlas.page-edit.container.set-dirty",
            "cubism.texture-atlas.page-edit.data-model.pages",
            "cubism.texture-atlas.page-edit.data-model.undo-manager",
            "cubism.texture-atlas.page-edit.page-state.create",
            "cubism.texture-atlas.page-edit.page-state.height",
            "cubism.texture-atlas.page-edit.page-state.resize",
            "cubism.texture-atlas.page-edit.page-state.width",
            "cubism.texture-atlas.page-edit.undo-manager.add-edit",
            "cubism.texture-atlas.page-edit.view.rebuild-tabs",
            "cubism.texture-atlas.statistics.data-model.current-page",
            "cubism.texture-atlas.statistics.page-state.atlas",
            "cubism.texture-atlas.statistics.view-data-model",
            "cubism.texture-atlas.statistics.view-init");

    /**
     * Returns the selector aliases the reviewed 5.2.03 Editor-model record authorises.
     *
     * <p>Like {@link #cubism52Capabilities()}, this substitutes rather than merely subtracts, and
     * is the single definition of the 5.2.03 alias scope.</p>
     *
     * @return an immutable alias set for exact Cubism 5.2.03
     */
    public static Set<String> cubism52Aliases() {
        final java.util.HashSet<String> values = new java.util.HashSet<>(REQUIRED_ALIASES);
        values.removeAll(EditorModelInstanceReadSelectorContract.ONION_SKIN_ALIASES);
        values.addAll(dev.turboism.mapping.selector.MeshToolSessionSelectorContract.REQUIRED_ALIASES);
        values.removeAll(PART_OPACITY_ADDITIVE_ALIASES);
        values.removeAll(EditorObjectReadSelectorContract.OFFSCREEN_STATISTICS_ALIASES);
        values.addAll(EditorPartOpacityReadSelectorContract.REQUIRED_ALIASES);
        values.removeAll(PART_INSPECTOR_5302_ONLY_ALIASES);
        values.removeAll(EditorAnimationSceneOperationSelectorContract.DURATION_LOCK_EXTENSION_ALIASES);
        values.addAll(EditorPartInspectorIdWriteSelectorContract.REQUIRED_ALIASES);
        values.addAll(PART_NAME_ADDITIVE_ALIASES);
        values.addAll(Set.of(
                "cubism.editor-model.model-source.update-instances",
                "cubism.editor-model.part-source.handler",
                "cubism.editor-model.part-handler.class",
                "cubism.editor-model.part-handler.create-undo-for-all-edit",
                "cubism.editor-model.complete-pack.update-part-palette"));
        values.addAll(TEXTURE_ATLAS_ALIASES_52);
        values.addAll(EditorTextureSelectorContract.WRITE_REQUIRED_ALIASES);
        values.removeAll(EditorTextureSelectorContract.REMOVE_RAW_IMAGE_ALIASES);
        values.addAll(EditorTextureSelectorContract.REMOVE_RAW_IMAGE_5203_ALIASES);
        values.removeAll(EditorInspectorDrawableWriteSelectorContract.ALPHA_COMPOSITION_ALIASES);
        values.addAll(EditorInspectorDrawableWriteNoAlphaCompositionSelectorContract.REQUIRED_ALIASES);
        values.removeAll(GET_OBJECT_5302_ONLY_ALIASES);
        values.removeAll(CUBISM_5303_ONLY_ALIASES);
        values.addAll(dev.turboism.mapping.selector.MeshToolSessionSelectorContract.REQUIRED_ALIASES);
        // The 5.2.03 record carries every PSD export/replace selector except the
        // transparency-shape member its ACLayerEntry does not have.
        values.addAll(EditorRawImagePsdSelectorContract.REQUIRED_ALIASES);
        values.removeAll(EditorRawImagePsdSelectorContract.TRANSPARENCY_SHAPES_ALIASES);
        values.addAll(EditorRawImagePsdReplaceSelectorContract.REQUIRED_ALIASES);
        values.addAll(CUBISM_52_PROPAGATED_ALIASES);
        values.addAll(CUBISM_52_EXPANDED_AUTHORING_ALIASES);
        values.addAll(EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES);
        values.add("cubism.editor-history.semantic.basic-data.locked-in-hierarchy");
        values.add("cubism.editor-history.semantic.scene-basic-data.loop-motion-edit-assist");
        values.add("cubism.texture-atlas.texture-manager.reinit-input");
        return Set.copyOf(values);
    }

    /**
     * Selector aliases admitted for exact 5.2.03 by the extended classfile review:
     * every member was verified directly against the reviewed 5.2.03 artifact
     * (owner, member name, descriptor, and access flags). The shared 5.3-family
     * contract sets supply the subset that resolves identically on 5.2.03; this
     * set carries the remainder, including the 5.2.03-specific descriptor for
     * {@code editable-mesh.gl-indices-default} and the official-export surface
     * verified on exact 5.2.03 (excluding 5.3.00+ only members).
     */
    private static final Set<String> CUBISM_52_EXPANDED_AUTHORING_ALIASES = union(
            union(
                    EditorObjectHierarchyEditSelectorContract.EDITABLE_MESH_5302_ALIASES,
                    EditorObjectHierarchyEditSelectorContract.ART_MESH_SELECT_5302_ALIASES),
            union(
                    union(
                            EditorArtMeshEvaluationReadSelectorContract.NEW_ALIASES,
                            EditorArtMeshMorphSelectorContract.NEW_ALIASES),
                    union(
                            union(
                                    EditorTextureSelectorContract.REGISTER_BIND_REQUIRED_ALIASES,
                                    EditorTextureSelectorContract.DECODE_ORACLE_ALIASES),
                            union(
                                    union(
                                            union(
                                                    EditorTextureSelectorContract.TEXTURE_INPUT_OBSERVE_ALIASES,
                                                    EditorTextureSelectorContract.REBIND_REQUIRED_ALIASES),
                                            EditorSourceTriangulationSelectorContract.NEW_ALIASES),
                                    union(
                                            union(
                                                    EditorRenderPixelsSelectorContract.NEW_ALIASES,
                                                    union(
                                                            dev.turboism.mapping.verification.selector
                                                                    .EditorParameterInterpolationSelectorContract
                                                                    .REQUIRED_ALIASES,
                                                            dev.turboism.mapping.verification.selector
                                                                    .EditorParameterInterpolationSelectorContract
                                                                    .MORPH_CACHE_ALIASES)),
                                            Set.of(
                                                    "cubism.editor-model.model-source.all-parameters",
                                                    "cubism.editor-model.modeling-document.last-active-view",
                                                    "cubism.editor-model.modeling-view.model",
                                                    "cubism.editor-model.morph-target-set.remove",
                                                    "cubism.editor-model.morph-target.set-parameter",
                                                    "cubism.editor-model.morph-target.set-parameter-and-key-value",
                                                    "cubism.editor-model.motion-sync-set.verified-sources-for-sdk",
                                                    "cubism.editor-model.official-export.display-info-create",
                                                    "cubism.editor-model.official-export.display-info-format",
                                                    "cubism.editor-model.official-export.export",
                                                    "cubism.editor-model.official-export.export-type-nizima",
                                                    "cubism.editor-model.official-export.export-type-sdk",
                                                    "cubism.editor-model.official-export.exported-model",
                                                    "cubism.editor-model.official-export.exporter-create",
                                                    "cubism.editor-model.official-export.exporter-settings",
                                                    "cubism.editor-model.official-export.format-300",
                                                    "cubism.editor-model.official-export.format-330",
                                                    "cubism.editor-model.official-export.format-400",
                                                    "cubism.editor-model.official-export.format-420",
                                                    "cubism.editor-model.official-export.format-500",
                                                    "cubism.editor-model.official-export.moc-bytes",
                                                    "cubism.editor-model.official-export.model-json-create",
                                                    "cubism.editor-model.official-export.model-json-format",
                                                    "cubism.editor-model.official-export.model-json-format-v3",
                                                    "cubism.editor-model.official-export.model-json-set-display-info",
                                                    "cubism.editor-model.official-export.model-json-set-effect-groups",
                                                    "cubism.editor-model.official-export.model-json-set-format",
                                                    "cubism.editor-model.official-export.model-json-set-moc",
                                                    "cubism.editor-model.official-export.model-json-set-motion-sync",
                                                    "cubism.editor-model.official-export.model-json-set-physics",
                                                    "cubism.editor-model.official-export.model-json-set-user-data",
                                                    "cubism.editor-model.official-export.model-json-textures",
                                                    "cubism.editor-model.official-export.model-viewer-setting",
                                                    "cubism.editor-model.official-export.motion-sync-json-format",
                                                    "cubism.editor-model.official-export.motion-sync-json-instance",
                                                    "cubism.editor-model.official-export.physics-json-create",
                                                    "cubism.editor-model.official-export.physics-json-format",
                                                    "cubism.editor-model.official-export.physics-settings-set",
                                                    "cubism.editor-model.official-export.physics-verified-set",
                                                    "cubism.editor-model.official-export.user-data-json-create",
                                                    "cubism.editor-model.official-export.user-data-json-format",
                                                    "cubism.editor-model.official-export.set-extend-edge",
                                                    "cubism.editor-model.official-export.set-format",
                                                    "cubism.editor-model.official-export.set-invisible-mesh",
                                                    "cubism.editor-model.official-export.set-invisible-part",
                                                    "cubism.editor-model.official-export.set-origin-x",
                                                    "cubism.editor-model.official-export.set-origin-y",
                                                    "cubism.editor-model.official-export.set-pixels-per-unit",
                                                    "cubism.editor-model.official-export.set-sketch-part",
                                                    "cubism.editor-model.official-export.settings-create",
                                                    "cubism.editor-model.official-export.texture-images",
                                                    "cubism.editor-model.official-export.track-cursor-guid",
                                                    "cubism.editor-model.official-export.track-cursor-settings",
                                                    "cubism.editor-model.official-export.track-cursor-value",
                                                    "cubism.editor-model.official-export.track-cursor-weight",
                                                    "cubism.editor-model.parameter-controllable-source.internal-set-parent",
                                                    "cubism.editor-model.parameter-group.guid",
                                                    "cubism.editor-model.part-form.class",
                                                    "cubism.editor-model.part-form.set-draw-order",
                                                    "cubism.editor-model.part-source.remove-child",
                                                    "cubism.editor-model.part.current-keyform",
                                                    "cubism.editor-model.part.id",
                                                    "cubism.editor-model.update-manager.selection-guid-list",
                                                    "cubism.editor-model.writable-image.create-reduced"))))));

    private EditorModelVerificationManifest() {}
}
