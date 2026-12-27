package dev.turboism.sdk.action;

import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-owned observation that an action was accepted for asynchronous execution.
 *
 * <p>The record itself is the accepted-invocation fact. Its nested states report the phases
 * around that fact: {@link BeforeVeto} is a synchronous pre-dispatch veto state before the runtime
 * accepts the invocation, {@link Before} is a synchronous observation when the handler lane begins,
 * {@link On} is an asynchronous observation when the handler actually starts on the scheduler, and
 * {@link After} is an asynchronous observation when it settles.</p>
 *
 * @param pluginId the plugin that registered the action, never blank
 * @param actionId the invoked action id, never blank
 * @param uiEvent the UI event that carried the invocation, empty for programmatic calls
 * @param contextMenuInvocation whether a context-menu selection triggered the invocation
 * @param panelTabInvocation whether a panel-tab selection triggered the invocation
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record ActionInvocationEvent(
        String pluginId,
        String actionId,
        Optional<UiActionEvent> uiEvent,
        boolean contextMenuInvocation,
        boolean panelTabInvocation)
        implements TurboismEvent {

    /**
     * Creates a new {@code ActionInvocationEvent} instance.
     *
     * @param pluginId the plugin ID
     * @param actionId the action ID
     * @param uiEvent the UI event
     * @param contextMenuInvocation the context menu invocation
     * @param panelTabInvocation the panel tab invocation
     */
    public ActionInvocationEvent {
        pluginId = requireText(pluginId, "pluginId");
        actionId = requireText(actionId, "actionId");
        uiEvent = Objects.requireNonNull(uiEvent, "uiEvent");
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /**
     * Synchronous pre-dispatch veto state published before the runtime accepts the invocation
     * for scheduler execution.
     *
     * <p>A subscriber may veto the action invocation via {@link #cancel(String)}; the first
     * supplied reason is retained and prevents the handler from being scheduled or executed.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    public static final class BeforeVeto implements Family, CancellableEvent {

        private final ActionInvocationEvent invocation;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param invocation the pending action invocation
         */
        public BeforeVeto(final ActionInvocationEvent invocation) {
            this(invocation, null);
        }

        private BeforeVeto(final ActionInvocationEvent invocation, final CallbackScope callbackScope) {
            this.invocation = Objects.requireNonNull(invocation, "invocation");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous action invocation veto.
         *
         * @param invocation the pending action invocation
         * @return the callback scope and its event
         */
        public static Callback openCallback(final ActionInvocationEvent invocation) {
            return new Callback(invocation);
        }

        /**
         * Returns the pending action invocation.
         *
         * @return the invocation
         */
        public ActionInvocationEvent invocation() {
            return invocation;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            cancellationReason = requireText(reason, "reason");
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
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final ActionInvocationEvent invocation) {
                event = new BeforeVeto(invocation, scope);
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
                            "Action invocation before-veto mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * Sealed event family covering the synchronous {@link BeforeVeto} pre-dispatch veto, the
     * synchronous {@link Before} observation (dispatched on the calling thread with
     * {@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}; non-cancellable and must not
     * block the host thread), and the asynchronous {@link On} and {@link After} phase observations
     * ({@link TurboismEvent.DeliveryMode#ASYNC}) for an action invocation.
     */
    public sealed interface Family extends TurboismEvent permits BeforeVeto, Before, On, After {}

    /**
     * Synchronous observation published on the calling thread when the runtime accepted the
     * invocation and scheduled the handler ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION});
     * non-cancellable and must not block the host thread.
     *
     * @param invocation the invocation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    public record Before(ActionInvocationEvent invocation) implements Family {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param invocation the invocation
         */
        public Before {
            invocation = Objects.requireNonNull(invocation, "invocation");
        }
    }

    /**
     * State published when the handler begins executing on the scheduler lane.
     *
     * @param invocation the invocation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record On(ActionInvocationEvent invocation) implements Family {
        /**
         * Creates a new {@code On} instance.
         *
         * @param invocation the invocation
         */
        public On {
            invocation = Objects.requireNonNull(invocation, "invocation");
        }
    }

    /**
     * State published after the handler settled, successfully or not.
     *
     * @param invocation the invocation this state reports
     * @param succeeded whether the handler returned normally
     * @param durationNanos handler wall-clock duration, never negative
     * @param failureType the thrown exception's type name, empty on success
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record After(
            ActionInvocationEvent invocation, boolean succeeded, long durationNanos, Optional<String> failureType)
            implements Family {
        /**
         * Creates a new {@code After} instance.
         *
         * @param invocation the invocation
         * @param succeeded the succeeded
         * @param durationNanos the duration nanos
         * @param failureType the failure type
         */
        public After {
            invocation = Objects.requireNonNull(invocation, "invocation");
            failureType = Objects.requireNonNull(failureType, "failureType");
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
            if (succeeded && failureType.isPresent()) {
                throw new IllegalArgumentException("failureType must be empty when the handler succeeded");
            }
        }
    }
}
