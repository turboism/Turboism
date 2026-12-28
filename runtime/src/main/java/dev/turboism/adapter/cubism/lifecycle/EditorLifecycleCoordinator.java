package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Runtime-owned coordinator for editor startup and pre-shutdown lifecycle callbacks. */
public final class EditorLifecycleCoordinator implements AutoCloseable {

    /** Operation id. */
    public static final String OPERATION_ID = "cubism.editor.lifecycle";

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.editor-lifecycle";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final Object listenerLock = new Object();
    private final CopyOnWriteArrayList<Consumer<EditorLifecycleSnapshot>> startupListeners =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<StartupListenerBinding> brokerStartupBindings = new CopyOnWriteArrayList<>();
    private final List<PendingStartupBinding> pendingStartupBindings = new ArrayList<>();
    private final AtomicBoolean startupPublished = new AtomicBoolean(false);
    private boolean closed;
    private volatile PluginEventOwnerKey internalOwner;
    private volatile EditorLifecycleSnapshot current;

    /** Creates a new {@code EditorLifecycleCoordinator} instance. */
    public EditorLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a new {@code EditorLifecycleCoordinator} instance.
     *
     * @param executors the executors
     */
    public EditorLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Editor",
                executors,
                "Editor lifecycle already belongs to another Runtime event broker.",
                "Cubism editor lifecycle hook failed safely: ",
                PluginHooks::descriptor,
                PluginHooks::logger,
                LifecycleRegistrationSupport.REQUIRE_NON_NULL_PLUGIN_ID);
    }

    /**
     * Attaches the session event broker used by the preview plugin runtime.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker previous = registrations.eventBroker();
        registrations.attachEventBroker(broker);
        if (previous == broker) {
            return;
        }
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (listenerLock) {
            final PluginEventOwnerKey owner = broker.pluginOwner(INTERNAL_OWNER_ID);
            internalOwner = owner;
            final List<StartupListenerBinding> existingBindings = List.copyOf(brokerStartupBindings);
            brokerStartupBindings.clear();
            for (StartupListenerBinding binding : existingBindings) {
                previousRegistrations.add(binding.registration());
                brokerStartupBindings.add(bindStartupListener(broker, owner, binding.listener(), false));
            }
            for (Consumer<EditorLifecycleSnapshot> listener : startupListeners) {
                brokerStartupBindings.add(bindStartupListener(broker, owner, listener, false));
            }
            startupListeners.clear();
        }
        for (Registration previousRegistration : previousRegistrations) {
            previousRegistration.close();
        }
    }

    /**
     * Registers a plugin's editor lifecycle hooks, replacing any earlier registration under the same
     * plugin id and discarding that plugin's pending callbacks. If startup has already been published
     * and the plugin is permitted to observe, the startup callbacks are replayed to it immediately so
     * late-loaded plugins are not silently skipped.
     *
     * @param plugin descriptor, entrypoints and logger for the registering plugin
     * @throws NullPointerException when {@code plugin} is null
     */
    public void register(final PluginHooks plugin) {
        registrations.register(plugin, this::replayStartupIfPublished);
    }

    void register(final Object token, final PluginHooks plugin) {
        registrations.register(token, plugin, this::replayStartupIfPublished);
    }

    /**
     * Removes every registration owned by the given plugin id and shuts down its callback queue.
     * Unknown ids are ignored.
     *
     * @param pluginId id of the plugin to detach
     * @throws NullPointerException when {@code pluginId} is null
     */
    public void unregister(final String pluginId) {
        registrations.unregister(pluginId);
    }

    void unregister(final String pluginId, final Object token) {
        registrations.unregister(pluginId, token);
    }

    /**
     * Registers a runtime-internal listener notified when editor startup is published.
     *
     * @param listener consumer invoked with the published startup snapshot
     * @return registration handle that unregisters the listener when closed
     */
    public Registration registerStartupListener(final Consumer<EditorLifecycleSnapshot> listener) {
        final Consumer<EditorLifecycleSnapshot> target = Objects.requireNonNull(listener, "listener");
        final RuntimeEventBroker broker;
        final PluginEventOwnerKey owner;
        final PendingStartupBinding pending;
        final EditorLifecycleSnapshot replaySnapshot;
        synchronized (listenerLock) {
            if (closed) {
                return () -> {};
            }
            broker = registrations.eventBroker();
            owner = internalOwner;
            if (broker != null && owner != null) {
                pending = new PendingStartupBinding(target);
                pendingStartupBindings.add(pending);
                replaySnapshot = null;
            } else {
                pending = null;
                startupListeners.add(target);
                replaySnapshot = startupPublished.get() ? current : null;
            }
        }
        if (pending != null) {
            // Subscribe outside listenerLock because subscribeInternalRetained synchronously
            // replays EditorStartupEvent.Before when startup has already been published.
            final StartupListenerBinding brokerBinding;
            try {
                brokerBinding = bindStartupListener(broker, owner, target, true);
            } catch (Throwable failure) {
                synchronized (listenerLock) {
                    pendingStartupBindings.remove(pending);
                }
                throw failure;
            }
            final boolean keep;
            synchronized (listenerLock) {
                pendingStartupBindings.remove(pending);
                keep = !pending.cancelled
                        && !closed
                        && registrations.eventBroker() == broker
                        && Objects.equals(internalOwner, owner);
                if (keep) {
                    brokerStartupBindings.add(brokerBinding);
                }
            }
            if (!keep) {
                brokerBinding.registration().close();
            }
            return () -> removeStartupListener(target);
        }
        if (replaySnapshot != null) {
            notifyStartupListener(target, replaySnapshot);
        }
        return () -> removeStartupListener(target);
    }

    /**
     * Publishes startup exactly once after plugins are loaded and the verified host is ready.
     *
     * @param hostVersion the host version
     */
    public void publishStartup(final String hostVersion) {
        final EditorLifecycleSnapshot editor =
                new EditorLifecycleSnapshot(Objects.requireNonNull(hostVersion, "hostVersion"), Instant.now());
        current = editor;
        if (!startupPublished.compareAndSet(false, true)) return;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            broker.publishRuntimeSyncRetained(new EditorStartupEvent.Before(editor));
            broker.publishRuntimeRetained(new EditorStartupEvent.On(editor));
            broker.publishRuntimeRetained(new EditorStartupEvent.After(editor));
            return;
        }
        for (final Consumer<EditorLifecycleSnapshot> listener : startupListeners) {
            notifyStartupListener(listener, editor);
        }
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (plugin.observeAllowed()) publishStartupTo(registration, editor);
        }
    }

    /**
     * Synchronous before phase invoked at the beginning of Cubism's exit command.
     *
     * @param hostVersion the host version
     * @return the begin exit
     */
    @SuppressWarnings("deprecation") // Dispatches legacy EditorLifecycleHooks in standalone mode
    public ExitInvocation beginExit(final String hostVersion) {
        final EditorLifecycleSnapshot editor =
                Optional.ofNullable(current).orElseGet(() -> new EditorLifecycleSnapshot(hostVersion, Instant.now()));
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            final Optional<String> veto =
                    broker.publishRuntimeCancellableScoped(EditorExitEvent.BeforeVeto.class, () -> {
                        final EditorExitEvent.BeforeVeto.Callback callback =
                                EditorExitEvent.BeforeVeto.openCallback(editor);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public EditorExitEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                return new ExitInvocation(editor, veto);
            }
            broker.publishRuntimeSync(new EditorExitEvent.Before(editor));
            return new ExitInvocation(editor);
        }
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            for (EditorLifecycleHooks hook : plugin.entrypoints()) {
                try {
                    hook.beforeEditorExit(editor);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "beforeEditorExit", failure);
                }
            }
        }
        return new ExitInvocation(editor);
    }

    /**
     * Publishes on only for an accepted exit and after for all return/throw paths.
     *
     * <p>A vetoed exit invocation is short-circuited here: the synchronous {@code BeforeVeto}
     * already settled the exit, so no {@code On} or {@code After} phase is published and no legacy
     * plugin hook runs.</p>
     *
     * <p>Exit completion is intentionally synchronous: Cubism may terminate immediately after
     * {@code command_exit()} returns, so queued callbacks would not be guaranteed to run before
     * process shutdown. Plugin failures remain isolated and cannot cancel the host exit.</p>
     *
     * @param invocation the invocation
     * @param accepted whether accepted is enabled
     * @param failure the failure
     */
    @SuppressWarnings("deprecation") // Dispatches legacy EditorLifecycleHooks in standalone mode
    public void completeExit(final ExitInvocation invocation, final boolean accepted, final Throwable failure) {
        final ExitInvocation currentExit = Objects.requireNonNull(invocation, "invocation");
        if (currentExit.isCancelled()) {
            return;
        }
        final EditorExitResult result = new EditorExitResult(
                currentExit.editor(),
                accepted,
                failure == null
                        ? Optional.empty()
                        : Optional.of(failure.getClass().getName()));
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (accepted) {
                broker.publishRuntimeSync(new EditorExitEvent.On(currentExit.editor()));
            }
            broker.publishRuntimeSync(new EditorExitEvent.After(result));
            return;
        }
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            for (EditorLifecycleHooks hook : plugin.entrypoints()) {
                if (accepted) {
                    try {
                        hook.onEditorExiting(currentExit.editor());
                    } catch (Throwable callbackFailure) {
                        FatalErrors.rethrowIfFatal(callbackFailure);
                        registrations.logHookFailure(plugin, "onEditorExiting", callbackFailure);
                    }
                }
                try {
                    hook.afterEditorExit(result);
                } catch (Throwable callbackFailure) {
                    FatalErrors.rethrowIfFatal(callbackFailure);
                    registrations.logHookFailure(plugin, "afterEditorExit", callbackFailure);
                }
            }
        }
    }

    /**
     * Blocks until every startup callback queued so far has finished. Exit callbacks are dispatched
     * synchronously and so are already complete when {@code completeExit} returns.
     */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        final List<Registration> toClose = new ArrayList<>();
        synchronized (listenerLock) {
            closed = true;
            for (PendingStartupBinding pending : pendingStartupBindings) {
                pending.cancelled = true;
            }
            pendingStartupBindings.clear();
            for (StartupListenerBinding binding : brokerStartupBindings) {
                toClose.add(binding.registration());
            }
            brokerStartupBindings.clear();
            startupListeners.clear();
        }
        for (Registration registration : toClose) {
            registration.close();
        }
        registrations.close();
    }

    private static StartupListenerBinding bindStartupListener(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Consumer<EditorLifecycleSnapshot> listener,
            final boolean replayRetained) {
        final Consumer<EditorStartupEvent.Before> callback = event -> listener.accept(event.editor());
        final Registration registration = replayRetained
                ? broker.subscribeInternalRetained(
                        owner, EditorStartupEvent.Before.class, EventPriority.NORMAL, callback)
                : broker.subscribeInternal(owner, EditorStartupEvent.Before.class, EventPriority.NORMAL, callback);
        return new StartupListenerBinding(listener, registration);
    }

    private void removeStartupListener(final Consumer<EditorLifecycleSnapshot> listener) {
        final List<Registration> toClose = new ArrayList<>();
        synchronized (listenerLock) {
            startupListeners.remove(listener);
            for (PendingStartupBinding pending : pendingStartupBindings) {
                if (pending.listener.equals(listener)) {
                    pending.cancelled = true;
                }
            }
            brokerStartupBindings.removeIf(binding -> {
                if (binding.listener().equals(listener)) {
                    toClose.add(binding.registration());
                    return true;
                }
                return false;
            });
        }
        for (Registration registration : toClose) {
            registration.close();
        }
    }

    private record StartupListenerBinding(Consumer<EditorLifecycleSnapshot> listener, Registration registration) {}

    private static final class PendingStartupBinding {
        private final Consumer<EditorLifecycleSnapshot> listener;
        private boolean cancelled;

        private PendingStartupBinding(final Consumer<EditorLifecycleSnapshot> listener) {
            this.listener = listener;
        }
    }

    private static void notifyStartupListener(
            final Consumer<EditorLifecycleSnapshot> listener, final EditorLifecycleSnapshot editor) {
        try {
            listener.accept(editor);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void replayStartupIfPublished(final LifecycleRegistrationSupport.Registration<PluginHooks> registration) {
        final EditorLifecycleSnapshot started = current;
        if (startupPublished.get() && started != null && registration.plugin().observeAllowed()) {
            publishStartupTo(registration, started);
        }
    }

    @SuppressWarnings("deprecation") // Dispatches legacy EditorLifecycleHooks in standalone mode
    private void publishStartupTo(
            final LifecycleRegistrationSupport.Registration<PluginHooks> registration,
            final EditorLifecycleSnapshot editor) {
        final PluginHooks plugin = registration.plugin();
        for (EditorLifecycleHooks hook : plugin.entrypoints()) {
            try {
                hook.beforeEditorStartup(editor);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                registrations.logHookFailure(plugin, "beforeEditorStartup", failure);
            }
        }
        registrations.submit(registration, OPERATION_ID, () -> {
            for (EditorLifecycleHooks hook : plugin.entrypoints()) {
                try {
                    hook.onEditorStarted(editor);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "onEditorStarted", failure);
                }
                try {
                    hook.afterEditorStartup(editor);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "afterEditorStartup", failure);
                }
            }
        });
    }

    /**
     * Token handed from {@code beginExit} to {@code completeExit} so both phases report the same
     * editor snapshot even if the current snapshot changes in between.
     *
     * @param editor the editor state observed when the exit command began; never null
     * @param cancellationReason the retained veto reason when a synchronous subscriber vetoed
     */
    public record ExitInvocation(EditorLifecycleSnapshot editor, Optional<String> cancellationReason) {
        /**
         * Creates an uncancelled exit invocation.
         *
         * @param editor the editor lifecycle snapshot
         */
        public ExitInvocation(final EditorLifecycleSnapshot editor) {
            this(editor, Optional.empty());
        }

        /**
         * Creates a new {@code ExitInvocation} instance.
         *
         * @param editor the editor
         * @param cancellationReason the cancellation reason
         */
        public ExitInvocation {
            editor = Objects.requireNonNull(editor, "editor");
            cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
        }

        /**
         * Returns whether a synchronous pre-veto subscriber cancelled this exit.
         *
         * @return {@code true} if cancelled, {@code false} otherwise
         */
        public boolean isCancelled() {
            return cancellationReason.isPresent();
        }
    }

    /**
     * One plugin's participation in the editor lifecycle.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param entrypoints the plugin's editor lifecycle hooks, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param observeAllowed whether this plugin receives startup and exit callbacks at all
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings(
                    "deprecation") // Retains legacy EditorLifecycleHooks entrypoints for standalone compatibility
            List<? extends EditorLifecycleHooks> entrypoints,
            PluginLogger logger,
            boolean observeAllowed) {
        /**
         * Creates a new {@code PluginHooks} instance.
         *
         * @param descriptor the descriptor
         * @param entrypoints the entrypoints
         * @param logger the logger
         * @param observeAllowed whether observe allowed is enabled
         */
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
