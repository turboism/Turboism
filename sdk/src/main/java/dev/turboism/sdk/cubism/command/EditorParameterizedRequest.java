package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/** Marker for reviewed command-specific request records; no generic options are permitted. */
@CubismEditor
public sealed interface EditorParameterizedRequest
        permits EditorResizeModelRequest,
                EditorGridSettingsRequest,
                EditorCanvasSettingsRequest,
                EditorModelingStatisticsRequest,
                EditorExternalAppSettingsRequest,
                EditorCreateSceneFromSoundsRequest,
                EditorModelingReflectionRequest,
                EditorNewAnimationRequest,
                EditorExportModelAsPngRequest,
                EditorExportModelAsPsdRequest,
                EditorResizeArtMeshWithScaleRequest,
                EditorGenerateMeshInModelingModeRequest,
                EditorGenerateMeshInMeshEditorModeRequest,
                EditorAutoBlend4CornerRequest,
                EditorEditExtensionInterpolationRequest,
                EditorInversionOfMovementRequest,
                EditorEditReverseAllKeysRequest,
                EditorEditMultiKeyRequest,
                EditorEditMultiKeyForArtPathRequest,
                EditorAutoCreateDeformersRequest,
                EditorChangeMeshDrawOrderRequest,
                EditorChangeAllMeshDrawOrderRequest,
                EditorFadeSettingRequest,
                EditorReflectFadeRequest,
                EditorLipSyncRequest,
                EditorAddParameterForRotationDeformerRequest,
                EditorCreateYureRequest,
                EditorBlendShapeRequest,
                EditorTextureAtlasRequest,
                EditorDisplayMultiPasteShapeDialogRequest,
                EditorPasteBlendSettingRequest,
                EditorParameterBookmarkSettingRequest,
                EditorParameterGroupSettingRequest,
                EditorParameterSettingRequest,
                EditorParameterDetailedSettingRequest,
                EditorMorphTargetConstraintEditRequest,
                EditorShowViewerRequest,
                EditorValidateDeformerDialogRequest,
                EditorValidateParameterMappingDialogRequest,
                EditorConvertIdModelRequest,
                EditorParamControllerDisplaySettingsRequest {

    /**
     * Returns the parameterized command this request targets.
     *
     * @return the command
     */
    EditorParameterizedCommand command();

    /**
     * Returns the host command identifier of {@link #command()}.
     *
     * @return the command ID
     */
    default String commandId() {
        return command().id();
    }
}
