package dev.turboism.script.gateway;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Package-private bootstrapper and collaborator graph container for {@link PythonSdkGatewaySession}.
 */
final class GatewaySessionComponents {

    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final Set<String> RESERVED_WIRE_TAGS = Set.of(
            "$h", "$t", "$e", "$r", "$cls", "$cb", "$cbm", "$shm", "$arr", "$err", "$map", "$tx_ref", "$fut", "$stream",
            "$p");

    final String ownerId;
    final PluginDescriptor pluginDescriptor;
    final long rootContextHandleId;
    final GatewayMethodIdRemapper methodIdRemapper;
    final AtomicBoolean sessionClosed = new AtomicBoolean(false);
    final GatewayInvocationPermissions invocationPermissions;
    final GatewaySessionRegistrations sessionRegistrations;
    final GatewayCallbackLifecycle callbackLifecycle;
    final GatewaySyncCallbackCoordinator syncCoordinator;
    final GatewayStreamAndFutureManager streamAndFutureManager;
    final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec;
    final GatewayWireCodec wireCodec;
    final GatewayEventBusBridge eventBusBridge;
    final GatewayTransactionBatchExecutor transactionBatchExecutor;
    final GatewayInvocationDispatcher invocationDispatcher;

    GatewaySessionComponents(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final PluginContext callerContext,
            final Set<String> allowedPermissions,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final PythonSdkGatewaySession.CallbackSender callbackSender,
            final Duration uiTimeout,
            final Duration callbackTimeout,
            final int[] methodIdRemap,
            final String[] remappedMemberKeys,
            final PluginDescriptor pluginDescriptor) {
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(callerContext, "callerContext");
        Objects.requireNonNull(handles, "handles");
        Objects.requireNonNull(dispatcher, "dispatcher");
        Objects.requireNonNull(callbackSender, "callbackSender");
        Objects.requireNonNull(uiTimeout, "uiTimeout");
        Objects.requireNonNull(callbackTimeout, "callbackTimeout");
        if (uiTimeout.isZero() || uiTimeout.isNegative()) {
            throw new IllegalArgumentException("uiTimeout must be positive");
        }
        if (callbackTimeout.isZero() || callbackTimeout.isNegative()) {
            throw new IllegalArgumentException("callbackTimeout must be positive");
        }
        final PluginEventBus pluginEventBus = GatewayEventBusBridge.unwrapPluginEventBus(callerContext.eventBus());
        this.pluginDescriptor = pluginDescriptor != null ? pluginDescriptor : callerContext.descriptor();
        final int owProjectSaveAsMethodId =
                dispatcher.resolveMethodId(OwProjectService.class.getName(), "saveProjectAs", UserFileHandle.class);
        this.methodIdRemapper = new GatewayMethodIdRemapper(methodIdRemap, remappedMemberKeys);
        final Duration edtCallbackTimeout =
                callbackTimeout.compareTo(PythonSdkGatewaySession.DEFAULT_EDT_CALLBACK_TIMEOUT) < 0
                        ? callbackTimeout
                        : PythonSdkGatewaySession.DEFAULT_EDT_CALLBACK_TIMEOUT;
        final Set<String> callerGranted = new LinkedHashSet<>();
        for (PluginPermission p : callerContext.permissions()) {
            callerGranted.add(p.id());
        }
        final boolean narrowed;
        final Set<String> grantedPermissionIds;
        final PermissionChecker sessionPermissionChecker;
        final PluginContext effectiveContext;
        if (allowedPermissions == null) {
            narrowed = false;
            grantedPermissionIds = Set.copyOf(callerGranted);
            sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(grantedPermissionIds);
            effectiveContext = callerContext;
        } else {
            for (String requested : allowedPermissions) {
                if (!callerGranted.contains(requested)) {
                    throw new CubismPermissionException("Calling plugin '"
                            + callerContext.descriptor().id()
                            + "' is not granted script permission: "
                            + requested);
                }
            }
            narrowed = true;
            grantedPermissionIds = Set.copyOf(allowedPermissions);
            sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(grantedPermissionIds);
            effectiveContext = GatewayPermissionPolicy.narrowContext(callerContext, grantedPermissionIds);
        }
        this.rootContextHandleId = handles.register(this.ownerId, effectiveContext, PluginContext.class.getName());
        this.invocationPermissions = new GatewayInvocationPermissions(
                this.ownerId, handles, grantedPermissionIds, narrowed, owProjectSaveAsMethodId);
        this.sessionRegistrations = new GatewaySessionRegistrations(callbackSender, uiTimeout);
        this.callbackLifecycle = new GatewayCallbackLifecycle(session, sessionClosed, callbackSender);
        this.syncCoordinator = new GatewaySyncCallbackCoordinator(
                session,
                this.ownerId,
                effectiveContext,
                pluginEventBus,
                callbackSender,
                uiTimeout,
                callbackTimeout,
                edtCallbackTimeout,
                this.rootContextHandleId,
                sessionClosed);
        this.streamAndFutureManager =
                new GatewayStreamAndFutureManager(session, this.ownerId, handles, sharedMemory, callbackSender);
        this.pathAndCustomEventCodec = new GatewayHostPathAndCustomEventCodec(this.ownerId);
        this.wireCodec = new GatewayWireCodec(
                session,
                this.ownerId,
                handles,
                dispatcher,
                sharedMemory,
                pathAndCustomEventCodec,
                streamAndFutureManager,
                callbackLifecycle,
                sessionRegistrations.tracker(),
                RESERVED_WIRE_TAGS);
        this.eventBusBridge = new GatewayEventBusBridge(session, sessionPermissionChecker, narrowed);
        this.transactionBatchExecutor =
                new GatewayTransactionBatchExecutor(session, this.ownerId, effectiveContext, handles, dispatcher);
        this.invocationDispatcher = new GatewayInvocationDispatcher(
                session,
                this.ownerId,
                handles,
                dispatcher,
                callbackSender,
                callbackTimeout,
                sessionClosed,
                invocationPermissions,
                sessionRegistrations,
                callbackLifecycle,
                syncCoordinator,
                wireCodec,
                eventBusBridge,
                RESERVED_WIRE_TAGS);
        handles.registerReleaseHook(this.ownerId, session::close);
    }

