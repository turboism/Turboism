package dev.turboism.ui.workspace;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Serializes all workspace reads and mutations against a single connected
 * {@link WorkspaceHostProvider}, running every host touch on the AWT event
 * dispatch thread.
 *
 * <p>The coordinator fails closed rather than propagating host trouble: a
 * missing provider, a closed coordinator, a provider replaced reentrantly
 * during an operation, or a {@link RuntimeException} out of the host all
 * produce an unavailable or failed result with a stable reason code
 * instead of an exception. State read from a provider that was swapped out
 * mid-operation is never returned.</p>
 */
public final class WorkspaceCoordinator implements AutoCloseable {
    private static final WorkspaceStatus UNAVAILABLE = new WorkspaceStatus(
            WorkspaceStatus.Availability.UNAVAILABLE,
            Optional.empty(),
            List.of(),
            Optional.of("workspace.provider.unavailable"));

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final Object monitor = new Object();
    private volatile RuntimeEventBroker eventBroker;
    private WorkspaceHostProvider provider;
    private boolean closed;

    /**
     * Attaches the session {@link RuntimeEventBroker} used for Runtime-owned workspace lifecycle
     * and veto events.
     *
     * @param broker the session event broker
     * @throws NullPointerException if {@code broker} is {@code null}
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        synchronized (monitor) {
            if (closed) {
                return;
            }
            eventBroker = target;
        }
    }

    /**
     * Installs the provider all later operations run against, replacing any
     * previously connected one.
     *
     * @param value provider to connect
     * @throws IllegalStateException if the coordinator is already closed
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public void connect(final WorkspaceHostProvider value) {
        final WorkspaceHostProvider replaced;
        synchronized (monitor) {
            requireOpen();
            final WorkspaceHostProvider next = Objects.requireNonNull(value, "provider");
            replaced = provider != next ? provider : null;
            provider = next;
        }
        if (replaced != null) {
            notifyUnavailable(replaced);
        }
    }

    /**
     * Removes the given provider if it is still the connected one; a stale
     * provider is ignored, so a late disconnect cannot detach a newer one.
     *
     * @param value provider to detach
     */
    public void disconnect(final WorkspaceHostProvider value) {
        final WorkspaceHostProvider detached;
        synchronized (monitor) {
            if (provider == value) {
                detached = provider;
                provider = null;
            } else {
                detached = null;
            }
        }
        if (detached != null) {
            notifyUnavailable(detached);
        }
    }

    /**
     * @return {@code true} while the coordinator is open with a host provider
     *         installed — the only state in which workspace operations observe
     *         the host instead of returning the unavailable result
     */
    public boolean isAvailable() {
        synchronized (monitor) {
            return !closed && provider != null;
        }
    }

    /**
     * Provider identity selection, the host operation, and the post-state read are serialized
     * against connect/disconnect/close by holding the monitor at the EDT execution point. The
     * monitor is never held while dispatching to or waiting for the EDT, so a caller thread
     * blocked in {@link #dispatchOnEdt} cannot deadlock a concurrent disconnect.
     *
     * @return the current
     */
    public WorkspaceStatus current() {
        try {
            return dispatchOnEdt(() -> {
                synchronized (monitor) {
                    if (closed) return UNAVAILABLE;
                    final WorkspaceHostProvider active = provider;
                    if (active == null) return UNAVAILABLE;
                    try {
                        final WorkspaceStatus status = active.readStatus();
                        // A read that reentrantly replaces/disconnects the provider must not return
                        // stale state.
                        return provider == active && !closed ? status : UNAVAILABLE;
                    } catch (RuntimeException exception) {
                        notifyUnavailable(active);
                        return UNAVAILABLE;
                    }
                }
            });
        } catch (RuntimeException exception) {
            return UNAVAILABLE;
        }
    }

