package dev.turboism.script.host;

import dev.turboism.core.event.EventSubscriberDescriptor;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.home.AnchoredDirectoryTree;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dedicated-worker full-lifecycle Python plugin coordinator: load, init, enable, disable,
 * shutdown, standalone {@code @subscribe_event} registration, plugin write-root materialization,
 * and lifecycle RPC round-trips for {@link PythonHostManager}.
 */
final class PythonPluginSessionCoordinator {

    private final PythonHostManager host;
    private final PythonHostConfiguration configuration;
    private final SdkDispatchTable dispatcher;
    private final ObjectHandleRegistry handles;
    private final AtomicBoolean closed;
    private final Duration pluginLifecycleTimeout;
    private final AtomicLong lifecycleReqCounter;
    private final Map<Long, PythonWorkerFrameRouter.PendingLifecycleCall> pendingLifecycleCalls;
    private final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle;
    private final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner;
    private final Map<String, PythonHostManager.PluginSession> pluginSessionsByKey;
    private final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker;

    PythonPluginSessionCoordinator(
            final PythonHostManager host,
            final PythonHostConfiguration configuration,
            final SdkDispatchTable dispatcher,
            final ObjectHandleRegistry handles,
            final AtomicBoolean closed,
            final Duration pluginLifecycleTimeout,
            final AtomicLong lifecycleReqCounter,
            final Map<Long, PythonWorkerFrameRouter.PendingLifecycleCall> pendingLifecycleCalls,
            final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle,
            final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner,
            final Map<String, PythonHostManager.PluginSession> pluginSessionsByKey,
            final Map<PythonHostManager.WorkerSession, PythonHostManager.PluginSession> pluginSessionsByWorker) {
        this.host = host;
        this.configuration = configuration;
        this.dispatcher = dispatcher;
        this.handles = handles;
        this.closed = closed;
        this.pluginLifecycleTimeout = pluginLifecycleTimeout;
        this.lifecycleReqCounter = lifecycleReqCounter;
        this.pendingLifecycleCalls = pendingLifecycleCalls;
        this.sessionsByContextHandle = sessionsByContextHandle;
        this.sessionsByOwner = sessionsByOwner;
        this.pluginSessionsByKey = pluginSessionsByKey;
        this.pluginSessionsByWorker = pluginSessionsByWorker;
    }

    PythonHostManager.PluginSession initPlugin(
            final String pluginId,
            final Path entryPath,
            final String entrySymbol,
            final Set<String> permissions,
            final PluginContext pluginContext,
            final DisposableScope pluginScope,
            final Path vendorDir,
            final String requiresPython,
            final PluginDescriptor descriptor)
            throws Exception {
        final PythonHostManager.PluginSession session = loadPlugin(
                pluginId,
                entryPath,
                entrySymbol,
                permissions,
                pluginContext,
                pluginScope,
                vendorDir,
                requiresPython,
                descriptor);
        session.markStandaloneManaged(pluginContext);
        try {
            registerStandaloneEventSubscribers(session, pluginContext);
            runPluginInit(session);
            return session;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            session.closeStandaloneEventRegistrations();
            pluginSessionsByWorker.remove(session.worker, session);
            cleanupPluginSessionLocal(session);
            session.worker.closeQuietly();
            throw failure;
        }
    }

