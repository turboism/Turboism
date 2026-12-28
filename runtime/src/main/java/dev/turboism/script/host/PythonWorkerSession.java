package dev.turboism.script.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.script.shm.SharedMemoryArena;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Per-worker IPC session state, writer-lane callback/future/release framing, synchronous callback
 * round-trips, and deterministic process/channel/arena teardown.
 *
 * <p>Subclassed by {@link PythonHostManager.WorkerSession} to preserve package-private test type
 * compatibility without duplicating implementation.</p>
 */
class PythonWorkerSession {

    private static final int WORKER_CALL_MAX_THREADS = 4;
    private static final int WORKER_CALL_QUEUE_CAPACITY = 256;
    private static final Duration WORKER_CALL_IDLE_KEEP_ALIVE = Duration.ofSeconds(60);

    record PendingCallback(
            PythonWorkerSession worker,
            String ownerId,
            CompletableFuture<Object> future,
            PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {}

    final long generationId;
    final Process process;
    final SocketChannel channel;
    final InputStream in;
    final OutputStream out;
    final SharedMemoryArena sharedMemory;
    final Path workerDir;
    final Path unixSocketFile;
    final Path unixSocketDir;
    final Path seatbeltProfile;
    final WindowsWorkerJobHost.Session windowsJob;
    final PythonHostManager.StderrTailBuffer stderrTail;
    final Thread stderrReader;
    final boolean osConfined;
    final String osSandboxBackend;
    final int[] methodIdRemap;
    final String[] remappedMemberKeys;
    final ThreadPoolExecutor callLane;
    final AtomicInteger activeRpcCalls = new AtomicInteger(0);
    final AtomicLong lastShmWriteReqId = new AtomicLong(0L);
    final AtomicLong lastShmAckedReqId = new AtomicLong(0L);
    final AtomicBoolean closing = new AtomicBoolean(false);

    private final ExecutorService writerLane;
    private final AtomicBoolean hostClosed;
    private final Consumer<String> diagnostics;
    private final AtomicLong callbackReqCounter;
    private final Map<Long, PendingCallback> pendingCallbacks;
    private final Duration pluginLifecycleTimeout;
    private final Object writeMonitor = new Object();
    private final Object closeLock = new Object();
    private boolean closeCompleted;

    PythonWorkerSession(
            final long generationId,
            final Process process,
            final SocketChannel channel,
            final InputStream in,
            final OutputStream out,
            final SharedMemoryArena sharedMemory,
            final Path workerDir,
            final Path unixSocketFile,
            final Path unixSocketDir,
            final Path seatbeltProfile,
            final WindowsWorkerJobHost.Session windowsJob,
            final PythonHostManager.StderrTailBuffer stderrTail,
            final Thread stderrReader,
            final boolean osConfined,
            final String osSandboxBackend,
            final int[] methodIdRemap,
            final String[] remappedMemberKeys,
            final ExecutorService writerLane,
            final AtomicBoolean hostClosed,
            final Consumer<String> diagnostics,
            final AtomicLong callbackReqCounter,
            final Map<Long, PendingCallback> pendingCallbacks,
            final Duration pluginLifecycleTimeout) {
        this.generationId = generationId;
        this.process = process;
        this.channel = channel;
        this.in = in;
        this.out = out;
        this.sharedMemory = sharedMemory;
        this.workerDir = workerDir;
        this.unixSocketFile = unixSocketFile;
        this.unixSocketDir = unixSocketDir;
        this.seatbeltProfile = seatbeltProfile;
        this.windowsJob = windowsJob;
        this.stderrTail = stderrTail;
        this.stderrReader = stderrReader;
        this.osConfined = osConfined;
        this.osSandboxBackend = osSandboxBackend;
        this.methodIdRemap = methodIdRemap;
        this.remappedMemberKeys = remappedMemberKeys;
        this.writerLane = writerLane;
        this.hostClosed = hostClosed;
        this.diagnostics = diagnostics;
        this.callbackReqCounter = callbackReqCounter;
        this.pendingCallbacks = pendingCallbacks;
        this.pluginLifecycleTimeout = pluginLifecycleTimeout;
        this.callLane = RuntimeThreads.boundedElasticLane(
                WORKER_CALL_MAX_THREADS,
                WORKER_CALL_QUEUE_CAPACITY,
                WORKER_CALL_IDLE_KEEP_ALIVE,
                RuntimeThreads.daemonThreads(RuntimeThreads.THREAD_NAME_PREFIX + "-python-sdk-call-" + generationId));
    }

    void executeRpc(final Runnable task) {
        callLane.execute(task);
    }

    void joinStderrQuietly(final long timeoutMs) {
        if (stderrReader == null) {
            return;
        }
        try {
            stderrReader.join(timeoutMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    boolean isAlive() {
        return !closing.get() && process.isAlive() && channel.isOpen();
    }

    void resetSharedMemoryQuietly() {
        try {
            sharedMemory.reset();
        } catch (IllegalStateException ignored) {
            // Arena already closed during shutdown
        }
    }

    void sendFrame(final Map<String, Object> frame) throws IOException {
        synchronized (writeMonitor) {
            MessagePackCodec.writeFrame(out, frame);
        }
    }

    void sendResponseFrame(final long reqId, final Object wireResult, final List<Integer> releasedCallbackIds)
            throws IOException {
        synchronized (writeMonitor) {
            MessagePackCodec.writeResponseFrame(out, reqId, wireResult, releasedCallbackIds);
        }
    }

    private Future<?> submitToWriterLane(
            final Runnable task, final String droppedDiagnostic, final boolean waitOnSaturation) {
        try {
            return writerLane.submit(task);
        } catch (RejectedExecutionException saturated) {
            if (waitOnSaturation
                    && writerLane instanceof ThreadPoolExecutor tpe
                    && !tpe.isShutdown()
                    && !hostClosed.get()
                    && !closing.get()
                    && isAlive()) {
                final FutureTask<Void> queued = new FutureTask<>(task, null);
                try {
                    if (tpe.getQueue().offer(queued, pluginLifecycleTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                        if (tpe.isShutdown() && tpe.getQueue().remove(queued)) {
                            if (!hostClosed.get() && !closing.get()) {
                                diagnostics.accept(droppedDiagnostic);
                            }
                            return null;
                        }
                        return queued;
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            if (!hostClosed.get() && !closing.get()) {
                diagnostics.accept(droppedDiagnostic);
            }
            return null;
        }
    }

    private void awaitWriterLaneFlush(final Future<?> pending, final String waitFailedPrefix) {
        if (pending == null) {
            return;
        }
        try {
            pending.get(pluginLifecycleTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException waitFailure) {
            if (!hostClosed.get() && !closing.get()) {
                diagnostics.accept(waitFailedPrefix + PythonWorkerTransport.safeMessage(waitFailure));
            }
        }
    }

    void sendReleaseCallbacksAsync(final String ownerId, final List<Integer> callbackIds) {
        if (!isAlive() || callbackIds == null || callbackIds.isEmpty()) {
            return;
        }
        final List<Integer> ids = List.copyOf(callbackIds);
        submitToWriterLane(
                () -> writeCallbackReleaseFrame(ownerId, ids),
                "PYTHON_CB_RELEASE_DROPPED: writer queue saturated",
                false);
    }

    void sendReleaseCallbacks(final String ownerId, final List<Integer> callbackIds) {
        if (!isAlive() || callbackIds == null || callbackIds.isEmpty()) {
            return;
        }
        final List<Integer> ids = List.copyOf(callbackIds);
        final Future<?> pending = submitToWriterLane(
                () -> writeCallbackReleaseFrame(ownerId, ids),
                "PYTHON_CB_RELEASE_DROPPED: writer queue saturated",
                false);
        if (!SwingUtilities.isEventDispatchThread()) {
            awaitWriterLaneFlush(pending, "PYTHON_CB_RELEASE_WAIT_FAILED: ");
        }
    }

    private void writeCallbackReleaseFrame(final String ownerId, final List<Integer> ids) {
        final Map<String, Object> frame = new LinkedHashMap<>(4);
        frame.put("t", "CB_RELEASE");
        frame.put("owner", ownerId);
        frame.put("cbs", ids);
        try {
            sendFrame(frame);
        } catch (IOException sendFailure) {
            if (!hostClosed.get() && !closing.get()) {
                diagnostics.accept("PYTHON_CB_RELEASE_SEND_FAILED: " + PythonWorkerTransport.safeMessage(sendFailure));
            }
        }
    }

    void sendReleasePhaseCallbacks(final String ownerId, final String phase) {
        if (!isAlive() || ownerId == null || ownerId.isEmpty() || phase == null || phase.isEmpty()) {
            return;
        }
        final Future<?> pending = submitToWriterLane(
                () -> {
                    final Map<String, Object> frame = new LinkedHashMap<>(4);
                    frame.put("t", "CB_RELEASE");
                    frame.put("owner", ownerId);
                    frame.put("phase", phase);
                    try {
                        sendFrame(frame);
                    } catch (IOException sendFailure) {
                        if (!hostClosed.get() && !closing.get()) {
                            diagnostics.accept("PYTHON_CB_RELEASE_PHASE_SEND_FAILED: "
                                    + PythonWorkerTransport.safeMessage(sendFailure));
                        }
                    }
                },
                "PYTHON_CB_RELEASE_PHASE_DROPPED: writer queue saturated",
                true);
        awaitWriterLaneFlush(pending, "PYTHON_CB_RELEASE_PHASE_WAIT_FAILED: ");
    }

    void sendFutureCompleted(
            final long futureHandleId, final boolean ok, final Object wireValue, final Map<String, Object> wireError) {
        if (!isAlive()) {
            return;
        }
        try {
            writerLane.execute(() -> {
                final Map<String, Object> frame = new LinkedHashMap<>(6);
                frame.put("t", "FUT_DONE");
                frame.put("h", futureHandleId);
                frame.put("ok", ok);
                if (ok) {
                    frame.put("v", wireValue);
                } else {
                    frame.put("err", wireError != null ? wireError : Map.of());
                }
                try {
                    sendFrame(frame);
                } catch (IOException sendFailure) {
                    if (!hostClosed.get() && !closing.get()) {
                        diagnostics.accept("PYTHON_FUTURE_DONE_SEND_FAILED: handle=" + futureHandleId + " "
                                + PythonWorkerTransport.safeMessage(sendFailure));
                    }
                }
            });
        } catch (RejectedExecutionException saturated) {
            if (!hostClosed.get() && !closing.get()) {
                diagnostics.accept("PYTHON_FUTURE_DONE_DROPPED: handle=" + futureHandleId + " writer queue saturated");
            }
        }
    }

    void sendCallback(
            final int callbackId,
            final String methodName,
            final String ownerId,
            final long ctxHandleId,
            final List<Object> wireArgs) {
        sendCallback(callbackId, methodName, ownerId, ctxHandleId, wireArgs, null, 0L, 0L);
    }

    void sendCallback(
            final int callbackId,
            final String methodName,
            final String ownerId,
            final long ctxHandleId,
            final List<Object> wireArgs,
            final String eventTypeName,
            final long slowThresholdNanos) {
        sendCallback(callbackId, methodName, ownerId, ctxHandleId, wireArgs, eventTypeName, slowThresholdNanos, 0L);
    }

    void sendCallback(
            final int callbackId,
            final String methodName,
            final String ownerId,
            final long ctxHandleId,
            final List<Object> wireArgs,
            final String eventTypeName,
            final long slowThresholdNanos,
            final long routeId) {
        if (!isAlive()) {
            return;
        }
        try {
            writerLane.execute(() -> {
                final Map<String, Object> frame = new LinkedHashMap<>(14);
                frame.put("t", "CB");
                frame.put("cb", callbackId);
                if (methodName != null && !methodName.isEmpty()) {
                    frame.put("m", methodName);
                }
                frame.put("owner", ownerId);
                frame.put("ctx", ctxHandleId);
                frame.put("async", Boolean.TRUE);
                if (eventTypeName != null && !eventTypeName.isEmpty()) {
                    frame.put("evt", eventTypeName);
                }
                if (slowThresholdNanos > 0L) {
                    frame.put("slowNs", slowThresholdNanos);
                }
                if (routeId > 0L) {
                    frame.put("routeId", routeId);
                }
                frame.put("a", wireArgs);
                try {
                    sendFrame(frame);
                } catch (IOException sendFailure) {
                    if (!hostClosed.get() && !closing.get()) {
                        diagnostics.accept("PYTHON_CALLBACK_SEND_FAILED: callbackId=" + callbackId + " "
                                + PythonWorkerTransport.safeMessage(sendFailure));
                    }
                }
            });
        } catch (RejectedExecutionException saturated) {
            if (!hostClosed.get() && !closing.get()) {
                diagnostics.accept("PYTHON_CALLBACK_DROPPED: callbackId=" + callbackId + " writer queue saturated");
            }
        }
    }

    CompletableFuture<Object> startSyncCallback(
            final int callbackId,
            final String methodName,
            final String ownerId,
            final long ctxHandleId,
            final List<Object> wireArgs,
            final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
        final CompletableFuture<Object> future = new CompletableFuture<>();
        if (!isAlive()) {
            future.completeExceptionally(
                    new IllegalStateException("Companion Python worker is not alive for callback " + callbackId));
            return future;
        }
        final long reqId = callbackReqCounter.getAndIncrement();
        final PendingCallback pending = new PendingCallback(this, ownerId, future, inlineRpcAcceptor);
        pendingCallbacks.put(reqId, pending);
        future.whenComplete((ignoredVal, ignoredErr) -> pendingCallbacks.remove(reqId, pending));
        final Map<String, Object> frame = new LinkedHashMap<>(10);
        frame.put("t", "CB");
        frame.put("id", reqId);
        frame.put("cb", callbackId);
        if (methodName != null && !methodName.isEmpty()) {
            frame.put("m", methodName);
        }
        frame.put("owner", ownerId);
        frame.put("ctx", ctxHandleId);
        frame.put("async", Boolean.FALSE);
        frame.put("a", wireArgs);
        try {
            sendFrame(frame);
        } catch (IOException sendFailure) {
            pendingCallbacks.remove(reqId, pending);
            future.completeExceptionally(sendFailure);
        }
        return future;
    }

    Object sendSyncCallback(
            final int callbackId,
            final String methodName,
            final String ownerId,
            final long ctxHandleId,
            final List<Object> wireArgs,
            final Duration timeout)
            throws Exception {
        if (!isAlive()) {
            throw new IllegalStateException("Companion Python worker is not alive for callback " + callbackId);
        }
        final long reqId = callbackReqCounter.getAndIncrement();
        final CompletableFuture<Object> future = new CompletableFuture<>();
        final PendingCallback pending = new PendingCallback(this, ownerId, future, null);
        pendingCallbacks.put(reqId, pending);
        try {
            final Map<String, Object> frame = new LinkedHashMap<>(10);
            frame.put("t", "CB");
            frame.put("id", reqId);
            frame.put("cb", callbackId);
            if (methodName != null && !methodName.isEmpty()) {
                frame.put("m", methodName);
            }
            frame.put("owner", ownerId);
            frame.put("ctx", ctxHandleId);
            frame.put("async", Boolean.FALSE);
            frame.put("a", wireArgs);
            sendFrame(frame);
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timedOut) {
            throw new IllegalStateException(
                    "Python callback timed out after " + timeout.toMillis() + "ms (callbackId=" + callbackId + ")",
                    timedOut);
        } catch (ExecutionException exec) {
            final Throwable cause = exec.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw FatalErrors.propagate(cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted awaiting Python callback " + callbackId, interrupted);
        } finally {
            pendingCallbacks.remove(reqId, pending);
        }
    }

    // Synchronize teardown so shutdown callers wait for process exit and IPC cleanup.
    void closeQuietly() {
        closing.set(true);
        final IllegalStateException workerClosed =
                new IllegalStateException("Companion Python worker closed during synchronous callback");
        for (Map.Entry<Long, PendingCallback> entry : pendingCallbacks.entrySet()) {
            final PendingCallback pending = entry.getValue();
            if (pending.worker() == this && pendingCallbacks.remove(entry.getKey(), pending)) {
                pending.future().completeExceptionally(workerClosed);
            }
        }
        synchronized (closeLock) {
            if (closeCompleted) {
                return;
            }
            closeCompleted = true;
            callLane.shutdownNow();
            try {
                channel.close();
            } catch (IOException ignored) {
                // Ignore
            }
            if (windowsJob != null) {
                windowsJob.close();
            }
            PythonWorkerTransport.destroyProcessTree(process);
            try {
                sharedMemory.close();
            } catch (IOException ignored) {
                // Ignore
            }
            PythonWorkerTransport.deleteUnixSocketArtifacts(unixSocketFile, unixSocketDir);
            PythonWorkerSandbox.deleteProfileQuietly(seatbeltProfile);
            PythonWorkerTransport.deleteDirectoryAfterProcessExit(process, workerDir);
        }
    }

    static PythonSdkGatewaySession.CallbackSender createCallbackSender(
            final PythonWorkerSession worker, final String ownerId) {
        return new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                worker.sendCallback(callbackId, null, ownerId, rootContextHandleId, wireArgs);
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs) {
                worker.sendCallback(callbackId, methodName, ownerId, rootContextHandleId, wireArgs, null, 0L);
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final String eventTypeName,
                    final long slowThresholdNanos) {
                worker.sendCallback(
                        callbackId,
                        methodName,
                        ownerId,
                        rootContextHandleId,
                        wireArgs,
                        eventTypeName,
                        slowThresholdNanos,
                        0L);
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final String eventTypeName,
                    final long slowThresholdNanos,
                    final long routeId) {
                worker.sendCallback(
                        callbackId,
                        methodName,
                        ownerId,
                        rootContextHandleId,
                        wireArgs,
                        eventTypeName,
                        slowThresholdNanos,
                        routeId);
            }

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout)
                    throws Exception {
                return worker.sendSyncCallback(callbackId, null, ownerId, rootContextHandleId, wireArgs, timeout);
            }

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout)
                    throws Exception {
                return worker.sendSyncCallback(callbackId, methodName, ownerId, rootContextHandleId, wireArgs, timeout);
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                return worker.startSyncCallback(callbackId, methodName, ownerId, rootContextHandleId, wireArgs, null);
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                return worker.startSyncCallback(
                        callbackId, methodName, ownerId, rootContextHandleId, wireArgs, inlineRpcAcceptor);
            }

            @Override
            public void sendFutureCompleted(
                    final long futureHandleId,
                    final boolean ok,
                    final Object wireValue,
                    final Map<String, Object> wireError) {
                worker.sendFutureCompleted(futureHandleId, ok, wireValue, wireError);
            }

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                worker.sendReleaseCallbacks(ownerId, callbackIds);
            }

            @Override
            public void sendReleaseCallbacksAsync(final List<Integer> callbackIds) {
                worker.sendReleaseCallbacksAsync(ownerId, callbackIds);
            }
        };
    }
}