    void close() {
        sessionClosed.set(true);
        final IllegalStateException closeAbort =
                new IllegalStateException("Gateway session closed during synchronous callback for owner: " + ownerId);
        syncCoordinator.abortAllActiveTurns(closeAbort);
        sessionRegistrations.closeAllRegistrations();
        pathAndCustomEventCodec.closePathTokens();
    }

    PythonSdkGatewaySession.InvokeResponse handleInvokeWithMetadata(
            final int methodId, final Object wireReceiver, final List<?> wireArgs) throws Exception {
        final int hostMethodId = methodIdRemapper.translate(methodId);
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                invocationDispatcher.resolveWireReceiverWithScope(wireReceiver);
        return invocationDispatcher.invokeWithResolvedReceiver(
                hostMethodId,
                resolvedReceiver.target(),
                resolvedReceiver.capabilityScope(),
                toArgArray(wireArgs),
                null);
    }

    PythonSdkGatewaySession.InvokeResponse handleOverloadWithMetadata(
            final String ownerBinaryName, final String memberName, final Object wireReceiver, final List<?> wireArgs)
            throws Exception {
        Objects.requireNonNull(ownerBinaryName, "ownerBinaryName");
        Objects.requireNonNull(memberName, "memberName");
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                invocationDispatcher.resolveWireReceiverWithScope(wireReceiver);
        final Object[] args = toArgArray(wireArgs);
        final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds =
                GatewayInvocationDispatcher.mayContainWireCallback(args)
                        ? new GatewayCallbackLifecycle.LazyCallbackIds(args)
                        : null;
        try {
            return invocationDispatcher.handleOverloadInternal(
                    ownerBinaryName,
                    memberName,
                    resolvedReceiver.target(),
                    resolvedReceiver.capabilityScope(),
                    args,
                    overloadCallbackIds);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (overloadCallbackIds != null) {
                sessionRegistrations.notifyReleaseCallbacks(overloadCallbackIds.resolve());
            }
            throw failure;
        }
    }

    private static Object[] toArgArray(final List<?> wireArgs) {
        return (wireArgs == null || wireArgs.isEmpty()) ? EMPTY_ARGS : wireArgs.toArray();
    }
}
