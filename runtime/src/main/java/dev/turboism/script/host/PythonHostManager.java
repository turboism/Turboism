package dev.turboism.script.host;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptExecutionId;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Supervises the companion CPython worker process and multiplexes full-duplex MessagePack SDK
 * invocations, shared-memory arenas, reverse async callbacks, and script executions.
 *
 * <p>Uses {@code AF_UNIX} domain sockets (Windows 10/11 and Linux/macOS) with automatic fallback to
 * {@code 127.0.0.1} ephemeral loopback sockets protected by a 256-bit cryptographic one-time
 * authentication token.</p>
 */
public final class PythonHostManager implements AutoCloseable {

    /** Legacy wire protocol version preserved for backward compatibility. */
    public static final int PROTOCOL_VERSION = 2;

    /** Minimum wire protocol version accepted by this host during handshake negotiation. */
    public static final int MIN_PROTOCOL_VERSION = 2;

    /** Maximum wire protocol version supported by this host during handshake negotiation. */
    public static final int MAX_PROTOCOL_VERSION = 3;

    static final int PROTOCOL_VERSION_HELLO_ACK = 3;
    static final String CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR = "event_bus.subscribe_descriptor";
    static final List<String> HOST_CAPABILITIES = List.of(CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR);
    static final String CALLBACK_PHASE_ENABLE = "enable";

    private static final int CALLBACK_QUEUE_CAPACITY = 256;
    private static final Duration PLUGIN_LIFECYCLE_TIMEOUT = Duration.ofSeconds(30);

    private final PythonHostConfiguration configuration;
    private final ObjectHandleRegistry handles = new ObjectHandleRegistry();
    private final Map<String, PythonScriptExecutionCoordinator.ActiveExecution> executions = new ConcurrentHashMap<>();
    private final Map<String, PythonScriptExecutionCoordinator.PendingCancel> pendingCancels =
            new ConcurrentHashMap<>();
    private final Map<Long, PythonWorkerFrameRouter.PendingLifecycleCall> pendingLifecycleCalls =
            new ConcurrentHashMap<>();
    private final AtomicLong lifecycleReqCounter = new AtomicLong(1L);
    private final Map<Long, PythonWorkerSession.PendingCallback> pendingCallbacks = new ConcurrentHashMap<>();
    private final AtomicLong callbackReqCounter = new AtomicLong(1L);
    private final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle = new ConcurrentHashMap<>();
    private final Map<String, PythonWorkerFrameRouter.BoundGatewaySession> sessionsByOwner = new ConcurrentHashMap<>();
    private final Map<String, PluginSession> pluginSessionsByKey = new ConcurrentHashMap<>();
    private final Map<WorkerSession, PluginSession> pluginSessionsByWorker = new ConcurrentHashMap<>();
    private final Set<WorkerSession> dedicatedScriptWorkers = ConcurrentHashMap.newKeySet();
    private final ExecutorService writerLane = RuntimeThreads.fixedLane(
            1,
            CALLBACK_QUEUE_CAPACITY,
            RuntimeThreads.daemonThreads(RuntimeThreads.THREAD_NAME_PREFIX + "-python-sdk-writer"));
    private final AtomicLong generationCounter = new AtomicLong(1L);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Consumer<String> diagnostics;
    private final PythonWorkerTransport transport;
    private final PythonWorkerFrameRouter frameRouter;
    private final PythonPluginSessionCoordinator pluginCoordinator;
    private final PythonScriptExecutionCoordinator scriptCoordinator;

    private volatile PluginCrashListener pluginCrashListener;

    /**
     * Creates a Python host manager backed by the generated SDK dispatch table.
     *
     * @param configuration resolved Python host configuration
     * @param diagnostics diagnostic sink for non-fatal warnings
     */
    public PythonHostManager(final PythonHostConfiguration configuration, final Consumer<String> diagnostics) {
        this(configuration, GeneratedSdkDispatcher.INSTANCE, diagnostics, null);
    }

