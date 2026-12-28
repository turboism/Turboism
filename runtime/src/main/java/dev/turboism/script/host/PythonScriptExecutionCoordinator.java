package dev.turboism.script.host;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptExecutionId;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Script execution submission, cancellation grace scheduling, worker process spawning, and shared
 * worker lifecycle management for {@link PythonHostManager}.
 */
final class PythonScriptExecutionCoordinator {

    private static final String ENV_AUTH_TOKEN = "TURBOISM_PYTHON_AUTH_TOKEN";
    private static final int AUTH_TOKEN_BYTES = 32;
    private static final int STDERR_TAIL_MAX_LINES = 32;
    private static final int STDERR_LINE_MAX_CHARS = 512;
    private static final long CANCEL_GRACE_MS = 1500L;

    static final class PendingCancel {
        private final PythonHostManager.WorkerSession worker;
        private volatile RuntimeTimerHandle timerHandle;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        PendingCancel(final PythonHostManager.WorkerSession worker) {
            this.worker = worker;
        }

        PythonHostManager.WorkerSession worker() {
            return worker;
        }

        void bind(final RuntimeTimerHandle handle) {
            this.timerHandle = handle;
            if (cancelled.get() && handle != null) {
                handle.cancel();
            }
        }

        void cancelTimer() {
            cancelled.set(true);
            final RuntimeTimerHandle handle = this.timerHandle;
            if (handle != null) {
                handle.cancel();
            }
        }
    }

    record ActiveExecution(
            ScriptExecutionId id,
            String ownerId,
            DisposableScope scope,
            CompletableFuture<PythonHostManager.TransportResult> future,
            PythonHostManager.WorkerSession worker) {}

    private final PythonHostManager host;
    private final PythonHostConfiguration configuration;
    private final SdkDispatchTable dispatcher;
    private final Consumer<String> diagnostics;
    private final RuntimeScheduler externalScheduler;
    private final Object schedulerLock = new Object();
    private volatile RuntimeScheduler fallbackScheduler;
    private final ObjectHandleRegistry handles;
    private final PythonWorkerTransport transport;
    private final AtomicBoolean closed;
    private final AtomicLong generationCounter;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, ActiveExecution> executions;
    private final Map<String, PendingCancel> pendingCancels;
    private final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle;
    private final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner;
    private final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker;
    private final Set<PythonHostManager.WorkerSession> dedicatedScriptWorkers;

    private final Object activeWorkerLock = new Object();
    private PythonHostManager.WorkerSession activeWorker;

    PythonScriptExecutionCoordinator(
            final PythonHostManager host,
            final PythonHostConfiguration configuration,
            final SdkDispatchTable dispatcher,
            final Consumer<String> diagnostics,
            final RuntimeScheduler externalScheduler,
            final ObjectHandleRegistry handles,
            final PythonWorkerTransport transport,
            final AtomicBoolean closed,
            final AtomicLong generationCounter,
            final Map<String, ActiveExecution> executions,
            final Map<String, PendingCancel> pendingCancels,
            final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle,
            final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner,
            final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker,
            final Set<PythonHostManager.WorkerSession> dedicatedScriptWorkers) {
        this.host = host;
        this.configuration = configuration;
        this.dispatcher = dispatcher;
        this.diagnostics = diagnostics;
        this.externalScheduler = externalScheduler;
        this.handles = handles;
        this.transport = transport;
        this.closed = closed;
        this.generationCounter = generationCounter;
        this.executions = executions;
        this.pendingCancels = pendingCancels;
        this.sessionsByContextHandle = sessionsByContextHandle;
        this.sessionsByOwner = sessionsByOwner;
        this.pluginSessionsByWorker = pluginSessionsByWorker;
        this.dedicatedScriptWorkers = dedicatedScriptWorkers;
    }

