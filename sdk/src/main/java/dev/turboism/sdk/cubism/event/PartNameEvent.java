package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic Part rename event family. */
@CubismEditor
public sealed interface PartNameEvent extends TurboismEvent
        permits PartNameEvent.Before, PartNameEvent.On, PartNameEvent.After {

    /**
     * Returns the detached Part projection participating in the operation.
     *
     * @return the part
     */
    Part part();

    /** Synchronous state published before the host rename. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements PartNameEvent, CancellableEvent {
        private final Part part;
        private final String requestedName;
        private final CallbackScope callbackScope;
        private String name;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param part the part
         * @param requestedName the requested name
         * @param name the name
         */
        public Before(final Part part, final String requestedName, final String name) {
            this(part, requestedName, name, null);
        }

        private Before(
                final Part part, final String requestedName, final String name, final CallbackScope callbackScope) {
            this.part = Objects.requireNonNull(part, "part");
            this.requestedName = Objects.requireNonNull(requestedName, "requestedName");
            this.name = Objects.requireNonNull(name, "name");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted name edit.
         *
         * @param part the part
         * @param requestedName the requested name
         * @param name the name
         * @return the open callback
         */
        public static Callback openCallback(final Part part, final String requestedName, final String name) {
            return new Callback(part, requestedName, name);
        }

        @Override
        public Part part() {
            return part;
        }
        /**
         * Returns the name value originally requested by the write call.
         *
         * @return the requested name
         */
        public String requestedName() {
            return requestedName;
        }
        /**
         * Returns the candidate name value that will be applied.
         *
         * @return the name
         */
        public String name() {
            return name;
        }

        /**
         * Replaces the candidate name value for the current callback.
         *
         * @param name the name
         */
        public void setName(final String name) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            this.name = Objects.requireNonNull(name, "name");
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

            private Callback(final Part part, final String requestedName, final String name) {
                event = new Before(part, requestedName, name, scope);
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
                    throw new IllegalStateException("Part name before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful rename that changed the name.
     *
     * @param part the part
     * @param oldName the old name
     * @param newName the new name
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Part part, String oldName, String newName) implements PartNameEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param part the part
         * @param oldName the old name
         * @param newName the new name
         */
        public On {
            part = Objects.requireNonNull(part, "part");
            oldName = Objects.requireNonNull(oldName, "oldName");
            newName = Objects.requireNonNull(newName, "newName");
        }
    }

    /**
     * State published after every successful rename.
     *
     * @param part the part
     * @param finalName the final name
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Part part, String finalName) implements PartNameEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param part the part
         * @param finalName the final name
         */
        public After {
            part = Objects.requireNonNull(part, "part");
            finalName = Objects.requireNonNull(finalName, "finalName");
        }
    }
}
