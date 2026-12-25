package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable snapshot of Cubism Editor's native viewport {@code ConflictPolygon} highlight settings.
 *
 * <p><strong>Scope and persistence:</strong> These settings are editor-global (shared across open
 * documents) and are <em>not</em> recorded in the document undo stack. Toggling {@code enabled}
 * persists to Cubism Editor's global {@code UUConfig("conflictPolygon.highlightEnabled")}
 * preference.</p>
 *
 * @param enabled whether conflict-polygon viewport highlighting is enabled globally
 * @param color RGBA highlight color with each channel validated within {@code [0.0, 1.0]}
 */
@CubismEditor(from = "5.3.00")
public record HostConflictPolygonHighlightState(boolean enabled, Color color) {

    /**
     * Creates an immutable viewport conflict-polygon highlight state snapshot.
     *
     * @param enabled whether conflict-polygon viewport highlighting is enabled globally
     * @param color RGBA highlight color with each channel within {@code [0.0, 1.0]}
     */
    public HostConflictPolygonHighlightState {
        Objects.requireNonNull(color, "color");
        requireUnitRange(color.red(), "red");
        requireUnitRange(color.green(), "green");
        requireUnitRange(color.blue(), "blue");
        requireUnitRange(color.alpha(), "alpha");
    }

    private static void requireUnitRange(final float value, final String channel) {
        if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
            throw new IllegalArgumentException("Highlight color " + channel + " must be within [0.0, 1.0]: " + value);
        }
    }
}
