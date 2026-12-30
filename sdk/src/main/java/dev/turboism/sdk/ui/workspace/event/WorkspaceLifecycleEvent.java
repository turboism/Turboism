package dev.turboism.sdk.ui.workspace.event;

import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-owned lifecycle event family for {@link WorkspaceService} write operations
 * ({@code switchTo}, {@code updateDefault}, and {@code resetToDefault}).
 *
 * <p>The record itself captures the immutable transition descriptor (operation kind, optional
 * target workspace identifier, and pre-operation {@link WorkspaceStatus} snapshot). Its nested
 * {@link Family} phases bracket each admitted mutation: {@link BeforeVeto} is a synchronous
 * pre-mutation veto state requiring {@code turboism.ui.workspace.intercept}, {@link Before} is a
 * synchronous read-only observation immediately before host execution, {@link On} is an
 * asynchronous execution-started observation, and {@link After} is an asynchronous settled
 * observation carrying the final {@link WorkspaceOperationResult} and wall-clock duration.</p>
 *
 * <p>When a {@link BeforeVeto} subscriber calls {@link BeforeVeto#cancel(String)} within the
 * synchronous callback scope, the host is not touched, the caller receives
 * {@link WorkspaceOperationResult.Outcome#VETOED}, and no {@link Before}, {@link On}, or
 * {@link After} phase is published.</p>
 *
 * @param operation the workspace write operation being performed
 * @param targetWorkspaceId the target workspace id for {@link Operation#SWITCH}, empty for
 *     {@link Operation#UPDATE_DEFAULT} and {@link Operation#RESET_DEFAULT}
 * @param beforeStatus the workspace status snapshot captured before the operation runs
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record WorkspaceLifecycleEvent(
        Operation operation, Optional<WorkspaceId> targetWorkspaceId, WorkspaceStatus beforeStatus)
        implements TurboismEvent {

    /**
     * Creates a new {@code WorkspaceLifecycleEvent} instance.
     *
     * @param operation the workspace write operation
     * @param targetWorkspaceId the target workspace id when {@code operation} is {@link Operation#SWITCH}
     * @param beforeStatus the workspace status snapshot before the operation
     */
    public WorkspaceLifecycleEvent {
        operation = Objects.requireNonNull(operation, "operation");
        targetWorkspaceId = Objects.requireNonNull(targetWorkspaceId, "targetWorkspaceId");
        beforeStatus = Objects.requireNonNull(beforeStatus, "beforeStatus");
        if (operation == Operation.SWITCH && targetWorkspaceId.isEmpty()) {
            throw new IllegalArgumentException("targetWorkspaceId must be present for SWITCH");
        }
        if (operation != Operation.SWITCH && targetWorkspaceId.isPresent()) {
            throw new IllegalArgumentException("targetWorkspaceId must be empty for " + operation);
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    /** Workspace write operation covered by {@link WorkspaceLifecycleEvent}. */
    public enum Operation {
        /** Switching the active workspace via {@link WorkspaceService#switchTo(WorkspaceId)}. */
        SWITCH,
        /** Saving the current layout as the default via {@link WorkspaceService#updateDefault()}. */
        UPDATE_DEFAULT,
        /** Resetting the current workspace layout to its default via {@link WorkspaceService#resetToDefault()}. */
        RESET_DEFAULT
    }

    /**
     * Sealed event family covering the synchronous {@link BeforeVeto} pre-mutation veto, the
     * synchronous {@link Before} observation (dispatched on the EDT with
     * {@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}; non-cancellable and must not
     * block the UI thread), and the asynchronous {@link On} and {@link After} phase observations
     * ({@link TurboismEvent.DeliveryMode#ASYNC}) for a workspace mutation.
     */
    public sealed interface Family extends TurboismEvent permits BeforeVeto, Before, On, After {}

    /**
     * Synchronous pre-mutation veto state published on the EDT before touching the host workspace.
     *
     * <p>A subscriber granted {@code turboism.ui.workspace.intercept} may veto the workspace
     * mutation via {@link #cancel(String)} within the synchronous callback scope; the first
     * supplied reason is retained and prevents the host write from running.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    public static final class BeforeVeto implements Family, CancellableEvent {

        private final WorkspaceLifecycleEvent transition;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param transition the pending workspace transition
         */
        public BeforeVeto(final WorkspaceLifecycleEvent transition) {
            this(transition, null);
        }

        private BeforeVeto(final WorkspaceLifecycleEvent transition, final CallbackScope callbackScope) {
            this.transition = Objects.requireNonNull(transition, "transition");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous workspace mutation veto.
         *
         * @param transition the pending workspace transition
         * @return the callback scope and its event
         */
        public static Callback openCallback(final WorkspaceLifecycleEvent transition) {
            return new Callback(transition);
        }

        /**
         * Returns the pending workspace transition descriptor.
         *
         * @return the pending transition
         */
        public WorkspaceLifecycleEvent transition() {
            return transition;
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

            private Callback(final WorkspaceLifecycleEvent transition) {
                event = new BeforeVeto(transition, scope);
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
                            "Workspace lifecycle before-veto mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * Synchronous observation published on the EDT after veto checks pass and immediately before
     * the host workspace mutation executes ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION});
     * non-cancellable and must not block the UI thread.
     *
     * @param transition the workspace transition descriptor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    public record Before(WorkspaceLifecycleEvent transition) implements Family {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param transition the workspace transition descriptor
         */
        public Before {
            transition = Objects.requireNonNull(transition, "transition");
        }
    }

    /**
     * Asynchronous observation published when the admitted workspace mutation begins executing.
     *
     * @param transition the workspace transition descriptor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record On(WorkspaceLifecycleEvent transition) implements Family {
        /**
         * Creates a new {@code On} instance.
         *
         * @param transition the workspace transition descriptor
         */
        public On {
            transition = Objects.requireNonNull(transition, "transition");
        }
    }

    /**
     * Asynchronous observation published once an admitted workspace mutation settles, whether it
     * changed the workspace, produced no change, or failed.
     *
     * @param transition the workspace transition descriptor captured before execution
     * @param result the final operation result including post-operation status and diagnostic code
     * @param durationNanos wall-clock duration in nanoseconds, never negative
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record After(WorkspaceLifecycleEvent transition, WorkspaceOperationResult result, long durationNanos)
            implements Family {
        /**
         * Creates a new {@code After} instance.
         *
         * @param transition the workspace transition descriptor
         * @param result the settled operation result
         * @param durationNanos wall-clock duration in nanoseconds, never negative
         */
        public After {
            transition = Objects.requireNonNull(transition, "transition");
            result = Objects.requireNonNull(result, "result");
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
        }
    }
}
