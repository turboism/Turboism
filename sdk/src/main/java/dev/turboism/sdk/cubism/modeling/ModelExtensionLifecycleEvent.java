package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one modeling extension write operation ({@code AutoYure},
 * {@code Rotate3D}, or {@code AutoFace}).
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a modeling extension mutation begins on the host model, so a subscriber holding
 * {@code turboism.cubism.model-extension.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the write before any host state mutation occurs. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ModelExtensionLifecycleEvent extends TurboismEvent
        permits ModelExtensionLifecycleEvent.Before,
                ModelExtensionLifecycleEvent.BeforeVeto,
                ModelExtensionLifecycleEvent.On,
                ModelExtensionLifecycleEvent.After {

    /**
     * Returns the modeling extension write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this write.
     *
     * @return the non-blank model identity
     */
    String modelIdentity();

    /**
     * Returns the modeling extension family this write belongs to.
     *
     * @return the extension kind
     */
    ExtensionKind extensionKind();

    /**
     * Returns the optional target object or binding identifier for this operation.
     *
     * @return the target identifier, empty when model-wide
     */
    Optional<String> targetId();

    /**
     * Returns an optional human-readable detail describing the extension write context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The modeling extension family identity. */
    enum ExtensionKind {
        /** Auto Sway ({@code AutoYure}) extension. */
        AUTO_YURE,
        /** Apply 3D Rotation ({@code Rotate3D}) extension. */
        ROTATE_3D,
        /** Auto Facial Motion ({@code AutoFace}) extension. */
        AUTO_FACE
    }

    /** The modeling extension write operation identity. */
    enum Operation {
        /** Applying or updating an Auto Sway binding. */
        APPLY_AUTO_YURE_BINDING,
        /** Removing an Auto Sway binding. */
        REMOVE_AUTO_YURE_BINDING,
        /** Applying or updating a 3D Rotation binding. */
        APPLY_ROTATE3D_BINDING,
        /** Removing a 3D Rotation binding. */
        REMOVE_ROTATE3D_BINDING,
        /** Generating facial deformers via AutoFace. */
        GENERATE_AUTO_FACE_DEFORMERS,
        /** Generating facial motion via AutoFace. */
        GENERATE_AUTO_FACE_MOTION,
        /** Adjusting AutoFace motion strength sliders. */
        ADJUST_AUTO_FACE_MOTION_SLIDERS
    }

    /**
     * State published synchronously when an admitted modeling extension write starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param extensionKind the modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            ExtensionKind extensionKind,
            Optional<String> targetId,
            Optional<String> detail)
            implements ModelExtensionLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param extensionKind the modeling extension family
         * @param targetId optional target object or binding identifier
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            extensionKind = Objects.requireNonNull(extensionKind, "extensionKind");
            targetId = requireNonBlankOptional(targetId, "targetId");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model-extension.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the modeling extension write
     * before any host mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelExtensionLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final ExtensionKind extensionKind;
        private final Optional<String> targetId;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param extensionKind the modeling extension family
         * @param targetId optional target object or binding identifier
         * @param detail optional operation detail
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ExtensionKind extensionKind,
                final Optional<String> targetId,
                final Optional<String> detail) {
            this(operation, modelIdentity, extensionKind, targetId, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ExtensionKind extensionKind,
                final Optional<String> targetId,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.extensionKind = Objects.requireNonNull(extensionKind, "extensionKind");
            this.targetId = requireNonBlankOptional(targetId, "targetId");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous modeling extension veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param extensionKind the modeling extension family
         * @param targetId optional target object or binding identifier
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final ExtensionKind extensionKind,
                final Optional<String> targetId,
                final Optional<String> detail) {
            return new Callback(operation, modelIdentity, extensionKind, targetId, detail);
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
        public ExtensionKind extensionKind() {
            return extensionKind;
        }

        @Override
        public Optional<String> targetId() {
            return targetId;
        }

        @Override
        public Optional<String> detail() {
            return detail;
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
                    final ExtensionKind extensionKind,
                    final Optional<String> targetId,
                    final Optional<String> detail) {
                event = new BeforeVeto(operation, modelIdentity, extensionKind, targetId, detail, scope);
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
                            "Model extension before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the modeling extension write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param extensionKind the modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            ExtensionKind extensionKind,
            Optional<String> targetId,
            Optional<String> detail)
            implements ModelExtensionLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param extensionKind the modeling extension family
         * @param targetId optional target object or binding identifier
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            extensionKind = Objects.requireNonNull(extensionKind, "extensionKind");
            targetId = requireNonBlankOptional(targetId, "targetId");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the modeling extension write settles.
     *
     * @param operation the operation that settled
     * @param modelIdentity the target model identity
     * @param extensionKind the modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            ExtensionKind extensionKind,
            Optional<String> targetId,
            Optional<String> detail,
            boolean succeeded)
            implements ModelExtensionLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param extensionKind the modeling extension family
         * @param targetId optional target object or binding identifier
         * @param detail optional operation detail
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            extensionKind = Objects.requireNonNull(extensionKind, "extensionKind");
            targetId = requireNonBlankOptional(targetId, "targetId");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
