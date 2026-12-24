package dev.turboism.adapter.cubism.onionskin;

import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Thread-safe, strictly event-driven runtime state for {@link OnionSkinSnapshot} updates.
 *
 * <p>Pushes immutable snapshots to registered observers on the Swing EDT whenever host callbacks
 * or service mutations change Onion Skin settings or markers. Uses zero timers or polling loops.</p>
 */
public final class RuntimeOnionSkinState {

    private final Object lock = new Object();
    private final CopyOnWriteArrayList<Consumer<OnionSkinSnapshot>> listeners = new CopyOnWriteArrayList<>();
    private volatile OnionSkinSnapshot snapshot = OnionSkinSnapshot.defaults();

    /** Creates an empty runtime Onion Skin state initialized to default settings. */
    public RuntimeOnionSkinState() {}

    /**
     * Returns the latest immutable Onion Skin snapshot.
     *
     * @return current snapshot
     */
    public OnionSkinSnapshot snapshot() {
        return snapshot;
    }

    /**
     * Replaces the current snapshot when it changed and notifies all observers on the Swing EDT.
     *
     * @param next new immutable snapshot
     * @return {@code true} when the snapshot changed
     */
    public boolean updateSnapshot(final OnionSkinSnapshot next) {
        final OnionSkinSnapshot checked = Objects.requireNonNull(next, "next");
        synchronized (lock) {
            if (checked.equals(snapshot)) {
                return false;
            }
            snapshot = checked;
        }
        notifyListeners(checked);
        return true;
    }

    /**
     * Registers one snapshot observer and returns a registration that removes it on close.
     *
     * @param listener snapshot observer callback
     * @return registration handle that unsubscribes on close
     */
    public Registration observe(final Consumer<OnionSkinSnapshot> listener) {
        final Consumer<OnionSkinSnapshot> checked = Objects.requireNonNull(listener, "listener");
        listeners.add(checked);
        return () -> listeners.remove(checked);
    }

    /** Clears all listeners and resets the snapshot to defaults. */
    public void resetSession() {
        synchronized (lock) {
            snapshot = OnionSkinSnapshot.defaults();
        }
        listeners.clear();
    }

    private void notifyListeners(final OnionSkinSnapshot next) {
        if (listeners.isEmpty()) {
            return;
        }
        final Runnable dispatch = () -> {
            for (final Consumer<OnionSkinSnapshot> listener : listeners) {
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
