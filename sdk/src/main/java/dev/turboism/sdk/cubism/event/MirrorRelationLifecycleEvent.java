package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one object mirror relation write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ObjectMirrorRelationService} duplicates a mirrored object, runs a full sync,
 * activates or updates a live mirror relation, or changes editor selection targets, so a subscriber
 * holding {@code turboism.cubism.mirror-relation.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write before any host undo transaction, relation
 * registry mutation, or selection change occurs. {@link Before} is published synchronously once
 * admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface MirrorRelationLifecycleEvent extends TurboismEvent
        permits MirrorRelationLifecycleEvent.Before,
                MirrorRelationLifecycleEvent.BeforeVeto,
                MirrorRelationLifecycleEvent.On,
                MirrorRelationLifecycleEvent.After {

    /**
     * Returns the mirror relation write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the owning Cubism model GUID for this operation.
     *
     * @return the non-blank model GUID
     */
    String modelGuid();

    /**
     * Returns the mirror relation identifier when the operation targets a specific relation.
     *
     * @return the relation identifier, empty when not applicable
     */
    Optional<String> relationId();

    /**
     * Returns an optional human-readable detail describing the operation context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The mirror relation write operation identity. */
    enum Operation {
        /** Duplicating one native object into its mirrored counterpart. */
        DUPLICATE_MIRRORED,
        /** Executing a one-shot full synchronization across a mirror relation. */
        SYNC_NOW,
        /** Activating live bidirectional synchronization for a mirror relation. */
        ACTIVATE_RELATION,
        /** Updating configuration of an active mirror relation. */
        UPDATE_RELATION,
        /** Selecting mirror target object GUIDs in the Cubism editor. */
        SELECT_TARGETS
    }

    /**
     * State published synchronously when an admitted mirror relation write operation starts.
     *
     * @param operation the operation that is starting
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, String modelGuid, Optional<String> relationId, Optional<String> detail)
            implements MirrorRelationLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelGuid owning Cubism model GUID
         * @param relationId optional mirror relation identifier
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelGuid = requireNonBlank(modelGuid, "modelGuid");
            relationId = requireNonBlankOptional(relationId, "relationId");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.mirror-relation.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the mirror relation write before
     * any host undo transaction, relation registry update, or selection change begins. When vetoed,
     * no {@link Before}, {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements MirrorRelationLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelGuid;
        private final Optional<String> relationId;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelGuid owning Cubism model GUID
         * @param relationId optional mirror relation identifier
         * @param detail optional operation detail
         */
        public BeforeVeto(
                final Operation operation,
                final String modelGuid,
                final Optional<String> relationId,
                final Optional<String> detail) {
            this(operation, modelGuid, relationId, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelGuid,
                final Optional<String> relationId,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelGuid = requireNonBlank(modelGuid, "modelGuid");
            this.relationId = requireNonBlankOptional(relationId, "relationId");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous mirror relation veto.
         *
         * @param operation the operation that is about to run
         * @param modelGuid owning Cubism model GUID
         * @param relationId optional mirror relation identifier
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelGuid,
                final Optional<String> relationId,
                final Optional<String> detail) {
            return new Callback(operation, modelGuid, relationId, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String modelGuid() {
            return modelGuid;
        }

        @Override
        public Optional<String> relationId() {
            return relationId;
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
                    final String modelGuid,
                    final Optional<String> relationId,
                    final Optional<String> detail) {
                event = new BeforeVeto(operation, modelGuid, relationId, detail, scope);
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
                            "Mirror relation before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the mirror relation write operation took effect.
     *
     * @param operation the operation that ran
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, String modelGuid, Optional<String> relationId, Optional<String> detail)
            implements MirrorRelationLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelGuid owning Cubism model GUID
         * @param relationId optional mirror relation identifier
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelGuid = requireNonBlank(modelGuid, "modelGuid");
            relationId = requireNonBlankOptional(relationId, "relationId");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * State published asynchronously after the mirror relation write operation settled.
     *
     * @param operation the operation that ran
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     * @param succeeded whether the operation committed cleanly
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelGuid,
            Optional<String> relationId,
            Optional<String> detail,
            boolean succeeded)
            implements MirrorRelationLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelGuid owning Cubism model GUID
         * @param relationId optional mirror relation identifier
         * @param detail optional operation detail
         * @param succeeded whether the operation committed cleanly
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelGuid = requireNonBlank(modelGuid, "modelGuid");
            relationId = requireNonBlankOptional(relationId, "relationId");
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
