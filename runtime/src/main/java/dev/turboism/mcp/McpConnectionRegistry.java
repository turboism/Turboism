package dev.turboism.mcp;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Process-owned, non-persistent loopback MCP connection slot. */
public final class McpConnectionRegistry implements AutoCloseable {

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.mcp-connection-registry";
    private static final String PLUGIN_LISTENER_OPERATION_ID = "mcp-connection.subscribe";

    private record ConnectionEvent(McpConnectionRegistry source, Optional<McpHttpConnection> snapshot)
            implements EventBus.TurboismEvent {}

    private record ListenerBinding(
            long id, Consumer<Optional<McpHttpConnection>> listener, Registration registration) {}

    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextListenerId;
    private long generation;
    private boolean closed;
    private Published published;

    /**
     * Attaches the session event broker used to dispatch MCP endpoint publications and revocations.
     * Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (this) {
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
     * Replaces the owner's prior publication and returns a generation-bound revocation handle.
     * A second publisher is rejected so a consumer can never be silently redirected to another
     * plugin's endpoint.
     *
     * @param ownerPluginId the owner plugin id
     * @param connection the connection
     * @return the publish
     */
    public Registration publish(final String ownerPluginId, final McpHttpConnection connection) {
        final long publicationGeneration;
        final RuntimeEventBroker broker;
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("MCP connection registry is closed");
            }
            final String owner = requireOwner(ownerPluginId);
            if (published != null && !published.ownerPluginId().equals(owner)) {
                throw new IllegalStateException("An MCP connection is already published by another plugin");
            }
            publicationGeneration = ++generation;
            published = new Published(owner, connection, publicationGeneration);
            broker = eventBroker;
        }
        broker.publishRuntime(new ConnectionEvent(this, Optional.of(connection)));
        return new Registration() {
            private boolean revoked;

            @Override
            public void close() {
                final RuntimeEventBroker revokeBroker;
                synchronized (McpConnectionRegistry.this) {
                    if (revoked) return;
                    revoked = true;
                    if (published != null && published.generation() == publicationGeneration) {
                        published = null;
                        revokeBroker = eventBroker;
                    } else {
                        revokeBroker = null;
                    }
                }
                if (revokeBroker != null) {
                    revokeBroker.publishRuntime(new ConnectionEvent(McpConnectionRegistry.this, Optional.empty()));
                }
            }
        };
    }

    /**
     * Registers a listener that first receives the current snapshot (possibly empty), then every
     * subsequent publish and revoke in publication order through the attached
     * {@link RuntimeEventBroker}. Callbacks always run outside the registry monitor so reentrant
     * reads such as {@link #current()} never deadlock.
     *
     * @param listener the listener
     * @return the subscribe
     */
    public Registration subscribe(final Consumer<Optional<McpHttpConnection>> listener) {
        final Consumer<Optional<McpHttpConnection>> target = Objects.requireNonNull(listener, "listener");
        final long id;
        final Optional<McpHttpConnection> initial;
        final boolean wasClosed;
        synchronized (this) {
            wasClosed = closed;
            if (wasClosed) {
                id = -1L;
                initial = Optional.empty();
            } else {
                id = ++nextListenerId;
                listenerBindings.add(bindListenerLocked(id, target));
                initial = published == null ? Optional.empty() : Optional.of(published.connection());
            }
        }
        try {
            target.accept(initial);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Keep the subscription: the initial replay failure must not hide future changes.
        }
        if (wasClosed) {
            return () -> {};
        }
        return () -> removeListener(id);
    }

    /**
     * Registers a plugin-owned listener directly on the attached {@link RuntimeEventBroker} under
     * {@code owner}. The listener first receives the current snapshot (possibly empty) before this
     * method returns, then every subsequent publish and revoke through {@code owner}'s broker
     * mailbox. No strong reference to {@code listener} is retained in this registry, so closing
     * either the returned {@link Registration} or the broker owner releases the subscription
     * immediately.
     *
     * @param owner plugin event owner key
     * @param listener the listener
     * @return the subscription handle
     */
    public Registration subscribe(
            final PluginEventOwnerKey owner, final Consumer<Optional<McpHttpConnection>> listener) {
        final PluginEventOwnerKey ownerKey = Objects.requireNonNull(owner, "owner");
        final Consumer<Optional<McpHttpConnection>> target = Objects.requireNonNull(listener, "listener");
        final Registration registration;
        final Optional<McpHttpConnection> initial;
        synchronized (this) {
            if (closed) {
                registration = () -> {};
                initial = Optional.empty();
            } else {
                // Plugin-owned subscriptions are held solely by the broker's subscription registry
                // so closing either the returned Registration or the broker Owner releases all
                // strong references to the plugin listener immediately.
                registration = eventBroker.subscribeInternal(
                        ownerKey, ConnectionEvent.class, EventPriority.NORMAL, PLUGIN_LISTENER_OPERATION_ID, event -> {
                            if (event.source() == this) {
                                target.accept(event.snapshot());
                            }
                        });
                initial = published == null ? Optional.empty() : Optional.of(published.connection());
            }
        }
        try {
            target.accept(initial);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Keep the subscription: the initial replay failure must not hide future changes.
        }
        return registration;
    }

    /** @return the current immutable connection snapshot */
    public synchronized Optional<McpHttpConnection> current() {
        return published == null ? Optional.empty() : Optional.of(published.connection());
    }

    /** Clears the current process-local endpoint publication. */
    @Override
    public void close() {
        final RuntimeEventBroker broker;
        final boolean shouldPublishEmpty;
        final List<Registration> toClose = new ArrayList<>();
        synchronized (this) {
            if (closed) return;
            closed = true;
            shouldPublishEmpty = published != null;
            published = null;
            generation++;
            broker = eventBroker;
            for (ListenerBinding binding : listenerBindings) {
                toClose.add(binding.registration());
            }
            listenerBindings.clear();
        }
        try {
            if (shouldPublishEmpty) {
                broker.publishRuntime(new ConnectionEvent(this, Optional.empty()));
            }
        } finally {
            for (Registration registration : toClose) {
                registration.close();
            }
        }
    }

    private ListenerBinding bindListenerLocked(final long id, final Consumer<Optional<McpHttpConnection>> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, ConnectionEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == this) {
                        listener.accept(event.snapshot());
                    }
                });
        return new ListenerBinding(id, listener, registration);
    }

    private void removeListener(final long id) {
        Registration toClose = null;
        synchronized (this) {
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

    private static String requireOwner(final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("ownerPluginId must not be blank");
        }
        return value;
    }

    private record Published(String ownerPluginId, McpHttpConnection connection, long generation) {
        private Published {
            Objects.requireNonNull(connection, "connection");
        }
    }
}
