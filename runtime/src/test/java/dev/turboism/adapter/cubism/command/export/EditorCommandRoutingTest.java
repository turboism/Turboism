package dev.turboism.adapter.cubism.command.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.event.CubismOperation;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link EditorCommandRouting#semanticOperationOf(EditorParameterizedCommand)} routes all
 * verified parameterized write commands with dedicated {@link CubismOperation} constants while
 * keeping dialog, read-only, composite, and unverified non-export commands on
 * {@link CubismOperation#EXECUTE_EDITOR_COMMAND}.
 */
final class EditorCommandRoutingTest {

    @Test
    void verifiedParameterizedCommandsMapToExpectedDedicatedSemanticOperations() {
        final Map<EditorParameterizedCommand, CubismOperation> expectedDedicated =
                new EnumMap<>(EditorParameterizedCommand.class);
        expectedDedicated.put(EditorParameterizedCommand.EXPORT_MODEL_AS_PNG, CubismOperation.EXPORT_PROJECT);
        expectedDedicated.put(EditorParameterizedCommand.EXPORT_MODEL_AS_PSD, CubismOperation.EXPORT_PROJECT);
        expectedDedicated.put(EditorParameterizedCommand.CREATE_YURE, CubismOperation.UPDATE_AUTO_YURE_BINDING);
        expectedDedicated.put(EditorParameterizedCommand.BLEND_SHAPE, CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        expectedDedicated.put(
                EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);
        expectedDedicated.put(EditorParameterizedCommand.TEXTURE_ATLAS, CubismOperation.UPDATE_MODEL_TEXTURES);
        expectedDedicated.put(
                EditorParameterizedCommand.OPEN_PARAMETER_SETTING, CubismOperation.UPDATE_PARAMETER_DEFINITION);
        expectedDedicated.put(
                EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING, CubismOperation.MANAGE_PARAMETER_GROUPS);
        expectedDedicated.put(
                EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER, CubismOperation.MANAGE_PARAMETERS);
        expectedDedicated.put(EditorParameterizedCommand.AUTO_CREATE_DEFORMERS, CubismOperation.MANAGE_DEFORMERS);
        expectedDedicated.put(
                EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE, CubismOperation.AUTO_GENERATE_DRAWABLE_MESH);
        expectedDedicated.put(
                EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH);
        expectedDedicated.put(
                EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER, CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER);
        expectedDedicated.put(
                EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER,
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH);
        expectedDedicated.put(
                EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION, CubismOperation.SET_PARAMETER_INTERPOLATION);
        expectedDedicated.put(
                EditorParameterizedCommand.INVERSION_OF_MOVEMENT, CubismOperation.INVERT_PARAMETER_BINDINGS);
        expectedDedicated.put(
                EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS, CubismOperation.INVERT_PARAMETER_BINDINGS);
        expectedDedicated.put(
                EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS);
        expectedDedicated.put(
                EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS, CubismOperation.MANAGE_ANIMATION_SCENES);
        expectedDedicated.put(EditorParameterizedCommand.NEW_ANIMATION, CubismOperation.MANAGE_ANIMATION_SCENES);
        expectedDedicated.put(EditorParameterizedCommand.FADE_SETTING, CubismOperation.UPDATE_ANIMATION_SCENE);
        expectedDedicated.put(EditorParameterizedCommand.REFLECT_FADE, CubismOperation.UPDATE_ANIMATION_SCENE);
        expectedDedicated.put(EditorParameterizedCommand.LIPSYNC, CubismOperation.UPDATE_ANIMATION_TRACK);
        expectedDedicated.put(EditorParameterizedCommand.MODEL_SETTING, CubismOperation.UPDATE_MODEL_SETTINGS);
        expectedDedicated.put(EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT, CubismOperation.UPDATE_MODEL_SETTINGS);

        final Set<EditorParameterizedCommand> expectedFallback = EnumSet.of(
                EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
                EditorParameterizedCommand.CONVERT_ID_MODEL,
                EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                EditorParameterizedCommand.EDIT_MULTIKEY,
                EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                EditorParameterizedCommand.GRID_SETTING,
                EditorParameterizedCommand.MODELING_REFLECTION,
                EditorParameterizedCommand.MODELING_STATISTICS,
                EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
                EditorParameterizedCommand.SHOW_VIEWER,
                EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
                EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG);

        final Set<EditorParameterizedCommand> verifiedCommands = EnumSet.noneOf(EditorParameterizedCommand.class);
        for (final EditorParameterizedCommand command : EditorParameterizedCommand.values()) {
            if (command.availability() == EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED) {
                verifiedCommands.add(command);
            }
        }

        final Set<EditorParameterizedCommand> accounted = EnumSet.copyOf(expectedDedicated.keySet());
        accounted.addAll(expectedFallback);
        assertEquals(
                verifiedCommands,
                accounted,
                "Every TYPED_CONTRACT_VERIFIED command must be explicitly classified in EditorCommandRoutingTest");

        for (final Map.Entry<EditorParameterizedCommand, CubismOperation> entry : expectedDedicated.entrySet()) {
            assertEquals(
                    entry.getValue(),
                    EditorCommandRouting.semanticOperationOf(entry.getKey()),
                    () -> "Unexpected semantic operation for " + entry.getKey());
        }
        for (final EditorParameterizedCommand command : expectedFallback) {
            assertEquals(
                    CubismOperation.EXECUTE_EDITOR_COMMAND,
                    EditorCommandRouting.semanticOperationOf(command),
                    () -> "Expected fallback EXECUTE_EDITOR_COMMAND for " + command);
        }
    }

    @Test
    void unverifiedExportAndDialogCommandsPreserveRoutingContract() {
        assertEquals(
                CubismOperation.EXPORT_PROJECT,
                EditorCommandRouting.semanticOperationOf(EditorParameterizedCommand.EXPORT_SCENE_AS_PNG));
        assertEquals(
                CubismOperation.EXPORT_PROJECT,
                EditorCommandRouting.semanticOperationOf(EditorParameterizedCommand.EXPORT_SCENE_AS_ANIMATED_GIF));
        assertEquals(
                CubismOperation.EXPORT_PROJECT,
                EditorCommandRouting.semanticOperationOf(EditorParameterizedCommand.EXPORT_SCENE_AS_VIDEO));

        for (final EditorParameterizedCommand command : Set.of(
                EditorParameterizedCommand.FIND_OBJECT_DIALOG,
                EditorParameterizedCommand.SHOW_CONFIG_DIALOG,
                EditorParameterizedCommand.WORKSPACE_SETTING,
                EditorParameterizedCommand.KEYBOARD_SHORTCUT_SETTING)) {
            assertTrue(
                    command.availability() == EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED,
                    () -> "Expected unverified command: " + command);
            assertEquals(
                    CubismOperation.EXECUTE_EDITOR_COMMAND,
                    EditorCommandRouting.semanticOperationOf(command),
                    () -> "Expected default EXECUTE_EDITOR_COMMAND for " + command);
        }
    }
}
