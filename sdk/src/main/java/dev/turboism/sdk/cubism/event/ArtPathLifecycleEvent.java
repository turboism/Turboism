package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one ArtPath or ArtPath brush-preset mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before direct {@code ArtPath} or {@code ArtPaths} write boundaries mutate state, so a
 * subscriber holding {@code turboism.cubism.art-path.intercept} may call
 * {@link BeforeVeto#cancel(String)} to refuse the operation before the model is mutated.
 * {@link Before} is published synchronously once the operation is admitted, while {@link On} and
 * {@link After} are asynchronous observations. Native host UI edits observed post-hoc through
 * history ingress emit {@link On} and {@link After} only.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ArtPathLifecycleEvent extends TurboismEvent
        permits ArtPathLifecycleEvent.Before,
                ArtPathLifecycleEvent.BeforeVeto,
                ArtPathLifecycleEvent.On,
                ArtPathLifecycleEvent.After {

    /**
     * Returns the ArtPath operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target ArtPath identifier when known.
     *
     * @return the ArtPath ID, empty for brush-preset operations or when unavailable
     */
    Optional<ArtPathId> artPathId();

    /**
     * Returns the associated brush GUID when applicable.
     *
     * @return the brush GUID, empty when not applicable
     */
    Optional<String> brushGuid();

    /** The ArtPath or ArtPath brush-preset mutation operation identity. */
    enum Operation {
        /** Setting ArtPath visibility. */
        SET_VISIBLE,
        /** Setting ArtPath lock state. */
        SET_LOCKED,
        /** Setting ArtPath opacity. */
        SET_OPACITY,
        /** Setting ArtPath draw order. */
        SET_DRAW_ORDER,
        /** Setting ArtPath control points. */
        SET_CONTROL_POINTS,
        /** Setting ArtPath brush GUID. */
        SET_BRUSH_GUID,
        /** Setting ArtPath curve type. */
        SET_CURVE_TYPE,
        /** Setting ArtPath closed flag. */
        SET_CLOSED,
        /** Setting ArtPath line alignment. */
        SET_LINE_ALIGNMENT,
        /** Setting ArtPath division count. */
        SET_DIV_NUM,
        /** Setting ArtPath clipping mask IDs. */
        SET_CLIPPING_MASK_IDS,
        /** Setting ArtPath invert clipping mask flag. */
        SET_INVERT_CLIPPING_MASK,
        /** Setting ArtPath color composition mode. */
        SET_COLOR_COMPOSITION,
        /** Setting ArtPath multiply color. */
        SET_MULTIPLY_COLOR,
        /** Setting ArtPath screen color. */
        SET_SCREEN_COLOR,
        /** Setting ArtPath user data. */
        SET_USER_DATA,
        /** Setting stored keyform control points on an ArtPath ordinary keyform. */
        SET_KEYFORM_CONTROL_POINTS,
        /** Setting stored keyform draw order on an ArtPath ordinary keyform. */
        SET_KEYFORM_DRAW_ORDER,
        /** Setting stored keyform opacity on an ArtPath ordinary keyform. */
        SET_KEYFORM_OPACITY,
        /** Setting stored keyform multiply color on an ArtPath ordinary keyform. */
        SET_KEYFORM_MULTIPLY_COLOR,
        /** Setting stored keyform screen color on an ArtPath ordinary keyform. */
        SET_KEYFORM_SCREEN_COLOR,
        /** Batch-writing ordinary keyform values on an ArtPath. */
        SET_ORDINARY_KEYFORM_VALUES,
        /** Binding an ArtPath control point to an ArtMesh. */
        BIND_POINT_TO_ART_MESH,
        /** Unbinding an ArtPath control point from its ArtMesh. */
        UNBIND_POINT,
        /** Unbinding all ArtPath control points from ArtMeshes. */
        UNBIND_ALL_POINTS,
        /** Creating an ArtPath brush preset. */
        CREATE_BRUSH,
        /** Updating an ArtPath brush preset. */
        UPDATE_BRUSH,
        /** Removing an ArtPath brush preset. */
        REMOVE_BRUSH,
        /** Setting the default ArtPath brush setting. */
        SET_DEFAULT_BRUSH_SETTING
    }

    /**
     * State published synchronously when an admitted ArtPath operation starts.
     *
     * @param operation the operation that is starting
     * @param artPathId the target ArtPath ID when applicable
     * @param brushGuid the brush GUID when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<ArtPathId> artPathId, Optional<String> brushGuid)
            implements ArtPathLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param artPathId the target ArtPath ID
         * @param brushGuid the brush GUID
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            artPathId = Objects.requireNonNull(artPathId, "artPathId");
            brushGuid = Objects.requireNonNull(brushGuid, "brushGuid");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.art-path.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the ArtPath write before the
     * model is mutated. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is
     * published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ArtPathLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<ArtPathId> artPathId;
        private final Optional<String> brushGuid;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param artPathId the target ArtPath ID when applicable
         * @param brushGuid the brush GUID when applicable
         */
        public BeforeVeto(
                final Operation operation, final Optional<ArtPathId> artPathId, final Optional<String> brushGuid) {
            this(operation, artPathId, brushGuid, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Optional<ArtPathId> artPathId,
                final Optional<String> brushGuid,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.artPathId = Objects.requireNonNull(artPathId, "artPathId");
            this.brushGuid = Objects.requireNonNull(brushGuid, "brushGuid");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous ArtPath veto.
         *
         * @param operation the operation that is about to run
         * @param artPathId the target ArtPath ID when applicable
         * @param brushGuid the brush GUID when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final Optional<ArtPathId> artPathId, final Optional<String> brushGuid) {
            return new Callback(operation, artPathId, brushGuid);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<ArtPathId> artPathId() {
            return artPathId;
        }

        @Override
        public Optional<String> brushGuid() {
            return brushGuid;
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
                    final Optional<ArtPathId> artPathId,
                    final Optional<String> brushGuid) {
                event = new BeforeVeto(operation, artPathId, brushGuid, scope);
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
                            "ArtPath before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the ArtPath operation took effect.
     *
     * @param operation the operation that ran
     * @param artPathId the target ArtPath ID when applicable
     * @param brushGuid the brush GUID when applicable
     * @param resultSummary concise summary of the applied change
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            Optional<ArtPathId> artPathId,
            Optional<String> brushGuid,
            Optional<String> resultSummary)
            implements ArtPathLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param artPathId the target ArtPath ID
         * @param brushGuid the brush GUID
         * @param resultSummary the result summary
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            artPathId = Objects.requireNonNull(artPathId, "artPathId");
            brushGuid = Objects.requireNonNull(brushGuid, "brushGuid");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }

    /**
     * State published after the ArtPath operation settled.
     *
     * @param operation the operation that ran
     * @param artPathId the target ArtPath ID when applicable
     * @param brushGuid the brush GUID when applicable
     * @param succeeded whether the operation reached its requested result
     * @param resultSummary concise outcome or failure summary
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            Optional<ArtPathId> artPathId,
            Optional<String> brushGuid,
            boolean succeeded,
            Optional<String> resultSummary)
            implements ArtPathLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param artPathId the target ArtPath ID
         * @param brushGuid the brush GUID
         * @param succeeded whether the operation succeeded
         * @param resultSummary the result summary
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            artPathId = Objects.requireNonNull(artPathId, "artPathId");
            brushGuid = Objects.requireNonNull(brushGuid, "brushGuid");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }
}