    PythonHostManager.Execution submitScript(
            final ScriptDescriptor scriptDescriptor,
            final String source,
            final Path sourcePath,
            final Map<String, String> arguments,
            final PluginContext callerContext,
            final DisposableScope callerScope) {
        Objects.requireNonNull(scriptDescriptor, "scriptDescriptor");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(callerContext, "callerContext");
        Objects.requireNonNull(callerScope, "callerScope");

        final ScriptExecutionId executionId = new ScriptExecutionId("py-" + UUID.randomUUID());
        final CompletableFuture<PythonHostManager.TransportResult> future = new CompletableFuture<>();

        if (closed.get()) {
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.REJECTED, "PYTHON_HOST_CLOSED", "Python script host is closed.", ""));
            return new PythonHostManager.Execution(executionId, future, () -> false);
        }
        if (!configuration.enabled()) {
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.REJECTED,
                    "SCRIPT_RUNTIME_UNAVAILABLE",
                    "Python runtime is not configured. Install Python 3.10+ or set -Dturboism.python.executable.",
                    ""));
            return new PythonHostManager.Execution(executionId, future, () -> false);
        }

        final DisposableScope executionScope = new DisposableScope();
        final String ownerId = "exec:" + executionId.value();
        handles.openBucket(ownerId, executionScope);

        final PythonWorkerSandbox.SandboxPolicy sandboxPolicy =
                new PythonWorkerSandbox.SandboxPolicy(Set.copyOf(scriptDescriptor.permissions()), List.of());
        final boolean dedicatedWorker = sandboxPolicy.hasElevatedOsPermissions();

        final PythonHostManager.WorkerSession worker;
        try {
            if (dedicatedWorker) {
                worker = spawnWorker(null, sandboxPolicy, null);
                dedicatedScriptWorkers.add(worker);
            } else {
                worker = ensureWorkerStarted();
            }
        } catch (IOException | RuntimeException startFailure) {
            PythonWorkerTransport.closeScopeQuietly(executionScope);
            diagnostics.accept("PYTHON_HOST_START_FAILED: " + PythonWorkerTransport.safeMessage(startFailure));
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.FAILED,
                    "PYTHON_HOST_START_FAILED",
                    PythonWorkerTransport.safeMessage(startFailure),
                    ""));
            return new PythonHostManager.Execution(executionId, future, () -> false);
        }

        final PythonSdkGatewaySession gatewaySession;
        try {
            gatewaySession = new PythonSdkGatewaySession(
                    ownerId,
                    callerContext,
                    Set.copyOf(scriptDescriptor.permissions()),
                    handles,
                    dispatcher,
                    worker.sharedMemory,
                    PythonWorkerSession.createCallbackSender(worker, ownerId),
                    PythonSdkGatewaySession.DEFAULT_UI_TIMEOUT,
                    PythonSdkGatewaySession.DEFAULT_CALLBACK_TIMEOUT,
                    worker.methodIdRemap,
                    worker.remappedMemberKeys);
        } catch (CubismPermissionException denied) {
            if (dedicatedWorker) {
                shutdownDedicatedScriptWorker(worker);
            }
            PythonWorkerTransport.closeScopeQuietly(executionScope);
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.REJECTED,
                    "SCRIPT_CALLER_PERMISSION_DENIED",
                    PythonWorkerTransport.safeMessage(denied),
                    ""));
            return new PythonHostManager.Execution(executionId, future, () -> false);
        } catch (RuntimeException failure) {
            if (dedicatedWorker) {
                shutdownDedicatedScriptWorker(worker);
            }
            PythonWorkerTransport.closeScopeQuietly(executionScope);
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.FAILED,
                    "PYTHON_SESSION_INIT_FAILED",
                    PythonWorkerTransport.safeMessage(failure),
                    ""));
            return new PythonHostManager.Execution(executionId, future, () -> false);
        }

        final long ctxHandle = gatewaySession.rootContextHandleId();
        final PythonWorkerFrameRouter.BoundGatewaySession boundSession =
                new PythonWorkerFrameRouter.BoundGatewaySession(worker, gatewaySession);
        sessionsByOwner.put(ownerId, boundSession);
        sessionsByContextHandle.put(ctxHandle, gatewaySession);
        executionScope.register(() -> {
            sessionsByOwner.remove(ownerId, boundSession);
            sessionsByContextHandle.remove(ctxHandle);
            gatewaySession.close();
        });

        final ActiveExecution active = new ActiveExecution(executionId, ownerId, executionScope, future, worker);
        executions.put(executionId.value(), active);
        final CompletableFuture<PythonHostManager.TransportResult> completion = future.whenComplete((res, err) -> {
            executions.remove(executionId.value());
            PythonWorkerTransport.closeScopeQuietly(executionScope);
            if (dedicatedWorker) {
                shutdownDedicatedScriptWorker(worker);
            }
        });

        final Map<String, Object> runFrame = new LinkedHashMap<>();
        runFrame.put("t", "RUN");
        runFrame.put("execId", executionId.value());
        runFrame.put("owner", ownerId);
        runFrame.put("scriptId", scriptDescriptor.id().value());
        runFrame.put("src", source);
        runFrame.put("path", sourcePath != null ? sourcePath.toString() : "");
        runFrame.put("ctx", ctxHandle);
        runFrame.put("args", Map.copyOf(arguments));
        runFrame.put("perms", List.copyOf(scriptDescriptor.permissions()));

        try {
            worker.sendFrame(runFrame);
        } catch (IOException sendError) {
            future.complete(new PythonHostManager.TransportResult(
                    PythonHostManager.Status.FAILED,
                    "PYTHON_TRANSPORT_FAILED",
                    PythonWorkerTransport.safeMessage(sendError),
                    ""));
        }

        return new PythonHostManager.Execution(executionId, completion, () -> cancelExecution(executionId));
    }

    private boolean cancelExecution(final ScriptExecutionId id) {
        final ActiveExecution active = executions.remove(id.value());
        if (active == null) {
            return false;
        }
        final boolean completed = active.future()
                .complete(new PythonHostManager.TransportResult(
                        PythonHostManager.Status.CANCELLED,
                        "SCRIPT_CANCELLED",
                        "Python script execution was cancelled.",
                        ""));
        PythonWorkerTransport.closeScopeQuietly(active.scope());
        if (completed) {
            final PendingCancel pending = new PendingCancel(active.worker());
            pendingCancels.put(id.value(), pending);
            boolean signalSent = false;
            if (active.worker().isAlive()) {
                try {
                    active.worker().sendFrame(Map.of("t", "CANCEL", "execId", id.value()));
                    signalSent = true;
                } catch (IOException ignored) {
                    signalSent = false;
                }
            }
            if (!signalSent) {
                if (pendingCancels.remove(id.value(), pending)) {
                    pending.cancelTimer();
                    restartWorkerIfIdle(active.worker());
                }
            } else {
                scheduleCancelFallback(id.value(), pending);
            }
        }
        return completed;
    }

    private void scheduleCancelFallback(final String execId, final PendingCancel pending) {
        final RuntimeScheduler scheduler = cancelScheduler();
        if (scheduler == null) {
            if (pendingCancels.remove(execId, pending)) {
                pending.cancelTimer();
                if (!hasActiveExecutionsOnWorker(pending.worker())) {
                    restartWorkerIfIdle(pending.worker());
                }
            }
            return;
        }
        final RuntimeTimerSubmission submission = scheduler.scheduleDeadline(Duration.ofMillis(CANCEL_GRACE_MS), () -> {
            if (pendingCancels.remove(execId, pending)) {
                if (hasActiveExecutionsOnWorker(pending.worker())) {
                    diagnostics.accept("PYTHON_CANCEL_STILL_RUNNING: execId="
                            + execId
                            + " did not terminate within "
                            + CANCEL_GRACE_MS
                            + "ms while sibling sessions remain active");
                } else {
                    restartWorkerIfIdle(pending.worker());
                }
            }
        });
        if (submission.accepted()) {
            pending.bind(submission.handle());
        } else if (pendingCancels.remove(execId, pending)) {
            if (!hasActiveExecutionsOnWorker(pending.worker())) {
                restartWorkerIfIdle(pending.worker());
            }
        }
    }

    private RuntimeScheduler cancelScheduler() {
        if (closed.get()) {
            return null;
        }
        if (externalScheduler != null) {
            return externalScheduler;
        }
        RuntimeScheduler scheduler = fallbackScheduler;
        if (scheduler != null) {
            return scheduler;
        }
        synchronized (schedulerLock) {
            if (closed.get()) {
                return null;
            }
            scheduler = fallbackScheduler;
            if (scheduler == null) {
                final Consumer<PluginWorkBudgetEvent> sink = ignored -> {};
                scheduler = new RuntimeScheduler(
                        new DefaultWorkBudgetPolicy(),
                        new PluginWorkExecutorRegistry(5_000L, 1, 16, sink, Clock.systemUTC()),
                        sink);
                fallbackScheduler = scheduler;
            }
            return scheduler;
        }
    }

    void shutdownFallbackScheduler() {
        final RuntimeScheduler ownedScheduler;
        synchronized (schedulerLock) {
            ownedScheduler = fallbackScheduler;
            fallbackScheduler = null;
        }
        if (ownedScheduler != null) {
            ownedScheduler.shutdown();
        }
    }

    void closeAllWorkersAndState(
            final Map<Long, PythonWorkerFrameRouter.PendingLifecycleCall> pendingLifecycleCalls,
            final Map<Long, PythonWorkerSession.PendingCallback> pendingCallbacks,
            final Map<String, PythonHostManager.PluginSession> pluginSessionsByKey,
            final java.util.concurrent.ExecutorService writerLane) {
        final PythonHostManager.WorkerSession worker = detachActiveWorker();
        if (worker != null) {
            sendShutdownAndClose(worker);
        }
        final List<PythonHostManager.WorkerSession> activeDedicatedScripts =
                new java.util.ArrayList<>(dedicatedScriptWorkers);
        dedicatedScriptWorkers.clear();
        for (PythonHostManager.WorkerSession dedicated : activeDedicatedScripts) {
            sendShutdownAndClose(dedicated);
        }
        final List<PythonHostManager.PluginSession> activePluginSessions =
                new java.util.ArrayList<>(pluginSessionsByWorker.values());
        pluginSessionsByWorker.clear();
        for (PythonHostManager.PluginSession pluginSession : activePluginSessions) {
            sendShutdownAndClose(pluginSession.worker);
            host.pluginCoordinator().cleanupPluginSessionLocal(pluginSession);
            PythonWorkerTransport.closeScopeQuietly(pluginSession.scope);
        }
        pluginSessionsByKey.clear();
        for (PythonWorkerFrameRouter.PendingLifecycleCall pending : pendingLifecycleCalls.values()) {
            pending.future().completeExceptionally(new IOException("Python script host closed."));
        }
        pendingLifecycleCalls.clear();
        for (ActiveExecution exec : executions.values()) {
            exec.future()
                    .complete(new PythonHostManager.TransportResult(
                            PythonHostManager.Status.CANCELLED,
                            "PYTHON_HOST_CLOSED",
                            "Python script host closed.",
                            ""));
            PythonWorkerTransport.closeScopeQuietly(exec.scope());
        }
        executions.clear();
        for (Map.Entry<String, PendingCancel> entry : pendingCancels.entrySet()) {
            final PendingCancel pending = entry.getValue();
            if (pendingCancels.remove(entry.getKey(), pending)) {
                pending.cancelTimer();
            }
        }
        shutdownFallbackScheduler();
        for (PythonWorkerSession.PendingCallback pending : pendingCallbacks.values()) {
            pending.future().completeExceptionally(new IOException("Python script host closed."));
        }
        pendingCallbacks.clear();
        SharedMemoryArena.sweepStaleFiles(configuration.pythonWorkspaceRoot());
        PythonWorkerTransport.sweepStaleWorkerDirectories(configuration
                .pythonWorkspaceRoot()
                .resolve(PythonWorkerTransport.WORKERS_DIR_NAME)
                .toAbsolutePath()
                .normalize());
        writerLane.shutdownNow();
    }

    private static void sendShutdownAndClose(final PythonHostManager.WorkerSession worker) {
        try {
            worker.sendFrame(Map.of("t", "SHUTDOWN"));
        } catch (IOException ignored) {
            // Ignore during shutdown
        }
        worker.closeQuietly();
    }

    void restartWorkerIfIdle(final PythonHostManager.WorkerSession worker) {
        if (hasActiveExecutionsOnWorker(worker) || pluginSessionsByWorker.containsKey(worker)) {
            return;
        }
        synchronized (activeWorkerLock) {
            if (activeWorker == worker) {
                activeWorker.closeQuietly();
                activeWorker = null;
            }
        }
    }

    void clearActiveWorkerIfSame(final PythonHostManager.WorkerSession worker) {
        synchronized (activeWorkerLock) {
            if (activeWorker == worker) {
                activeWorker = null;
            }
        }
    }

    PythonHostManager.WorkerSession detachActiveWorker() {
        synchronized (activeWorkerLock) {
            final PythonHostManager.WorkerSession worker = activeWorker;
            activeWorker = null;
            return worker;
        }
    }

    boolean activeWorkerHasMethodIdRemap() {
        synchronized (activeWorkerLock) {
            return activeWorker != null && activeWorker.methodIdRemap != null;
        }
    }

    boolean hasActiveExecutionsOnWorker(final PythonHostManager.WorkerSession worker) {
        for (ActiveExecution exec : executions.values()) {
            if (exec.worker() == worker) {
                return true;
            }
        }
        return false;
    }

    void resetSharedMemoryIfFullyIdle(final PythonHostManager.WorkerSession worker) {
        if (!hasActiveExecutionsOnWorker(worker)
                && !hasPendingCancelsOnWorker(worker)
                && !pluginSessionsByWorker.containsKey(worker)
                && worker.activeRpcCalls.get() == 0) {
            worker.resetSharedMemoryQuietly();
        }
    }

    private boolean hasPendingCancelsOnWorker(final PythonHostManager.WorkerSession worker) {
        for (PendingCancel pending : pendingCancels.values()) {
            if (pending.worker() == worker) {
                return true;
            }
        }
        return false;
    }

    private PythonHostManager.WorkerSession ensureWorkerStarted() throws IOException {
        synchronized (activeWorkerLock) {
            if (closed.get()) {
                throw new IOException("Python host manager is closed");
            }
            if (activeWorker != null && activeWorker.isAlive()) {
                return activeWorker;
            }
            if (activeWorker != null) {
                activeWorker.closeQuietly();
                activeWorker = null;
            }
            final PythonHostManager.WorkerSession session =
                    spawnWorker(null, PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE, null);
            activeWorker = session;
            return session;
        }
    }

    private void shutdownDedicatedScriptWorker(final PythonHostManager.WorkerSession worker) {
        dedicatedScriptWorkers.remove(worker);
        try {
            if (worker.isAlive()) {
                worker.sendFrame(Map.of("t", "SHUTDOWN"));
            }
        } catch (IOException ignored) {
            // Best-effort graceful exit before forcible cleanup
        }
        worker.closeQuietly();
    }

    PythonHostManager.WorkerSession spawnWorker(
            final Path vendorDir,
            final PythonWorkerSandbox.SandboxPolicy sandboxPolicy,
            final PythonVersionSpec requiresPython)
            throws IOException {
        if (closed.get()) {
            throw new IOException("Python host manager is closed");
        }
        final Path sdkDir = transport.ensureSdkMaterialized();
        final Path sharedRoot = configuration.pythonWorkspaceRoot();
        final Path workersRoot = sharedRoot
                .resolve(PythonWorkerTransport.WORKERS_DIR_NAME)
                .toAbsolutePath()
                .normalize();
        final Path profilesDir = sharedRoot
                .resolve(PythonWorkerTransport.SANDBOX_PROFILES_DIR_NAME)
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(workersRoot);
        PythonWorkerTransport.sweepStaleWorkerDirectories(workersRoot);
        SharedMemoryArena.sweepStaleFiles(sharedRoot);

        final Path workerDir = workersRoot
                .resolve(PythonWorkerTransport.WORKER_DIR_PREFIX + UUID.randomUUID())
                .toAbsolutePath()
                .normalize();
        PythonWorkerTransport.createOwnerOnlyDirectory(workerDir);

        final byte[] tokenBytes = new byte[AUTH_TOKEN_BYTES];
        secureRandom.nextBytes(tokenBytes);
        final String authToken = HexFormat.of().formatHex(tokenBytes);

        PythonWorkerTransport.BoundListener listener = null;
        SharedMemoryArena shm = null;
        final PythonHostManager.StderrTailBuffer stderrTail =
                new PythonHostManager.StderrTailBuffer(STDERR_TAIL_MAX_LINES, STDERR_LINE_MAX_CHARS);
        Process process = null;
        SocketChannel channel = null;
        Path seatbeltProfile = null;
        WindowsWorkerJobHost.Session windowsJob = null;
        try {
            listener = PythonWorkerTransport.openListener(workerDir);
            shm = SharedMemoryArena.open(workerDir, SharedMemoryArena.DEFAULT_CAPACITY_BYTES);
            PythonWorkerTransport.restrictOwnerOnlyFile(shm.path());

            final Path pythonBin = configuration.pythonExecutable().orElseThrow();
            final PythonWorkerSandbox.PreparedLaunch launch = PythonWorkerSandbox.prepare(
                    pythonBin,
                    workerDir,
                    sdkDir,
                    listener.unixSocketDir(),
                    workersRoot,
                    profilesDir,
                    listener.endpointUri(),
                    configuration.sandboxFailClosed(),
                    sandboxPolicy,
                    diagnostics);
            seatbeltProfile = launch.seatbeltProfile();
            final ProcessBuilder pb = new ProcessBuilder(launch.command());
            pb.directory(workerDir.toFile());
            pb.environment().remove("PYTHONHOME");
            pb.environment().put(ENV_AUTH_TOKEN, authToken);
            pb.environment().putAll(launch.environment());
            final String existingPyPath = pb.environment().get("PYTHONPATH");
            final StringBuilder pyPath = new StringBuilder(sdkDir.toString());
            if (vendorDir != null) {
                pyPath.append(java.io.File.pathSeparator).append(vendorDir);
            }
            if (existingPyPath != null && !existingPyPath.isBlank()) {
                pyPath.append(java.io.File.pathSeparator).append(existingPyPath);
            }
            pb.environment().put("PYTHONPATH", pyPath.toString());
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            pb.environment().put("PYTHONDONTWRITEBYTECODE", "1");
            process = pb.start();
            PythonWorkerSandbox.registerProfileCleanupOnExit(process, seatbeltProfile);
            final boolean restrictChildProcesses = sandboxPolicy == null || !sandboxPolicy.allowProcessRun();
            windowsJob = WindowsWorkerJobHost.attachIfWindows(pythonBin, process, restrictChildProcesses, diagnostics);

            final Process startedProcess = process;
            final long genId = generationCounter.getAndIncrement();
            final Thread stderrThread = PythonWorkerTransport.drainStderrAsync(startedProcess, genId, stderrTail);

            channel = PythonWorkerTransport.acceptWithTimeout(
                    listener.serverChannel(), startedProcess, configuration.startupTimeout(), stderrTail);
            listener.closeServerOnly();

            final InputStream in =
                    new BufferedInputStream(new PythonWorkerTransport.FullDuplexChannelInputStream(channel));
            final OutputStream out =
                    new BufferedOutputStream(new PythonWorkerTransport.FullDuplexChannelOutputStream(channel));

            final Object helloRaw =
                    PythonWorkerHandshake.readHandshakeWithTimeout(in, configuration.startupTimeout(), "HELLO");
            final PythonHostManager.HelloHandshakeResult handshake = PythonWorkerHandshake.validateHelloHandshake(
                    helloRaw,
                    authToken,
                    launch,
                    configuration.sandboxFailClosed(),
                    diagnostics,
                    requiresPython,
                    dispatcher.tableHash());

            int[] methodIdRemap = null;
            String[] remappedMemberKeys = null;
            if (handshake.negotiatedProtocolVersion() >= PythonHostManager.PROTOCOL_VERSION_HELLO_ACK) {
                MessagePackCodec.writeFrame(out, PythonHostManager.buildHelloAckFrame(handshake));
                if (handshake.tableSyncRequired()) {
                    final Object syncRaw = PythonWorkerHandshake.readHandshakeWithTimeout(
                            in, configuration.startupTimeout(), "SYNC_TABLE");
                    final PythonHostManager.MethodIdRemap remap =
                            PythonWorkerHandshake.buildMethodIdRemap(syncRaw, dispatcher);
                    methodIdRemap = remap.hostMethodIds();
                    remappedMemberKeys = remap.workerMemberKeys();
                }
            }

            final PythonHostManager.WorkerSession session = host
            .new WorkerSession(
                    genId,
                    startedProcess,
                    channel,
                    in,
                    out,
                    shm,
                    workerDir,
                    listener.unixSocketFile(),
                    listener.unixSocketDir(),
                    seatbeltProfile,
                    windowsJob,
                    stderrTail,
                    stderrThread,
                    handshake.osConfined(),
                    handshake.osBackend(),
                    methodIdRemap,
                    remappedMemberKeys);
            host.frameRouter().startReaderLoop(session);
            return session;
        } catch (IOException | RuntimeException failure) {
            if (listener != null) {
                listener.closeAll();
            }
            if (channel != null) {
                try {
                    channel.close();
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
            if (windowsJob != null) {
                windowsJob.close();
            }
            if (process != null) {
                PythonWorkerTransport.destroyProcessTree(process);
            }
            if (shm != null) {
                try {
                    shm.close();
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
            PythonWorkerSandbox.deleteProfileQuietly(seatbeltProfile);
            PythonWorkerTransport.deleteDirectoryAfterProcessExit(process, workerDir);
            throw failure instanceof IOException io ? io : new IOException("Failed to start Python worker", failure);
        }
    }
}
