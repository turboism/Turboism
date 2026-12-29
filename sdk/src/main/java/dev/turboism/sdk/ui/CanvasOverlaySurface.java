package dev.turboism.sdk.ui;

import dev.turboism.sdk.plugin.Registration;

/**
 * Live handle to a plugin's registered canvas overlay, allowing event-driven scene publication and
 * pointer/cancel listener registration without exposing any UI toolkit or host native types.
 *
 * <p>Closing this surface unregisters the overlay, detaches its scene, and removes its pointer
 * listener.</p>
 */
public interface CanvasOverlaySurface extends Registration {

    /**
     * Returns the overlay contribution metadata backing this surface.
     *
     * @return overlay contribution descriptor
     */
    OverlayContribution contribution();

    /**
     * Publishes an immutable declarative geometry scene to render on the modeling canvas.
     *
     * @param scene scene to display; must not be {@code null}
     */
    void setScene(CanvasOverlayScene scene);

    /**
     * Clears any currently published scene geometry.
     */
    default void clearScene() {
        setScene(CanvasOverlayScene.EMPTY);
    }

    /**
     * Attaches or replaces the pointer and drag-cancellation listener for this overlay. Closing the
     * returned {@link Registration} detaches only this listener while keeping the overlay open.
     *
     * @param listener pointer listener, or {@code null} to detach any existing listener
     * @return registration whose {@code close()} detaches this listener
     */
    Registration setPointerListener(CanvasOverlayPointerListener listener);

    /**
     * Returns whether the host's native overlay rendering channel is ready.
     *
     * @return {@code true} when rendering is ready
     */
    boolean isRenderReady();

    /**
     * Returns whether the host's native canvas pointer-dispatch channel is ready.
     *
     * @return {@code true} when pointer dispatch is ready
     */
    boolean isPointerDispatchReady();
}
