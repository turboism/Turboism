package dev.turboism.keybinding;

import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Thread-safe registry of keybinding mutation listeners.
 *
 * <p>Listeners are always invoked outside the keybinding table lock; runtime failures from one
 * listener are reported to {@code diagnostic} without preventing delivery to remaining listeners.</p>
 */
final class KeybindingChangeListeners {

    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    Registration add(final Runnable listener, final BooleanSupplier closed) {
        Objects.requireNonNull(listener, "listener");
        if (closed.getAsBoolean()) {
            return () -> {};
        }
        listeners.add(listener);
        final AtomicBoolean removed = new AtomicBoolean();
        return () -> {
            if (removed.compareAndSet(false, true)) {
                listeners.remove(listener);
            }
        };
    }

    void notifyAll(final BooleanSupplier closed, final Consumer<String> diagnostic) {
        if (closed.getAsBoolean() || listeners.isEmpty()) {
            return;
        }
        for (final Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                diagnostic.accept("keybindings: change listener failed: " + failure.getMessage());
            }
        }
    }

    void clear() {
        listeners.clear();
    }
}
