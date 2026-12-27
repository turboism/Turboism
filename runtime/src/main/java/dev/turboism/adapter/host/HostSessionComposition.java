package dev.turboism.adapter.host;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Scoped composition wiring allowing {@code dev.turboism.runtime.ingress.HostRuntimeIngress} to supply
 * runtime-wired dependencies while constructing {@link HostSession} without widening
 * {@link HostSession}'s public constructor surface or moving {@link HostSession} instantiation
 * outside {@code HostRuntimeIngress}.
 */
public final class HostSessionComposition {

    private static final Wiring EMPTY = new Wiring(ignored -> {}, MeshToolbarProviderFactory.empty());
    private static final ThreadLocal<Wiring> CURRENT = new ThreadLocal<>();

    private HostSessionComposition() {}

    /**
     * Executes {@code action} with the supplied composition-layer dependencies bound to the current
     * thread so {@link HostSession} construction inside {@code action} can consume them.
     *
     * @param <T> result type returned by {@code action}
     * @param recentPreviewDiagnosticSink diagnostic sink for recent-preview host adapter probes
     * @param meshToolbarProviderFactory factory creating the optional mesh-toolbar provider
     * @param action composition action to execute while the wiring is active
     * @return the value returned by {@code action}
     */
    public static <T> T withWiring(
            final Consumer<String> recentPreviewDiagnosticSink,
            final MeshToolbarProviderFactory meshToolbarProviderFactory,
            final Supplier<T> action) {
        final Wiring previous = CURRENT.get();
        CURRENT.set(new Wiring(
                Objects.requireNonNull(recentPreviewDiagnosticSink, "recentPreviewDiagnosticSink"),
                Objects.requireNonNull(meshToolbarProviderFactory, "meshToolbarProviderFactory")));
        try {
            return Objects.requireNonNull(action, "action").get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    static Wiring currentWiring() {
        final Wiring wiring = CURRENT.get();
        return wiring != null ? wiring : EMPTY;
    }

    record Wiring(
            Consumer<String> recentPreviewDiagnosticSink, MeshToolbarProviderFactory meshToolbarProviderFactory) {}
}
