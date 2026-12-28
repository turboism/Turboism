package dev.turboism.script.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Reader-loop frame demultiplexer, RPC dispatcher, inline sync-callback router, and worker
 * termination handler for {@link PythonHostManager}.
 */
final class PythonWorkerFrameRouter {

    private static final int SHM_LOW_WATER_DIVISOR = 4;
    private static final long STDERR_JOIN_TIMEOUT_MS = 100L;

    record BoundGatewaySession(PythonHostManager.WorkerSession worker, PythonSdkGatewaySession session) {}

    record PendingLifecycleCall(PythonHostManager.WorkerSession worker, CompletableFuture<Map<?, ?>> future) {}

    private final PythonHostManager host;
    private final ObjectHandleRegistry handles;
    private final Consumer<String> diagnostics;
    private final AtomicBoolean closed;
    private final Map<String, PythonScriptExecutionCoordinator.ActiveExecution> executions;
    private final Map<String, PythonScriptExecutionCoordinator.PendingCancel> pendingCancels;
    private final Map<Long, PendingLifecycleCall> pendingLifecycleCalls;
    private final Map<Long, PythonWorkerSession.PendingCallback> pendingCallbacks;
    private final Map<String, BoundGatewaySession> sessionsByOwner;
    private final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker;
    private final Set<PythonHostManager.WorkerSession> dedicatedScriptWorkers;

    PythonWorkerFrameRouter(
            final PythonHostManager host,
            final ObjectHandleRegistry handles,
            final Consumer<String> diagnostics,
            final AtomicBoolean closed,
            final Map<String, PythonScriptExecutionCoordinator.ActiveExecution> executions,
            final Map<String, PythonScriptExecutionCoordinator.PendingCancel> pendingCancels,
            final Map<Long, PendingLifecycleCall> pendingLifecycleCalls,
            final Map<Long, PythonWorkerSession.PendingCallback> pendingCallbacks,
            final Map<String, BoundGatewaySession> sessionsByOwner,
            final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker,
            final Set<PythonHostManager.WorkerSession> dedicatedScriptWorkers) {
        this.host = host;
        this.handles = handles;
        this.diagnostics = diagnostics;
        this.closed = closed;
        this.executions = executions;
        this.pendingCancels = pendingCancels;
        this.pendingLifecycleCalls = pendingLifecycleCalls;
        this.pendingCallbacks = pendingCallbacks;
        this.sessionsByOwner = sessionsByOwner;
        this.pluginSessionsByWorker = pluginSessionsByWorker;
        this.dedicatedScriptWorkers = dedicatedScriptWorkers;
    }