    /**
     * Asks the host to activate a workspace.
     *
     * @param workspaceId workspace to switch to
     * @return the outcome together with the workspace status observed
     *     afterwards; {@code UNAVAILABLE} when no provider is connected, and
     *     {@code FAILED} when the host operation threw or the provider was
     *     replaced mid-operation
     * @throws NullPointerException if {@code workspaceId} is {@code null}
     */
    public WorkspaceOperationResult switchTo(final WorkspaceId workspaceId) {
        Objects.requireNonNull(workspaceId, "workspaceId");
        return mutate(
                WorkspaceLifecycleEvent.Operation.SWITCH,
                Optional.of(workspaceId),
                provider -> provider.switchTo(workspaceId));
    }

    /**
     * Asks the host to overwrite the default workspace layout with the current
     * one.
     *
     * @return the outcome and the status observed afterwards, failing closed
     *     the same way as {@link #switchTo}
     */
    public WorkspaceOperationResult updateDefault() {
        return mutate(
                WorkspaceLifecycleEvent.Operation.UPDATE_DEFAULT,
                Optional.empty(),
                WorkspaceHostProvider::updateDefault);
    }

    /**
     * Asks the host to discard the current layout and restore the default.
     *
     * @return the outcome and the status observed afterwards, failing closed
     *     the same way as {@link #switchTo}
     */
    public WorkspaceOperationResult resetToDefault() {
        return mutate(
                WorkspaceLifecycleEvent.Operation.RESET_DEFAULT,
                Optional.empty(),
                WorkspaceHostProvider::resetToDefault);
    }

