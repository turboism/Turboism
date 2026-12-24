package dev.turboism.adapter.cubism.optimization.paramrow;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Host selection demand channel between the woven parameter-row gate and its observers.
 *
 * <p>The gate runs inside the host's own palette update, and the observer that needs the signal is
 * owned by the kernel, so neither holds the other: the bridge fires here, and every registered
 * observer receives one demand per host selection change. Because every released parameter-palette
 * update re-reads the selection, a document switch is a selection change too.</p>
 *
 * <p>Signals are best-effort: an observer that fails must not break the host update that fired it.
 * Observers coalesce their own work, so firing once per changed update is enough.</p>
 */
public final class ParameterRowSelectionSignals {

    private static final CopyOnWriteArrayList<Runnable> OBSERVERS = new CopyOnWriteArrayList<>();

    private ParameterRowSelectionSignals() {}

    /**
     * Registers one observer.
     *
     * @param observer callback run on the thread that released the host palette update; it must
     *     return quickly and do its own coalescing
     * @return handle that removes the observer when closed
     */
    public static AutoCloseable subscribe(final Runnable observer) {
        Objects.requireNonNull(observer, "observer");
        OBSERVERS.add(observer);
        return () -> OBSERVERS.remove(observer);
    }

    /** Reports that the host selection changed. */
    static void fire() {
        for (final Runnable observer : OBSERVERS) {
            try {
                observer.run();
            } catch (RuntimeException failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }
}
