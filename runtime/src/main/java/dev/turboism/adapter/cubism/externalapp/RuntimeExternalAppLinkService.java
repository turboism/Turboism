package dev.turboism.adapter.cubism.externalapp;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.IntegrationExternalAppAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent.Descriptor;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult.Status;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runtime implementation of {@link ExternalAppLinkService} gated on
 * {@link ExternalAppIntegrationVerificationManifest}.
 *
 * <p>All host class/member access goes strictly through {@link VerifiedMemberResolver} and
 * generated {@link IntegrationExternalAppAliases}. State-change notifications are strictly
 * event-driven via the host's {@code Function0} callback registration, preserving any pre-existing
 * or subsequently registered host callback chain through {@link ExternalAppCallbackBridge}.</p>
 */
public final class RuntimeExternalAppLinkService implements ExternalAppLinkService, AutoCloseable {

    private static final EditorCallSiteScope<GeneratedExternalAppLinkCallSites> EXTERNAL_CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedExternalAppLinkCallSites::bind,
                    GeneratedExternalAppLinkCallSites::isClosed,
                    GeneratedExternalAppLinkCallSites::close);
    private static final EditorCallSiteScope<GeneratedExternalAppConfigCallSites> CONFIG_CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedExternalAppConfigCallSites::bind,
                    GeneratedExternalAppConfigCallSites::isClosed,
                    GeneratedExternalAppConfigCallSites::close);

    private static final String DIAGNOSTIC_COMPONENT = "external-app-link";
    private static final String UNAVAILABLE_REASON =
            "External-application WebSocket integration is unavailable on this host (requires Cubism 5.1.00+).";
    private static final String CONFIG_INSTANCE_ALIAS = "cubism.editor-command.config.instance";
    private static final String CONFIG_READ_ALIAS = "cubism.editor-command.config.read";
    private static final String CONFIG_WRITE_ALIAS = "cubism.editor-command.config.write";
    private static final String REMOTE_CONFIG_KEY = "CExternalAppSettingDialog.RemoteConnect";

    private final VerifiedMemberResolver externalResolver;
    private final VerifiedMemberResolver configResolver;
    private final Consumer<ExternalAppLinkStateChangedEvent> eventPublisher;
    private final Supplier<RuntimeEventBroker> eventBrokerSupplier;
    private final Clock clock;
    private final Object lifecycleLock = new Object();

    private volatile Object installedCallbackInstance;
    private volatile Object installedCallbackProxy;
    private volatile Object previousHostCallback;
    private volatile boolean restoringCallback;
    private ExternalAppCallbackBridge.Interceptor callbackInterceptor;

    /**
     * Creates a runtime external-application link service.
     *
     * @param externalResolver verified resolver for the {@code integration-external-app} slice,
     *     or {@code null} for fail-closed unavailable behavior
     * @param configResolver optional verified resolver for host config persistence (top-menu slice)
     * @param eventPublisher optional consumer receiving {@link ExternalAppLinkStateChangedEvent}
     */
    public RuntimeExternalAppLinkService(
            final VerifiedMemberResolver externalResolver,
            final VerifiedMemberResolver configResolver,
            final Consumer<ExternalAppLinkStateChangedEvent> eventPublisher) {
        this(externalResolver, configResolver, eventPublisher, null, Clock.systemUTC());
    }

    /**
     * Creates a runtime external-application link service with an explicit clock (for testing).
     *
     * @param externalResolver verified resolver for the {@code integration-external-app} slice
     * @param configResolver optional verified resolver for host config persistence
     * @param eventPublisher optional consumer receiving {@link ExternalAppLinkStateChangedEvent}
     * @param clock clock used to timestamp state-change events
     */
    public RuntimeExternalAppLinkService(
            final VerifiedMemberResolver externalResolver,
            final VerifiedMemberResolver configResolver,
            final Consumer<ExternalAppLinkStateChangedEvent> eventPublisher,
            final Clock clock) {
        this(externalResolver, configResolver, eventPublisher, null, clock);
    }

    /**
     * Creates a runtime external-application link service with lifecycle event publication.
     *
     * @param externalResolver verified resolver for the {@code integration-external-app} slice
     * @param configResolver optional verified resolver for host config persistence
     * @param eventPublisher optional consumer receiving {@link ExternalAppLinkStateChangedEvent}
     * @param eventBrokerSupplier optional supplier returning the active {@link RuntimeEventBroker}
     */
    public RuntimeExternalAppLinkService(
            final VerifiedMemberResolver externalResolver,
            final VerifiedMemberResolver configResolver,
            final Consumer<ExternalAppLinkStateChangedEvent> eventPublisher,
            final Supplier<RuntimeEventBroker> eventBrokerSupplier) {
        this(externalResolver, configResolver, eventPublisher, eventBrokerSupplier, Clock.systemUTC());
    }

    /**
     * Creates a runtime external-application link service with lifecycle event publication and an
     * explicit clock.
     *
     * @param externalResolver verified resolver for the {@code integration-external-app} slice
     * @param configResolver optional verified resolver for host config persistence
     * @param eventPublisher optional consumer receiving {@link ExternalAppLinkStateChangedEvent}
     * @param eventBrokerSupplier optional supplier returning the active {@link RuntimeEventBroker}
     * @param clock clock used to timestamp state-change events
     */
    public RuntimeExternalAppLinkService(
            final VerifiedMemberResolver externalResolver,
            final VerifiedMemberResolver configResolver,
            final Consumer<ExternalAppLinkStateChangedEvent> eventPublisher,
            final Supplier<RuntimeEventBroker> eventBrokerSupplier,
            final Clock clock) {
        this.externalResolver = externalResolver;
        this.configResolver = configResolver;
        this.eventPublisher = eventPublisher;
        this.eventBrokerSupplier = eventBrokerSupplier;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Installs the event-driven callback bridge on the host's WebSocket server instance while
     * chaining any pre-existing or subsequently registered host callback.
     *
     * @return {@code true} if the callback bridge is installed, {@code false} if unavailable
     */
    public boolean installCallbackBridge() {
        synchronized (lifecycleLock) {
            if (installedCallbackProxy != null) {
                return true;
            }
            if (!isAuthorized()) {
                return false;
            }
            final Object instance = resolveServerInstance();
            final Object existing = EXTERNAL_CALL_SITES.getField(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppCallbackField, instance);
            this.previousHostCallback = existing;
            final Object proxy = externalResolver.createFunctionalArgumentProxy(
                    IntegrationExternalAppAliases.SET_CALLBACK, 0, ignored -> {
                        final Object delegate = this.previousHostCallback;
                        try {
                            if (delegate != null) {
                                externalResolver.invokeFunctionalArgument(
                                        IntegrationExternalAppAliases.SET_CALLBACK, 0, delegate);
                            }
                        } finally {
                            dispatchStateChangedSafely();
                        }
                        return null;
                    });
            this.installedCallbackInstance = instance;
            this.installedCallbackProxy = proxy;
            final ExternalAppCallbackBridge.Interceptor interceptor = this::interceptHostSetCallback;
            this.callbackInterceptor = interceptor;
            ExternalAppCallbackBridge.register(interceptor);
            try {
                EXTERNAL_CALL_SITES.call(
                        externalResolver, GeneratedExternalAppLinkCallSites::externalAppSetCallback, instance, proxy);
            } catch (RuntimeException | Error failure) {
                ExternalAppCallbackBridge.unregister(interceptor);
                this.callbackInterceptor = null;
                this.installedCallbackInstance = null;
                this.installedCallbackProxy = null;
                this.previousHostCallback = null;
                throw failure;
            }
            return true;
        }
    }

    /**
     * Intercepts a host {@code SET_CALLBACK} call routed through {@link ExternalAppCallbackBridge}
     * so Turboism's single proxy remains installed while updating the chained host callback.
     */
    private Object interceptHostSetCallback(final Object serverInstance, final Object incomingCallback) {
        if (restoringCallback || !isAuthorized()) {
            return incomingCallback;
        }
        final Object proxy = installedCallbackProxy;
        final Object boundInstance = installedCallbackInstance;
        if (proxy == null || boundInstance == null || serverInstance != boundInstance) {
            return incomingCallback;
        }
        if (incomingCallback == proxy) {
            return proxy;
        }
        previousHostCallback = incomingCallback;
        return proxy;
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            final Object proxy = installedCallbackProxy;
            final Object instance = installedCallbackInstance;
            final Object previous = previousHostCallback;
            final ExternalAppCallbackBridge.Interceptor interceptor = callbackInterceptor;
            restoringCallback = true;
            ExternalAppCallbackBridge.unregister(interceptor);
            callbackInterceptor = null;
            installedCallbackProxy = null;
            installedCallbackInstance = null;
            previousHostCallback = null;
            try {
                if (proxy == null || instance == null || !isAuthorized()) {
                    return;
                }
                final Object current = EXTERNAL_CALL_SITES.getField(
                        externalResolver, GeneratedExternalAppLinkCallSites::externalAppCallbackField, instance);
                if (current == proxy) {
                    EXTERNAL_CALL_SITES.call(
                            externalResolver,
                            GeneratedExternalAppLinkCallSites::externalAppSetCallback,
                            instance,
                            previous);
                }
            } catch (RuntimeException ignored) {
                // Best-effort restore during host disconnect or shutdown.
            } finally {
                restoringCallback = false;
            }
        }
    }

    @Override
    public boolean isAvailable() {
        return isAuthorized();
    }

    @Override
    public ExternalAppLinkStatus status() {
        if (!isAuthorized()) {
            return ExternalAppLinkStatus.unavailable();
        }
        final Object instance = resolveServerInstance();
        final boolean connected = (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
        final int port = (Integer) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetPort, instance);
        final boolean allowRemote = (Boolean) EXTERNAL_CALL_SITES.callStatic(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetRemote);
        final int sessionCount = readSessionsInternal(instance).size();
        return new ExternalAppLinkStatus(
                true, connected, port, allowRemote, sessionCount, externalResolver.admittedCubismVersion());
    }

    @Override
    public List<ExternalAppSessionSummary> activeSessions() {
        if (!isAuthorized()) {
            return List.of();
        }
        return readSessionsInternal(resolveServerInstance());
    }

    @Override
    public ExternalAppOperationResult start(final ExternalAppLinkConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isServerControlAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        final Descriptor descriptor = serverDescriptor(Operation.START, config);
        return executeLifecycle(descriptor, () -> {
            synchronized (lifecycleLock) {
                if (!isServerControlAuthorized()) {
                    return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
                }
                return executeStartHost(config);
            }
        });
    }

    @Override
    public ExternalAppOperationResult stop() {
        if (!isServerControlAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        return executeLifecycle(Descriptor.simple(Operation.STOP), () -> {
            synchronized (lifecycleLock) {
                if (!isServerControlAuthorized()) {
                    return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
                }
                return executeStopHost();
            }
        });
    }

    @Override
    public ExternalAppOperationResult restart(final ExternalAppLinkConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isServerControlAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        final Descriptor descriptor = serverDescriptor(Operation.RESTART, config);
        return executeLifecycle(descriptor, () -> {
            synchronized (lifecycleLock) {
                if (!isServerControlAuthorized()) {
                    return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
                }
                return executeRestartHost(config);
            }
        });
    }

    @Override
    public ExternalAppAuthState getAuth(final String clientToken, final String origin) {
        final String token = requireToken(clientToken);
        if (!isAuthorized()) {
            return ExternalAppAuthState.unavailable(UNAVAILABLE_REASON);
        }
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        final boolean known = (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthExists, authManager, token);
        final boolean authorized = isV2Auth()
                ? (Boolean) EXTERNAL_CALL_SITES.call(
                        externalResolver,
                        GeneratedExternalAppLinkCallSites::externalAppAuthGetV2,
                        authManager,
                        token,
                        origin)
                : (Boolean) EXTERNAL_CALL_SITES.call(
                        externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthGetV1, authManager, token);
        return new ExternalAppAuthState(true, known, authorized, "");
    }

    @Override
    public ExternalAppOperationResult setAuth(final String clientToken, final String origin, final boolean authorized) {
        final String token = requireToken(clientToken);
        if (!isAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        final Descriptor descriptor = authDescriptor(Operation.SET_AUTH, token, origin, authorized);
        return executeLifecycle(descriptor, () -> executeSetAuthHost(token, origin, authorized));
    }

    @Override
    public ExternalAppOperationResult revokeAuth(final String clientToken, final String origin) {
        final String token = requireToken(clientToken);
        if (!isAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        final Descriptor descriptor = authDescriptor(Operation.REVOKE_AUTH, token, origin, false);
        return executeLifecycle(descriptor, () -> {
            final ExternalAppOperationResult denied = executeSetAuthHost(token, origin, false);
            if (!denied.succeeded()) {
                return denied;
            }
            final ExternalAppOperationResult saved = executeSaveAuthHost();
            if (!saved.succeeded()) {
                return saved;
            }
            return new ExternalAppOperationResult(
                    Status.OK,
                    "Revoked and persisted authorization for token "
                            + ExternalAppAuthorizedClient.maskToken(token)
                            + ".",
                    status());
        });
    }

    @Override
    public ExternalAppOperationResult saveAuth() {
        if (!isAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        return executeLifecycle(Descriptor.simple(Operation.SAVE_AUTH), this::executeSaveAuthHost);
    }

    @Override
    public ExternalAppOperationResult clearOldAuth() {
        if (!isAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        return executeLifecycle(Descriptor.simple(Operation.CLEAR_OLD_AUTH), this::executeClearOldAuthHost);
    }

    @Override
    public ExternalAppOperationResult resetAuth() {
        if (!isAuthorized()) {
            return ExternalAppOperationResult.unavailable(UNAVAILABLE_REASON);
        }
        return executeLifecycle(Descriptor.simple(Operation.RESET_AUTH), this::executeResetAuthHost);
    }

    private ExternalAppOperationResult executeStartHost(final ExternalAppLinkConfig config) {
        final Object manager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppManager);
        final Object instance = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppInstance, manager);
        final boolean connected = (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
        if (connected) {
            return new ExternalAppOperationResult(
                    Status.ALREADY_CONNECTED,
                    "External-application WebSocket server is already running.",
                    statusOf(instance));
        }
        final int oldPort = (Integer) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetPort, instance);
        final boolean oldRemote = (Boolean) EXTERNAL_CALL_SITES.callStatic(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetRemote);
        final Object companion = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppCompanion);
        final ConfigState configState = readRemoteConfigIfSupported();
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSetPort, instance, config.port());
            EXTERNAL_CALL_SITES.call(
                    externalResolver,
                    GeneratedExternalAppLinkCallSites::externalAppSetRemote,
                    companion,
                    config.allowRemoteConnections());
            writeRemoteConfigIfSupported(configState, config.allowRemoteConnections());
            EXTERNAL_CALL_SITES.call(externalResolver, GeneratedExternalAppLinkCallSites::externalAppStart, instance);
            return new ExternalAppOperationResult(
                    Status.OK,
                    "External-application WebSocket server started on port " + config.port() + ".",
                    statusOf(instance));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: fatal errors are merged with any rollback failure and rethrown after rollback
            final RollbackOutcome rollbackOutcome = handleMutationFailureRollback(
                    manager, instance, companion, oldPort, oldRemote, configState, false, failure);
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    formatStartOrRestartFailure(
                            "Failed to start external-application WebSocket server: ", failure, rollbackOutcome),
                    safeStatusOf(instance));
        }
    }

    private ExternalAppOperationResult executeStopHost() {
        final Object manager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppManager);
        final Object instance = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppInstance, manager);
        final boolean connected = (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
        if (!connected) {
            return new ExternalAppOperationResult(
                    Status.NOT_CONNECTED, "External-application WebSocket server is not running.", statusOf(instance));
        }
        try {
            EXTERNAL_CALL_SITES.call(externalResolver, GeneratedExternalAppLinkCallSites::externalAppStop, manager);
            return new ExternalAppOperationResult(
                    Status.OK, "External-application WebSocket server stopped.", statusOf(instance));
        } catch (RuntimeException failure) {
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    "Failed to stop external-application WebSocket server: " + safeMessage(failure),
                    statusOf(instance));
        }
    }

    private ExternalAppOperationResult executeRestartHost(final ExternalAppLinkConfig config) {
        final Object manager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppManager);
        final Object instance = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppInstance, manager);
        final boolean wasConnected = (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
        final int oldPort = (Integer) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetPort, instance);
        final boolean oldRemote = (Boolean) EXTERNAL_CALL_SITES.callStatic(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetRemote);
        final Object companion = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppCompanion);
        final ConfigState configState = readRemoteConfigIfSupported();
        try {
            if (wasConnected) {
                EXTERNAL_CALL_SITES.call(externalResolver, GeneratedExternalAppLinkCallSites::externalAppStop, manager);
            }
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSetPort, instance, config.port());
            EXTERNAL_CALL_SITES.call(
                    externalResolver,
                    GeneratedExternalAppLinkCallSites::externalAppSetRemote,
                    companion,
                    config.allowRemoteConnections());
            writeRemoteConfigIfSupported(configState, config.allowRemoteConnections());
            EXTERNAL_CALL_SITES.call(externalResolver, GeneratedExternalAppLinkCallSites::externalAppStart, instance);
            return new ExternalAppOperationResult(
                    Status.OK,
                    "External-application WebSocket server restarted on port " + config.port() + ".",
                    statusOf(instance));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: fatal errors are merged with any rollback failure and rethrown after rollback
            final RollbackOutcome rollbackOutcome = handleMutationFailureRollback(
                    manager, instance, companion, oldPort, oldRemote, configState, wasConnected, failure);
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    formatStartOrRestartFailure(
                            "Failed to restart external-application WebSocket server: ", failure, rollbackOutcome),
                    safeStatusOf(instance));
        }
    }

    private ExternalAppOperationResult executeSetAuthHost(
            final String token, final String origin, final boolean authorized) {
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        try {
            if (isV2Auth()) {
                EXTERNAL_CALL_SITES.call(
                        externalResolver,
                        GeneratedExternalAppLinkCallSites::externalAppAuthSetV2,
                        authManager,
                        token,
                        origin,
                        authorized);
            } else {
                EXTERNAL_CALL_SITES.call(
                        externalResolver,
                        GeneratedExternalAppLinkCallSites::externalAppAuthSetV1,
                        authManager,
                        token,
                        authorized);
            }
            return new ExternalAppOperationResult(
                    Status.OK,
                    "Updated authorization for token "
                            + ExternalAppAuthorizedClient.maskToken(token)
                            + " to "
                            + authorized
                            + ".",
                    status());
        } catch (RuntimeException failure) {
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    "Failed to update authorization for token "
                            + ExternalAppAuthorizedClient.maskToken(token)
                            + ": "
                            + safeMessage(failure),
                    status());
        }
    }

    private ExternalAppOperationResult executeSaveAuthHost() {
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthSave, authManager);
            return new ExternalAppOperationResult(
                    Status.OK, "Saved external-application authorization table.", status());
        } catch (RuntimeException failure) {
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    "Failed to save external-application authorization table: " + safeMessage(failure),
                    status());
        }
    }

    private ExternalAppOperationResult executeClearOldAuthHost() {
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthClearOld, authManager);
            return new ExternalAppOperationResult(
                    Status.OK, "Cleared expired external-application authorization entries.", status());
        } catch (RuntimeException failure) {
            return new ExternalAppOperationResult(
                    Status.FAILED, "Failed to clear expired authorization entries: " + safeMessage(failure), status());
        }
    }

    private ExternalAppOperationResult executeResetAuthHost() {
        if (!externalResolver.hasAlias(IntegrationExternalAppAliases.AUTH_RESET)) {
            return new ExternalAppOperationResult(
                    Status.UNSUPPORTED_VERSION,
                    "resetAuth requires Cubism 5.1.02 or later; clear() is not used as a fallback.",
                    status());
        }
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthReset, authManager);
            return new ExternalAppOperationResult(
                    Status.OK, "Reset external-application authorization table.", status());
        } catch (RuntimeException failure) {
            return new ExternalAppOperationResult(
                    Status.FAILED,
                    "Failed to reset external-application authorization table: " + safeMessage(failure),
                    status());
        }
    }

    private ExternalAppOperationResult executeLifecycle(
            final Descriptor descriptor, final Supplier<ExternalAppOperationResult> action) {
        final RuntimeEventBroker broker = currentEventBroker();
        final ExternalAppLinkStatus beforeStatus = broker == null ? null : safeStatus();
        if (broker != null) {
            final Optional<String> veto =
                    broker.publishRuntimeCancellableScoped(ExternalAppLinkLifecycleEvent.BeforeVeto.class, () -> {
                        final ExternalAppLinkLifecycleEvent.BeforeVeto.Callback callback =
                                ExternalAppLinkLifecycleEvent.BeforeVeto.openCallback(descriptor, beforeStatus);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public ExternalAppLinkLifecycleEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                DeferredSemanticLifecycleScope.recordVeto();
                return ExternalAppOperationResult.cancelled(veto.get(), beforeStatus);
            }
            publishBeforeSafely(broker, descriptor, beforeStatus);
        }
        ExternalAppOperationResult result = null;
        try {
            result = DeferredSemanticLifecycleScope.enterIfPresent(action, ExternalAppOperationResult::succeeded);
            return result;
        } finally {
            if (broker != null) {
                if (result != null) {
                    if (result.succeeded()) {
                        publishOnSafely(broker, descriptor, result.snapshot());
                    }
                    publishAfterSafely(broker, descriptor, beforeStatus, result);
                } else {
                    publishAfterSafely(
                            broker,
                            descriptor,
                            beforeStatus,
                            new ExternalAppOperationResult(
                                    Status.FAILED,
                                    "External-application link operation aborted abnormally.",
                                    safeStatus()));
                }
            }
        }
    }

    private static Descriptor serverDescriptor(final Operation operation, final ExternalAppLinkConfig config) {
        return new Descriptor(
                operation,
                Optional.of(config.port()),
                Optional.of(config.allowRemoteConnections()),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static Descriptor authDescriptor(
            final Operation operation, final String rawToken, final String origin, final boolean authorized) {
        final String masked = ExternalAppAuthorizedClient.maskToken(rawToken);
        final Optional<String> maskedOpt = masked.isBlank() ? Optional.empty() : Optional.of(masked);
        final Optional<String> originOpt =
                origin == null || origin.isBlank() ? Optional.empty() : Optional.of(origin.trim());
        return new Descriptor(
                operation, Optional.empty(), Optional.empty(), maskedOpt, originOpt, Optional.of(authorized));
    }

    private RuntimeEventBroker currentEventBroker() {
        return eventBrokerSupplier == null ? null : eventBrokerSupplier.get();
    }

    private ExternalAppLinkStatus safeStatus() {
        try {
            if (isAuthorized()) {
                return status();
            }
            if (isServerControlAuthorized()) {
                return statusOf(resolveServerInstance());
            }
            return ExternalAppLinkStatus.unavailable();
        } catch (RuntimeException ignored) {
            return ExternalAppLinkStatus.unavailable();
        }
    }

    private ExternalAppLinkStatus safeStatusOf(final Object instance) {
        try {
            return statusOf(instance);
        } catch (RuntimeException ignored) {
            return ExternalAppLinkStatus.unavailable();
        }
    }

    private static void publishBeforeSafely(
            final RuntimeEventBroker broker, final Descriptor descriptor, final ExternalAppLinkStatus beforeStatus) {
        try {
            broker.publishRuntimeSync(new ExternalAppLinkLifecycleEvent.Before(descriptor, beforeStatus));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Event publication failures must never alter the host operation.
        }
    }

    private static void publishOnSafely(
            final RuntimeEventBroker broker, final Descriptor descriptor, final ExternalAppLinkStatus status) {
        try {
            broker.publishRuntime(new ExternalAppLinkLifecycleEvent.On(descriptor, status));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void publishAfterSafely(
            final RuntimeEventBroker broker,
            final Descriptor descriptor,
            final ExternalAppLinkStatus beforeStatus,
            final ExternalAppOperationResult result) {
        try {
            broker.publishRuntime(new ExternalAppLinkLifecycleEvent.After(descriptor, beforeStatus, result));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    @Override
    public List<ExternalAppAuthorizedClient> listAuthorizedClients() {
        if (!isAuthorized()) {
            return List.of();
        }
        final Object authManager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthInstance);
        final Object appData = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthGetData, authManager);
        if (appData == null) {
            return List.of();
        }
        final Object rawApps = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthDataGetApps, appData);
        if (!(rawApps instanceof Map<?, ?> apps) || apps.isEmpty()) {
            return List.of();
        }
        final boolean hasOrigin = externalResolver.hasAlias(IntegrationExternalAppAliases.AUTH_ENTRY_ORIGIN);
        final List<ExternalAppAuthorizedClient> clients = new ArrayList<>(apps.size());
        for (Map.Entry<?, ?> entry : apps.entrySet()) {
            final String token = entry.getKey() == null ? "" : String.valueOf(entry.getKey());
            final Object memory = entry.getValue();
            if (memory == null) {
                continue;
            }
            final long accessTime = (Long) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthEntryAccessTime, memory);
            final boolean authorized = (Boolean) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthEntryAuthorized, memory);
            final boolean unauthorized = (Boolean) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthEntryUnauthorized, memory);
            final String origin = hasOrigin
                    ? stringOrEmpty(EXTERNAL_CALL_SITES.call(
                            externalResolver, GeneratedExternalAppLinkCallSites::externalAppAuthEntryOrigin, memory))
                    : "";
            clients.add(new ExternalAppAuthorizedClient(
                    token, ExternalAppAuthorizedClient.maskToken(token), origin, authorized, unauthorized, accessTime));
        }
        return List.copyOf(clients);
    }

    private boolean isServerControlAuthorized() {
        return externalResolver != null
                && externalResolver.authorizesFeature(
                        ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                        ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                        ExternalAppIntegrationVerificationManifest.REQUIRED_ALIASES);
    }

    private boolean isAuthorized() {
        if (externalResolver == null) {
            return false;
        }
        if (!externalResolver.authorizesFeature(
                ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                ExternalAppIntegrationVerificationManifest.LINK_SERVICE_COMMON_ALIASES)) {
            return false;
        }
        return externalResolver.authorizesFeature(
                        ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                        ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                        ExternalAppIntegrationVerificationManifest.AUTH_V2_ALIASES)
                || externalResolver.authorizesFeature(
                        ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                        ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                        ExternalAppIntegrationVerificationManifest.AUTH_V1_ALIASES);
    }

    private boolean isV2Auth() {
        return externalResolver.hasAlias(IntegrationExternalAppAliases.AUTH_GET_V2)
                && externalResolver.hasAlias(IntegrationExternalAppAliases.AUTH_SET_V2);
    }

    private Object resolveServerInstance() {
        final Object manager = EXTERNAL_CALL_SITES.getStaticField(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppManager);
        return EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppInstance, manager);
    }

    private ExternalAppLinkStatus statusOf(final Object instance) {
        final boolean connected = isServerConnected(instance);
        final int port = readServerPort(instance);
        final boolean allowRemote = readAllowRemote();
        final int sessionCount = readSessionsInternal(instance).size();
        return new ExternalAppLinkStatus(
                true, connected, port, allowRemote, sessionCount, externalResolver.admittedCubismVersion());
    }

    private boolean isServerConnected(final Object instance) {
        return (Boolean) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
    }

    private int readServerPort(final Object instance) {
        return (Integer) EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetPort, instance);
    }

    private boolean readAllowRemote() {
        return (Boolean) EXTERNAL_CALL_SITES.callStatic(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetRemote);
    }

    private List<ExternalAppSessionSummary> readSessionsInternal(final Object instance) {
        if (!externalResolver.hasAlias(IntegrationExternalAppAliases.SESSIONS)) {
            return List.of();
        }
        final Object raw = EXTERNAL_CALL_SITES.call(
                externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessions, instance);
        if (!(raw instanceof Collection<?> sessions) || sessions.isEmpty()) {
            return List.of();
        }
        final boolean hasOrigin = externalResolver.hasAlias(IntegrationExternalAppAliases.SESSION_ORIGIN);
        final List<ExternalAppSessionSummary> summaries = new ArrayList<>(sessions.size());
        for (Object session : sessions) {
            if (session == null) {
                continue;
            }
            final String sessionId = stringOrEmpty(EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionId, session));
            final String clientName = stringOrEmpty(EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionName, session));
            final String rawToken = stringOrEmpty(EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionToken, session));
            final String origin = hasOrigin
                    ? stringOrEmpty(EXTERNAL_CALL_SITES.call(
                            externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionOrigin, session))
                    : "";
            final boolean authorized = (Boolean) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionAuthorized, session);
            final boolean connected = (Boolean) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSessionConnected, session);
            summaries.add(new ExternalAppSessionSummary(
                    sessionId,
                    clientName,
                    ExternalAppAuthorizedClient.maskToken(rawToken),
                    origin,
                    authorized,
                    connected));
        }
        return List.copyOf(summaries);
    }

    private RollbackOutcome handleMutationFailureRollback(
            final Object manager,
            final Object instance,
            final Object companion,
            final int oldPort,
            final boolean oldRemote,
            final ConfigState configState,
            final boolean restoreRunning,
            final Throwable failure) {
        final RollbackOutcome outcome;
        try {
            outcome = rollback(manager, instance, companion, oldPort, oldRemote, configState, restoreRunning);
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: fatal errors merged with rollback failure before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
        }
        if (FatalErrors.isFatal(failure)) {
            if (outcome.failure() != null) {
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(outcome.failure(), failure));
            }
            FatalErrors.rethrowIfFatal(failure);
        }
        if (!outcome.verified()) {
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_COMPONENT, "External-application link rollback unverified: " + outcome.detail());
        }
        return outcome;
    }

    private static String formatStartOrRestartFailure(
            final String prefix, final Throwable failure, final RollbackOutcome rollbackOutcome) {
        final String base = prefix + safeMessage(failure);
        if (rollbackOutcome == null || rollbackOutcome.verified()) {
            return base;
        }
        return base + " (rollback unverified: " + rollbackOutcome.detail() + ")";
    }

    private RollbackOutcome rollback(
            final Object manager,
            final Object instance,
            final Object companion,
            final int oldPort,
            final boolean oldRemote,
            final ConfigState configState,
            final boolean restoreRunning) {
        Throwable failure = null;
        try {
            EXTERNAL_CALL_SITES.call(externalResolver, GeneratedExternalAppLinkCallSites::externalAppStop, manager);
        } catch (RuntimeException stopFailure) {
            // Continue restoring configuration even if stop reports already-stopped or fails.
            failure = stopFailure;
        }
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSetPort, instance, oldPort);
        } catch (RuntimeException portFailure) {
            failure = failure == null ? portFailure : failure;
        }
        try {
            EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppSetRemote, companion, oldRemote);
        } catch (RuntimeException remoteFailure) {
            failure = failure == null ? remoteFailure : failure;
        }
        try {
            writeRemoteConfigIfSupported(configState, configState == null ? null : configState.oldValue());
        } catch (RuntimeException configFailure) {
            failure = failure == null ? configFailure : failure;
        }
        if (restoreRunning) {
            try {
                EXTERNAL_CALL_SITES.call(
                        externalResolver, GeneratedExternalAppLinkCallSites::externalAppStart, instance);
            } catch (RuntimeException startFailure) {
                failure = failure == null ? startFailure : failure;
            }
        }
        final boolean portRestored;
        final boolean remoteRestored;
        final boolean configRestored;
        final boolean runningRestored;
        try {
            portRestored = readServerPort(instance) == oldPort;
            remoteRestored = readAllowRemote() == oldRemote;
            configRestored = configState == null
                    || Objects.equals(readRemoteConfigValue(configState.config()), configState.oldValue());
            runningRestored = !restoreRunning || isServerConnected(instance);
        } catch (RuntimeException readbackFailure) {
            final Throwable recorded = failure == null ? readbackFailure : failure;
            return new RollbackOutcome(recorded, false, "readback failed: " + safeMessage(readbackFailure));
        }
        if (failure != null || !portRestored || !remoteRestored || !configRestored || !runningRestored) {
            final String detail = "failure=" + (failure == null ? "none" : safeMessage(failure))
                    + " port=" + portRestored
                    + " remote=" + remoteRestored
                    + " config=" + configRestored
                    + " running=" + runningRestored;
            return new RollbackOutcome(failure, false, detail);
        }
        return RollbackOutcome.VERIFIED;
    }

    private Object readRemoteConfigValue(final Object config) {
        return CONFIG_CALL_SITES.call(
                configResolver, GeneratedExternalAppConfigCallSites::configRead, config, REMOTE_CONFIG_KEY, false);
    }

    private ConfigState readRemoteConfigIfSupported() {
        if (configResolver == null
                || !configResolver.hasAlias(CONFIG_INSTANCE_ALIAS)
                || !configResolver.hasAlias(CONFIG_READ_ALIAS)
                || !configResolver.hasAlias(CONFIG_WRITE_ALIAS)) {
            return null;
        }
        try {
            final Object config = CONFIG_CALL_SITES.getStaticField(
                    configResolver, GeneratedExternalAppConfigCallSites::configInstance);
            final Object oldValue = readRemoteConfigValue(config);
            return new ConfigState(config, oldValue);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void writeRemoteConfigIfSupported(final ConfigState state, final Object value) {
        if (state == null || configResolver == null) {
            return;
        }
        CONFIG_CALL_SITES.call(
                configResolver,
                GeneratedExternalAppConfigCallSites::configWrite,
                state.config(),
                REMOTE_CONFIG_KEY,
                value);
    }

    private void dispatchStateChangedSafely() {
        if (eventPublisher == null || !isAuthorized()) {
            return;
        }
        try {
            final Object instance = resolveServerInstance();
            final List<ExternalAppSessionSummary> sessions = readSessionsInternal(instance);
            final boolean connected = (Boolean) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppConnected, instance);
            final int port = (Integer) EXTERNAL_CALL_SITES.call(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetPort, instance);
            final boolean allowRemote = (Boolean) EXTERNAL_CALL_SITES.callStatic(
                    externalResolver, GeneratedExternalAppLinkCallSites::externalAppGetRemote);
            final ExternalAppLinkStatus snapshot = new ExternalAppLinkStatus(
                    true, connected, port, allowRemote, sessions.size(), externalResolver.admittedCubismVersion());
            eventPublisher.accept(new ExternalAppLinkStateChangedEvent(snapshot, sessions, clock.instant()));
        } catch (RuntimeException ignored) {
            // Never let event publication failure disrupt the host callback chain.
        }
    }

    private static String requireToken(final String clientToken) {
        Objects.requireNonNull(clientToken, "clientToken");
        final String trimmed = clientToken.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("clientToken must not be blank");
        }
        return trimmed;
    }

    private static String stringOrEmpty(final Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String safeMessage(final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    private record ConfigState(Object config, Object oldValue) {}

    private record RollbackOutcome(Throwable failure, boolean verified, String detail) {
        private static final RollbackOutcome VERIFIED = new RollbackOutcome(null, true, "");
    }
}
