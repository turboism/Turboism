package dev.turboism.ui.action;

import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Shared action-router catalog keyed by the contribution owner's plugin ID. */
public final class RuntimeEditorUiActionRouter implements EditorUiActionRouter, AutoCloseable {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.editor-ui-action-router";

    private record CatalogChangedEvent(RuntimeEditorUiActionRouter source) implements EventBus.TurboismEvent {}

    private record ListenerBinding(long id, Runnable listener, Registration registration) {}

    private final ConcurrentHashMap<String, java.util.concurrent.CopyOnWriteArrayList<ActionRegistry>> registries =
            new ConcurrentHashMap<>();
    private final Object listenerLock = new Object();
    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextListenerId;
    private volatile boolean closed;

    /**
     * Attaches the session event broker used to dispatch action catalog change notifications.
     * Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (listenerLock) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (ListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.id(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Adds an action registry under the contributing plugin's ID. Several registries may be held
     * for one plugin; they are kept in registration order and all are consulted on invoke.
     *
     * @param pluginId owner of the contribution; must not be blank
     * @param registry registry to consult for this owner's actions
     * @return a registration that removes exactly this registry, dropping the owner's entry once
     *     its last registry is gone; safe to call after the router is closed
     * @throws IllegalStateException if the router is already closed
     * @throws NullPointerException if {@code registry} is null
     */
    public Registration register(final String pluginId, final ActionRegistry registry) {
        final String owner = Requirements.text(pluginId, "pluginId");
        final ActionRegistry requested = Objects.requireNonNull(registry, "registry");
        if (closed) {
            throw new IllegalStateException("Editor UI action router is closed");
        }
        final java.util.concurrent.CopyOnWriteArrayList<ActionRegistry> owners =
                registries.computeIfAbsent(owner, ignored -> new java.util.concurrent.CopyOnWriteArrayList<>());
        owners.add(requested);
        notifyChanged();
        return () -> {
            owners.remove(requested);
            if (owners.isEmpty()) {
                registries.remove(owner, owners);
            }
            notifyChanged();
        };
    }

    /**
     * Adds a listener invoked inline whenever an owner's registry set changes (register and
     * unregister). The runtime keybinding service listens here so action bindings appear and
     * disappear with their registrations; listeners must be cheap and non-blocking.
     *
     * @return a registration that removes the listener
     * @param listener the listener
     */
    public Registration listen(final Runnable listener) {
        final Runnable target = Objects.requireNonNull(listener, "listener");
        final long id;
        synchronized (listenerLock) {
            if (closed) {
                return () -> {};
            }
            id = ++nextListenerId;
            listenerBindings.add(bindListenerLocked(id, target));
        }
        return () -> removeListener(id);
    }

    private void notifyChanged() {
        final RuntimeEventBroker broker;
        synchronized (listenerLock) {
            broker = eventBroker;
        }
        broker.publishRuntimeSync(new CatalogChangedEvent(this));
    }

    private ListenerBinding bindListenerLocked(final long id, final Runnable listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, CatalogChangedEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == this) {
                        listener.run();
                    }
                });
        return new ListenerBinding(id, listener, registration);
    }

    private void removeListener(final long id) {
        Registration toClose = null;
        synchronized (listenerLock) {
            for (int i = 0; i < listenerBindings.size(); i++) {
                if (listenerBindings.get(i).id() == id) {
                    toClose = listenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    @Override
    public void invoke(final String pluginId, final String actionId) {
        invoke(pluginId, actionId, EditorUiActionRouter.emptyContext());
    }

    @Override
    public void invoke(final String pluginId, final String actionId, final Optional<UiActionEvent> event) {
        invoke(pluginId, actionId, EditorUiActionRouter.context(Objects.requireNonNull(event, "event")));
    }

    /** Routes an action with a typed runtime-owned invocation context. */
    @Override
    public void invoke(final String pluginId, final String actionId, final ActionRegistry.ActionContext context) {
        if (closed) {
            return;
        }
        final java.util.List<ActionRegistry> owners = registries.get(Requirements.text(pluginId, "pluginId"));
        if (owners == null || owners.isEmpty()) {
            return;
        }
        final ActionRegistry registry = owners.get(owners.size() - 1);
        if (!(registry instanceof RuntimeActionRegistry runtime)) {
            throw new IllegalStateException("Editor UI actions require a runtime-owned action registry");
        }
        runtime.execute(Requirements.text(actionId, "actionId"), Objects.requireNonNull(context, "context"));
    }

    /**
     * Returns a detached copy of the registered action registries keyed by owner plugin id,
     * in registration order. The runtime keybinding service enumerates this to expose every
     * registered action as a bindable row; as with {@link #invoke}, only the last registry
     * per owner is consulted.
     *
     * @return the snapshot
     */
    public java.util.Map<String, java.util.List<ActionRegistry>> snapshot() {
        final java.util.Map<String, java.util.List<ActionRegistry>> copy = new java.util.LinkedHashMap<>();
        registries.forEach((owner, owners) -> copy.put(owner, java.util.List.copyOf(owners)));
        return java.util.Collections.unmodifiableMap(copy);
    }

    @Override
    public void close() {
        final List<Registration> toClose = new ArrayList<>();
        synchronized (listenerLock) {
            closed = true;
            for (ListenerBinding binding : listenerBindings) {
                toClose.add(binding.registration());
            }
            listenerBindings.clear();
        }
        for (Registration registration : toClose) {
            registration.close();
        }
        registries.clear();
    }
}
