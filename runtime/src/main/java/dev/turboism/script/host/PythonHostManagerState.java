package dev.turboism.script.host;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Package-private collaborator owning the assembled shared state and coordinator graph for
 * {@link PythonHostManager}.
 */
final class PythonHostManagerState {

    private static final int CALLBACK_QUEUE_CAPACITY = 256;
    static final Duration PLUGIN_LIFECYCLE_TIMEOUT = Duration.ofSeconds(30);

    final ObjectHandleRegistry handles = new ObjectHandleRegistry();
    final Map<String, PythonScriptExecutionCoordinator.ActiveExecution> executions = new ConcurrentHashMap<>();
    final Map<String, PythonScriptExecutionCoordinator.PendingCancel> pendingCancels = new ConcurrentHashMap<>();
    final Map<Long, PythonWorkerFrameRouter.PendingLifecycleCall> pendingLifecycleCalls = new ConcurrentHashMap<>();
    final AtomicLong lifecycleReqCounter = new AtomicLong(1L);
    final Map<Long, PythonWorkerSession.PendingCallback> pendingCallbacks = new ConcurrentHashMap<>();
    final AtomicLong callbackReqCounter = new AtomicLong(1L);
    final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle = new ConcurrentHashMap<>();
    final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner = new ConcurrentHashMap<>();
    final Map<String, PythonHostManager.PluginSession> pluginSessionsByKey = new ConcurrentHashMap<>();
    final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker =
            new ConcurrentHashMap<>();
    final Set<PythonHostManager.WorkerSession> dedicatedScriptWorkers = ConcurrentHashMap.newKeySet();
    final ExecutorService writerLane = RuntimeThreads.fixedLane(
            1,
            CALLBACK_QUEUE_CAPACITY,
            RuntimeThreads.daemonThreads(RuntimeThreads.THREAD_NAME_PREFIX + "-python-sdk-writer"));
    final AtomicLong generationCounter = new AtomicLong(1L);
    final AtomicBoolean closed = new AtomicBoolean(false);
    final Consumer<String> diagnostics;
    final PythonWorkerTransport transport;
    final PythonWorkerFrameRouter frameRouter;
    final PythonPluginSessionCoordinator pluginCoordinator;
    final PythonScriptExecutionCoordinator scriptCoordinator;

    PythonHostManagerState(
            final PythonHostManager owner,
            final PythonHostConfiguration configuration,
            final SdkDispatchTable dispatcher,
            final Consumer<String> diagnostics,
            final RuntimeScheduler scheduler) {
        this.diagnostics = diagnostics;
        this.transport = new PythonWorkerTransport(configuration);
        this.frameRouter = new PythonWorkerFrameRouter(
                owner,
                handles,
                diagnostics,
                closed,
                executions,
                pendingCancels,
                pendingLifecycleCalls,
                pendingCallbacks,
                sessionsByOwner,
                pluginSessionsByWorker,
                dedicatedScriptWorkers);
        this.pluginCoordinator = new PythonPluginSessionCoordinator(
                owner,
                configuration,
                dispatcher,
                handles,
                closed,
                PLUGIN_LIFECYCLE_TIMEOUT,
                lifecycleReqCounter,
                pendingLifecycleCalls,
                sessionsByContextHandle,
                sessionsByOwner,
                pluginSessionsByKey,
                pluginSessionsByWorker);
        this.scriptCoordinator = new PythonScriptExecutionCoordinator(
                owner,
                configuration,
                dispatcher,
                diagnostics,
                scheduler,
                handles,
                transport,
                closed,
                generationCounter,
                executions,
                pendingCancels,
                sessionsByContextHandle,
                sessionsByOwner,
                pluginSessionsByWorker,
                dedicatedScriptWorkers);
    }

    static Map<String, Object> buildHelloAckFrame(final PythonHostManager.HelloHandshakeResult handshake) {
        final Map<String, Object> helloAck = new LinkedHashMap<>(8);
        helloAck.put("t", "HELLO_ACK");
        helloAck.put("v", handshake.negotiatedProtocolVersion());
        helloAck.put("syncRequired", handshake.tableSyncRequired());
        helloAck.put("capabilities", PythonHostManager.HOST_CAPABILITIES);
        return helloAck;
    }

    static void validateDiscoveredSubscriber(
            final String eventType,
            final String customProviderId,
            final String customEventId,
            final String canonicalSignature) {
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        if ((customProviderId == null) != (customEventId == null)) {
            throw new IllegalArgumentException("customProviderId and customEventId must both be set or both be null");
        }
        if (canonicalSignature == null || canonicalSignature.isBlank()) {
            throw new IllegalArgumentException("canonicalSignature must not be blank");
        }
    }

    void closeAll() {
        scriptCoordinator.closeAllWorkersAndState(
                pendingLifecycleCalls, pendingCallbacks, pluginSessionsByKey, writerLane);
    }
}
