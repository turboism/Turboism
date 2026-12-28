package dev.turboism.ui.appearance.control;

import java.util.Objects;
import javax.swing.JComponent;

/**
 * Exact native row, shared drag surface and numeric editor for one parameter axis.
 *
 * @param row the row
 * @param drag the drag
 * @param value the value
 */
public record ParameterEditorControls(JComponent row, JComponent drag, JComponent value) {
    /**
     * Creates a new {@code ParameterEditorControls} instance.
     *
     * @param row the row
     * @param drag the drag
     * @param value the value
     */
    public ParameterEditorControls {
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(drag, "drag");
        Objects.requireNonNull(value, "value");
        if (!javax.swing.SwingUtilities.isDescendingFrom(drag, row)
                || !javax.swing.SwingUtilities.isDescendingFrom(value, row)) {
            throw new IllegalArgumentException("Editors must belong to the exact native row");
        }
    }
}
