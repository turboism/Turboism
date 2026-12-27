package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic ArtMesh opacity write event family. */
@CubismEditor
public sealed interface DrawableOpacityEvent extends TurboismEvent
        permits DrawableOpacityEvent.Before, DrawableOpacityEvent.On, DrawableOpacityEvent.After {

    /**
     * Returns the detached ArtMesh projection participating in the operation.
     *
     * @return the drawable
     */
    Drawable drawable();

    /** Synchronous state published before the host opacity write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements DrawableOpacityEvent, CancellableEvent {
        private final Drawable drawable;
        private final float requestedOpacity;
        private final CallbackScope callbackScope;
        private float opacity;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param drawable the drawable
         * @param requestedOpacity the requested opacity
         * @param opacity the opacity
         */
        public Before(final Drawable drawable, final float requestedOpacity, final float opacity) {
            this(drawable, requestedOpacity, opacity, null);
        }

        private Before(
                final Drawable drawable,
                final float requestedOpacity,
                final float opacity,
                final CallbackScope callbackScope) {
            this.drawable = Objects.requireNonNull(drawable, "drawable");
            this.requestedOpacity = requestedOpacity;
            this.opacity = opacity;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted opacity edit.
         *
         * @param drawable the drawable
         * @param requestedOpacity the requested opacity
         * @param opacity the opacity
         * @return the open callback
         */
        public static Callback openCallback(
                final Drawable drawable, final float requestedOpacity, final float opacity) {
            return new Callback(drawable, requestedOpacity, opacity);
        }

        @Override
        public Drawable drawable() {
            return drawable;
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
            if (callbackScope != null) callbackScope.requireOpen();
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

            private Callback(final Drawable drawable, final float requestedOpacity, final float opacity) {
                event = new Before(drawable, requestedOpacity, opacity, scope);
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
                            "Drawable opacity before-event mutation is outside its callback scope.");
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
     * @param drawable the drawable
     * @param oldOpacity the old opacity
     * @param newOpacity the new opacity
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Drawable drawable, float oldOpacity, float newOpacity) implements DrawableOpacityEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param drawable the drawable
         * @param oldOpacity the old opacity
         * @param newOpacity the new opacity
         */
        public On {
            drawable = Objects.requireNonNull(drawable, "drawable");
        }
    }

    /**
     * State published after every successful opacity write.
     *
     * @param drawable the drawable
     * @param finalOpacity the final opacity
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Drawable drawable, float finalOpacity) implements DrawableOpacityEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param drawable the drawable
         * @param finalOpacity the final opacity
         */
        public After {
            drawable = Objects.requireNonNull(drawable, "drawable");
        }
    }
}
