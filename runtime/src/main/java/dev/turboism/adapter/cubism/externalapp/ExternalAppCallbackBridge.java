package dev.turboism.adapter.cubism.externalapp;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime static bridge invoked from the woven Cubism external-application {@code SET_CALLBACK}
 * entry point.
 *
 * <p>When no {@link Interceptor} is registered (before host binding or after unload), incoming
 * host callbacks pass through untouched. When a {@link RuntimeExternalAppLinkService} is active,
 * the interceptor preserves Turboism's chained callback proxy while keeping the latest host
 * callback updated for chaining and clean restoration on {@code close()}.</p>
 */
public final class ExternalAppCallbackBridge {

    /** Active callback-registration interceptor owned by the bound external-app link service. */
    @FunctionalInterface
    public interface Interceptor {
        /**
         * Intercepts a host {@code SET_CALLBACK(callback)} call and returns the callback reference
         * that the host should store.
         *
         * @param serverInstance the host WebSocket server instance ({@code this})
         * @param incomingCallback the callback argument passed by the host (may be {@code null})
         * @return the callback reference to store in the host field (may be {@code null})
         */
        Object intercept(Object serverInstance, Object incomingCallback);
    }

    private static final AtomicReference<Interceptor> ACTIVE = new AtomicReference<>();

    private ExternalAppCallbackBridge() {}

    /**
     * Registers the active interceptor for the currently bound external-app link service.
     *
     * @param interceptor non-null interceptor
     */
    public static void register(final Interceptor interceptor) {
        ACTIVE.set(Objects.requireNonNull(interceptor, "interceptor"));
    }

    /**
     * Unregisters {@code interceptor} if it is still the active registration.
     *
     * @param interceptor previously registered interceptor
     */
    public static void unregister(final Interceptor interceptor) {
        if (interceptor != null) {
            ACTIVE.compareAndSet(interceptor, null);
        }
    }

    /**
     * Entry point called by woven {@code SET_CALLBACK} bytecode.
     *
     * <p>Never throws: any unexpected runtime failure falls back to {@code incomingCallback} so
     * host UI code is never disrupted.</p>
     *
     * @param serverInstance the host WebSocket server instance
     * @param incomingCallback the callback passed to {@code SET_CALLBACK} (may be {@code null})
     * @return the callback to store in the host's callback slot
     */
    public static Object interceptSetCallback(final Object serverInstance, final Object incomingCallback) {
        final Interceptor interceptor = ACTIVE.get();
        if (interceptor == null) {
            return incomingCallback;
        }
        try {
            return interceptor.intercept(serverInstance, incomingCallback);
        } catch (final RuntimeException ignored) {
            return incomingCallback;
        }
    }
}