    PythonHostManager.PluginSession loadPlugin(
            final String pluginId,
            final Path entryPath,
            final String entrySymbol,
            final Set<String> permissions,
            final PluginContext pluginContext,
            final DisposableScope pluginScope,
            final Path vendorDir,
            final String requiresPython,
            final PluginDescriptor descriptor)
            throws Exception {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(entryPath, "entryPath");
        Objects.requireNonNull(permissions, "permissions");
        Objects.requireNonNull(pluginContext, "pluginContext");
        Objects.requireNonNull(pluginScope, "pluginScope");

        if (closed.get()) {
            throw new IllegalStateException("Python plugin host is closed");
        }
        if (!configuration.enabled()) {
            throw new IllegalStateException(
                    "Python runtime is not configured. Install Python 3.10+ or set -Dturboism.python.executable.");
        }

        final PythonVersionSpec parsedRequiresPython =
                requiresPython != null && !requiresPython.isBlank() ? PythonVersionSpec.parse(requiresPython) : null;
        final Path normalizedVendorDir =
                vendorDir != null ? vendorDir.toAbsolutePath().normalize() : null;
        final Path pluginInstallDir = entryPath.toAbsolutePath().normalize().getParent();
        final List<Path> pluginWriteRoots = collectAndMaterializePluginWriteRoots(pluginContext.paths());
        final List<Path> readOnlyProtectedRoots = collectReadOnlyProtectedRoots(pluginInstallDir, normalizedVendorDir);
        final String pluginKey = pluginId + ":" + UUID.randomUUID();
        final String ownerId = "plugin:" + pluginKey;
        handles.openBucket(ownerId, pluginScope);

        final PythonWorkerSandbox.SandboxPolicy sandboxPolicy =
                new PythonWorkerSandbox.SandboxPolicy(permissions, pluginWriteRoots, readOnlyProtectedRoots);
        final PythonHostManager.WorkerSession worker;
        try {
            worker = host.scriptCoordinator().spawnWorker(normalizedVendorDir, sandboxPolicy, parsedRequiresPython);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            handles.releaseOwner(ownerId);
            throw failure;
        }
        final PythonSdkGatewaySession gatewaySession;
        try {
            gatewaySession = new PythonSdkGatewaySession(
                    ownerId,
                    pluginContext,
                    Set.copyOf(permissions),
                    handles,
                    dispatcher,
                    worker.sharedMemory,
                    PythonWorkerSession.createCallbackSender(worker, ownerId),
                    PythonSdkGatewaySession.DEFAULT_UI_TIMEOUT,
                    PythonSdkGatewaySession.DEFAULT_CALLBACK_TIMEOUT,
                    worker.methodIdRemap,
                    worker.remappedMemberKeys,
                    descriptor);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            worker.closeQuietly();
            handles.releaseOwner(ownerId);
            throw failure;
        }

        final long ctxHandle = gatewaySession.rootContextHandleId();
        final PythonHostManager.PluginSession session = new PythonHostManager.PluginSession(
                pluginId, pluginKey, ownerId, ctxHandle, worker, pluginScope, gatewaySession);
        sessionsByOwner.put(ownerId, new PythonWorkerFrameRouter.BoundGatewaySession(worker, gatewaySession));
        sessionsByContextHandle.put(ctxHandle, gatewaySession);
        pluginSessionsByKey.put(pluginKey, session);
        pluginSessionsByWorker.put(worker, session);
        try {
            pluginScope.register(() -> cleanupPluginSessionLocal(session));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pluginSessionsByWorker.remove(worker, session);
            cleanupPluginSessionLocal(session);
            worker.closeQuietly();
            throw failure;
        }

        final Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("t", "PL_LOAD");
        frame.put("pluginKey", pluginKey);
        frame.put("owner", ownerId);
        frame.put("path", entryPath.toAbsolutePath().normalize().toString());
        frame.put("symbol", entrySymbol != null ? entrySymbol : "");
        frame.put("ctx", ctxHandle);
        if (normalizedVendorDir != null) {
            frame.put("vendorDir", normalizedVendorDir.toString());
        }
        frame.put("perms", List.copyOf(permissions));
        try {
            final Map<?, ?> loadResponse = sendLifecycleCall(worker, frame);
            session.declaredHookCallbacks = parseDeclaredHooks(loadResponse);
            session.subscribedEventTypes = parseSubscribedEvents(loadResponse);
            session.eventSubscribers = parseEventSubscribers(loadResponse);
            return session;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pluginSessionsByWorker.remove(worker, session);
            cleanupPluginSessionLocal(session);
            worker.closeQuietly();
            throw failure;
        }
    }

