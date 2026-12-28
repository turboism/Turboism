package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Package-private collaborator handling resolved method invocation, receiver decoding,
 * UI/scoped-event turn routing, and explicit close/unregister fallback for
 * {@link PythonSdkGatewaySession}.
 */
final class GatewayInvocationDispatcher {

    private static final ObjectHandleRegistry.ResolvedHandle NULL_RECEIVER =
            new ObjectHandleRegistry.ResolvedHandle(null, null);

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final Duration callbackTimeout;
    private final AtomicBoolean sessionClosed;
    private final GatewayInvocationPermissions invocationPermissions;
    private final GatewaySessionRegistrations sessionRegistrations;
    private final GatewayCallbackLifecycle callbackLifecycle;
    private final GatewaySyncCallbackCoordinator syncCoordinator;
    private final GatewayWireCodec wireCodec;
    private final GatewayEventBusBridge eventBusBridge;
    private final Set<String> reservedWireTags;

    GatewayInvocationDispatcher(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final PythonSdkGatewaySession.CallbackSender callbackSender,
            final Duration callbackTimeout,
            final AtomicBoolean sessionClosed,
            final GatewayInvocationPermissions invocationPermissions,
            final GatewaySessionRegistrations sessionRegistrations,
            final GatewayCallbackLifecycle callbackLifecycle,
            final GatewaySyncCallbackCoordinator syncCoordinator,
            final GatewayWireCodec wireCodec,
            final GatewayEventBusBridge eventBusBridge,
            final Set<String> reservedWireTags) {
        this.session = Objects.requireNonNull(session, "session");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
        this.callbackTimeout = Objects.requireNonNull(callbackTimeout, "callbackTimeout");
        this.sessionClosed = Objects.requireNonNull(sessionClosed, "sessionClosed");
        this.invocationPermissions = Objects.requireNonNull(invocationPermissions, "invocationPermissions");
        this.sessionRegistrations = Objects.requireNonNull(sessionRegistrations, "sessionRegistrations");
        this.callbackLifecycle = Objects.requireNonNull(callbackLifecycle, "callbackLifecycle");
        this.syncCoordinator = Objects.requireNonNull(syncCoordinator, "syncCoordinator");
        this.wireCodec = Objects.requireNonNull(wireCodec, "wireCodec");
        this.eventBusBridge = Objects.requireNonNull(eventBusBridge, "eventBusBridge");
        this.reservedWireTags = Objects.requireNonNull(reservedWireTags, "reservedWireTags");
    }

