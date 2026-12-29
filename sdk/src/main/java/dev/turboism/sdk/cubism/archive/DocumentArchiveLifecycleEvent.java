package dev.turboism.sdk.cubism.archive;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed four-phase lifecycle events shared by document archive extension operations
 * ({@code writeUtf8}, {@code remove}, {@code load}, {@code persist}, {@code export}, and
 * {@code applySettings}).
 *
 * <p>Every operation begins with a synchronous {@link BeforeVeto} check requiring
 * {@code turboism.cubism.archive.intercept}. When any authorized subscriber calls
 * {@link BeforeVeto#cancel(String)} within the callback scope, the operation is aborted before
 * mutating cache, settings, or disk archives and no {@link Before}, {@link On}, or {@link After}
 * phase is published.</p>
 *
 * <p>When permitted to proceed, the runtime publishes {@link Before} synchronously, followed by
 * {@link On} (only when the operation succeeds) and {@link After} with the final outcome summary.
 * Every payload is immutable, detached from host objects, and carries only sanitized target base
 * file names without exposing full filesystem paths or raw host {@code File} handles.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface DocumentArchiveLifecycleEvent extends TurboismEvent
        permits DocumentArchiveLifecycleEvent.BeforeVeto,
                DocumentArchiveLifecycleEvent.Before,
                DocumentArchiveLifecycleEvent.On,
                DocumentArchiveLifecycleEvent.After {

    /**
     * Returns the immutable, sanitized descriptor shared across all phases of this archive operation.
     *
     * @return the archive operation descriptor
     */
    Descriptor descriptor();

    /** Archive extension lifecycle operation covered by {@link DocumentArchiveLifecycleEvent}. */
    @CubismEditor(from = "5.0.00")
    enum Operation {
        /** Staging a UTF-8 JSON extension entry into the document cache. */
        WRITE,
        /** Removing a UTF-8 JSON extension entry from the document cache. */
        REMOVE,
        /** Loading {@code turboism/<namespace>.json} entries from an opened document archive. */
        LOAD,
        /** Persisting or stripping {@code turboism/<namespace>.json} entries in a saved archive. */
        PERSIST,
        /** Exporting a runtime model payload ({@code .moc3} or Form A {@code .tmoc3}). */
        EXPORT,
        /** Applying updated {@link DocumentArchiveSettings}. */
        APPLY_SETTINGS
    }

    /**
     * Immutable, privacy-safe descriptor for one document archive extension operation.
     *
     * @param operation the archive operation kind
     * @param documentId optional document identifier when applicable
     * @param namespace optional extension namespace when applicable
     * @param targetName optional sanitized output/archive base file name (never a full path)
     * @param previousSettings optional settings snapshot before an {@link Operation#APPLY_SETTINGS} change
     * @param currentSettings optional settings snapshot after an {@link Operation#APPLY_SETTINGS} change
     */
    @CubismEditor(from = "5.0.00")
    record Descriptor(
            Operation operation,
            Optional<String> documentId,
            Optional<String> namespace,
            Optional<String> targetName,
            Optional<DocumentArchiveSettings> previousSettings,
            Optional<DocumentArchiveSettings> currentSettings) {

        /**
         * Validates and constructs an immutable {@code Descriptor}.
         *
         * @param operation the archive operation kind
         * @param documentId optional document identifier
         * @param namespace optional extension namespace
         * @param targetName optional sanitized base file name
         * @param previousSettings optional previous settings snapshot
         * @param currentSettings optional current settings snapshot
         */
        public Descriptor {
            operation = Objects.requireNonNull(operation, "operation");
            documentId = validateOptionalText(documentId, "documentId");
            namespace = validateOptionalText(namespace, "namespace");
            targetName = validateSanitizedTargetName(targetName);
            previousSettings = Objects.requireNonNull(previousSettings, "previousSettings");
            currentSettings = Objects.requireNonNull(currentSettings, "currentSettings");
        }

        private static Optional<String> validateOptionalText(final Optional<String> value, final String name) {
            Objects.requireNonNull(value, name);
            if (value.isPresent() && value.get().isBlank()) {
                throw new IllegalArgumentException(name + " must not be blank when present");
            }
            return value;
        }

        private static Optional<String> validateSanitizedTargetName(final Optional<String> value) {
            final Optional<String> checked = validateOptionalText(value, "targetName");
            if (checked.isPresent()) {
                final String name = checked.get();
                if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
                    throw new IllegalArgumentException("targetName must be a sanitized base file name without paths");
                }
            }
            return checked;
        }
    }

    /**
     * Synchronous pre-operation veto state. Subscribers granted
     * {@code turboism.cubism.archive.intercept} may call {@link #cancel(String)} within the
     * callback scope to abort the archive operation before cache, settings, or disk state changes.
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements DocumentArchiveLifecycleEvent, CancellableEvent {

        private final Descriptor descriptor;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param descriptor the archive operation descriptor
         */
        public BeforeVeto(final Descriptor descriptor) {
            this(descriptor, null);
        }

        private BeforeVeto(final Descriptor descriptor, final CallbackScope callbackScope) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous document archive veto.
         *
         * @param descriptor the archive operation descriptor
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Descriptor descriptor) {
            return new Callback(descriptor);
        }

        @Override
        public Descriptor descriptor() {
            return descriptor;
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

            private Callback(final Descriptor descriptor) {
                event = new BeforeVeto(descriptor, scope);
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
                    throw new IllegalStateException(
                            "Document archive before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published synchronously after veto checks pass and immediately before the archive
     * operation executes.
     *
     * @param descriptor the archive operation descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Descriptor descriptor) implements DocumentArchiveLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param descriptor the archive operation descriptor
         */
        public Before {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * State published asynchronously when the archive operation succeeded.
     *
     * @param descriptor the archive operation descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Descriptor descriptor) implements DocumentArchiveLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param descriptor the archive operation descriptor
         */
        public On {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * State published asynchronously after a permitted archive operation settles.
     *
     * @param descriptor the archive operation descriptor
     * @param succeeded whether the archive operation completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Descriptor descriptor, boolean succeeded, Optional<String> failureSummary)
            implements DocumentArchiveLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param descriptor the archive operation descriptor
         * @param succeeded whether the archive operation completed successfully
         * @param failureSummary optional failure summary when {@code succeeded} is {@code false}
         */
        public After {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            failureSummary = Objects.requireNonNull(failureSummary, "failureSummary");
            if (failureSummary.isPresent() && failureSummary.get().isBlank()) {
                throw new IllegalArgumentException("failureSummary must not be blank when present");
            }
        }
    }
}
