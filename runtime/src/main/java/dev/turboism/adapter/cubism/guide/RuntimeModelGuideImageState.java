package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Thread-safe, strictly event-driven runtime state for {@link ModelGuideImage} snapshots.
 *
 * <p>Delivers immutable snapshot lists to observers on the Swing EDT whenever mutations or host
 * model/undo callbacks change Model Guide Images. Uses zero timers or polling loops.</p>
 */
public final class RuntimeModelGuideImageState {

    private final Object lock = new Object();
    private final CopyOnWriteArrayList<Consumer<List<ModelGuideImage>>> listeners = new CopyOnWriteArrayList<>();
    private volatile List<ModelGuideImage> snapshot = List.of();

    /** Creates an empty runtime Model Guide Image state. */
    public RuntimeModelGuideImageState() {}

    /**
     * Returns the latest immutable Model Guide Image snapshot list.
     *
     * @return current snapshot list
     */
    public List<ModelGuideImage> snapshot() {
        return snapshot;
    }

    /**
     * Replaces the current snapshot list when it changed and notifies all observers on the Swing EDT.
     *
     * @param next ordered immutable list of Model Guide Images
     * @return {@code true} when the snapshot changed
     */
    public boolean updateSnapshot(final List<ModelGuideImage> next) {
        final List<ModelGuideImage> immutable = List.copyOf(Objects.requireNonNull(next, "next"));
        synchronized (lock) {
            if (immutable.equals(snapshot)) {
                return false;
            }
            snapshot = immutable;
        }
        notifyListeners(immutable);
        return true;
    }

    /**
     * Registers one snapshot observer and returns a registration that removes it on close.
     *
     * @param listener snapshot observer callback
     * @return registration handle that unsubscribes on close
     */
    public Registration observe(final Consumer<List<ModelGuideImage>> listener) {
        final Consumer<List<ModelGuideImage>> checked = Objects.requireNonNull(listener, "listener");
        listeners.add(checked);
        return () -> listeners.remove(checked);
    }

    /** Clears all listeners and resets the snapshot to empty. */
    public void resetSession() {
        synchronized (lock) {
            snapshot = List.of();
        }
        listeners.clear();
    }

    private void notifyListeners(final List<ModelGuideImage> next) {
        if (listeners.isEmpty()) {
            return;
        }
        final Runnable dispatch = () -> {
            for (final Consumer<List<ModelGuideImage>> listener : listeners) {
                try {
                    listener.accept(next);
                } catch (RuntimeException ignored) {
                    // Observer failures must not propagate into host callbacks.
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            dispatch.run();
        } else {
            SwingUtilities.invokeLater(dispatch);
        }
    }
}
