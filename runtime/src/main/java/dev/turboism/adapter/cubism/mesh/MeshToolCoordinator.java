package dev.turboism.adapter.cubism.mesh;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mesh.MeshTool;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.mesh.VertexSelection;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.contribution.MeshToolToolbarCoordinator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Runtime owner of one exact custom mesh-tool activation per host session. */
public final class MeshToolCoordinator implements MeshToolToolbarCoordinator, AutoCloseable {
    private static final Comparator<RegisteredTool> TOOL_ORDER = Comparator.comparingInt(
                    (RegisteredTool value) -> value.tool().order())
            .thenComparing(RegisteredTool::pluginId)
            .thenComparingLong(RegisteredTool::generation)
            .thenComparing(value -> value.tool().id());

    private final Object monitor = new Object();
    private final Object transitionGate = new Object();
    private final ArrayDeque<Runnable> deferredTransitions = new ArrayDeque<>();
    private Thread transitionOwner;
    private final Map<Key, StoredTool> tools = new HashMap<>();
    private final Object brokerLock = new Object();
    private final List<StateListenerBinding> stateListeners = new ArrayList<>();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private Session session;
    private long hostGeneration;
    private long sessionGeneration;
    private long activationGeneration;
    private long nextPluginGeneration;
    private Active active;
    private boolean closed;

    /**
     * Allocates the next monotonic plugin generation.
     *
     * @return allocated plugin generation
     */
    public long allocateGeneration() {
        synchronized (monitor) {
            requireOpen();
            return ++nextPluginGeneration;
        }
    }

    /**
     * Registers one tool for an exact plugin generation.
     *
     * @param pluginId owning plugin identifier
     * @param pluginGeneration owning plugin generation
     * @param tool mesh tool definition to register
     * @param permissionChecker permission gate for tool execution
     * @param pointAndEdgeLayoutGranted whether point-and-edge layout capability is granted
     * @return registration handle that unregisters the tool when closed
     */
    public Registration register(
            final String pluginId,
            final long pluginGeneration,
            final MeshTool tool,
            final PermissionChecker permissionChecker,
            final boolean pointAndEdgeLayoutGranted) {
        return register(pluginId, pluginGeneration, null, tool, permissionChecker, pointAndEdgeLayoutGranted);
    }

    /**
     * Registers one tool for an exact plugin generation and event owner key.
     *
     * @param pluginId owning plugin identifier
     * @param pluginGeneration owning plugin generation
     * @param pluginEventOwner owning plugin event owner key, or {@code null} to derive from {@code pluginId} and {@code pluginGeneration}
     * @param tool mesh tool definition to register
     * @param permissionChecker permission gate for tool execution
     * @param pointAndEdgeLayoutGranted whether point-and-edge layout capability is granted
     * @return registration handle that unregisters the tool when closed
     */
    public Registration register(
            final String pluginId,
            final long pluginGeneration,
            final PluginEventOwnerKey pluginEventOwner,
            final MeshTool tool,
            final PermissionChecker permissionChecker,
            final boolean pointAndEdgeLayoutGranted) {
        final String resolvedPluginId = Requirements.text(pluginId, "pluginId");
        final long resolvedGeneration = requireGeneration(pluginGeneration);
        final Key key = new Key(
                resolvedPluginId,
                resolvedGeneration,
                Requirements.text(Objects.requireNonNull(tool, "tool").id(), "tool.id"));
        Requirements.text(tool.label(), "tool.label");
        Requirements.text(tool.iconResourcePath(), "tool.iconResourcePath");
        final PluginEventOwnerKey resolvedOwner = pluginEventOwner != null
                ? pluginEventOwner
                : new PluginEventOwnerKey(resolvedPluginId, resolvedGeneration);
        final StoredTool stored = new StoredTool(
                tool,
                Objects.requireNonNull(permissionChecker, "permissionChecker"),
                pointAndEdgeLayoutGranted,
                resolvedOwner);
        synchronized (transitionGate) {
            synchronized (monitor) {
                requireOpen();
                if (tools.putIfAbsent(key, stored) != null) {
                    throw new IllegalStateException("mesh tool is already registered for the exact plugin generation");
                }
            }
            notifyChanged();
        }
        final AtomicBoolean registrationClosed = new AtomicBoolean();
        return () -> {
            if (!registrationClosed.compareAndSet(false, true)) return;
            runTransition(() -> {
                final PendingDeactivate pending;
                synchronized (monitor) {
                    if (closed) return;
                    tools.remove(key, stored);
                    pending = active != null && active.key.equals(key) ? clearActiveLocked() : null;
                }
                dispatchDeactivate(pending);
                notifyChanged();
            });
        };
    }

