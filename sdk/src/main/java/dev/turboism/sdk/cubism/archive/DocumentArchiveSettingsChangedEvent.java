package dev.turboism.sdk.cubism.archive;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Event published immediately when Turboism's document archive persistence settings change.
 *
 * @param previous settings snapshot before the update
 * @param current settings snapshot after the update
 */
@CubismEditor(from = "5.0.00")
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record DocumentArchiveSettingsChangedEvent(DocumentArchiveSettings previous, DocumentArchiveSettings current)
        implements TurboismEvent {

    /**
     * Creates a new {@code DocumentArchiveSettingsChangedEvent}.
     *
     * @param previous settings snapshot before the update
     * @param current settings snapshot after the update
     */
    public DocumentArchiveSettingsChangedEvent {
        previous = Objects.requireNonNull(previous, "previous");
        current = Objects.requireNonNull(current, "current");
    }
}
