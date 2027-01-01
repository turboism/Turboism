package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one model-object structural mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ModelObjectService} or direct {@code CubismModel} structural write boundaries
 * perform a create, delete, rename, reparent, delete-and-reflect-to-children, ID update,
 * clip-mask replacement, or draw-order shift mutation, so a
 * subscriber holding {@code turboism.cubism.model-object.intercept} may call
 * {@link BeforeVeto#cancel(String)} to refuse the operation before the model tree is mutated.
 * {@link Before} is published synchronously once the operation is admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ModelObjectLifecycleEvent extends TurboismEvent
        permits ModelObjectLifecycleEvent.Before,
                ModelObjectLifecycleEvent.BeforeVeto,
                ModelObjectLifecycleEvent.On,
                ModelObjectLifecycleEvent.After {

    /**
     * Returns the model-object structural operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the kind of model object affected by this operation.
     *
     * @return the object kind
     */
    ModelObjectKind kind();

    /**
     * Returns the target model object reference when known.
     *
     * @return the target reference, empty before creation assigns an ID
     */
    Optional<ModelObjectReference> target();

    /**
     * Returns the parent object reference associated with create or reparent operations.
     *
     * @return the parent reference, empty when not applicable
     */
    Optional<ModelObjectReference> parent();

    /**
     * Returns the delete policy associated with delete operations.
     *
     * @return the delete policy, empty for non-delete operations
     */
    Optional<ModelObjectDeletePolicy> deletePolicy();

    /** The model-object structural operation identity. */
    enum Operation {
        /** A new model object is being created. */
        CREATE,
        /** An existing model object is being deleted. */
        DELETE,
        /** An existing model object is being renamed. */
        RENAME,
        /** An existing model object is being reparented. */
        REPARENT,
        /** An existing deformer is being deleted while reflecting its deformation to children. */
        DELETE_AND_REFLECT_TO_CHILDREN,
        /** An existing model object's identifier is being changed. */
        SET_ID,
        /** Clipping masks on one or more ArtMeshes are being replaced in batch. */
        REPLACE_CLIP_MASKS,
        /** Draw orders on one or more ArtMeshes are being shifted in batch. */
        SHIFT_DRAW_ORDERS
    }

    /**
     * State published synchronously when an admitted model-object operation starts.
     *
     * @param operation the operation that is starting
     * @param kind the affected model object kind
     * @param target the target reference, empty prior to creation
     * @param parent the parent reference when creating or reparenting
     * @param deletePolicy the delete policy when deleting
     * @param requestedName the requested name when creating or renaming
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            Optional<String> requestedName)
            implements ModelObjectLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param kind the object kind
         * @param target the target reference
         * @param parent the parent reference
         * @param deletePolicy the delete policy
         * @param requestedName the requested name
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
            target = Objects.requireNonNull(target, "target");
            parent = Objects.requireNonNull(parent, "parent");
            deletePolicy = Objects.requireNonNull(deletePolicy, "deletePolicy");
            requestedName = Objects.requireNonNull(requestedName, "requestedName");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model-object.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the structural write before the
     * model is mutated. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is
     * published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelObjectLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final ModelObjectKind kind;
        private final Optional<ModelObjectReference> target;
        private final Optional<ModelObjectReference> parent;
        private final Optional<ModelObjectDeletePolicy> deletePolicy;
        private final Optional<String> requestedName;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param kind the affected model object kind
         * @param target the target reference, empty prior to creation
         * @param parent the parent reference when creating or reparenting
         * @param deletePolicy the delete policy when deleting
         * @param requestedName the requested name when creating or renaming
         */
        public BeforeVeto(
                final Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> requestedName) {
            this(operation, kind, target, parent, deletePolicy, requestedName, null);
        }

        private BeforeVeto(
                final Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> requestedName,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.target = Objects.requireNonNull(target, "target");
            this.parent = Objects.requireNonNull(parent, "parent");
            this.deletePolicy = Objects.requireNonNull(deletePolicy, "deletePolicy");
            this.requestedName = Objects.requireNonNull(requestedName, "requestedName");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous model-object veto.
         *
         * @param operation the operation that is about to run
         * @param kind the affected model object kind
         * @param target the target reference, empty prior to creation
         * @param parent the parent reference when creating or reparenting
         * @param deletePolicy the delete policy when deleting
         * @param requestedName the requested name when creating or renaming
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> requestedName) {
            return new Callback(operation, kind, target, parent, deletePolicy, requestedName);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public ModelObjectKind kind() {
            return kind;
        }

        @Override
        public Optional<ModelObjectReference> target() {
            return target;
        }

        @Override
        public Optional<ModelObjectReference> parent() {
            return parent;
        }

        @Override
        public Optional<ModelObjectDeletePolicy> deletePolicy() {
            return deletePolicy;
        }

        /**
         * Returns the requested name for create or rename operations.
         *
         * @return the requested name, empty when not applicable
         */
        public Optional<String> requestedName() {
            return requestedName;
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
                    final ModelObjectKind kind,
                    final Optional<ModelObjectReference> target,
                    final Optional<ModelObjectReference> parent,
                    final Optional<ModelObjectDeletePolicy> deletePolicy,
                    final Optional<String> requestedName) {
                event = new BeforeVeto(operation, kind, target, parent, deletePolicy, requestedName, scope);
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
                            "Model-object before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the model-object structural operation took effect.
     *
     * @param operation the operation that ran
     * @param kind the affected model object kind
     * @param target the target reference (including the newly created ID for create operations)
     * @param parent the parent reference when applicable
     * @param deletePolicy the delete policy when deleting
     * @param resultSummary concise summary of the applied change
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            Optional<String> resultSummary)
            implements ModelObjectLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param kind the object kind
         * @param target the target reference
         * @param parent the parent reference
         * @param deletePolicy the delete policy
         * @param resultSummary the result summary
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
            target = Objects.requireNonNull(target, "target");
            parent = Objects.requireNonNull(parent, "parent");
            deletePolicy = Objects.requireNonNull(deletePolicy, "deletePolicy");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }

    /**
     * State published after the model-object structural operation settled.
     *
     * @param operation the operation that ran
     * @param kind the affected model object kind
     * @param target the target reference when known
     * @param parent the parent reference when applicable
     * @param deletePolicy the delete policy when deleting
     * @param succeeded whether the operation reached its requested result
     * @param resultSummary concise outcome or failure summary
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            boolean succeeded,
            Optional<String> resultSummary)
            implements ModelObjectLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param kind the object kind
         * @param target the target reference
         * @param parent the parent reference
         * @param deletePolicy the delete policy
         * @param succeeded whether the operation succeeded
         * @param resultSummary the result summary
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
            target = Objects.requireNonNull(target, "target");
            parent = Objects.requireNonNull(parent, "parent");
            deletePolicy = Objects.requireNonNull(deletePolicy, "deletePolicy");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }
}
