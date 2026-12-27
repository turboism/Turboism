package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one PSD texture replacement operation, covering both staged PSD
 * replacement and PSD re-import raw-image replacement.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code EditorTexturePsdCoordinator} begins staged PSD replacement or
 * {@code EditorRawImagePsdReimportAccess} stages and applies a PSD re-import replacement, so a
 * subscriber holding {@code turboism.cubism.psd-replace.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the replacement. {@link Before} is published
 * synchronously once admitted, while {@link On} and {@link After} are asynchronous observations.
 * Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface PsdTextureReplaceLifecycleEvent extends TurboismEvent
        permits PsdTextureReplaceLifecycleEvent.Before,
                PsdTextureReplaceLifecycleEvent.BeforeVeto,
                PsdTextureReplaceLifecycleEvent.On,
                PsdTextureReplaceLifecycleEvent.After {

    /**
     * Returns the PSD replacement operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this replacement.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the target raw-image identifier being replaced.
     *
     * @return the target raw-image ID
     */
    RawImageId targetRawImage();

    /**
     * Returns the staged PSD source file name.
     *
     * @return the source file name
     */
    String sourceFileName();

    /** The PSD texture replacement operation identity. */
    enum Operation {
        /** Replacing a model raw image with a staged PSD document. */
        REPLACE_WITH_STAGED_PSD,
        /** Replacing one or more model raw images via PSD re-import. */
        REIMPORT_PSD_REPLACE_RAW_IMAGES
    }

    /**
     * State published synchronously when an admitted staged PSD replacement starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param targetRawImage the target raw-image ID
     * @param sourceFileName the staged PSD file name
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, String modelIdentity, RawImageId targetRawImage, String sourceFileName)
            implements PsdTextureReplaceLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param targetRawImage the target raw-image ID
         * @param sourceFileName the source file name
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetRawImage = Objects.requireNonNull(targetRawImage, "targetRawImage");
            sourceFileName = requireNonBlank(sourceFileName, "sourceFileName");
        }
    }

    /**
     * Synchronous pre-replacement veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.psd-replace.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the staged PSD replacement before
     * parsing or native replacement begins. When vetoed, no {@link Before}, {@link On}, or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements PsdTextureReplaceLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final RawImageId targetRawImage;
        private final String sourceFileName;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param targetRawImage the target raw-image ID
         * @param sourceFileName the staged PSD file name
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final RawImageId targetRawImage,
                final String sourceFileName) {
            this(operation, modelIdentity, targetRawImage, sourceFileName, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final RawImageId targetRawImage,
                final String sourceFileName,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.targetRawImage = Objects.requireNonNull(targetRawImage, "targetRawImage");
            this.sourceFileName = requireNonBlank(sourceFileName, "sourceFileName");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous PSD replacement veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param targetRawImage the target raw-image ID
         * @param sourceFileName the staged PSD file name
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final RawImageId targetRawImage,
                final String sourceFileName) {
            return new Callback(operation, modelIdentity, targetRawImage, sourceFileName);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String modelIdentity() {
            return modelIdentity;
        }

        @Override
        public RawImageId targetRawImage() {
            return targetRawImage;
        }

        @Override
        public String sourceFileName() {
            return sourceFileName;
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
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Operation operation,
                    final String modelIdentity,
                    final RawImageId targetRawImage,
                    final String sourceFileName) {
                event = new BeforeVeto(operation, modelIdentity, targetRawImage, sourceFileName, scope);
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
                            "PSD-replace before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the native PSD replacement succeeded and was observed in the model.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param targetRawImage the original target raw-image ID
     * @param sourceFileName the staged PSD file name
     * @param replacedRawImage the resulting observed raw-image ID when available
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            RawImageId targetRawImage,
            String sourceFileName,
            Optional<RawImageId> replacedRawImage)
            implements PsdTextureReplaceLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param targetRawImage the target raw-image ID
         * @param sourceFileName the source file name
         * @param replacedRawImage the resulting raw-image ID
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetRawImage = Objects.requireNonNull(targetRawImage, "targetRawImage");
            sourceFileName = requireNonBlank(sourceFileName, "sourceFileName");
            replacedRawImage = Objects.requireNonNull(replacedRawImage, "replacedRawImage");
        }
    }

    /**
     * State published after the staged PSD replacement settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param targetRawImage the original target raw-image ID
     * @param sourceFileName the staged PSD file name
     * @param succeeded whether the replacement succeeded
     * @param statusCode the machine-readable replacement status code
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            RawImageId targetRawImage,
            String sourceFileName,
            boolean succeeded,
            String statusCode)
            implements PsdTextureReplaceLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param targetRawImage the target raw-image ID
         * @param sourceFileName the source file name
         * @param succeeded whether the replacement succeeded
         * @param statusCode the status code
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetRawImage = Objects.requireNonNull(targetRawImage, "targetRawImage");
            sourceFileName = requireNonBlank(sourceFileName, "sourceFileName");
            statusCode = requireNonBlank(statusCode, "statusCode");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
