package dev.turboism.sdk.ui.surface;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Lifecycle event emitted when a supported native host panel surface opens or closes.
 *
 * @param kind the lifecycle transition kind, never {@code null}
 * @param surface the target panel surface handle, never {@code null}
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record HostPanelSurfaceEvent(Kind kind, HostPanelSurface surface) implements TurboismEvent {

    /**
     * Validates non-null lifecycle event fields.
     *
     * @param kind the lifecycle transition kind, never {@code null}
     * @param surface the target panel surface handle, never {@code null}
     */
    public HostPanelSurfaceEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(surface, "surface");
    }

    /** Lifecycle transition of a native host panel surface. */
    public enum Kind {
        /** The host constructed the panel surface. */
        OPENED,
        /** The host closed or detached the panel surface. */
        CLOSED
    }
}
