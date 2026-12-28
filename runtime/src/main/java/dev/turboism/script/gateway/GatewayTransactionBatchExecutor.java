package dev.turboism.script.gateway;

import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Package-private collaborator executing deferred-commit {@code TXB} authoring transaction
 * batches for {@link PythonSdkGatewaySession}.
 */
final class GatewayTransactionBatchExecutor {

    private static final String CLOSE_MEMBER_NAME = "close";
    private static final String UNREGISTER_MEMBER_NAME = "unregister";
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final ObjectHandleRegistry.ResolvedHandle NULL_RECEIVER =
            new ObjectHandleRegistry.ResolvedHandle(null, null);

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final PluginContext effectiveContext;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;

    GatewayTransactionBatchExecutor(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final PluginContext effectiveContext,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher) {
        this.session = Objects.requireNonNull(session, "session");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.effectiveContext = Objects.requireNonNull(effectiveContext, "effectiveContext");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
    }

    Object handleTransactionBatch(final String label, final List<?> operations) throws Exception {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(operations, "operations");
        if (operations.size() > PythonSdkGatewaySession.MAX_TRANSACTION_BATCH_OPS) {
            throw new IllegalArgumentException(
                    "Transaction batch exceeds " + PythonSdkGatewaySession.MAX_TRANSACTION_BATCH_OPS + " operations");
        }
        session.invocationPermissions().requirePermission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        session.syncCoordinator().rejectIfEdtCallbackActive("authoringTransaction");
        return session.syncCoordinator().runOnUiThread(null, () -> {
            final AuthoringTransactionService txService = resolveAuthoringTransactionService();
            final AuthoringTransactionResult<List<Object>> txResult =
                    txService.execute(AuthoringTransactionOptions.of(label), () -> executeRecordedBatch(operations));
            return session.toWire(txResult);
        });
    }

    private AuthoringTransactionService resolveAuthoringTransactionService() {
        AuthoringTransactionService txService = effectiveContext
                .services()
                .find(AuthoringTransactionService.class)
                .orElse(null);
        if (txService == null || PythonSdkGatewaySession.isUnavailableSentinel(txService)) {
            try {
                txService = effectiveContext.cubism().authoringTransactions();
            } catch (RuntimeException unavailable) {
                txService = null;
            }
        }
        if (txService == null || PythonSdkGatewaySession.isUnavailableSentinel(txService)) {
            throw new IllegalStateException(
                    "AuthoringTransactionService is unavailable; cannot execute authoring transaction");
        }
        return txService;
    }

