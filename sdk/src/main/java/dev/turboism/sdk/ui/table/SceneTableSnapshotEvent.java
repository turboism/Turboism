package dev.turboism.sdk.ui.table;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned latest Scene-table state observed from the native palette.
 *
 * @param snapshot the snapshot
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record SceneTableSnapshotEvent(SceneTableService.TableSnapshot snapshot) implements TurboismEvent {
    /**
     * Creates a new {@code SceneTableSnapshotEvent} instance.
     *
     * @param snapshot the snapshot
     */
    public SceneTableSnapshotEvent {
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }
}
