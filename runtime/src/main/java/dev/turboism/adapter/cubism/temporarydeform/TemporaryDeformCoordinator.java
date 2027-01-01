package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.SelectorAdmission;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformTool;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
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
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_REPAINT_CANVAS_REPAINT = hostSymbol("repaintCanvas.repaint");

    private static final String LOG_COMPONENT = "temporary-deform";
    private static final String MANAGER_FIELD_HANDLER = hostSymbol("managerFieldHandler");
    private static final String MANAGER_ENTER_SNAPSHOT = hostSymbol("managerEnterSnapshot");
    private static final String MANAGER_ENTER_FINISH = hostSymbol("managerEnterFinish");
    private static final String MANAGER_UNBIND = hostSymbol("managerUnbind");
    private static final String MANAGER_ACTION_PACK_HELPER = hostSymbol("managerActionPackHelper");
    private static final String ACTION_CONTEXT_CLASS = hostSymbol("temporaryDeformCoordinator.actionContextClass");
    private static final String ACTION_BASE_CLASS = hostSymbol("temporaryDeformCoordinator.actionBaseClass");
    private static final String COMPLETE_PACK_CLASS = "com.live2d.cubism.pack.CECompletePack";
    private static final String QUALIFIED_ID_SEPARATOR = ":";
    private static final MethodType MT_REPAINT_DEFAULT =
            MethodType.methodType(void.class, Object.class, boolean.class, int.class, Object.class);

    private static final Comparator<ToolEntry> TOOL_ORDER =
            Comparator.comparingInt((ToolEntry entry) -> entry.tool().order()).thenComparing(ToolEntry::qualifiedId);

    private final Map<ToolKey, ToolEntry> tools = new LinkedHashMap<>();
    private final NativeTemporaryDeformMenuAdapter menuAdapter;
    private final NativeTemporaryDeformToolDetailAdapter toolDetailAdapter;
    private final TemporaryDeformLifecycleEvents lifecycleEvents = new TemporaryDeformLifecycleEvents();

    private VerifiedMemberResolver resolver;
    private GeneratedTemporaryDeformCallSites callSites;
    private TemporaryDeformHostProfile profile;
    private ClassLoader hostLoader;
    private HostClassCache hostClasses;
    private TemporaryDeformHostBindings hostBindings;
    private long hostGeneration;
    private boolean lifecycleReady;
    private boolean closed;
    /** Whether {@link #connect} ever bound host state, so {@link #disconnect} has work to do. */
    private volatile boolean everConnected;

    private ActiveSession active;

    /** Creates a new {@code TemporaryDeformCoordinator} instance. */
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
     *
     * @param nextResolver the next resolver
     * @param nextHostGeneration the next host generation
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
                    this.hostBindings =
                            TemporaryDeformHostBindings.forVersion(this.profile.editorVersion(), this.hostLoader);
                    toolDetailAdapter.setHostProfile(this.profile);
                }
            }
            reconcileSurfacesOnEdt();
        });
    }

    /**
     * Marks the ASM lifecycle hook ready state for the active host generation.
     *
     * @param targetHostGeneration the target host generation
     * @param ready whether ready is enabled
     */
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

    /**
     * Reports whether temporary deform tool integration is available on the active host.
     *
     * @return {@code true} if is available
     */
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

    /**
     * Registers one plugin tool and synchronizes native menus and Tool Details on the EDT.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param tool the tool
     * @param permissions the permissions
     * @return the register
     */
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

    /**
     * Activates one tool owned by the specified plugin generation on the current modeling view.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param toolId the tool id
     * @return {@code true} if activate succeeds
     */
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

    /**
     * Returns the plugin-local active tool id for one plugin generation, if active.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @return the active tool id
     */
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

    /**
     * Deactivates the active custom temporary deform tool if it belongs to the specified generation.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     */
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
        if (callSites != null) {
            callSites.close();
            callSites = null;
        }
        profile = null;
        hostLoader = null;
        hostClasses = null;
        hostBindings = null;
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
            final Class<?> actionCtxClass = hostClasses.load(ACTION_CONTEXT_CLASS);
            final boolean prepared =
                    invokeManagerEnterSnapshot(target.manager(), target.actionContext(), actionCtxClass);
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
            setManagerHandler(target.manager(), handlerAdapter.hostProxy());

            active = new ActiveSession(
                    entry.key(), entry.qualifiedId(), target.manager(), target.modelingView(), handlerAdapter);

            invokeManagerEnterFinish(target.manager(), target.actionContext(), actionCtxClass);
            invokeManagerLockPalettes(target.manager());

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

    private boolean invokeManagerEnterSnapshot(
            final Object manager, final Object actionContext, final Class<?> actionCtxClass)
            throws ReflectiveOperationException {
        if (hostBindings != null) {
            final MethodHandle mh = hostBindings.resolveVirtualFor(
                    manager,
                    "handlerManager",
                    "handlerManagerIsActive",
                    TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_BOOL);
            if (mh != null) {
                try {
                    return (boolean) mh.invokeExact(manager, actionContext);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        return Boolean.TRUE.equals(TemporaryDeformHostBindings.invokeDeclared(
                manager, MANAGER_ENTER_SNAPSHOT, new Class<?>[] {actionCtxClass}, actionContext));
    }

    private void setManagerHandler(final Object manager, final Object handlerProxy)
            throws ReflectiveOperationException {
        if (hostBindings != null) {
            final HostHandles.HostField field =
                    hostBindings.resolveFieldFor(manager, "handlerManager", "handlerManagerFieldHandler");
            if (field != null) {
                try {
                    field.set(manager, handlerProxy);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        TemporaryDeformHostBindings.writeDeclaredField(manager, MANAGER_FIELD_HANDLER, handlerProxy);
    }

    private void invokeManagerEnterFinish(
            final Object manager, final Object actionContext, final Class<?> actionCtxClass)
            throws ReflectiveOperationException {
        if (hostBindings != null) {
            final MethodHandle mh = hostBindings.resolveVirtualFor(
                    manager, "handlerManager", "handlerManagerRefresh", TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(manager, actionContext);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        TemporaryDeformHostBindings.invokeDeclared(
                manager, MANAGER_ENTER_FINISH, new Class<?>[] {actionCtxClass}, actionContext);
    }

    private void invokeManagerLockPalettes(final Object manager) throws ReflectiveOperationException {
        if (hostBindings != null) {
            final MethodHandle mh = hostBindings.resolveVirtualFor(
                    manager, "handlerManager", "lockMethodName", TemporaryDeformHostBindings.MT_OBJ_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(manager);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        TemporaryDeformHostBindings.invokeDeclared(manager, profile.lockMethodName(), new Class<?>[0]);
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
                        final Object completePack = getCompletePack(current.modelingView());
                        final Object actionCtx = createActionContext(current.manager(), completePack);
                        if (actionCtx != null) {
                            invokeManagerUnbind(current.manager(), actionCtx);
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

    private void invokeManagerUnbind(final Object manager, final Object actionCtx) throws ReflectiveOperationException {
        if (hostBindings != null) {
            final MethodHandle mh = hostBindings.resolveVirtualFor(
                    manager, "handlerManager", "handlerManagerClear", TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(manager, actionCtx);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        TemporaryDeformHostBindings.invokePublic(
                manager, MANAGER_UNBIND, new Class<?>[] {actionCtx.getClass()}, actionCtx);
    }

    private Object getCompletePack(final Object modelingView) throws ReflectiveOperationException {
        if (hostBindings != null) {
            return hostBindings.invoke0("viewContext", "viewContextGetCompletePack", modelingView, "getCompletePack");
        }
        return TemporaryDeformHostBindings.invokePublic(modelingView, "getCompletePack", new Class<?>[0]);
    }

    private Object getTemporaryHandlerManager(final Object modelingView) throws ReflectiveOperationException {
        if (hostBindings != null) {
            return hostBindings.invoke0(
                    "modelingViewContext",
                    "modelingViewGetTemporaryHandlerManager",
                    modelingView,
                    "getTemporaryHandlerManager");
        }
        return TemporaryDeformHostBindings.invokePublic(modelingView, "getTemporaryHandlerManager", new Class<?>[0]);
    }

    private GeneratedTemporaryDeformCallSites callSites() {
        if (callSites == null && resolver != null) {
            callSites = GeneratedTemporaryDeformCallSites.bind(resolver);
        }
        return callSites;
    }

    private HostModelingTarget resolveCurrentModelingTarget() throws ReflectiveOperationException {
        final GeneratedTemporaryDeformCallSites sites = callSites();
        if (sites == null) {
            return null;
        }
        final Object app = sites.appControllerInstance().invokeStatic();
        final Object currentView = sites.appControllerCurrentView().invoke(app);
        if (!sites.modelingViewClass().isInstance(currentView)) {
            return null;
        }
        final Object pack = sites.viewCompletePack().invoke(currentView);
        final Object manager = getTemporaryHandlerManager(currentView);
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
        if (hostBindings != null) {
            final MethodHandle mh = hostBindings.resolveStaticCallFor(
                    manager.getClass(), "handlerManagerGetActionManager", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
            if (mh != null) {
                return TemporaryDeformHostBindings.invokeHandle(mh, completePack);
            }
        }
        final Class<?> packClass = hostClasses.load(COMPLETE_PACK_CLASS);
        return TemporaryDeformHostBindings.invokeDeclaredStatic(
                manager.getClass(), MANAGER_ACTION_PACK_HELPER, new Class<?>[] {packClass}, completePack);
    }

    private void repaintCanvas(final Object modelingView, final Object actionContext) {
        if (hostClasses != null && actionContext != null) {
            final Optional<Class<?>> baseClass = hostClasses.optionalLoad(ACTION_BASE_CLASS);
            if (baseClass.isPresent()) {
                if (hostBindings != null) {
                    try {
                        final MethodHandle bound = hostBindings.resolveStaticCallFor(
                                baseClass.get(), "actionManagerNRepaintDefault", MT_REPAINT_DEFAULT);
                        if (bound != null) {
                            bound.invokeExact(actionContext, false, 1, (Object) null);
                            return;
                        }
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        if (TemporaryDeformHostBindings.isCubismHostClass(baseClass.get())) {
                            return;
                        }
                    }
                }
                if (!TemporaryDeformHostBindings.isCubismHostClass(baseClass.get())) {
                    final Method repaint = HostHandleBinder.optionalPublicMethod(
                            baseClass.get(),
                            HOST_REPAINT_CANVAS_REPAINT,
                            baseClass.get(),
                            boolean.class,
                            int.class,
                            Object.class);
                    if (repaint != null) {
                        try {
                            TemporaryDeformHostBindings.invokeMethod(repaint, null, actionContext, false, 1, null);
                            return;
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                        }
                    }
                }
            }
        }
        if (modelingView == null) {
            return;
        }
        try {
            final Object pack = getCompletePack(modelingView);
            if (pack != null) {
                if (hostBindings != null) {
                    hostBindings.invokeVoid0("completePack", "completePackUpdateProject", pack, "updateProject");
                    return;
                }
                final Method updateProject = HostHandleBinder.optionalPublicMethod(
                        pack.getClass(), hostSymbol("completePack.updateProject"));
                if (updateProject != null) {
                    TemporaryDeformHostBindings.invokeMethod(updateProject, pack);
                }
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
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
            final Object pack = getCompletePack(session.modelingView());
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
