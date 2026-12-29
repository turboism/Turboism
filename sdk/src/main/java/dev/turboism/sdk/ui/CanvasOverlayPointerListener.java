package dev.turboism.sdk.ui;

/**
 * Event-driven pointer and drag-cancellation listener attached to a {@link CanvasOverlaySurface}.
 *
 * <p>All coordinates are expressed in Cubism modeling canvas space. Listeners are dispatched in
 * descending overlay priority order; returning {@link CanvasPointerDisposition#CONSUMED} from
 * {@link #onPointerPress(CanvasPointerEvent)} captures the drag session until release or
 * cancellation.</p>
 */
public interface CanvasOverlayPointerListener {

    /**
     * Handles a pointer press on the modeling canvas.
     *
     * @param event pointer event in Cubism canvas coordinates
     * @return disposition indicating whether the overlay consumed, ignored, or yielded the press
     */
    default CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
        return CanvasPointerDisposition.IGNORED;
    }

    /**
     * Handles a pointer move or drag on the modeling canvas.
     *
     * @param event pointer event in Cubism canvas coordinates
     * @return disposition indicating whether the overlay consumed the move
     */
    default CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
        return CanvasPointerDisposition.IGNORED;
    }

    /**
     * Handles a pointer release on the modeling canvas.
     *
     * @param event pointer event in Cubism canvas coordinates
     * @return disposition indicating whether the overlay consumed the release
     */
    default CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
        return CanvasPointerDisposition.IGNORED;
    }

    /**
     * Handles cancellation of an active overlay drag session (for example Escape or right-click).
     *
     * @return {@code true} if an active drag was cancelled and consumed
     */
    default boolean onDragCancel() {
        return false;
    }
}
