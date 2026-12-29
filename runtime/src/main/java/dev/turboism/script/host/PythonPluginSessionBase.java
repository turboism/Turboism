package dev.turboism.script.host;

import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Package-private base class holding internal state and worker inspection hooks for
 * {@link PythonHostManager.PluginSession}.
 */
abstract class PythonPluginSessionBase {

    final String pluginId;
    final String pluginKey;
    final String ownerId;
    final long ctxHandle;
    final PythonHostManager.WorkerSession worker;
    final DisposableScope scope;
    final PythonSdkGatewaySession gatewaySession;
    final AtomicBoolean localCleanedUp = new AtomicBoolean(false);
    private final StandalonePluginEventRegistrations standalone = new StandalonePluginEventRegistrations();
    volatile boolean initialized;
    volatile Map<String, Integer> declaredHookCallbacks = Map.of();
    volatile Set<String> subscribedEventTypes = Set.of();
    volatile List<PythonHostManager.DiscoveredEventSubscriber> eventSubscribers = List.of();

    PythonPluginSessionBase(
            final String pluginId,
            final String pluginKey,
            final String ownerId,
            final long ctxHandle,
            final PythonHostManager.WorkerSession worker,
            final DisposableScope scope,
            final PythonSdkGatewaySession gatewaySession) {
        this.pluginId = pluginId;
        this.pluginKey = pluginKey;
        this.ownerId = ownerId;
        this.ctxHandle = ctxHandle;
        this.worker = worker;
        this.scope = scope;
        this.gatewaySession = gatewaySession;
    }

    void markStandaloneManaged(final PluginContext pluginContext) {
        standalone.markStandaloneManaged(pluginContext);
    }

    boolean isStandaloneManaged() {
        return standalone.isStandaloneManaged();
    }

    PluginContext standalonePluginContext() {
        return standalone.standalonePluginContext();
    }

    boolean hasStandaloneEventRegistrations() {
        return standalone.hasRegistrations();
    }

    void setStandaloneEventRegistrations(final List<Registration> registrations) {
        standalone.setRegistrations(registrations);
    }

    void closeStandaloneEventRegistrations() {
        standalone.closeAll();
    }

    Process workerProcess() {
        return worker.process;
    }

    Path workerUnixSocketDir() {
        return worker.unixSocketDir;
    }

    Path workerSharedMemoryFile() {
        return worker.sharedMemory.path();
    }

    Path workerDir() {
        return worker.workerDir;
    }

    boolean isWorkerCallLaneShutdown() {
        return worker.callLane.isShutdown();
    }

    int workerCallLanePoolSize() {
        return worker.callLane.getPoolSize();
    }

    int workerCallLaneLargestPoolSize() {
        return worker.callLane.getLargestPoolSize();
    }

    boolean isWorkerOsConfined() {
        return worker.osConfined;
    }

    String workerOsSandboxBackend() {
        return worker.osSandboxBackend;
    }

    PythonHostManager.WorkerSession workerSession() {
        return worker;
    }
}
