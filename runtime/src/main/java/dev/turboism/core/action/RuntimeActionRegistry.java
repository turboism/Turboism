package dev.turboism.core.action;

import dev.turboism.core.diagnostics.StartupReport;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Runtime implementation of {@link ActionRegistry}.
 *
 * <p>Action handlers are stored keyed by action ID and executed asynchronously
 * through the {@link RuntimeScheduler} so that the invoker thread never runs
 * plugin handler code inline.
 *
 * <p>Duplicate action IDs are handled deterministically: the most recent
 * registration wins, the previous registration handle becomes a no-op, and a
 * diagnostic warning is emitted.
 */
public final class RuntimeActionRegistry implements ActionRegistry {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.action-registry";

    private record CatalogChangedEvent(RuntimeActionRegistry source) implements EventBus.TurboismEvent {}

    private final RuntimeScheduler scheduler;
    private final Consumer<StartupReport.DiagnosticProblem> diagnosticSink;
    private final String ownerPluginId;
    private final PermissionChecker permissionChecker;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey internalOwner;
    private final ConcurrentHashMap<String, RegisteredAction> actions = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code RuntimeActionRegistry} instance.
     *
     * @param scheduler the scheduler
     * @param diagnosticSink the diagnostic sink
     * @param ownerPluginId the owner plugin id
     * @param permissionChecker the permission checker
     */
    public RuntimeActionRegistry(
            RuntimeScheduler scheduler,
            Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            String ownerPluginId,
            PermissionChecker permissionChecker) {
        this(scheduler, diagnosticSink, ownerPluginId, permissionChecker, null);
    }

    /**
     * Creates a new {@code RuntimeActionRegistry} instance.
     *
     * @param scheduler the scheduler
     * @param diagnosticSink the diagnostic sink
     * @param ownerPluginId the owner plugin id
     * @param permissionChecker the permission checker
     * @param eventBroker the event broker
     */
    public RuntimeActionRegistry(
            RuntimeScheduler scheduler,
            Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            String ownerPluginId,
            PermissionChecker permissionChecker,
            RuntimeEventBroker eventBroker) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.ownerPluginId = Objects.requireNonNull(ownerPluginId, "ownerPluginId");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.eventBroker = eventBroker != null ? eventBroker : RuntimeEventBroker.synchronousOnly();
        this.internalOwner = this.eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    }

    @Override
    public Registration register(String id, Action action) {
        String key = Requirements.text(id, "id");
        Objects.requireNonNull(action, "action");
        permissionChecker.check(PermissionIds.TURBOISM_ACTION_REGISTER, "action.register");

        RegistrationHandle handle = new RegistrationHandle(key);
        RegisteredAction registered = new RegisteredAction(action, handle);
        RegisteredAction previous = actions.put(key, registered);
        if (previous != null) {
            // The previous registration is superseded; closing it is now a no-op.
            previous.handle().invalidate();
            emitDuplicate(key);
        }
        notifyChanged();
        return handle;
    }

    /**
     * Adds a listener invoked inline whenever the registered action set changes (register and
     * unregister). The runtime keybinding service listens here so action rows and their
     * bindings appear and disappear with their registrations; listeners must be cheap and
     * non-blocking.
     *
     * @return a registration that removes the listener
     * @param listener the listener
     */
    public Registration listen(Runnable listener) {
        final Runnable target = Objects.requireNonNull(listener, "listener");
        return eventBroker.subscribeInternal(internalOwner, CatalogChangedEvent.class, EventPriority.NORMAL, event -> {
            if (event.source() == this) {
                target.run();
            }
        });
    }

    private void notifyChanged() {
        eventBroker.publishRuntimeSync(new CatalogChangedEvent(this));
    }

    /**
     * Executes the action registered under {@code id} asynchronously.
     *
     * <p>If no action is registered for the ID, a diagnostic warning is
     * emitted and the call returns without scheduling work. An accepted
     * invocation publishes {@code Before} before the handler is queued,
     * {@code On} when the handler actually starts, and {@code After} once it
     * settles — so an observer sees the acceptance decision and the settled
     * outcome as separate facts.
     *
     * @param id the id
     * @param context the context
     */
    public void execute(String id, ActionContext context) {
        String key = Requirements.text(id, "id");
        Objects.requireNonNull(context, "context");
        permissionChecker.check(PermissionIds.TURBOISM_ACTION_REGISTER, "action.execute");

        RegisteredAction registered = actions.get(key);
        if (registered == null) {
            emitNotFound(key);
            return;
        }

        final ActionInvocationEvent invocation = invocationOf(key, context);
        if (eventBroker != null) {
            final java.util.Optional<String> veto =
                    eventBroker.publishRuntimeCancellableScoped(ActionInvocationEvent.BeforeVeto.class, () -> {
                        final ActionInvocationEvent.BeforeVeto.Callback callback =
                                ActionInvocationEvent.BeforeVeto.openCallback(invocation);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public ActionInvocationEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                return;
            }
        }
        final Action handler = registered.action();
        PluginTask task = new PluginTask("action.handle", ownerPluginId, "action:" + key, "none");
        scheduler.dispatchAction(task, () -> runHandler(invocation, handler, context), () -> {});
    }

    /**
     * Runs one accepted handler and publishes the accepted, started and settled states.
     *
     * <p>Every phase is published from this lane so the order is deterministic: an invoker-thread
     * publication would race the handler start. A dispatch the scheduler refused never reaches this
     * method, so no phase is published for an invocation that never ran.</p>
     */
    private void runHandler(final ActionInvocationEvent invocation, final Action handler, final ActionContext context) {
        publishRuntimeSync(new ActionInvocationEvent.Before(invocation));
        if (hasExactObserversFor(ActionInvocationEvent.class)) {
            publishRuntime(invocation);
        }
        publishRuntime(new ActionInvocationEvent.On(invocation));
        final long startedNanos = System.nanoTime();
        try {
            handler.handler().accept(context);
            publish(invocation, true, System.nanoTime() - startedNanos, java.util.Optional.empty());
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            publish(
                    invocation,
                    false,
                    System.nanoTime() - startedNanos,
                    java.util.Optional.of(failure.getClass().getName()));
            throw failure;
        }
    }

    private void publish(
            final ActionInvocationEvent invocation,
            final boolean succeeded,
            final long durationNanos,
            final java.util.Optional<String> failureType) {
        publishRuntime(new ActionInvocationEvent.After(invocation, succeeded, durationNanos, failureType));
    }

    private boolean hasExactObserversFor(final Class<? extends dev.turboism.sdk.event.TurboismEvent> eventType) {
        final RuntimeEventBroker broker = eventBroker;
        return broker != null && broker.hasExactObserversFor(eventType);
    }

    private void publishRuntime(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            try {
                broker.publishRuntime(event);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                // Observation publication never changes whether the action ran.
            }
        }
    }

    private void publishRuntimeSync(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            try {
                broker.publishRuntimeSync(event);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                // Observation publication never changes whether the action ran.
            }
        }
    }

    private ActionInvocationEvent invocationOf(final String key, final ActionContext context) {
        return new ActionInvocationEvent(
                ownerPluginId,
                key,
                context.uiEvent(),
                context.contextMenuSelection().isPresent(),
                context.panelTabSelection().isPresent());
    }

    /**
     * Returns a detached copy of the currently registered actions keyed by action id.
     * The runtime keybinding service enumerates this to offer every action as a bindable
     * row; the returned actions are the live objects so their labels and declared default
     * shortcuts are read at snapshot time.
     *
     * @return the snapshot
     */
    public java.util.Map<String, Action> snapshot() {
        final java.util.Map<String, Action> copy = new java.util.LinkedHashMap<>();
        actions.forEach((id, registered) -> copy.put(id, registered.action()));
        return java.util.Collections.unmodifiableMap(copy);
    }

    private void emitDuplicate(String id) {
        diagnosticSink.accept(new StartupReport.DiagnosticProblem(
                "ACTION_DUPLICATE_ID",
                "Action ID '%s' was re-registered; previous registration has been replaced.".formatted(id),
                "action://" + id,
                StartupReport.Severity.WARNING));
    }

    private void emitNotFound(String id) {
        diagnosticSink.accept(new StartupReport.DiagnosticProblem(
                "ACTION_NOT_FOUND",
                "No action registered for ID '%s'.".formatted(id),
                "action://" + id,
                StartupReport.Severity.WARNING));
    }

    private record RegisteredAction(Action action, RegistrationHandle handle) {}

    private final class RegistrationHandle implements Registration {
        private final String id;
        private volatile boolean valid;

        private RegistrationHandle(String id) {
            this.id = id;
            this.valid = true;
        }

        private void invalidate() {
            valid = false;
        }

        @Override
        public void close() {
            if (!valid) {
                return;
            }
            valid = false;
            actions.computeIfPresent(id, (key, registered) -> registered.handle() == this ? null : registered);
            notifyChanged();
        }
    }
}
