package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic ArtMesh visibility write event family. */
@CubismEditor
public sealed interface DrawableVisibilityEvent extends TurboismEvent
        permits DrawableVisibilityEvent.Before, DrawableVisibilityEvent.On, DrawableVisibilityEvent.After {

    /**
     * Returns the detached ArtMesh projection participating in the operation.
     *
     * @return the drawable
     */
    Drawable drawable();

    /** Synchronous state published before the host visibility write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements DrawableVisibilityEvent, CancellableEvent {
        private final Drawable drawable;
        private final boolean requestedVisible;
        private final CallbackScope callbackScope;
        private boolean visible;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param drawable the drawable
         * @param requestedVisible the requested visible
         * @param visible the visible
         */
        public Before(final Drawable drawable, final boolean requestedVisible, final boolean visible) {
            this(drawable, requestedVisible, visible, null);
        }

        private Before(
                final Drawable drawable,
                final boolean requestedVisible,
                final boolean visible,
                final CallbackScope callbackScope) {
            this.drawable = Objects.requireNonNull(drawable, "drawable");
            this.requestedVisible = requestedVisible;
            this.visible = visible;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted visibility edit.
         *
         * @param drawable the drawable
         * @param requestedVisible the requested visible
         * @param visible the visible
         * @return the open callback
         */
        public static Callback openCallback(
                final Drawable drawable, final boolean requestedVisible, final boolean visible) {
            return new Callback(drawable, requestedVisible, visible);
        }

        @Override
        public Drawable drawable() {
            return drawable;
        }
        /**
         * Returns the visibility value originally requested by the write call.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        public boolean requestedVisible() {
            return requestedVisible;
        }
        /**
         * Returns the candidate visibility value that will be applied.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        public boolean visible() {
            return visible;
        }

        /**
         * Replaces the candidate visibility value for the current callback.
         *
         * @param visible the visible
         */
        public void setVisible(final boolean visible) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.visible = visible;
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

            private Callback(final Drawable drawable, final boolean requestedVisible, final boolean visible) {
                event = new Before(drawable, requestedVisible, visible, scope);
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
                            "Drawable visibility before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful visibility write that changed the value.
     *
     * @param drawable the drawable
     * @param oldVisible the old visible
     * @param newVisible the new visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Drawable drawable, boolean oldVisible, boolean newVisible) implements DrawableVisibilityEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param drawable the drawable
         * @param oldVisible the old visible
         * @param newVisible the new visible
         */
        public On {
            drawable = Objects.requireNonNull(drawable, "drawable");
        }
    }

    /**
     * State published after every successful visibility write.
     *
     * @param drawable the drawable
     * @param finalVisible the final visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Drawable drawable, boolean finalVisible) implements DrawableVisibilityEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param drawable the drawable
         * @param finalVisible the final visible
         */
        public After {
            drawable = Objects.requireNonNull(drawable, "drawable");
        }
    }
}
