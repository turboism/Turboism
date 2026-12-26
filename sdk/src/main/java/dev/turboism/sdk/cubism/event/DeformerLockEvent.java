package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Deformer lock write event family. */
@CubismEditor
public sealed interface DeformerLockEvent extends TurboismEvent
        permits DeformerLockEvent.Before, DeformerLockEvent.On, DeformerLockEvent.After {

    /**
     * Returns the detached Deformer projection participating in the operation.
     *
     * @return the deformer
     */
    Deformer deformer();

    /** Synchronous state published before the host lock-state write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements DeformerLockEvent, CancellableEvent {
        private final Deformer deformer;
        private final boolean requestedLocked;
        private final CallbackScope callbackScope;
        private boolean locked;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformer the deformer
         * @param requestedLocked the requested locked
         * @param locked the locked
         */
        public Before(final Deformer deformer, final boolean requestedLocked, final boolean locked) {
            this(deformer, requestedLocked, locked, null);
        }

        private Before(
                final Deformer deformer,
                final boolean requestedLocked,
                final boolean locked,
                final CallbackScope callbackScope) {
            this.deformer = Objects.requireNonNull(deformer, "deformer");
            this.requestedLocked = requestedLocked;
            this.locked = locked;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted lock-state edit.
         *
         * @param deformer the deformer
         * @param requestedLocked the requested locked
         * @param locked the locked
         * @return the open callback
         */
        public static Callback openCallback(
                final Deformer deformer, final boolean requestedLocked, final boolean locked) {
            return new Callback(deformer, requestedLocked, locked);
        }

        @Override
        public Deformer deformer() {
            return deformer;
        }
        /**
         * Returns the lock-state value originally requested by the write call.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        public boolean requestedLocked() {
            return requestedLocked;
        }
        /**
         * Returns the candidate lock-state value that will be applied.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        public boolean locked() {
            return locked;
        }

        /**
         * Replaces the candidate lock-state value for the current callback.
         *
         * @param locked the locked
         */
        public void setLocked(final boolean locked) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.locked = locked;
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

            private Callback(final Deformer deformer, final boolean requestedLocked, final boolean locked) {
                event = new Before(deformer, requestedLocked, locked, scope);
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
                            "Deformer lock before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful lock-state write that changed the value.
     *
     * @param deformer the deformer
     * @param oldLocked the old locked
     * @param newLocked the new locked
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Deformer deformer, boolean oldLocked, boolean newLocked) implements DeformerLockEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformer the deformer
         * @param oldLocked the old locked
         * @param newLocked the new locked
         */
        public On {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }

    /**
     * State published after every successful lock-state write.
     *
     * @param deformer the deformer
     * @param finalLocked the final locked
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Deformer deformer, boolean finalLocked) implements DeformerLockEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformer the deformer
         * @param finalLocked the final locked
         */
        public After {
            deformer = Objects.requireNonNull(deformer, "deformer");
        }
    }
}
