package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;

/**
 * Typed lifecycle states of one host auto-backup pass.
 *
 * <p>A pass reports three ordered states: {@link Before} when the runtime starts the pass,
 * {@link On} when it discovered the artifacts the pass produced, and {@link After} with the
 * settled completion. Every payload is detached and privacy-safe: artifacts expose base names and
 * sizes only, and no mutable {@code File} handle or host path crosses the event bus.</p>
 *
 * <p>{@link On} exists so a subscriber reacts to discovered artifacts without polling the backup
 * directory. The discovery happens before the explicit {@link BackupCompletedEvent} observation, so
 * a subscriber that uploads on {@code On} does not wait for a directory scan.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface BackupLifecycleEvent extends TurboismEvent
        permits BackupLifecycleEvent.Before, BackupLifecycleEvent.On, BackupLifecycleEvent.After {

    /**
     * State published when the runtime starts one backup pass.
     *
     * @param trigger the pass trigger identity, for example {@code backupNow} or
     *     {@code backupAfterSave}
     */
    record Before(String trigger) implements BackupLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param trigger the trigger
         */
        public Before {
            Objects.requireNonNull(trigger, "trigger");
            if (trigger.isBlank()) {
                throw new IllegalArgumentException("trigger must not be blank");
            }
        }
    }

    /**
     * State published when the runtime discovered the artifacts one pass produced.
     *
     * @param discoveredArtifacts the detached artifact metadata, never {@code null}
     */
    record On(List<BackupArtifact> discoveredArtifacts) implements BackupLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param discoveredArtifacts the discovered artifacts
         */
        public On {
            discoveredArtifacts = List.copyOf(Objects.requireNonNull(discoveredArtifacts, "discoveredArtifacts"));
        }
    }

    /**
     * State published after the pass settled with {@code completion}.
     *
     * @param completion the settled completion observation
     */
    record After(BackupCompletedEvent completion) implements BackupLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param completion the completion
         */
        public After {
            completion = Objects.requireNonNull(completion, "completion");
        }
    }
}
