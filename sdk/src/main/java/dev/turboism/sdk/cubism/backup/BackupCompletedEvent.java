package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;

/**
 * Runtime-owned observation published after an explicit auto-backup command succeeds.
 *
 * <p>The payload is detached and privacy-safe: artifacts expose base names and sizes,
 * document statuses omit host paths, and no mutable {@code File} handles cross the
 * global event bus. Code that initiated the command receives a {@link BackupRunResult}
 * with the exact artifacts it owns.</p>
 *
 * @param completedAtMillis the completed at millis
 * @param artifacts the artifacts
 * @param statuses the statuses
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record BackupCompletedEvent(
        long completedAtMillis, List<BackupArtifact> artifacts, List<BackupDocumentStatus> statuses)
        implements TurboismEvent {

    /**
     * Creates a new {@code BackupCompletedEvent} instance.
     *
     * @param completedAtMillis the completed at millis
     * @param artifacts the artifacts
     * @param statuses the statuses
     */
    public BackupCompletedEvent {
        if (completedAtMillis < 0L) {
            throw new IllegalArgumentException("completedAtMillis must not be negative");
        }
        artifacts = List.copyOf(Objects.requireNonNull(artifacts, "artifacts"));
        statuses = List.copyOf(Objects.requireNonNull(statuses, "statuses"));
    }
}
