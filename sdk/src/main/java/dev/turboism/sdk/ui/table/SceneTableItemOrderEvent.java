package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned observation of a native Scene-table manual reorder.
 *
 * @param change the change
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record SceneTableItemOrderEvent(SceneTableService.ItemOrderChanged change) implements TurboismEvent {
    /**
     * Creates a new {@code SceneTableItemOrderEvent} instance.
     *
     * @param change the change
     */
    public SceneTableItemOrderEvent {
        change = Objects.requireNonNull(change, "change");
    }
}
