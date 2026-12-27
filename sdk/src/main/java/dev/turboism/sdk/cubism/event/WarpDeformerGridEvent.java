package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Warp Deformer grid replacement event family. */
@CubismEditor
public sealed interface WarpDeformerGridEvent extends TurboismEvent
        permits WarpDeformerGridEvent.Before, WarpDeformerGridEvent.On, WarpDeformerGridEvent.After {

    /**
     * Returns the detached Warp Deformer projection participating in the operation.
     *
     * @return the deformer
     */
    WarpDeformer deformer();

    /** Synchronous state published before the host grid replacement. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements WarpDeformerGridEvent, CancellableEvent {
        private final WarpDeformer deformer;
        private final WarpGrid requestedGrid;
        private final CallbackScope callbackScope;
        private WarpGrid grid;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformer the deformer
         * @param requestedGrid the requested grid
         * @param grid the grid
         */
        public Before(final WarpDeformer deformer, final WarpGrid requestedGrid, final WarpGrid grid) {
            this(deformer, requestedGrid, grid, null);
        }

        private Before(
                final WarpDeformer deformer,
                final WarpGrid requestedGrid,
                final WarpGrid grid,
                final CallbackScope callbackScope) {
            this.deformer = Objects.requireNonNull(deformer, "deformer");
            this.requestedGrid = Objects.requireNonNull(requestedGrid, "requestedGrid");
            this.grid = Objects.requireNonNull(grid, "grid");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted grid edit.
         *
         * @param deformer the deformer
         * @param requestedGrid the requested grid
         * @param grid the grid
         * @return the open callback
         */
        public static Callback openCallback(
                final WarpDeformer deformer, final WarpGrid requestedGrid, final WarpGrid grid) {
            return new Callback(deformer, requestedGrid, grid);
        }

        @Override
        public WarpDeformer deformer() {
            return deformer;
        }
        /**
         * Returns the grid value originally requested by the write call.
         *
         * @return the requested grid
         */
        public WarpGrid requestedGrid() {
            return requestedGrid;
        }
        /**
         * Returns the candidate grid value that will be applied.
         *
         * @return the grid
         */
        public WarpGrid grid() {
            return grid;
        }

        /**
         * Replaces the candidate grid value for the current callback.
         *
         * @param grid the grid
         */
        public void setGrid(final WarpGrid grid) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.grid = Objects.requireNonNull(grid, "grid");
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
        @CubismEditor
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final Before event;

            private Callback(final WarpDeformer deformer, final WarpGrid requestedGrid, final WarpGrid grid) {
                event = new Before(deformer, requestedGrid, grid, scope);
            }

            /**
             * Returns the mutable event while this callback scope remains open.
             *
             * @return the event
             */
            public Before event() {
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
                    throw new IllegalStateException("Warp grid before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful grid replacement that changed the value.
     *
     * @param deformer the deformer
     * @param oldGrid the old grid
     * @param newGrid the new grid
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(WarpDeformer deformer, WarpGrid oldGrid, WarpGrid newGrid) implements WarpDeformerGridEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformer the deformer
         * @param oldGrid the old grid
         * @param newGrid the new grid
         */
        public On {
            deformer = Objects.requireNonNull(deformer, "deformer");
            oldGrid = Objects.requireNonNull(oldGrid, "oldGrid");
            newGrid = Objects.requireNonNull(newGrid, "newGrid");
        }
    }

    /**
     * State published after every successful grid replacement.
     *
     * @param deformer the deformer
     * @param finalGrid the final grid
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(WarpDeformer deformer, WarpGrid finalGrid) implements WarpDeformerGridEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformer the deformer
         * @param finalGrid the final grid
         */
        public After {
            deformer = Objects.requireNonNull(deformer, "deformer");
            finalGrid = Objects.requireNonNull(finalGrid, "finalGrid");
        }
    }
}
