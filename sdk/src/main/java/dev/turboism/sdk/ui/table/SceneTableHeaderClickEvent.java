package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned observation of a native Scene-table header click.
 *
 * @param click the click
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record SceneTableHeaderClickEvent(SceneTableService.HeaderClick click) implements TurboismEvent {
    /**
     * Creates a new {@code SceneTableHeaderClickEvent} instance.
     *
     * @param click the click
     */
    public SceneTableHeaderClickEvent {
        click = Objects.requireNonNull(click, "click");
    }
}
