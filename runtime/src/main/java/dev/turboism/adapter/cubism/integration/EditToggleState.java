package dev.turboism.adapter.cubism.integration;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Turboism-side state source for the native edit checkbox.
 *
 * <p>Mirrors the role the remote-connect checkbox's selected state plays for remote
 * connections: a single global boolean the dialog shows and the approval layer consults.
 * The default is {@code false} — fail closed, matching the no-native-edit-approval posture
 * of low-version hosts. Nothing here persists or grants anything by itself; the
 * {@link NativeEditToggleInjector} drives it from the injected checkbox's item events, and
 * {@link EditToggleApprovalGate} answers the bridge's approval queries from this state.</p>
 */
public final class EditToggleState implements AutoCloseable {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.edit-toggle-state";

    private record StateChangedEvent(EditToggleState source, boolean enabled) implements EventBus.TurboismEvent {}

    /** Listener notified on the event thread that produced the change (today: the EDT). */
    @FunctionalInterface
    public interface Listener {

        /**
         * Called once per effective state transition, never for no-op writes.
         *
         * @param enabled whether enabled is enabled
         */
        void editToggleChanged(boolean enabled);
    }

    private final AtomicBoolean enabled = new AtomicBoolean(false);
    private final Object listenerLock = new Object();
    private final List<ListenerBinding> listeners = new ArrayList<>();
    private volatile RuntimeEventBroker eventBroker;

    /** Creates an edit-toggle state backed by a synchronous fallback broker until attached. */
    public EditToggleState() {
        this(RuntimeEventBroker.synchronousOnly());
    }

    /**
     * Creates an edit-toggle state backed by the supplied {@link RuntimeEventBroker}.
     *
     * @param eventBroker runtime event broker, or {@code null} to use the synchronous fallback
     */
    public EditToggleState(final RuntimeEventBroker eventBroker) {
        this.eventBroker = eventBroker != null ? eventBroker : RuntimeEventBroker.synchronousOnly();
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for state transition notifications, rebinding
     * any active listeners seamlessly.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (listenerLock) {
            if (eventBroker == broker) {
                return;
            }
            eventBroker = broker;
            for (final ListenerBinding binding : listeners) {
                binding.rebindLocked(broker);
            }
        }
    }

    /** {@return the current edit-toggle state; {@code false} until a verified toggle flips it} */
    public boolean isEnabled() {
        return enabled.get();
    }

    /**
     * Sets the toggle state and notifies listeners on transitions. Called by the injected
     * checkbox's item listener on the EDT; safe to call from any thread.
     *
     * @param value whether value is enabled
     */
    public void setEnabled(final boolean value) {
        if (enabled.compareAndSet(!value, value)) {
            eventBroker.publishRuntimeSync(new StateChangedEvent(this, value));
        }
    }

    /**
     * Registers {@code listener} for state transitions and returns a {@link Registration} that
     * unsubscribes it when closed. Never invoked for no-op writes.
     *
     * @param listener transition listener
     * @return registration handle that removes the listener when closed
     */
    public Registration subscribe(final Listener listener) {
        final Listener target = Objects.requireNonNull(listener, "listener");
        final ListenerBinding binding = new ListenerBinding(this, target);
        synchronized (listenerLock) {
            binding.rebindLocked(eventBroker);
            listeners.add(binding);
        }
        return () -> {
            synchronized (listenerLock) {
                if (listeners.remove(binding)) {
                    binding.closeLocked();
                }
            }
        };
    }

    /**
     * Registers {@code listener} for state transitions; never invoked for no-op writes.
     *
     * @param listener the listener
     */
    public void addListener(final Listener listener) {
        subscribe(listener);
    }

    /**
     * Closes all active listener registrations (including legacy {@link #addListener(Listener)}
     * registrations) and detaches from any attached live {@link RuntimeEventBroker}.
     */
    @Override
    public void close() {
        synchronized (listenerLock) {
            for (final ListenerBinding binding : listeners) {
                binding.closeLocked();
            }
            listeners.clear();
            eventBroker = RuntimeEventBroker.synchronousOnly();
        }
    }

    private static final class ListenerBinding {
        private final EditToggleState source;
        private final Listener listener;
        private Registration registration;

        private ListenerBinding(final EditToggleState source, final Listener listener) {
            this.source = source;
            this.listener = listener;
        }

        private void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            final PluginEventOwnerKey owner = broker.pluginOwner(INTERNAL_OWNER_ID);
            registration = broker.subscribeInternal(owner, StateChangedEvent.class, EventPriority.NORMAL, event -> {
                if (event.source() == source) {
                    listener.editToggleChanged(event.enabled());
                }
            });
        }

        private void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }
}
