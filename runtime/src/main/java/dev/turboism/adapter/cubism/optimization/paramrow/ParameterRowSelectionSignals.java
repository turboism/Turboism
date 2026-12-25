package dev.turboism.adapter.cubism.optimization.paramrow;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Host selection demand channel between the woven parameter-row gate and its observers.
 *
 * <p>The gate runs inside the host's own palette update, and the observer that needs the signal is
 * owned by the kernel, so neither holds the other: the bridge fires here, and every registered
 * observer on the active session's {@link RuntimeEventBroker} receives one demand per host
 * selection change. Because every released parameter-palette update re-reads the selection, a
 * document switch is a selection change too.</p>
 *
 * <p>Signals are best-effort: an observer that fails is isolated by {@link RuntimeEventBroker} and
 * must not break the host update that fired it. Observers coalesce their own work, so firing once
 * per changed update is enough.</p>
 */
public final class ParameterRowSelectionSignals {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.paramrow-selection-signals";
    private static final RuntimeEventBroker FALLBACK_BROKER = RuntimeEventBroker.synchronousOnly();
    private static final AtomicReference<RuntimeEventBroker> SESSION_BROKER = new AtomicReference<>();

    private static final class SelectionChangedEvent implements EventBus.TurboismEvent {
        static final SelectionChangedEvent INSTANCE = new SelectionChangedEvent();
    }

    private ParameterRowSelectionSignals() {}

    /**
     * Binds the active session's {@link RuntimeEventBroker} as the selection-signal dispatch
     * target. Closing the returned {@link Registration} detaches that broker if still active.
     *
     * @param broker session event broker; must not be {@code null}
     * @return registration handle that detaches {@code broker} when closed
     */
    public static Registration attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        SESSION_BROKER.set(target);
        return () -> SESSION_BROKER.compareAndSet(target, null);
    }

    /**
     * Registers one session-bound observer directly on {@code broker}.
     *
     * @param broker session event broker owning the subscription
     * @param observer callback run on the thread that released the host palette update; it must
     *     return quickly and do its own coalescing
     * @return handle that removes the observer when closed
     */
    public static Registration subscribe(final RuntimeEventBroker broker, final Runnable observer) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final Runnable callback = Objects.requireNonNull(observer, "observer");
        final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
        return target.subscribeInternal(
                owner, SelectionChangedEvent.class, EventPriority.NORMAL, ignored -> callback.run());
    }

    /**
     * Registers one observer on the currently bound session broker (or the standalone synchronous
     * fallback broker when no host session is active).
     *
     * @param observer callback run on the thread that released the host palette update; it must
     *     return quickly and do its own coalescing
     * @return handle that removes the observer when closed
     */
    public static AutoCloseable subscribe(final Runnable observer) {
        return subscribe(activeBroker(), observer)::close;
    }

    /** Reports that the host selection changed. */
    static void fire() {
        activeBroker().publishRuntimeSync(SelectionChangedEvent.INSTANCE);
    }

    private static RuntimeEventBroker activeBroker() {
        final RuntimeEventBroker session = SESSION_BROKER.get();
        return session != null ? session : FALLBACK_BROKER;
    }
}