    void runPluginInit(final PythonHostManager.PluginSession session) throws Exception {
        Objects.requireNonNull(session, "session");
        final Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("t", "PL_RUN_INIT");
        frame.put("pluginKey", session.pluginKey);
        final Map<?, ?> initResponse = sendLifecycleCall(session.worker, frame);
        if (initResponse != null && initResponse.containsKey("hooks")) {
            session.declaredHookCallbacks = parseDeclaredHooks(initResponse);
        }
        session.initialized = true;
    }

    void enablePlugin(final PythonHostManager.PluginSession session) throws Exception {
        Objects.requireNonNull(session, "session");
        session.gatewaySession().beginEnablePhase();
        final Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("t", "PL_ENABLE");
        frame.put("pluginKey", session.pluginKey);
        boolean enabled = false;
        try {
            if (session.isStandaloneManaged() && !session.hasStandaloneEventRegistrations()) {
                registerStandaloneEventSubscribers(session, session.standalonePluginContext());
            }
            sendLifecycleCall(session.worker, frame);
            enabled = true;
        } finally {
            if (!enabled) {
                if (session.isStandaloneManaged()) {
                    session.closeStandaloneEventRegistrations();
                }
                session.gatewaySession().closeEnablePhaseRegistrations();
                session.worker.sendReleasePhaseCallbacks(session.ownerId, PythonHostManager.CALLBACK_PHASE_ENABLE);
            }
        }
    }

    void disablePlugin(final PythonHostManager.PluginSession session) throws Exception {
        Objects.requireNonNull(session, "session");
        session.closeStandaloneEventRegistrations();
        if (!session.worker.isAlive()) {
            pluginSessionsByWorker.remove(session.worker, session);
            cleanupPluginSessionLocal(session);
            session.worker.closeQuietly();
            return;
        }
        final Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("t", "PL_DISABLE");
        frame.put("pluginKey", session.pluginKey);
        try {
            sendLifecycleCall(session.worker, frame);
        } finally {
            session.gatewaySession().closeEnablePhaseRegistrations();
            session.worker.sendReleasePhaseCallbacks(session.ownerId, PythonHostManager.CALLBACK_PHASE_ENABLE);
        }
    }

    void shutdownPlugin(final PythonHostManager.PluginSession session) throws Exception {
        Objects.requireNonNull(session, "session");
        pluginSessionsByWorker.remove(session.worker, session);
        if (!session.worker.isAlive()) {
            cleanupPluginSessionLocal(session);
            session.worker.closeQuietly();
            return;
        }
        try {
            final Map<String, Object> frame = new LinkedHashMap<>();
            frame.put("t", "PL_SHUTDOWN");
            frame.put("pluginKey", session.pluginKey);
            sendLifecycleCall(session.worker, frame);
            try {
                session.worker.sendFrame(Map.of("t", "SHUTDOWN"));
            } catch (IOException ignored) {
                // Best-effort graceful exit before forcible cleanup
            }
        } finally {
            session.worker.closeQuietly();
            cleanupPluginSessionLocal(session);
        }
    }

    void cleanupPluginSessionLocal(final PythonHostManager.PluginSession session) {
        if (!session.localCleanedUp.compareAndSet(false, true)) {
            return;
        }
        session.closeStandaloneEventRegistrations();
        pluginSessionsByKey.remove(session.pluginKey, session);
        pluginSessionsByWorker.remove(session.worker, session);
        sessionsByOwner.remove(session.ownerId);
        sessionsByContextHandle.remove(session.ctxHandle);
        session.gatewaySession.close();
        handles.releaseOwner(session.ownerId);
    }

