package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.Instrumentation;

/**
 * Marker interface for an {@link Instrumentation} handle owned by a premain definition-lifecycle
 * gateway.
 *
 * <p>Lives in the shared parent {@code dev.turboism.adapter.cubism.optimization} package so
 * sibling optimization sub-packages can test ownership without cross-sibling imports.</p>
 */
public interface OwnedInstrumentation {

    /**
     * Reports whether {@code instrumentation} is backed by an active ownership gateway.
     *
     * @param instrumentation instrumentation handle to inspect, may be {@code null}
     * @return {@code true} if {@code instrumentation} implements {@link OwnedInstrumentation}
     */
    static boolean isOwned(final Instrumentation instrumentation) {
        return instrumentation instanceof OwnedInstrumentation;
    }
}
