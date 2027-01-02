package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Part visibility write event family. */
@CubismEditor
public sealed interface PartVisibilityEvent extends TurboismEvent
        permits PartVisibilityEvent.Before, PartVisibilityEvent.On, PartVisibilityEvent.After {

    /**
     * Returns the detached Part projection participating in the operation.
     *
     * @return the part
     */
    Part part();

    /** Synchronous state published before the host visibility write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements PartVisibilityEvent, CancellableEvent {
        private final Part part;
        private final boolean requestedVisible;
        private final CallbackScope callbackScope;
        private boolean visible;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param part the part
         * @param requestedVisible the requested visible
         * @param visible the visible
         */
        public Before(final Part part, final boolean requestedVisible, final boolean visible) {
            this(part, requestedVisible, visible, null);
        }

        private Before(
                final Part part,
                final boolean requestedVisible,
                final boolean visible,
                final CallbackScope callbackScope) {
            this.part = Objects.requireNonNull(part, "part");
            this.requestedVisible = requestedVisible;
            this.visible = visible;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted visibility edit.
         *
         * @param part the part
         * @param requestedVisible the requested visible
         * @param visible the visible
         * @return the open callback
         */
        public static Callback openCallback(final Part part, final boolean requestedVisible, final boolean visible) {
            return new Callback(part, requestedVisible, visible);
        }

        @Override
        public Part part() {
            return part;
        }

        /**
         * Returns the visibility value originally requested by the write call.
         *
         * @return {@code true} if visibility was requested to be shown, otherwise {@code false}
         */
        public boolean requestedVisible() {
            return requestedVisible;
        }

        /**
         * Returns the candidate visibility value that will be applied.
         *
         * @return {@code true} if the part will be shown, otherwise {@code false}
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

            private Callback(final Part part, final boolean requestedVisible, final boolean visible) {
                event = new Before(part, requestedVisible, visible, scope);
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
                            "Part visibility before-event mutation is outside its callback scope.");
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
     * @param part the part
     * @param oldVisible the old visible
     * @param newVisible the new visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Part part, boolean oldVisible, boolean newVisible) implements PartVisibilityEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param part the part
         * @param oldVisible the old visible
         * @param newVisible the new visible
         */
        public On {
            part = Objects.requireNonNull(part, "part");
        }
    }

    /**
     * State published after every successful visibility write.
     *
     * @param part the part
     * @param finalVisible the final visible
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Part part, boolean finalVisible) implements PartVisibilityEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param part the part
         * @param finalVisible the final visible
         */
        public After {
            part = Objects.requireNonNull(part, "part");
        }
    }
}
