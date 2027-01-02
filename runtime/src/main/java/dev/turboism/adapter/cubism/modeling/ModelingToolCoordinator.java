package dev.turboism.adapter.cubism.modeling;

import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.modeling.ModelingBrush;
import dev.turboism.sdk.cubism.modeling.ModelingTool;
import dev.turboism.sdk.cubism.modeling.ModelingToolContext;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.toolbar.ModelingToolbarCoordinator;
import java.awt.AWTEvent;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Host-session owner of ordinary tools. All transitions and native operations serialize on the EDT. */
public final class ModelingToolCoordinator implements ModelingToolbarCoordinator, AutoCloseable {
    private static final long LIFETIME_EVENT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK
            | AWTEvent.FOCUS_EVENT_MASK
            | AWTEvent.WINDOW_FOCUS_EVENT_MASK
            | AWTEvent.WINDOW_EVENT_MASK;
    private static final String LOG_CATEGORY = "modeling-tool";
    private static final String ACTIVATE_PERMISSION_REASON = "modelingTools.activate";
    private static final String CONNECT_EDT_LABEL = "modeling tool connect";
    private static final String LIFECYCLE_READY_EDT_LABEL = "modeling tool lifecycleReady";

    private final Map<Key, Entry> tools = new HashMap<>();
    private final Object brokerLock = new Object();
    private final List<StateListenerBinding> stateListeners = new ArrayList<>();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private final AtomicBoolean reconcileQueued = new AtomicBoolean();
    private NativeModelingToolSessionResolver sessions;
    private Active active;
    private Toolkit lifetimeToolkit;
    private AWTEventListener lifetimeListener;
    private java.util.List<Object> viewListeners;
    private Object viewCallback;
    private boolean eligible;
    private long generation;
    private long activationGeneration;
    private boolean lifecycleReady;
    private boolean closed;
    /** Whether {@link #connect} ever bound host state, so {@link #disconnect} has work to do. */
    private volatile boolean everConnected;

    private volatile Consumer<Object> viewActivatedObserver;

    /**
     * Registers an optional observer notified on the EDT whenever the host activates a non-null
     * view context.
     *
     * @param observer observer invoked with the newly active view context, or {@code null} to clear
     */
    public void setViewActivatedObserver(final Consumer<Object> observer) {
        this.viewActivatedObserver = observer;
    }

