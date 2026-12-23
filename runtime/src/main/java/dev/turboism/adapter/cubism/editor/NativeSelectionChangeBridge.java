package dev.turboism.adapter.cubism.editor;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide, fail-open ingress for verified native selection-change hooks.
 *
 * <p>The injected bytecode on {@code CEUpdateManager.setSelection} and
 * {@code CEUpdateManager.updateSelectionBySelectorSelected} reads a loader-neutral
 * {@link Runnable} from {@link System#getProperties()} under {@link #CALLBACK_KEY} and invokes it
 * on normal return. Listeners registered here must be non-blocking, allocate no snapshots
 * synchronously, and never throw back into Cubism.</p>
 */
public final class NativeSelectionChangeBridge {

    /** System-property key holding the loader-neutral {@link Runnable} receiver. */
    public static final String CALLBACK_KEY = "dev.turboism.selection-observation.update-manager.ingress";

    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Runnable INGRESS = NativeSelectionChangeBridge::notifySelectionChanged;

    private NativeSelectionChangeBridge() {}

    /**
     * Returns the loader-neutral {@link Runnable} receiver published into {@link #CALLBACK_KEY}
     * by the verified hook installer.
     *
     * @return the loader-neutral {@link Runnable} receiver
     */
    public static Runnable ingress() {
        return INGRESS;
    }

    /**
     * Registers a listener notified whenever a verified native or SDK selection mutation signals
     * that host selection state may have changed.
     *
     * @param listener non-blocking invalidation callback; must not be {@code null}
     * @return closeable handle that removes the listener
     */
    public static AutoCloseable registerListener(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        LISTENERS.add(listener);
        return () -> LISTENERS.remove(listener);
    }

    /**
     * Notifies all registered listeners fail-open without allocating snapshots synchronously.
     * Non-fatal exceptions from listeners are isolated so they never propagate back into Cubism.
     */
    public static void notifySelectionChanged() {
        for (final Runnable listener : LISTENERS) {
            try {
                listener.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }
}
