package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class EditorCommandCatalogTest {
    @Test
    void exposesTheCompleteDirectSafeCatalogWithoutExcludedCommands() {
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.SAVE));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.UNDO));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.NEXT_FRAME));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.SHOW_FULL_WORKSPACE));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.SHOW_PARAMETER_PALETTE));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.OPEN_MANUAL_PAGE));
        assertTrue(Set.of(EditorCommand.values()).contains(EditorCommand.OPEN_LOG_FILE));
        assertTrue(EditorCommand.SHOW_FULL_SCENE.supports("5.3.02"));
        assertFalse(EditorCommand.SHOW_FULL_SCENE.supports("5.2.03"));
        assertFalse(java.util.Arrays.stream(EditorCommand.values())
                .anyMatch(command -> command.name().equals("EXIT")));
        assertFalse(java.util.Arrays.stream(EditorCommand.values())
                .anyMatch(command -> command.name().equals("CLOSE_ALL")));
        assertFalse(java.util.Arrays.stream(EditorCommand.values())
                .anyMatch(command -> command.name().contains("LICENSE")));
        // The released dead constants map to no reviewed jar id, so they can never be issued.
        assertFalse(java.util.Arrays.stream(EditorCommand.values())
                .anyMatch(command -> command.name().startsWith("MOVE_END")));
    }

    @Test
    void recordsExactVersionOnlyCommandsWithoutNativeIds() {
        assertTrue(EditorCommand.EXPAND_WARPDEFORMER.supports("5.3.02"));
        assertFalse(EditorCommand.EXPAND_WARPDEFORMER.supports("5.2.03"));
        assertEquals("next.frame", EditorCommand.NEXT_FRAME.id());
        assertFalse(EditorCommand.NEXT_FRAME.id().startsWith("CMD_"));
    }

    @Test
    void unavailableServiceFailsClosed() {
        EditorCommandService service = EditorCommandService.unavailable();
        assertTrue(service.available().isEmpty());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                service.execute(EditorCommand.NEXT_FRAME).status());
    }

    @Test
    void admitsAndRejectsCubism52And53CommandsAtExactVersionBoundaries() {
        // 5.0.00 command semantics remain backward compatible.
        assertTrue(EditorCommand.SET_DEFAULT_PARAMETERS.supports("5.0.00"));
        assertTrue(EditorCommand.SET_DEFAULT_PARAMETERS.supports("5.3.05"));

        // 5.2.03 commands
        assertFalse(EditorCommand.DRAW_ORDER_RULER_EDITABLE.supports("5.2.02"));
        assertTrue(EditorCommand.DRAW_ORDER_RULER_EDITABLE.supports("5.2.03"));
        assertFalse(EditorCommand.DEFORMER_PALETTE_RESTRICT_DRAG_AND_DROP.supports("5.2.02"));
        assertTrue(EditorCommand.DEFORMER_PALETTE_RESTRICT_DRAG_AND_DROP.supports("5.2.03"));

        // 5.3.00 commands
        assertFalse(EditorCommand.BRUSH_COMMON_SHAPE_NEXT.supports("5.2.03"));
        assertTrue(EditorCommand.BRUSH_COMMON_SHAPE_NEXT.supports("5.3.00"));
        assertFalse(EditorCommand.CREATE_ALIAS.supports("5.2.03"));
        assertTrue(EditorCommand.CREATE_ALIAS.supports("5.3.00"));
        assertFalse(EditorCommand.TOOL_MODE_DEFORM_BRUSH_EXPANSION_BRUSH.supports("5.2.03"));
        assertTrue(EditorCommand.TOOL_MODE_DEFORM_BRUSH_EXPANSION_BRUSH.supports("5.3.00"));

        // 5.3.03 commands (no-arg + parameterized)
        assertFalse(EditorCommand.SET_CURRENT_PARAMETER_AS_DEFAULT.supports("5.3.02"));
        assertTrue(EditorCommand.SET_CURRENT_PARAMETER_AS_DEFAULT.supports("5.3.03"));
        assertFalse(EditorCommand.PASTE_AS_COPIED_SHAPE.supports("5.3.02"));
        assertTrue(EditorCommand.PASTE_AS_COPIED_SHAPE.supports("5.3.03"));
        assertFalse(EditorCommand.PLAY_OR_STOP_RANDOM_POSE.supports("5.3.02"));
        assertTrue(EditorCommand.PLAY_OR_STOP_RANDOM_POSE.supports("5.3.03"));
        assertFalse(EditorCommand.REVERSE_TIMELINE_ENABLE_SCROLL_TO_PARAM_CTRL.supports("5.3.02"));
        assertTrue(EditorCommand.REVERSE_TIMELINE_ENABLE_SCROLL_TO_PARAM_CTRL.supports("5.3.03"));
        assertFalse(EditorCommand.TOOL_MODE_PARAM_CTRL_TARGET_EDIT.supports("5.3.02"));
        assertTrue(EditorCommand.TOOL_MODE_PARAM_CTRL_TARGET_EDIT.supports("5.3.03"));
        assertFalse(EditorParameterizedCommand.OPEN_RANDOM_POSE_SETTING.supports("5.3.02"));
        assertTrue(EditorParameterizedCommand.OPEN_RANDOM_POSE_SETTING.supports("5.3.03"));
        assertEquals(
                EditorParameterizedCommand.Availability.EVIDENCE_REQUIRED,
                EditorParameterizedCommand.OPEN_RANDOM_POSE_SETTING.availability());

        // 5.3.04 palette move target commands
        assertFalse(EditorCommand.PALETTE_SET_MOVE_TARGET.supports("5.3.03"));
        assertTrue(EditorCommand.PALETTE_SET_MOVE_TARGET.supports("5.3.04"));
        assertFalse(EditorCommand.PALETTE_MOVE_HERE.supports("5.3.03"));
        assertTrue(EditorCommand.PALETTE_MOVE_HERE.supports("5.3.04"));
    }

    @Test
    void exposesAllEightModelingTempSnapshotCommandsAcrossAllReviewedVersions() {
        for (EditorCommand command : new EditorCommand[] {
            EditorCommand.SAVE_TEMP_SNAP_SHOT_0,
            EditorCommand.SAVE_TEMP_SNAP_SHOT_1,
            EditorCommand.SAVE_TEMP_SNAP_SHOT_2,
            EditorCommand.SAVE_TEMP_SNAP_SHOT_3,
            EditorCommand.SHOW_TEMP_SNAP_SHOT_0,
            EditorCommand.SHOW_TEMP_SNAP_SHOT_1,
            EditorCommand.SHOW_TEMP_SNAP_SHOT_2,
            EditorCommand.SHOW_TEMP_SNAP_SHOT_3
        }) {
            assertTrue(command.supports("5.0.00"), command.name() + " should support 5.0.00");
            assertTrue(command.supports("5.0.06"), command.name() + " should support 5.0.06");
            assertTrue(command.supports("5.1.00"), command.name() + " should support 5.1.00");
            assertTrue(command.supports("5.2.03"), command.name() + " should support 5.2.03");
            assertTrue(command.supports("5.3.05"), command.name() + " should support 5.3.05");
        }
    }
}