    private List<Object> executeRecordedBatch(final List<?> operations) throws Exception {
        final List<Object> results = new ArrayList<>(operations.size());
        final List<HandleCapabilityScope> resultScopes = new ArrayList<>(operations.size());
        for (Object rawOp : operations) {
            if (!(rawOp instanceof Map<?, ?> op)) {
                throw new IllegalArgumentException("Malformed transaction batch operation");
            }
            final String kind = String.valueOf(op.get("kind"));
            final Object rawHandle = op.get("h");
            final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                    resolveBatchReceiverWithScope(rawHandle, results, resultScopes);
            final Object receiver = resolvedReceiver.target();
            final HandleCapabilityScope receiverScope = resolvedReceiver.capabilityScope();
            final List<?> args = op.get("a") instanceof List<?> l ? l : List.of();
            final Object[] arr = resolveBatchArgs(args, results, resultScopes);
            if ("id".equals(kind)) {
                final int rawMethodId = ((Number) Objects.requireNonNull(op.get("m"), "methodId")).intValue();
                final int methodId = session.translateMethodId(rawMethodId);
                final String member = dispatcher.memberName(methodId);
                final HandleCapabilityScope callScope = receiver == null
                        ? session.invocationPermissions()
                                .checkStaticCallPermissions(
                                        dispatcher.ownerBinaryName(methodId),
                                        member,
                                        arr,
                                        dispatcher.isStaticCall(methodId))
                        : session.invocationPermissions()
                                .checkReceiverPermissions(
                                        receiver, receiverScope, member, arr.length, dispatcher.isReadOnly(methodId));
                session.invocationPermissions()
                        .enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                final Object effectiveReceiver = receiver instanceof EventBus bus
                        ? session.eventBusBridge().effectiveEventBus(bus)
                        : receiver;
                if (effectiveReceiver instanceof EventBus && "subscribe".equals(member) && arr.length >= 2) {
                    session.eventBusBridge().enforceEventBusSubscribeType(arr[0]);
                }
                results.add(session.withCapabilityScope(
                        callScope, () -> dispatcher.invoke(methodId, effectiveReceiver, arr, session)));
                session.sessionRegistrations().untrackIfExplicitClose(receiver, member);
                resultScopes.add(callScope);
            } else if ("ov".equals(kind)) {
                final String owner = String.valueOf(op.get("o"));
                final String member = String.valueOf(op.get("n"));
                final int methodId = session.resolveTargetMethodId(owner, member, receiver, arr);
                final boolean readOnly = methodId >= 0 && dispatcher.isReadOnly(methodId);
                final HandleCapabilityScope callScope = receiver == null
                        ? session.invocationPermissions()
                                .checkStaticCallPermissions(
                                        owner, member, arr, methodId < 0 || dispatcher.isStaticCall(methodId))
                        : session.invocationPermissions()
                                .checkReceiverPermissions(receiver, receiverScope, member, arr.length, readOnly);
                session.invocationPermissions()
                        .enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                if (methodId < 0) {
                    if (CLOSE_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof AutoCloseable closeable) {
                        results.add(session.withCapabilityScope(callScope, () -> {
                            closeable.close();
                            return null;
                        }));
                        session.sessionRegistrations().untrackAndReleaseCallbacks(closeable);
                        resultScopes.add(callScope);
                        continue;
                    }
                    if (UNREGISTER_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof FileChooserHistoryService.Registration registration) {
                        results.add(session.withCapabilityScope(callScope, () -> {
                            registration.unregister();
                            return null;
                        }));
                        session.sessionRegistrations().untrackAndReleaseCallbacks(registration);
                        resultScopes.add(callScope);
                        continue;
                    }
                    if (GatewaySessionRegistrations.DISMISS_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle)) {
                        final AutoCloseable dismissable = (AutoCloseable) receiver;
                        results.add(session.withCapabilityScope(callScope, () -> {
                            if (receiver instanceof ProgressDialogHandle progressDialog) {
                                progressDialog.dismiss();
                            } else {
                                ((CanvasHintHandle) receiver).dismiss();
                            }
                            return null;
                        }));
                        session.sessionRegistrations().untrackAndReleaseCallbacks(dismissable);
                        resultScopes.add(callScope);
                        continue;
                    }
                    throw new IllegalArgumentException("Unknown batch overload: " + owner + "#" + member);
                }
                final Object effectiveReceiver = receiver instanceof EventBus bus
                        ? session.eventBusBridge().effectiveEventBus(bus)
                        : receiver;
                if (effectiveReceiver instanceof EventBus && "subscribe".equals(member) && arr.length >= 2) {
                    session.eventBusBridge().enforceEventBusSubscribeType(arr[0]);
                }
                results.add(session.withCapabilityScope(
                        callScope, () -> dispatcher.invoke(methodId, effectiveReceiver, arr, session)));
                session.sessionRegistrations().untrackIfExplicitClose(receiver, member);
                resultScopes.add(callScope);
            } else {
                throw new IllegalArgumentException("Unknown transaction batch kind: " + kind);
            }
        }
        return results;
    }

    private ObjectHandleRegistry.ResolvedHandle resolveBatchReceiverWithScope(
            final Object rawHandle, final List<Object> results, final List<HandleCapabilityScope> resultScopes)
            throws Exception {
        if (rawHandle == null) {
            return NULL_RECEIVER;
        }
        if (rawHandle instanceof Number n) {
            return handles.resolveWithScope(ownerId, n.longValue());
        }
        if (rawHandle instanceof Map<?, ?> m) {
            if (m.get("$tx_ref") instanceof Number refNum) {
                final int refIdx = refNum.intValue();
                if (refIdx < 0 || refIdx >= results.size()) {
                    throw new IllegalArgumentException(
                            "Invalid $tx_ref index " + refIdx + " (completed ops: " + results.size() + ")");
                }
                Object resolved = results.get(refIdx);
                if (resolved instanceof Optional<?> opt) {
                    resolved = opt.orElse(null);
                }
                final HandleCapabilityScope scope = refIdx < resultScopes.size() ? resultScopes.get(refIdx) : null;
                return new ObjectHandleRegistry.ResolvedHandle(resolved, scope);
            }
            if (m.get("$h") instanceof Number hid) {
                return handles.resolveWithScope(ownerId, hid.longValue());
            }
            if (m.get("$r") instanceof String || m.get("$e") instanceof String) {
                final Object resolvedWire = resolveBatchValue(m, results, resultScopes);
                return new ObjectHandleRegistry.ResolvedHandle(
                        session.wireCodec().decodeDynamicWire(resolvedWire), null);
            }
        }
        throw new IllegalArgumentException("Malformed transaction batch receiver handle: " + rawHandle);
    }

    private Object[] resolveBatchArgs(
            final List<?> args, final List<Object> results, final List<HandleCapabilityScope> resultScopes)
            throws Exception {
        if (args.isEmpty()) {
            return EMPTY_ARGS;
        }
        final Object[] resolved = new Object[args.size()];
        for (int i = 0; i < args.size(); i++) {
            resolved[i] = resolveBatchValue(args.get(i), results, resultScopes);
        }
        return resolved;
    }

    private Object resolveBatchValue(
            final Object value, final List<Object> results, final List<HandleCapabilityScope> resultScopes)
            throws Exception {
        if (value instanceof Map<?, ?> m) {
            if (m.get("$tx_ref") instanceof Number refNum) {
                final int refIdx = refNum.intValue();
                if (refIdx < 0 || refIdx >= results.size()) {
                    throw new IllegalArgumentException(
                            "Invalid $tx_ref index " + refIdx + " (completed ops: " + results.size() + ")");
                }
                return session.withCapabilityScope(resultScopes.get(refIdx), () -> session.toWire(results.get(refIdx)));
            }
            final Map<Object, Object> out = new LinkedHashMap<>(m.size() * 2);
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                out.put(
                        resolveBatchValue(entry.getKey(), results, resultScopes),
                        resolveBatchValue(entry.getValue(), results, resultScopes));
            }
            return out;
        }
        if (value instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(resolveBatchValue(item, results, resultScopes));
            }
            return out;
        }
        return value;
    }
}
