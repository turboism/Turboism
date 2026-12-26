package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the Rotation Deformer base-angle write event family. */
@CubismEditor
public sealed interface RotationDeformerBaseAngleEvent extends TurboismEvent
        permits RotationDeformerBaseAngleEvent.Before,
                RotationDeformerBaseAngleEvent.On,
                RotationDeformerBaseAngleEvent.After {

    /**
     * Returns the detached Rotation Deformer projection participating in the operation.
     *
     * @return the deformer
     */
    RotationDeformer deformer();

    /** Synchronous state published before the host base-angle write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements RotationDeformerBaseAngleEvent, CancellableEvent {
        private final RotationDeformer deformer;
        private final float requestedAngle;
        private final CallbackScope callbackScope;
        private float angle;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformer the deformer
         * @param requestedAngle the requested angle
         * @param angle the angle
         */
        public Before(final RotationDeformer deformer, final float requestedAngle, final float angle) {
            this(deformer, requestedAngle, angle, null);
        }

        private Before(
                final RotationDeformer deformer,
                final float requestedAngle,
                final float angle,
                final CallbackScope callbackScope) {
            this.deformer = Objects.requireNonNull(deformer, "deformer");
            this.requestedAngle = requestedAngle;
            this.angle = angle;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted base-angle edit.
         *
         * @param deformer the deformer
         * @param requestedAngle the requested angle
         * @param angle the angle
         * @return the open callback
         */
        public static Callback openCallback(
                final RotationDeformer deformer, final float requestedAngle, final float angle) {
            return new Callback(deformer, requestedAngle, angle);
        }

        @Override
        public RotationDeformer deformer() {
            return deformer;
        }
        /**
         * Returns the base-angle value, in degrees, originally requested by the write call.
         *
         * @return the requested angle
         */
        public float requestedAngle() {
            return requestedAngle;
        }
        /**
         * Returns the candidate base-angle value that will be applied.
         *
         * @return the angle
         */
        public float angle() {
            return angle;
        }

        /**
         * Replaces the candidate base-angle value for the current callback.
         *
         * @param angle the angle
         */
        public void setAngle(final float angle) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.angle = angle;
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

            private Callback(final RotationDeformer deformer, final float requestedAngle, final float angle) {
                event = new Before(deformer, requestedAngle, angle, scope);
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
                    throw new IllegalStateException(
                            "Rotation base-angle before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful base-angle write that changed the value.
     *
     * @param deformer the deformer
     * @param oldAngle the old angle
     * @param newAngle the new angle
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(RotationDeformer deformer, float oldAngle, float newAngle) implements RotationDeformerBaseAngleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformer the deformer
         * @param oldAngle the old angle
         * @param newAngle the new angle
         */
        public On {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }

    /**
     * State published after every successful base-angle write.
     *
     * @param deformer the deformer
     * @param finalAngle the final angle
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(RotationDeformer deformer, float finalAngle) implements RotationDeformerBaseAngleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformer the deformer
         * @param finalAngle the final angle
         */
        public After {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }
}
