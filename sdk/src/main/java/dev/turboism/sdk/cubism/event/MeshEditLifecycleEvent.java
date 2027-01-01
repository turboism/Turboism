package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one direct mesh-topology authoring operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code MeshEditService}, direct {@code Drawable} mesh operations, or parameterized
 * modeling mesh commands mutate mesh topology, so a subscriber holding
 * {@code turboism.cubism.mesh-edit.intercept} may call {@link BeforeVeto#cancel(String)}
 * to reject the topology change. {@link Before} is published synchronously once admitted, while
 * {@link On} and {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface MeshEditLifecycleEvent extends TurboismEvent
        permits MeshEditLifecycleEvent.Before,
                MeshEditLifecycleEvent.BeforeVeto,
                MeshEditLifecycleEvent.On,
                MeshEditLifecycleEvent.After {

    /**
     * Returns the direct mesh-edit operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the number of points or edges requested by the caller for point/edge edits, or
     * {@code 1} for whole-mesh operations ({@link Operation#RESIZE_WITH_SCALE},
     * {@link Operation#FIT_CONTOUR}, {@link Operation#AUTO_CONNECT}, {@link Operation#RESET_MESH},
     * and {@link Operation#GENERATE_MESH}).
     *
     * @return the requested item count, or {@code 1} for whole-mesh operations
     */
    int requestedCount();

    /** The direct mesh-edit operation identity. */
    enum Operation {
        /** Adding vertices to the active mesh. */
        ADD_POINTS,
        /** Deleting vertices from the active mesh. */
        DELETE_POINTS,
        /** Moving vertices in the active mesh. */
        MOVE_POINTS,
        /** Adding edges to the active mesh. */
        ADD_EDGES,
        /** Deleting edges from the active mesh. */
        DELETE_EDGES,
        /** Resizing one or more ArtMeshes with an explicit scale and anchor. */
        RESIZE_WITH_SCALE,
        /** Fitting an ArtMesh mesh to its image contour. */
        FIT_CONTOUR,
        /** Auto-connecting an ArtMesh mesh topology. */
        AUTO_CONNECT,
        /** Resetting an ArtMesh mesh topology to its default state. */
        RESET_MESH,
        /** Auto-generating mesh topology for selected ArtMeshes. */
        GENERATE_MESH,
        /** Batch-rewriting keyform draw orders for selected or all ArtMeshes. */
        CHANGE_DRAW_ORDER
    }

    /**
     * State published synchronously when an admitted mesh-edit operation starts.
     *
     * @param operation the operation that is starting
     * @param requestedCount the number of requested points or edges, or {@code 1} for whole-mesh operations
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, int requestedCount) implements MeshEditLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param requestedCount the requested count
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            if (requestedCount < 0) {
                throw new IllegalArgumentException("requestedCount must be >= 0");
            }
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.mesh-edit.intercept} may call
     * {@link #cancel(String)} inside the callback scope to refuse the direct mesh edit before the
     * host Undo group opens. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is
     * published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements MeshEditLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final int requestedCount;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param requestedCount the number of requested points or edges, or {@code 1} for whole-mesh operations
         */
        public BeforeVeto(final Operation operation, final int requestedCount) {
            this(operation, requestedCount, null);
        }

        private BeforeVeto(final Operation operation, final int requestedCount, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            if (requestedCount < 0) {
                throw new IllegalArgumentException("requestedCount must be >= 0");
            }
            this.requestedCount = requestedCount;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous mesh-edit veto.
         *
         * @param operation the operation that is about to run
         * @param requestedCount the number of requested points or edges
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final int requestedCount) {
            return new Callback(operation, requestedCount);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public int requestedCount() {
            return requestedCount;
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

            private Callback(final Operation operation, final int requestedCount) {
                event = new BeforeVeto(operation, requestedCount, scope);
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
                            "Mesh-edit before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the mesh-edit operation committed its host Undo group.
     *
     * @param operation the operation that ran
     * @param requestedCount the number of requested points or edges, or {@code 1} for whole-mesh operations
     * @param partiallyApplied whether some requested items were rejected while others applied
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, int requestedCount, boolean partiallyApplied) implements MeshEditLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param requestedCount the requested count
         * @param partiallyApplied whether the edit was partially applied
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            if (requestedCount < 0) {
                throw new IllegalArgumentException("requestedCount must be >= 0");
            }
        }
    }

    /**
     * State published after the mesh-edit operation settled.
     *
     * @param operation the operation that ran
     * @param requestedCount the number of requested points or edges, or {@code 1} for whole-mesh operations
     * @param succeeded whether the operation applied (fully or partially) without refusal
     * @param partiallyApplied whether the edit was partially applied
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, int requestedCount, boolean succeeded, boolean partiallyApplied)
            implements MeshEditLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param requestedCount the requested count
         * @param succeeded whether the operation succeeded
         * @param partiallyApplied whether the edit was partially applied
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            if (requestedCount < 0) {
                throw new IllegalArgumentException("requestedCount must be >= 0");
            }
        }
    }
}