    void startReaderLoop(final PythonHostManager.WorkerSession worker) {
        final Thread readerThread = new Thread(
                () -> {
                    try {
                        while (!closed.get() && worker.isAlive()) {
                            final Object raw = MessagePackCodec.readFrame(worker.in);
                            if (raw == null) {
                                break;
                            }
                            if (raw instanceof Map<?, ?> frame) {
                                handleIncomingFrame(worker, frame);
                            }
                        }
                    } catch (IOException | RuntimeException streamClosed) {
                        if (!closed.get() && !worker.closing.get()) {
                            diagnostics.accept(
                                    "PYTHON_WORKER_DISCONNECTED: " + PythonWorkerTransport.safeMessage(streamClosed));
                        }
                    } finally {
                        onWorkerTerminated(worker);
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-reader-" + worker.generationId);
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void handleIncomingFrame(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        final String type = String.valueOf(frame.get("t"));
        if ("PL_RES".equals(type)) {
            handlePluginLifecycleResponse(worker, frame);
            return;
        }
        if ("DONE".equals(type)) {
            handleExecutionDoneFrame(worker, frame);
            return;
        }
        if ("CBR".equals(type)) {
            handleCallbackResponseFrame(worker, frame);
            return;
        }
        if ("CB_DIAG".equals(type)) {
            handleCallbackDiagnosticFrame(worker, frame);
            return;
        }
        if ("INV".equals(type)
                || "OVL".equals(type)
                || "TXB".equals(type)
                || "FUT_CANCEL".equals(type)
                || "STREAM_READ".equals(type)
                || "STREAM_CLOSE".equals(type)) {
            final Object rawId = frame.get("id");
            if (!(rawId instanceof Number idNum)) {
                diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=" + type + " workerGen=" + worker.generationId);
                return;
            }
            final long reqId = idNum.longValue();
            final Runnable rpcTask = () -> dispatchRpcCall(worker, type, reqId, frame);
            if (tryDispatchToSyncCallbackTurn(worker, frame, reqId, rpcTask)) {
                return;
            }
            submitToWorkerCallLane(worker, reqId, rpcTask);
        }
    }

    private void handlePluginLifecycleResponse(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        final Object rawId = frame.get("id");
        if (!(rawId instanceof Number idNum)) {
            diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=PL_RES workerGen=" + worker.generationId);
            return;
        }
        final long reqId = idNum.longValue();
        final PendingLifecycleCall pending = pendingLifecycleCalls.get(reqId);
        if (pending == null) {
            return;
        }
        if (pending.worker() != worker) {
            diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=PL_RES workerGen=" + worker.generationId);
            return;
        }
        if (!pendingLifecycleCalls.remove(reqId, pending)) {
            return;
        }
        if (Boolean.TRUE.equals(frame.get("ok"))) {
            pending.future().complete(frame);
        } else {
            final String code = frame.get("code") != null ? String.valueOf(frame.get("code")) : "PYTHON_PLUGIN_FAILED";
            final String msg =
                    frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Python plugin lifecycle failed";
            pending.future().completeExceptionally(new IllegalStateException(code + ": " + msg));
        }
    }

    private void handleExecutionDoneFrame(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        final Object rawExecId = frame.get("execId");
        if (!(rawExecId instanceof String execId) || execId.isEmpty()) {
            diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=DONE workerGen=" + worker.generationId);
            return;
        }
        final PythonScriptExecutionCoordinator.ActiveExecution exec = executions.get(execId);
        if (exec != null && exec.worker() != worker) {
            diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=DONE workerGen=" + worker.generationId);
            return;
        }
        final PythonScriptExecutionCoordinator.PendingCancel cancelled = pendingCancels.get(execId);
        if (cancelled != null && cancelled.worker() != worker) {
            diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=DONE workerGen=" + worker.generationId);
            return;
        }
        if (cancelled != null && pendingCancels.remove(execId, cancelled)) {
            cancelled.cancelTimer();
        }
        if (exec == null || !executions.remove(execId, exec)) {
            host.scriptCoordinator().resetSharedMemoryIfFullyIdle(worker);
            return;
        }
        processPiggybackedReleases(exec.ownerId(), frame.get("rel"));
        final boolean ok = Boolean.TRUE.equals(frame.get("ok"));
        final String out = frame.get("out") != null ? String.valueOf(frame.get("out")) : "";
        if (ok) {
            exec.future()
                    .complete(new PythonHostManager.TransportResult(PythonHostManager.Status.SUCCEEDED, "", "", out));
        } else {
            final String code = frame.get("code") != null ? String.valueOf(frame.get("code")) : "SCRIPT_FAILED";
            final String msg = frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Script failed";
            final PythonHostManager.Status status =
                    code.contains("PERMISSION") ? PythonHostManager.Status.REJECTED : PythonHostManager.Status.FAILED;
            exec.future().complete(new PythonHostManager.TransportResult(status, code, msg, out));
        }
        host.scriptCoordinator().resetSharedMemoryIfFullyIdle(worker);
    }

    private void handleCallbackResponseFrame(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        final Object rawId = frame.get("id");
        if (!(rawId instanceof Number idNum)) {
            diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=CBR workerGen=" + worker.generationId);
            return;
        }
        final long id = idNum.longValue();
        final PythonWorkerSession.PendingCallback pending = pendingCallbacks.get(id);
        if (pending == null) {
            return;
        }
        if (pending.worker() != worker) {
            diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=CBR workerGen=" + worker.generationId);
            return;
        }
        if (!pendingCallbacks.remove(id, pending)) {
            return;
        }
        if (Boolean.TRUE.equals(frame.get("ok"))) {
            pending.future().complete(frame.get("v"));
        } else {
            final String msg = frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Python callback failed";
            pending.future().completeExceptionally(new IllegalStateException("Python callback failed: " + msg));
        }
    }

    private void handleCallbackDiagnosticFrame(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        try {
            final PythonSdkGatewaySession session = resolveGatewaySession(worker, frame);
            if (session == null) {
                return;
            }
            final Object rawStatus = frame.get("status");
            if (!(rawStatus instanceof String status)
                    || (!"failed".equals(status) && !"slow".equals(status) && !"ok".equals(status))) {
                diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=CB_DIAG workerGen=" + worker.generationId);
                return;
            }
            final Object rawEvt = frame.get("evt");
            if (!(rawEvt instanceof String eventTypeName) || eventTypeName.isBlank()) {
                return;
            }
            final Object rawElapsed = frame.get("elapsedNs");
            final long elapsedNanos = rawElapsed instanceof Number n ? n.longValue() : -1L;
            final Object rawRouteId = frame.get("routeId");
            final long routeId = rawRouteId instanceof Number r ? r.longValue() : 0L;
            final Object rawCb = frame.get("cb");
            final int callbackId = rawCb instanceof Number c ? c.intValue() : -1;
            final Object rawErrType = frame.get("errType");
            final String errType = rawErrType instanceof String s && !s.isBlank() ? s : null;
            final Object rawMsg = frame.get("msg");
            final String msg = rawMsg instanceof String s && !s.isBlank() ? s : null;
            session.reportAsyncCallbackDiagnostic(
                    status, eventTypeName, elapsedNanos, routeId, callbackId, errType, msg);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnostics.accept("PYTHON_CB_DIAG_FAILED: " + PythonWorkerTransport.safeMessage(failure));
        }
    }

    private boolean tryDispatchToSyncCallbackTurn(
            final PythonHostManager.WorkerSession worker,
            final Map<?, ?> frame,
            final long reqId,
            final Runnable rpcTask) {
        final Object rawCbReq = frame.get("cbReq");
        if (!(rawCbReq instanceof Number cbReqNum)) {
            return false;
        }
        final PythonWorkerSession.PendingCallback pending = pendingCallbacks.get(cbReqNum.longValue());
        if (pending == null || pending.worker() != worker || pending.inlineRpcAcceptor() == null) {
            return false;
        }
        final Object rawOwner = frame.get("owner");
        if (!(rawOwner instanceof String owner) || !pending.ownerId().equals(owner)) {
            return false;
        }
        return pending.inlineRpcAcceptor().offer(rpcTask, () -> submitToWorkerCallLane(worker, reqId, rpcTask));
    }

    private void submitToWorkerCallLane(
            final PythonHostManager.WorkerSession worker, final long reqId, final Runnable rpcTask) {
        if (!worker.isAlive()) {
            return;
        }
        try {
            worker.executeRpc(rpcTask);
        } catch (RejectedExecutionException saturated) {
            if (worker.isAlive()) {
                sendRpcError(worker, reqId, "HOST_BUSY", "Host SDK call queue is saturated", saturated, null);
            }
        }
    }

    private void dispatchRpcCall(
            final PythonHostManager.WorkerSession worker, final String type, final long reqId, final Map<?, ?> frame) {
        final int inflight = worker.activeRpcCalls.incrementAndGet();
        PythonSdkGatewaySession session = null;
        try {
            if (frame.get("shmAck") instanceof Number ack) {
                worker.lastShmAckedReqId.accumulateAndGet(ack.longValue(), Math::max);
            }
            if (inflight == 1
                    && pendingCancels.isEmpty()
                    && worker.lastShmAckedReqId.get() >= worker.lastShmWriteReqId.get()) {
                worker.sharedMemory.resetIfBelowThreshold(worker.sharedMemory.capacity() / SHM_LOW_WATER_DIVISOR);
            }
            session = resolveGatewaySession(worker, frame);
            if (session == null) {
                sendRpcError(
                        worker,
                        reqId,
                        "SESSION_EXPIRED",
                        "No active gateway session for SDK request",
                        new IllegalStateException("Session expired"),
                        null);
                return;
            }
            processPiggybackedReleases(session.ownerId(), frame.get("rel"));
            final long shmSeqBefore = worker.sharedMemory.writeSequence();
            final Object wireResult;
            List<Integer> releasedCallbackIds = List.of();
            if ("INV".equals(type)) {
                final int methodId = ((Number) frame.get("m")).intValue();
                final Object receiver = frame.get("h");
                final List<?> args = frame.get("a") instanceof List<?> l ? l : List.of();
                final PythonSdkGatewaySession.InvokeResponse invokeResponse =
                        session.handleInvokeWithMetadata(methodId, receiver, args);
                wireResult = invokeResponse.wireValue();
                releasedCallbackIds = invokeResponse.releasedCallbackIds();
            } else if ("OVL".equals(type)) {
                final String owner = String.valueOf(frame.get("o"));
                final String member = String.valueOf(frame.get("n"));
                final Object receiver = frame.get("h");
                final List<?> args = frame.get("a") instanceof List<?> l ? l : List.of();
                final PythonSdkGatewaySession.InvokeResponse invokeResponse =
                        session.handleOverloadWithMetadata(owner, member, receiver, args);
                wireResult = invokeResponse.wireValue();
                releasedCallbackIds = invokeResponse.releasedCallbackIds();
            } else if ("FUT_CANCEL".equals(type)) {
                final long futureHandleId = ((Number) frame.get("h")).longValue();
                wireResult = session.handleFutureCancel(futureHandleId);
            } else if ("STREAM_READ".equals(type)) {
                final long streamHandleId = ((Number) frame.get("h")).longValue();
                final int maxBytes = frame.get("n") instanceof Number n
                        ? n.intValue()
                        : PythonSdkGatewaySession.DEFAULT_STREAM_CHUNK_BYTES;
                wireResult = session.handleStreamRead(streamHandleId, maxBytes);
            } else if ("STREAM_CLOSE".equals(type)) {
                final long streamHandleId = ((Number) frame.get("h")).longValue();
                wireResult = session.handleStreamClose(streamHandleId);
            } else {
                final String label = String.valueOf(frame.get("label"));
                final List<?> ops = frame.get("ops") instanceof List<?> l ? l : List.of();
                wireResult = session.handleTransactionBatch(label, ops);
            }
            if (worker.sharedMemory.writeSequence() != shmSeqBefore) {
                worker.lastShmWriteReqId.accumulateAndGet(reqId, Math::max);
            }
            final Map<String, Object> response = new LinkedHashMap<>(6);
            response.put("t", "RES");
            response.put("id", reqId);
            response.put("ok", Boolean.TRUE);
            response.put("v", wireResult);
            if (!releasedCallbackIds.isEmpty()) {
                response.put("relCbs", releasedCallbackIds);
            }
            worker.sendFrame(response);
        } catch (CubismPermissionException denied) {
            sendRpcError(
                    worker,
                    reqId,
                    "SCRIPT_PERMISSION_DENIED",
                    PythonWorkerTransport.safeMessage(denied),
                    denied,
                    session);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            sendRpcError(
                    worker, reqId, "SDK_CALL_FAILED", PythonWorkerTransport.safeMessage(failure), failure, session);
        } finally {
            worker.activeRpcCalls.decrementAndGet();
            host.scriptCoordinator().resetSharedMemoryIfFullyIdle(worker);
        }
    }

    PythonSdkGatewaySession resolveGatewaySession(final PythonHostManager.WorkerSession worker, final Map<?, ?> frame) {
        if (worker == null || frame == null) {
            return null;
        }
        final Object rawOwner = frame.get("owner");
        if (!(rawOwner instanceof String owner) || owner.isEmpty()) {
            return null;
        }
        final BoundGatewaySession bound = sessionsByOwner.get(owner);
        if (bound == null) {
            return null;
        }
        if (bound.worker() != worker) {
            diagnostics.accept(
                    "PYTHON_IPC_OWNERSHIP_VIOLATION: type=" + frame.get("t") + " workerGen=" + worker.generationId);
            return null;
        }
        final Object rawCtx = frame.get("ctx");
        if (!(rawCtx instanceof Number ctxNum) || bound.session().rootContextHandleId() != ctxNum.longValue()) {
            diagnostics.accept(
                    "PYTHON_IPC_CONTEXT_MISMATCH: type=" + frame.get("t") + " workerGen=" + worker.generationId);
            return null;
        }
        return bound.session();
    }

    private void processPiggybackedReleases(final String ownerId, final Object rawRel) {
        if (!(rawRel instanceof List<?> list)) {
            return;
        }
        final List<Long> ids = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Number n) {
                ids.add(n.longValue());
            }
        }
        handles.releaseMany(ownerId, ids);
    }

    private void sendRpcError(
            final PythonHostManager.WorkerSession worker,
            final long reqId,
            final String code,
            final String message,
            final Throwable cause,
            final PythonSdkGatewaySession session) {
        final Map<String, Object> err = new LinkedHashMap<>(6);
        err.put("code", code);
        err.put("msg", message);
        err.put("type", cause != null ? cause.getClass().getName() : RuntimeException.class.getName());
        if (session != null && cause != null) {
            final Map<String, Object> fields = session.encodeExceptionFields(cause);
            if (!fields.isEmpty()) {
                err.put("fields", fields);
            }
        }
        final Map<String, Object> response = new LinkedHashMap<>(4);
        response.put("t", "RES");
        response.put("id", reqId);
        response.put("ok", Boolean.FALSE);
        response.put("err", err);
        try {
            worker.sendFrame(response);
        } catch (IOException ignored) {
            // Connection already broken
        }
    }

    private void onWorkerTerminated(final PythonHostManager.WorkerSession worker) {
        final boolean unexpectedExit = !closed.get() && !worker.closing.get();
        worker.closeQuietly();
        worker.joinStderrQuietly(STDERR_JOIN_TIMEOUT_MS);
        final String stderrSummary = worker.stderrTail.formatSummary();
        if (unexpectedExit && !stderrSummary.isEmpty()) {
            diagnostics.accept("PYTHON_WORKER_STDERR: " + stderrSummary);
        }
        host.scriptCoordinator().clearActiveWorkerIfSame(worker);
        dedicatedScriptWorkers.remove(worker);
        for (Map.Entry<String, PythonScriptExecutionCoordinator.PendingCancel> entry : pendingCancels.entrySet()) {
            final PythonScriptExecutionCoordinator.PendingCancel pending = entry.getValue();
            if (pending.worker() == worker && pendingCancels.remove(entry.getKey(), pending)) {
                pending.cancelTimer();
            }
        }
        for (Map.Entry<Long, PythonWorkerSession.PendingCallback> entry : pendingCallbacks.entrySet()) {
            if (entry.getValue().worker() == worker && pendingCallbacks.remove(entry.getKey(), entry.getValue())) {
                entry.getValue()
                        .future()
                        .completeExceptionally(
                                new IOException("Companion Python worker process exited during synchronous callback."));
            }
        }
        for (Map.Entry<Long, PendingLifecycleCall> entry : pendingLifecycleCalls.entrySet()) {
            if (entry.getValue().worker() == worker && pendingLifecycleCalls.remove(entry.getKey(), entry.getValue())) {
                entry.getValue()
                        .future()
                        .completeExceptionally(new IOException(
                                "Companion Python worker process exited during plugin lifecycle call."));
            }
        }
        for (Map.Entry<String, PythonScriptExecutionCoordinator.ActiveExecution> entry : executions.entrySet()) {
            final PythonScriptExecutionCoordinator.ActiveExecution exec = entry.getValue();
            if (exec.worker() == worker && executions.remove(entry.getKey(), exec)) {
                final String detail = stderrSummary.isEmpty()
                        ? "Companion Python worker process exited before completing execution."
                        : "Companion Python worker process exited before completing execution. stderr: "
                                + stderrSummary;
                exec.future()
                        .complete(new PythonHostManager.TransportResult(
                                PythonHostManager.Status.FAILED, "PYTHON_WORKER_EXITED", detail, ""));
            }
        }
        final PythonHostManager.PluginSession crashedPlugin = pluginSessionsByWorker.remove(worker);
        if (crashedPlugin != null) {
            host.pluginCoordinator().cleanupPluginSessionLocal(crashedPlugin);
            PythonWorkerTransport.closeScopeQuietly(crashedPlugin.scope);
            if (unexpectedExit && crashedPlugin.initialized) {
                final String reason = stderrSummary.isEmpty()
                        ? "Dedicated Python plugin worker process exited unexpectedly."
                        : "Dedicated Python plugin worker process exited unexpectedly. stderr: " + stderrSummary;
                diagnostics.accept("PYTHON_PLUGIN_WORKER_CRASHED: pluginId=" + crashedPlugin.pluginId + " " + reason);
                final PythonHostManager.PluginCrashListener listener = host.pluginCrashListener();
                if (listener != null) {
                    try {
                        listener.onPluginWorkerCrashed(crashedPlugin.pluginId, reason);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        diagnostics.accept("PYTHON_PLUGIN_CRASH_CALLBACK_FAILED: pluginId="
                                + crashedPlugin.pluginId
                                + " "
                                + PythonWorkerTransport.safeMessage(failure));
                    }
                }
            }
        }
    }
}
