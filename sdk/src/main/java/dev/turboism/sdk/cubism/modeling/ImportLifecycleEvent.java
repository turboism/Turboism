package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed four-phase lifecycle events shared by document-mutating programmatic SDK import commands
 * and part-package imports.
 *
 * <p>Every import invocation begins with a synchronous {@link BeforeVeto} check requiring
 * {@code turboism.cubism.import.intercept}. When any authorized subscriber calls
 * {@link BeforeVeto#cancel(String)} within the callback scope, the import is aborted before
 * mutating the active document and no {@link Before}, {@link On}, {@link After}, or derived
 * {@code CubismOperationLifecycleEvent} phase is published.</p>
 *
 * <p>When permitted to proceed, the runtime publishes {@link Before} synchronously, followed by
 * {@link On} (only when the import succeeds) and {@link After} with the final outcome summary.
 * Every payload is immutable, detached from host objects, and carries sanitized source names
 * without exposing raw {@code File} handles or full filesystem paths.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ImportLifecycleEvent extends TurboismEvent
        permits ImportLifecycleEvent.Before,
                ImportLifecycleEvent.BeforeVeto,
                ImportLifecycleEvent.On,
                ImportLifecycleEvent.After {

    /**
     * Returns the immutable, sanitized import descriptor shared across all phases of this import.
     *
     * @return the import descriptor
     */
    Descriptor descriptor();

    /** Import artifact category covered by {@link ImportLifecycleEvent}. */
    @CubismEditor(from = "5.0.00")
    enum Kind {
        /** Model object ID and name CSV import. */
        CSV_MODEL_IDS,
        /** Parameter values and definitions CSV import. */
        CSV_PARAMETER_VALUES,
        /** Model part package (.cmp3) import. */
        MODEL_PART_PACKAGE,
        /** Animation scene (.can3) import. */
        ANIMATION_SCENE,
        /** Motion (.motion3.json / .mtn) import. */
        MOTION
    }

    /** Runtime entry point that initiated the import operation. */
    @CubismEditor(from = "5.0.00")
    enum Origin {
        /** Programmatic SDK {@code EditorFileCommand} import invocation. */
        SDK_FILE_COMMAND,
        /** Programmatic SDK {@code PartPackageService.importParts} invocation. */
        SDK_PART_PACKAGE_SERVICE
    }

    /**
     * Immutable, privacy-safe descriptor for one import invocation.
     *
     * @param kind the import artifact category
     * @param origin the runtime entry point that initiated the import
     * @param documentId optional active document identifier when known
     * @param modelId optional active model identifier when known
     * @param sourceName optional sanitized input base file name (never a full path)
     * @param commandId optional semantic command identifier for programmatic SDK imports
     * @param destructiveReplace whether the import is configured in a destructive overwrite/replace mode
     */
    @CubismEditor(from = "5.0.00")
    record Descriptor(
            Kind kind,
            Origin origin,
            Optional<String> documentId,
            Optional<String> modelId,
            Optional<String> sourceName,
            Optional<String> commandId,
            boolean destructiveReplace) {

        /**
         * Validates and constructs an immutable {@code Descriptor}.
         *
         * @param kind the import artifact category
         * @param origin the initiating entry point
         * @param documentId optional active document identifier
         * @param modelId optional active model identifier
         * @param sourceName optional sanitized base file name
         * @param commandId optional command identifier
         * @param destructiveReplace whether destructive overwrite/replace mode is enabled
         */
        public Descriptor {
            kind = Objects.requireNonNull(kind, "kind");
            origin = Objects.requireNonNull(origin, "origin");
            documentId = validateOptionalText(documentId, "documentId");
            modelId = validateOptionalText(modelId, "modelId");
            sourceName = validateSanitizedSourceName(sourceName);
            commandId = validateOptionalText(commandId, "commandId");
        }

        private static Optional<String> validateOptionalText(final Optional<String> value, final String name) {
            Objects.requireNonNull(value, name);
            if (value.isPresent() && value.get().isBlank()) {
                throw new IllegalArgumentException(name + " must not be blank when present");
            }
            return value;
        }

        private static Optional<String> validateSanitizedSourceName(final Optional<String> value) {
            final Optional<String> checked = validateOptionalText(value, "sourceName");
            if (checked.isPresent()) {
                final String name = checked.get();
                if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
                    throw new IllegalArgumentException("sourceName must be a sanitized base file name without paths");
                }
            }
            return checked;
        }
    }

    /**
     * State published synchronously after veto checks pass and immediately before the import runs.
     *
     * @param descriptor the import descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Descriptor descriptor) implements ImportLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param descriptor the import descriptor
         */
        public Before {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Synchronous pre-import veto state. Subscribers granted {@code turboism.cubism.import.intercept}
     * may call {@link #cancel(String)} within the callback scope to abort the import before
     * mutating the active document.
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ImportLifecycleEvent, CancellableEvent {

        private final Descriptor descriptor;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param descriptor the import descriptor
         */
        public BeforeVeto(final Descriptor descriptor) {
            this(descriptor, null);
        }

        private BeforeVeto(final Descriptor descriptor, final CallbackScope callbackScope) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous import veto.
         *
         * @param descriptor the import descriptor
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
                    throw new IllegalStateException("Import before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the import succeeds.
     *
     * @param descriptor the import descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Descriptor descriptor) implements ImportLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param descriptor the import descriptor
         */
        public On {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * State published after a permitted import settles with its final outcome.
     *
     * @param descriptor the import descriptor
     * @param succeeded whether the import completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Descriptor descriptor, boolean succeeded, Optional<String> failureSummary)
            implements ImportLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param descriptor the import descriptor
         * @param succeeded whether the import succeeded
         * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
         */
        public After {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            failureSummary = Objects.requireNonNull(failureSummary, "failureSummary");
            if (failureSummary.isPresent() && failureSummary.get().isBlank()) {
                throw new IllegalArgumentException("failureSummary must not be blank when present");
            }
            if (succeeded && failureSummary.isPresent()) {
                throw new IllegalArgumentException("failureSummary must be empty when succeeded is true");
            }
        }
    }
}
