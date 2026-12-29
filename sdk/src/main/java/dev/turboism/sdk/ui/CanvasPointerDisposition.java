package dev.turboism.sdk.ui;

/**
 * Disposition returned by a {@link CanvasOverlayPointerListener} when handling a canvas pointer
 * event.
 */
public enum CanvasPointerDisposition {
    /** The overlay consumed the event and owns any resulting drag session. */
    CONSUMED,
    /** The overlay did not hit-match the event; continue routing to lower-priority overlays or host tools. */
    IGNORED,
    /** The overlay explicitly yielded the event to lower-priority overlays (for example when suppressed). */
    YIELDED
}
