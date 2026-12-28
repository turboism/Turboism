package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostBindings.*;
import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformTool;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Host-session coordinator owning registered custom Temporary Deform Tools, menu/Tool Details
 * synchronization, and native temporary handler activation on the EDT.
 */
public final class TemporaryDeformCoordinator implements AutoCloseable, NativeTemporaryDeformBridge.Handler {

    private static final String LOG_COMPONENT = "temporary-deform";
    private static final String ACTION_BASE_CLASS = hostSymbol("temporaryDeformCoordinator.actionBaseClass");
    private static final String QUALIFIED_ID_SEPARATOR = ":";

    private static final MethodType MT_REPAINT_CANVAS =
            MethodType.methodType(void.class, Object.class, boolean.class, int.class, Object.class);

    private static final Comparator<ToolEntry> TOOL_ORDER =
            Comparator.comparingInt((ToolEntry entry) -> entry.tool().order()).thenComparing(ToolEntry::qualifiedId);

    private final Map<ToolKey, ToolEntry> tools = new LinkedHashMap<>();
    private final NativeTemporaryDeformMenuAdapter menuAdapter;
    private final NativeTemporaryDeformToolDetailAdapter toolDetailAdapter;
    private final TemporaryDeformLifecycleEvents lifecycleEvents = new TemporaryDeformLifecycleEvents();

    private VerifiedMemberResolver resolver;
    private TemporaryDeformHostProfile profile;
    private ClassLoader hostLoader;
    private HostClassCache hostClasses;
    private TemporaryDeformHostBindings bindings;
    private long hostGeneration;
    private boolean lifecycleReady;
    private boolean closed;
    /** Whether {@link #connect} ever bound host state, so {@link #disconnect} has work to do. */
    private volatile boolean everConnected;

    private ActiveSession active;

    public TemporaryDeformCoordinator() {
        this(new NativeTemporaryDeformMenuAdapter(), new NativeTemporaryDeformToolDetailAdapter());
    }

    TemporaryDeformCoordinator(
            final NativeTemporaryDeformMenuAdapter menuAdapter,
            final NativeTemporaryDeformToolDetailAdapter toolDetailAdapter) {
        this.menuAdapter = Objects.requireNonNull(menuAdapter, "menuAdapter");
        this.toolDetailAdapter = Objects.requireNonNull(toolDetailAdapter, "toolDetailAdapter");
    }

    /**
     * Attaches the session event broker used to publish temporary-deform lifecycle events.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    private static final String CONNECT_EDT_LABEL = "temporary deform connect";
    private static final String LIFECYCLE_READY_EDT_LABEL = "temporary deform lifecycleReady";

    /**
     * Queues host session resolver and generation binding on the EDT without blocking startup
     * while the host still owns the EDT.
     */
    public void connect(final VerifiedMemberResolver nextResolver, final long nextHostGeneration) {
        everConnected = true;
        EdtDispatch.post(CONNECT_EDT_LABEL, () -> {
            disconnectOnEdt();
            if (closed) {
                return;
            }
            this.hostGeneration = nextHostGeneration;
            if (nextResolver != null && SelectorAdmission.authorizesModelingSelection(nextResolver)) {
                final Optional<TemporaryDeformHostProfile> candidate =
                        TemporaryDeformHostProfile.forVersion(nextResolver.admittedCubismVersion());
                if (candidate.isPresent()) {
                    this.resolver = nextResolver;
                    this.profile = candidate.get();
                    this.hostLoader = Objects.requireNonNull(nextResolver.hostClassLoader(), "hostClassLoader");
                    this.hostClasses = new HostClassCache(this.hostLoader);
                    this.bindings = TemporaryDeformHostBindings.forProfile(this.profile, this.hostLoader);
                    toolDetailAdapter.setHostProfile(this.profile);
                }
            }
            reconcileSurfacesOnEdt();
        });
    }

