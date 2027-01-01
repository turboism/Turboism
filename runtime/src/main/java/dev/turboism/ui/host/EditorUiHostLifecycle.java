package dev.turboism.ui.host;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-only lifecycle view for Cubism Editor UI integration providers. */
public interface EditorUiHostLifecycle {

    /**
     * @return the current immutable host state
     */
    EditorUiHostSnapshot snapshot();

    /**
     * Registers a listener for host state changes.
     *
     * @param listener receives each new snapshot
     * @return a registration that unsubscribes the listener when disposed
     */
    Registration subscribe(Consumer<EditorUiHostSnapshot> listener);

    /**
     * Registers a plugin-attributed listener for host state changes so event-broker routing and
     * failure diagnostics isolate the calling plugin.
     *
     * @param owner the calling plugin's event owner key
     * @param listener receives each new snapshot
     * @return a registration that unsubscribes the listener when disposed
     */
    default Registration subscribe(
            final PluginEventOwnerKey owner, final Consumer<EditorUiHostSnapshot> listener) {
        Objects.requireNonNull(owner, "owner");
        return subscribe(listener);
    }

    /**
     * Registers a plugin-attributed listener for shared host readiness surface observations before
     * the host reaches its target ready state.
     *
     * @param owner optional plugin event owner key, or {@code null} for runtime-internal attribution
     * @param listener invoked when a host readiness surface is observed
     * @return a registration that unsubscribes the listener when disposed
     */
    default Registration subscribeReadinessSurface(
            final PluginEventOwnerKey owner, final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }
}
