package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Part opacity set-value event family. */
@CubismEditor
public sealed interface PartOpacityEvent extends TurboismEvent
        permits PartOpacityEvent.Before, PartOpacityEvent.On, PartOpacityEvent.After {

    /** @return the detached Part projection participating in the operation */
    Part part();

    /** Synchronous state published before the host opacity write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements PartOpacityEvent, CancellableEvent {
        private final Part part;
        private final float requestedOpacity;
        private final CallbackScope callbackScope;
        private float opacity;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param part the part
         * @param requestedOpacity the requested opacity
         * @param opacity the opacity
         */
        public Before(final Part part, final float requestedOpacity, final float opacity) {
            this(part, requestedOpacity, opacity, null);
        }

        private Before(
                final Part part, final float requestedOpacity, final float opacity, final CallbackScope callbackScope) {
            this.part = Objects.requireNonNull(part, "part");
            this.requestedOpacity = requestedOpacity;
            this.opacity = opacity;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted opacity edit.
         *
         * @param part the part
         * @param requestedOpacity the requested opacity
         * @param opacity the opacity
         * @return the open callback
         */
        public static Callback openCallback(final Part part, final float requestedOpacity, final float opacity) {
            return new Callback(part, requestedOpacity, opacity);
        }

        @Override
        public Part part() {
            return part;
        }
        /**
         * Returns the opacity value originally requested by the write call.
         *
         * @return the requested opacity
         */
        public float requestedOpacity() {
            return requestedOpacity;
        }
        /**
         * Returns the candidate opacity value that will be applied.
         *
         * @return the opacity
         */
        public float opacity() {
            return opacity;
        }

        /**
         * Replaces the candidate opacity value for the current callback.
         *
         * @param opacity the opacity
         */
        public void setOpacity(final float opacity) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            this.opacity = opacity;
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

            private Callback(final Part part, final float requestedOpacity, final float opacity) {
                event = new Before(part, requestedOpacity, opacity, scope);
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
                            "Part opacity before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful opacity write that changed the value.
     *
     * @param part the part
     * @param oldOpacity the old opacity
     * @param newOpacity the new opacity
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Part part, float oldOpacity, float newOpacity) implements PartOpacityEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param part the part
         * @param oldOpacity the old opacity
         * @param newOpacity the new opacity
         */
        public On {
            part = Objects.requireNonNull(part, "part");
        }
    }

    /**
     * State published after every successful opacity write.
     *
     * @param part the part
     * @param finalOpacity the final opacity
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Part part, float finalOpacity) implements PartOpacityEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param part the part
         * @param finalOpacity the final opacity
         */
        public After {
            part = Objects.requireNonNull(part, "part");
        }
    }
}