    /** Marks the ASM lifecycle hook ready state for the active host generation. */
    public void lifecycleReady(final long targetHostGeneration, final boolean ready) {
        final Runnable update = () -> {
            if (closed || this.hostGeneration != targetHostGeneration) {
                return;
            }
            this.lifecycleReady = ready;
            if (!ready) {
                deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE);
            }
            reconcileSurfacesOnEdt();
        };
        if (ready) {
            EdtDispatch.post(LIFECYCLE_READY_EDT_LABEL, update);
        } else {
            EdtDispatch.runEventually(LIFECYCLE_READY_EDT_LABEL, update);
        }
    }

    /** Reports whether temporary deform tool integration is available on the active host. */
    public boolean isAvailable() {
        return EdtDispatch.call(
                "temporary deform availability",
                () -> !closed && lifecycleReady && resolver != null && profile != null);
    }

    /** Detaches host surfaces and active sessions while keeping registered plugin tools alive. */
    public void disconnect() {
        if (!everConnected) {
            // Nothing was ever bound, so no host EDT round trip is owed; a round trip here blocks
            // startup for as long as the booting host keeps the EDT.
            return;
        }
        EdtDispatch.runEventually("temporary deform disconnect", this::disconnectOnEdt);
    }

    /** Registers one plugin tool and synchronizes native menus and Tool Details on the EDT. */
    public Registration register(
            final String pluginId,
            final long pluginGeneration,
            final TemporaryDeformTool tool,
            final PermissionChecker permissions) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(permissions, "permissions");
        final ToolKey key = new ToolKey(pluginId, pluginGeneration, tool.id());
        final ToolEntry entry = new ToolEntry(key, qualifyId(key), tool, permissions);
        EdtDispatch.call("temporary deform register", () -> {
            if (closed) {
                throw new IllegalStateException("temporary deform coordinator is closed");
            }
            if (tools.containsKey(key)) {
                throw new IllegalStateException("temporary deform tool is already registered: " + key.toolId());
            }
            lifecycleEvents.before(
                    TemporaryDeformLifecycleEvent.Kind.REGISTER, key.pluginId(), key.toolId(), entry.qualifiedId());
            tools.put(key, entry);
            try {
                reconcileSurfacesOnEdt();
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: publishes paired After(false) before rethrowing
                FatalErrors.rethrowIfFatal(failure);
                tools.remove(key, entry);
                lifecycleEvents.after(
                        TemporaryDeformLifecycleEvent.Kind.REGISTER,
                        key.pluginId(),
                        key.toolId(),
                        entry.qualifiedId(),
                        false);
                throw failure;
            }
            lifecycleEvents.on(
                    TemporaryDeformLifecycleEvent.Kind.REGISTER, key.pluginId(), key.toolId(), entry.qualifiedId());
            lifecycleEvents.after(
                    TemporaryDeformLifecycleEvent.Kind.REGISTER,
                    key.pluginId(),
                    key.toolId(),
                    entry.qualifiedId(),
                    true);
            return null;
        });
        final AtomicBoolean disposed = new AtomicBoolean();
        return () -> {
            if (!disposed.compareAndSet(false, true)) {
                return;
            }
            EdtDispatch.runEventually("temporary deform unregister", () -> {
                if (tools.remove(key, entry)) {
                    lifecycleEvents.before(
                            TemporaryDeformLifecycleEvent.Kind.UNREGISTER,
                            key.pluginId(),
                            key.toolId(),
                            entry.qualifiedId());
                    try {
                        if (active != null && active.key().equals(key)) {
                            deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE);
                        }
                        reconcileSurfacesOnEdt();
                    } catch (Throwable failure) {
                        // @containment-exempt: publishes paired After(false) before rethrowing
                        FatalErrors.rethrowIfFatal(failure);
                        lifecycleEvents.after(
                                TemporaryDeformLifecycleEvent.Kind.UNREGISTER,
                                key.pluginId(),
                                key.toolId(),
                                entry.qualifiedId(),
                                false);
                        throw failure;
                    }
                    lifecycleEvents.on(
                            TemporaryDeformLifecycleEvent.Kind.UNREGISTER,
                            key.pluginId(),
                            key.toolId(),
                            entry.qualifiedId());
                    lifecycleEvents.after(
                            TemporaryDeformLifecycleEvent.Kind.UNREGISTER,
                            key.pluginId(),
                            key.toolId(),
                            entry.qualifiedId(),
                            true);
                }
            });
        };
    }

    /** Activates one tool owned by the specified plugin generation on the current modeling view. */
    public boolean activate(final String pluginId, final long pluginGeneration, final String toolId) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(toolId, "toolId");
        final ToolKey key = new ToolKey(pluginId, pluginGeneration, toolId);
        return EdtDispatch.call("temporary deform activate", () -> {
            final ToolEntry entry = tools.get(key);
            if (entry == null) {
                throw new IllegalStateException("temporary deform tool is not registered: " + toolId);
            }
            return activateEntryOnEdt(entry);
        });
    }

    /** Returns the plugin-local active tool id for one plugin generation, if active. */
    public Optional<String> activeToolId(final String pluginId, final long pluginGeneration) {
        Objects.requireNonNull(pluginId, "pluginId");
        return EdtDispatch.call("temporary deform activeToolId", () -> {
            if (active != null
                    && active.key().pluginId().equals(pluginId)
                    && active.key().pluginGeneration() == pluginGeneration) {
                return Optional.of(active.key().toolId());
            }
            return Optional.empty();
        });
    }

    /** Deactivates the active custom temporary deform tool if it belongs to the specified generation. */
    public void deactivate(final String pluginId, final long pluginGeneration) {
        Objects.requireNonNull(pluginId, "pluginId");
        EdtDispatch.runEventually("temporary deform deactivate", () -> {
            if (active != null
                    && active.key().pluginId().equals(pluginId)
                    && active.key().pluginGeneration() == pluginGeneration) {
                deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE);
            }
        });
    }

    /** Deactivates any currently active custom temporary deform tool regardless of owner. */
    public void unbindActive() {
        EdtDispatch.runEventually(
                "temporary deform unbind", () -> deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE));
    }

    @Override
    public void onHostUnbind(final Object manager, final Object actionContext) {
        if (manager == null) {
            return;
        }
        EdtDispatch.runEventually("temporary deform host unbind", () -> {
            if (active != null && active.manager() == manager) {
                deactivateOnEdt(false, TemporaryDeformLifecycleEvent.Kind.HOST_UNBIND);
            }
        });
    }

    @Override
    public void onHostSwitchToNative(final Object manager, final Object handlerType) {
        if (manager == null) {
            return;
        }
        EdtDispatch.runEventually("temporary deform host switch", () -> {
            if (active != null && active.manager() == manager) {
                deactivateOnEdt(false, TemporaryDeformLifecycleEvent.Kind.HOST_SWITCH_TO_NATIVE);
            }
        });
    }

    @Override
    public void onToolDetailInit(final Object toolDetailPanel, final Object completePack) {
        if (toolDetailPanel == null) {
            return;
        }
        EdtDispatch.runEventually("temporary deform detail init", () -> {
            if (closed) {
                return;
            }
            toolDetailAdapter.ensurePanelHooked(
                    toolDetailPanel,
                    this::activateByQualifiedIdOnEdt,
                    () -> deactivateOnEdt(false, TemporaryDeformLifecycleEvent.Kind.HOST_SWITCH_TO_NATIVE));
            reconcileToolDetailPanelOnEdt(toolDetailPanel);
        });
    }

    @Override
    public void onToolDetailRefresh(final Object toolDetailPanel, final Object modelingView) {
        if (toolDetailPanel == null) {
            return;
        }
        EdtDispatch.runEventually("temporary deform detail refresh", () -> {
            if (closed) {
                return;
            }
            reconcileToolDetailPanelOnEdt(toolDetailPanel);
        });
    }

    @Override
    public void close() {
        EdtDispatch.runEventually("temporary deform coordinator close", () -> {
            if (closed) {
                return;
            }
            closed = true;
            disconnectOnEdt();
            tools.clear();
        });
    }

    private void disconnectOnEdt() {
        lifecycleReady = false;
        deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE);
        menuAdapter.clear();
        toolDetailAdapter.clearAll();
        toolDetailAdapter.setHostProfile(null);
        resolver = null;
        profile = null;
        hostLoader = null;
        hostClasses = null;
        bindings = null;
    }

    private void activateByQualifiedIdOnEdt(final String qualifiedId) {
        for (final ToolEntry entry : tools.values()) {
            if (entry.qualifiedId().equals(qualifiedId)) {
                try {
                    activateEntryOnEdt(entry);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    RuntimeDiagnostics.warn(
                            LOG_COMPONENT,
                            "Custom tool activation failed safely: "
                                    + failure.getClass().getSimpleName());
                }
                return;
            }
        }
    }

    private boolean activateEntryOnEdt(final ToolEntry entry) {
        if (closed || !lifecycleReady || resolver == null || profile == null || hostLoader == null) {
            return false;
        }
        entry.permissions().check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "temporaryDeformTools.activate");
        entry.permissions().check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "temporaryDeformTools.activate");

        if (active != null && active.key().equals(entry.key())) {
            reconcileToolDetailsOnEdt();
            return true;
        }
        final ToolKey key = entry.key();
        if (lifecycleEvents
                .veto(TemporaryDeformLifecycleEvent.Kind.ACTIVATE, key.pluginId(), key.toolId(), entry.qualifiedId())
                .isPresent()) {
            return false;
        }
        final HostModelingTarget target;
        try {
            target = resolveCurrentModelingTarget();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            lifecycleEvents.before(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE, key.pluginId(), key.toolId(), entry.qualifiedId());
            lifecycleEvents.after(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                    key.pluginId(),
                    key.toolId(),
                    entry.qualifiedId(),
                    false);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Temporary deform activation failed safely: "
                            + failure.getClass().getSimpleName());
            return false;
        }
        if (target == null) {
            lifecycleEvents.before(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE, key.pluginId(), key.toolId(), entry.qualifiedId());
            lifecycleEvents.after(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                    key.pluginId(),
                    key.toolId(),
                    entry.qualifiedId(),
                    false);
            return false;
        }
        if (active != null) {
            deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE);
        }
        lifecycleEvents.before(
                TemporaryDeformLifecycleEvent.Kind.ACTIVATE, key.pluginId(), key.toolId(), entry.qualifiedId());
        boolean activated = false;
        try {
            final TemporaryDeformHostBindings activeBindings =
                    activeBindings(target.manager().getClass());
            final Class<?> managerClass = target.manager().getClass();
            final MethodHandle enterSnapshot =
                    activeBindings.virtual(managerClass, "managerEnterSnapshot", MT_OBJ_OBJ_TO_BOOL);
            final boolean prepared = invokeBool2(enterSnapshot, target.manager(), target.actionContext());
            if (!prepared) {
                return false;
            }
            final NativeTemporaryDeformHandlerAdapter handlerAdapter = new NativeTemporaryDeformHandlerAdapter(
                    profile,
                    hostLoader,
                    entry.tool(),
                    this::reconcileToolDetailsOnEdt,
                    () -> repaintCanvas(target.modelingView(), target.actionContext()),
                    () -> deactivateOnEdt(true, TemporaryDeformLifecycleEvent.Kind.DEACTIVATE));
            final MethodHandle handlerSetter =
                    activeBindings.setter(managerClass, "managerHandlerSetter", MT_OBJ_OBJ_TO_VOID);
            invokeVoid2(handlerSetter, target.manager(), handlerAdapter.hostProxy());

            active = new ActiveSession(
                    entry.key(), entry.qualifiedId(), target.manager(), target.modelingView(), handlerAdapter);

            final MethodHandle enterFinish =
                    activeBindings.virtual(managerClass, "managerEnterFinish", MT_OBJ_OBJ_TO_VOID);
            invokeVoid2(enterFinish, target.manager(), target.actionContext());

            final MethodHandle lockPalettes = activeBindings.virtual(managerClass, "lockMethodName", MT_OBJ_TO_VOID);
            invokeVoid1(lockPalettes, target.manager());

            reconcileToolDetailsOnEdt();
            lifecycleEvents.on(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE, key.pluginId(), key.toolId(), entry.qualifiedId());
            activated = true;
            lifecycleEvents.after(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                    key.pluginId(),
                    key.toolId(),
                    entry.qualifiedId(),
                    true);
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                deactivateOnEdt(false, null);
            } catch (Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Temporary deform activation failed safely: "
                            + failure.getClass().getSimpleName());
            return false;
        } finally {
            if (!activated) {
                lifecycleEvents.after(
                        TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                        key.pluginId(),
                        key.toolId(),
                        entry.qualifiedId(),
                        false);
            }
        }
    }

    private void deactivateOnEdt(final boolean invokeNativeUnbind, final TemporaryDeformLifecycleEvent.Kind kind) {
        final ActiveSession current = active;
        active = null;
        if (current != null) {
            if (kind != null) {
                lifecycleEvents.before(
                        kind, current.key().pluginId(), current.key().toolId(), current.qualifiedId());
            }
            try {
                if (invokeNativeUnbind && resolver != null && hostLoader != null) {
                    try {
                        final TemporaryDeformHostBindings activeBindings =
                                activeBindings(current.modelingView().getClass());
                        final Object completePack = invoke1(
                                activeBindings.virtual(
                                        current.modelingView().getClass(), "viewContextGetCompletePack", MT_OBJ_TO_OBJ),
                                current.modelingView());
                        final Object actionCtx = createActionContext(current.manager(), completePack);
                        if (actionCtx != null) {
                            invokeVoid2(
                                    activeBindings.virtual(
                                            current.manager().getClass(), "managerUnbind", MT_OBJ_OBJ_TO_VOID),
                                    current.manager(),
                                    actionCtx);
                        }
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        RuntimeDiagnostics.warn(
                                LOG_COMPONENT,
                                "Native temporary handler unbind failed safely: "
                                        + failure.getClass().getSimpleName());
                    }
                }
                if (current.handlerAdapter() != null) {
                    current.handlerAdapter().deactivate();
                }
                reconcileToolDetailsOnEdt();
            } catch (Throwable failure) {
                // @containment-exempt: publishes paired After(false) before rethrowing
                FatalErrors.rethrowIfFatal(failure);
                if (kind != null) {
                    lifecycleEvents.after(
                            kind, current.key().pluginId(), current.key().toolId(), current.qualifiedId(), false);
                }
                throw failure;
            }
            if (kind != null) {
                lifecycleEvents.on(kind, current.key().pluginId(), current.key().toolId(), current.qualifiedId());
                lifecycleEvents.after(
                        kind, current.key().pluginId(), current.key().toolId(), current.qualifiedId(), true);
            }
            return;
        }
        reconcileToolDetailsOnEdt();
    }

    private HostModelingTarget resolveCurrentModelingTarget() throws ReflectiveOperationException {
        final Object app = resolver.invokeStatic(APP);
        final Object currentView = resolver.invoke(CURRENT_VIEW, app);
        if (!resolver.isInstance(VIEW_CLASS, currentView)) {
            return null;
        }
        final Object pack = resolver.invoke(PACK, currentView);
        final TemporaryDeformHostBindings activeBindings = activeBindings(currentView.getClass());
        final Object manager = invoke1(
                activeBindings.virtual(currentView.getClass(), "modelingViewGetTemporaryHandlerManager", MT_OBJ_TO_OBJ),
                currentView);
        if (manager == null || pack == null) {
            return null;
        }
        final Object actionContext = createActionContext(manager, pack);
        if (actionContext == null) {
            return null;
        }
        return new HostModelingTarget(currentView, manager, actionContext);
    }

    private Object createActionContext(final Object manager, final Object completePack)
            throws ReflectiveOperationException {
        if (manager == null || completePack == null || hostClasses == null) {
            return null;
        }
        final TemporaryDeformHostBindings activeBindings = activeBindings(manager.getClass());
        final MethodHandle factory =
                activeBindings.staticCall(manager.getClass(), "managerCreateActionContext", MT_OBJ_TO_OBJ);
        return invoke1(factory, completePack);
    }

    private void repaintCanvas(final Object modelingView, final Object actionContext) {
        if (hostClasses != null && actionContext != null) {
            final Optional<Class<?>> baseClass = hostClasses.optionalLoad(ACTION_BASE_CLASS);
            if (baseClass.isPresent()) {
                final TemporaryDeformHostBindings activeBindings = activeBindings(baseClass.get());
                try {
                    final MethodHandle repaint =
                            activeBindings.staticCall(baseClass.get(), "actionBaseRepaintCanvas", MT_REPAINT_CANVAS);
                    invoke(repaint, actionContext, false, 1, null);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
        }
        if (modelingView == null) {
            return;
        }
        final TemporaryDeformHostBindings activeBindings = activeBindings(modelingView.getClass());
        final MethodHandle getPack =
                activeBindings.optionalVirtual(modelingView.getClass(), "viewContextGetCompletePack", MT_OBJ_TO_OBJ);
        if (getPack == null) {
            return;
        }
        try {
            final Object pack = invoke1(getPack, modelingView);
            if (pack != null) {
                final MethodHandle updateProject =
                        activeBindings.optionalVirtual(pack.getClass(), "completePackUpdateProject", MT_OBJ_TO_VOID);
                if (updateProject != null) {
                    invokeVoid1(updateProject, pack);
                }
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private TemporaryDeformHostBindings activeBindings(final Class<?> fallbackType) {
        if (bindings != null) {
            return bindings;
        }
        final ClassLoader loader = hostLoader != null ? hostLoader : fallbackType.getClassLoader();
        return TemporaryDeformHostBindings.forProfile(profile, loader);
    }

    private void reconcileSurfacesOnEdt() {
        reconcileMenuOnEdt();
        reconcileToolDetailsOnEdt();
    }

    private void reconcileMenuOnEdt() {
        final List<NativeTemporaryDeformMenuAdapter.MenuEntry> entries = tools.values().stream()
                .sorted(TOOL_ORDER)
                .map(entry -> new NativeTemporaryDeformMenuAdapter.MenuEntry(
                        entry.qualifiedId(),
                        entry.tool().label(),
                        entry.tool().order(),
                        () -> activateByQualifiedIdOnEdt(entry.qualifiedId())))
                .toList();
        menuAdapter.reconcile(entries);
    }

    private void reconcileToolDetailsOnEdt() {
        final List<NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry> entries = toolDetailEntries();
        final ToolEntry activeEntry = active != null ? tools.get(active.key()) : null;
        toolDetailAdapter.reconcileAll(
                entries,
                activeEntry != null ? activeEntry.qualifiedId() : null,
                activeEntry != null ? activeEntry.tool().options() : List.of(),
                this::handleOptionChangedOnEdt,
                this::activateByQualifiedIdOnEdt,
                () -> deactivateOnEdt(false, TemporaryDeformLifecycleEvent.Kind.HOST_SWITCH_TO_NATIVE));
    }

    private void reconcileToolDetailPanelOnEdt(final Object panel) {
        final ToolEntry activeEntry = active != null ? tools.get(active.key()) : null;
        toolDetailAdapter.reconcilePanel(
                panel,
                toolDetailEntries(),
                activeEntry != null ? activeEntry.qualifiedId() : null,
                activeEntry != null ? activeEntry.tool().options() : List.of(),
                this::handleOptionChangedOnEdt,
                this::activateByQualifiedIdOnEdt,
                () -> deactivateOnEdt(false, TemporaryDeformLifecycleEvent.Kind.HOST_SWITCH_TO_NATIVE));
    }

    private void handleOptionChangedOnEdt(final String optionId, final String value) {
        if (active != null) {
            active.handlerAdapter().notifyOptionChanged(optionId, value);
            repaintCanvas(active.modelingView(), createQuietActionContext(active));
        }
    }

    private Object createQuietActionContext(final ActiveSession session) {
        try {
            final TemporaryDeformHostBindings activeBindings =
                    activeBindings(session.modelingView().getClass());
            final Object pack = invoke1(
                    activeBindings.virtual(
                            session.modelingView().getClass(), "viewContextGetCompletePack", MT_OBJ_TO_OBJ),
                    session.modelingView());
            return createActionContext(session.manager(), pack);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private List<NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry> toolDetailEntries() {
        return tools.values().stream()
                .sorted(TOOL_ORDER)
                .map(entry -> new NativeTemporaryDeformToolDetailAdapter.ToolDetailEntry(
                        entry.qualifiedId(), entry.tool().label(), entry.tool().order()))
                .toList();
    }

    private static String qualifyId(final ToolKey key) {
        return key.pluginId() + QUALIFIED_ID_SEPARATOR + key.pluginGeneration() + QUALIFIED_ID_SEPARATOR + key.toolId();
    }

    private record ToolKey(String pluginId, long pluginGeneration, String toolId) {}

    private record ToolEntry(
            ToolKey key, String qualifiedId, TemporaryDeformTool tool, PermissionChecker permissions) {}

    private record ActiveSession(
            ToolKey key,
            String qualifiedId,
            Object manager,
            Object modelingView,
            NativeTemporaryDeformHandlerAdapter handlerAdapter) {}

    private record HostModelingTarget(Object modelingView, Object manager, Object actionContext) {}
}