    /**
     * Executes a menu-driven workspace command (such as {@code RESET_CURRENT_WORKSPACE_LAYOUT} or
     * {@code STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT}) inside the full
     * {@link WorkspaceLifecycleEvent} lifecycle ({@code BeforeVeto} -> {@code Before} -> action ->
     * {@code On} -> {@code After}), coordinating with any ambient
     * {@link DeferredSemanticLifecycleScope}.
     *
     * @param <T> command result type
     * @param operationType workspace operation kind
     * @param onVetoed supplier producing the rejected result when vetoed
     * @param action host command action to execute when admitted
     * @param succeededPredicate predicate classifying whether the action result succeeded
     * @return the vetoed or executed result
     */
    public <T> T runCommandLifecycle(
            final WorkspaceLifecycleEvent.Operation operationType,
            final Supplier<T> onVetoed,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operationType, "operationType");
        Objects.requireNonNull(onVetoed, "onVetoed");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (ACTIVE_DEPTH.get() > 0) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final WorkspaceStatus beforeStatus = readCurrentStatusSafely();
        final WorkspaceLifecycleEvent transition =
                new WorkspaceLifecycleEvent(operationType, Optional.empty(), beforeStatus);
        if (publishBeforeVeto(broker, transition).isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return onVetoed.get();
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final long startedNanos = System.nanoTime();
                    publishPhaseSync(broker, new WorkspaceLifecycleEvent.Before(transition));
                    boolean succeeded = false;
                    try {
                        final T result = runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            if (broker.hasExactObserversFor(WorkspaceLifecycleEvent.class)) {
                                publishPhase(broker, transition);
                            }
                            publishPhase(broker, new WorkspaceLifecycleEvent.On(transition));
                        }
                        return result;
                    } finally {
                        final WorkspaceStatus afterStatus = readCurrentStatusSafely();
                        final WorkspaceOperationResult settled = succeeded
                                ? new WorkspaceOperationResult(
                                        WorkspaceOperationResult.Outcome.CHANGED, afterStatus, Optional.empty())
                                : new WorkspaceOperationResult(
                                        WorkspaceOperationResult.Outcome.FAILED,
                                        afterStatus,
                                        Optional.of("workspace.operation.failed"));
                        final long durationNanos = Math.max(0L, System.nanoTime() - startedNanos);
                        publishPhase(broker, new WorkspaceLifecycleEvent.After(transition, settled, durationNanos));
                    }
                },
                succeededPredicate);
    }

    private WorkspaceStatus readCurrentStatusSafely() {
        synchronized (monitor) {
            if (closed || provider == null) {
                return UNAVAILABLE;
            }
            return safeStatus(provider);
        }
    }

    private static <T> T runWithinActiveScope(final Supplier<T> action) {
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    private WorkspaceOperationResult mutate(
            final WorkspaceLifecycleEvent.Operation operationType,
            final Optional<WorkspaceId> targetWorkspaceId,
            final Operation operation) {
        try {
            return dispatchOnEdt(() -> {
                synchronized (monitor) {
                    if (closed) return unavailableResult();
                    final WorkspaceHostProvider active = provider;
                    if (active == null) return unavailableResult();
                    final RuntimeEventBroker broker = eventBroker;
                    if (broker == null) {
                        return executeWithoutEvents(active, operation);
                    }
                    return executeWithEvents(broker, active, operationType, targetWorkspaceId, operation);
                }
            });
        } catch (RuntimeException exception) {
            return new WorkspaceOperationResult(
                    WorkspaceOperationResult.Outcome.FAILED, UNAVAILABLE, Optional.of("workspace.operation.failed"));
        }
    }

    private WorkspaceOperationResult executeWithoutEvents(
            final WorkspaceHostProvider active, final Operation operation) {
        try {
            final WorkspaceOperationResult.Outcome outcome = operation.run(active);
            if (provider != active || closed) {
                // Reentrant replacement during the host operation: fail closed without
                // reading post-state from the stale provider.
                return replacedResult();
            }
            final WorkspaceStatus status = active.readStatus();
            if (provider != active || closed) {
                // The post-state read reentrantly replaced the provider: never return
                // stale state.
                return replacedResult();
            }
            return new WorkspaceOperationResult(outcome, status, Optional.empty());
        } catch (RuntimeException exception) {
            notifyUnavailable(active);
            if (provider != active || closed) {
                // The operation reentrantly replaced the provider before throwing:
                // never touch or return state from the stale provider.
                return replacedResult();
            }
            return new WorkspaceOperationResult(
                    WorkspaceOperationResult.Outcome.FAILED,
                    safeStatus(active),
                    Optional.of("workspace.operation.failed"));
        }
    }

    private WorkspaceOperationResult executeWithEvents(
            final RuntimeEventBroker broker,
            final WorkspaceHostProvider active,
            final WorkspaceLifecycleEvent.Operation operationType,
            final Optional<WorkspaceId> targetWorkspaceId,
            final Operation operation) {
        final WorkspaceStatus beforeStatus;
        try {
            beforeStatus = active.readStatus();
        } catch (RuntimeException exception) {
            notifyUnavailable(active);
            if (provider != active || closed) {
                return replacedResult();
            }
            return new WorkspaceOperationResult(
                    WorkspaceOperationResult.Outcome.FAILED, UNAVAILABLE, Optional.of("workspace.operation.failed"));
        }
        if (provider != active || closed) {
            return replacedResult();
        }

        final WorkspaceLifecycleEvent transition =
                new WorkspaceLifecycleEvent(operationType, targetWorkspaceId, beforeStatus);
        final Optional<String> veto = publishBeforeVeto(broker, transition);
        if (provider != active || closed) {
            return replacedResult();
        }
        if (veto.isPresent()) {
            return new WorkspaceOperationResult(
                    WorkspaceOperationResult.Outcome.VETOED, beforeStatus, Optional.of("workspace.operation.vetoed"));
        }

        final long startedNanos = System.nanoTime();
        publishPhaseSync(broker, new WorkspaceLifecycleEvent.Before(transition));
        WorkspaceOperationResult result = null;
        try {
            if (provider != active || closed) {
                result = replacedResult();
                return result;
            }
            if (broker.hasExactObserversFor(WorkspaceLifecycleEvent.class)) {
                publishPhase(broker, transition);
            }
            publishPhase(broker, new WorkspaceLifecycleEvent.On(transition));
            final WorkspaceOperationResult.Outcome outcome = operation.run(active);
            if (provider != active || closed) {
                result = replacedResult();
                return result;
            }
            final WorkspaceStatus status = active.readStatus();
            if (provider != active || closed) {
                result = replacedResult();
                return result;
            }
            result = new WorkspaceOperationResult(outcome, status, Optional.empty());
            return result;
        } catch (RuntimeException exception) {
            notifyUnavailable(active);
            if (provider != active || closed) {
                result = replacedResult();
                return result;
            }
            result = new WorkspaceOperationResult(
                    WorkspaceOperationResult.Outcome.FAILED,
                    safeStatus(active),
                    Optional.of("workspace.operation.failed"));
            return result;
        } finally {
            final WorkspaceOperationResult settled = result != null
                    ? result
                    : new WorkspaceOperationResult(
                            WorkspaceOperationResult.Outcome.FAILED,
                            UNAVAILABLE,
                            Optional.of("workspace.operation.failed"));
            final long durationNanos = Math.max(0L, System.nanoTime() - startedNanos);
            publishPhase(broker, new WorkspaceLifecycleEvent.After(transition, settled, durationNanos));
        }
    }

    private Optional<String> publishBeforeVeto(
            final RuntimeEventBroker broker, final WorkspaceLifecycleEvent transition) {
        try {
            return broker.publishRuntimeCancellableScoped(WorkspaceLifecycleEvent.BeforeVeto.class, () -> {
                final WorkspaceLifecycleEvent.BeforeVeto.Callback callback =
                        WorkspaceLifecycleEvent.BeforeVeto.openCallback(transition);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public WorkspaceLifecycleEvent.BeforeVeto event() {
                        return callback.event();
                    }

                    @Override
                    public void close() {
                        callback.close();
                    }
                };
            });
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    private void publishPhase(final RuntimeEventBroker broker, final TurboismEvent event) {
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishPhaseSync(final RuntimeEventBroker broker, final TurboismEvent event) {
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static WorkspaceOperationResult replacedResult() {
        return new WorkspaceOperationResult(
                WorkspaceOperationResult.Outcome.FAILED, UNAVAILABLE, Optional.of("workspace.provider.replaced"));
    }

    private WorkspaceStatus safeStatus(final WorkspaceHostProvider active) {
        try {
            final WorkspaceStatus status = active.readStatus();
            return provider == active && !closed ? status : UNAVAILABLE;
        } catch (RuntimeException ignored) {
            return UNAVAILABLE;
        }
    }

    private static WorkspaceOperationResult unavailableResult() {
        return new WorkspaceOperationResult(
                WorkspaceOperationResult.Outcome.UNAVAILABLE,
                UNAVAILABLE,
                Optional.of("workspace.provider.unavailable"));
    }

    @Override
    public void close() {
        final WorkspaceHostProvider detached;
        synchronized (monitor) {
            closed = true;
            detached = provider;
            provider = null;
        }
        if (detached != null) {
            notifyUnavailable(detached);
        }
    }

    private static void notifyUnavailable(final WorkspaceHostProvider target) {
        try {
            target.onUnavailable();
        } catch (RuntimeException ignored) {
            // Fail closed: withdrawal notifications must not break disconnect/close cleanup.
        }
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("Workspace coordinator is closed");
    }

    /** Runs the task on the AWT EDT and rethrows its failures on the caller thread. */
    static <T> T dispatchOnEdt(final Task<T> task) {
        return EdtDispatch.call("workspace EDT operation", task::run);
    }

    @FunctionalInterface
    private interface Operation {
        WorkspaceOperationResult.Outcome run(WorkspaceHostProvider provider);
    }

    @FunctionalInterface
    interface Task<T> {
        T run();
    }
}
