package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one ordinary keyform single-entry or batch authoring write across
 * Warp Deformers, Rotation Deformers, ArtMeshes, and Parts.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before an ordinary keyform write mutates model state, so a subscriber holding
 * {@code turboism.cubism.model.intercept} may call {@link BeforeVeto#cancel(String)} to reject the
 * mutation before host state is modified. {@link Before} is published synchronously once admitted,
 * while {@link On} and {@link After} are asynchronous observations. Only {@code BeforeVeto} can
 * veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface KeyformEditLifecycleEvent extends TurboismEvent
        permits KeyformEditLifecycleEvent.Before,
                KeyformEditLifecycleEvent.BeforeVeto,
                KeyformEditLifecycleEvent.On,
                KeyformEditLifecycleEvent.After {

    /**
     * Returns the kind of Cubism entity whose ordinary keyform data is being mutated.
     *
     * @return the entity kind
     */
    EntityKind entityKind();

    /**
     * Returns the string identifier of the target entity (deformer ID, ArtMesh ID, or Part ID).
     *
     * @return the target entity ID
     */
    String entityId();

    /**
     * Returns the ordinary keyform write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns a compact coordinate summary when editing a single keyform, or empty for batch
     * keyform writes.
     *
     * @return the optional coordinate summary
     */
    Optional<String> coordinateSummary();

    /**
     * Returns the number of keyform entries targeted by this write ({@code 1} for single-keyform
     * writes, or the batch size for batch writes).
     *
     * @return the non-negative edit count
     */
    int editCount();

    /** The Cubism entity kind targeted by an ordinary keyform write. */
    enum EntityKind {
        /** A Warp Deformer. */
        WARP_DEFORMER,
        /** A Rotation Deformer. */
        ROTATION_DEFORMER,
        /** An ArtMesh (Drawable). */
        ART_MESH,
        /** A Part. */
        PART
    }

    /** The ordinary keyform write operation identity. */
    enum Operation {
        /** Writing vertex or control-point local positions on one or more ordinary keyforms. */
        SET_POSITIONS,
        /** Writing control-point canvas positions on one or more ordinary keyforms. */
        SET_CANVAS_POSITIONS,
        /** Writing draw order on one or more ordinary keyforms. */
        SET_DRAW_ORDER,
        /** Writing opacity on one or more ordinary keyforms. */
        SET_OPACITY,
        /** Writing multiply color on one or more ordinary keyforms. */
        SET_MULTIPLY_COLOR,
        /** Writing screen color on one or more ordinary keyforms. */
        SET_SCREEN_COLOR,
        /** Writing Rotation Deformer forms on one or more ordinary keyforms. */
        SET_FORMS,
        /** Writing full ordinary keyform snapshots in batch. */
        SET_KEYFORMS,
        /** Writing combined ordinary keyform values in batch. */
        SET_VALUES
    }

    /**
     * State published synchronously when an admitted ordinary keyform edit starts.
     *
     * @param entityKind the target entity kind
     * @param entityId the target entity ID
     * @param operation the operation that is starting
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount the number of keyform entries targeted
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            EntityKind entityKind,
            String entityId,
            Operation operation,
            Optional<String> coordinateSummary,
            int editCount)
            implements KeyformEditLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param entityKind the target entity kind
         * @param entityId the target entity ID
         * @param operation the operation
         * @param coordinateSummary optional single-keyform coordinate summary
         * @param editCount the number of keyform entries targeted
         */
        public Before {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            entityId = Objects.requireNonNull(entityId, "entityId");
            operation = Objects.requireNonNull(operation, "operation");
            coordinateSummary = Objects.requireNonNull(coordinateSummary, "coordinateSummary");
            if (editCount < 0) {
                throw new IllegalArgumentException("editCount must be >= 0");
            }
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model.intercept} may call
     * {@link #cancel(String)} inside the callback scope to refuse the ordinary keyform mutation
     * before host state is modified. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements KeyformEditLifecycleEvent, CancellableEvent {

        private final EntityKind entityKind;
        private final String entityId;
        private final Operation operation;
        private final Optional<String> coordinateSummary;
        private final int editCount;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param entityKind the target entity kind
         * @param entityId the target entity ID
         * @param operation the operation that is about to run
         * @param coordinateSummary optional single-keyform coordinate summary
         * @param editCount the number of keyform entries targeted
         */
        public BeforeVeto(
                final EntityKind entityKind,
                final String entityId,
                final Operation operation,
                final Optional<String> coordinateSummary,
                final int editCount) {
            this(entityKind, entityId, operation, coordinateSummary, editCount, null);
        }

        private BeforeVeto(
                final EntityKind entityKind,
                final String entityId,
                final Operation operation,
                final Optional<String> coordinateSummary,
                final int editCount,
                final CallbackScope callbackScope) {
            this.entityKind = Objects.requireNonNull(entityKind, "entityKind");
            this.entityId = Objects.requireNonNull(entityId, "entityId");
            this.operation = Objects.requireNonNull(operation, "operation");
            this.coordinateSummary = Objects.requireNonNull(coordinateSummary, "coordinateSummary");
            if (editCount < 0) {
                throw new IllegalArgumentException("editCount must be >= 0");
            }
            this.editCount = editCount;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous keyform-edit veto.
         *
         * @param entityKind the target entity kind
         * @param entityId the target entity ID
         * @param operation the operation that is about to run
         * @param coordinateSummary optional single-keyform coordinate summary
         * @param editCount the number of keyform entries targeted
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final EntityKind entityKind,
                final String entityId,
                final Operation operation,
                final Optional<String> coordinateSummary,
                final int editCount) {
            return new Callback(entityKind, entityId, operation, coordinateSummary, editCount);
        }

        @Override
        public EntityKind entityKind() {
            return entityKind;
        }

        @Override
        public String entityId() {
            return entityId;
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> coordinateSummary() {
            return coordinateSummary;
        }

        @Override
        public int editCount() {
            return editCount;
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
                    final EntityKind entityKind,
                    final String entityId,
                    final Operation operation,
                    final Optional<String> coordinateSummary,
                    final int editCount) {
                event = new BeforeVeto(entityKind, entityId, operation, coordinateSummary, editCount, scope);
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
                            "Keyform-edit before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the ordinary keyform edit took effect.
     *
     * @param entityKind the target entity kind
     * @param entityId the target entity ID
     * @param operation the operation that ran
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount the number of keyform entries targeted
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            EntityKind entityKind,
            String entityId,
            Operation operation,
            Optional<String> coordinateSummary,
            int editCount)
            implements KeyformEditLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param entityKind the target entity kind
         * @param entityId the target entity ID
         * @param operation the operation
         * @param coordinateSummary optional single-keyform coordinate summary
         * @param editCount the number of keyform entries targeted
         */
        public On {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            entityId = Objects.requireNonNull(entityId, "entityId");
            operation = Objects.requireNonNull(operation, "operation");
            coordinateSummary = Objects.requireNonNull(coordinateSummary, "coordinateSummary");
            if (editCount < 0) {
                throw new IllegalArgumentException("editCount must be >= 0");
            }
        }
    }

    /**
     * State published after the ordinary keyform edit settled.
     *
     * @param entityKind the target entity kind
     * @param entityId the target entity ID
     * @param operation the operation that ran
     * @param coordinateSummary optional single-keyform coordinate summary
     * @param editCount the number of keyform entries targeted
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            EntityKind entityKind,
            String entityId,
            Operation operation,
            Optional<String> coordinateSummary,
            int editCount,
            boolean succeeded)
            implements KeyformEditLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param entityKind the target entity kind
         * @param entityId the target entity ID
         * @param operation the operation
         * @param coordinateSummary optional single-keyform coordinate summary
         * @param editCount the number of keyform entries targeted
         * @param succeeded whether the operation completed successfully
         */
        public After {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            entityId = Objects.requireNonNull(entityId, "entityId");
            operation = Objects.requireNonNull(operation, "operation");
            coordinateSummary = Objects.requireNonNull(coordinateSummary, "coordinateSummary");
            if (editCount < 0) {
                throw new IllegalArgumentException("editCount must be >= 0");
            }
        }
    }
}
