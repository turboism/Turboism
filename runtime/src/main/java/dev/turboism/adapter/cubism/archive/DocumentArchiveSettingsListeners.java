package dev.turboism.adapter.cubism.archive;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * {@link RuntimeEventBroker}-backed registry for {@link DocumentArchiveSettings} change
 * notifications.
 *
 * <p>All settings change listeners are routed through {@link DocumentArchiveSettingsChangedEvent}
 * on the active {@link RuntimeEventBroker}. When a session broker is attached, plugin listeners run
 * asynchronously in their owner mailbox with {@code cubism.archive.extension.settings.observe}
 * failure attribution and quarantine isolation, never blocking the {@code applySettings} caller
 * thread. When no session broker is attached (such as standalone unit tests or after session
 * shutdown), internal listeners fall back to {@link RuntimeEventBroker#synchronousOnly()} while
 * {@link #attachedEventBroker()} continues to report {@code null}.</p>
 */
final class DocumentArchiveSettingsListeners {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.document-archive-service";
    static final String PLUGIN_LISTENER_OPERATION_ID = "cubism.archive.extension.settings.observe";

    private record InternalBinding(long id, Consumer<DocumentArchiveSettings> listener, Registration registration) {}

    private final Object listenerLock = new Object();
    private final List<InternalBinding> internalBindings = new ArrayList<>();
    private final RuntimeEventBroker fallbackBroker = RuntimeEventBroker.synchronousOnly();
    private final PluginEventOwnerKey fallbackInternalOwner = fallbackBroker.pluginOwner(INTERNAL_OWNER_ID);
    private volatile RuntimeEventBroker attachedBroker;
    private PluginEventOwnerKey attachedInternalOwner;
    private long nextListenerId;

    void attachEventBroker(final RuntimeEventBroker broker) {
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (listenerLock) {
            if (attachedBroker == broker) {
                return;
            }
            attachedBroker = broker;
            attachedInternalOwner = broker == null ? null : broker.pluginOwner(INTERNAL_OWNER_ID);
            migrateInternalBindingsLocked(previousRegistrations);
        }
        closeRegistrations(previousRegistrations);
    }

    boolean detachEventBroker(final RuntimeEventBroker expectedBroker) {
        final RuntimeEventBroker expected = Objects.requireNonNull(expectedBroker, "expectedBroker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (listenerLock) {
            if (attachedBroker != expected) {
                return false;
            }
            attachedBroker = null;
            attachedInternalOwner = null;
            migrateInternalBindingsLocked(previousRegistrations);
        }
        closeRegistrations(previousRegistrations);
        return true;
    }

    RuntimeEventBroker attachedEventBroker() {
        return attachedBroker;
    }

    Registration add(final Consumer<DocumentArchiveSettings> listener) {
        final Consumer<DocumentArchiveSettings> target = Objects.requireNonNull(listener, "listener");
        final long id;
        synchronized (listenerLock) {
            id = ++nextListenerId;
            internalBindings.add(bindInternalLocked(id, target));
        }
        return () -> removeInternalListener(id);
    }

    Registration add(final PluginEventOwnerKey owner, final Consumer<DocumentArchiveSettings> listener) {
        return add(activeBroker(), owner, listener);
    }

    Registration add(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Consumer<DocumentArchiveSettings> listener) {
        final RuntimeEventBroker targetBroker = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final Consumer<DocumentArchiveSettings> target = Objects.requireNonNull(listener, "listener");
        // Plugin-owned subscriptions are held solely by the broker's subscription registry so
        // closing either the returned Registration (via DisposableScope) or the broker Owner
        // releases all strong references to the plugin listener immediately.
        return targetBroker.subscribeInternal(
                ownerKey,
                DocumentArchiveSettingsChangedEvent.class,
                EventPriority.NORMAL,
                PLUGIN_LISTENER_OPERATION_ID,
                event -> target.accept(event.current()));
    }

    void publish(final DocumentArchiveSettings previous, final DocumentArchiveSettings next) {
        activeBroker().publishRuntime(new DocumentArchiveSettingsChangedEvent(previous, next));
    }

    private RuntimeEventBroker activeBroker() {
        final RuntimeEventBroker current = attachedBroker;
        return current != null ? current : fallbackBroker;
    }

    private void migrateInternalBindingsLocked(final List<Registration> previousRegistrations) {
        final List<InternalBinding> existing = List.copyOf(internalBindings);
        internalBindings.clear();
        for (final InternalBinding binding : existing) {
            previousRegistrations.add(binding.registration());
            internalBindings.add(bindInternalLocked(binding.id(), binding.listener()));
        }
    }

    private InternalBinding bindInternalLocked(final long id, final Consumer<DocumentArchiveSettings> listener) {
        final RuntimeEventBroker targetBroker = attachedBroker != null ? attachedBroker : fallbackBroker;
        final PluginEventOwnerKey targetOwner = attachedBroker != null ? attachedInternalOwner : fallbackInternalOwner;
        final Registration registration = targetBroker.subscribeInternal(
                targetOwner,
                DocumentArchiveSettingsChangedEvent.class,
                EventPriority.NORMAL,
                event -> listener.accept(event.current()));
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

    private static void closeRegistrations(final List<Registration> registrations) {
        for (final Registration registration : registrations) {
            registration.close();
        }
    }
}