    ObjectHandleRegistry.ResolvedHandle resolveWireReceiverWithScope(final Object wireReceiver) throws Exception {
        if (wireReceiver == null) {
            return NULL_RECEIVER;
        }
        if (wireReceiver instanceof Number n) {
            return handles.resolveWithScope(ownerId, n.longValue());
        }
        if (wireReceiver instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                return handles.resolveWithScope(ownerId, hid.longValue());
            }
            if (map.get("$r") instanceof String || map.get("$e") instanceof String) {
                return new ObjectHandleRegistry.ResolvedHandle(wireCodec.decodeDynamicWire(map), null);
            }
        }
        throw new IllegalArgumentException("Malformed SDK receiver: " + wireReceiver);
    }

    int resolveTargetMethodId(
            final String declaredOwner, final String memberName, final Object receiver, final Object[] args) {
        final int direct = dispatcher.resolveMethodId(declaredOwner, memberName, args, session);
        if (direct >= 0 || receiver == null) {
            return direct;
        }
        for (Class<?> iface : GatewayPermissionPolicy.collectPublicSdkTypes(receiver.getClass())) {
            final int match = dispatcher.resolveMethodId(iface.getName(), memberName, args, session);
            if (match >= 0) {
                return match;
            }
        }
        return -1;
    }

    PythonSdkGatewaySession.InvokeResponse handleOverloadInternal(
            final String ownerBinaryName,
            final String memberName,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds)
            throws Exception {
        if (receiver instanceof EventBus bus
                && "subscribe".equals(memberName)
                && (args.length == 2 || args.length == 3 || args.length == 4)) {
            return eventBusBridge.handleSubscribe(bus, receiverScope, args, overloadCallbackIds);
        }
        if (receiver instanceof EventBus bus
                && "subscribeDescriptor".equals(memberName)
                && args.length == 1
                && args[0] instanceof Map<?, ?> descMap) {
            final boolean isCustom = descMap.get("providerId") != null || descMap.get("eventId") != null;
            return eventBusBridge.handleSubscribeDescriptor(
                    bus,
                    receiverScope,
                    isCustom,
                    descMap.get("providerId"),
                    descMap.get("eventId"),
                    isCustom ? null : Objects.requireNonNull(descMap.get("eventType"), "eventType"),
                    Objects.requireNonNull(descMap.get("listener"), "listener"),
                    descMap.get("priority"),
                    descMap.get("threadAffinity"),
                    descMap.get("signature"),
                    descMap.get("failureBoundary"),
                    Boolean.TRUE.equals(descMap.get("noFailureInterception")),
                    overloadCallbackIds);
        }
        if (receiver instanceof EventBus bus && "publishCustom".equals(memberName) && args.length == 2) {
            final HandleCapabilityScope callScope = invocationPermissions.checkReceiverPermissions(
                    receiver, receiverScope, memberName, args.length, false);
            final EventBus effectiveBus = eventBusBridge.effectiveEventBus(bus);
            return invocationPermissions.withCapabilityScope(callScope, () -> {
                final String eventId = wireCodec.fromWire(args[0], String.class);
                final Map<String, ?> payload =
                        GatewayHostPathAndCustomEventCodec.decodeCustomEventPayload(args[1], reservedWireTags);
                effectiveBus.publishCustom(eventId, payload);
                return new PythonSdkGatewaySession.InvokeResponse(null, List.of());
            });
        }
        if (receiver instanceof EventBus bus
                && "subscribeCustom".equals(memberName)
                && (args.length == 3 || args.length == 4 || args.length == 5)) {
            return eventBusBridge.handleSubscribeCustom(bus, receiverScope, args, overloadCallbackIds);
        }
        final int methodId = resolveTargetMethodId(ownerBinaryName, memberName, receiver, args);
        if (methodId >= 0) {
            return invokeWithResolvedReceiver(methodId, receiver, receiverScope, args, overloadCallbackIds);
        }
        return handleFallbackCloseOrUnregister(ownerBinaryName, memberName, receiver, receiverScope, args);
    }

    PythonSdkGatewaySession.InvokeResponse invokeWithResolvedReceiver(
            final int methodId,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final GatewayCallbackLifecycle.LazyCallbackIds sharedCallbackIds)
            throws Exception {
        final String member = dispatcher.memberName(methodId);
        final String ownerBinaryName = dispatcher.ownerBinaryName(methodId);
        final GatewayCallbackLifecycle.LazyCallbackIds lazyCallbackIds = sharedCallbackIds != null
                ? sharedCallbackIds
                : (args.length == 0 ? null : new GatewayCallbackLifecycle.LazyCallbackIds(args));
        final boolean callScopedOneShot = lazyCallbackIds != null
                && GatewayCallbackLifecycle.isCallScopedSynchronousMethod(ownerBinaryName, receiver, member);
        final GatewayCallbackLifecycle.CallCallbackContext callbackContext = lazyCallbackIds == null
                ? null
                : new GatewayCallbackLifecycle.CallCallbackContext(lazyCallbackIds, callScopedOneShot);
        try {
            return callbackLifecycle.withCallCallbackContext(callbackContext, () -> {
                final HandleCapabilityScope callScope = receiver == null
                        ? invocationPermissions.checkStaticCallPermissions(
                                ownerBinaryName, member, args, dispatcher.isStaticCall(methodId))
                        : invocationPermissions.checkReceiverPermissions(
                                receiver, receiverScope, member, args.length, dispatcher.isReadOnly(methodId));
                invocationPermissions.enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, args);
                final Object effectiveReceiver =
                        receiver instanceof EventBus bus ? eventBusBridge.effectiveEventBus(bus) : receiver;
                if (effectiveReceiver instanceof EventBus bus) {
                    if ("subscribe".equals(member) && args.length >= 2) {
                        eventBusBridge.enforceEventBusSubscribeType(args[0]);
                    }
                    if ("publishCustom".equals(member) && args.length == 2) {
                        return invocationPermissions.withCapabilityScope(callScope, () -> {
                            final String eventId = wireCodec.fromWire(args[0], String.class);
                            final Map<String, ?> payload = GatewayHostPathAndCustomEventCodec.decodeCustomEventPayload(
                                    args[1], reservedWireTags);
                            bus.publishCustom(eventId, payload);
                            return new PythonSdkGatewaySession.InvokeResponse(null, List.of());
                        });
                    }
                }
                final GatewaySyncCallbackCoordinator.SyncCallbackTurn scopedTurn =
                        syncCoordinator.findScopedEventTurn(receiver);
                if (scopedTurn != null) {
                    final Object raw = scopedTurn.executeOnOwnerThread(
                            () -> invocationPermissions.withCapabilityScope(
                                    callScope, () -> dispatcher.invoke(methodId, effectiveReceiver, args, session)),
                            callbackTimeout);
                    sessionRegistrations.untrackIfExplicitClose(receiver, member);
                    return invocationPermissions.withCapabilityScope(
                            callScope, () -> finalizeInvokeResponse(raw, callbackContext));
                }
                if (dispatcher.forbidsUiThread(methodId)) {
                    syncCoordinator.rejectIfUiThreadActiveForOffEdtMethod(member);
                    return invocationPermissions.withCapabilityScope(callScope, () -> {
                        final Object raw = dispatcher.invoke(methodId, effectiveReceiver, args, session);
                        sessionRegistrations.untrackIfExplicitClose(receiver, member);
                        return finalizeInvokeResponse(raw, callbackContext);
                    });
                }
                if (dispatcher.requiresUiThread(methodId) && !syncCoordinator.isActiveUiTurn()) {
                    final Callable<Object> call = () -> invocationPermissions.withCapabilityScope(
                            callScope, () -> dispatcher.invoke(methodId, effectiveReceiver, args, session));
                    final Object raw;
                    if (syncCoordinator.hasActiveEdtCallbacks()) {
                        if (!dispatcher.isReadOnly(methodId)) {
                            syncCoordinator.rejectIfEdtCallbackActive(member);
                        }
                        final GatewaySyncCallbackCoordinator.SyncCallbackTurn edtTurn =
                                syncCoordinator.findActiveEdtTurn();
                        if (edtTurn == null) {
                            syncCoordinator.rejectIfEdtCallbackActive(member);
                            raw = syncCoordinator.runOnUiThread(receiver, call);
                        } else {
                            raw = edtTurn.executeOnOwnerThread(
                                    () -> syncCoordinator.withActiveUiTurn(call), edtTurn.remainingNanos());
                        }
                    } else {
                        raw = syncCoordinator.runOnUiThread(receiver, call);
                    }
                    sessionRegistrations.untrackIfExplicitClose(receiver, member);
                    return invocationPermissions.withCapabilityScope(
                            callScope, () -> finalizeInvokeResponse(raw, callbackContext));
                }
                return invocationPermissions.withCapabilityScope(callScope, () -> {
                    final Object raw = dispatcher.invoke(methodId, effectiveReceiver, args, session);
                    sessionRegistrations.untrackIfExplicitClose(receiver, member);
                    return finalizeInvokeResponse(raw, callbackContext);
                });
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (callbackContext != null) {
                callbackContext.disarmPendingCleanables();
            }
            if (sharedCallbackIds == null && lazyCallbackIds != null) {
                sessionRegistrations.notifyReleaseCallbacks(lazyCallbackIds.resolve());
            }
            throw failure;
        }
    }

    PythonSdkGatewaySession.InvokeResponse handleFallbackCloseOrUnregister(
            final String ownerBinaryName,
            final String memberName,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args)
            throws Exception {
        invocationPermissions.checkReceiverPermissions(receiver, receiverScope, memberName, args.length, false);
        if (GatewaySessionRegistrations.CLOSE_MEMBER_NAME.equals(memberName)
                && args.length == 0
                && receiver instanceof AutoCloseable closeable) {
            final Callable<Object> closeCall = () -> {
                closeable.close();
                return null;
            };
            final Object closed;
            if (GatewaySessionRegistrations.requiresUiThreadForClose(receiver) && !syncCoordinator.isActiveUiTurn()) {
                syncCoordinator.rejectIfEdtCallbackActive(memberName);
                closed = syncCoordinator.runOnUiThread(receiver, closeCall);
            } else {
                closed = closeCall.call();
            }
            sessionRegistrations.untrackAndReleaseCallbacks(closeable);
            return new PythonSdkGatewaySession.InvokeResponse(closed, List.of());
        }
        if (GatewaySessionRegistrations.UNREGISTER_MEMBER_NAME.equals(memberName)
                && args.length == 0
                && receiver instanceof FileChooserHistoryService.Registration registration) {
            final Callable<Object> unregisterCall = () -> {
                registration.unregister();
                return null;
            };
            final Object result;
            if (GatewaySessionRegistrations.requiresUiThreadForClose(receiver) && !syncCoordinator.isActiveUiTurn()) {
                syncCoordinator.rejectIfEdtCallbackActive(memberName);
                result = syncCoordinator.runOnUiThread(receiver, unregisterCall);
            } else {
                result = unregisterCall.call();
            }
            sessionRegistrations.untrackAndReleaseCallbacks(registration);
            return new PythonSdkGatewaySession.InvokeResponse(result, List.of());
        }
        if (GatewaySessionRegistrations.DISMISS_MEMBER_NAME.equals(memberName)
                && args.length == 0
                && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle)) {
            final AutoCloseable dismissable = (AutoCloseable) receiver;
            final Callable<Object> dismissCall = () -> {
                if (receiver instanceof ProgressDialogHandle progressDialog) {
                    progressDialog.dismiss();
                } else {
                    ((CanvasHintHandle) receiver).dismiss();
                }
                return null;
            };
            final Object result;
            if (GatewaySessionRegistrations.requiresUiThreadForClose(receiver) && !syncCoordinator.isActiveUiTurn()) {
                syncCoordinator.rejectIfEdtCallbackActive(memberName);
                result = syncCoordinator.runOnUiThread(receiver, dismissCall);
            } else {
                result = dismissCall.call();
            }
            sessionRegistrations.untrackAndReleaseCallbacks(dismissable);
            return new PythonSdkGatewaySession.InvokeResponse(result, List.of());
        }
        throw new IllegalArgumentException(
                "No matching SDK overload for " + ownerBinaryName + "#" + memberName + "/" + args.length);
    }

    private PythonSdkGatewaySession.InvokeResponse finalizeInvokeResponse(
            final Object raw, final GatewayCallbackLifecycle.CallCallbackContext callbackContext) throws Exception {
        if (callbackContext != null) {
            callbackContext.flushOutputStreams();
        }
        final Object wireValue = wireCodec.toWire(raw);
        final List<Integer> releasedCallbacks;
        if (callbackContext != null && callbackContext.callScopedOneShot && !callbackContext.trackedByRegistration) {
            if (!(raw instanceof CompletionStage<?>)) {
                callbackContext.disarmPendingCleanables();
                releasedCallbacks = callbackContext.resolveCallbackIds();
            } else {
                callbackContext.armDeferredCleanables(sessionClosed, callbackSender);
                releasedCallbacks = List.of();
            }
        } else {
            releasedCallbacks = List.of();
        }
        return new PythonSdkGatewaySession.InvokeResponse(wireValue, releasedCallbacks);
    }
}