    /**
     * Queues host generation binding and native view-change subscription on the EDT without
     * blocking startup while the host still owns the EDT.
     *
     * @param resolver the resolver
     * @param hostGeneration the host generation
     */
    public void connect(VerifiedMemberResolver resolver, long hostGeneration) {
        everConnected = true;
        EdtDispatch.post(CONNECT_EDT_LABEL, () -> {
            disconnectOnEdt();
            if (closed) return;
            generation = hostGeneration;
            if (SelectorAdmission.authorizesModelingSelection(resolver)) {
                sessions = new NativeModelingToolSessionResolver(resolver);
                if (SelectorAdmission.authorizesModelingViewListeners(resolver)) {
                    final Object app = NativeModelingToolSessionResolver.CALL_SITES.callStatic(
                            resolver, GeneratedModelingToolCallSites::appControllerInstance);
                    final Object callbacks = NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver, GeneratedModelingToolCallSites::appControllerViewChangeListeners, app);
                    if (!(callbacks instanceof java.util.List<?> list)) {
                        sessions = null;
                        throw new IllegalStateException("native view-change notifications are unavailable");
                    }
                    // Verified host view-listener list is narrowed to mutable List<Object>.
                    @SuppressWarnings("unchecked")
                    final java.util.List<Object> typed = (java.util.List<Object>) list;
                    viewListeners = typed;
                    viewCallback = resolver.createBiFunctionalListElementProxy(VIEW_LISTENERS, (previous, next) -> {
                        if (active != null && active.identity.view() != next) deactivateOnEdt();
                        if (!reconcileLifetimeOnEdt()) changed();
                        notifyViewActivatedOnEdt(next);
                        // Native view notifications ignore the erased callback result.
                        return null;
                    });
                    viewListeners.add(viewCallback);
                }
            }
            ensureLifetimeListener();
            if (!reconcileLifetimeOnEdt()) changed();
        });
    }

    /**
     * Hook installation is an additional runtime prerequisite, separate from static admission.
     *
     * @param hostGeneration the host generation
     * @param ready whether ready is enabled
     */
    public void lifecycleReady(long hostGeneration, boolean ready) {
        final Runnable update = () -> {
            if (generation != hostGeneration || closed) return;
            lifecycleReady = ready;
            if (!ready) deactivateOnEdt();
            if (!reconcileLifetimeOnEdt()) changed();
        };
        if (ready) {
            EdtDispatch.post(LIFECYCLE_READY_EDT_LABEL, update);
        } else {
            edtEventually(update);
        }
    }

    /**
     * Reports static admission plus successful lifecycle-hook installation.
     *
     * @return {@code true} if is available
     */
    public boolean isAvailable() {
        return EdtDispatch.call(
                "modeling tool availability",
                () -> !closed
                        && lifecycleReady
                        && sessions != null
                        && SelectorAdmission.authorizesModelingSelection(sessions.resolver()));
    }

    /** Reports whether ordinary mode contains a selected editable ArtMesh or Warp Deformer. */
    @Override
    public boolean isEligible() {
        return EdtDispatch.call("modeling tool eligibility", () -> {
            if (!isAvailable()) return false;
            return sessions.resolve()
                    .map(id -> {
                        final var resolver = sessions.resolver();
                        for (Object source :
                                NativeModelingPointProjector.list(NativeModelingToolSessionResolver.CALL_SITES.call(
                                        resolver,
                                        GeneratedModelingToolCallSites::modelingSelectorSelectedObjects,
                                        id.selector()))) {
                            if (!Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                                    resolver,
                                    GeneratedModelingToolCallSites::parameterControllableSourceEditableInHierarchy,
                                    source))) continue;
                            final Object object = NativeModelingToolSessionResolver.CALL_SITES.call(
                                    resolver,
                                    GeneratedModelingToolCallSites::modelGetObject,
                                    id.model(),
                                    NativeModelingToolSessionResolver.CALL_SITES.call(
                                            resolver,
                                            GeneratedModelingToolCallSites::parameterControllableSourceId,
                                            source));
                            if ((NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                                                    resolver, GeneratedModelingToolCallSites::artMeshClass, object)
                                            || NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                                                    resolver, GeneratedModelingToolCallSites::warpClass, object))
                                    && Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                                            resolver,
                                            GeneratedModelingToolCallSites::modelingViewEditableObject,
                                            id.view(),
                                            object))) return true;
                        }
                        return false;
                    })
                    .orElse(false);
        });
    }

    /**
     * Registers exact plugin-generation logic; disposal revokes only this registration's lease.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param tool the tool
     * @param permissions the permissions
     * @return the register
     */
    public Registration register(
            String pluginId, long pluginGeneration, ModelingTool tool, PermissionChecker permissions) {
        final Key key = new Key(pluginId, pluginGeneration, tool.id());
        final Entry entry = new Entry(tool, permissions);
        edt(() -> {
            if (closed) throw new IllegalStateException("modeling tool coordinator is closed");
            if (tools.putIfAbsent(key, entry) != null)
                throw new IllegalStateException("modeling tool is already registered");
            ensureLifetimeListener();
            reconcileLifetimeOnEdt();
        });
        final AtomicBoolean disposed = new AtomicBoolean();
        return () -> {
            if (!disposed.compareAndSet(false, true)) return;
            edtEventually(() -> {
                if (tools.remove(key, entry) && active != null && active.key.equals(key)) deactivateOnEdt();
                if (tools.isEmpty()) {
                    stopLifetime();
                }
                changed();
            });
        };
    }

    /** Activates the authorized exact registration, or stops it when already active. */
    @Override
    public void toggle(String pluginId, long pluginGeneration, String toolId) {
        edt(() -> {
            final Key key = new Key(pluginId, pluginGeneration, toolId);
            if (active != null && active.key.equals(key)) {
                deactivateOnEdt();
                return;
            }
            if (!isAvailable())
                throw new UnsupportedOperationException("ordinary modeling tool lifecycle is unavailable");
            final Entry entry = Objects.requireNonNull(tools.get(key), "modeling tool registration is stale");
            entry.permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, ACTIVATE_PERMISSION_REASON);
            entry.permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, ACTIVATE_PERMISSION_REASON);
            final var identity = sessions.resolve()
                    .orElseThrow(() -> new IllegalStateException("ordinary modeling mode is unavailable"));
            if (NativeModelingPointProjector.capture(sessions.resolver(), identity)
                    .candidates()
                    .isEmpty()) {
                throw new IllegalStateException(
                        "select an editable ArtMesh or Warp Deformer before activating the brush");
            }
            // An obsolete widget or denied request must not revoke another registration's lease.
            deactivateOnEdt();
            // Put native canvas navigation into the ordinary arrow mode before intercepting primary
            // brush input. Its lifecycle callback runs while no custom activation is published.
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    sessions.resolver(),
                    GeneratedModelingToolCallSites::appControllerSetupTool,
                    identity.app(),
                    null,
                    NativeModelingToolSessionResolver.CALL_SITES.getStaticField(
                            sessions.resolver(), GeneratedModelingToolCallSites::arrowToolInstance),
                    false);
            if (!sessions.isCurrent(identity))
                throw new IllegalStateException("modeling target changed during activation");
            final Active candidate = new Active(key, entry, identity, ++activationGeneration);
            active = candidate;
            candidate.attachHierarchyListener();
            try {
                entry.tool.activate(candidate);
                if (active != candidate) {
                    candidate.close();
                    return;
                }
                ensureLifetimeListener();
                if (!reconcileLifetimeOnEdt()) changed();
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: cleanups run and merge before rethrow with fatal prioritized
                Throwable toThrow = failure;
                if (active == candidate) {
                    try {
                        deactivateOnEdt();
                    } catch (RuntimeException | Error cleanup) {
                        // @containment-exempt: cleanup failure merged, prioritizing fatal error
                        toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                    }
                } else {
                    try {
                        candidate.close();
                    } catch (RuntimeException | Error closeFailure) {
                        // @containment-exempt: close failure merged, prioritizing fatal error
                        toThrow = FatalErrors.mergeForCleanup(toThrow, closeFailure);
                    }
                }
                try {
                    changed();
                } catch (RuntimeException | Error changedFailure) {
                    // @containment-exempt: changed failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, changedFailure);
                }
                throw FatalErrors.propagate(toThrow);
            }
        });
    }

    /** Checks selection state for an exact registration identity. */
    @Override
    public boolean isActive(String pluginId, long pluginGeneration, String toolId) {
        return EdtDispatch.call(
                "modeling tool state",
                () -> active != null && active.key.equals(new Key(pluginId, pluginGeneration, toolId)));
    }

    /**
     * Stops the matching activation without touching another plugin generation.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     */
    public void deactivate(String pluginId, long pluginGeneration, String toolId) {
        edtEventually(() -> {
            if (active != null && active.key.equals(new Key(pluginId, pluginGeneration, toolId))) deactivateOnEdt();
        });
    }

    /**
     * Receives normal native tool requests, including re-selection of the existing tool.
     *
     * @param app the app
     */
    public void nativeToolActivated(Object app) {
        edtEventually(() -> {
            if (active != null && active.identity.app() == app) deactivateOnEdt();
            reconcileLifetimeOnEdt();
        });
    }

    /**
     * Revokes the activation only when its document moves to a different edit-mode identity.
     *
     * @param document the document
     * @param mode the mode
     */
    public void modeChanged(Object document, Object mode) {
        edtEventually(() -> {
            if (active != null && active.identity.document() == document && active.identity.mode() != mode)
                deactivateOnEdt();
            if (!reconcileLifetimeOnEdt()) changed();
        });
    }

    /**
     * Revokes the activation when its app switches to a different current view context.
     *
     * @param app native {@code CEAppCtrl} instance
     * @param nextView newly active {@code CEViewContext}, or {@code null} when cleared
     */
    public void viewChanged(Object app, Object nextView) {
        edtEventually(() -> {
            if (active != null && active.identity.app() == app && active.identity.view() != nextView) deactivateOnEdt();
            if (!reconcileLifetimeOnEdt()) changed();
            notifyViewActivatedOnEdt(nextView);
        });
    }

    private void notifyViewActivatedOnEdt(final Object nextView) {
        final Consumer<Object> observer = this.viewActivatedObserver;
        if (observer == null || nextView == null) {
            return;
        }
        try {
            observer.accept(nextView);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    LOG_CATEGORY,
                    "view activation observer failed: " + failure.getClass().getSimpleName());
        }
    }

    /** Queues an EDT reconciliation pass for programmatic selection or session changes. */
    public void requestReconcile() {
        queueReconcile();
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for serialized state-change fanout.
     *
     * @param broker live runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (brokerLock) {
            if (closed) {
                return;
            }
            eventBroker = broker;
            for (final StateListenerBinding binding : stateListeners) {
                binding.rebindLocked(broker);
            }
        }
    }

    /** Subscribes reversible toolbar-state synchronization to serialized coordinator changes. */
    @Override
    public Registration onStateChanged(Runnable listener) {
        final Runnable value = Objects.requireNonNull(listener, "listener");
        final StateListenerBinding binding = new StateListenerBinding(this, value);
        synchronized (brokerLock) {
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

    /** Removes native subscriptions, lifetime listeners, and the current activation. */
    public void disconnect() {
        if (!everConnected) {
            // Nothing was ever bound, so no host EDT round trip is owed; a round trip here blocks
            // startup for as long as the booting host keeps the EDT.
            return;
        }
        edtEventually(this::disconnectOnEdt);
    }

    private void disconnectOnEdt() {
        deactivateOnEdt();
        stopLifetime();
        if (viewListeners != null && viewCallback != null) viewListeners.removeIf(value -> value == viewCallback);
        viewListeners = null;
        viewCallback = null;
        lifecycleReady = false;
        sessions = null;
        changed();
    }

    private void ensureLifetimeListener() {
        if (sessions == null || tools.isEmpty() || lifetimeListener != null) return;
        final AWTEventListener listener = event -> {
            if (shouldReconcile(event)) {
                queueReconcile();
            }
        };
        try {
            final Toolkit toolkit = Toolkit.getDefaultToolkit();
            toolkit.addAWTEventListener(listener, LIFETIME_EVENT_MASK);
            lifetimeToolkit = toolkit;
            lifetimeListener = listener;
        } catch (HeadlessException | SecurityException ignored) {
            // Restricted or headless environments still process direct lifecycle and hierarchy callbacks.
        }
    }

    private void stopLifetime() {
        if (lifetimeListener != null) {
            try {
                final Toolkit toolkit = lifetimeToolkit != null ? lifetimeToolkit : Toolkit.getDefaultToolkit();
                toolkit.removeAWTEventListener(lifetimeListener);
            } catch (HeadlessException | SecurityException ignored) {
                // Toolkit unavailable or restricted in this environment.
            }
            lifetimeListener = null;
            lifetimeToolkit = null;
        }
        reconcileQueued.set(false);
        eligible = false;
    }

    private static boolean shouldReconcile(AWTEvent event) {
        if (event == null) return false;
        return switch (event.getID()) {
            case MouseEvent.MOUSE_RELEASED,
                    KeyEvent.KEY_RELEASED,
                    FocusEvent.FOCUS_GAINED,
                    WindowEvent.WINDOW_GAINED_FOCUS,
                    WindowEvent.WINDOW_ACTIVATED -> true;
            default -> false;
        };
    }

    private void queueReconcile() {
        if (closed || !reconcileQueued.compareAndSet(false, true)) {
            return;
        }
        EdtDispatch.postDeferred("modeling-tool-coordinator", () -> {
            reconcileQueued.set(false);
            reconcileLifetimeOnEdt();
        });
    }

    private boolean reconcileLifetimeOnEdt() {
        if (closed || sessions == null || tools.isEmpty()) {
            return false;
        }
        boolean notified = false;
        try {
            if (active != null && !current(active)) {
                deactivateOnEdt();
                notified = true;
            }
            final boolean next = isEligible();
            if (eligible != next) {
                eligible = next;
                changed();
                notified = true;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            deactivateOnEdt();
            notified = true;
        }
        return notified;
    }

    private boolean current(Active candidate) {
        return !closed
                && lifecycleReady
                && active == candidate
                && !candidate.closed
                && sessions != null
                && sessions.isCurrent(candidate.identity);
    }

    private void deactivateOnEdt() {
        final Active stale = active;
        active = null;
        if (stale != null) {
            try {
                stale.close();
            } finally {
                try {
                    stale.entry.tool.deactivate();
                } catch (Throwable failure) {
                    dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                            LOG_CATEGORY,
                            "modeling tool deactivation failed: "
                                    + failure.getClass().getSimpleName());
                }
                try {
                    restoreNativeButtons();
                } catch (Throwable failure) {
                    dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                            LOG_CATEGORY,
                            "native highlight restore failed: "
                                    + failure.getClass().getSimpleName());
                } finally {
                    changed();
                }
            }
        }
    }

    private void changed() {
        eventBroker.publishRuntimeSync(new StateChangedEvent(this));
    }

    /** Restores host-owned toolbar highlights after an ordinary tool ends. */
    public void restoreNativeButtons() {
        edtEventually(() -> {
            if (sessions == null || active != null) return;
            final var resolver = sessions.resolver();
            final Object app = NativeModelingToolSessionResolver.CALL_SITES.callStatic(
                    resolver, GeneratedModelingToolCallSites::appControllerInstance);
            NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver,
                    GeneratedModelingToolCallSites::mainFrameUpdateToolButtons,
                    NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver, GeneratedModelingToolCallSites::appControllerMainFrame, app),
                    NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver, GeneratedModelingToolCallSites::appControllerToolGroup, app));
        });
    }

    @Override
    public void close() {
        edtEventually(() -> {
            if (closed) return;
            closed = true;
            disconnectOnEdt();
            tools.clear();
            synchronized (brokerLock) {
                for (final StateListenerBinding binding : stateListeners) {
                    binding.closeLocked();
                }
                stateListeners.clear();
            }
        });
    }

    private static void edt(Runnable action) {
        EdtDispatch.call("modeling tool transition", () -> {
            action.run();
            return null;
        });
    }

    /**
     * Idempotent revocation/teardown work: on acceptance timeout the task stays queued and still
     * runs exactly once when the EDT drains, so a stopped tool never keeps its activation,
     * subscriptions, or native highlight cleanup from running.
     */
    private static void edtEventually(Runnable action) {
        EdtDispatch.runEventually("modeling tool EDT cleanup", action);
    }

    private record Key(String pluginId, long pluginGeneration, String toolId) {}

    private record Entry(ModelingTool tool, PermissionChecker permissions) {}

    private final class Active implements ModelingToolContext, AutoCloseable {
        private final Key key;
        private final Entry entry;
        private final NativeModelingToolSessionResolver.Identity identity;
        private final long activation;
        private HierarchyListener hierarchyListener;
        private RuntimeModelingBrush brush;
        private boolean closed;

        private Active(Key key, Entry entry, NativeModelingToolSessionResolver.Identity identity, long activation) {
            this.key = key;
            this.entry = entry;
            this.identity = identity;
            this.activation = activation;
        }

        private void attachHierarchyListener() {
            final HierarchyListener listener = event -> {
                final long flags = event.getChangeFlags();
                final boolean revoked = ((flags & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0
                                && !identity.component().isDisplayable())
                        || ((flags & HierarchyEvent.SHOWING_CHANGED) != 0
                                && !identity.component().isShowing())
                        || ((flags & HierarchyEvent.PARENT_CHANGED) != 0
                                && identity.component().getParent() == null);
                if (!revoked) return;
                final Runnable revoke = () -> {
                    if (closed || active != this) return;
                    deactivateOnEdt();
                    reconcileLifetimeOnEdt();
                };
                edtEventually(revoke);
            };
            hierarchyListener = listener;
            identity.component().addHierarchyListener(listener);
        }

        @Override
        public ModelingBrush selectionBrush() {
            return EdtDispatch.call("modeling brush creation", () -> {
                if (!current(this) || activation != activationGeneration)
                    throw new IllegalStateException("modeling activation is stale");
                if (brush == null) {
                    final RuntimeModelingBrush candidate = new RuntimeModelingBrush(
                            sessions,
                            identity,
                            () -> current(this),
                            () -> {
                                if (active == this) deactivateOnEdt();
                            },
                            entry.tool,
                            entry.permissions);
                    try {
                        candidate.install();
                        brush = candidate;
                    } catch (RuntimeException | Error failure) {
                        candidate.close();
                        throw failure;
                    }
                }
                return brush;
            });
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (hierarchyListener != null) {
                identity.component().removeHierarchyListener(hierarchyListener);
                hierarchyListener = null;
            }
            if (brush != null) brush.close();
        }
    }

    private record StateChangedEvent(ModelingToolCoordinator source)
            implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private static final class StateListenerBinding {
        private static final String OWNER_ID = "turboism.runtime.modeling-tool-coordinator";
        private final ModelingToolCoordinator source;
        private final Runnable listener;
        private Registration registration;

        private StateListenerBinding(final ModelingToolCoordinator source, final Runnable listener) {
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
}
