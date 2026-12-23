package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Framework capability for observing and customizing supported native host tables.
 */
@CubismEditor
public interface HostTableSurfaceService {

    /** Native Physics Settings group-list table. */
    String PHYSICS_GROUPS_TABLE_ID = "physics.settings.groups";

    /**
     * Subscribes to open and close lifecycle events for {@code tableId}. Already-open matching
     * tables are delivered immediately as {@link HostTableEvent.Kind#OPENED}.
     *
     * @param tableId the logical table identifier to observe
     * @param listener callback invoked for table lifecycle transitions
     * @return a registration handle that unsubscribes the listener when closed
     */
    Registration subscribeTables(String tableId, Consumer<HostTableEvent> listener);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code true} when backed by an active host service
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed sentinel when host table surfaces are unavailable.
     *
     * @return the unavailable sentinel service
     */
    static HostTableSurfaceService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: subscriptions return no-op registrations. */
    enum Unavailable implements HostTableSurfaceService {
        /** Singleton unavailable service instance. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration subscribeTables(final String tableId, final Consumer<HostTableEvent> listener) {
            Objects.requireNonNull(tableId, "tableId");
            Objects.requireNonNull(listener, "listener");
            return () -> {};
        }
    }
}
