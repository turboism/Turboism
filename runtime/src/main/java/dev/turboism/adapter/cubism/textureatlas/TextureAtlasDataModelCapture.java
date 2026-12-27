package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Connection-owned capture of the active native texture-atlas editor data model. */
public final class TextureAtlasDataModelCapture implements AutoCloseable {

    private final String key = "dev.turboism.texture-atlas.data-model." + UUID.randomUUID();
    private final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
    private final CopyOnWriteArrayList<Runnable> invalidationListeners = new CopyOnWriteArrayList<>();
    private volatile boolean closed;
    private volatile boolean captured;

    /** Attaches the session broker used for runtime-owned texture-atlas observations. */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    String key() {
        return key;
    }

    void addInvalidationListener(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        if (closed) {
            listener.run();
            return;
        }
        invalidationListeners.add(listener);
    }

    void removeInvalidationListener(final Runnable listener) {
        invalidationListeners.remove(listener);
    }

    /**
     * Records the host data-model object and announces that atlas contents may have changed.
     *
     * <p>The observation fires only for a recording capture, so a closed connection never reports
     * a change it does not hold. The first capture of a session reports
     * {@link dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation#OPEN_EDITOR} only
     * when it claims that announcement; a bind that already announced the editor opening leaves
     * this capture as a plain contents change.</p>
     */
    void capture(final Object dataModel) {
        if (closed || dataModel == null) {
            return;
        }
        final boolean firstCapture = !captured;
        captured = true;
        HostSlotRegistry.put(key, dataModel);
        notifyInvalidationListeners();
        final boolean opensEditor = firstCapture && lifecycleEvents.claimOpenEditorAnnouncement();
        final var operation = opensEditor
                ? dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR
                : dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED;
        lifecycleEvents.before(operation, java.util.Optional.empty());
        lifecycleEvents.on(operation);
        lifecycleEvents.after(operation, true, java.util.Optional.empty());
    }

    /**
     * Reads the most recently captured data model.
     *
     * <p>The value lives in a system property under a per-instance random key, so it survives
     * across classloaders but is removed on {@link #close()}; a closed capture reports empty
     * permanently, even if a capture was recorded before closing.
     *
     * @return the captured native data-model object, or empty if nothing has been captured yet
     *         or this capture is closed
     */
    public Optional<Object> current() {
        return closed ? Optional.empty() : Optional.ofNullable(HostSlotRegistry.get(key));
    }

    boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        closed = true;
        HostSlotRegistry.remove(key);
        notifyInvalidationListeners();
        invalidationListeners.clear();
    }

    private void notifyInvalidationListeners() {
        for (final Runnable listener : invalidationListeners) {
            listener.run();
        }
    }
}
