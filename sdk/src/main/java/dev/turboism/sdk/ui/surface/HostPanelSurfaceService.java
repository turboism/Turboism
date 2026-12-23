package dev.turboism.sdk.ui.surface;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Framework capability for discovering supported native host panel surfaces and mounting
 * plugin-owned UI sections into their slots.
 */
@CubismEditor
public interface HostPanelSurfaceService {

    /** Native Physics Simulator parameter-list panel surface. */
    String PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID = "physics.simulator.parameters";

    /**
     * Subscribes to open and close lifecycle events for {@code surfaceId}. Already-open matching
     * surfaces are delivered immediately as {@link HostPanelSurfaceEvent.Kind#OPENED}.
     *
     * @param surfaceId the logical surface identifier to observe
     * @param listener callback invoked for surface lifecycle transitions
     * @return a registration handle that unsubscribes the listener when closed
     */
    Registration subscribeSurfaces(String surfaceId, Consumer<HostPanelSurfaceEvent> listener);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code true} when backed by an active host service
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed sentinel when host panel surfaces are unavailable.
     *
     * @return the unavailable sentinel service
     */
    static HostPanelSurfaceService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: subscriptions return no-op registrations. */
    enum Unavailable implements HostPanelSurfaceService {
        /** Singleton unavailable service instance. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration subscribeSurfaces(final String surfaceId, final Consumer<HostPanelSurfaceEvent> listener) {
            Objects.requireNonNull(surfaceId, "surfaceId");
            Objects.requireNonNull(listener, "listener");
            return () -> {};
        }
    }
}