    private Map<?, ?> sendLifecycleCall(final PythonHostManager.WorkerSession worker, final Map<String, Object> frame)
            throws Exception {
        final long reqId = lifecycleReqCounter.getAndIncrement();
        frame.put("id", reqId);
        final CompletableFuture<Map<?, ?>> future = new CompletableFuture<>();
        final PythonWorkerFrameRouter.PendingLifecycleCall pending =
                new PythonWorkerFrameRouter.PendingLifecycleCall(worker, future);
        pendingLifecycleCalls.put(reqId, pending);
        try {
            worker.sendFrame(frame);
            return future.get(pluginLifecycleTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw new IllegalStateException("Python plugin lifecycle call failed", cause);
        } finally {
            pendingLifecycleCalls.remove(reqId, pending);
        }
    }

    static void registerStandaloneEventSubscribers(
            final PythonHostManager.PluginSession session, final PluginContext pluginContext) throws Exception {
        final List<PythonHostManager.DiscoveredEventSubscriber> subscribers = session.eventSubscribers();
        if (subscribers.isEmpty()) {
            return;
        }
        final EventBus rawEventBus = pluginContext.eventBus();
        if (rawEventBus == null) {
            return;
        }
        final EventBus eventBus = PythonSdkGatewaySession.asRemoteAsyncEventBus(rawEventBus);
        final PluginEventBus pluginEventBus = PythonSdkGatewaySession.unwrapPluginEventBus(eventBus);
        final List<Registration> registrations = new ArrayList<>(subscribers.size());
        try {
            for (int methodOrdinal = 0; methodOrdinal < subscribers.size(); methodOrdinal++) {
                final PythonHostManager.DiscoveredEventSubscriber sub = subscribers.get(methodOrdinal);
                final EventThreadAffinity affinity =
                        PythonSdkGatewaySession.requirePythonThreadAffinity(sub.threadAffinity());
                final String signature = sub.canonicalSignature() != null
                                && !sub.canonicalSignature().isBlank()
                        ? sub.canonicalSignature()
                        : "python#subscriber_" + methodOrdinal;
                if (sub.isCustomEvent()) {
                    if (pluginEventBus != null) {
                        final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridgedCustom(
                                session,
                                sub.customProviderId(),
                                sub.customEventId(),
                                sub.priority(),
                                affinity,
                                0,
                                methodOrdinal,
                                signature,
                                sub.failureBoundary(),
                                sub.noFailureInterception(),
                                event -> invokeStandaloneSubscriber(session, sub, event));
                        registrations.add(pluginEventBus.asRemoteAsync().registerDescriptor(descriptor));
                    } else {
                        registrations.add(eventBus.subscribeCustom(
                                sub.customProviderId(),
                                sub.customEventId(),
                                sub.priority(),
                                affinity,
                                event -> invokeStandaloneSubscriber(session, sub, event)));
                    }
                } else {
                    final Class<?> rawType =
                            HostClassCache.load(EventBus.class.getClassLoader(), sub.eventType(), false);
                    if (!EventBus.TurboismEvent.class.isAssignableFrom(rawType)) {
                        throw new IllegalArgumentException(
                                "Python @subscribe_event target must implement TurboismEvent: " + sub.eventType());
                    }
                    final Class<? extends EventBus.TurboismEvent> eventType =
                            rawType.asSubclass(EventBus.TurboismEvent.class);
                    registrations.add(subscribeStandaloneTyped(
                            eventBus, pluginEventBus, eventType, affinity, session, sub, methodOrdinal, signature));
                }
            }
            session.setStandaloneEventRegistrations(registrations);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            for (int i = registrations.size() - 1; i >= 0; i--) {
                try {
                    registrations.get(i).close();
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
            throw failure;
        }
    }

    private static <T extends EventBus.TurboismEvent> Registration subscribeStandaloneTyped(
            final EventBus eventBus,
            final PluginEventBus pluginEventBus,
            final Class<T> eventType,
            final EventThreadAffinity threadAffinity,
            final PythonHostManager.PluginSession session,
            final PythonHostManager.DiscoveredEventSubscriber sub,
            final int methodOrdinal,
            final String signature) {
        if (pluginEventBus != null) {
            final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridged(
                    session,
                    eventType,
                    sub.priority(),
                    threadAffinity,
                    0,
                    methodOrdinal,
                    signature,
                    sub.failureBoundary(),
                    sub.noFailureInterception(),
                    event -> invokeStandaloneSubscriber(session, sub, event));
            return pluginEventBus.asRemoteAsync().registerDescriptor(descriptor);
        }
        return eventBus.subscribe(
                eventType, sub.priority(), threadAffinity, event -> invokeStandaloneSubscriber(session, sub, event));
    }

    private static void invokeStandaloneSubscriber(
            final PythonHostManager.PluginSession session,
            final PythonHostManager.DiscoveredEventSubscriber sub,
            final EventBus.TurboismEvent event) {
        try {
            session.gatewaySession().invokeEventSubscriberCallback(sub.callbackId(), sub.canonicalSignature(), event);
        } catch (RuntimeException runtimeFailure) {
            throw runtimeFailure;
        } catch (Exception failure) {
            throw new IllegalStateException("Python event subscriber failed: " + sub.canonicalSignature(), failure);
        }
    }

    private static List<Path> collectAndMaterializePluginWriteRoots(final PluginPaths pluginPaths) throws IOException {
        if (pluginPaths == null) {
            return List.of();
        }
        final LinkedHashSet<Path> requested = new LinkedHashSet<>();
        addIfNonNull(requested, pluginPaths.configDir());
        addIfNonNull(requested, pluginPaths.dataDir());
        addIfNonNull(requested, pluginPaths.cacheDir());
        addIfNonNull(requested, pluginPaths.stateDir());
        if (requested.isEmpty()) {
            return List.of();
        }
        final LinkedHashSet<Path> materialized = new LinkedHashSet<>(requested.size() * 2);
        for (Path dir : requested) {
            materialized.add(materializePluginWriteRoot(dir));
        }
        return List.copyOf(materialized);
    }

    private static void addIfNonNull(final LinkedHashSet<Path> target, final Path path) {
        if (path != null) {
            target.add(path.toAbsolutePath().normalize());
        }
    }

    private static Path materializePluginWriteRoot(final Path rawDir) throws IOException {
        final Path normalized = rawDir.toAbsolutePath().normalize();
        final Deque<Path> missingSegments = new ArrayDeque<>();
        Path cursor = normalized;
        while (cursor != null && !Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
            final Path name = cursor.getFileName();
            if (name == null) {
                throw new IOException("Plugin storage directory has no existing ancestor: " + normalized);
            }
            missingSegments.addFirst(name);
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            throw new IOException("Plugin storage directory has no existing ancestor: " + normalized);
        }
        Path current = AnchoredDirectoryTree.anchor(cursor);
        if (missingSegments.isEmpty()) {
            AnchoredDirectoryTree.materialize(current);
            return current;
        }
        for (Path segment : missingSegments) {
            current = current.resolve(segment).normalize();
            AnchoredDirectoryTree.materialize(current);
        }
        return current;
    }

    private static List<Path> collectReadOnlyProtectedRoots(
            final Path pluginInstallDir, final Path normalizedVendorDir) {
        final LinkedHashSet<Path> roots = new LinkedHashSet<>();
        if (pluginInstallDir != null) {
            roots.add(pluginInstallDir.toAbsolutePath().normalize());
        }
        if (normalizedVendorDir != null && Files.exists(normalizedVendorDir, LinkOption.NOFOLLOW_LINKS)) {
            roots.add(normalizedVendorDir.toAbsolutePath().normalize());
        }
        return List.copyOf(roots);
    }

    private static Map<String, Integer> parseDeclaredHooks(final Map<?, ?> response) {
        if (response == null || !(response.get("hooks") instanceof Map<?, ?> rawHooks) || rawHooks.isEmpty()) {
            return Map.of();
        }
        final Map<String, Integer> hooks = new LinkedHashMap<>(rawHooks.size() * 2);
        for (Map.Entry<?, ?> entry : rawHooks.entrySet()) {
            if (entry.getKey() != null && entry.getValue() instanceof Number cid) {
                hooks.put(String.valueOf(entry.getKey()), cid.intValue());
            }
        }
        return Map.copyOf(hooks);
    }

    private static Set<String> parseSubscribedEvents(final Map<?, ?> response) {
        if (response == null
                || !(response.get("subscribedEvents") instanceof List<?> rawEvents)
                || rawEvents.isEmpty()) {
            return Set.of();
        }
        final Set<String> events = new LinkedHashSet<>(rawEvents.size() * 2);
        for (Object item : rawEvents) {
            if (item != null) {
                events.add(String.valueOf(item));
            }
        }
        return Set.copyOf(events);
    }

    private static List<PythonHostManager.DiscoveredEventSubscriber> parseEventSubscribers(final Map<?, ?> response) {
        if (response == null || !(response.get("eventSubscribers") instanceof List<?> rawList) || rawList.isEmpty()) {
            return List.of();
        }
        final List<PythonHostManager.DiscoveredEventSubscriber> parsed = new ArrayList<>(rawList.size());
        for (Object entry : rawList) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Malformed eventSubscribers entry in Python PL_LOAD response");
            }
            final String eventType = map.get("eventType") != null
                    ? String.valueOf(map.get("eventType")).trim()
                    : "";
            final String customProviderId = map.get("providerId") != null
                    ? String.valueOf(map.get("providerId")).trim()
                    : null;
            final String customEventId = map.get("eventId") != null
                    ? String.valueOf(map.get("eventId")).trim()
                    : null;
            final String normalizedProviderId =
                    customProviderId != null && !customProviderId.isEmpty() ? customProviderId : null;
            final String normalizedEventId = customEventId != null && !customEventId.isEmpty() ? customEventId : null;
            final String priorityRaw = map.get("priority") != null
                    ? String.valueOf(map.get("priority")).trim().toUpperCase(Locale.ROOT)
                    : EventPriority.NORMAL.name();
            final EventPriority priority = EventPriority.valueOf(priorityRaw);
            final String affinityRaw = map.get("threadAffinity") != null
                    ? String.valueOf(map.get("threadAffinity")).trim().toUpperCase(Locale.ROOT)
                    : EventThreadAffinity.ASYNC.name();
            final EventThreadAffinity threadAffinity = EventThreadAffinity.valueOf(affinityRaw);
            if (!(map.get("cb") instanceof Number cbNum)) {
                throw new IllegalArgumentException("Missing callback id in Python eventSubscribers entry");
            }
            final int callbackId = cbNum.intValue();
            final String canonicalSignature = map.get("signature") != null
                    ? String.valueOf(map.get("signature")).trim()
                    : "";
            final String rawBoundary = map.get("failureBoundary") != null
                    ? String.valueOf(map.get("failureBoundary")).trim()
                    : null;
            final String failureBoundary = rawBoundary != null && !rawBoundary.isEmpty() ? rawBoundary : null;
            final boolean noFailureInterception = Boolean.TRUE.equals(map.get("noFailureInterception"));
            parsed.add(new PythonHostManager.DiscoveredEventSubscriber(
                    eventType.isEmpty() ? PluginCustomEvent.class.getName() : eventType,
                    normalizedProviderId,
                    normalizedEventId,
                    priority,
                    threadAffinity,
                    callbackId,
                    canonicalSignature,
                    failureBoundary,
                    noFailureInterception));
        }
        return List.copyOf(parsed);
    }
}
