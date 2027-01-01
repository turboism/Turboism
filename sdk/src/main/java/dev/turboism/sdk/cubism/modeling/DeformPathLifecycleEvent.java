package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Deform Path control-point update operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@link DeformPathService#updatePoints(DeformPathService.UpdatePointsRequest)} or
 * {@link DeformPathService#updateTargetPoints(DeformPathService.TargetUpdatePointsRequest)}
 * modifies host curve control points or propagates curve deformation, so a subscriber holding
 * {@code turboism.cubism.deform-path.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the write before any host geometry mutation occurs. {@link Before} is published
 * synchronously once admitted, while {@link On} and {@link After} are asynchronous observations.
 * Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface DeformPathLifecycleEvent extends TurboismEvent
        permits DeformPathLifecycleEvent.Before,
                DeformPathLifecycleEvent.BeforeVeto,
                DeformPathLifecycleEvent.On,
                DeformPathLifecycleEvent.After {

    /**
     * Returns the deform path update operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target Cubism object family hosting the deform path.
     *
     * @return the target type
     */
    DeformPathService.TargetType targetType();

    /**
     * Returns the target Cubism object identifier.
     *
     * @return the non-blank target identifier
     */
    String targetId();

    /**
     * Returns the deform path curve identifier when specified or resolved.
     *
     * @return the curve identifier, empty when unspecified
     */
    Optional<String> curveId();

    /**
     * Returns the number of control points in the update request.
     *
     * @return the control-point count
     */
    int pointCount();

    /**
     * Returns whether curve deformation propagation is enabled for this update.
     *
     * @return {@code true} when deformation propagation is active
     */
    boolean propagateDeformation();

    /**
     * Returns an optional human-readable detail describing the update context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The deform path write operation identity. */
    enum Operation {
        /** Updating default-keyform control-point positions on an ArtMesh curve. */
        UPDATE_POINTS,
        /** Updating control-point positions on an ArtMesh or Warp Deformer target curve. */
        UPDATE_TARGET_POINTS
    }

    /**
     * State published synchronously when an admitted deform path update starts.
     *
     * @param operation the operation that is starting
     * @param targetType the target object family
     * @param targetId the target object identifier
     * @param curveId the optional curve identifier
     * @param pointCount the control-point count
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            DeformPathService.TargetType targetType,
            String targetId,
            Optional<String> curveId,
            int pointCount,
            boolean propagateDeformation,
            Optional<String> detail)
            implements DeformPathLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param targetType the target object family
         * @param targetId the target object identifier
         * @param curveId the optional curve identifier
         * @param pointCount the control-point count
         * @param propagateDeformation whether deformation propagation is active
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            targetType = Objects.requireNonNull(targetType, "targetType");
            targetId = requireNonBlank(targetId, "targetId");
            curveId = requireNonBlankOptional(curveId, "curveId");
            pointCount = requireNonNegative(pointCount, "pointCount");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.deform-path.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the deform path update before
     * any host curve or geometry mutation begins. When vetoed, no {@link Before}, {@link On}, or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements DeformPathLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final DeformPathService.TargetType targetType;
        private final String targetId;
        private final Optional<String> curveId;
        private final int pointCount;
        private final boolean propagateDeformation;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param targetType the target object family
         * @param targetId the target object identifier
         * @param curveId the optional curve identifier
         * @param pointCount the control-point count
         * @param propagateDeformation whether deformation propagation is active
         * @param detail optional operation detail
         */
        public BeforeVeto(
                final Operation operation,
                final DeformPathService.TargetType targetType,
                final String targetId,
                final Optional<String> curveId,
                final int pointCount,
                final boolean propagateDeformation,
                final Optional<String> detail) {
            this(operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final DeformPathService.TargetType targetType,
                final String targetId,
                final Optional<String> curveId,
                final int pointCount,
                final boolean propagateDeformation,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.targetType = Objects.requireNonNull(targetType, "targetType");
            this.targetId = requireNonBlank(targetId, "targetId");
            this.curveId = requireNonBlankOptional(curveId, "curveId");
            this.pointCount = requireNonNegative(pointCount, "pointCount");
            this.propagateDeformation = propagateDeformation;
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous deform path veto.
         *
         * @param operation the operation that is about to run
         * @param targetType the target object family
         * @param targetId the target object identifier
         * @param curveId the optional curve identifier
         * @param pointCount the control-point count
         * @param propagateDeformation whether deformation propagation is active
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final DeformPathService.TargetType targetType,
                final String targetId,
                final Optional<String> curveId,
                final int pointCount,
                final boolean propagateDeformation,
                final Optional<String> detail) {
            return new Callback(operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public DeformPathService.TargetType targetType() {
            return targetType;
        }

        @Override
        public String targetId() {
            return targetId;
        }

        @Override
        public Optional<String> curveId() {
            return curveId;
        }

        @Override
        public int pointCount() {
            return pointCount;
        }

        @Override
        public boolean propagateDeformation() {
            return propagateDeformation;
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
                    final DeformPathService.TargetType targetType,
                    final String targetId,
                    final Optional<String> curveId,
                    final int pointCount,
                    final boolean propagateDeformation,
                    final Optional<String> detail) {
                event = new BeforeVeto(
                        operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail, scope);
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
                            "Deform path before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the deform path update has been applied by the host.
     *
     * @param operation the operation that ran
     * @param targetType the target object family
     * @param targetId the target object identifier
     * @param curveId the optional curve identifier
     * @param pointCount the control-point count
     * @param propagateDeformation whether deformation propagation was active
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            DeformPathService.TargetType targetType,
            String targetId,
            Optional<String> curveId,
            int pointCount,
            boolean propagateDeformation,
            Optional<String> detail)
            implements DeformPathLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param targetType the target object family
         * @param targetId the target object identifier
         * @param curveId the optional curve identifier
         * @param pointCount the control-point count
         * @param propagateDeformation whether deformation propagation was active
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            targetType = Objects.requireNonNull(targetType, "targetType");
            targetId = requireNonBlank(targetId, "targetId");
            curveId = requireNonBlankOptional(curveId, "curveId");
            pointCount = requireNonNegative(pointCount, "pointCount");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the deform path update settles.
     *
     * @param operation the operation that settled
     * @param targetType the target object family
     * @param targetId the target object identifier
     * @param curveId the optional curve identifier
     * @param pointCount the control-point count
     * @param propagateDeformation whether deformation propagation was active
     * @param detail optional operation detail
     * @param succeeded whether the update completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            DeformPathService.TargetType targetType,
            String targetId,
            Optional<String> curveId,
            int pointCount,
            boolean propagateDeformation,
            Optional<String> detail,
            boolean succeeded)
            implements DeformPathLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param targetType the target object family
         * @param targetId the target object identifier
         * @param curveId the optional curve identifier
         * @param pointCount the control-point count
         * @param propagateDeformation whether deformation propagation was active
         * @param detail optional operation detail
         * @param succeeded whether the update completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            targetType = Objects.requireNonNull(targetType, "targetType");
            targetId = requireNonBlank(targetId, "targetId");
            curveId = requireNonBlankOptional(curveId, "curveId");
            pointCount = requireNonNegative(pointCount, "pointCount");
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

    private static int requireNonNegative(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
