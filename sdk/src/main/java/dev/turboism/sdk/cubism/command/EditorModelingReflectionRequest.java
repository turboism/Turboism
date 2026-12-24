package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Reflects the currently selected modeling objects along a verified axis without opening a dialog.
 *
 * @param axis reflection axis to apply
 */
@CubismEditor
public record EditorModelingReflectionRequest(Axis axis) implements EditorParameterizedRequest {

    /** Supported non-dialog reflection axes observed in Cubism Editor. */
    @CubismEditor
    public enum Axis {
        /** Reflect selected objects horizontally across the vertical center axis. */
        HORIZONTAL,
        /** Reflect selected objects vertically across the horizontal center axis. */
        VERTICAL,
        /** Reflect selected objects along both horizontal and vertical axes. */
        BOTH
    }

    /**
     * Validates that the reflection axis is non-null.
     *
     * @param axis reflection axis to apply
     */
    public EditorModelingReflectionRequest {
        axis = Objects.requireNonNull(axis, "axis");
    }

    /**
     * @return the parameterized command this request drives: modeling reflection
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.MODELING_REFLECTION;
    }
}
