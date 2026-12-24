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
        assertFalse(EditorParameterizedCommand.FADE_SETTING.supports("5.2.03"));
        Set<EditorParameterizedCommand> verified = Set.of(
                EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS,
                EditorParameterizedCommand.EXPORT_MODEL_AS_PNG,
                EditorParameterizedCommand.EXPORT_MODEL_AS_PSD,
                EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                EditorParameterizedCommand.GRID_SETTING,
                EditorParameterizedCommand.MODELING_REFLECTION,
                EditorParameterizedCommand.MODEL_SETTING,
                EditorParameterizedCommand.NEW_ANIMATION,
                EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT);
        assertTrue(java.util.Arrays.stream(EditorParameterizedCommand.values())
                .filter(command -> !verified.contains(command))
                .allMatch(command ->
                        command.availability() == EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED));
        assertTrue(verified.stream()
                .allMatch(command ->
                        command.availability() == EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED));
    }
}
