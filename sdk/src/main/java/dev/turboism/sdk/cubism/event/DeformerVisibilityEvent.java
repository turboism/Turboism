package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Deformer visibility write event family. */
@CubismEditor
public sealed interface DeformerVisibilityEvent extends TurboismEvent
        permits DeformerVisibilityEvent.Before, DeformerVisibilityEvent.On, DeformerVisibilityEvent.After {

    /**
     * Returns the detached Deformer projection participating in the operation.
     *
     * @return the deformer
     */
    Deformer deformer();

    /** Synchronous state published before the host visibility write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements DeformerVisibilityEvent, CancellableEvent {
        private final Deformer deformer;
        private final boolean requestedVisible;
        private final CallbackScope callbackScope;
        private boolean visible;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformer the deformer
         * @param requestedVisible the requested visible
         * @param visible the visible
         */
        public Before(final Deformer deformer, final boolean requestedVisible, final boolean visible) {
            this(deformer, requestedVisible, visible, null);
        }

        private Before(
                final Deformer deformer,
                final boolean requestedVisible,
                final boolean visible,
                final CallbackScope callbackScope) {
            this.deformer = Objects.requireNonNull(deformer, "deformer");
            this.requestedVisible = requestedVisible;
            this.visible = visible;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted visibility edit.
         *
         * @param deformer the deformer
         * @param requestedVisible the requested visible
         * @param visible the visible
         * @return the open callback
         */
        public static Callback openCallback(
                final Deformer deformer, final boolean requestedVisible, final boolean visible) {
            return new Callback(deformer, requestedVisible, visible);
        }

        @Override
        public Deformer deformer() {
            return deformer;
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

            private Callback(final Deformer deformer, final boolean requestedVisible, final boolean visible) {
                event = new Before(deformer, requestedVisible, visible, scope);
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
                            "Deformer visibility before-event mutation is outside its callback scope.");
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
     * @param deformer the deformer
     * @param oldVisible the old visible
     * @param newVisible the new visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Deformer deformer, boolean oldVisible, boolean newVisible) implements DeformerVisibilityEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformer the deformer
         * @param oldVisible the old visible
         * @param newVisible the new visible
         */
        public On {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }

    /**
     * State published after every successful visibility write.
     *
     * @param deformer the deformer
     * @param finalVisible the final visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Deformer deformer, boolean finalVisible) implements DeformerVisibilityEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformer the deformer
         * @param finalVisible the final visible
         */
        public After {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }
}
