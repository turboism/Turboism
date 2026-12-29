package dev.turboism.sdk.ui;

/**
 * Reports whether the host's native canvas overlay rendering and pointer-dispatch bridges are
 * verified and ready.
 *
 * @param renderReady {@code true} when native scene-graph overlay rendering is admitted and ready
 * @param pointerDispatchReady {@code true} when native canvas pointer and cancel dispatch is admitted and ready
 */
public record CanvasOverlayCapabilityStatus(boolean renderReady, boolean pointerDispatchReady) {

    /** Sentinel status when the host provides no verified canvas overlay bridge. */
    public static final CanvasOverlayCapabilityStatus UNAVAILABLE = new CanvasOverlayCapabilityStatus(false, false);

    /**
     * Returns whether both overlay rendering and pointer dispatch are ready.
     *
     * @return {@code true} when both {@code renderReady} and {@code pointerDispatchReady} are true
     */
    public boolean isReady() {
        return renderReady && pointerDispatchReady;
    }
}
