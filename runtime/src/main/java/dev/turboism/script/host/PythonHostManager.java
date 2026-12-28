package dev.turboism.script.host;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.event.EventSubscriberDescriptor;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.home.AnchoredDirectoryTree;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptExecutionId;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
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
    private static final int MAX_SYNC_TABLE_ENTRIES = 65_536;

    private static final String BUNDLED_SDK_INDEX = "/META-INF/turboism/python/sdk-files.txt";
    private static final String BUNDLED_SDK_PREFIX = "/META-INF/turboism/python/";
    private static final String ENV_AUTH_TOKEN = "TURBOISM_PYTHON_AUTH_TOKEN";
    private static final String UNIX_SOCKET_DIR_PREFIX = "tpy-";
    private static final String UNIX_SOCKET_FILENAME = "ipc.sock";
    private static final String WORKERS_DIR_NAME = "workers";
    private static final String WORKER_DIR_PREFIX = "worker-";
    private static final String SANDBOX_PROFILES_DIR_NAME = "sandbox-profiles";
    private static final String SDK_PKG_DIR_NAME = "sdk-pkg";
    private static final String OWNER_ONLY_DIR_PERMISSIONS = "rwx------";
    private static final String OWNER_ONLY_FILE_PERMISSIONS = "rw-------";
    private static final String OWNER_READ_ONLY_FILE_PERMISSIONS = "r--------";
    private static final int UNIX_SOCKET_DIR_HEX_LEN = 8;
    private static final int MAX_UNIX_SOCKET_PATH_BYTES = 96;
    private static final int AUTH_TOKEN_BYTES = 32;
    private static final int WORKER_CALL_MAX_THREADS = 4;
    private static final int WORKER_CALL_QUEUE_CAPACITY = 256;
    private static final Duration WORKER_CALL_IDLE_KEEP_ALIVE = Duration.ofSeconds(60);
    private static final int CALLBACK_QUEUE_CAPACITY = 256;
    private static final int SHM_LOW_WATER_DIVISOR = 4;
    private static final int STDERR_TAIL_MAX_LINES = 32;
    private static final int STDERR_LINE_MAX_CHARS = 512;
    private static final long CANCEL_GRACE_MS = 1500L;
    private static final long STDERR_JOIN_TIMEOUT_MS = 100L;
    private static final Duration PLUGIN_LIFECYCLE_TIMEOUT = Duration.ofSeconds(30);
    static final String CALLBACK_PHASE_ENABLE = "enable";

    private final PythonHostConfiguration configuration;
    private final SdkDispatchTable dispatcher;
    private final Consumer<String> diagnostics;
    private final RuntimeScheduler externalScheduler;
    private final Object schedulerLock = new Object();
    private volatile RuntimeScheduler fallbackScheduler;
    private final ObjectHandleRegistry handles = new ObjectHandleRegistry();
    private final Map<String, ActiveExecution> executions = new ConcurrentHashMap<>();
    private final Map<String, PendingCancel> pendingCancels = new ConcurrentHashMap<>();
    private final Map<Long, PendingLifecycleCall> pendingLifecycleCalls = new ConcurrentHashMap<>();
    private final AtomicLong lifecycleReqCounter = new AtomicLong(1L);
    private final Map<Long, PendingCallback> pendingCallbacks = new ConcurrentHashMap<>();
    private final AtomicLong callbackReqCounter = new AtomicLong(1L);
    private final Map<Long, PythonSdkGatewaySession> sessionsByContextHandle = new ConcurrentHashMap<>();
    private final Map<String, BoundGatewaySession> sessionsByOwner = new ConcurrentHashMap<>();
    private final Map<String, PluginSession> pluginSessionsByKey = new ConcurrentHashMap<>();
    private final Map<WorkerSession, PluginSession> pluginSessionsByWorker = new ConcurrentHashMap<>();
    private final Set<WorkerSession> dedicatedScriptWorkers = ConcurrentHashMap.newKeySet();
    private final ExecutorService writerLane = RuntimeThreads.fixedLane(
            1,
            CALLBACK_QUEUE_CAPACITY,
            RuntimeThreads.daemonThreads(RuntimeThreads.THREAD_NAME_PREFIX + "-python-sdk-writer"));
    private final AtomicLong generationCounter = new AtomicLong(1L);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final SecureRandom secureRandom = new SecureRandom();

    private volatile PluginCrashListener pluginCrashListener;
    private WorkerSession activeWorker;
    private Path materializedSdkRoot;
    private Map<String, byte[]> materializedSdkHashes;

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
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.externalScheduler = scheduler;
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
        Objects.requireNonNull(scriptDescriptor, "scriptDescriptor");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(callerContext, "callerContext");
        Objects.requireNonNull(callerScope, "callerScope");

        final ScriptExecutionId executionId = new ScriptExecutionId("py-" + UUID.randomUUID());
        final CompletableFuture<TransportResult> future = new CompletableFuture<>();

        if (closed.get()) {
            future.complete(
                    new TransportResult(Status.REJECTED, "PYTHON_HOST_CLOSED", "Python script host is closed.", ""));
            return new Execution(executionId, future, () -> false);
        }
        if (!configuration.enabled()) {
            future.complete(new TransportResult(
                    Status.REJECTED,
                    "SCRIPT_RUNTIME_UNAVAILABLE",
                    "Python runtime is not configured. Install Python 3.10+ or set -Dturboism.python.executable.",
                    ""));
            return new Execution(executionId, future, () -> false);
        }

        final DisposableScope executionScope = new DisposableScope();
        final String ownerId = "exec:" + executionId.value();
        handles.openBucket(ownerId, executionScope);

        final PythonWorkerSandbox.SandboxPolicy sandboxPolicy =
                new PythonWorkerSandbox.SandboxPolicy(Set.copyOf(scriptDescriptor.permissions()), List.of());
        final boolean dedicatedWorker = sandboxPolicy.hasElevatedOsPermissions();

        final WorkerSession worker;
        try {
            if (dedicatedWorker) {
                worker = spawnWorker(null, sandboxPolicy, null);
                dedicatedScriptWorkers.add(worker);
            } else {
                worker = ensureWorkerStarted();
            }
        } catch (IOException | RuntimeException startFailure) {
            closeScopeQuietly(executionScope);
            diagnostics.accept("PYTHON_HOST_START_FAILED: " + safeMessage(startFailure));
            future.complete(
                    new TransportResult(Status.FAILED, "PYTHON_HOST_START_FAILED", safeMessage(startFailure), ""));
            return new Execution(executionId, future, () -> false);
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
                    createCallbackSender(worker, ownerId),
                    PythonSdkGatewaySession.DEFAULT_UI_TIMEOUT,
                    PythonSdkGatewaySession.DEFAULT_CALLBACK_TIMEOUT,
                    worker.methodIdRemap,
                    worker.remappedMemberKeys);
        } catch (CubismPermissionException denied) {
            if (dedicatedWorker) {
                shutdownDedicatedScriptWorker(worker);
            }
            closeScopeQuietly(executionScope);
            future.complete(
                    new TransportResult(Status.REJECTED, "SCRIPT_CALLER_PERMISSION_DENIED", safeMessage(denied), ""));
            return new Execution(executionId, future, () -> false);
        } catch (RuntimeException failure) {
            if (dedicatedWorker) {
                shutdownDedicatedScriptWorker(worker);
            }
            closeScopeQuietly(executionScope);
            future.complete(new TransportResult(Status.FAILED, "PYTHON_SESSION_INIT_FAILED", safeMessage(failure), ""));
            return new Execution(executionId, future, () -> false);
        }

        final long ctxHandle = gatewaySession.rootContextHandleId();
        final BoundGatewaySession boundSession = new BoundGatewaySession(worker, gatewaySession);
        sessionsByOwner.put(ownerId, boundSession);
        sessionsByContextHandle.put(ctxHandle, gatewaySession);
        executionScope.register(() -> {
            sessionsByOwner.remove(ownerId, boundSession);
            sessionsByContextHandle.remove(ctxHandle);
            gatewaySession.close();
        });

        final ActiveExecution active = new ActiveExecution(executionId, ownerId, executionScope, future, worker);
        executions.put(executionId.value(), active);
        // Release execution state and handle bucket before completing the caller-visible future.
        final CompletableFuture<TransportResult> completion = future.whenComplete((res, err) -> {
            executions.remove(executionId.value());
            closeScopeQuietly(executionScope);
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
            future.complete(new TransportResult(Status.FAILED, "PYTHON_TRANSPORT_FAILED", safeMessage(sendError), ""));
        }

        return new Execution(executionId, completion, () -> cancelExecution(executionId));
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope}.
     *
     * <p>Unlike one-shot scripts, each full-lifecycle Python plugin runs in an isolated worker
     * process whose gateway session and handle bucket remain open until {@code pluginScope} closes
     * or {@link #shutdownPlugin(PluginSession)} runs.</p>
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
     * to {@code pluginScope}.
     *
     * <p>When {@code vendorDir} is non-null, the plugin's dedicated worker starts with
     * {@code PYTHONPATH} set to the materialized SDK directory followed by {@code vendorDir} so
     * vendored pure-Python packages are isolated per plugin without shadowing {@code turboism}.</p>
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
     * to {@code pluginScope}, enforcing an optional PEP 440 {@code requiresPython} version constraint
     * against the worker's reported CPython version during the {@code HELLO} handshake.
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
                pluginId,
                entryPath,
                entrySymbol,
                permissions,
                pluginContext,
                pluginScope,
                vendorDir,
                requiresPython,
                null);
    }

    /**
     * Initializes a full-lifecycle Python plugin in its own dedicated CPython worker process bound
     * to {@code pluginScope}, enforcing an optional PEP 440 {@code requiresPython} version constraint
     * and propagating the approved {@link PluginDescriptor} event-contract context into the gateway
     * session.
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
     *     to fall back to {@code pluginContext.descriptor()}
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
        final PluginSession session = loadPlugin(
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

    /**
     * Spawns a dedicated companion worker for a full-lifecycle Python plugin, loads its entry
     * module, and discovers declared hooks and {@code @subscribe_event} metadata without invoking
     * Python {@code init(ctx)} yet.
     *
     * <p>The kernel uses this two-step path so permission preflight and
     * {@code RuntimeEventBroker.Owner.registerAnnotated(...)} run before {@code init(ctx)}.</p>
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
        final WorkerSession worker;
        try {
            worker = spawnWorker(normalizedVendorDir, sandboxPolicy, parsedRequiresPython);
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
                    createCallbackSender(worker, ownerId),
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
        final PluginSession session =
                new PluginSession(pluginId, pluginKey, ownerId, ctxHandle, worker, pluginScope, gatewaySession);
        sessionsByOwner.put(ownerId, new BoundGatewaySession(worker, gatewaySession));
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

    /**
     * Invokes Python {@code init(ctx)} on a plugin session previously prepared with
     * {@link #loadPlugin}.
     *
     * @param session loaded plugin session
     * @throws Exception if Python {@code init(ctx)} fails or the worker is not alive
     */
    public void runPluginInit(final PluginSession session) throws Exception {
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

    private static void registerStandaloneEventSubscribers(
            final PluginSession session, final PluginContext pluginContext) throws Exception {
        final List<DiscoveredEventSubscriber> subscribers = session.eventSubscribers();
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
                final DiscoveredEventSubscriber sub = subscribers.get(methodOrdinal);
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
                                sub.customProviderId(), sub.customEventId(), sub.priority(), affinity, event -> {
                                    invokeStandaloneSubscriber(session, sub, event);
                                }));
                    }
                } else {
                    final Class<?> rawType = Class.forName(sub.eventType(), false, EventBus.class.getClassLoader());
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
            final PluginSession session,
            final DiscoveredEventSubscriber sub,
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
            final PluginSession session, final DiscoveredEventSubscriber sub, final EventBus.TurboismEvent event) {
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
        final Set<String> events = new java.util.LinkedHashSet<>(rawEvents.size() * 2);
        for (Object item : rawEvents) {
            if (item != null) {
                events.add(String.valueOf(item));
            }
        }
        return Set.copyOf(events);
    }

    private static List<DiscoveredEventSubscriber> parseEventSubscribers(final Map<?, ?> response) {
        if (response == null || !(response.get("eventSubscribers") instanceof List<?> rawList) || rawList.isEmpty()) {
            return List.of();
        }
        final List<DiscoveredEventSubscriber> parsed = new ArrayList<>(rawList.size());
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
                    ? String.valueOf(map.get("priority")).trim().toUpperCase(java.util.Locale.ROOT)
                    : EventPriority.NORMAL.name();
            final EventPriority priority = EventPriority.valueOf(priorityRaw);
            final String affinityRaw = map.get("threadAffinity") != null
                    ? String.valueOf(map.get("threadAffinity")).trim().toUpperCase(java.util.Locale.ROOT)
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
            parsed.add(new DiscoveredEventSubscriber(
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

    /**
     * Invokes {@code enable()} on a previously initialized full-lifecycle Python plugin.
     *
     * @param session active plugin session
     * @throws Exception if enabling fails or the worker is not alive
     */
    public void enablePlugin(final PluginSession session) throws Exception {
        Objects.requireNonNull(session, "session");
        // Registrations created from here on belong to the enable phase and are released by
        // disablePlugin, while init-phase registrations stay alive until the session closes.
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
                session.worker.sendReleasePhaseCallbacks(session.ownerId, CALLBACK_PHASE_ENABLE);
            }
        }
    }

    /**
     * Invokes {@code disable()} on an active full-lifecycle Python plugin, or completes local
     * session teardown cleanly if the plugin's worker process has already terminated.
     *
     * <p>Every programmatic {@code Registration} the plugin created while enabled is released after
     * {@code PL_DISABLE} runs, followed by a phase-scoped {@code CB_RELEASE} notification so the
     * Python worker releases {@code enable}-phase callbacks only after Java stops dispatching host
     * events to them.</p>
     *
     * @param session active plugin session
     * @throws Exception if Python {@code disable()} throws while the worker is alive
     */
    public void disablePlugin(final PluginSession session) throws Exception {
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
            session.worker.sendReleasePhaseCallbacks(session.ownerId, CALLBACK_PHASE_ENABLE);
        }
    }

    /**
     * Invokes {@code shutdown()}, terminates the plugin's dedicated CPython worker process, and
     * releases all local session, handle, socket, and shared-memory resources. Returns cleanly when
     * the worker is already dead.
     *
     * @param session active plugin session
     * @throws Exception if Python {@code shutdown()} raises an error while the worker is alive
     */
    public void shutdownPlugin(final PluginSession session) throws Exception {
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

    private void cleanupPluginSessionLocal(final PluginSession session) {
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

    private Map<?, ?> sendLifecycleCall(final WorkerSession worker, final Map<String, Object> frame) throws Exception {
        final long reqId = lifecycleReqCounter.getAndIncrement();
        frame.put("id", reqId);
        final CompletableFuture<Map<?, ?>> future = new CompletableFuture<>();
        final PendingLifecycleCall pending = new PendingLifecycleCall(worker, future);
        pendingLifecycleCalls.put(reqId, pending);
        try {
            worker.sendFrame(frame);
            return future.get(PLUGIN_LIFECYCLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw new IllegalStateException("Python plugin lifecycle call failed", cause);
        } finally {
            pendingLifecycleCalls.remove(reqId, pending);
        }
    }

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
         * @param eventType fully-qualified Java {@code TurboismEvent} class name
         * @param customProviderId optional custom event provider plugin ID, or {@code null}
         * @param customEventId optional custom event topic ID, or {@code null}
         * @param priority dispatch priority
         * @param threadAffinity delivery thread affinity
         * @param callbackId worker callback identifier
         * @param canonicalSignature stable human-readable subscriber signature
         * @param failureBoundary optional explicit failure boundary override, or {@code null}
         * @param noFailureInterception whether centralized failure interception is disabled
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
        private final String pluginId;
        private final String pluginKey;
        private final String ownerId;
        private final long ctxHandle;
        private final WorkerSession worker;
        private final DisposableScope scope;
        private final PythonSdkGatewaySession gatewaySession;
        private final AtomicBoolean localCleanedUp = new AtomicBoolean(false);
        private final List<Registration> standaloneEventRegistrations = new ArrayList<>();
        private volatile boolean standaloneManaged;
        private volatile PluginContext standalonePluginContext;
        private volatile boolean initialized;
        private volatile Map<String, Integer> declaredHookCallbacks = Map.of();
        private volatile Set<String> subscribedEventTypes = Set.of();
        private volatile List<DiscoveredEventSubscriber> eventSubscribers = List.of();

        private PluginSession(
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

        /**
         * Returns the plugin identifier bound to this session.
         *
         * @return plugin identifier
         */
        public String pluginId() {
            return pluginId;
        }

        /**
         * Returns the handle-registry owner bucket identifier for this plugin session.
         *
         * @return owner bucket identifier
         */
        public String ownerId() {
            return ownerId;
        }

        /**
         * Returns the root {@code PluginContext} handle identifier bound to this plugin session.
         *
         * @return context handle identifier
         */
        public long contextHandleId() {
            return ctxHandle;
        }

        /**
         * Returns the companion worker process generation identifier hosting this plugin.
         *
         * @return companion worker generation identifier
         */
        public long workerGenerationId() {
            return worker.generationId;
        }

        /**
         * Returns the gateway session bound to this Python plugin.
         *
         * @return bound gateway session
         */
        public PythonSdkGatewaySession gatewaySession() {
            return gatewaySession;
        }

        /**
         * Returns the map of declared Java {@code CubismPlugin} hook method names to Python callback IDs.
         *
         * @return immutable map from Java hook method name to Python callback ID
         */
        public Map<String, Integer> declaredHookCallbacks() {
            return declaredHookCallbacks;
        }

        /**
         * Returns the binary event type names declared via {@code @subscribe_event} on this plugin.
         *
         * @return immutable set of subscribed event binary type names
         */
        public Set<String> subscribedEventTypes() {
            return subscribedEventTypes;
        }

        /**
         * Returns the structured {@code @subscribe_event} descriptors discovered for this plugin.
         *
         * @return immutable list of discovered event subscriber descriptors
         */
        public List<DiscoveredEventSubscriber> eventSubscribers() {
            return eventSubscribers;
        }

        private void markStandaloneManaged(final PluginContext pluginContext) {
            this.standalonePluginContext = pluginContext;
            this.standaloneManaged = true;
        }

        private boolean isStandaloneManaged() {
            return standaloneManaged && standalonePluginContext != null;
        }

        private PluginContext standalonePluginContext() {
            return standalonePluginContext;
        }

        private boolean hasStandaloneEventRegistrations() {
            synchronized (standaloneEventRegistrations) {
                return !standaloneEventRegistrations.isEmpty();
            }
        }

        private void setStandaloneEventRegistrations(final List<Registration> registrations) {
            synchronized (standaloneEventRegistrations) {
                standaloneEventRegistrations.clear();
                standaloneEventRegistrations.addAll(registrations);
            }
        }

        private void closeStandaloneEventRegistrations() {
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

        /**
         * Reports whether this plugin's dedicated worker process and IPC channel are currently alive.
         *
         * @return {@code true} if the worker is alive
         */
        public boolean isWorkerAlive() {
            return worker.isAlive();
        }

        /**
         * Returns the OS process identifier of this plugin's dedicated CPython worker process.
         *
         * @return worker OS PID
         */
        public long workerPid() {
            return worker.process.pid();
        }

        /** Package-private hook for crash-isolation tests to inspect or terminate the worker process. */
        Process workerProcess() {
            return worker.process;
        }

        /** Package-private accessor for verifying Unix socket directory cleanup in tests. */
        Path workerUnixSocketDir() {
            return worker.unixSocketDir;
        }

        /** Package-private accessor for verifying shared-memory file cleanup in tests. */
        Path workerSharedMemoryFile() {
            return worker.sharedMemory.path();
        }

        /** Package-private accessor for verifying per-worker directory isolation and cleanup in tests. */
        Path workerDir() {
            return worker.workerDir;
        }

        /** Package-private accessor for verifying per-worker call lane shutdown in tests. */
        boolean isWorkerCallLaneShutdown() {
            return worker.callLane.isShutdown();
        }

        /** Package-private accessor for verifying per-worker call lane thread count in tests. */
        int workerCallLanePoolSize() {
            return worker.callLane.getPoolSize();
        }

        /** Package-private accessor for verifying per-worker call lane peak thread count in tests. */
        int workerCallLaneLargestPoolSize() {
            return worker.callLane.getLargestPoolSize();
        }

        /** Package-private accessor for verifying confirmed OS confinement in tests. */
        boolean isWorkerOsConfined() {
            return worker.osConfined;
        }

        /** Package-private accessor for verifying confirmed OS sandbox backend in tests. */
        String workerOsSandboxBackend() {
            return worker.osSandboxBackend;
        }

        /** Package-private accessor for verifying worker-bound gateway resolution in tests. */
        WorkerSession workerSession() {
            return worker;
        }
    }

    private boolean cancelExecution(final ScriptExecutionId id) {
        final ActiveExecution active = executions.remove(id.value());
        if (active == null) {
            return false;
        }
        final boolean completed = active.future.complete(new TransportResult(
                Status.CANCELLED, "SCRIPT_CANCELLED", "Python script execution was cancelled.", ""));
        closeScopeQuietly(active.scope);
        if (completed) {
            final PendingCancel pending = new PendingCancel(active.worker);
            pendingCancels.put(id.value(), pending);
            boolean signalSent = false;
            if (active.worker.isAlive()) {
                try {
                    active.worker.sendFrame(Map.of("t", "CANCEL", "execId", id.value()));
                    signalSent = true;
                } catch (IOException ignored) {
                    signalSent = false;
                }
            }
            if (!signalSent) {
                if (pendingCancels.remove(id.value(), pending)) {
                    pending.cancelTimer();
                    restartWorkerIfIdle(active.worker);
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
                if (!hasActiveExecutionsOnWorker(pending.worker)) {
                    restartWorkerIfIdle(pending.worker);
                }
            }
            return;
        }
        final RuntimeTimerSubmission submission = scheduler.scheduleDeadline(Duration.ofMillis(CANCEL_GRACE_MS), () -> {
            if (pendingCancels.remove(execId, pending)) {
                if (hasActiveExecutionsOnWorker(pending.worker)) {
                    diagnostics.accept("PYTHON_CANCEL_STILL_RUNNING: execId="
                            + execId
                            + " did not terminate within "
                            + CANCEL_GRACE_MS
                            + "ms while sibling sessions remain active");
                } else {
                    restartWorkerIfIdle(pending.worker);
                }
            }
        });
        if (submission.accepted()) {
            pending.bind(submission.handle());
        } else if (pendingCancels.remove(execId, pending)) {
            if (!hasActiveExecutionsOnWorker(pending.worker)) {
                restartWorkerIfIdle(pending.worker);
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

    private void restartWorkerIfIdle(final WorkerSession worker) {
        if (hasActiveExecutionsOnWorker(worker) || pluginSessionsByWorker.containsKey(worker)) {
            return;
        }
        synchronized (this) {
            if (activeWorker == worker) {
                activeWorker.closeQuietly();
                activeWorker = null;
            }
        }
    }

    private boolean hasActiveExecutionsOnWorker(final WorkerSession worker) {
        for (ActiveExecution exec : executions.values()) {
            if (exec.worker == worker) {
                return true;
            }
        }
        return false;
    }

    private synchronized WorkerSession ensureWorkerStarted() throws IOException {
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
        final WorkerSession session = spawnWorker(null, PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE, null);
        activeWorker = session;
        return session;
    }

    private void shutdownDedicatedScriptWorker(final WorkerSession worker) {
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

    private WorkerSession spawnWorker(
            final Path vendorDir,
            final PythonWorkerSandbox.SandboxPolicy sandboxPolicy,
            final PythonVersionSpec requiresPython)
            throws IOException {
        if (closed.get()) {
            throw new IOException("Python host manager is closed");
        }
        final Path sdkDir = ensureSdkMaterialized();
        final Path sharedRoot = configuration.pythonWorkspaceRoot();
        final Path workersRoot =
                sharedRoot.resolve(WORKERS_DIR_NAME).toAbsolutePath().normalize();
        final Path profilesDir =
                sharedRoot.resolve(SANDBOX_PROFILES_DIR_NAME).toAbsolutePath().normalize();
        Files.createDirectories(workersRoot);
        sweepStaleWorkerDirectories(workersRoot);
        SharedMemoryArena.sweepStaleFiles(sharedRoot);

        final Path workerDir = workersRoot
                .resolve(WORKER_DIR_PREFIX + UUID.randomUUID())
                .toAbsolutePath()
                .normalize();
        createOwnerOnlyDirectory(workerDir);

        final byte[] tokenBytes = new byte[AUTH_TOKEN_BYTES];
        secureRandom.nextBytes(tokenBytes);
        final String authToken = HexFormat.of().formatHex(tokenBytes);

        BoundListener listener = null;
        SharedMemoryArena shm = null;
        final StderrTailBuffer stderrTail = new StderrTailBuffer(STDERR_TAIL_MAX_LINES, STDERR_LINE_MAX_CHARS);
        Process process = null;
        SocketChannel channel = null;
        Path seatbeltProfile = null;
        WindowsWorkerJobHost.Session windowsJob = null;
        try {
            listener = openListener(workerDir);
            shm = SharedMemoryArena.open(workerDir, SharedMemoryArena.DEFAULT_CAPACITY_BYTES);
            restrictOwnerOnlyFile(shm.path());

            final Path pythonBin = configuration.pythonExecutable().orElseThrow();
            final PythonWorkerSandbox.PreparedLaunch launch = PythonWorkerSandbox.prepare(
                    pythonBin,
                    workerDir,
                    sdkDir,
                    listener.unixSocketDir,
                    workersRoot,
                    profilesDir,
                    listener.endpointUri,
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
            final Thread stderrThread = drainStderrAsync(startedProcess, genId, stderrTail);

            channel = acceptWithTimeout(
                    listener.serverChannel, startedProcess, configuration.startupTimeout(), stderrTail);
            listener.closeServerOnly();

            final InputStream in = new BufferedInputStream(new FullDuplexChannelInputStream(channel));
            final OutputStream out = new BufferedOutputStream(new FullDuplexChannelOutputStream(channel));

            final Object helloRaw = readHandshakeWithTimeout(in, configuration.startupTimeout(), "HELLO");
            final HelloHandshakeResult handshake = validateHelloHandshake(
                    helloRaw,
                    authToken,
                    launch,
                    configuration.sandboxFailClosed(),
                    diagnostics,
                    requiresPython,
                    dispatcher.tableHash());

            int[] methodIdRemap = null;
            String[] remappedMemberKeys = null;
            if (handshake.negotiatedProtocolVersion() >= PROTOCOL_VERSION_HELLO_ACK) {
                MessagePackCodec.writeFrame(out, buildHelloAckFrame(handshake));
                if (handshake.tableSyncRequired()) {
                    final Object syncRaw = readHandshakeWithTimeout(in, configuration.startupTimeout(), "SYNC_TABLE");
                    final MethodIdRemap remap = buildMethodIdRemap(syncRaw, dispatcher);
                    methodIdRemap = remap.hostMethodIds();
                    remappedMemberKeys = remap.workerMemberKeys();
                }
            }

            final WorkerSession session = new WorkerSession(
                    genId,
                    startedProcess,
                    channel,
                    in,
                    out,
                    shm,
                    workerDir,
                    listener.unixSocketFile,
                    listener.unixSocketDir,
                    seatbeltProfile,
                    windowsJob,
                    stderrTail,
                    stderrThread,
                    handshake.osConfined(),
                    handshake.osBackend(),
                    methodIdRemap,
                    remappedMemberKeys);
            startReaderLoop(session);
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
                destroyProcessTree(process);
            }
            if (shm != null) {
                try {
                    shm.close();
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
            PythonWorkerSandbox.deleteProfileQuietly(seatbeltProfile);
            deleteDirectoryAfterProcessExit(process, workerDir);
            throw failure instanceof IOException io ? io : new IOException("Failed to start Python worker", failure);
        }
    }

    private Object readHandshakeWithTimeout(final InputStream in, final Duration timeout, final String phase)
            throws IOException {
        final CompletableFuture<Object> handshake = new CompletableFuture<>();
        final Thread handshakeReader = new Thread(
                () -> {
                    try {
                        handshake.complete(MessagePackCodec.readFrame(in));
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        handshake.completeExceptionally(failure);
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-handshake");
        handshakeReader.setDaemon(true);
        handshakeReader.start();
        try {
            return handshake.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for Python worker " + phase + " handshake", interrupted);
        } catch (Exception failure) {
            throw new IOException("Timed out waiting for Python worker " + phase + " handshake", failure);
        }
    }

    record HelloHandshakeResult(
            boolean osConfined, String osBackend, int negotiatedProtocolVersion, boolean tableSyncRequired) {}

    record MethodIdRemap(int[] hostMethodIds, String[] workerMemberKeys) {}

    static void validateHelloHandshake(final Object helloRaw, final String expectedToken) throws IOException {
        validateHelloHandshake(helloRaw, expectedToken, null);
    }

    static void validateHelloHandshake(
            final Object helloRaw, final String expectedToken, final PythonVersionSpec requiresPython)
            throws IOException {
        validateHelloCore(helloRaw, expectedToken, requiresPython);
    }

    static int negotiateProtocolVersion(final Map<?, ?> hello) throws IOException {
        final Object rawMin = hello.get("minV");
        final Object rawMax = hello.get("maxV");
        final int workerMin;
        final int workerMax;
        if (rawMin != null || rawMax != null) {
            if (!(rawMin instanceof Number minNum) || !(rawMax instanceof Number maxNum)) {
                throw new IOException("Incompatible Python bridge protocol version: malformed range minV="
                        + rawMin
                        + ", maxV="
                        + rawMax);
            }
            workerMin = minNum.intValue();
            workerMax = maxNum.intValue();
            if (workerMin > workerMax) {
                throw new IOException("Incompatible Python bridge protocol version: invalid range ["
                        + workerMin
                        + ", "
                        + workerMax
                        + "]");
            }
        } else {
            final Object rawVersion = hello.get("v");
            if (!(rawVersion instanceof Number versionNum)) {
                throw new IOException("Incompatible Python bridge protocol version: expected range ["
                        + MIN_PROTOCOL_VERSION
                        + ", "
                        + MAX_PROTOCOL_VERSION
                        + "], got "
                        + rawVersion);
            }
            workerMin = versionNum.intValue();
            workerMax = workerMin;
        }
        final int overlapLow = Math.max(workerMin, MIN_PROTOCOL_VERSION);
        final int overlapHigh = Math.min(workerMax, MAX_PROTOCOL_VERSION);
        if (overlapLow > overlapHigh) {
            throw new IOException("Incompatible Python bridge protocol version: host supports ["
                    + MIN_PROTOCOL_VERSION
                    + ", "
                    + MAX_PROTOCOL_VERSION
                    + "], worker supports ["
                    + workerMin
                    + ", "
                    + workerMax
                    + "]");
        }
        return overlapHigh;
    }

    private static int validateHelloCore(
            final Object helloRaw, final String expectedToken, final PythonVersionSpec requiresPython)
            throws IOException {
        if (!(helloRaw instanceof Map<?, ?> hello)
                || !"HELLO".equals(hello.get("t"))
                || !constantTimeTokenEquals(expectedToken, hello.get("tok"))) {
            throw new IOException("Python worker failed cryptographic handshake verification");
        }
        final int negotiatedVersion = negotiateProtocolVersion(hello);
        if (requiresPython != null) {
            final Object rawPy = hello.get("py");
            if (!(rawPy instanceof String pyVersion) || pyVersion.isBlank()) {
                throw new IOException("Python worker HELLO handshake missing Python version required to satisfy "
                        + "requiresPython '"
                        + requiresPython
                        + "'");
            }
            final boolean matches;
            try {
                matches = requiresPython.matches(pyVersion);
            } catch (IllegalArgumentException invalidVersion) {
                throw new IOException(
                        "Python worker reported unparseable Python version '"
                                + pyVersion
                                + "' while checking requiresPython '"
                                + requiresPython
                                + "'",
                        invalidVersion);
            }
            if (!matches) {
                throw new IOException("Python interpreter version "
                        + pyVersion
                        + " does not satisfy plugin requiresPython constraint '"
                        + requiresPython
                        + "'");
            }
        }
        return negotiatedVersion;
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
        final int negotiatedVersion = validateHelloCore(helloRaw, expectedToken, requiresPython);
        final Map<?, ?> hello = (Map<?, ?>) helloRaw;
        final boolean tableSyncRequired = negotiatedVersion >= PROTOCOL_VERSION_HELLO_ACK
                && hostTableHash != null
                && !hostTableHash.isEmpty()
                && !hostTableHash.equals(hello.get("tableHash"));
        final boolean workerReportedConfined = Boolean.TRUE.equals(hello.get("osConfined"));
        final String workerBackend = hello.get("osBackend") instanceof String s && !s.isBlank() ? s : "audit-hook-only";
        final boolean verifiedConfined = launch.osConfined() && workerReportedConfined;
        if (!verifiedConfined) {
            if (launch.osConfined()) {
                diagnostics.accept("SECURITY WARNING: Python worker did not confirm active OS confinement (requested="
                        + launch.backend()
                        + ", reported="
                        + workerBackend
                        + "); enforcing PEP 578 audit hook"
                        + (failClosed ? " — aborting due to fail-closed policy." : "."));
            }
            if (failClosed) {
                throw new IOException("Python worker did not confirm active OS confinement (backend="
                        + workerBackend
                        + ") and fail-closed policy is enabled");
            }
            return new HelloHandshakeResult(false, "audit-hook-only", negotiatedVersion, tableSyncRequired);
        }
        return new HelloHandshakeResult(true, workerBackend, negotiatedVersion, tableSyncRequired);
    }

    static Map<String, Object> buildHelloAckFrame(final HelloHandshakeResult handshake) {
        final Map<String, Object> helloAck = new LinkedHashMap<>(8);
        helloAck.put("t", "HELLO_ACK");
        helloAck.put("v", handshake.negotiatedProtocolVersion());
        helloAck.put("syncRequired", handshake.tableSyncRequired());
        helloAck.put("capabilities", HOST_CAPABILITIES);
        return helloAck;
    }

    static MethodIdRemap buildMethodIdRemap(final Object syncFrameRaw, final SdkDispatchTable dispatcher)
            throws IOException {
        if (!(syncFrameRaw instanceof Map<?, ?> frame) || !"SYNC_TABLE".equals(frame.get("t"))) {
            throw new IOException("Expected SYNC_TABLE handshake frame from Python worker");
        }
        if (!(frame.get("keys") instanceof List<?> rawKeys)) {
            throw new IOException("Malformed SYNC_TABLE frame: missing 'keys' list");
        }
        if (rawKeys.size() > MAX_SYNC_TABLE_ENTRIES) {
            throw new IOException(
                    "SYNC_TABLE frame exceeds maximum entry limit (" + MAX_SYNC_TABLE_ENTRIES + "): " + rawKeys.size());
        }
        final int count = rawKeys.size();
        final int[] remap = new int[count];
        final String[] workerKeys = new String[count];
        for (int i = 0; i < count; i++) {
            final Object rawKey = rawKeys.get(i);
            final String key = rawKey instanceof String s ? s : "";
            workerKeys[i] = key;
            remap[i] = key.isEmpty() ? -1 : dispatcher.resolveMethodIdByKey(key);
        }
        return new MethodIdRemap(remap, workerKeys);
    }

    synchronized boolean activeWorkerHasMethodIdRemap() {
        return activeWorker != null && activeWorker.methodIdRemap != null;
    }

    int pendingCancelCount() {
        return pendingCancels.size();
    }

    private static boolean constantTimeTokenEquals(final String expected, final Object actual) {
        if (!(actual instanceof String candidate)) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }

    static SocketChannel acceptWithTimeout(
            final ServerSocketChannel server,
            final Process process,
            final Duration timeout,
            final StderrTailBuffer stderrTail)
            throws IOException {
        server.configureBlocking(false);
        final long deadlineNanos = System.nanoTime() + timeout.toNanos();
        final AtomicBoolean selectorClosed = new AtomicBoolean(false);
        try (Selector selector = Selector.open()) {
            server.register(selector, SelectionKey.OP_ACCEPT);
            process.onExit().whenComplete((exited, error) -> {
                if (!selectorClosed.get()) {
                    try {
                        selector.wakeup();
                    } catch (ClosedSelectorException ignored) {
                        // Selector already closed
                    }
                }
            });
            try {
                while (true) {
                    final SocketChannel accepted = server.accept();
                    if (accepted != null) {
                        accepted.configureBlocking(true);
                        return accepted;
                    }
                    if (!process.isAlive()) {
                        final String tail = stderrTail.formatSummary();
                        final String detail = tail.isEmpty() ? "" : " stderr: " + tail;
                        throw new IOException(
                                "Python worker exited prematurely with code " + process.exitValue() + detail);
                    }
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Interrupted waiting for Python worker connection");
                    }
                    final long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        break;
                    }
                    final long selectTimeoutMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                    selector.select(selectTimeoutMs);
                    selector.selectedKeys().clear();
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Interrupted waiting for Python worker connection");
                    }
                }
            } finally {
                selectorClosed.set(true);
            }
        } catch (ClosedByInterruptException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for Python worker connection", interrupted);
        }
        throw new IOException("Timed out waiting for Python worker IPC connection");
    }

    private BoundListener openListener(final Path workerDir) throws IOException {
        // CPython on Windows omits socket.AF_UNIX even though Java NIO supports it; use loopback TCP on Windows.
        final boolean isWindows = System.getProperty("os.name", "")
                .toLowerCase(java.util.Locale.ROOT)
                .contains("win");
        if (!isWindows) {
            // Prefer placing the per-worker IPC socket directly inside the isolated worker directory
            // when the path fits within AF_UNIX sun_path byte limits.
            final Path workerSockFile = workerDir.resolve(UNIX_SOCKET_FILENAME);
            if (workerSockFile.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_UNIX_SOCKET_PATH_BYTES) {
                try {
                    final ServerSocketChannel unixServer = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                    unixServer.bind(UnixDomainSocketAddress.of(workerSockFile));
                    restrictOwnerOnlyFile(workerSockFile);
                    return new BoundListener(unixServer, "unix://" + workerSockFile, workerSockFile, workerDir);
                } catch (UnsupportedOperationException | IOException unixUnavailable) {
                    deleteUnixSocketFileQuietly(workerSockFile);
                }
            }
            final Path shortBase = Path.of(System.getProperty("java.io.tmpdir", workerDir.toString()))
                    .toAbsolutePath()
                    .normalize();
            final String dirName = UNIX_SOCKET_DIR_PREFIX
                    + UUID.randomUUID().toString().replace("-", "").substring(0, UNIX_SOCKET_DIR_HEX_LEN);
            final Path sockDir = shortBase.resolve(dirName);
            final Path sockFile = sockDir.resolve(UNIX_SOCKET_FILENAME);
            if (sockFile.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_UNIX_SOCKET_PATH_BYTES) {
                try {
                    createOwnerOnlyDirectory(sockDir);
                    final ServerSocketChannel unixServer = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                    unixServer.bind(UnixDomainSocketAddress.of(sockFile));
                    restrictOwnerOnlyFile(sockFile);
                    return new BoundListener(unixServer, "unix://" + sockFile, sockFile, sockDir);
                } catch (UnsupportedOperationException | IOException unixUnavailable) {
                    deleteUnixSocketArtifacts(sockFile, sockDir);
                }
            }
        }
        final ServerSocketChannel tcpServer = ServerSocketChannel.open();
        tcpServer.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        final InetSocketAddress local = (InetSocketAddress) tcpServer.getLocalAddress();
        return new BoundListener(tcpServer, "tcp://127.0.0.1:" + local.getPort(), null, null);
    }

    private static void deleteUnixSocketFileQuietly(final Path sockFile) {
        if (sockFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(sockFile);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    private static void createOwnerOnlyDirectory(final Path directory) throws IOException {
        try {
            final FileAttribute<Set<PosixFilePermission>> attrs =
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY_DIR_PERMISSIONS));
            Files.createDirectory(directory, attrs);
        } catch (UnsupportedOperationException nonPosix) {
            Files.createDirectory(directory);
        }
    }

    private static void restrictOwnerOnlyFile(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Best-effort on filesystems without POSIX ACL support
        }
    }

    private static void deleteUnixSocketArtifacts(final Path sockFile, final Path sockDir) {
        if (sockFile != null) {
            try {
                Files.deleteIfExists(sockFile);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
        if (sockDir != null) {
            try {
                Files.deleteIfExists(sockDir);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
    }

    private void startReaderLoop(final WorkerSession worker) {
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
                            diagnostics.accept("PYTHON_WORKER_DISCONNECTED: " + safeMessage(streamClosed));
                        }
                    } finally {
                        onWorkerTerminated(worker);
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-reader-" + worker.generationId);
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void handleIncomingFrame(final WorkerSession worker, final Map<?, ?> frame) {
        final String type = String.valueOf(frame.get("t"));
        if ("PL_RES".equals(type)) {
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
            if (pending.worker != worker) {
                diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=PL_RES workerGen=" + worker.generationId);
                return;
            }
            if (!pendingLifecycleCalls.remove(reqId, pending)) {
                return;
            }
            if (Boolean.TRUE.equals(frame.get("ok"))) {
                pending.future.complete(frame);
            } else {
                final String code =
                        frame.get("code") != null ? String.valueOf(frame.get("code")) : "PYTHON_PLUGIN_FAILED";
                final String msg =
                        frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Python plugin lifecycle failed";
                pending.future.completeExceptionally(new IllegalStateException(code + ": " + msg));
            }
            return;
        }
        if ("DONE".equals(type)) {
            final Object rawExecId = frame.get("execId");
            if (!(rawExecId instanceof String execId) || execId.isEmpty()) {
                diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=DONE workerGen=" + worker.generationId);
                return;
            }
            final ActiveExecution exec = executions.get(execId);
            if (exec != null && exec.worker != worker) {
                diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=DONE workerGen=" + worker.generationId);
                return;
            }
            final PendingCancel cancelled = pendingCancels.get(execId);
            if (cancelled != null && cancelled.worker != worker) {
                diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=DONE workerGen=" + worker.generationId);
                return;
            }
            if (cancelled != null && pendingCancels.remove(execId, cancelled)) {
                cancelled.cancelTimer();
            }
            if (exec == null || !executions.remove(execId, exec)) {
                resetSharedMemoryIfFullyIdle(worker);
                return;
            }
            processPiggybackedReleases(exec.ownerId, frame.get("rel"));
            final boolean ok = Boolean.TRUE.equals(frame.get("ok"));
            final String out = frame.get("out") != null ? String.valueOf(frame.get("out")) : "";
            if (ok) {
                exec.future.complete(new TransportResult(Status.SUCCEEDED, "", "", out));
            } else {
                final String code = frame.get("code") != null ? String.valueOf(frame.get("code")) : "SCRIPT_FAILED";
                final String msg = frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Script failed";
                final Status status = code.contains("PERMISSION") ? Status.REJECTED : Status.FAILED;
                exec.future.complete(new TransportResult(status, code, msg, out));
            }
            resetSharedMemoryIfFullyIdle(worker);
            return;
        }
        if ("CBR".equals(type)) {
            final Object rawId = frame.get("id");
            if (!(rawId instanceof Number idNum)) {
                diagnostics.accept("PYTHON_IPC_MALFORMED_FRAME: type=CBR workerGen=" + worker.generationId);
                return;
            }
            final long id = idNum.longValue();
            final PendingCallback pending = pendingCallbacks.get(id);
            if (pending == null) {
                return;
            }
            if (pending.worker != worker) {
                diagnostics.accept("PYTHON_IPC_OWNERSHIP_VIOLATION: type=CBR workerGen=" + worker.generationId);
                return;
            }
            if (!pendingCallbacks.remove(id, pending)) {
                return;
            }
            if (Boolean.TRUE.equals(frame.get("ok"))) {
                pending.future.complete(frame.get("v"));
            } else {
                final String msg =
                        frame.get("msg") != null ? String.valueOf(frame.get("msg")) : "Python callback failed";
                pending.future.completeExceptionally(new IllegalStateException("Python callback failed: " + msg));
            }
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

    private void handleCallbackDiagnosticFrame(final WorkerSession worker, final Map<?, ?> frame) {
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
            diagnostics.accept("PYTHON_CB_DIAG_FAILED: " + safeMessage(failure));
        }
    }

    private boolean tryDispatchToSyncCallbackTurn(
            final WorkerSession worker, final Map<?, ?> frame, final long reqId, final Runnable rpcTask) {
        final Object rawCbReq = frame.get("cbReq");
        if (!(rawCbReq instanceof Number cbReqNum)) {
            return false;
        }
        final PendingCallback pending = pendingCallbacks.get(cbReqNum.longValue());
        if (pending == null || pending.worker != worker || pending.inlineRpcAcceptor == null) {
            return false;
        }
        final Object rawOwner = frame.get("owner");
        if (!(rawOwner instanceof String owner) || !pending.ownerId.equals(owner)) {
            return false;
        }
        return pending.inlineRpcAcceptor.offer(rpcTask, () -> submitToWorkerCallLane(worker, reqId, rpcTask));
    }

    private void submitToWorkerCallLane(final WorkerSession worker, final long reqId, final Runnable rpcTask) {
        if (!worker.isAlive()) {
            return;
        }
        try {
            worker.executeRpc(rpcTask);
        } catch (RejectedExecutionException saturated) {
            if (worker.isAlive()) {
                sendRpcError(worker, reqId, "HOST_BUSY", "Host SDK call queue is saturated", saturated);
            }
        }
    }

    private void resetSharedMemoryIfFullyIdle(final WorkerSession worker) {
        if (!hasActiveExecutionsOnWorker(worker)
                && !hasPendingCancelsOnWorker(worker)
                && !pluginSessionsByWorker.containsKey(worker)
                && worker.activeRpcCalls.get() == 0) {
            worker.resetSharedMemoryQuietly();
        }
    }

    private boolean hasPendingCancelsOnWorker(final WorkerSession worker) {
        for (PendingCancel pending : pendingCancels.values()) {
            if (pending.worker == worker) {
                return true;
            }
        }
        return false;
    }

    private void dispatchRpcCall(
            final WorkerSession worker, final String type, final long reqId, final Map<?, ?> frame) {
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
                final PythonSdkGatewaySession.InvokeResponse invokeResponse =
                        session.handleTransactionBatchWithMetadata(label, ops);
                wireResult = invokeResponse.wireValue();
                releasedCallbackIds = invokeResponse.releasedCallbackIds();
            }
            if (worker.sharedMemory.writeSequence() != shmSeqBefore) {
                worker.lastShmWriteReqId.accumulateAndGet(reqId, Math::max);
            }
            worker.sendResponseFrame(reqId, wireResult, releasedCallbackIds);
        } catch (CubismPermissionException denied) {
            sendRpcError(worker, reqId, "SCRIPT_PERMISSION_DENIED", safeMessage(denied), denied, session);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            sendRpcError(worker, reqId, "SDK_CALL_FAILED", safeMessage(failure), failure, session);
        } finally {
            worker.activeRpcCalls.decrementAndGet();
            resetSharedMemoryIfFullyIdle(worker);
        }
    }

    PythonSdkGatewaySession resolveGatewaySession(final WorkerSession worker, final Map<?, ?> frame) {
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
            final WorkerSession worker,
            final long reqId,
            final String code,
            final String message,
            final Throwable cause) {
        sendRpcError(worker, reqId, code, message, cause, null);
    }

    private void sendRpcError(
            final WorkerSession worker,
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

    private void onWorkerTerminated(final WorkerSession worker) {
        final boolean unexpectedExit = !closed.get() && !worker.closing.get();
        worker.closeQuietly();
        worker.joinStderrQuietly(STDERR_JOIN_TIMEOUT_MS);
        final String stderrSummary = worker.stderrTail.formatSummary();
        if (unexpectedExit && !stderrSummary.isEmpty()) {
            diagnostics.accept("PYTHON_WORKER_STDERR: " + stderrSummary);
        }
        synchronized (this) {
            if (activeWorker == worker) {
                activeWorker = null;
            }
        }
        dedicatedScriptWorkers.remove(worker);
        for (Map.Entry<String, PendingCancel> entry : pendingCancels.entrySet()) {
            final PendingCancel pending = entry.getValue();
            if (pending.worker == worker && pendingCancels.remove(entry.getKey(), pending)) {
                pending.cancelTimer();
            }
        }
        for (Map.Entry<Long, PendingCallback> entry : pendingCallbacks.entrySet()) {
            if (entry.getValue().worker == worker && pendingCallbacks.remove(entry.getKey(), entry.getValue())) {
                entry.getValue()
                        .future
                        .completeExceptionally(
                                new IOException("Companion Python worker process exited during synchronous callback."));
            }
        }
        for (Map.Entry<Long, PendingLifecycleCall> entry : pendingLifecycleCalls.entrySet()) {
            if (entry.getValue().worker == worker && pendingLifecycleCalls.remove(entry.getKey(), entry.getValue())) {
                entry.getValue()
                        .future
                        .completeExceptionally(new IOException(
                                "Companion Python worker process exited during plugin lifecycle call."));
            }
        }
        for (Map.Entry<String, ActiveExecution> entry : executions.entrySet()) {
            final ActiveExecution exec = entry.getValue();
            if (exec.worker == worker && executions.remove(entry.getKey(), exec)) {
                final String detail = stderrSummary.isEmpty()
                        ? "Companion Python worker process exited before completing execution."
                        : "Companion Python worker process exited before completing execution. stderr: "
                                + stderrSummary;
                exec.future.complete(new TransportResult(Status.FAILED, "PYTHON_WORKER_EXITED", detail, ""));
            }
        }
        final PluginSession crashedPlugin = pluginSessionsByWorker.remove(worker);
        if (crashedPlugin != null) {
            cleanupPluginSessionLocal(crashedPlugin);
            closeScopeQuietly(crashedPlugin.scope);
            if (unexpectedExit && crashedPlugin.initialized) {
                final String reason = stderrSummary.isEmpty()
                        ? "Dedicated Python plugin worker process exited unexpectedly."
                        : "Dedicated Python plugin worker process exited unexpectedly. stderr: " + stderrSummary;
                diagnostics.accept("PYTHON_PLUGIN_WORKER_CRASHED: pluginId=" + crashedPlugin.pluginId + " " + reason);
                final PluginCrashListener listener = this.pluginCrashListener;
                if (listener != null) {
                    try {
                        listener.onPluginWorkerCrashed(crashedPlugin.pluginId, reason);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        diagnostics.accept("PYTHON_PLUGIN_CRASH_CALLBACK_FAILED: pluginId="
                                + crashedPlugin.pluginId
                                + " "
                                + safeMessage(failure));
                    }
                }
            }
        }
    }

    private Thread drainStderrAsync(final Process process, final long genId, final StderrTailBuffer tailBuffer) {
        final Thread stderrReader = new Thread(
                () -> {
                    try (BufferedReader err = new BufferedReader(
                            new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = err.readLine()) != null) {
                            tailBuffer.append(line);
                        }
                    } catch (IOException ignored) {
                        // Process exited
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-stderr-" + genId);
        stderrReader.setDaemon(true);
        stderrReader.start();
        return stderrReader;
    }

    synchronized Path ensureSdkMaterialized() throws IOException {
        if (materializedSdkRoot != null
                && materializedSdkHashes != null
                && verifyMaterializedSdkIntegrity(materializedSdkRoot, materializedSdkHashes)) {
            return materializedSdkRoot;
        }
        final Path targetRoot = configuration
                .pythonWorkspaceRoot()
                .resolve(SDK_PKG_DIR_NAME)
                .toAbsolutePath()
                .normalize();
        if (Files.isSymbolicLink(targetRoot)) {
            throw new IOException("Bundled Python SDK directory must not be a symbolic link: " + targetRoot);
        }
        Files.createDirectories(targetRoot);
        final Map<String, byte[]> expectedHashes = new LinkedHashMap<>();
        try (InputStream indexStream = PythonHostManager.class.getResourceAsStream(BUNDLED_SDK_INDEX)) {
            if (indexStream == null) {
                throw new IOException("Bundled Python SDK resource index is missing: " + BUNDLED_SDK_INDEX);
            }
            final String indexText = new String(indexStream.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : indexText.split("\n")) {
                final String rel = line.trim();
                if (rel.isEmpty() || rel.contains("..") || rel.startsWith("/")) {
                    continue;
                }
                try (InputStream res = PythonHostManager.class.getResourceAsStream(BUNDLED_SDK_PREFIX + rel)) {
                    if (res == null) {
                        throw new IOException("Missing bundled Python SDK file: " + rel);
                    }
                    final Path dest = targetRoot.resolve(rel).normalize();
                    if (!dest.startsWith(targetRoot)) {
                        throw new IOException("Invalid bundled Python SDK path: " + rel);
                    }
                    final byte[] bytes = res.readAllBytes();
                    expectedHashes.put(rel, sha256(bytes));
                    Files.createDirectories(dest.getParent());
                    if (Files.isSymbolicLink(dest)) {
                        Files.delete(dest);
                    } else if (Files.exists(dest, LinkOption.NOFOLLOW_LINKS)) {
                        makeFileWritableForOverwrite(dest);
                    }
                    Files.write(dest, bytes);
                    restrictReadOnlyFile(dest);
                }
            }
        }
        materializedSdkRoot = targetRoot;
        materializedSdkHashes = Map.copyOf(expectedHashes);
        return targetRoot;
    }

    private static boolean verifyMaterializedSdkIntegrity(final Path root, final Map<String, byte[]> expectedHashes) {
        if (root == null || expectedHashes == null || expectedHashes.isEmpty()) {
            return false;
        }
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        for (Map.Entry<String, byte[]> entry : expectedHashes.entrySet()) {
            final Path file = root.resolve(entry.getKey()).normalize();
            if (!file.startsWith(root)
                    || Files.isSymbolicLink(file)
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            try {
                final byte[] actualHash = sha256(Files.readAllBytes(file));
                if (!Arrays.equals(entry.getValue(), actualHash)) {
                    return false;
                }
            } catch (IOException unreadable) {
                return false;
            }
        }
        return true;
    }

    private static byte[] sha256(final byte[] bytes) {
        return Sha256.bytes(bytes);
    }

    private static void makeFileWritableForOverwrite(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Fall back to File.setWritable on non-POSIX filesystems
            file.toFile().setWritable(true, true);
        }
    }

    private static void restrictReadOnlyFile(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_READ_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Fall back to File.setReadOnly on non-POSIX filesystems
            file.toFile().setReadOnly();
        }
    }

    private static void sweepStaleWorkerDirectories(final Path workersRoot) {
        if (!Files.isDirectory(workersRoot, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        final Instant cutoff = Instant.now().minus(SharedMemoryArena.DEFAULT_STALE_AGE);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(workersRoot, WORKER_DIR_PREFIX + "*")) {
            for (Path candidate : stream) {
                if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try {
                    SharedMemoryArena.sweepStaleFiles(candidate);
                    final Instant modified = Files.getLastModifiedTime(candidate, LinkOption.NOFOLLOW_LINKS)
                            .toInstant();
                    if (!modified.isAfter(cutoff)) {
                        deleteDirectoryQuietly(candidate);
                    }
                } catch (IOException ignored) {
                    // Best-effort stale worker directory cleanup
                }
            }
        } catch (IOException ignored) {
            // Best-effort sweep
        }
    }

    static void deleteDirectoryAfterProcessExit(final Process process, final Path directory) {
        if (directory == null || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (process == null) {
            deleteDirectoryQuietly(directory);
            return;
        }
        if (!process.isAlive() && deleteDirectoryOnce(directory)) {
            return;
        }
        process.onExit().whenComplete((exited, error) -> deleteDirectoryQuietly(directory));
    }

    private static void deleteDirectoryQuietly(final Path directory) {
        if (directory == null || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        deleteDirectoryOnce(directory);
    }

    private static boolean deleteDirectoryOnce(final Path directory) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    deleteDirectoryOnce(entry);
                } else {
                    try {
                        Files.deleteIfExists(entry);
                    } catch (IOException ignored) {
                        // Best-effort cleanup
                    }
                }
            }
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
        try {
            Files.deleteIfExists(directory);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
        return !Files.exists(directory, LinkOption.NOFOLLOW_LINKS);
    }

    private static void destroyProcessTree(final Process process) {
        try {
            process.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
            // Fallback to direct process destroy
        }
        process.destroyForcibly();
        try {
            process.waitFor(2L, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeScopeQuietly(final DisposableScope scope) {
        try {
            scope.close();
        } catch (Exception ignored) {
            // Best-effort cleanup on scope teardown
        }
    }

    private static String safeMessage(final Throwable failure) {
        final String msg = failure.getMessage();
        if (msg == null || msg.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        final String clean = msg.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= 1024 ? clean : clean.substring(0, 1024);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final WorkerSession worker;
        synchronized (this) {
            worker = activeWorker;
            activeWorker = null;
        }
        if (worker != null) {
            try {
                worker.sendFrame(Map.of("t", "SHUTDOWN"));
            } catch (IOException ignored) {
                // Ignore during shutdown
            }
            worker.closeQuietly();
        }
        final List<WorkerSession> activeDedicatedScripts = new ArrayList<>(dedicatedScriptWorkers);
        dedicatedScriptWorkers.clear();
        for (WorkerSession dedicated : activeDedicatedScripts) {
            try {
                dedicated.sendFrame(Map.of("t", "SHUTDOWN"));
            } catch (IOException ignored) {
                // Ignore during shutdown
            }
            dedicated.closeQuietly();
        }
        final List<PluginSession> activePluginSessions = new ArrayList<>(pluginSessionsByWorker.values());
        pluginSessionsByWorker.clear();
        for (PluginSession pluginSession : activePluginSessions) {
            try {
                pluginSession.worker.sendFrame(Map.of("t", "SHUTDOWN"));
            } catch (IOException ignored) {
                // Ignore during shutdown
            }
            pluginSession.worker.closeQuietly();
            cleanupPluginSessionLocal(pluginSession);
            closeScopeQuietly(pluginSession.scope);
        }
        pluginSessionsByKey.clear();
        for (PendingLifecycleCall pending : pendingLifecycleCalls.values()) {
            pending.future.completeExceptionally(new IOException("Python script host closed."));
        }
        pendingLifecycleCalls.clear();
        for (ActiveExecution exec : executions.values()) {
            exec.future.complete(
                    new TransportResult(Status.CANCELLED, "PYTHON_HOST_CLOSED", "Python script host closed.", ""));
            closeScopeQuietly(exec.scope);
        }
        executions.clear();
        for (Map.Entry<String, PendingCancel> entry : pendingCancels.entrySet()) {
            final PendingCancel pending = entry.getValue();
            if (pendingCancels.remove(entry.getKey(), pending)) {
                pending.cancelTimer();
            }
        }
        final RuntimeScheduler ownedScheduler;
        synchronized (schedulerLock) {
            ownedScheduler = fallbackScheduler;
            fallbackScheduler = null;
        }
        if (ownedScheduler != null) {
            ownedScheduler.shutdown();
        }
        for (PendingCallback pending : pendingCallbacks.values()) {
            pending.future.completeExceptionally(new IOException("Python script host closed."));
        }
        pendingCallbacks.clear();
        SharedMemoryArena.sweepStaleFiles(configuration.pythonWorkspaceRoot());
        sweepStaleWorkerDirectories(configuration
                .pythonWorkspaceRoot()
                .resolve(WORKERS_DIR_NAME)
                .toAbsolutePath()
                .normalize());
        writerLane.shutdownNow();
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
        private final java.util.function.BooleanSupplier canceller;

        private Execution(
                final ScriptExecutionId id,
                final CompletionStage<TransportResult> completion,
                final java.util.function.BooleanSupplier canceller) {
            this.id = Objects.requireNonNull(id, "id");
            this.completion = Objects.requireNonNull(completion, "completion");
            this.canceller = Objects.requireNonNull(canceller, "canceller");
        }

        /**
         * Returns the unique execution identifier.
         *
         * @return execution identifier
         */
        public ScriptExecutionId id() {
            return id;
        }

        /**
         * Returns the completion stage yielding the terminal transport result.
         *
         * @return completion stage
         */
        public CompletionStage<TransportResult> completion() {
            return completion;
        }

        /**
         * Cancels the execution if still running.
         *
         * @return {@code true} if cancelled by this call
         */
        public boolean cancel() {
            return canceller.getAsBoolean();
        }
    }

    private PythonSdkGatewaySession.CallbackSender createCallbackSender(
            final WorkerSession worker, final String ownerId) {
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

    private static final class PendingCancel {
        private final WorkerSession worker;
        private volatile RuntimeTimerHandle timerHandle;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        private PendingCancel(final WorkerSession worker) {
            this.worker = worker;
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

    private record PendingCallback(
            WorkerSession worker,
            String ownerId,
            CompletableFuture<Object> future,
            PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {}

    private record BoundGatewaySession(WorkerSession worker, PythonSdkGatewaySession session) {}

    private record PendingLifecycleCall(WorkerSession worker, CompletableFuture<Map<?, ?>> future) {}

    private record ActiveExecution(
            ScriptExecutionId id,
            String ownerId,
            DisposableScope scope,
            CompletableFuture<TransportResult> future,
            WorkerSession worker) {}

    private record BoundListener(
            ServerSocketChannel serverChannel, String endpointUri, Path unixSocketFile, Path unixSocketDir) {
        void closeServerOnly() {
            try {
                serverChannel.close();
            } catch (IOException ignored) {
                // Ignore
            }
        }

        void closeAll() {
            closeServerOnly();
            deleteUnixSocketArtifacts(unixSocketFile, unixSocketDir);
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

    final class WorkerSession {
        private final long generationId;
        private final Process process;
        private final SocketChannel channel;
        private final InputStream in;
        private final OutputStream out;
        private final SharedMemoryArena sharedMemory;
        private final Path workerDir;
        private final Path unixSocketFile;
        private final Path unixSocketDir;
        private final Path seatbeltProfile;
        private final WindowsWorkerJobHost.Session windowsJob;
        private final StderrTailBuffer stderrTail;
        private final Thread stderrReader;
        private final boolean osConfined;
        private final String osSandboxBackend;
        private final int[] methodIdRemap;
        private final String[] remappedMemberKeys;
        private final ThreadPoolExecutor callLane;
        private final AtomicInteger activeRpcCalls = new AtomicInteger(0);
        private final AtomicLong lastShmWriteReqId = new AtomicLong(0L);
        private final AtomicLong lastShmAckedReqId = new AtomicLong(0L);
        private final Object writeMonitor = new Object();
        private final Object closeLock = new Object();
        private final AtomicBoolean closing = new AtomicBoolean(false);
        private boolean closeCompleted;

        private WorkerSession(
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
            this.callLane = RuntimeThreads.boundedElasticLane(
                    WORKER_CALL_MAX_THREADS,
                    WORKER_CALL_QUEUE_CAPACITY,
                    WORKER_CALL_IDLE_KEEP_ALIVE,
                    RuntimeThreads.daemonThreads(
                            RuntimeThreads.THREAD_NAME_PREFIX + "-python-sdk-call-" + generationId));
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

        private java.util.concurrent.Future<?> submitToWriterLane(
                final Runnable task, final String droppedDiagnostic, final boolean waitOnSaturation) {
            try {
                return writerLane.submit(task);
            } catch (RejectedExecutionException saturated) {
                if (waitOnSaturation
                        && writerLane instanceof ThreadPoolExecutor tpe
                        && !tpe.isShutdown()
                        && !closed.get()
                        && !closing.get()
                        && isAlive()) {
                    final java.util.concurrent.FutureTask<Void> queued =
                            new java.util.concurrent.FutureTask<>(task, null);
                    try {
                        if (tpe.getQueue().offer(queued, PLUGIN_LIFECYCLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                            if (tpe.isShutdown() && tpe.getQueue().remove(queued)) {
                                if (!closed.get() && !closing.get()) {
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
                if (!closed.get() && !closing.get()) {
                    diagnostics.accept(droppedDiagnostic);
                }
                return null;
            }
        }

        private void awaitWriterLaneFlush(final java.util.concurrent.Future<?> pending, final String waitFailedPrefix) {
            if (pending == null) {
                return;
            }
            try {
                pending.get(PLUGIN_LIFECYCLE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException waitFailure) {
                if (!closed.get() && !closing.get()) {
                    diagnostics.accept(waitFailedPrefix + safeMessage(waitFailure));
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
            final java.util.concurrent.Future<?> pending = submitToWriterLane(
                    () -> writeCallbackReleaseFrame(ownerId, ids),
                    "PYTHON_CB_RELEASE_DROPPED: writer queue saturated",
                    false);
            if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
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
                if (!closed.get() && !closing.get()) {
                    diagnostics.accept("PYTHON_CB_RELEASE_SEND_FAILED: " + safeMessage(sendFailure));
                }
            }
        }

        void sendReleasePhaseCallbacks(final String ownerId, final String phase) {
            if (!isAlive() || ownerId == null || ownerId.isEmpty() || phase == null || phase.isEmpty()) {
                return;
            }
            final java.util.concurrent.Future<?> pending = submitToWriterLane(
                    () -> {
                        final Map<String, Object> frame = new LinkedHashMap<>(4);
                        frame.put("t", "CB_RELEASE");
                        frame.put("owner", ownerId);
                        frame.put("phase", phase);
                        try {
                            sendFrame(frame);
                        } catch (IOException sendFailure) {
                            if (!closed.get() && !closing.get()) {
                                diagnostics.accept("PYTHON_CB_RELEASE_PHASE_SEND_FAILED: " + safeMessage(sendFailure));
                            }
                        }
                    },
                    "PYTHON_CB_RELEASE_PHASE_DROPPED: writer queue saturated",
                    true);
            awaitWriterLaneFlush(pending, "PYTHON_CB_RELEASE_PHASE_WAIT_FAILED: ");
        }

        void sendFutureCompleted(
                final long futureHandleId,
                final boolean ok,
                final Object wireValue,
                final Map<String, Object> wireError) {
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
                        if (!closed.get() && !closing.get()) {
                            diagnostics.accept("PYTHON_FUTURE_DONE_SEND_FAILED: handle=" + futureHandleId + " "
                                    + safeMessage(sendFailure));
                        }
                    }
                });
            } catch (RejectedExecutionException saturated) {
                if (!closed.get() && !closing.get()) {
                    diagnostics.accept(
                            "PYTHON_FUTURE_DONE_DROPPED: handle=" + futureHandleId + " writer queue saturated");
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
                        if (!closed.get() && !closing.get()) {
                            diagnostics.accept("PYTHON_CALLBACK_SEND_FAILED: callbackId=" + callbackId + " "
                                    + safeMessage(sendFailure));
                        }
                    }
                });
            } catch (RejectedExecutionException saturated) {
                if (!closed.get() && !closing.get()) {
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
                if (pending.worker == this && pendingCallbacks.remove(entry.getKey(), pending)) {
                    pending.future.completeExceptionally(workerClosed);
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
                destroyProcessTree(process);
                try {
                    sharedMemory.close();
                } catch (IOException ignored) {
                    // Ignore
                }
                deleteUnixSocketArtifacts(unixSocketFile, unixSocketDir);
                PythonWorkerSandbox.deleteProfileQuietly(seatbeltProfile);
                deleteDirectoryAfterProcessExit(process, workerDir);
            }
        }
    }

    /**
     * Direct {@link SocketChannel} reader that bypasses {@code Channels.newInputStream}'s shared
     * {@code SelectableChannel.blockingLock()} so full-duplex writes can proceed concurrently while
     * the reader loop blocks for incoming frames.
     */
    private static final class FullDuplexChannelInputStream extends InputStream {
        private final SocketChannel channel;
        private final byte[] singleReadBuf = new byte[1];
        private final ByteBuffer singleReadByteBuf = ByteBuffer.wrap(singleReadBuf);

        private FullDuplexChannelInputStream(final SocketChannel channel) {
            this.channel = channel;
        }

        @Override
        public int read() throws IOException {
            singleReadByteBuf.clear();
            int n;
            do {
                n = channel.read(singleReadByteBuf);
            } while (n == 0);
            return n == -1 ? -1 : (singleReadBuf[0] & 0xFF);
        }

        @Override
        public int read(final byte[] buf, final int off, final int len) throws IOException {
            Objects.checkFromIndexSize(off, len, buf.length);
            if (len == 0) {
                return 0;
            }
            return channel.read(ByteBuffer.wrap(buf, off, len));
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }

    /**
     * Direct {@link SocketChannel} writer that bypasses {@code Channels.newOutputStream}'s shared
     * {@code SelectableChannel.blockingLock()} so full-duplex writes never contend with blocking
     * reads on the companion socket channel.
     */
    private static final class FullDuplexChannelOutputStream extends OutputStream {
        private final SocketChannel channel;
        private final byte[] singleWriteBuf = new byte[1];

        private FullDuplexChannelOutputStream(final SocketChannel channel) {
            this.channel = channel;
        }

        @Override
        public void write(final int b) throws IOException {
            singleWriteBuf[0] = (byte) b;
            write(singleWriteBuf, 0, 1);
        }

        @Override
        public void write(final byte[] buf, final int off, final int len) throws IOException {
            Objects.checkFromIndexSize(off, len, buf.length);
            if (len == 0) {
                return;
            }
            final ByteBuffer slice = ByteBuffer.wrap(buf, off, len);
            while (slice.hasRemaining()) {
                channel.write(slice);
            }
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }
}
