package dev.turboism.sdk.ui;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.Objects;

/**
 * Immutable pointer event in Cubism modeling canvas coordinates.
 *
 * @param canvasPosition pointer position in Cubism canvas coordinates
 * @param button active pointer button
 * @param shiftDown whether Shift was held
 * @param controlDown whether Control (or Command on macOS) was held
 * @param altDown whether Alt/Option was held
 */
public record CanvasPointerEvent(
        Point2 canvasPosition, CanvasPointerButton button, boolean shiftDown, boolean controlDown, boolean altDown) {

    /**
     * Validates non-null components.
     *
     * @param canvasPosition pointer position in canvas coordinates
     * @param button active pointer button
     * @param shiftDown whether Shift was held
     * @param controlDown whether Control was held
     * @param altDown whether Alt was held
     */
    public CanvasPointerEvent {
        canvasPosition = Objects.requireNonNull(canvasPosition, "canvasPosition");
        button = Objects.requireNonNull(button, "button");
    }
}
