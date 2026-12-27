package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Lifecycle event emitted when a supported native host table opens or closes.
 *
 * @param kind the lifecycle transition kind, never {@code null}
 * @param surface the target host table handle, never {@code null}
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record HostTableEvent(Kind kind, HostTableSurface surface) implements TurboismEvent {

    /**
     * Validates non-null lifecycle event fields.
     *
     * @param kind the lifecycle transition kind, never {@code null}
     * @param surface the target host table handle, never {@code null}
     */
    public HostTableEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(surface, "surface");
    }

    /** Lifecycle transition of a native host table surface. */
    public enum Kind {
        /** The host constructed and attached the table. */
        OPENED,
        /** The host closed or detached the table. */
        CLOSED
    }
}
