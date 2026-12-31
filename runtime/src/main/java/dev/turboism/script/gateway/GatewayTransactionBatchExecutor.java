package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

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
        return handleTransactionBatchWithMetadata(label, operations).wireValue();
    }

    PythonSdkGatewaySession.InvokeResponse handleTransactionBatchWithMetadata(
            final String label, final List<?> operations) throws Exception {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(operations, "operations");
        final RecordedBatchExecution batch = new RecordedBatchExecution(operations.size());
        try {
            if (operations.size() > PythonSdkGatewaySession.MAX_TRANSACTION_BATCH_OPS) {
                throw new IllegalArgumentException("Transaction batch exceeds "
                        + PythonSdkGatewaySession.MAX_TRANSACTION_BATCH_OPS + " operations");
            }
            session.components().invocationPermissions.requirePermission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            precheckForbidsUiThreadIdOperations(operations);
            return (PythonSdkGatewaySession.InvokeResponse) session.components()
                    .syncCoordinator
                    .runOnEdtOrActiveTurn(null, "authoringTransaction", false, () -> {
                        final AuthoringTransactionService txService = resolveAuthoringTransactionService();
                        final AuthoringTransactionResult<List<Object>> txResult = txService.execute(
                                AuthoringTransactionOptions.of(label), () -> executeRecordedBatch(operations, batch));
                        return finalizeTransactionBatchResult(txResult, batch, operations);
                    });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cleanupFailedTransactionBatch(batch, operations, true);
            throw failure;
        }
    }

    private void precheckForbidsUiThreadIdOperations(final List<?> operations) {
        final GatewaySyncCallbackCoordinator syncCoordinator = session.components().syncCoordinator;
        for (Object rawOp : operations) {
            if (!(rawOp instanceof Map<?, ?> op)) {
                continue;
            }
            if (!"id".equals(op.get("kind"))) {
                continue;
            }
            final Object rawMethodObj = op.get("m");
            if (!(rawMethodObj instanceof Number rawMethodNum)) {
                continue;
            }
            final int methodId = session.translateMethodId(rawMethodNum.intValue());
            syncCoordinator.rejectOffEdtMethodInUiBoundContext(dispatcher, methodId);
        }
    }

    private PythonSdkGatewaySession.InvokeResponse finalizeTransactionBatchResult(
            final AuthoringTransactionResult<List<Object>> txResult,
            final RecordedBatchExecution batch,
            final List<?> operations)
            throws Exception {
        final boolean successful = txResult.outcome() == AuthoringTransactionOutcome.COMMITTED
                || txResult.outcome() == AuthoringTransactionOutcome.NO_CHANGE;
        if (!successful) {
            final List<Integer> releasedCallbacks = cleanupFailedTransactionBatch(batch, operations, false);
            try {
                return new PythonSdkGatewaySession.InvokeResponse(session.toWire(txResult), releasedCallbacks);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                session.components().sessionRegistrations.notifyReleaseCallbacks(releasedCallbacks);
                throw failure;
            }
        }
        if (txResult.value().isEmpty()) {
            return new PythonSdkGatewaySession.InvokeResponse(session.toWire(txResult), List.of());
        }
        final List<Object> rawValues = txResult.value().get();
        final LinkedHashSet<Integer> releasedCallbacks = new LinkedHashSet<>();
        final BatchResultList batchResultList =
                new BatchResultList(rawValues, batch.resultScopes, batch.resultCallbackContexts, releasedCallbacks);
        final AuthoringTransactionResult<Object> contextualResult = new AuthoringTransactionResult<>(
                txResult.outcome(), Optional.of(batchResultList), txResult.receipt(), txResult.diagnosticId());
        final Object encodedRecord = dispatcher.tryEncodeRecord(contextualResult, session);
        if (encodedRecord != null) {
            return new PythonSdkGatewaySession.InvokeResponse(encodedRecord, List.copyOf(releasedCallbacks));
        }
        encodeBatchResultList(batchResultList);
        return new PythonSdkGatewaySession.InvokeResponse(session.toWire(txResult), List.copyOf(releasedCallbacks));
    }

    List<Object> encodeBatchResultList(final BatchResultList batchResultList) throws Exception {
        final List<Object> rawValues = batchResultList.results();
        final List<Object> out = new ArrayList<>(rawValues.size());
        for (int i = 0; i < rawValues.size(); i++) {
            final Object item = rawValues.get(i);
            final HandleCapabilityScope itemScope = i < batchResultList.scopes().size()
                    ? batchResultList.scopes().get(i)
                    : null;
            final GatewayCallbackLifecycle.CallCallbackContext itemCallbackContext =
                    i < batchResultList.callbackContexts().size()
                            ? batchResultList.callbackContexts().get(i)
                            : null;
            final PythonSdkGatewaySession.InvokeResponse itemResponse = session.components()
                    .callbackLifecycle
                    .withExecutionContext(
                            new GatewayCallbackLifecycle.CallExecutionContext(itemScope, itemCallbackContext),
                            () -> session.components()
                                    .invocationDispatcher
                                    .finalizeInvokeResponse(item, itemCallbackContext));
            out.add(itemResponse.wireValue());
            batchResultList.releasedCallbackIds().addAll(itemResponse.releasedCallbackIds());
        }
        return out;
    }

    private List<Integer> cleanupFailedTransactionBatch(
            final RecordedBatchExecution batch, final List<?> operations, final boolean sendReleaseNotification) {
        if (!batch.cleanedUp.compareAndSet(false, true)) {
            return List.of();
        }
        final List<Integer> batchCallbackIds = extractBatchCallbackIds(operations);
        for (GatewayCallbackLifecycle.CallCallbackContext context : batch.allCallbackContexts) {
            context.disarmPendingCleanables();
        }
        cleanupBatchIntermediateHandles(batch.results);
        if (sendReleaseNotification) {
            session.components().sessionRegistrations.notifyReleaseCallbacks(batchCallbackIds);
        }
        return batchCallbackIds;
    }

    private void cleanupBatchIntermediateHandles(final List<Object> results) {
        for (int i = results.size() - 1; i >= 0; i--) {
            cleanupBatchIntermediateValue(results.get(i));
        }
    }

    private void cleanupBatchIntermediateValue(final Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof Optional<?> opt) {
            opt.ifPresent(this::cleanupBatchIntermediateValue);
            return;
        }
        if (GatewaySessionRegistrations.isSessionOwnedCloseable(value)) {
            final AutoCloseable closeable = (AutoCloseable) value;
            session.components().sessionRegistrations.tracker().untrackEntry(closeable);
            session.components().sessionRegistrations.closeTrackedHandleDeterministically(closeable);
        }
    }

    private static List<Integer> extractBatchCallbackIds(final List<?> operations) {
        if (operations == null || operations.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Integer> found = null;
        for (Object rawOp : operations) {
            if (rawOp instanceof Map<?, ?> op) {
                found = GatewayCallbackLifecycle.collectWireCallbackIds(op.get("a"), found);
            }
        }
        return found == null ? List.of() : List.copyOf(found);
    }

    private static final class RecordedBatchExecution {
        private final List<Object> results;
        private final List<HandleCapabilityScope> resultScopes;
        private final List<GatewayCallbackLifecycle.CallCallbackContext> resultCallbackContexts;
        private final List<GatewayCallbackLifecycle.CallCallbackContext> allCallbackContexts;
        private final AtomicBoolean cleanedUp = new AtomicBoolean(false);

        private RecordedBatchExecution(final int capacity) {
            this.results = new ArrayList<>(capacity);
            this.resultScopes = new ArrayList<>(capacity);
            this.resultCallbackContexts = new ArrayList<>(capacity);
            this.allCallbackContexts = new ArrayList<>(capacity);
        }
    }

    record BatchResultList(
            List<Object> results,
            List<HandleCapabilityScope> scopes,
            List<GatewayCallbackLifecycle.CallCallbackContext> callbackContexts,
            LinkedHashSet<Integer> releasedCallbackIds) {}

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

    private List<Object> executeRecordedBatch(final List<?> operations, final RecordedBatchExecution batch)
            throws Exception {
        for (Object rawOp : operations) {
            if (!(rawOp instanceof Map<?, ?> op)) {
                throw new IllegalArgumentException("Malformed transaction batch operation");
            }
            final String kind = String.valueOf(op.get("kind"));
            final Object rawHandle = op.get("h");
            final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                    resolveBatchReceiverWithScope(rawHandle, batch);
            final Object receiver = resolvedReceiver.target();
            final HandleCapabilityScope receiverScope = resolvedReceiver.capabilityScope();
            final List<?> args = op.get("a") instanceof List<?> l ? l : List.of();
            final Object[] arr = resolveBatchArgs(args, batch);
            if ("id".equals(kind)) {
                final int rawMethodId = ((Number) Objects.requireNonNull(op.get("m"), "methodId")).intValue();
                final int methodId = session.translateMethodId(rawMethodId);
                final String ownerBinaryName = dispatcher.ownerBinaryName(methodId);
                final String member = dispatcher.memberName(methodId);
                final GatewayCallbackLifecycle.LazyCallbackIds opCallbackIds =
                        arr.length == 0 ? null : new GatewayCallbackLifecycle.LazyCallbackIds(arr);
                final boolean opOneShot = opCallbackIds != null
                        && GatewayCallbackLifecycle.isCallScopedSynchronousMethod(ownerBinaryName, receiver, member);
                final boolean opActiveEdtScope = opCallbackIds != null
                        && GatewayCallbackLifecycle.isActiveEdtMutationScopeMethod(ownerBinaryName, receiver, member);
                final GatewayCallbackLifecycle.CallCallbackContext opCallbackContext = opCallbackIds == null
                        ? null
                        : new GatewayCallbackLifecycle.CallCallbackContext(
                                opCallbackIds,
                                opOneShot,
                                opActiveEdtScope,
                                ownerBinaryName,
                                receiver == null ? null : receiver.getClass(),
                                member);
                if (opCallbackContext != null) {
                    batch.allCallbackContexts.add(opCallbackContext);
                }
                final HandleCapabilityScope callScope = receiver == null
                        ? session.components()
                                .invocationPermissions
                                .checkStaticCallPermissions(
                                        ownerBinaryName, member, arr, dispatcher.isStaticCall(methodId))
                        : session.components()
                                .invocationPermissions
                                .checkReceiverPermissions(
                                        receiver, receiverScope, member, arr.length, dispatcher.isReadOnly(methodId));
                session.components()
                        .invocationPermissions
                        .enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                session.components().syncCoordinator.checkOffEdtMethodPolicy(dispatcher, methodId);
                final Object effectiveReceiver = receiver instanceof EventBus bus
                        ? session.components().eventBusBridge.effectiveEventBus(bus)
                        : receiver;
                if (effectiveReceiver instanceof EventBus bus) {
                    if ("subscribe".equals(member) && arr.length >= 2) {
                        session.components().eventBusBridge.enforceEventBusSubscribeType(arr[0]);
                    }
                    if ("publishCustom".equals(member) && arr.length == 2) {
                        session.components().invocationDispatcher.invokePublishCustomEvent(bus, callScope, arr);
                        batch.results.add(null);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(opCallbackContext);
                        continue;
                    }
                }
                final GatewayCallbackLifecycle.CallExecutionContext opExecutionContext =
                        new GatewayCallbackLifecycle.CallExecutionContext(callScope, opCallbackContext);
                batch.results.add(session.components()
                        .callbackLifecycle
                        .withExecutionContext(
                                opExecutionContext,
                                () -> dispatcher.invoke(methodId, effectiveReceiver, arr, session)));
                session.components().sessionRegistrations.untrackIfExplicitClose(receiver, member);
                batch.resultScopes.add(callScope);
                batch.resultCallbackContexts.add(opCallbackContext);
            } else if ("ov".equals(kind)) {
                final String owner = String.valueOf(op.get("o"));
                final String member = String.valueOf(op.get("n"));
                final GatewayCallbackLifecycle.LazyCallbackIds opCallbackIds =
                        arr.length == 0 ? null : new GatewayCallbackLifecycle.LazyCallbackIds(arr);
                if (receiver instanceof EventBus bus && "publishCustom".equals(member) && arr.length == 2) {
                    final HandleCapabilityScope callScope = session.components()
                            .invocationPermissions
                            .checkReceiverPermissions(receiver, receiverScope, member, arr.length, false);
                    session.components()
                            .invocationDispatcher
                            .invokePublishCustomEvent(
                                    session.components().eventBusBridge.effectiveEventBus(bus), callScope, arr);
                    batch.results.add(null);
                    batch.resultScopes.add(callScope);
                    batch.resultCallbackContexts.add(null);
                    continue;
                }
                final int methodId =
                        session.components().invocationDispatcher.resolveTargetMethodId(owner, member, receiver, arr);
                final boolean readOnly = methodId >= 0 && dispatcher.isReadOnly(methodId);
                final HandleCapabilityScope callScope = receiver == null
                        ? session.components()
                                .invocationPermissions
                                .checkStaticCallPermissions(
                                        owner, member, arr, methodId < 0 || dispatcher.isStaticCall(methodId))
                        : session.components()
                                .invocationPermissions
                                .checkReceiverPermissions(receiver, receiverScope, member, arr.length, readOnly);
                session.components()
                        .invocationPermissions
                        .enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                if (methodId < 0) {
                    if (CLOSE_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof AutoCloseable closeable) {
                        batch.results.add(session.withCapabilityScope(callScope, () -> {
                            closeable.close();
                            return null;
                        }));
                        session.components().sessionRegistrations.untrackAndReleaseCallbacks(closeable);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    if (UNREGISTER_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof FileChooserHistoryService.Registration registration) {
                        batch.results.add(session.withCapabilityScope(callScope, () -> {
                            registration.unregister();
                            return null;
                        }));
                        session.components().sessionRegistrations.untrackAndReleaseCallbacks(registration);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    if (GatewaySessionRegistrations.DISMISS_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle)) {
                        final AutoCloseable dismissable = (AutoCloseable) receiver;
                        batch.results.add(session.withCapabilityScope(callScope, () -> {
                            if (receiver instanceof ProgressDialogHandle progressDialog) {
                                progressDialog.dismiss();
                            } else {
                                ((CanvasHintHandle) receiver).dismiss();
                            }
                            return null;
                        }));
                        session.components().sessionRegistrations.untrackAndReleaseCallbacks(dismissable);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    throw new IllegalArgumentException("Unknown batch overload: " + owner + "#" + member);
                }
                session.components().syncCoordinator.checkOffEdtMethodPolicy(dispatcher, methodId);
                final String resolvedOwner = dispatcher.ownerBinaryName(methodId);
                final String effectiveOwner = resolvedOwner != null && !resolvedOwner.isEmpty() ? resolvedOwner : owner;
                final boolean opOneShot = opCallbackIds != null
                        && GatewayCallbackLifecycle.isCallScopedSynchronousMethod(effectiveOwner, receiver, member);
                final boolean opActiveEdtScope = opCallbackIds != null
                        && GatewayCallbackLifecycle.isActiveEdtMutationScopeMethod(effectiveOwner, receiver, member);
                final GatewayCallbackLifecycle.CallCallbackContext opCallbackContext = opCallbackIds == null
                        ? null
                        : new GatewayCallbackLifecycle.CallCallbackContext(
                                opCallbackIds,
                                opOneShot,
                                opActiveEdtScope,
                                effectiveOwner,
                                receiver == null ? null : receiver.getClass(),
                                member);
                if (opCallbackContext != null) {
                    batch.allCallbackContexts.add(opCallbackContext);
                }
                final Object effectiveReceiver = receiver instanceof EventBus bus
                        ? session.components().eventBusBridge.effectiveEventBus(bus)
                        : receiver;
                if (effectiveReceiver instanceof EventBus && "subscribe".equals(member) && arr.length >= 2) {
                    session.components().eventBusBridge.enforceEventBusSubscribeType(arr[0]);
                }
                final GatewayCallbackLifecycle.CallExecutionContext opExecutionContext =
                        new GatewayCallbackLifecycle.CallExecutionContext(callScope, opCallbackContext);
                batch.results.add(session.components()
                        .callbackLifecycle
                        .withExecutionContext(
                                opExecutionContext,
                                () -> dispatcher.invoke(methodId, effectiveReceiver, arr, session)));
                session.components().sessionRegistrations.untrackIfExplicitClose(receiver, member);
                batch.resultScopes.add(callScope);
                batch.resultCallbackContexts.add(opCallbackContext);
            } else {
                throw new IllegalArgumentException("Unknown transaction batch kind: " + kind);
            }
        }
        return batch.results;
    }

    private ObjectHandleRegistry.ResolvedHandle resolveBatchReceiverWithScope(
            final Object rawHandle, final RecordedBatchExecution batch) throws Exception {
        if (rawHandle == null) {
            return NULL_RECEIVER;
        }
        if (rawHandle instanceof Number n) {
            return handles.resolveWithScope(ownerId, n.longValue());
        }
        if (rawHandle instanceof Map<?, ?> m) {
            if (m.get("$tx_ref") instanceof Number refNum) {
                final int refIdx = refNum.intValue();
                if (refIdx < 0 || refIdx >= batch.results.size()) {
                    throw new IllegalArgumentException(
                            "Invalid $tx_ref index " + refIdx + " (completed ops: " + batch.results.size() + ")");
                }
                Object resolved = batch.results.get(refIdx);
                if (resolved instanceof Optional<?> opt) {
                    resolved = opt.orElse(null);
                }
                final HandleCapabilityScope scope =
                        refIdx < batch.resultScopes.size() ? batch.resultScopes.get(refIdx) : null;
                return new ObjectHandleRegistry.ResolvedHandle(resolved, scope);
            }
            if (m.get("$h") instanceof Number hid) {
                return handles.resolveWithScope(ownerId, hid.longValue());
            }
            if (m.get("$r") instanceof String || m.get("$e") instanceof String) {
                final Object resolvedWire = resolveBatchValue(m, batch);
                return new ObjectHandleRegistry.ResolvedHandle(
                        session.components().wireCodec.decodeDynamicWire(resolvedWire), null);
            }
        }
        throw new IllegalArgumentException("Malformed transaction batch receiver handle: " + rawHandle);
    }

    private Object[] resolveBatchArgs(final List<?> args, final RecordedBatchExecution batch) throws Exception {
        if (args.isEmpty()) {
            return EMPTY_ARGS;
        }
        final Object[] resolved = new Object[args.size()];
        for (int i = 0; i < args.size(); i++) {
            resolved[i] = resolveBatchValue(args.get(i), batch);
        }
        return resolved;
    }

    private Object resolveBatchValue(final Object value, final RecordedBatchExecution batch) throws Exception {
        if (value instanceof Map<?, ?> m) {
            if (m.get("$tx_ref") instanceof Number refNum) {
                final int refIdx = refNum.intValue();
                if (refIdx < 0 || refIdx >= batch.results.size()) {
                    throw new IllegalArgumentException(
                            "Invalid $tx_ref index " + refIdx + " (completed ops: " + batch.results.size() + ")");
                }
                final HandleCapabilityScope scope =
                        refIdx < batch.resultScopes.size() ? batch.resultScopes.get(refIdx) : null;
                final GatewayCallbackLifecycle.CallCallbackContext cbContext =
                        refIdx < batch.resultCallbackContexts.size() ? batch.resultCallbackContexts.get(refIdx) : null;
                return session.components()
                        .callbackLifecycle
                        .withExecutionContext(
                                new GatewayCallbackLifecycle.CallExecutionContext(scope, cbContext),
                                () -> session.toWire(batch.results.get(refIdx)));
            }
            final Map<Object, Object> out = new LinkedHashMap<>(m.size() * 2);
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                out.put(resolveBatchValue(entry.getKey(), batch), resolveBatchValue(entry.getValue(), batch));
            }
            return out;
        }
        if (value instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(resolveBatchValue(item, batch));
            }
            return out;
        }
        return value;
    }
}