    /**
     * Creates a Python host manager backed by the generated SDK dispatch table and a shared
     * runtime scheduler for single-shot cancellation grace deadlines.
     *
     * @param configuration resolved Python host configuration
     * @param diagnostics diagnostic sink for non-fatal warnings
     * @param scheduler shared runtime scheduler for single-shot deadlines, or {@code null} to
     *     create a manager-owned fallback scheduler lazily when needed
     */
    public PythonHostManager(
            final PythonHostConfiguration configuration,
            final Consumer<String> diagnostics,
            final RuntimeScheduler scheduler) {
        this(configuration, GeneratedSdkDispatcher.INSTANCE, diagnostics, scheduler);
    }

    /**
     * Creates a Python host manager with an explicit dispatch table (used by focused unit tests).
     *
     * @param configuration resolved Python host configuration
     * @param dispatcher SDK dispatch table
     * @param diagnostics diagnostic sink
     */
    public PythonHostManager(
            final PythonHostConfiguration configuration,
            final SdkDispatchTable dispatcher,
            final Consumer<String> diagnostics) {
        this(configuration, dispatcher, diagnostics, null);
    }

    /**
     * Creates a Python host manager with an explicit dispatch table and shared runtime scheduler.
     *
     * @param configuration resolved Python host configuration
     * @param dispatcher SDK dispatch table
     * @param diagnostics diagnostic sink
     * @param scheduler shared runtime scheduler for single-shot deadlines, or {@code null} to
     *     create a manager-owned fallback scheduler lazily when needed
     */
    public PythonHostManager(
            final PythonHostConfiguration configuration,
            final SdkDispatchTable dispatcher,
            final Consumer<String> diagnostics,
            final RuntimeScheduler scheduler) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(dispatcher, "dispatcher");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.transport = new PythonWorkerTransport(configuration);
        this.frameRouter = new PythonWorkerFrameRouter(
                this,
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
                this,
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
                this,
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

    /**
     * Reports whether a valid Python interpreter is configured and this manager is open.
     *
     * @return {@code true} when ready to accept script/plugin executions
     */
    public boolean configured() {
        return !closed.get() && configuration.enabled();
    }

    /**
     * Returns the underlying host configuration.
     *
     * @return immutable host configuration
     */
    public PythonHostConfiguration configuration() {
        return configuration;
    }

    /**
     * Returns the live handle registry for inspection in tests and diagnostics.
     *
     * @return handle registry
     */
    public ObjectHandleRegistry handleRegistry() {
        return handles;
    }

    /**
     * Registers a callback invoked when a full-lifecycle Python plugin's dedicated worker exits
     * unexpectedly.
     *
     * @param listener crash callback, or {@code null} to clear
     */
    public void setPluginCrashListener(final PluginCrashListener listener) {
        this.pluginCrashListener = listener;
    }

    /**
     * Returns the number of currently registered active full-lifecycle Python plugin sessions.
     *
     * @return active plugin session count
     */
    public int activePluginSessionCount() {
        return pluginSessionsByKey.size();
    }

    /**
     * Submits a Python script execution bound to {@code callerContext} and narrowed to
     * {@code scriptDescriptor.permissions()}.
     *
     * @param scriptDescriptor discovered script metadata and declared permissions
     * @param source UTF-8 Python source text
     * @param sourcePath resolved path to the script entry file (or logical label)
     * @param arguments request arguments passed to {@code script_args()}
     * @param callerContext calling plugin's context
     * @param callerScope calling plugin's disposable scope
     * @return asynchronous execution handle
     */
    public Execution submitScript(
            final ScriptDescriptor scriptDescriptor,
            final String source,
            final Path sourcePath,
            final Map<String, String> arguments,
            final PluginContext callerContext,
            final DisposableScope callerScope) {
        return scriptCoordinator.submitScript(
                scriptDescriptor, source, sourcePath, arguments, callerContext, callerScope);
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope}.
     *
     * @param pluginId unique plugin identifier
     * @param entryPath resolved path to the plugin entry Python file
     * @param entrySymbol optional entry class or factory symbol
     * @param permissions declared plugin permission identifiers
     * @param pluginContext plugin context exposed to the worker
     * @param pluginScope disposable scope owning the plugin's resources
     * @return active plugin session bound to its dedicated worker
     * @throws Exception if spawning the worker or running Python {@code init} fails
     */
    public PluginSession initPlugin(
            final String pluginId,
            final Path entryPath,
            final String entrySymbol,
            final Set<String> permissions,
            final PluginContext pluginContext,
            final DisposableScope pluginScope)
            throws Exception {
        return initPlugin(pluginId, entryPath, entrySymbol, permissions, pluginContext, pluginScope, null);
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope} with an optional vendored dependency directory.
     *
     * @param pluginId unique plugin identifier
     * @param entryPath resolved filesystem path to the plugin's Python entrypoint
     * @param entrySymbol optional callable or class symbol exported by {@code entryPath}
     * @param permissions granted permission identifiers for the plugin's gateway session
     * @param pluginContext host plugin context exposed to the Python plugin
     * @param pluginScope disposable lifecycle scope owning the plugin's handles and dedicated worker
     * @param vendorDir optional confined directory of vendored pure-Python packages, or {@code null}
     * @return handle identifying the initialized plugin session inside its dedicated worker
     * @throws Exception if spawning the worker or running Python {@code init} fails
     */
    public PluginSession initPlugin(
            final String pluginId,
            final Path entryPath,
            final String entrySymbol,
            final Set<String> permissions,
            final PluginContext pluginContext,
            final DisposableScope pluginScope,
            final Path vendorDir)
            throws Exception {
        return initPlugin(pluginId, entryPath, entrySymbol, permissions, pluginContext, pluginScope, vendorDir, null);
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope}, enforcing an optional PEP 440 {@code requiresPython} version constraint.
     *
     * @param pluginId unique plugin identifier
     * @param entryPath resolved filesystem path to the plugin's Python entrypoint
     * @param entrySymbol optional callable or class symbol exported by {@code entryPath}
     * @param permissions granted permission identifiers for the plugin's gateway session
     * @param pluginContext host plugin context exposed to the Python plugin
     * @param pluginScope disposable lifecycle scope owning the plugin's handles and dedicated worker
     * @param vendorDir optional confined directory of vendored pure-Python packages, or {@code null}
     * @param requiresPython optional PEP 440 Python version specifier set, or {@code null}
     * @return handle identifying the initialized plugin session inside its dedicated worker
     * @throws Exception if spawning the worker, validating {@code requiresPython}, or running Python {@code init} fails
     */
    public PluginSession initPlugin(
            final String pluginId,
            final Path entryPath,
            final String entrySymbol,
            final Set<String> permissions,
            final PluginContext pluginContext,
            final DisposableScope pluginScope,
            final Path vendorDir,
            final String requiresPython)
            throws Exception {
        return initPlugin(
                pluginId, entryPath, entrySymbol, permissions, pluginContext, pluginScope, vendorDir, requiresPython,
                null);
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope}, enforcing an optional PEP 440 {@code requiresPython} version constraint
     * and propagating the approved {@link PluginDescriptor} event-contract context.
     *
     * @param pluginId unique plugin identifier
     * @param entryPath resolved filesystem path to the plugin's Python entrypoint
     * @param entrySymbol optional callable or class symbol exported by {@code entryPath}
     * @param permissions granted permission identifiers for the plugin's gateway session
     * @param pluginContext host plugin context exposed to the Python plugin
     * @param pluginScope disposable lifecycle scope owning the plugin's handles and dedicated worker
     * @param vendorDir optional confined directory of vendored pure-Python packages, or {@code null}
     * @param requiresPython optional PEP 440 Python version specifier set, or {@code null}
     * @param descriptor optional approved plugin descriptor carrying event contracts, or {@code null}
     * @return handle identifying the initialized plugin session inside its dedicated worker
     * @throws Exception if spawning the worker, validating {@code requiresPython}, or running Python {@code init} fails
     */
    public PluginSession initPlugin(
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
        return pluginCoordinator.initPlugin(
                pluginId, entryPath, entrySymbol, permissions, pluginContext, pluginScope, vendorDir, requiresPython,
                descriptor);
    }

    /**
     * Spawns a dedicated companion worker for a full-lifecycle Python plugin, loads its entry
     * module, and discovers declared hooks and {@code @subscribe_event} metadata without invoking
     * Python {@code init(ctx)} yet.
     *
     * @param pluginId unique plugin identifier
     * @param entryPath filesystem path to the Python plugin entry file
     * @param entrySymbol optional entry class or symbol name, or {@code null} for module-level hooks
     * @param permissions granted permission IDs for the plugin
     * @param pluginContext plugin context exposed to the worker gateway
     * @param pluginScope disposable scope owning handles allocated for the plugin
     * @param vendorDir optional vendored dependency directory, or {@code null}
     * @param requiresPython optional PEP 440 Python version requirement, or {@code null}
     * @param descriptor plugin descriptor used for permission and contract enforcement
     * @return the loaded plugin session ready for {@link #runPluginInit(PluginSession)}
     * @throws Exception if worker startup or module discovery fails
     */
    public PluginSession loadPlugin(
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
        return pluginCoordinator.loadPlugin(
                pluginId, entryPath, entrySymbol, permissions, pluginContext, pluginScope, vendorDir, requiresPython,
                descriptor);
    }

    /**
     * Invokes Python {@code init(ctx)} on a plugin session previously prepared with {@link #loadPlugin}.
     *
     * @param session loaded plugin session
     * @throws Exception if Python {@code init(ctx)} fails or the worker is not alive
     */
    public void runPluginInit(final PluginSession session) throws Exception {
        pluginCoordinator.runPluginInit(session);
    }

    /**
     * Invokes {@code enable()} on a previously initialized full-lifecycle Python plugin.
     *
     * @param session active plugin session
     * @throws Exception if enabling fails or the worker is not alive
     */
    public void enablePlugin(final PluginSession session) throws Exception {
        pluginCoordinator.enablePlugin(session);
    }

    /**
     * Invokes {@code disable()} on an active full-lifecycle Python plugin, or completes local
     * session teardown cleanly if the plugin's worker process has already terminated.
     *
     * @param session active plugin session
     * @throws Exception if Python {@code disable()} throws while the worker is alive
     */
    public void disablePlugin(final PluginSession session) throws Exception {
        pluginCoordinator.disablePlugin(session);
    }

    /**
     * Invokes {@code shutdown()}, terminates the plugin's dedicated CPython worker process, and
     * releases all local session, handle, socket, and shared-memory resources.
     *
     * @param session active plugin session
     * @throws Exception if Python {@code shutdown()} raises an error while the worker is alive
     */
    public void shutdownPlugin(final PluginSession session) throws Exception {
        pluginCoordinator.shutdownPlugin(session);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        scriptCoordinator.closeAllWorkersAndState(
                pendingLifecycleCalls, pendingCallbacks, pluginSessionsByKey, writerLane);
    }

    // Package-private collaborator accessors and test/wire-contract hooks

    PluginCrashListener pluginCrashListener() {
        return pluginCrashListener;
    }

    PythonWorkerFrameRouter frameRouter() {
        return frameRouter;
    }

    PythonPluginSessionCoordinator pluginCoordinator() {
        return pluginCoordinator;
    }

    PythonScriptExecutionCoordinator scriptCoordinator() {
        return scriptCoordinator;
    }

    WorkerSession newWorkerSession(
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
            final StderrTailBuffer stderrTail,
            final Thread stderrReader,
            final boolean osConfined,
            final String osSandboxBackend,
            final int[] methodIdRemap,
            final String[] remappedMemberKeys) {
        return new WorkerSession(
                generationId, process, channel, in, out, sharedMemory, workerDir, unixSocketFile, unixSocketDir,
                seatbeltProfile, windowsJob, stderrTail, stderrReader, osConfined, osSandboxBackend, methodIdRemap,
                remappedMemberKeys);
    }

    static Map<String, Object> buildHelloAckFrame(final HelloHandshakeResult handshake) {
        final Map<String, Object> helloAck = new LinkedHashMap<>(8);
        helloAck.put("t", "HELLO_ACK");
        helloAck.put("v", handshake.negotiatedProtocolVersion());
        helloAck.put("syncRequired", handshake.tableSyncRequired());
        helloAck.put("capabilities", HOST_CAPABILITIES);
        return helloAck;
    }

    static void validateHelloHandshake(final Object helloRaw, final String expectedToken) throws IOException {
        validateHelloHandshake(helloRaw, expectedToken, null);
    }

    static void validateHelloHandshake(
            final Object helloRaw, final String expectedToken, final PythonVersionSpec requiresPython)
            throws IOException {
        PythonWorkerHandshake.validateHelloCore(helloRaw, expectedToken, requiresPython);
    }

    static int negotiateProtocolVersion(final Map<?, ?> hello) throws IOException {
        return PythonWorkerHandshake.negotiateProtocolVersion(hello);
    }

    static HelloHandshakeResult validateHelloHandshake(
            final Object helloRaw,
            final String expectedToken,
            final PythonWorkerSandbox.PreparedLaunch launch,
            final boolean failClosed,
            final Consumer<String> diagnostics)
            throws IOException {
        return validateHelloHandshake(helloRaw, expectedToken, launch, failClosed, diagnostics, null, null);
    }

    static HelloHandshakeResult validateHelloHandshake(
            final Object helloRaw,
            final String expectedToken,
            final PythonWorkerSandbox.PreparedLaunch launch,
            final boolean failClosed,
            final Consumer<String> diagnostics,
            final PythonVersionSpec requiresPython)
            throws IOException {
        return validateHelloHandshake(helloRaw, expectedToken, launch, failClosed, diagnostics, requiresPython, null);
    }

    static HelloHandshakeResult validateHelloHandshake(
            final Object helloRaw,
            final String expectedToken,
            final PythonWorkerSandbox.PreparedLaunch launch,
            final boolean failClosed,
            final Consumer<String> diagnostics,
            final PythonVersionSpec requiresPython,
            final String hostTableHash)
            throws IOException {
        return PythonWorkerHandshake.validateHelloHandshake(
                helloRaw, expectedToken, launch, failClosed, diagnostics, requiresPython, hostTableHash);
    }

    static MethodIdRemap buildMethodIdRemap(final Object syncFrameRaw, final SdkDispatchTable dispatcher)
            throws IOException {
        return PythonWorkerHandshake.buildMethodIdRemap(syncFrameRaw, dispatcher);
    }

    static SocketChannel acceptWithTimeout(
            final ServerSocketChannel server,
            final Process process,
            final Duration timeout,
            final StderrTailBuffer stderrTail)
            throws IOException {
        return PythonWorkerTransport.acceptWithTimeout(server, process, timeout, stderrTail);
    }

    static void deleteDirectoryAfterProcessExit(final Process process, final Path directory) {
        PythonWorkerTransport.deleteDirectoryAfterProcessExit(process, directory);
    }

    static void registerStandaloneEventSubscribers(final PluginSession session, final PluginContext pluginContext)
            throws Exception {
        PythonPluginSessionCoordinator.registerStandaloneEventSubscribers(session, pluginContext);
    }

    boolean activeWorkerHasMethodIdRemap() {
        return scriptCoordinator.activeWorkerHasMethodIdRemap();
    }

    int pendingCancelCount() {
        return pendingCancels.size();
    }

    PythonSdkGatewaySession resolveGatewaySession(final WorkerSession worker, final Map<?, ?> frame) {
        return frameRouter.resolveGatewaySession(worker, frame);
    }

    Path ensureSdkMaterialized() throws IOException {
        return transport.ensureSdkMaterialized();
    }

    record HelloHandshakeResult(
            boolean osConfined, String osBackend, int negotiatedProtocolVersion, boolean tableSyncRequired) {}

    record MethodIdRemap(int[] hostMethodIds, String[] workerMemberKeys) {}

    /** Callback notified when a dedicated Python plugin worker exits unexpectedly. */
    @FunctionalInterface
    public interface PluginCrashListener {
        /**
         * Invoked after local scope and handle teardown for a crashed Python plugin worker.
         *
         * @param pluginId identifier of the affected plugin
         * @param reason diagnostic description of the unexpected exit
         */
        void onPluginWorkerCrashed(String pluginId, String reason);
    }

    /** Structured metadata for one Python {@code @subscribe_event} subscriber discovered before {@code init()}. */
    public record DiscoveredEventSubscriber(
            String eventType,
            String customProviderId,
            String customEventId,
            EventPriority priority,
            EventThreadAffinity threadAffinity,
            int callbackId,
            String canonicalSignature,
            String failureBoundary,
            boolean noFailureInterception) {
        /**
         * Backward-compatible constructor defaulting {@code threadAffinity} to {@link EventThreadAffinity#ASYNC}.
         *
         * @param eventType fully-qualified Java {@code TurboismEvent} class name
         * @param customProviderId optional custom event provider plugin ID, or {@code null}
         * @param customEventId optional custom event topic ID, or {@code null}
         * @param priority dispatch priority
         * @param callbackId worker callback identifier
         * @param canonicalSignature stable human-readable subscriber signature
         * @param failureBoundary optional explicit failure boundary override, or {@code null}
         * @param noFailureInterception whether centralized failure interception is disabled
         */
        public DiscoveredEventSubscriber(
                final String eventType,
                final String customProviderId,
                final String customEventId,
                final EventPriority priority,
                final int callbackId,
                final String canonicalSignature,
                final String failureBoundary,
                final boolean noFailureInterception) {
            this(
                    eventType,
                    customProviderId,
                    customEventId,
                    priority,
                    EventThreadAffinity.ASYNC,
                    callbackId,
                    canonicalSignature,
                    failureBoundary,
                    noFailureInterception);
        }

        /**
         * Validates discovered Python event subscriber metadata.
         *
         * @param eventType JVM binary name of the subscribed event type
         * @param customProviderId optional custom event provider identifier
         * @param customEventId optional custom event identifier
         * @param priority dispatch priority
         * @param threadAffinity execution thread affinity
         * @param callbackId worker-allocated callback identifier
         * @param canonicalSignature canonical subscriber handler signature
         * @param failureBoundary optional failure isolation boundary identifier
         * @param noFailureInterception whether host failure interception is bypassed
         */
        public DiscoveredEventSubscriber {
            if (eventType == null || eventType.isBlank()) {
                throw new IllegalArgumentException("eventType must not be blank");
            }
            if ((customProviderId == null) != (customEventId == null)) {
                throw new IllegalArgumentException(
                        "customProviderId and customEventId must both be set or both be null");
            }
            priority = Objects.requireNonNull(priority, "priority");
            threadAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
            if (canonicalSignature == null || canonicalSignature.isBlank()) {
                throw new IllegalArgumentException("canonicalSignature must not be blank");
            }
        }

        /**
         * Returns whether this subscriber targets a contracted custom event topic.
         *
         * @return {@code true} when both custom provider ID and custom event ID are set
         */
        public boolean isCustomEvent() {
            return customProviderId != null && customEventId != null;
        }
    }

    /** Handle identifying an initialized full-lifecycle Python plugin inside its dedicated worker. */
    public static final class PluginSession {
        final String pluginId;
        final String pluginKey;
        final String ownerId;
        final long ctxHandle;
        final WorkerSession worker;
        final DisposableScope scope;
        final PythonSdkGatewaySession gatewaySession;
        final AtomicBoolean localCleanedUp = new AtomicBoolean(false);
        private final List<Registration> standaloneEventRegistrations = new ArrayList<>();
        private volatile boolean standaloneManaged;
        private volatile PluginContext standalonePluginContext;
        volatile boolean initialized;
        volatile Map<String, Integer> declaredHookCallbacks = Map.of();
        volatile Set<String> subscribedEventTypes = Set.of();
        volatile List<DiscoveredEventSubscriber> eventSubscribers = List.of();

        PluginSession(
                final String pluginId,
                final String pluginKey,
                final String ownerId,
                final long ctxHandle,
                final WorkerSession worker,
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

        /** @return plugin identifier */
        public String pluginId() {
            return pluginId;
        }

        /** @return owner bucket identifier */
        public String ownerId() {
            return ownerId;
        }

        /** @return context handle identifier */
        public long contextHandleId() {
            return ctxHandle;
        }

        /** @return companion worker generation identifier */
        public long workerGenerationId() {
            return worker.generationId;
        }

        /** @return bound gateway session */
        public PythonSdkGatewaySession gatewaySession() {
            return gatewaySession;
        }

        /** @return immutable map from Java hook method name to Python callback ID */
        public Map<String, Integer> declaredHookCallbacks() {
            return declaredHookCallbacks;
        }

        /** @return immutable set of subscribed event binary type names */
        public Set<String> subscribedEventTypes() {
            return subscribedEventTypes;
        }

        /** @return immutable list of discovered event subscriber descriptors */
        public List<DiscoveredEventSubscriber> eventSubscribers() {
            return eventSubscribers;
        }

        /** @return {@code true} if the worker is alive */
        public boolean isWorkerAlive() {
            return worker.isAlive();
        }

        /** @return worker OS PID */
        public long workerPid() {
            return worker.process.pid();
        }

        void markStandaloneManaged(final PluginContext pluginContext) {
            this.standalonePluginContext = pluginContext;
            this.standaloneManaged = true;
        }

        boolean isStandaloneManaged() {
            return standaloneManaged && standalonePluginContext != null;
        }

        PluginContext standalonePluginContext() {
            return standalonePluginContext;
        }

        boolean hasStandaloneEventRegistrations() {
            synchronized (standaloneEventRegistrations) {
                return !standaloneEventRegistrations.isEmpty();
            }
        }

        void setStandaloneEventRegistrations(final List<Registration> registrations) {
            synchronized (standaloneEventRegistrations) {
                standaloneEventRegistrations.clear();
                standaloneEventRegistrations.addAll(registrations);
            }
        }

        void closeStandaloneEventRegistrations() {
            final List<Registration> toClose;
            synchronized (standaloneEventRegistrations) {
                if (standaloneEventRegistrations.isEmpty()) {
                    return;
                }
                toClose = new ArrayList<>(standaloneEventRegistrations);
                standaloneEventRegistrations.clear();
            }
            for (int i = toClose.size() - 1; i >= 0; i--) {
                try {
                    toClose.get(i).close();
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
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

        WorkerSession workerSession() {
            return worker;
        }
    }

    /** Terminal transport status of one Python script execution. */
    public enum Status {
        /** Script completed normally. */
        SUCCEEDED,
        /** Script was cancelled before completion. */
        CANCELLED,
        /** Script was rejected by admission or permission policy. */
        REJECTED,
        /** Script timed out. */
        TIMED_OUT,
        /** Script raised an unhandled exception or worker crashed. */
        FAILED
    }

    /**
     * Terminal transport outcome returned by {@link Execution#completion()}.
     *
     * @param status terminal status
     * @param code machine-readable diagnostic code
     * @param message failure message (empty on success)
     * @param output captured stdout/stderr text
     */
    public record TransportResult(Status status, String code, String message, String output) {}

    /** Active out-of-process execution handle. */
    public static final class Execution {
        private final ScriptExecutionId id;
        private final CompletionStage<TransportResult> completion;
        private final BooleanSupplier canceller;

        Execution(
                final ScriptExecutionId id,
                final CompletionStage<TransportResult> completion,
                final BooleanSupplier canceller) {
            this.id = Objects.requireNonNull(id, "id");
            this.completion = Objects.requireNonNull(completion, "completion");
            this.canceller = Objects.requireNonNull(canceller, "canceller");
        }

        /** @return execution identifier */
        public ScriptExecutionId id() {
            return id;
        }

        /** @return completion stage */
        public CompletionStage<TransportResult> completion() {
            return completion;
        }

        /** @return {@code true} if cancelled by this call */
        public boolean cancel() {
            return canceller.getAsBoolean();
        }
    }

    static final class StderrTailBuffer {
        private final int maxLines;
        private final int maxLineChars;
        private final Deque<String> lines = new ArrayDeque<>();

        StderrTailBuffer(final int maxLines, final int maxLineChars) {
            this.maxLines = maxLines;
            this.maxLineChars = maxLineChars;
        }

        synchronized void append(final String rawLine) {
            if (rawLine == null || rawLine.isBlank()) {
                return;
            }
            final String trimmed = rawLine.trim();
            final String bounded = trimmed.length() <= maxLineChars ? trimmed : trimmed.substring(0, maxLineChars);
            if (lines.size() >= maxLines) {
                lines.removeFirst();
            }
            lines.addLast(bounded);
        }

        synchronized String formatSummary() {
            if (lines.isEmpty()) {
                return "";
            }
            return String.join(" | ", lines);
        }
    }

    final class WorkerSession extends PythonWorkerSession {
        WorkerSession(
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
                final StderrTailBuffer stderrTail,
                final Thread stderrReader,
                final boolean osConfined,
                final String osSandboxBackend,
                final int[] methodIdRemap,
                final String[] remappedMemberKeys) {
            super(
                    generationId, process, channel, in, out, sharedMemory, workerDir, unixSocketFile, unixSocketDir,
                    seatbeltProfile, windowsJob, stderrTail, stderrReader, osConfined, osSandboxBackend, methodIdRemap,
                    remappedMemberKeys, writerLane, closed, diagnostics, callbackReqCounter, pendingCallbacks,
                    PLUGIN_LIFECYCLE_TIMEOUT);
        }
    }
}
