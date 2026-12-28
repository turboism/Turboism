package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed four-phase lifecycle events shared by native embedded-model export dialogs,
 * protected-export orchestration, and programmatic SDK export commands.
 *
 * <p>Every export invocation begins with a synchronous {@link BeforeVeto} check requiring
 * {@code turboism.cubism.export.intercept}. When any authorized subscriber calls
 * {@link BeforeVeto#cancel(String)} within the callback scope, the export is aborted before
 * rendering or writing to disk and no {@link Before}, {@link On}, {@link After}, or derived
 * {@code CubismOperationLifecycleEvent} phase is published.</p>
 *
 * <p>When permitted to proceed, the runtime publishes {@link Before} synchronously, followed by
 * {@link On} (only when the export succeeds) and {@link After} with the final outcome summary.
 * Every payload is immutable, detached from host objects, and carries sanitized target names
 * without exposing raw {@code File} handles or full filesystem paths.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ExportLifecycleEvent extends TurboismEvent
        permits ExportLifecycleEvent.Before,
                ExportLifecycleEvent.BeforeVeto,
                ExportLifecycleEvent.On,
                ExportLifecycleEvent.After {

    /**
     * Returns the immutable, sanitized export descriptor shared across all phases of this export.
     *
     * @return the export descriptor
     */
    Descriptor descriptor();

    /** Export artifact category covered by {@link ExportLifecycleEvent}. */
    @CubismEditor(from = "5.0.00")
    enum Kind {
        /** Embedded runtime model export (native dialog, protected export, or file command). */
        EMBEDDED_MODEL,
        /** Model template export. */
        TEMPLATE,
        /** Motion file export. */
        MOTION,
        /** Physics settings export. */
        PHYSICS_SETTINGS,
        /** Video export (file or scene command). */
        VIDEO,
        /** Animated GIF export (file or scene command). */
        ANIMATED_GIF,
        /** PNG image sequence export. */
        PNG_SEQUENCE,
        /** Collected animation bundle export. */
        COLLECTED_ANIMATION,
        /** Single-frame model PNG export. */
        MODEL_PNG,
        /** Layered model PSD export. */
        MODEL_PSD,
        /** Animation scene PNG export. */
        SCENE_PNG,
        /** Model ID list CSV export. */
        CSV_MODEL_IDS,
        /** Parameter values CSV export. */
        CSV_PARAMETER_VALUES,
        /** Raw texture image PSD export. */
        TEXTURE_PSD,
        /** Model part package (.cmp3) export. */
        MODEL_PART_PACKAGE,
        /** MotionSync settings (.motionsync3.json) export. */
        MOTION_SYNC_SETTINGS,
        /** Original Workflow expression (.exp3.json) export or save-as. */
        EXPRESSION,
        /** Original Workflow pose (.pose3.json) export or save-as. */
        POSE,
        /** Original Workflow model project (.model3.json) save-as. */
        OW_MODEL_PROJECT
    }

    /** Runtime entry point that initiated the export operation. */
    @CubismEditor(from = "5.0.00")
    enum Origin {
        /** Native Cubism Editor embedded-model Export Settings dialog confirmation gate. */
        NATIVE_EMBEDDED_DIALOG,
        /** Runtime protected-export orchestration session. */
        PROTECTED_EXPORT_ORCHESTRATOR,
        /** Programmatic SDK {@code EditorFileCommand} export invocation. */
        SDK_FILE_COMMAND,
        /** Programmatic SDK {@code EditorParameterizedCommand} export invocation. */
        SDK_PARAMETERIZED_COMMAND,
        /** Programmatic SDK texture raw-image PSD export service. */
        SDK_PSD_EXPORT,
        /** Programmatic SDK model or service export/save-as invocation. */
        SDK_PROGRAMMATIC_EXPORT
    }

    /**
     * Immutable, privacy-safe descriptor for one export invocation.
     *
     * @param kind the export artifact category
     * @param origin the runtime entry point that initiated the export
     * @param documentId optional active document identifier when known
     * @param modelId optional active model identifier when known
     * @param targetName optional sanitized output base file name (never a full path)
     * @param commandId optional semantic command identifier for programmatic SDK exports
     */
    @CubismEditor(from = "5.0.00")
    record Descriptor(
            Kind kind,
            Origin origin,
            Optional<String> documentId,
            Optional<String> modelId,
            Optional<String> targetName,
            Optional<String> commandId) {

        /**
         * Validates and constructs an immutable {@code Descriptor}.
         *
         * @param kind the export artifact category
         * @param origin the initiating entry point
         * @param documentId optional active document identifier
         * @param modelId optional active model identifier
         * @param targetName optional sanitized base file name
         * @param commandId optional command identifier
         */
        public Descriptor {
            kind = Objects.requireNonNull(kind, "kind");
            origin = Objects.requireNonNull(origin, "origin");
            documentId = validateOptionalText(documentId, "documentId");
            modelId = validateOptionalText(modelId, "modelId");
            targetName = validateSanitizedTargetName(targetName);
            commandId = validateOptionalText(commandId, "commandId");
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
     * State published synchronously after veto checks pass and immediately before the export runs.
     *
     * @param descriptor the export descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Descriptor descriptor) implements ExportLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param descriptor the export descriptor
         */
        public Before {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Synchronous pre-export veto state. Subscribers granted {@code turboism.cubism.export.intercept}
     * may call {@link #cancel(String)} within the callback scope to abort the export before
     * rendering or writing to disk.
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ExportLifecycleEvent, CancellableEvent {

        private final Descriptor descriptor;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param descriptor the export descriptor
         */
        public BeforeVeto(final Descriptor descriptor) {
            this(descriptor, null);
        }

        private BeforeVeto(final Descriptor descriptor, final CallbackScope callbackScope) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous export veto.
         *
         * @param descriptor the export descriptor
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
                    throw new IllegalStateException("Export before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the export succeeds.
     *
     * @param descriptor the export descriptor
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Descriptor descriptor) implements ExportLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param descriptor the export descriptor
         */
        public On {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * State published after a permitted export settles with its final outcome.
     *
     * @param descriptor the export descriptor
     * @param succeeded whether the export completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     */
    @CubismEditor(from = "5.0.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Descriptor descriptor, boolean succeeded, Optional<String> failureSummary)
            implements ExportLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param descriptor the export descriptor
         * @param succeeded whether the export succeeded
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