    /**
     * Removes every tool owned by an exact plugin generation.
     *
     * @param pluginId owning plugin identifier
     * @param pluginGeneration owning plugin generation
     */
    public void removePlugin(final String pluginId, final long pluginGeneration) {
        final String id = Requirements.text(pluginId, "pluginId");
        final long generation = requireGeneration(pluginGeneration);
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                if (closed) return;
                tools.keySet().removeIf(key -> key.pluginId.equals(id) && key.generation == generation);
                pending = active != null && active.key.pluginId.equals(id) && active.key.generation == generation
                        ? clearActiveLocked()
                        : null;
            }
            dispatchDeactivate(pending);
            notifyChanged();
        });
    }

    /**
     * Reports whether an exact native mesh-editor session is currently open, without exposing it.
     *
     * <p>Tool activation requires an open session, and the activation failure travels through the
     * host action ingress, which otherwise cannot tell “no mesh session” apart from “stale lease”.
     */
    @Override
    public boolean hasActiveSession() {
        synchronized (monitor) {
            return session != null;
        }
    }
    /**
     * Returns registered tools in deterministic toolbar order.
     *
     * @return immutable snapshot of registered tools
     */
    public List<RegisteredTool> snapshot() {
        synchronized (monitor) {
            return tools.entrySet().stream()
                    .map(entry -> new RegisteredTool(
                            entry.getKey().pluginId, entry.getKey().generation, entry.getValue().tool))
                    .sorted(TOOL_ORDER)
                    .toList();
        }
    }

    /**
     * Replaces the current native mesh session and revokes active work.
     *
     * @param nextSession replacement native mesh session
     */
    public void beginSession(final Session nextSession) {
        final Session requested = Objects.requireNonNull(nextSession, "session");
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                requireOpen();
                pending = clearActiveLocked();
                session = requested;
                hostGeneration = requested.hostGeneration();
                sessionGeneration++;
            }
            dispatchDeactivate(pending);
            notifyChanged();
        });
    }

    /** Ends the current native mesh session and revokes its activation. */
    public void endSession() {
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                if (closed) return;
                pending = clearActiveLocked();
                session = null;
                sessionGeneration++;
            }
            dispatchDeactivate(pending);
            notifyChanged();
        });
    }

    /** Advances host generation and revokes state bound to the previous host. */
    @Override
    public void replaceHostGeneration(final long generation) {
        if (generation < 0) throw new IllegalArgumentException("generation must not be negative");
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                if (closed) return;
                pending = clearActiveLocked();
                hostGeneration = generation;
                if (session != null && session.hostGeneration() != generation) {
                    session = null;
                    sessionGeneration++;
                }
            }
            dispatchDeactivate(pending);
            notifyChanged();
        });
    }

    /** Activates the tool identified by plugin, generation, and tool id. */
    @Override
    public void activate(final String pluginId, final long pluginGeneration, final String toolId) {
        final Key key = new Key(
                Requirements.text(pluginId, "pluginId"),
                requireGeneration(pluginGeneration),
                Requirements.text(toolId, "toolId"));
        runTransition(() -> activateNow(key));
    }

    /** Deactivates the tool only when the full identity is current. */
    @Override
    public void deactivate(final String pluginId, final long pluginGeneration, final String toolId) {
        final Key key = new Key(
                Requirements.text(pluginId, "pluginId"),
                requireGeneration(pluginGeneration),
                Requirements.text(toolId, "toolId"));
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                pending = active != null && active.key.equals(key) ? clearActiveLocked() : null;
            }
            dispatchDeactivate(pending);
            if (pending != null) notifyChanged();
        });
    }

    /** Revokes a custom activation before a native toolbar action proceeds. */
    @Override
    public void nativeToolActivated() {
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                pending = clearActiveLocked();
            }
            dispatchDeactivate(pending);
            if (pending != null) notifyChanged();
        });
    }

    /** Routes Escape through coordinator-owned deactivation. */
    public void requestEscape() {
        nativeToolActivated();
    }

    /**
     * Returns the currently active registered tool, if any.
     *
     * @return the active tool
     */
    public Optional<ActiveTool> activeTool() {
        synchronized (monitor) {
            return active == null
                    ? Optional.empty()
                    : Optional.of(new ActiveTool(active.key.pluginId, active.key.generation, active.stored.tool));
        }
    }

    @Override
    public Optional<ActiveToolIdentity> activeToolIdentity() {
        return activeTool()
                .map(active -> new ActiveToolIdentity(
                        active.pluginId(), active.generation(), active.tool().id()));
    }

    /**
     * Returns the exact current activation lease, if any.
     *
     * @return the active lease
     */
    public Optional<ActivationLease> activeLease() {
        synchronized (monitor) {
            return active == null ? Optional.empty() : Optional.of(active.lease);
        }
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for coordinator state-change fanout.
     *
     * @param broker live runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        final Active currentActive;
        synchronized (brokerLock) {
            synchronized (monitor) {
                if (closed) {
                    return;
                }
                currentActive = active;
            }
            eventBroker = broker;
            for (final StateListenerBinding binding : stateListeners) {
                binding.rebindLocked(broker);
            }
        }
        if (currentActive != null) {
            currentActive.context.attachEventBroker(broker);
        }
    }

    RuntimeEventBroker eventBroker() {
        return eventBroker;
    }

    /** Registers a listener for serialized coordinator state changes. */
    @Override
    public Registration onStateChanged(final Runnable listener) {
        final Runnable value = Objects.requireNonNull(listener, "listener");
        final StateListenerBinding binding = new StateListenerBinding(this, value);
        synchronized (brokerLock) {
            synchronized (monitor) {
                requireOpen();
            }
            binding.rebindLocked(eventBroker);
            stateListeners.add(binding);
        }
        return () -> {
            synchronized (brokerLock) {
                if (stateListeners.remove(binding)) {
                    binding.closeLocked();
                }
            }
        };
    }

    <T> T inTransition(final Supplier<T> action) {
        synchronized (transitionGate) {
            return Objects.requireNonNull(action, "action").get();
        }
    }

    boolean isCurrent(final ActivationLease lease) {
        synchronized (monitor) {
            return !closed
                    && active != null
                    && active.lease == lease
                    && session == lease.session
                    && hostGeneration == lease.hostGeneration
                    && sessionGeneration == lease.sessionGeneration
                    && activationGeneration == lease.activationGeneration
                    && lease.session.revalidate();
        }
    }

    private void activateNow(final Key key) {
        final PendingDeactivate previous;
        final Active next;
        synchronized (monitor) {
            requireOpen();
            final StoredTool stored = tools.get(key);
            if (stored == null) throw new IllegalArgumentException("no registered mesh tool for the exact identity");
            if (active != null && active.key.equals(key)) return;
            final Session current = session;
            if (current == null || current.hostGeneration() != hostGeneration || !current.revalidate()) {
                throw new IllegalStateException("no current exact mesh-tool session");
            }
            previous = clearActiveLocked();
            final long activation = ++activationGeneration;
            final ActivationLease lease = new ActivationLease(
                    this,
                    key.pluginId,
                    key.generation,
                    stored.pluginEventOwner,
                    key.toolId,
                    hostGeneration,
                    sessionGeneration,
                    activation,
                    current,
                    stored.pointAndEdgeLayoutGranted);
            final RuntimeMeshToolContext context = new RuntimeMeshToolContext(
                    new SessionBoundMeshEditor(lease, stored.permissionChecker),
                    lease,
                    () -> deactivate(key.pluginId, key.generation, key.toolId),
                    stored.tool,
                    stored.permissionChecker,
                    this::eventBroker);
            next = new Active(key, stored, context, lease);
            active = next;
        }
        dispatchDeactivate(previous);
        try {
            next.stored.tool.activate(next.context);
            synchronized (monitor) {
                if (active == next) next.activated = true;
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: cleanups run and merge before rethrow with fatal prioritized
            Throwable toThrow = failure;
            synchronized (monitor) {
                if (active == next) clearActiveLocked();
            }
            try {
                next.context.close();
            } catch (RuntimeException | Error cleanupFailure) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            try {
                notifyChanged();
            } catch (RuntimeException | Error notifyFailure) {
                // @containment-exempt: notify failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, notifyFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }
        notifyChanged();
    }

    private void runTransition(final Runnable action) {
        Objects.requireNonNull(action, "action");
        synchronized (transitionGate) {
            if (transitionOwner == Thread.currentThread()) {
                deferredTransitions.addLast(action);
                return;
            }
            transitionOwner = Thread.currentThread();
            Throwable first = null;
            try {
                try {
                    action.run();
                } catch (Throwable failure) {
                    dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                    first = failure;
                }
                Runnable deferred;
                while ((deferred = deferredTransitions.pollFirst()) != null) {
                    try {
                        deferred.run();
                    } catch (Throwable failure) {
                        dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                        if (first == null) first = failure;
                        else first.addSuppressed(failure);
                    }
                }
            } finally {
                transitionOwner = null;
                deferredTransitions.clear();
            }
            if (first instanceof RuntimeException runtime) throw runtime;
            if (first instanceof Error error) throw error;
            if (first != null) throw new IllegalStateException("mesh-tool transition failed", first);
        }
    }

    private PendingDeactivate clearActiveLocked() {
        final Active previous = active;
        if (previous == null) return null;
        active = null;
        activationGeneration++;
        return new PendingDeactivate(previous.stored.tool, previous.context, previous.activated);
    }

    private static void dispatchDeactivate(final PendingDeactivate pending) {
        if (pending == null) return;
        try {
            pending.context.close();
        } finally {
            if (pending.activated) pending.tool.deactivate();
        }
    }

    private void notifyChanged() {
        eventBroker.publishRuntimeSync(new StateChangedEvent(this));
    }

    @Override
    public void close() {
        runTransition(() -> {
            final PendingDeactivate pending;
            synchronized (monitor) {
                if (closed) return;
                closed = true;
                pending = clearActiveLocked();
                tools.clear();
                session = null;
                sessionGeneration++;
            }
            try {
                dispatchDeactivate(pending);
            } finally {
                synchronized (brokerLock) {
                    for (final StateListenerBinding binding : stateListeners) {
                        binding.closeLocked();
                    }
                    stateListeners.clear();
                }
            }
        });
    }

    private record StateChangedEvent(MeshToolCoordinator source)
            implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private static final class StateListenerBinding {
        private static final String OWNER_ID = "turboism.runtime.mesh-tool-coordinator";
        private final MeshToolCoordinator source;
        private final Runnable listener;
        private Registration registration;

        private StateListenerBinding(final MeshToolCoordinator source, final Runnable listener) {
            this.source = source;
            this.listener = listener;
        }

        void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            registration = broker.subscribeInternal(
                    broker.pluginOwner(OWNER_ID),
                    StateChangedEvent.class,
                    dev.turboism.sdk.event.EventPriority.NORMAL,
                    event -> {
                        if (event.source() == source) {
                            listener.run();
                        }
                    });
        }

        void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("mesh tool coordinator is closed");
    }

    private static long requireGeneration(final long value) {
        if (value < 0) throw new IllegalArgumentException("generation must not be negative");
        return value;
    }

    /** Host-independent exact mesh-session seam used by activation-bound editor handles. */
    public interface Session {
        /**
         * Returns the host UI generation that owns this session.
         *
         * @return host generation counter
         */
        long hostGeneration();

        /**
         * Verifies all captured native owners are still current.
         *
         * @return {@code true} when all captured owners remain current
         */
        boolean revalidate();

        /**
         * Returns the SDK ArtMesh associated with this native session.
         *
         * @return associated drawable
         */
        Drawable drawable();

        /**
         * Reads an immutable native vertex-selection snapshot.
         *
         * @return current vertex selection
         */
        VertexSelection selection();

        /**
         * Commits only native vertex selection, without authoring or Undo operations.
         *
         * @param selection target vertex selection
         * @param mode selection application mode
         */
        void select(VertexSelection selection, SelectionMode mode);
    }

    /**
     * Immutable registered-tool view.
     *
     * @param pluginId the plugin id
     * @param generation the generation
     * @param tool the tool
     */
    public record RegisteredTool(String pluginId, long generation, MeshTool tool) {}
    /**
     * Immutable active-tool view.
     *
     * @param pluginId the plugin id
     * @param generation the generation
     * @param tool the tool
     */
    public record ActiveTool(String pluginId, long generation, MeshTool tool) {}

    /** Exact activation identity; every operation revalidates all captured owners. */
    public static final class ActivationLease {
        private final MeshToolCoordinator owner;
        private final String pluginId;
        private final long pluginGeneration;
        private final PluginEventOwnerKey pluginEventOwner;
        private final String toolId;
        private final long hostGeneration;
        private final long sessionGeneration;
        private final long activationGeneration;
        private final Session session;
        private final boolean pointAndEdgeLayoutGranted;

        private ActivationLease(
                MeshToolCoordinator owner,
                String pluginId,
                long pluginGeneration,
                PluginEventOwnerKey pluginEventOwner,
                String toolId,
                long hostGeneration,
                long sessionGeneration,
                long activationGeneration,
                Session session,
                boolean pointAndEdgeLayoutGranted) {
            this.owner = owner;
            this.pluginId = pluginId;
            this.pluginGeneration = pluginGeneration;
            this.pluginEventOwner = Objects.requireNonNull(pluginEventOwner, "pluginEventOwner");
            this.toolId = toolId;
            this.hostGeneration = hostGeneration;
            this.sessionGeneration = sessionGeneration;
            this.activationGeneration = activationGeneration;
            this.session = session;
            this.pointAndEdgeLayoutGranted = pointAndEdgeLayoutGranted;
        }

        /**
         * Returns the owning plugin event owner key.
         *
         * @return plugin event owner key
         */
        public PluginEventOwnerKey pluginEventOwner() {
            return pluginEventOwner;
        }

        /**
         * Returns the owning plugin id.
         *
         * @return plugin identifier
         */
        public String pluginId() {
            return pluginId;
        }
        /**
         * Returns the owning plugin generation.
         *
         * @return plugin generation
         */
        public long pluginGeneration() {
            return pluginGeneration;
        }
        /**
         * Returns the activated tool id.
         *
         * @return tool identifier
         */
        public String toolId() {
            return toolId;
        }
        /**
         * Reports whether the owning plugin declared the {@code cubism.mesh.point-and-edge-layout} capability.
         *
         * @return {@code true} when point-and-edge layout is granted
         */
        public boolean pointAndEdgeLayoutGranted() {
            return pointAndEdgeLayoutGranted;
        }
        /**
         * Returns the captured host generation.
         *
         * @return host generation
         */
        public long hostGeneration() {
            return hostGeneration;
        }
        /**
         * Returns the captured native-session generation.
         *
         * @return session generation
         */
        public long sessionGeneration() {
            return sessionGeneration;
        }
        /**
         * Returns the captured activation generation.
         *
         * @return activation generation
         */
        public long activationGeneration() {
            return activationGeneration;
        }
        /**
         * Revalidates every captured owner against current coordinator state.
         *
         * @return {@code true} when this lease remains current
         */
        public boolean revalidate() {
            return owner.isCurrent(this);
        }
        /** Fails when this lease is no longer the exact current activation. */
        public void requireCurrent() {
            if (!revalidate()) throw new IllegalStateException("mesh-tool activation lease is stale");
        }

        Session session() {
            requireCurrent();
            return session;
        }
    }

    private record Key(String pluginId, long generation, String toolId) {}

    private record StoredTool(
            MeshTool tool,
            PermissionChecker permissionChecker,
            boolean pointAndEdgeLayoutGranted,
            PluginEventOwnerKey pluginEventOwner) {}

    private record PendingDeactivate(MeshTool tool, RuntimeMeshToolContext context, boolean activated) {}

    private static final class Active {
        final Key key;
        final StoredTool stored;
        final RuntimeMeshToolContext context;
        final ActivationLease lease;
        boolean activated;

        Active(Key key, StoredTool stored, RuntimeMeshToolContext context, ActivationLease lease) {
            this.key = key;
            this.stored = stored;
            this.context = context;
            this.lease = lease;
        }
    }
}
