package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Part lock write event family. */
@CubismEditor
public sealed interface PartLockEvent extends TurboismEvent
        permits PartLockEvent.Before, PartLockEvent.On, PartLockEvent.After {

    /**
     * Returns the detached Part projection participating in the operation.
     *
     * @return the part
     */
    Part part();

    /** Synchronous state published before the host lock-state write. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements PartLockEvent, CancellableEvent {
        private final Part part;
        private final boolean requestedLocked;
        private final CallbackScope callbackScope;
        private boolean locked;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param part the part
         * @param requestedLocked the requested locked
         * @param locked the locked
         */
        public Before(final Part part, final boolean requestedLocked, final boolean locked) {
            this(part, requestedLocked, locked, null);
        }

        private Before(
                final Part part,
                final boolean requestedLocked,
                final boolean locked,
                final CallbackScope callbackScope) {
            this.part = Objects.requireNonNull(part, "part");
            this.requestedLocked = requestedLocked;
            this.locked = locked;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted lock-state edit.
         *
         * @param part the part
         * @param requestedLocked the requested locked
         * @param locked the locked
         * @return the open callback
         */
        public static Callback openCallback(final Part part, final boolean requestedLocked, final boolean locked) {
            return new Callback(part, requestedLocked, locked);
        }

        @Override
        public Part part() {
            return part;
        }

        /**
         * Returns the lock-state value originally requested by the write call.
         *
         * @return {@code true} if locking was requested, otherwise {@code false}
         */
        public boolean requestedLocked() {
            return requestedLocked;
        }

        /**
         * Returns the candidate lock-state value that will be applied.
         *
         * @return {@code true} if the part will be locked, otherwise {@code false}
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

            private Callback(final Part part, final boolean requestedLocked, final boolean locked) {
                event = new Before(part, requestedLocked, locked, scope);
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
                    throw new IllegalStateException("Part lock before-event mutation is outside its callback scope.");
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
     * @param part the part
     * @param oldLocked the old locked
     * @param newLocked the new locked
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Part part, boolean oldLocked, boolean newLocked) implements PartLockEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param part the part
         * @param oldLocked the old locked
         * @param newLocked the new locked
         */
        public On {
            part = Objects.requireNonNull(part, "part");
        }
    }

    /**
     * State published after every successful lock-state write.
     *
     * @param part the part
     * @param finalLocked the final locked
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Part part, boolean finalLocked) implements PartLockEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param part the part
         * @param finalLocked the final locked
         */
        public After {
            part = Objects.requireNonNull(part, "part");
        }
    }
}
