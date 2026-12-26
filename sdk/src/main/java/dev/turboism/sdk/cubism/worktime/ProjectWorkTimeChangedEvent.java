package dev.turboism.sdk.cubism.worktime;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned push notification emitted when formatted work-time values or active project state
 * change.
 *
 * <p>Published by the runtime work-time tracker whenever the whole-second session foreground
 * duration, active project identity, or active project whole-second cumulative duration changes.
 * Subscribers should read {@link ProjectWorkTimeService#snapshot()} immediately after subscribing
 * to establish their initial view without polling.</p>
 *
 * @param snapshot the updated work-time snapshot
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record ProjectWorkTimeChangedEvent(ProjectWorkTimeSnapshot snapshot) implements TurboismEvent {
    /**
     * Creates a new {@code ProjectWorkTimeChangedEvent} instance.
     *
     * @param snapshot the updated work-time snapshot
     */
    public ProjectWorkTimeChangedEvent {
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }
}
