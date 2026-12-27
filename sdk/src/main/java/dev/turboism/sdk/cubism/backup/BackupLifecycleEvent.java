package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one host auto-backup pass.
 *
 * <p>A pass reports ordered states: {@link Before} when the runtime starts the pass,
 * {@link On} when it discovered the artifacts the pass produced, and {@link After} with the
 * settled completion — or {@link Failed} when a pass that was not vetoed fails before settling.
 * Every payload is detached and privacy-safe: artifacts expose base names and sizes only, failure
 * summaries are sanitized and bounded, and no mutable {@code File} handle or host path crosses the
 * event bus.</p>
 *
 * <p>{@link On} exists so a subscriber reacts to discovered artifacts without polling the backup
 * directory. The discovery happens before the explicit {@link BackupCompletedEvent} observation, so
 * a subscriber that uploads on {@code On} does not wait for a directory scan.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface BackupLifecycleEvent extends TurboismEvent
        permits BackupLifecycleEvent.Before,
                BackupLifecycleEvent.BeforeVeto,
                BackupLifecycleEvent.On,
                BackupLifecycleEvent.After,
                BackupLifecycleEvent.Failed {

    /**
     * State published when the runtime starts one backup pass.
     *
     * @param trigger the pass trigger identity, for example {@code backupNow} or
     *     {@code backupAfterSave}
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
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
     * Synchronous pre-backup veto state. Subscribers granted backup-intercept permission may call
     * {@link #cancel(String)} within the callback scope to abort the backup pass before host
     * execution.
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements BackupLifecycleEvent, CancellableEvent {

        private final String trigger;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param trigger the pass trigger identity, never blank
         */
        public BeforeVeto(final String trigger) {
            this(trigger, null);
        }

        private BeforeVeto(final String trigger, final CallbackScope callbackScope) {
            Objects.requireNonNull(trigger, "trigger");
            if (trigger.isBlank()) {
                throw new IllegalArgumentException("trigger must not be blank");
            }
            this.trigger = trigger;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous backup veto.
         *
         * @param trigger the pass trigger identity, never blank
         * @return the callback scope and its event
         */
        public static Callback openCallback(final String trigger) {
            return new Callback(trigger);
        }

        /**
         * Returns the pass trigger identity.
         *
         * @return the trigger
         */
        public String trigger() {
            return trigger;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final String trigger) {
                event = new BeforeVeto(trigger, scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException("Backup before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the runtime discovered the artifacts one pass produced.
     *
     * @param discoveredArtifacts the detached artifact metadata, never {@code null}
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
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
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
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

    /**
     * State published when a backup pass that was not vetoed fails before completing.
     *
     * <p>The {@code failureSummary} is runtime-sanitized, bounded in length, and omits host
     * filesystem paths.</p>
     *
     * @param trigger the pass trigger identity, for example {@code backupNow} or
     *     {@code backupAfterSave}
     * @param failedAtMillis the failure timestamp in epoch milliseconds
     * @param failureSummary a sanitized, bounded summary of why the backup pass failed
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record Failed(String trigger, long failedAtMillis, String failureSummary) implements BackupLifecycleEvent {
        /**
         * Creates a new {@code Failed} instance.
         *
         * @param trigger the trigger
         * @param failedAtMillis the failure timestamp in epoch milliseconds
         * @param failureSummary the sanitized failure summary
         */
        public Failed {
            Objects.requireNonNull(trigger, "trigger");
            if (trigger.isBlank()) {
                throw new IllegalArgumentException("trigger must not be blank");
            }
            if (failedAtMillis < 0L) {
                throw new IllegalArgumentException("failedAtMillis must not be negative");
            }
            Objects.requireNonNull(failureSummary, "failureSummary");
            if (failureSummary.isBlank()) {
                throw new IllegalArgumentException("failureSummary must not be blank");
            }
        }
    }
}
