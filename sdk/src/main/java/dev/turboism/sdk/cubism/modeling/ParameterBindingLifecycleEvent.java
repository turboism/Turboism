package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one parameter-binding or batch-binding mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a parameter binding, binding point, interpolation, inversion, or transfer mutation begins,
 * so a subscriber holding {@code turboism.cubism.parameter-binding.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the mutation before host state is modified.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 *
 * <p>When a binding mutation joins an ambient {@code AuthoringTransaction}, {@link On} and
 * {@link After} ({@code succeeded == true}) reflect completion of that individual binding
 * contribution inside the transaction. If the enclosing transaction subsequently rolls back,
 * subscribers observe the rollback through {@code AuthoringTransactionLifecycleEvent.After}.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ParameterBindingLifecycleEvent extends TurboismEvent
        permits ParameterBindingLifecycleEvent.Before,
                ParameterBindingLifecycleEvent.BeforeVeto,
                ParameterBindingLifecycleEvent.On,
                ParameterBindingLifecycleEvent.After {

    /**
     * Returns the parameter-binding operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this mutation.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the strongly-typed parameter identifiers affected by this mutation.
     *
     * <p>For single-parameter binding operations this contains {@code [parameterId]}. For
     * {@link Operation#SET_INTERPOLATIONS_BATCH} this contains all requested parameter IDs. For
     * transfer operations this contains {@code [sourceParameterId]} while the destination parameter
     * is reported via {@link #targetParameterId()}. For {@link Operation#INVERT_BINDINGS} this may
     * be empty when inverting all bound parameters across the selected targets.</p>
     *
     * @return immutable list of affected parameter IDs
     */
    List<ParameterId> parameterIds();

    /**
     * Returns the binding targets affected by this mutation.
     *
     * @return immutable list of affected binding targets
     */
    List<ParameterBindingTarget> targets();

    /**
     * Returns the destination parameter identifier for transfer operations.
     *
     * @return the destination parameter ID, empty when not applicable
     */
    Optional<ParameterId> targetParameterId();

    /**
     * Returns the binding point identifier for point creation, move, or deletion operations.
     *
     * @return the binding point ID, empty when not applicable
     */
    Optional<ParameterBindingPointId> pointId();

    /**
     * Returns whether a transfer operation inverts bindings after transferring them.
     *
     * @return whether bindings are inverted after transfer, empty for non-transfer operations
     */
    Optional<Boolean> invertAfterTransfer();

    /** The parameter-binding write operation identity. */
    enum Operation {
        /** Updating interpolation settings for one parameter binding on a target. */
        SET_INTERPOLATION,
        /** Binding a target to a parameter using explicit binding points. */
        BIND,
        /** Binding a target to a parameter using raw keyform values. */
        BIND_VALUES,
        /** Creating a single binding point on an existing parameter binding. */
        CREATE_POINT,
        /** Moving an existing binding point to a new parameter value. */
        MOVE_POINT,
        /** Deleting a single binding point from an existing parameter binding. */
        DELETE_POINT,
        /** Unbinding a target from a parameter. */
        UNBIND,
        /** Updating interpolation settings for multiple parameters on a target in one batch. */
        SET_INTERPOLATIONS_BATCH,
        /** Inverting bound parameter keyforms across one or more targets. */
        INVERT_BINDINGS,
        /** Transferring parameter bindings between parameters across one or more targets. */
        TRANSFER_BINDINGS,
        /** Transferring and range-clamping parameter bindings across one or more targets. */
        TRANSFER_BINDINGS_CLAMPED,
        /** Transferring and range-clamping morph target bindings across one or more targets. */
        TRANSFER_MORPH_BINDINGS_CLAMPED
    }

    /**
     * State published synchronously when an admitted parameter-binding operation starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param targets the affected binding targets
     * @param targetParameterId the destination parameter ID when applicable
     * @param pointId the affected binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            List<ParameterBindingTarget> targets,
            Optional<ParameterId> targetParameterId,
            Optional<ParameterBindingPointId> pointId,
            Optional<Boolean> invertAfterTransfer)
            implements ParameterBindingLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param targets the affected binding targets
         * @param targetParameterId the destination parameter ID
         * @param pointId the binding point ID
         * @param invertAfterTransfer whether transfer inverts after transferring
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            targetParameterId = Objects.requireNonNull(targetParameterId, "targetParameterId");
            pointId = Objects.requireNonNull(pointId, "pointId");
            invertAfterTransfer = Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.parameter-binding.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the parameter-binding edit
     * before the host transaction runs. When vetoed, no {@link Before}, {@link On}, or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ParameterBindingLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final List<ParameterId> parameterIds;
        private final List<ParameterBindingTarget> targets;
        private final Optional<ParameterId> targetParameterId;
        private final Optional<ParameterBindingPointId> pointId;
        private final Optional<Boolean> invertAfterTransfer;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param parameterIds the affected parameter IDs
         * @param targets the affected binding targets
         * @param targetParameterId the destination parameter ID when applicable
         * @param pointId the affected binding point ID when applicable
         * @param invertAfterTransfer whether transfer inverts after transferring when applicable
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final List<ParameterBindingTarget> targets,
                final Optional<ParameterId> targetParameterId,
                final Optional<ParameterBindingPointId> pointId,
                final Optional<Boolean> invertAfterTransfer) {
            this(
                    operation,
                    modelIdentity,
                    parameterIds,
                    targets,
                    targetParameterId,
                    pointId,
                    invertAfterTransfer,
                    null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final List<ParameterBindingTarget> targets,
                final Optional<ParameterId> targetParameterId,
                final Optional<ParameterBindingPointId> pointId,
                final Optional<Boolean> invertAfterTransfer,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            this.targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            this.targetParameterId = Objects.requireNonNull(targetParameterId, "targetParameterId");
            this.pointId = Objects.requireNonNull(pointId, "pointId");
            this.invertAfterTransfer = Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous parameter-binding veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param parameterIds the affected parameter IDs
         * @param targets the affected binding targets
         * @param targetParameterId the destination parameter ID when applicable
         * @param pointId the affected binding point ID when applicable
         * @param invertAfterTransfer whether transfer inverts after transferring when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final List<ParameterBindingTarget> targets,
                final Optional<ParameterId> targetParameterId,
                final Optional<ParameterBindingPointId> pointId,
                final Optional<Boolean> invertAfterTransfer) {
            return new Callback(
                    operation, modelIdentity, parameterIds, targets, targetParameterId, pointId, invertAfterTransfer);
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
        public List<ParameterId> parameterIds() {
            return parameterIds;
        }

        @Override
        public List<ParameterBindingTarget> targets() {
            return targets;
        }

        @Override
        public Optional<ParameterId> targetParameterId() {
            return targetParameterId;
        }

        @Override
        public Optional<ParameterBindingPointId> pointId() {
            return pointId;
        }

        @Override
        public Optional<Boolean> invertAfterTransfer() {
            return invertAfterTransfer;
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
                    final List<ParameterId> parameterIds,
                    final List<ParameterBindingTarget> targets,
                    final Optional<ParameterId> targetParameterId,
                    final Optional<ParameterBindingPointId> pointId,
                    final Optional<Boolean> invertAfterTransfer) {
                event = new BeforeVeto(
                        operation,
                        modelIdentity,
                        parameterIds,
                        targets,
                        targetParameterId,
                        pointId,
                        invertAfterTransfer,
                        scope);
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
                            "Parameter-binding before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the parameter-binding mutation took effect.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param targets the affected binding targets
     * @param targetParameterId the destination parameter ID when applicable
     * @param pointId the affected binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            List<ParameterBindingTarget> targets,
            Optional<ParameterId> targetParameterId,
            Optional<ParameterBindingPointId> pointId,
            Optional<Boolean> invertAfterTransfer)
            implements ParameterBindingLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param targets the affected binding targets
         * @param targetParameterId the destination parameter ID
         * @param pointId the binding point ID
         * @param invertAfterTransfer whether transfer inverts after transferring
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            targetParameterId = Objects.requireNonNull(targetParameterId, "targetParameterId");
            pointId = Objects.requireNonNull(pointId, "pointId");
            invertAfterTransfer = Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer");
        }
    }

    /**
     * State published asynchronously after the parameter-binding operation settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param targets the affected binding targets
     * @param targetParameterId the destination parameter ID when applicable
     * @param pointId the affected binding point ID when applicable
     * @param invertAfterTransfer whether transfer inverts after transferring when applicable
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            List<ParameterBindingTarget> targets,
            Optional<ParameterId> targetParameterId,
            Optional<ParameterBindingPointId> pointId,
            Optional<Boolean> invertAfterTransfer,
            boolean succeeded)
            implements ParameterBindingLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param targets the affected binding targets
         * @param targetParameterId the destination parameter ID
         * @param pointId the binding point ID
         * @param invertAfterTransfer whether transfer inverts after transferring
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            targetParameterId = Objects.requireNonNull(targetParameterId, "targetParameterId");
            pointId = Objects.requireNonNull(pointId, "pointId");
            invertAfterTransfer = Objects.requireNonNull(invertAfterTransfer, "invertAfterTransfer");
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
