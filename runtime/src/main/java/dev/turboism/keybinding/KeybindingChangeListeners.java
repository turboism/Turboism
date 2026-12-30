package dev.turboism.keybinding;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link RuntimeEventBroker}-backed registry for keybinding mutation notifications.
 *
 * <p>Listeners are always dispatched through the attached {@link RuntimeEventBroker} outside the
 * keybinding table lock. In a scheduled runtime session, {@link RuntimeEventBroker#publishRuntime}
 * enqueues deliveries into each subscribed owner's mailbox so plugin callbacks never run inline on
 * the host EDT. Standalone tests without an attached session broker fall back to
 * {@link RuntimeEventBroker#synchronousOnly()} while retaining per-subscriber failure isolation.</p>
 */
final class KeybindingChangeListeners {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.keybinding-service";
    private static final String PLUGIN_LISTENER_OPERATION_ID = "action-catalog.subscribe-shortcut-changes";

    /** Internal event published whenever keybinding rows or effective shortcuts change. */
    record KeybindingChangedInternalEvent(RuntimeKeybindingService source) implements EventBus.TurboismEvent {}

    private record InternalBinding(long id, Runnable listener, Registration registration) {}

    private final RuntimeKeybindingService source;
    private final Object listenerLock = new Object();
    private final List<InternalBinding> internalBindings = new ArrayList<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextListenerId;
    private volatile boolean closed;

    KeybindingChangeListeners(final RuntimeKeybindingService source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Attaches the session event broker used to dispatch keybinding change notifications.
     * Existing internal-owner subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (listenerLock) {
            if (closed || eventBroker == target) {
                return;
            }
            eventBroker = target;
            internalOwner = target.pluginOwner(INTERNAL_OWNER_ID);
            final List<InternalBinding> existing = List.copyOf(internalBindings);
            internalBindings.clear();
            for (final InternalBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                internalBindings.add(bindInternalLocked(binding.id(), binding.listener()));
            }
        }
        for (final Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    Registration add(final Runnable listener) {
        final Runnable target = Objects.requireNonNull(listener, "listener");
        final long id;
        synchronized (listenerLock) {
            if (closed) {
                return () -> {};
            }
            id = ++nextListenerId;
            internalBindings.add(bindInternalLocked(id, target));
        }
        return () -> removeInternalListener(id);
    }

    Registration add(final PluginEventOwnerKey owner, final Runnable listener) {
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final Runnable target = Objects.requireNonNull(listener, "listener");
        final RuntimeEventBroker broker;
        synchronized (listenerLock) {
            if (closed) {
                return () -> {};
            }
            broker = eventBroker;
        }
        // Plugin-owned subscriptions are held solely by the broker's subscription registry so
        // closing either the returned Registration (via DisposableScope) or the broker Owner
        // releases all strong references to the plugin listener immediately.
        return broker.subscribeInternal(
                ownerKey,
                KeybindingChangedInternalEvent.class,
                EventPriority.NORMAL,
                PLUGIN_LISTENER_OPERATION_ID,
                event -> {
                    if (event.source() == source) {
                        target.run();
                    }
                });
    }

    void notifyAllChanged() {
        final RuntimeEventBroker broker;
        synchronized (listenerLock) {
            if (closed) {
                return;
            }
            broker = eventBroker;
        }
        broker.publishRuntime(new KeybindingChangedInternalEvent(source));
    }

    void close() {
        final List<Registration> toClose = new ArrayList<>();
        synchronized (listenerLock) {
            closed = true;
            for (final InternalBinding binding : internalBindings) {
                toClose.add(binding.registration());
            }
            internalBindings.clear();
        }
        for (final Registration registration : toClose) {
            registration.close();
        }
    }

    private InternalBinding bindInternalLocked(final long id, final Runnable listener) {
        final Registration registration = eventBroker.subscribeInternal(
                internalOwner, KeybindingChangedInternalEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == source) {
                        listener.run();
                    }
                });
        return new InternalBinding(id, listener, registration);
    }

    private void removeInternalListener(final long id) {
        Registration toClose = null;
        synchronized (listenerLock) {
            for (int i = 0; i < internalBindings.size(); i++) {
                if (internalBindings.get(i).id() == id) {
                    toClose = internalBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }
}
