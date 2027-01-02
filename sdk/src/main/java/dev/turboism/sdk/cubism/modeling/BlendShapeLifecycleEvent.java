package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one BlendShape write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a {@code BlendShapeOperations} write modifies host morph bindings, keyforms, edit-base
 * parameters, weight limits, or interpolation settings, so a subscriber holding
 * {@code turboism.cubism.blend-shape.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the write before any host state mutation occurs. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface BlendShapeLifecycleEvent extends TurboismEvent
        permits BlendShapeLifecycleEvent.Before,
                BlendShapeLifecycleEvent.BeforeVeto,
                BlendShapeLifecycleEvent.On,
                BlendShapeLifecycleEvent.After {

    /**
     * Returns the BlendShape write operation this state describes.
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
     * Returns the parameter-binding target affected by this BlendShape operation.
     *
     * @return the parameter-binding target
     */
    ParameterBindingTarget target();

    /**
     * Returns the BlendShape parameter identifier.
     *
     * @return the parameter identifier
     */
    ParameterId parameterId();

    /**
     * Returns the target keyframe value when the operation addresses a specific keyform.
     *
     * @return the keyframe value, empty for binding-wide operations
     */
    Optional<Float> key();

    /** The BlendShape write operation identity. */
    enum Operation {
        /** Binding BlendShape keys to a target. */
        BIND,
        /** Unbinding all BlendShape keys for a parameter from a target. */
        UNBIND,
        /** Deleting a single BlendShape key. */
        DELETE_KEY,
        /** Moving a BlendShape key to a new parameter value. */
        MOVE_KEY,
        /** Writing BlendShape keyform geometry. */
        WRITE_GEOMETRY,
        /** Writing BlendShape keyform opacity. */
        WRITE_OPACITY,
        /** Writing BlendShape keyform draw order. */
        WRITE_DRAW_ORDER,
        /** Writing BlendShape keyform multiply color. */
        WRITE_MULTIPLY_COLOR,
        /** Writing BlendShape keyform screen color. */
        WRITE_SCREEN_COLOR,
        /** Writing BlendShape keyform glue intensity. */
        WRITE_GLUE_INTENSITY,
        /** Capturing edit-base parameters for a BlendShape key. */
        CAPTURE_EDIT_BASE_PARAMETERS,
        /** Writing edit-base parameters for a BlendShape key. */
        WRITE_EDIT_BASE_PARAMETERS,
        /** Clearing edit-base parameters for a BlendShape key. */
        CLEAR_EDIT_BASE_PARAMETERS,
        /** Updating BlendShape weight limits. */
        SET_WEIGHT_LIMITS,
        /** Setting BlendShape extended interpolation settings. */
        SET_INTERPOLATION,
        /** Removing BlendShape extended interpolation settings. */
        REMOVE_INTERPOLATION,
        /** Baking BlendShape extended interpolation. */
        BAKE_EXTENDED_INTERPOLATION
    }

    /**
     * State published synchronously when an admitted BlendShape write starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param target the parameter-binding target
     * @param parameterId the BlendShape parameter identifier
     * @param key optional keyframe value
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            ParameterBindingTarget target,
            ParameterId parameterId,
            Optional<Float> key)
            implements BlendShapeLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param target the parameter-binding target
         * @param parameterId the BlendShape parameter identifier
         * @param key optional keyframe value
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            target = Objects.requireNonNull(target, "target");
            parameterId = Objects.requireNonNull(parameterId, "parameterId");
            key = requireFiniteOptional(key, "key");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.blend-shape.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the BlendShape write before any
     * host mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is
     * published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements BlendShapeLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final ParameterBindingTarget target;
        private final ParameterId parameterId;
        private final Optional<Float> key;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param target the parameter-binding target
         * @param parameterId the BlendShape parameter identifier
         * @param key optional keyframe value
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ParameterBindingTarget target,
                final ParameterId parameterId,
                final Optional<Float> key) {
            this(operation, modelIdentity, target, parameterId, key, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ParameterBindingTarget target,
                final ParameterId parameterId,
                final Optional<Float> key,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.target = Objects.requireNonNull(target, "target");
            this.parameterId = Objects.requireNonNull(parameterId, "parameterId");
            this.key = requireFiniteOptional(key, "key");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous BlendShape veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param target the parameter-binding target
         * @param parameterId the BlendShape parameter identifier
         * @param key optional keyframe value
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final ParameterBindingTarget target,
                final ParameterId parameterId,
                final Optional<Float> key) {
            return new Callback(operation, modelIdentity, target, parameterId, key);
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
        public ParameterBindingTarget target() {
            return target;
        }

        @Override
        public ParameterId parameterId() {
            return parameterId;
        }

        @Override
        public Optional<Float> key() {
            return key;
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
                    final ParameterBindingTarget target,
                    final ParameterId parameterId,
                    final Optional<Float> key) {
                event = new BeforeVeto(operation, modelIdentity, target, parameterId, key, scope);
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
                            "BlendShape before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the BlendShape write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param target the parameter-binding target
     * @param parameterId the BlendShape parameter identifier
     * @param key optional keyframe value
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            ParameterBindingTarget target,
            ParameterId parameterId,
            Optional<Float> key)
            implements BlendShapeLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param target the parameter-binding target
         * @param parameterId the BlendShape parameter identifier
         * @param key optional keyframe value
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            target = Objects.requireNonNull(target, "target");
            parameterId = Objects.requireNonNull(parameterId, "parameterId");
            key = requireFiniteOptional(key, "key");
        }
    }

    /**
     * Terminal state published asynchronously once the BlendShape write settles.
     *
     * @param operation the operation that settled
     * @param modelIdentity the target model identity
     * @param target the parameter-binding target
     * @param parameterId the BlendShape parameter identifier
     * @param key optional keyframe value
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            ParameterBindingTarget target,
            ParameterId parameterId,
            Optional<Float> key,
            boolean succeeded)
            implements BlendShapeLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param target the parameter-binding target
         * @param parameterId the BlendShape parameter identifier
         * @param key optional keyframe value
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            target = Objects.requireNonNull(target, "target");
            parameterId = Objects.requireNonNull(parameterId, "parameterId");
            key = requireFiniteOptional(key, "key");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Optional<Float> requireFiniteOptional(final Optional<Float> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && !Float.isFinite(value.get())) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }
}
