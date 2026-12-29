package dev.turboism.ui.overlay;

import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.OverlayContribution;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Live runtime state backing a registered {@link dev.turboism.sdk.ui.CanvasOverlaySurface}
 * or legacy {@link OverlayContribution}.
 */
public final class CanvasOverlayEntry {

    private final OverlayContribution contribution;
    private final AtomicReference<CanvasOverlayScene> scene = new AtomicReference<>(CanvasOverlayScene.EMPTY);
    private final AtomicLong sceneRevision = new AtomicLong();
    private final AtomicReference<CanvasOverlayPointerListener> pointerListener = new AtomicReference<>();
    private final AtomicReference<Runnable> repaintCallback = new AtomicReference<>();
    private final AtomicReference<Runnable> cancelActiveDragCallback = new AtomicReference<>();
    private final AtomicReference<Runnable> sceneChangedCallback = new AtomicReference<>();
    private final AtomicReference<Runnable> pointerListenerChangedCallback = new AtomicReference<>();

    /**
     * Creates a new live overlay entry for {@code contribution}.
     *
     * @param contribution overlay contribution metadata
     */
    public CanvasOverlayEntry(final OverlayContribution contribution) {
        this.contribution = Objects.requireNonNull(contribution, "contribution");
    }

    /**
     * Returns the underlying SDK contribution metadata.
     *
     * @return overlay contribution metadata
     */
    public OverlayContribution contribution() {
        return contribution;
    }

    /**
     * Returns the overlay identifier.
     *
     * @return overlay identifier
     */
    public String id() {
        return contribution.id();
    }

    /**
     * Returns the overlay priority.
     *
     * @return overlay priority
     */
    public int priority() {
        return contribution.priority();
    }

    /**
     * Returns the latest declarative scene pushed by the plugin.
     *
     * @return latest overlay scene, never {@code null}
     */
    public CanvasOverlayScene scene() {
        final CanvasOverlayScene current = scene.get();
        return current != null ? current : CanvasOverlayScene.EMPTY;
    }

    /**
     * Returns the monotonic revision incremented on every {@link #updateScene(CanvasOverlayScene)}
     * and {@link #clear()} call.
     *
     * @return monotonic scene revision
     */
    public long sceneRevision() {
        return sceneRevision.get();
    }

    /**
     * Updates the scene and triggers an event-driven canvas repaint when attached.
     *
     * @param nextScene next declarative overlay scene
     */
    public void updateScene(final CanvasOverlayScene nextScene) {
        scene.set(Objects.requireNonNull(nextScene, "nextScene"));
        sceneRevision.incrementAndGet();
        notifySceneChanged();
        requestRepaint();
    }

    /**
     * Returns the current pointer listener, or {@code null} when none is attached.
     *
     * @return attached pointer listener, or {@code null}
     */
    public CanvasOverlayPointerListener pointerListener() {
        return pointerListener.get();
    }

    /**
     * Updates the pointer listener, cancelling any active drag captured by the previous listener.
     *
     * @param nextListener replacement pointer listener, or {@code null} to detach
     */
    public void setPointerListener(final CanvasOverlayPointerListener nextListener) {
        final CanvasOverlayPointerListener previous = pointerListener.get();
        if (previous == nextListener) {
            return;
        }
        if (previous != null) {
            try {
                cancelActiveDrag();
            } finally {
                if (pointerListener.compareAndSet(previous, nextListener)) {
                    notifyPointerListenerChanged();
                }
            }
            return;
        }
        pointerListener.set(nextListener);
        notifyPointerListenerChanged();
    }

    /** Clears scene and pointer listener on surface close and triggers a repaint. */
    public void clear() {
        cancelActiveDrag();
        pointerListener.set(null);
        scene.set(CanvasOverlayScene.EMPTY);
        sceneRevision.incrementAndGet();
        notifyPointerListenerChanged();
        notifySceneChanged();
        requestRepaint();
    }

    /** Binds host-side repaint and active-drag cancel hooks when admitted by the provider. */
    void bindHostCallbacks(final Runnable repaint, final Runnable cancelActiveDrag) {
        repaintCallback.set(repaint);
        cancelActiveDragCallback.set(cancelActiveDrag);
    }

    /** Unbinds host-side callbacks when detached from the provider. */
    void unbindHostCallbacks() {
        repaintCallback.set(null);
        cancelActiveDragCallback.set(null);
    }

    /** Binds dispatcher scene/listener invalidation hooks when registered with a dispatcher. */
    void bindDispatcherCallbacks(final Runnable onSceneChanged, final Runnable onPointerListenerChanged) {
        sceneChangedCallback.set(onSceneChanged);
        pointerListenerChangedCallback.set(onPointerListenerChanged);
    }

    /** Unbinds dispatcher hooks only if still owned by the detaching dispatcher. */
    void unbindDispatcherCallbacks(
            final Runnable expectedOnSceneChanged, final Runnable expectedOnPointerListenerChanged) {
        sceneChangedCallback.compareAndSet(expectedOnSceneChanged, null);
        pointerListenerChangedCallback.compareAndSet(expectedOnPointerListenerChanged, null);
    }

    /** Requests an event-driven canvas repaint if currently attached to a host. */
    public void requestRepaint() {
        final Runnable callback = repaintCallback.get();
        if (callback != null) {
            callback.run();
        }
    }

    private void notifySceneChanged() {
        final Runnable callback = sceneChangedCallback.get();
        if (callback != null) {
            callback.run();
        }
    }

    private void notifyPointerListenerChanged() {
        final Runnable callback = pointerListenerChangedCallback.get();
        if (callback != null) {
            callback.run();
        }
    }

    private void cancelActiveDrag() {
        final Runnable callback = cancelActiveDragCallback.get();
        if (callback != null) {
            callback.run();
        }
    }
}
