package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class EditorParameterizedCommandCatalogTest {
    @Test
    void accountsForEveryRemainingTypedCommandWithoutNativeIdentifiers() {
        assertTrue(
                Set.of(EditorParameterizedCommand.values()).contains(EditorParameterizedCommand.CREATE_WARP_DEFORMER));
        assertTrue(
                Set.of(EditorParameterizedCommand.values()).contains(EditorParameterizedCommand.ADD_TIMELINE_MARKER));
        assertTrue(
                Set.of(EditorParameterizedCommand.values()).contains(EditorParameterizedCommand.EXPORT_SCENE_AS_VIDEO));
        assertFalse(java.util.Arrays.stream(EditorParameterizedCommand.values())
                .anyMatch(command -> command.id().startsWith("CMD_")));
        for (String version : ReviewedVersions.between("5.0.00", "5.2.03")) {
            assertFalse(
                    EditorParameterizedCommand.FADE_SETTING.supports(version), "FADE_SETTING must reject " + version);
            assertFalse(
                    EditorParameterizedCommand.REFLECT_FADE.supports(version), "REFLECT_FADE must reject " + version);
        }
        for (String version : ReviewedVersions.since("5.3.00")) {
            assertTrue(
                    EditorParameterizedCommand.FADE_SETTING.supports(version), "FADE_SETTING must support " + version);
            assertTrue(
                    EditorParameterizedCommand.REFLECT_FADE.supports(version), "REFLECT_FADE must support " + version);
        }
        assertFalse(EditorParameterizedCommand.SHOW_LABEL_COPY_DIALOG.supports("5.2.03"));
        Set<EditorParameterizedCommand> verified = Set.of(
                EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
                EditorParameterizedCommand.AUTO_CREATE_DEFORMERS,
                EditorParameterizedCommand.BLEND_SHAPE,
                EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER,
                EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
                EditorParameterizedCommand.CONVERT_ID_MODEL,
                EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS,
                EditorParameterizedCommand.CREATE_YURE,
                EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION,
                EditorParameterizedCommand.EDIT_MULTIKEY,
                EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS,
                EditorParameterizedCommand.EXPORT_MODEL_AS_PNG,
                EditorParameterizedCommand.EXPORT_MODEL_AS_PSD,
                EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                EditorParameterizedCommand.FADE_SETTING,
                EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
                EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
                EditorParameterizedCommand.GRID_SETTING,
                EditorParameterizedCommand.INVERSION_OF_MOVEMENT,
                EditorParameterizedCommand.LIPSYNC,
                EditorParameterizedCommand.MODELING_REFLECTION,
                EditorParameterizedCommand.MODELING_STATISTICS,
                EditorParameterizedCommand.MODEL_SETTING,
                EditorParameterizedCommand.NEW_ANIMATION,
                EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
                EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                EditorParameterizedCommand.REFLECT_FADE,
                EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
                EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT,
                EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                EditorParameterizedCommand.SHOW_VIEWER,
                EditorParameterizedCommand.TEXTURE_ATLAS,
                EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
                EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG);
        assertTrue(java.util.Arrays.stream(EditorParameterizedCommand.values())
                .filter(command -> !verified.contains(command))
                .allMatch(command ->
                        command.availability() == EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED));
        assertTrue(verified.stream()
                .allMatch(command ->
                        command.availability() == EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED));
    }
}
