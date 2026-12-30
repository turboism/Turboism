package dev.turboism.sdk.cubism.event.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one modeling guide write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ModelingGuideService} updates a guide angle, resets all guide angles, or toggles
 * the direction constraint, so a subscriber holding
 * {@code turboism.cubism.modeling-guide.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the write before any host guide mutation occurs. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ModelingGuideLifecycleEvent extends TurboismEvent
        permits ModelingGuideLifecycleEvent.Before,
                ModelingGuideLifecycleEvent.BeforeVeto,
                ModelingGuideLifecycleEvent.On,
                ModelingGuideLifecycleEvent.After {

    /**
     * Returns the modeling guide write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the targeted guide identifier when the operation targets a specific guide.
     *
     * @return the guide identifier, empty when not applicable
     */
    Optional<GuideId> guideId();

    /**
     * Returns the normalized target angle in degrees when setting a guide angle.
     *
     * @return the normalized angle in degrees, empty when not applicable
     */
    Optional<Float> angleDegrees();

    /**
     * Returns the target direction-constraint enabled state when toggling direction constraint.
     *
     * @return the target enabled state, empty when not applicable
     */
    Optional<Boolean> directionConstraintEnabled();

    /**
     * Returns an optional human-readable detail describing the operation context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The modeling guide write operation identity. */
    enum Operation {
        /** Setting the angle of a specific modeling guide. */
        SET_ANGLE,
        /** Resetting all modeling guide angles to their defaults. */
        RESET_ANGLES,
        /** Enabling or disabling the modeling guide direction constraint. */
        SET_DIRECTION_CONSTRAINT
    }

    /**
     * State published synchronously when an admitted modeling guide write operation starts.
     *
     * @param operation the operation that is starting
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            Optional<GuideId> guideId,
            Optional<Float> angleDegrees,
            Optional<Boolean> directionConstraintEnabled,
            Optional<String> detail)
            implements ModelingGuideLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param guideId optional target guide identifier
         * @param angleDegrees optional normalized angle in degrees
         * @param directionConstraintEnabled optional target direction-constraint enabled state
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            guideId = Objects.requireNonNull(guideId, "guideId");
            angleDegrees = requireFiniteOptional(angleDegrees, "angleDegrees");
            directionConstraintEnabled =
                    Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.modeling-guide.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the modeling guide write before
     * any host guide mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelingGuideLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<GuideId> guideId;
        private final Optional<Float> angleDegrees;
        private final Optional<Boolean> directionConstraintEnabled;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param guideId optional target guide identifier
         * @param angleDegrees optional normalized angle in degrees
         * @param directionConstraintEnabled optional target direction-constraint enabled state
         * @param detail optional operation detail
         */
        public BeforeVeto(
                final Operation operation,
                final Optional<GuideId> guideId,
                final Optional<Float> angleDegrees,
                final Optional<Boolean> directionConstraintEnabled,
                final Optional<String> detail) {
            this(operation, guideId, angleDegrees, directionConstraintEnabled, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Optional<GuideId> guideId,
                final Optional<Float> angleDegrees,
                final Optional<Boolean> directionConstraintEnabled,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.guideId = Objects.requireNonNull(guideId, "guideId");
            this.angleDegrees = requireFiniteOptional(angleDegrees, "angleDegrees");
            this.directionConstraintEnabled =
                    Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous modeling guide veto.
         *
         * @param operation the operation that is about to run
         * @param guideId optional target guide identifier
         * @param angleDegrees optional normalized angle in degrees
         * @param directionConstraintEnabled optional target direction-constraint enabled state
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final Optional<GuideId> guideId,
                final Optional<Float> angleDegrees,
                final Optional<Boolean> directionConstraintEnabled,
                final Optional<String> detail) {
            return new Callback(operation, guideId, angleDegrees, directionConstraintEnabled, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<GuideId> guideId() {
            return guideId;
        }

        @Override
        public Optional<Float> angleDegrees() {
            return angleDegrees;
        }

        @Override
        public Optional<Boolean> directionConstraintEnabled() {
            return directionConstraintEnabled;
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
                    final Optional<GuideId> guideId,
                    final Optional<Float> angleDegrees,
                    final Optional<Boolean> directionConstraintEnabled,
                    final Optional<String> detail) {
                event = new BeforeVeto(operation, guideId, angleDegrees, directionConstraintEnabled, detail, scope);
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
                            "Modeling guide before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the modeling guide write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            Optional<GuideId> guideId,
            Optional<Float> angleDegrees,
            Optional<Boolean> directionConstraintEnabled,
            Optional<String> detail)
            implements ModelingGuideLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param guideId optional target guide identifier
         * @param angleDegrees optional normalized angle in degrees
         * @param directionConstraintEnabled optional target direction-constraint enabled state
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            guideId = Objects.requireNonNull(guideId, "guideId");
            angleDegrees = requireFiniteOptional(angleDegrees, "angleDegrees");
            directionConstraintEnabled =
                    Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the modeling guide write settles.
     *
     * @param operation the operation that settled
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            Optional<GuideId> guideId,
            Optional<Float> angleDegrees,
            Optional<Boolean> directionConstraintEnabled,
            Optional<String> detail,
            boolean succeeded)
            implements ModelingGuideLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param guideId optional target guide identifier
         * @param angleDegrees optional normalized angle in degrees
         * @param directionConstraintEnabled optional target direction-constraint enabled state
         * @param detail optional operation detail
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            guideId = Objects.requireNonNull(guideId, "guideId");
            angleDegrees = requireFiniteOptional(angleDegrees, "angleDegrees");
            directionConstraintEnabled =
                    Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static Optional<Float> requireFiniteOptional(final Optional<Float> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && !Float.isFinite(value.get())) {
            throw new IllegalArgumentException(name + " must be finite");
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
