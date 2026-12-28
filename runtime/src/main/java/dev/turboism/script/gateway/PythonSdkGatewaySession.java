package dev.turboism.script.gateway;

import dev.turboism.core.event.EventSubscriberDescriptor;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeEventContractCatalog;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkBoundaryProxyHandle;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.ConfigSchemaValidationException;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.edit.EditCancelledException;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.mesh.MeshBrush;
import dev.turboism.sdk.cubism.mesh.MeshCanvasSession;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.modeling.ModelingBrush;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPackingException;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.hostread.AsyncHostReadHandle;
import dev.turboism.sdk.io.BoundedInput;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.ref.Cleaner;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Permission-scoped, EDT-safe gateway session bridging one out-of-process Python execution or
 * plugin to the generated {@link SdkDispatchTable}.
 *
 * <p>Enforces three core architectural invariants:
 * <ol>
 *   <li><b>Dual permission confinement</b>: When running on behalf of a script with an explicit
 *       permission subset, the session exposes a narrowed {@link PluginContext} proxy whose
 *       effective permissions are the intersection of the script's manifest and the calling
 *       plugin's granted permissions, and intercepts unauthorized domain access at the gateway.</li>
 *   <li><b>Swing EDT deadlock immunity</b>: UI/model calls marshal onto the UI thread via
 *       {@link PluginContext#uiScheduler()} with bounded timeouts and cancellation; reverse Java
 *       &rarr; Python callbacks (UI actions, {@code EventBus} listeners) dispatch asynchronously
 *       off the EDT without blocking host rendering.</li>
 *   <li><b>Deferred-commit transactions</b>: Python {@code authoring_transaction(label)} batches
 *       execute read-only calls live while queuing mutating operations with symbolic {@code $tx_ref}
 *       result handles, committing atomically inside a single bounded UI-thread
 *       {@link AuthoringTransactionService} callback rather than holding an open EDT lock across
 *       IPC round-trips.</li>
 * </ol>
 *
 * <p>Bridge Protocol v2 wire envelopes supported by this session:
 * <ul>
 *   <li>{@code {"$tx_ref": opIndex}}: Symbolic reference to a prior batch mutation result.</li>
 *   <li>{@code {"$map": [[k, v], ...]}}: Typed entry-pair map preserving non-string keys.</li>
 *   <li>{@code {"$err": javaType, "msg": message}}: Marshaled {@link Throwable} payload.</li>
 *   <li>{@code {"$fut": handleId, "done": boolean, ...}}: Non-blocking handle-backed
 *       {@link CompletionStage} proxy paired with {@code FUT_DONE} / {@code FUT_CANCEL} frames.</li>
 *   <li>{@code {"$p": token, "v": displayPath}}: Session-scoped unforgeable host {@link Path}
 *       token envelope enabling read-only snapshot round-tripping without guest path forging.</li>
 * </ul>
 */
public final class PythonSdkGatewaySession implements SdkValueBridge {

    /** Default bounded timeout for a single UI-thread marshaled SDK operation. */
    public static final Duration DEFAULT_UI_TIMEOUT = Duration.ofSeconds(15);

    /** Default bounded timeout for a synchronous Java-to-Python callback round-trip. */
    public static final Duration DEFAULT_CALLBACK_TIMEOUT = Duration.ofSeconds(10);

    /** Strict short timeout for synchronous Java-to-Python callbacks invoked on the Swing EDT. */
    public static final Duration DEFAULT_EDT_CALLBACK_TIMEOUT = Duration.ofMillis(250);

    /** Maximum operations allowed inside a single deferred-commit transaction batch. */
    public static final int MAX_TRANSACTION_BATCH_OPS = 16_384;

    /** Default chunk size in bytes advertised for {@code $stream} handles. */
    public static final int DEFAULT_STREAM_CHUNK_BYTES = 256 * 1024;

    /** Hard upper bound in bytes for a single {@code STREAM_READ} request. */
    public static final int MAX_STREAM_CHUNK_BYTES = 4 * 1024 * 1024;

    /** Maximum host-issued {@link Path} tokens retained concurrently in a single gateway session. */
    public static final int MAX_ISSUED_PATH_TOKENS = 4_096;

    private static final int PATH_TOKEN_BYTES = 24;
    private static final int OUTPUT_STREAM_BUFFER_BYTES = 8 * 1024;
    private static final int SIGNED_LONG_BIT_LENGTH = 63;
    private static final long MAX_LONG_DECIMAL_DIGITS = 19L;
    private static final SecureRandom PATH_TOKEN_RANDOM = new SecureRandom();
    private static final String CLOSE_MEMBER_NAME = "close";
    private static final String UNREGISTER_MEMBER_NAME = "unregister";
    private static final String DISMISS_MEMBER_NAME = "dismiss";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String UI_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.ui.";
    private static final String MENU_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.menu.";
    private static final Runnable WAKEUP_SENTINEL = () -> {};
    private static final Cleaner CALLBACK_PROXY_CLEANER = Cleaner.create();
    private static final Map<String, Set<String>> CALL_SCOPED_SYNC_CALLBACK_METHODS = Map.of(
            AuthoringTransactionService.class.getName(),
            Set.of("execute", "executeDryRun", "batchStoredSourceWrites"),
            UiScheduler.class.getName(),
            Set.of("callOnUiThread"),
            Parameters.class.getName(),
            Set.of("filter"),
            ModelTextures.class.getName(),
            Set.of("withImageGroup"),
            BoundedInput.class.getName(),
            Set.of("readNBytes"),
            ConstrainedDelaunay.class.getName(),
            Set.of("triangulate"),
            CubismExportTexture.class.getName(),
            Set.of("writePng"),
            CubismExportTexture.PngEncoder.class.getName(),
            Set.of("encodeArgbToStream"));
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final ObjectHandleRegistry.ResolvedHandle NULL_RECEIVER =
            new ObjectHandleRegistry.ResolvedHandle(null, null);
    private static final Set<String> RESERVED_WIRE_TAGS = Set.of(
            "$h", "$t", "$e", "$r", "$cls", "$cb", "$cbm", "$shm", "$arr", "$err", "$map", "$tx_ref", "$fut", "$stream",
            "$p");
    private static final ReflectCaches.PerClassCache<Boolean> ENUM_SERIALIZE_AS_HANDLE =
            ReflectCaches.perClass(PythonSdkGatewaySession::computeSerializeEnumAsHandle);

    private final String ownerId;
    private final PluginContext effectiveContext;
    private final PluginEventBus pluginEventBus;
    private final PluginDescriptor pluginDescriptor;
    private final Set<String> grantedPermissionIds;
    private final PermissionChecker sessionPermissionChecker;
    private final boolean narrowed;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final int owProjectSaveAsUserFileHandleMethodId;
    private final SharedMemoryArena sharedMemory;
    private final CallbackSender callbackSender;
    private final Duration uiTimeout;
    private final Duration callbackTimeout;
    private final Duration edtCallbackTimeout;
    private final long rootContextHandleId;
    private final int[] methodIdRemap;
    private final String[] remappedMemberKeys;
    private final ThreadLocal<Boolean> activeUiTurn = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final ThreadLocal<HandleCapabilityScope> activeCapabilityScope = new ThreadLocal<>();
    private final ThreadLocal<CallCallbackContext> activeCallCallbackContext = new ThreadLocal<>();
    private final AtomicInteger activeEdtCallbacks = new AtomicInteger(0);
    private final CopyOnWriteArrayList<SyncCallbackTurn> activeSyncTurns = new CopyOnWriteArrayList<>();
    private final AtomicBoolean sessionClosed = new AtomicBoolean(false);
    private final SessionRegistrationTracker trackedRegistrations = new SessionRegistrationTracker();
    private final Map<Long, ManagedStream> openStreams = new ConcurrentHashMap<>();
    private final Map<Long, StreamCloseReason> closedStreams = new ConcurrentHashMap<>();
    private final Object pathTokensLock = new Object();
    private final Map<String, IssuedHostPath> issuedHostPaths = new LinkedHashMap<>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, IssuedHostPath> eldest) {
            return size() > MAX_ISSUED_PATH_TOKENS;
        }
    };
    private boolean pathTokensClosed;

    /**
     * Wire return value paired with any call-scoped Python callback identifiers eligible for
     * immediate inline release on the {@code RES} frame.
     *
     * @param wireValue serialized wire return value
     * @param releasedCallbackIds immutable list of Python callback IDs to release inline (empty
     *     when callbacks are owned by a tracked registration or an unmanaged proxy cleaner)
     */
    public record InvokeResponse(Object wireValue, List<Integer> releasedCallbackIds) {
        /**
         * Normalizes {@code releasedCallbackIds} to an immutable list.
         *
         * @param wireValue serialized wire return value
         * @param releasedCallbackIds callback IDs to release inline, or {@code null}
         */
        public InvokeResponse {
            releasedCallbackIds = releasedCallbackIds == null || releasedCallbackIds.isEmpty()
                    ? List.of()
                    : List.copyOf(releasedCallbackIds);
        }
    }

    /**
     * Accepts a reentrant host RPC frame correlated with an active synchronous callback turn so it
     * can execute inline on the blocked callback thread instead of consuming a worker pool thread.
     */
    @FunctionalInterface
    public interface InlineRpcAcceptor {
        /**
         * Attempts to enqueue a reentrant host RPC task onto the active synchronous callback turn.
         *
         * @param rpcTask host RPC dispatch runnable
         * @param onTurnClosed fallback invoked if the turn closes before {@code rpcTask} runs
         * @return {@code true} if the task was accepted for inline pumping, {@code false} if the
         *     turn is no longer accepting inline work and the caller should fall back immediately
         */
        boolean offer(Runnable rpcTask, Runnable onTurnClosed);
    }

    /** Reverse callback sink used to push asynchronous or synchronous callback frames to the Python worker. */
    @FunctionalInterface
    public interface CallbackSender {
        /**
         * Dispatches a reverse callback invocation asynchronously to the Python worker.
         *
         * @param callbackId Python-registered callback identifier
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         */
        void sendAsyncCallback(int callbackId, long rootContextHandleId, List<Object> wireArgs);

        /**
         * Dispatches a reverse callback invocation asynchronously to the Python worker with an
         * optional target method name for multi-method interface dispatch.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         */
        default void sendAsyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs) {
            sendAsyncCallback(callbackId, rootContextHandleId, wireArgs);
        }

        /**
         * Dispatches a reverse callback invocation asynchronously to the Python worker with an
         * optional target method name and optional event diagnostic metadata for one-way failure
         * and slow-delivery telemetry.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param eventTypeName optional concrete {@link EventBus.TurboismEvent} binary class name
         * @param slowThresholdNanos slow-delivery threshold in nanoseconds, or {@code <= 0} when omitted
         */
        default void sendAsyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final String eventTypeName,
                final long slowThresholdNanos) {
            sendAsyncCallback(callbackId, methodName, rootContextHandleId, wireArgs);
        }

        /**
         * Dispatches a reverse callback invocation asynchronously to the Python worker with an
         * optional target method name, event diagnostic metadata, and broker route sequence ID for
         * route-level slow-delivery quarantine tracking.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param eventTypeName optional concrete {@link EventBus.TurboismEvent} binary class name
         * @param slowThresholdNanos slow-delivery threshold in nanoseconds, or {@code <= 0} when omitted
         * @param routeId broker subscription sequence ID, or {@code <= 0} when absent
         */
        default void sendAsyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final String eventTypeName,
                final long slowThresholdNanos,
                final long routeId) {
            sendAsyncCallback(callbackId, methodName, rootContextHandleId, wireArgs, eventTypeName, slowThresholdNanos);
        }

        /**
         * Dispatches a reverse callback invocation synchronously to the Python worker and waits
         * up to {@code timeout} for the correlated {@code CBR} response.
         *
         * @param callbackId Python-registered callback identifier
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param timeout strict per-call wait timeout
         * @return raw wire return value from Python
         * @throws Exception if the callback fails, times out, or the worker disconnects
         */
        default Object sendSyncCallback(
                final int callbackId,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final Duration timeout)
                throws Exception {
            throw new UnsupportedOperationException("Synchronous Python callbacks are not supported");
        }

        /**
         * Dispatches a reverse callback invocation synchronously with an optional method name and
         * waits up to {@code timeout} for the correlated {@code CBR} response.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param timeout strict per-call wait timeout
         * @return raw wire return value from Python
         * @throws Exception if the callback fails, times out, or the worker disconnects
         */
        default Object sendSyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final Duration timeout)
                throws Exception {
            return sendSyncCallback(callbackId, rootContextHandleId, wireArgs, timeout);
        }

        /**
         * Starts a synchronous callback round-trip without blocking the calling thread, returning a
         * future completed when the correlated {@code CBR} frame arrives. Returns {@code null} when
         * the sender only implements blocking {@link #sendSyncCallback}.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param timeout strict per-call wait timeout
         * @return future completed with the raw wire return value, or {@code null} if unsupported
         */
        default CompletableFuture<Object> startSyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final Duration timeout) {
            return null;
        }

        /**
         * Starts a synchronous callback round-trip without blocking the calling thread, registering
         * {@code inlineRpcAcceptor} before transmitting the {@code CB} frame so correlated
         * reentrant RPC frames can pump inline on the blocked callback thread.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param timeout strict per-call wait timeout
         * @param inlineRpcAcceptor sink that accepts correlated reentrant host RPC tasks for inline pumping
         * @return future completed with the raw wire return value, or {@code null} if unsupported
         */
        default CompletableFuture<Object> startSyncCallback(
                final int callbackId,
                final String methodName,
                final long rootContextHandleId,
                final List<Object> wireArgs,
                final Duration timeout,
                final InlineRpcAcceptor inlineRpcAcceptor) {
            return startSyncCallback(callbackId, methodName, rootContextHandleId, wireArgs, timeout);
        }

        /**
         * Pushes an asynchronous {@code FUT_DONE} completion frame for a handle-backed
         * {@link CompletionStage} to the Python worker.
         *
         * @param futureHandleId handle ID registered for the {@link CompletionStage}
         * @param ok {@code true} on normal completion, {@code false} on failure or cancellation
         * @param wireValue serialized return value when {@code ok} is {@code true}
         * @param wireError error payload map when {@code ok} is {@code false}
         */
        default void sendFutureCompleted(
                final long futureHandleId,
                final boolean ok,
                final Object wireValue,
                final Map<String, Object> wireError) {
            // Optional notification hook; no-op for unit-test callback stubs
        }

        /**
         * Pushes a one-way {@code CB_RELEASE} notification instructing the Python worker to
         * release the given callback identifiers when their backing host registration closes.
         *
         * @param callbackIds non-empty list of Python callback IDs to release
         */
        default void sendReleaseCallbacks(final List<Integer> callbackIds) {
            // Optional notification hook; no-op for unit-test callback stubs
        }

        /**
         * Enqueues a non-blocking one-way {@code CB_RELEASE} notification (for example from a JVM
         * {@link Cleaner} action) without blocking the caller thread.
         *
         * @param callbackIds non-empty list of Python callback IDs to release
         */
        default void sendReleaseCallbacksAsync(final List<Integer> callbackIds) {
            sendReleaseCallbacks(callbackIds);
        }
    }

    /**
     * Creates a gateway session bound to {@code ownerId}'s handle bucket.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry (bucket must already be opened for {@code ownerId})
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena for zero-copy numerical buffers
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     */
    public PythonSdkGatewaySession(
            final String ownerId,
            final PluginContext callerContext,
            final Set<String> allowedPermissions,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final CallbackSender callbackSender,
            final Duration uiTimeout) {
        this(
                ownerId,
                callerContext,
                allowedPermissions,
                handles,
                dispatcher,
                sharedMemory,
                callbackSender,
                uiTimeout,
                DEFAULT_CALLBACK_TIMEOUT);
    }

    /**
     * Creates a gateway session with an explicit synchronous callback timeout.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry (bucket must already be opened for {@code ownerId})
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena for zero-copy numerical buffers
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     * @param callbackTimeout strict per-call timeout for synchronous non-void Python callbacks
     */
    public PythonSdkGatewaySession(
            final String ownerId,
            final PluginContext callerContext,
            final Set<String> allowedPermissions,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final CallbackSender callbackSender,
            final Duration uiTimeout,
            final Duration callbackTimeout) {
        this(
                ownerId,
                callerContext,
                allowedPermissions,
                handles,
                dispatcher,
                sharedMemory,
                callbackSender,
                uiTimeout,
                callbackTimeout,
                null,
                null);
    }

    /**
     * Creates a gateway session with an explicit synchronous callback timeout and an optional
     * startup-negotiated method-ID remap table for version-skewed Python SDK wheels.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry (bucket must already be opened for {@code ownerId})
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena for zero-copy numerical buffers
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     * @param callbackTimeout strict per-call timeout for synchronous non-void Python callbacks
     * @param methodIdRemap optional flat array mapping worker method IDs to host method IDs ({@code -1} if absent), or {@code null} when matched
     * @param remappedMemberKeys optional worker canonical member keys aligned with {@code methodIdRemap} for diagnostics, or {@code null}
     */
    public PythonSdkGatewaySession(
            final String ownerId,
            final PluginContext callerContext,
            final Set<String> allowedPermissions,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final CallbackSender callbackSender,
            final Duration uiTimeout,
            final Duration callbackTimeout,
            final int[] methodIdRemap,
            final String[] remappedMemberKeys) {
        this(
                ownerId,
                callerContext,
                allowedPermissions,
                handles,
                dispatcher,
                sharedMemory,
                callbackSender,
                uiTimeout,
                callbackTimeout,
                methodIdRemap,
                remappedMemberKeys,
                null);
    }

    /**
     * Creates a gateway session with an explicit synchronous callback timeout, optional method-ID
     * remap table, and optional approved {@link PluginDescriptor} event-contract context.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry (bucket must already be opened for {@code ownerId})
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena for zero-copy numerical buffers
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     * @param callbackTimeout strict per-call timeout for synchronous non-void Python callbacks
     * @param methodIdRemap optional flat array mapping worker method IDs to host method IDs ({@code -1} if absent), or {@code null} when matched
     * @param remappedMemberKeys optional worker canonical member keys aligned with {@code methodIdRemap} for diagnostics, or {@code null}
     * @param pluginDescriptor optional approved plugin descriptor carrying event contracts, or {@code null} to use {@code callerContext.descriptor()}
     */
    public PythonSdkGatewaySession(
            final String ownerId,
            final PluginContext callerContext,
            final Set<String> allowedPermissions,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final CallbackSender callbackSender,
            final Duration uiTimeout,
            final Duration callbackTimeout,
            final int[] methodIdRemap,
            final String[] remappedMemberKeys,
            final PluginDescriptor pluginDescriptor) {
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(callerContext, "callerContext");
        this.pluginEventBus = unwrapPluginEventBus(callerContext.eventBus());
        this.pluginDescriptor = pluginDescriptor != null ? pluginDescriptor : callerContext.descriptor();
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.owProjectSaveAsUserFileHandleMethodId = this.dispatcher.resolveMethodId(
                OwProjectService.class.getName(), "saveProjectAs", UserFileHandle.class);
        this.sharedMemory = sharedMemory;
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
        this.uiTimeout = Objects.requireNonNull(uiTimeout, "uiTimeout");
        this.callbackTimeout = Objects.requireNonNull(callbackTimeout, "callbackTimeout");
        this.methodIdRemap = methodIdRemap == null ? null : methodIdRemap.clone();
        this.remappedMemberKeys = remappedMemberKeys == null ? null : remappedMemberKeys.clone();
        if (uiTimeout.isZero() || uiTimeout.isNegative()) {
            throw new IllegalArgumentException("uiTimeout must be positive");
        }
        if (callbackTimeout.isZero() || callbackTimeout.isNegative()) {
            throw new IllegalArgumentException("callbackTimeout must be positive");
        }
        this.edtCallbackTimeout = callbackTimeout.compareTo(DEFAULT_EDT_CALLBACK_TIMEOUT) < 0
                ? callbackTimeout
                : DEFAULT_EDT_CALLBACK_TIMEOUT;
        final Set<String> callerGranted = new LinkedHashSet<>();
        for (PluginPermission p : callerContext.permissions()) {
            callerGranted.add(p.id());
        }
        if (allowedPermissions == null) {
            this.narrowed = false;
            this.grantedPermissionIds = Set.copyOf(callerGranted);
            this.sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(this.grantedPermissionIds);
            this.effectiveContext = callerContext;
        } else {
            for (String requested : allowedPermissions) {
                if (!callerGranted.contains(requested)) {
                    throw new CubismPermissionException("Calling plugin '"
                            + callerContext.descriptor().id()
                            + "' is not granted script permission: "
                            + requested);
                }
            }
            this.narrowed = true;
            this.grantedPermissionIds = Set.copyOf(allowedPermissions);
            this.sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(this.grantedPermissionIds);
            this.effectiveContext = GatewayPermissionPolicy.narrowContext(callerContext, this.grantedPermissionIds);
        }
        this.rootContextHandleId = handles.register(this.ownerId, this.effectiveContext, PluginContext.class.getName());
        handles.registerReleaseHook(this.ownerId, this::close);
    }

    /**
     * Closes session-local state such as issued host {@link Path} tokens and every {@link
     * Registration} handle this session exported to the Python worker.
     *
     * <p>Tracked registrations are released in reverse creation order so a later registration never
     * outlives the earlier one it was derived from, and a single failing {@code close()} never
     * blocks the remaining handles. A registration may outlive the Python-side handle that created
     * it (scripts routinely discard the returned handle before CPython collects it), so this drain
     * is the only deterministic release path for programmatic subscriptions and registrations.</p>
     *
     * <p>This method is idempotent and is also triggered automatically when the bound
     * {@link ObjectHandleRegistry} owner bucket is released.</p>
     */
    public void close() {
        sessionClosed.set(true);
        final IllegalStateException closeAbort =
                new IllegalStateException("Gateway session closed during synchronous callback for owner: " + ownerId);
        for (SyncCallbackTurn turn : activeSyncTurns) {
            turn.abort(closeAbort);
        }
        closeTrackedRegistrations(trackedRegistrations.drainAll());
        synchronized (pathTokensLock) {
            pathTokensClosed = true;
            issuedHostPaths.clear();
        }
    }

    /**
     * Marks the start of a Python plugin's {@code enable()} phase so that {@link
     * #closeEnablePhaseRegistrations()} releases exactly the registrations created while the plugin
     * was enabled, leaving {@code init()} registrations for the full session close.
     */
    public void beginEnablePhase() {
        trackedRegistrations.beginEnablePhase();
    }

    /**
     * Closes every {@link Registration} handle created since the last {@link #beginEnablePhase()}.
     *
     * <p>Called when a Python plugin starts disabling, so a disabled plugin stops receiving events
     * and stops holding host registrations before it is enabled again.</p>
     */
    public void closeEnablePhaseRegistrations() {
        closeTrackedRegistrations(trackedRegistrations.drainEnablePhase());
    }

    /**
     * Returns the number of exported {@link Registration} handles still owned by this session.
     *
     * @return live tracked registration count
     */
    public int liveRegistrationCount() {
        return trackedRegistrations.size();
    }

    private void closeTrackedRegistrations(final List<SessionRegistrationTracker.TrackedEntry> drained) {
        if (drained.isEmpty()) {
            return;
        }
        final LinkedHashSet<Integer> callbacksToRelease = new LinkedHashSet<>();
        for (SessionRegistrationTracker.TrackedEntry entry : drained) {
            closeTrackedHandleDeterministically(entry.closeable());
            callbacksToRelease.addAll(entry.callbackIds());
        }
        notifyReleaseCallbacks(callbacksToRelease);
    }

    private void notifyReleaseCallbacks(final Collection<Integer> callbackIds) {
        if (callbackIds == null || callbackIds.isEmpty()) {
            return;
        }
        try {
            callbackSender.sendReleaseCallbacks(List.copyOf(callbackIds));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort one-way notification; worker teardown or phase cleanup remains safe.
        }
    }

    private void closeTrackedHandleDeterministically(final AutoCloseable handle) {
        if (handle == null) {
            return;
        }
        if (requiresUiThreadForClose(handle) && !SwingUtilities.isEventDispatchThread()) {
            EdtDispatch.runEventually(
                    "python sdk gateway handle close", uiTimeout, () -> closeTrackedHandleQuietly(handle));
            return;
        }
        closeTrackedHandleQuietly(handle);
    }

    private static void closeTrackedHandleQuietly(final AutoCloseable handle) {
        try {
            handle.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort deterministic cleanup: one failed handle never blocks the rest.
        }
    }

    static boolean isExplicitlyExcludedCloseableType(final Class<?> type) {
        if (type == null || !AutoCloseable.class.isAssignableFrom(type)) {
            return false;
        }
        // Explicitly exclude shared host/plugin containers, registries, and runtime-owned tool
        // activation brushes so plugin disable or session teardown can never close shared or
        // runtime-owned infrastructure.
        return DisposableScope.class.isAssignableFrom(type)
                || MeshToolRegistry.class.isAssignableFrom(type)
                || ModelingToolRegistry.class.isAssignableFrom(type)
                || AutoMeshAlgorithmRegistry.class.isAssignableFrom(type)
                || TemporaryDeformToolRegistry.class.isAssignableFrom(type)
                || MeshBrush.class.isAssignableFrom(type)
                || ModelingBrush.class.isAssignableFrom(type);
    }

    static boolean isSessionOwnedCloseableType(final Class<?> type) {
        if (type == null || !AutoCloseable.class.isAssignableFrom(type)) {
            return false;
        }
        if (isExplicitlyExcludedCloseableType(type)) {
            return false;
        }
        return Registration.class.isAssignableFrom(type)
                || OwPreviewService.CameraScaleSubscription.class.isAssignableFrom(type)
                || FileChooserHistoryService.Registration.class.isAssignableFrom(type)
                || OwnedModel.class.isAssignableFrom(type)
                || OwnedMoc.class.isAssignableFrom(type)
                || PreviewFrameSource.class.isAssignableFrom(type)
                || MeshCanvasSession.class.isAssignableFrom(type)
                || HostViewPanelHandle.class.isAssignableFrom(type)
                || CubismModel.ReadScope.class.isAssignableFrom(type)
                || UserFileHandle.class.isAssignableFrom(type)
                || TurboismProgressDialog.class.isAssignableFrom(type)
                || TaskHandle.class.isAssignableFrom(type)
                || AsyncHostReadHandle.class.isAssignableFrom(type)
                || ScriptRunHandle.class.isAssignableFrom(type)
                || BoundedLineReader.class.isAssignableFrom(type);
    }

    private static boolean isSessionOwnedCloseable(final Object value) {
        return value instanceof AutoCloseable && isSessionOwnedCloseableType(value.getClass());
    }

    private static boolean isExplicitCloseMember(final Object receiver, final String member) {
        if (CLOSE_MEMBER_NAME.equals(member)) {
            return true;
        }
        if (UNREGISTER_MEMBER_NAME.equals(member)) {
            return receiver instanceof FileChooserHistoryService.Registration;
        }
        return DISMISS_MEMBER_NAME.equals(member)
                && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle);
    }

    private void untrackIfExplicitClose(final Object receiver, final String member) {
        if (receiver instanceof AutoCloseable closeable && isExplicitCloseMember(receiver, member)) {
            untrackAndReleaseCallbacks(closeable);
        }
    }

    private void untrackAndReleaseCallbacks(final AutoCloseable closeable) {
        final SessionRegistrationTracker.TrackedEntry removed = trackedRegistrations.untrackEntry(closeable);
        if (removed != null) {
            notifyReleaseCallbacks(removed.callbackIds());
        }
    }

    private static Object[] toArgArray(final List<?> wireArgs) {
        return (wireArgs == null || wireArgs.isEmpty()) ? EMPTY_ARGS : wireArgs.toArray();
    }

    private static List<Integer> extractWireCallbackIds(final Object... args) {
        if (args == null || args.length == 0) {
            return List.of();
        }
        LinkedHashSet<Integer> found = null;
        for (Object arg : args) {
            found = collectWireCallbackIds(arg, found);
        }
        return found == null ? List.of() : List.copyOf(found);
    }

    private static LinkedHashSet<Integer> collectWireCallbackIds(final Object wireValue, LinkedHashSet<Integer> out) {
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$cb") instanceof Number cbNum) {
                if (out == null) {
                    out = new LinkedHashSet<>(4);
                }
                out.add(cbNum.intValue());
                return out;
            }
            if (map.get("$cbm") instanceof Map<?, ?> methodMap) {
                for (Object value : methodMap.values()) {
                    if (value instanceof Number cbNum) {
                        if (out == null) {
                            out = new LinkedHashSet<>(4);
                        }
                        out.add(cbNum.intValue());
                    }
                }
                return out;
            }
            for (Object value : map.values()) {
                out = collectWireCallbackIds(value, out);
            }
            return out;
        }
        if (wireValue instanceof List<?> list) {
            for (Object item : list) {
                out = collectWireCallbackIds(item, out);
            }
        }
        return out;
    }

    private <T> T withCallCallbackContext(final CallCallbackContext context, final Callable<T> action)
            throws Exception {
        final CallCallbackContext previous = activeCallCallbackContext.get();
        if (previous == context) {
            return action.call();
        }
        if (context == null) {
            activeCallCallbackContext.remove();
        } else {
            activeCallCallbackContext.set(context);
        }
        try {
            return action.call();
        } finally {
            if (previous == null) {
                activeCallCallbackContext.remove();
            } else {
                activeCallCallbackContext.set(previous);
            }
        }
    }

    private record CallExecutionContext(HandleCapabilityScope capabilityScope, CallCallbackContext callbackContext) {}

    private <T> T withExecutionContext(final CallExecutionContext executionContext, final Callable<T> action)
            throws Exception {
        if (executionContext == null) {
            return action.call();
        }
        return withCallCallbackContext(
                executionContext.callbackContext(),
                () -> withCapabilityScope(executionContext.capabilityScope(), action));
    }

    private static boolean isCallScopedSynchronousMethod(
            final String ownerBinaryName, final Object receiver, final String memberName) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        if (ownerBinaryName != null && !ownerBinaryName.isEmpty()) {
            final Set<String> allowed = CALL_SCOPED_SYNC_CALLBACK_METHODS.get(ownerBinaryName);
            if (allowed != null && allowed.contains(memberName)) {
                return true;
            }
        }
        if (receiver instanceof AuthoringTransactionService) {
            return CALL_SCOPED_SYNC_CALLBACK_METHODS
                    .get(AuthoringTransactionService.class.getName())
                    .contains(memberName);
        }
        if (receiver instanceof UiScheduler) {
            return CALL_SCOPED_SYNC_CALLBACK_METHODS
                    .get(UiScheduler.class.getName())
                    .contains(memberName);
        }
        if (receiver instanceof Parameters) {
            return CALL_SCOPED_SYNC_CALLBACK_METHODS
                    .get(Parameters.class.getName())
                    .contains(memberName);
        }
        if (receiver instanceof ModelTextures) {
            return CALL_SCOPED_SYNC_CALLBACK_METHODS
                    .get(ModelTextures.class.getName())
                    .contains(memberName);
        }
        return false;
    }

    private static final class CallCallbackContext {
        private final LazyCallbackIds lazyCallbackIds;
        private final boolean callScopedOneShot;
        private List<ArmedCleanable> pendingCleanables;
        private List<DeferredProxyRegistration> deferredProxies;
        private List<PythonCallbackOutputStream> outputStreams;
        private boolean trackedByRegistration;

        private CallCallbackContext(final LazyCallbackIds lazyCallbackIds, final boolean callScopedOneShot) {
            this.lazyCallbackIds = lazyCallbackIds;
            this.callScopedOneShot = callScopedOneShot;
        }

        private List<Integer> resolveCallbackIds() {
            return lazyCallbackIds != null ? lazyCallbackIds.resolve() : List.of();
        }

        private synchronized boolean isTrackedByRegistration() {
            return trackedByRegistration;
        }

        private synchronized void registerOutputStream(final PythonCallbackOutputStream stream) {
            if (outputStreams == null) {
                outputStreams = new ArrayList<>(1);
            }
            outputStreams.add(stream);
        }

        private void flushOutputStreams() throws IOException {
            final List<PythonCallbackOutputStream> toFlush;
            synchronized (this) {
                if (outputStreams == null || outputStreams.isEmpty()) {
                    return;
                }
                toFlush = outputStreams;
                outputStreams = null;
            }
            for (PythonCallbackOutputStream stream : toFlush) {
                stream.flushBufferedOnly();
            }
        }

        private void registerCleanable(final ArmedCleanable cleanable) {
            final boolean alreadyTracked;
            synchronized (this) {
                alreadyTracked = trackedByRegistration;
                if (!alreadyTracked) {
                    if (pendingCleanables == null) {
                        pendingCleanables = new ArrayList<>(2);
                    }
                    pendingCleanables.add(cleanable);
                }
            }
            if (alreadyTracked) {
                cleanable.disarm();
            }
        }

        private synchronized void recordDeferredProxy(final Object proxy, final List<Integer> proxyCallbackIds) {
            if (trackedByRegistration) {
                return;
            }
            if (deferredProxies == null) {
                deferredProxies = new ArrayList<>(2);
            }
            deferredProxies.add(new DeferredProxyRegistration(proxy, List.copyOf(proxyCallbackIds)));
        }

        private void armDeferredCleanables(final AtomicBoolean sessionClosed, final CallbackSender callbackSender) {
            final List<DeferredProxyRegistration> toArm;
            synchronized (this) {
                if (deferredProxies == null || deferredProxies.isEmpty()) {
                    return;
                }
                toArm = List.copyOf(deferredProxies);
                deferredProxies.clear();
            }
            for (DeferredProxyRegistration registration : toArm) {
                final AtomicBoolean active = new AtomicBoolean(true);
                CALLBACK_PROXY_CLEANER.register(
                        registration.proxy(),
                        new CallbackProxyCleanerAction(
                                active, sessionClosed, callbackSender, registration.callbackIds()));
            }
        }

        private void markTrackedByRegistration() {
            final List<ArmedCleanable> toDisarm;
            synchronized (this) {
                trackedByRegistration = true;
                if (deferredProxies != null) {
                    deferredProxies.clear();
                }
                if (pendingCleanables != null && !pendingCleanables.isEmpty()) {
                    toDisarm = List.copyOf(pendingCleanables);
                    pendingCleanables.clear();
                } else {
                    toDisarm = List.of();
                }
            }
            for (ArmedCleanable cleanable : toDisarm) {
                cleanable.disarm();
            }
        }

        private void disarmPendingCleanables() {
            final List<ArmedCleanable> toDisarm;
            synchronized (this) {
                if (deferredProxies != null) {
                    deferredProxies.clear();
                }
                if (pendingCleanables != null && !pendingCleanables.isEmpty()) {
                    toDisarm = List.copyOf(pendingCleanables);
                    pendingCleanables.clear();
                } else {
                    toDisarm = List.of();
                }
            }
            for (ArmedCleanable cleanable : toDisarm) {
                cleanable.disarm();
            }
        }
    }

    private record DeferredProxyRegistration(Object proxy, List<Integer> callbackIds) {}

    private static final class ArmedCleanable {
        private final AtomicBoolean active;
        private final Cleaner.Cleanable cleanable;

        private ArmedCleanable(final AtomicBoolean active, final Cleaner.Cleanable cleanable) {
            this.active = active;
            this.cleanable = cleanable;
        }

        private void disarm() {
            if (active.compareAndSet(true, false)) {
                cleanable.clean();
            }
        }
    }

    private static final class CallbackProxyCleanerAction implements Runnable {
        private final AtomicBoolean active;
        private final AtomicBoolean sessionClosed;
        private final CallbackSender callbackSender;
        private final List<Integer> callbackIds;

        private CallbackProxyCleanerAction(
                final AtomicBoolean active,
                final AtomicBoolean sessionClosed,
                final CallbackSender callbackSender,
                final List<Integer> callbackIds) {
            this.active = active;
            this.sessionClosed = sessionClosed;
            this.callbackSender = callbackSender;
            this.callbackIds = List.copyOf(callbackIds);
        }

        @Override
        public void run() {
            if (!active.compareAndSet(true, false) || sessionClosed.get() || callbackIds.isEmpty()) {
                return;
            }
            try {
                callbackSender.sendReleaseCallbacksAsync(callbackIds);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                // Best-effort one-way cleanup on GC; worker teardown or phase cleanup remains safe.
            }
        }
    }

    private static final class LazyCallbackIds {
        private final Object[] args;
        private List<Integer> resolved;

        private LazyCallbackIds(final Object[] args) {
            this.args = args;
        }

        private synchronized List<Integer> resolve() {
            if (resolved == null) {
                resolved = extractWireCallbackIds(args);
            }
            return resolved;
        }
    }

    /**
     * Returns the handle-registry owner identifier bound to this gateway session.
     *
     * @return owner identifier
     */
    public String ownerId() {
        return ownerId;
    }

    /**
     * Returns the handle ID allocated for this session's root {@link PluginContext}.
     *
     * @return positive handle ID
     */
    public long rootContextHandleId() {
        return rootContextHandleId;
    }

    /**
     * Returns the approved {@link PluginDescriptor} event-contract context bound to this session.
     *
     * @return approved plugin descriptor
     */
    public PluginDescriptor pluginDescriptor() {
        return pluginDescriptor;
    }

    /**
     * Reports whether this session translates incoming worker method IDs through a startup remap
     * table.
     *
     * @return {@code true} when a non-null remap table is active, {@code false} on matched versions
     */
    public boolean hasMethodIdRemap() {
        return methodIdRemap != null;
    }

    private int translateMethodId(final int incomingMethodId) {
        if (methodIdRemap == null) {
            return incomingMethodId;
        }
        if (incomingMethodId < 0 || incomingMethodId >= methodIdRemap.length) {
            throw new IllegalArgumentException(
                    "Unmapped SDK methodId " + incomingMethodId + " (remap table size: " + methodIdRemap.length + ")");
        }
        final int hostMethodId = methodIdRemap[incomingMethodId];
        if (hostMethodId < 0) {
            final String missingKey = (remappedMemberKeys != null
                            && incomingMethodId < remappedMemberKeys.length
                            && remappedMemberKeys[incomingMethodId] != null
                            && !remappedMemberKeys[incomingMethodId].isEmpty())
                    ? remappedMemberKeys[incomingMethodId]
                    : ("#" + incomingMethodId);
            throw new IllegalArgumentException("SDK member is not available in this host runtime: " + missingKey);
        }
        return hostMethodId;
    }

    /**
     * Handles a direct {@code methodId} invocation frame ({@code INV}).
     *
     * @param methodId build-time method identifier
     * @param handleId receiver handle ID, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if permission checks, UI dispatch, or the target method fail
     */
    public Object handleInvoke(final int methodId, final Long handleId, final List<?> wireArgs) throws Exception {
        return handleInvoke(methodId, (Object) handleId, wireArgs);
    }

    /**
     * Handles a direct {@code methodId} invocation frame ({@code INV}) with either a numeric
     * handle ID or a value-marshaled receiver ({@code $r} record map or {@code $e} enum token).
     *
     * @param methodId build-time method identifier
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if receiver decoding, permission checks, UI dispatch, or the target method fail
     */
    public Object handleInvoke(final int methodId, final Object wireReceiver, final List<?> wireArgs) throws Exception {
        return handleInvokeWithMetadata(methodId, wireReceiver, wireArgs).wireValue();
    }

    /**
     * Handles a direct {@code methodId} invocation frame ({@code INV}) and returns both the
     * serialized wire result and any call-scoped callback IDs eligible for inline release on the
     * {@code RES} frame.
     *
     * @param methodId build-time method identifier
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return wire return value and inline callback release metadata
     * @throws Exception if receiver decoding, permission checks, UI dispatch, or the target method fail
     */
    public InvokeResponse handleInvokeWithMetadata(
            final int methodId, final Object wireReceiver, final List<?> wireArgs) throws Exception {
        final int hostMethodId = translateMethodId(methodId);
        return invokeResolved(hostMethodId, wireReceiver, wireArgs);
    }

    private InvokeResponse invokeResolved(final int methodId, final Object wireReceiver, final List<?> wireArgs)
            throws Exception {
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver = resolveWireReceiverWithScope(wireReceiver);
        final Object[] args = toArgArray(wireArgs);
        return invokeWithResolvedReceiver(
                methodId, resolvedReceiver.target(), resolvedReceiver.capabilityScope(), args, null);
    }

    private static boolean mayContainWireCallback(final Object[] args) {
        if (args == null || args.length == 0) {
            return false;
        }
        for (Object arg : args) {
            if (arg == null
                    || arg instanceof Number
                    || arg instanceof Boolean
                    || arg instanceof String
                    || arg instanceof byte[]) {
                continue;
            }
            if (arg instanceof LinkedHashMap<?, ?> map) {
                final int size = map.size();
                if (size == 0) {
                    continue;
                }
                if (size == 1
                        && (map.get("$h") instanceof Number
                                || map.get("$cls") instanceof String
                                || map.get("$fut") instanceof Number
                                || map.get("$stream") instanceof Number)) {
                    continue;
                }
                if (size == 2 && map.get("$e") instanceof String && map.get("v") instanceof String) {
                    continue;
                }
                return true;
            }
            if (arg instanceof Map<?, ?> map) {
                if (map.isEmpty()) {
                    continue;
                }
                return true;
            }
            if (arg instanceof List<?> list) {
                final int size = list.size();
                if (size == 0) {
                    continue;
                }
                if (size <= 16 && isScalarOnlyList(list)) {
                    continue;
                }
                return true;
            }
        }
        return false;
    }

    private static boolean isScalarOnlyList(final List<?> list) {
        for (int i = 0, size = list.size(); i < size; i++) {
            final Object item = list.get(i);
            if (!(item == null
                    || item instanceof Boolean
                    || item instanceof Number
                    || item instanceof String
                    || item instanceof byte[])) {
                return false;
            }
        }
        return true;
    }

    private InvokeResponse invokeWithResolvedReceiver(
            final int methodId,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final LazyCallbackIds sharedCallbackIds)
            throws Exception {
        final String member = dispatcher.memberName(methodId);
        final String ownerBinaryName = dispatcher.ownerBinaryName(methodId);
        final LazyCallbackIds lazyCallbackIds = sharedCallbackIds != null
                ? sharedCallbackIds
                : (mayContainWireCallback(args) ? new LazyCallbackIds(args) : null);
        final boolean callScopedOneShot =
                lazyCallbackIds != null && isCallScopedSynchronousMethod(ownerBinaryName, receiver, member);
        final CallCallbackContext callbackContext =
                lazyCallbackIds == null ? null : new CallCallbackContext(lazyCallbackIds, callScopedOneShot);
        try {
            final CallCallbackContext previousCallbackContext = activeCallCallbackContext.get();
            final boolean callbackContextChanged = previousCallbackContext != callbackContext;
            if (callbackContextChanged) {
                if (callbackContext == null) {
                    activeCallCallbackContext.remove();
                } else {
                    activeCallCallbackContext.set(callbackContext);
                }
            }
            try {
                final HandleCapabilityScope callScope = receiver == null
                        ? checkStaticCallPermissions(ownerBinaryName, member, args, dispatcher.isStaticCall(methodId))
                        : checkReceiverPermissions(
                                receiver, receiverScope, member, args.length, dispatcher.isReadOnly(methodId));
                enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, args);
                final Object effectiveReceiver = receiver instanceof EventBus bus ? effectiveEventBus(bus) : receiver;
                if (effectiveReceiver instanceof EventBus bus) {
                    if ("subscribe".equals(member) && args.length >= 2) {
                        enforceEventBusSubscribeType(args[0]);
                    }
                    if ("publishCustom".equals(member) && args.length == 2) {
                        invokePublishCustomEvent(bus, callScope, args);
                        return new InvokeResponse(null, List.of());
                    }
                }
                final SyncCallbackTurn scopedTurn = findScopedEventTurn(receiver);
                if (scopedTurn != null) {
                    final CallExecutionContext executionContext = new CallExecutionContext(callScope, callbackContext);
                    final Object raw = scopedTurn.executeOnOwnerThread(
                            () -> withExecutionContext(
                                    executionContext, () -> dispatcher.invoke(methodId, effectiveReceiver, args, this)),
                            callbackTimeout);
                    untrackIfExplicitClose(receiver, member);
                    return finalizeInvokeResponseInScope(raw, callbackContext, callScope);
                }
                if (dispatcher.forbidsUiThread(methodId)) {
                    rejectIfUiThreadActiveForOffEdtMethod(member);
                    return invokeDirectInScope(
                            methodId, receiver, effectiveReceiver, member, args, callbackContext, callScope);
                }
                if (dispatcher.requiresUiThread(methodId) && !Boolean.TRUE.equals(activeUiTurn.get())) {
                    final CallExecutionContext executionContext = new CallExecutionContext(callScope, callbackContext);
                    final Callable<Object> call = () -> withExecutionContext(
                            executionContext, () -> dispatcher.invoke(methodId, effectiveReceiver, args, this));
                    final Object raw;
                    if (activeEdtCallbacks.get() > 0) {
                        if (!dispatcher.isReadOnly(methodId)) {
                            rejectIfEdtCallbackActive(member);
                        }
                        final SyncCallbackTurn edtTurn = findActiveEdtTurn();
                        if (edtTurn == null) {
                            rejectIfEdtCallbackActive(member);
                            raw = runOnUiThread(receiver, call);
                        } else {
                            raw = edtTurn.executeOnOwnerThread(() -> withActiveUiTurn(call), edtTurn.remainingNanos());
                        }
                    } else {
                        raw = runOnUiThread(receiver, call);
                    }
                    // Explicit guest-side close/unregister: stop tracking a released handle so long-lived
                    // sessions do not accumulate references to closed handles.
                    untrackIfExplicitClose(receiver, member);
                    return finalizeInvokeResponseInScope(raw, callbackContext, callScope);
                }
                return invokeDirectInScope(
                        methodId, receiver, effectiveReceiver, member, args, callbackContext, callScope);
            } finally {
                if (callbackContextChanged) {
                    if (previousCallbackContext == null) {
                        activeCallCallbackContext.remove();
                    } else {
                        activeCallCallbackContext.set(previousCallbackContext);
                    }
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (callbackContext != null) {
                callbackContext.disarmPendingCleanables();
            }
            if (sharedCallbackIds == null && lazyCallbackIds != null) {
                notifyReleaseCallbacks(lazyCallbackIds.resolve());
            }
            throw failure;
        }
    }

    private void invokePublishCustomEvent(
            final EventBus effectiveBus, final HandleCapabilityScope callScope, final Object[] args) throws Exception {
        final HandleCapabilityScope previousScope = activeCapabilityScope.get();
        final boolean scopeChanged = !Objects.equals(previousScope, callScope);
        final Runnable scopeObserver = scopeChanged ? capabilityScopeMutationObserver : null;
        if (scopeChanged) {
            setActiveCapabilityScope(callScope, scopeObserver);
        }
        try {
            final String eventId = fromWire(args[0], String.class);
            final Map<String, ?> payload = decodeCustomEventPayload(args[1]);
            effectiveBus.publishCustom(eventId, payload);
        } finally {
            if (scopeChanged) {
                setActiveCapabilityScope(previousScope, scopeObserver);
            }
        }
    }

    private InvokeResponse invokeDirectInScope(
            final int methodId,
            final Object receiver,
            final Object effectiveReceiver,
            final String member,
            final Object[] args,
            final CallCallbackContext callbackContext,
            final HandleCapabilityScope callScope)
            throws Exception {
        final HandleCapabilityScope previousScope = activeCapabilityScope.get();
        final boolean scopeChanged = !Objects.equals(previousScope, callScope);
        final Runnable scopeObserver = scopeChanged ? capabilityScopeMutationObserver : null;
        if (scopeChanged) {
            setActiveCapabilityScope(callScope, scopeObserver);
        }
        try {
            final Object raw = dispatcher.invoke(methodId, effectiveReceiver, args, this);
            // Explicit guest-side close/unregister: stop tracking a released handle so long-lived
            // sessions do not accumulate references to closed handles.
            untrackIfExplicitClose(receiver, member);
            return finalizeInvokeResponse(raw, callbackContext);
        } finally {
            if (scopeChanged) {
                setActiveCapabilityScope(previousScope, scopeObserver);
            }
        }
    }

    private InvokeResponse finalizeInvokeResponseInScope(
            final Object raw, final CallCallbackContext callbackContext, final HandleCapabilityScope callScope)
            throws Exception {
        final HandleCapabilityScope previousScope = activeCapabilityScope.get();
        final boolean scopeChanged = !Objects.equals(previousScope, callScope);
        final Runnable scopeObserver = scopeChanged ? capabilityScopeMutationObserver : null;
        if (scopeChanged) {
            setActiveCapabilityScope(callScope, scopeObserver);
        }
        try {
            return finalizeInvokeResponse(raw, callbackContext);
        } finally {
            if (scopeChanged) {
                setActiveCapabilityScope(previousScope, scopeObserver);
            }
        }
    }

    private void setActiveCapabilityScope(final HandleCapabilityScope scope, final Runnable observer) {
        if (scope == null) {
            activeCapabilityScope.remove();
        } else {
            activeCapabilityScope.set(scope);
        }
        if (observer != null) {
            observer.run();
        }
    }

    private InvokeResponse finalizeInvokeResponse(final Object raw, final CallCallbackContext callbackContext)
            throws Exception {
        if (callbackContext != null) {
            callbackContext.flushOutputStreams();
        }
        final Object wireValue = toWire(raw);
        final List<Integer> releasedCallbacks;
        if (callbackContext != null
                && callbackContext.callScopedOneShot
                && !callbackContext.isTrackedByRegistration()) {
            if (!(raw instanceof CompletionStage<?>)) {
                callbackContext.disarmPendingCleanables();
                releasedCallbacks = callbackContext.resolveCallbackIds();
            } else {
                callbackContext.armDeferredCleanables(sessionClosed, callbackSender);
                releasedCallbacks = List.of();
            }
        } else {
            releasedCallbacks = List.of();
        }
        return new InvokeResponse(wireValue, releasedCallbacks);
    }

    private ObjectHandleRegistry.ResolvedHandle resolveWireReceiverWithScope(final Object wireReceiver)
            throws Exception {
        if (wireReceiver == null) {
            return NULL_RECEIVER;
        }
        if (wireReceiver instanceof Number n) {
            return handles.resolveWithScope(ownerId, n.longValue());
        }
        if (wireReceiver instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                return handles.resolveWithScope(ownerId, hid.longValue());
            }
            if (map.get("$r") instanceof String || map.get("$e") instanceof String) {
                return new ObjectHandleRegistry.ResolvedHandle(decodeDynamicWire(map), null);
            }
        }
        throw new IllegalArgumentException("Malformed SDK receiver: " + wireReceiver);
    }

    /**
     * Cancels a handle-backed {@link CompletionStage} future registered in this session.
     *
     * @param futureHandleId registered future handle ID
     * @return {@code true} if the underlying future transitioned to cancelled
     */
    public boolean handleFutureCancel(final long futureHandleId) {
        final Object resolved = handles.resolve(ownerId, futureHandleId);
        if (resolved instanceof CompletableFuture<?> cf) {
            return cf.cancel(true);
        }
        if (resolved instanceof CompletionStage<?> stage) {
            return stage.toCompletableFuture().cancel(true);
        }
        throw new IllegalArgumentException("Handle " + futureHandleId + " is not an async CompletionStage future");
    }

    /**
     * Reads up to {@code maxBytes} from a managed {@link InputStream} handle owned by this session.
     *
     * <p>Chunks at or above {@link SharedMemoryArena#INLINE_ARRAY_THRESHOLD_BYTES} are transferred
     * through the session shared-memory arena when available; smaller chunks transfer inline.
     * Reaching EOF returns an empty {@code byte[]} and deterministically closes and releases the
     * underlying host stream.</p>
     *
     * @param streamHandleId registered stream handle ID
     * @param maxBytes maximum bytes to read (must be in {@code [1, MAX_STREAM_CHUNK_BYTES]})
     * @return inline {@code byte[]} or {@code $shm} slice descriptor, or empty {@code byte[]} at EOF
     * @throws Exception if handle validation, size bounds, or stream I/O fail
     */
    public Object handleStreamRead(final long streamHandleId, final int maxBytes) throws Exception {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("Stream read size must be positive: " + maxBytes);
        }
        if (maxBytes > MAX_STREAM_CHUNK_BYTES) {
            throw new IllegalArgumentException(
                    "Stream read size exceeds maximum of " + MAX_STREAM_CHUNK_BYTES + " bytes: " + maxBytes);
        }
        final ManagedStream managed = openStreams.get(streamHandleId);
        if (managed == null) {
            final StreamCloseReason reason = closedStreams.get(streamHandleId);
            if (reason == StreamCloseReason.EOF) {
                return new byte[0];
            }
            if (reason == StreamCloseReason.EXPLICIT) {
                throw new IllegalStateException("SDK stream handle is closed: " + streamHandleId);
            }
            throw new IllegalArgumentException("Unknown or cross-owner SDK stream handle: " + streamHandleId);
        }
        handles.resolve(ownerId, streamHandleId);
        final int readLimit = sharedMemory != null ? Math.min(maxBytes, sharedMemory.capacity()) : maxBytes;
        final byte[] chunk;
        boolean reachedEof = false;
        synchronized (managed) {
            if (managed.isClosed()) {
                final StreamCloseReason reason = closedStreams.get(streamHandleId);
                if (reason == StreamCloseReason.EOF) {
                    return new byte[0];
                }
                throw new IllegalStateException("SDK stream handle is closed: " + streamHandleId);
            }
            chunk = managed.stream.readNBytes(readLimit);
            if (chunk.length < readLimit) {
                reachedEof = true;
                closedStreams.put(streamHandleId, StreamCloseReason.EOF);
                openStreams.remove(streamHandleId, managed);
            }
        }
        if (reachedEof) {
            handles.release(ownerId, streamHandleId);
            managed.closeQuietly();
        }
        if (chunk.length == 0) {
            return chunk;
        }
        return toWire(chunk);
    }

    /**
     * Idempotently closes and releases a managed {@link InputStream} handle owned by this session.
     *
     * @param streamHandleId registered stream handle ID
     * @return {@code true} if the stream was open and closed by this call, {@code false} if already closed
     */
    public boolean handleStreamClose(final long streamHandleId) {
        final ManagedStream managed = openStreams.remove(streamHandleId);
        if (managed != null) {
            closedStreams.put(streamHandleId, StreamCloseReason.EXPLICIT);
            handles.release(ownerId, streamHandleId);
            managed.closeQuietly();
            return true;
        }
        if (closedStreams.containsKey(streamHandleId)) {
            closedStreams.put(streamHandleId, StreamCloseReason.EXPLICIT);
            return false;
        }
        throw new IllegalArgumentException("Unknown or cross-owner SDK stream handle: " + streamHandleId);
    }

    private Map<String, Object> registerStreamHandle(final InputStream stream) {
        final ManagedStream managed = new ManagedStream(stream);
        final AtomicLong handleIdBox = new AtomicLong(-1L);
        final long handleId = handles.register(ownerId, stream, InputStream.class.getName(), null, () -> {
            final long id = handleIdBox.get();
            if (id >= 0L) {
                openStreams.remove(id, managed);
                closedStreams.putIfAbsent(id, StreamCloseReason.EXPLICIT);
            }
            managed.closeQuietly();
        });
        handleIdBox.set(handleId);
        openStreams.put(handleId, managed);
        if (handles.ownerOf(handleId) == null) {
            openStreams.remove(handleId, managed);
            managed.closeQuietly();
        }
        return Map.of("$stream", handleId, "chunkSize", DEFAULT_STREAM_CHUNK_BYTES);
    }

    private enum StreamCloseReason {
        EOF,
        EXPLICIT
    }

    private static final class ManagedStream {
        private final InputStream stream;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private ManagedStream(final InputStream stream) {
            this.stream = Objects.requireNonNull(stream, "stream");
        }

        private boolean isClosed() {
            return closed.get();
        }

        private void closeQuietly() {
            if (closed.compareAndSet(false, true)) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // Best-effort deterministic close on stream release
                }
            }
        }
    }

    /**
     * Handles a dynamic overload invocation frame ({@code OVL}).
     *
     * @param ownerBinaryName public SDK class binary name
     * @param memberName Java method name or {@code "<init>"}
     * @param handleId receiver handle ID, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if overload resolution, permission checks, or invocation fail
     */
    public Object handleOverload(
            final String ownerBinaryName, final String memberName, final Long handleId, final List<?> wireArgs)
            throws Exception {
        return handleOverload(ownerBinaryName, memberName, (Object) handleId, wireArgs);
    }

    /**
     * Handles a dynamic overload invocation frame ({@code OVL}) with either a numeric handle ID
     * or a value-marshaled receiver ({@code $r} record map or {@code $e} enum token).
     *
     * @param ownerBinaryName public SDK class binary name
     * @param memberName Java method name or {@code "<init>"}
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if receiver decoding, overload resolution, permission checks, or invocation fail
     */
    public Object handleOverload(
            final String ownerBinaryName, final String memberName, final Object wireReceiver, final List<?> wireArgs)
            throws Exception {
        return handleOverloadWithMetadata(ownerBinaryName, memberName, wireReceiver, wireArgs)
                .wireValue();
    }

    /**
     * Handles a dynamic overload invocation frame ({@code OVL}) and returns both the serialized
     * wire result and any call-scoped callback IDs eligible for inline release on the {@code RES}
     * frame.
     *
     * @param ownerBinaryName public SDK class binary name
     * @param memberName Java method name or {@code "<init>"}
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return wire return value and inline callback release metadata
     * @throws Exception if receiver decoding, overload resolution, permission checks, or invocation fail
     */
    public InvokeResponse handleOverloadWithMetadata(
            final String ownerBinaryName, final String memberName, final Object wireReceiver, final List<?> wireArgs)
            throws Exception {
        Objects.requireNonNull(ownerBinaryName, "ownerBinaryName");
        Objects.requireNonNull(memberName, "memberName");
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver = resolveWireReceiverWithScope(wireReceiver);
        final Object[] args = toArgArray(wireArgs);
        final LazyCallbackIds overloadCallbackIds = mayContainWireCallback(args) ? new LazyCallbackIds(args) : null;
        try {
            return handleOverloadInternal(
                    ownerBinaryName,
                    memberName,
                    resolvedReceiver.target(),
                    resolvedReceiver.capabilityScope(),
                    args,
                    overloadCallbackIds);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (overloadCallbackIds != null) {
                notifyReleaseCallbacks(overloadCallbackIds.resolve());
            }
            throw failure;
        }
    }

    // Reflective overload dispatch converts wire arguments to erased target parameter types.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private InvokeResponse handleOverloadInternal(
            final String ownerBinaryName,
            final String memberName,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final LazyCallbackIds overloadCallbackIds)
            throws Exception {
        if (receiver instanceof EventBus bus
                && "subscribe".equals(memberName)
                && (args.length == 2 || args.length == 3 || args.length == 4)) {
            final HandleCapabilityScope callScope =
                    checkReceiverPermissions(receiver, receiverScope, memberName, args.length, false);
            final EventBus effectiveBus = effectiveEventBus(bus);
            final CallCallbackContext cbContext = new CallCallbackContext(overloadCallbackIds, false);
            try {
                return withCallCallbackContext(
                        cbContext,
                        () -> withCapabilityScope(callScope, () -> {
                            final Class<? extends EventBus.TurboismEvent> eventType =
                                    enforceEventBusSubscribeType(args[0]);
                            final EventPriority priority;
                            final EventThreadAffinity threadAffinity;
                            if (args.length == 2) {
                                priority = EventPriority.NORMAL;
                                threadAffinity = EventThreadAffinity.ASYNC;
                            } else if (args.length == 3) {
                                if (EventThreadAffinity.class.getName().equals(wireEnumType(args[1]))) {
                                    priority = EventPriority.NORMAL;
                                    threadAffinity =
                                            requirePythonThreadAffinity(fromWire(args[1], EventThreadAffinity.class));
                                } else {
                                    priority = fromWire(args[1], EventPriority.class);
                                    threadAffinity = EventThreadAffinity.ASYNC;
                                }
                            } else {
                                priority = fromWire(args[1], EventPriority.class);
                                threadAffinity =
                                        requirePythonThreadAffinity(fromWire(args[2], EventThreadAffinity.class));
                            }
                            final Consumer listener = fromWire(args[args.length - 1], Consumer.class);
                            final Registration reg =
                                    effectiveBus.subscribe((Class) eventType, priority, threadAffinity, listener);
                            return new InvokeResponse(toWire(reg), List.of());
                        }));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                cbContext.disarmPendingCleanables();
                throw failure;
            }
        }
        if (receiver instanceof EventBus bus
                && "subscribeDescriptor".equals(memberName)
                && args.length == 1
                && args[0] instanceof Map<?, ?> descMap) {
            final boolean isCustom = descMap.get("providerId") != null || descMap.get("eventId") != null;
            final HandleCapabilityScope callScope = checkReceiverPermissions(
                    receiver, receiverScope, isCustom ? "subscribeCustom" : "subscribe", isCustom ? 5 : 4, false);
            final EventBus effectiveBus = effectiveEventBus(bus);
            final Object listenerWire = Objects.requireNonNull(descMap.get("listener"), "listener");
            final CallCallbackContext cbContext = new CallCallbackContext(overloadCallbackIds, false);
            try {
                return withCallCallbackContext(
                        cbContext,
                        () -> withCapabilityScope(callScope, () -> {
                            final EventPriority priority = descMap.get("priority") != null
                                    ? fromWire(descMap.get("priority"), EventPriority.class)
                                    : EventPriority.NORMAL;
                            final EventThreadAffinity threadAffinity = descMap.get("threadAffinity") != null
                                    ? requirePythonThreadAffinity(
                                            fromWire(descMap.get("threadAffinity"), EventThreadAffinity.class))
                                    : EventThreadAffinity.ASYNC;
                            final Consumer listener = fromWire(listenerWire, Consumer.class);
                            final String rawSignature = descMap.get("signature") != null
                                    ? String.valueOf(descMap.get("signature")).trim()
                                    : "";
                            final String signature =
                                    rawSignature.isEmpty() ? "python#subscribeDescriptor" : rawSignature;
                            final String rawBoundary = descMap.get("failureBoundary") != null
                                    ? String.valueOf(descMap.get("failureBoundary"))
                                            .trim()
                                    : null;
                            final String failureBoundary =
                                    rawBoundary != null && !rawBoundary.isEmpty() ? rawBoundary : null;
                            final boolean noFailureInterception =
                                    Boolean.TRUE.equals(descMap.get("noFailureInterception"));
                            final PluginEventBus unwrapped = unwrapPluginEventBus(effectiveBus);
                            final PermissionChecker narrowedChecker = resolveNarrowedEventBusChecker(effectiveBus);
                            final Registration reg;
                            if (isCustom) {
                                final String providerId = fromWire(descMap.get("providerId"), String.class);
                                final String eventId = fromWire(descMap.get("eventId"), String.class);
                                if (unwrapped != null) {
                                    if (narrowedChecker != null) {
                                        narrowedChecker.check(
                                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
                                    }
                                    final EventSubscriberDescriptor descriptor =
                                            EventSubscriberDescriptor.bridgedCustom(
                                                    this,
                                                    providerId,
                                                    eventId,
                                                    priority,
                                                    threadAffinity,
                                                    0,
                                                    0,
                                                    signature,
                                                    failureBoundary,
                                                    noFailureInterception,
                                                    event -> listener.accept(event));
                                    reg = unwrapped.asRemoteAsync().registerDescriptor(descriptor);
                                } else {
                                    reg = effectiveBus.subscribeCustom(
                                            providerId, eventId, priority, threadAffinity, listener);
                                }
                            } else {
                                final Object rawEventType =
                                        Objects.requireNonNull(descMap.get("eventType"), "eventType");
                                final Object eventTypeWire =
                                        rawEventType instanceof String name ? Map.of("$cls", name) : rawEventType;
                                final Class<? extends EventBus.TurboismEvent> eventType =
                                        enforceEventBusSubscribeType(eventTypeWire);
                                if (unwrapped != null) {
                                    final Consumer effectiveListener;
                                    if (narrowedChecker != null) {
                                        GatewayPermissionPolicy.checkEventSubscriptionPermissions(
                                                eventType, narrowedChecker);
                                        effectiveListener =
                                                GatewayPermissionPolicy.filterListener(listener, narrowedChecker);
                                    } else {
                                        effectiveListener = listener;
                                    }
                                    final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridged(
                                            this,
                                            (Class) eventType,
                                            priority,
                                            threadAffinity,
                                            0,
                                            0,
                                            signature,
                                            failureBoundary,
                                            noFailureInterception,
                                            event -> effectiveListener.accept(event));
                                    reg = unwrapped.asRemoteAsync().registerDescriptor(descriptor);
                                } else {
                                    reg = effectiveBus.subscribe((Class) eventType, priority, threadAffinity, listener);
                                }
                            }
                            return new InvokeResponse(toWire(reg), List.of());
                        }));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                cbContext.disarmPendingCleanables();
                throw failure;
            }
        }
        if (receiver instanceof EventBus bus && "publishCustom".equals(memberName) && args.length == 2) {
            final HandleCapabilityScope callScope =
                    checkReceiverPermissions(receiver, receiverScope, memberName, args.length, false);
            invokePublishCustomEvent(effectiveEventBus(bus), callScope, args);
            return new InvokeResponse(null, List.of());
        }
        if (receiver instanceof EventBus bus
                && "subscribeCustom".equals(memberName)
                && (args.length == 3 || args.length == 4 || args.length == 5)) {
            final HandleCapabilityScope callScope =
                    checkReceiverPermissions(receiver, receiverScope, memberName, args.length, false);
            final EventBus effectiveBus = effectiveEventBus(bus);
            final CallCallbackContext cbContext = new CallCallbackContext(overloadCallbackIds, false);
            try {
                return withCallCallbackContext(
                        cbContext,
                        () -> withCapabilityScope(callScope, () -> {
                            final String providerId = fromWire(args[0], String.class);
                            final String eventId = fromWire(args[1], String.class);
                            final EventPriority priority;
                            final EventThreadAffinity threadAffinity;
                            if (args.length == 3) {
                                priority = EventPriority.NORMAL;
                                threadAffinity = EventThreadAffinity.ASYNC;
                            } else if (args.length == 4) {
                                if (EventThreadAffinity.class.getName().equals(wireEnumType(args[2]))) {
                                    priority = EventPriority.NORMAL;
                                    threadAffinity =
                                            requirePythonThreadAffinity(fromWire(args[2], EventThreadAffinity.class));
                                } else {
                                    priority = fromWire(args[2], EventPriority.class);
                                    threadAffinity = EventThreadAffinity.ASYNC;
                                }
                            } else {
                                priority = fromWire(args[2], EventPriority.class);
                                threadAffinity =
                                        requirePythonThreadAffinity(fromWire(args[3], EventThreadAffinity.class));
                            }
                            final Consumer<PluginCustomEvent> listener =
                                    fromWire(args[args.length - 1], Consumer.class);
                            final Registration reg = effectiveBus.subscribeCustom(
                                    providerId, eventId, priority, threadAffinity, listener);
                            return new InvokeResponse(toWire(reg), List.of());
                        }));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                cbContext.disarmPendingCleanables();
                throw failure;
            }
        }
        final int methodId = resolveTargetMethodId(ownerBinaryName, memberName, receiver, args);
        if (methodId >= 0) {
            return invokeWithResolvedReceiver(methodId, receiver, receiverScope, args, overloadCallbackIds);
        }
        checkReceiverPermissions(receiver, receiverScope, memberName, args.length, false);
        if (CLOSE_MEMBER_NAME.equals(memberName) && args.length == 0 && receiver instanceof AutoCloseable closeable) {
            final Callable<Object> closeCall = () -> {
                closeable.close();
                return null;
            };
            final Object closed;
            if (requiresUiThreadForClose(receiver) && !Boolean.TRUE.equals(activeUiTurn.get())) {
                rejectIfEdtCallbackActive(memberName);
                closed = runOnUiThread(receiver, closeCall);
            } else {
                closed = closeCall.call();
            }
            untrackAndReleaseCallbacks(closeable);
            return new InvokeResponse(closed, List.of());
        }
        if (UNREGISTER_MEMBER_NAME.equals(memberName)
                && args.length == 0
                && receiver instanceof FileChooserHistoryService.Registration registration) {
            final Callable<Object> unregisterCall = () -> {
                registration.unregister();
                return null;
            };
            final Object result;
            if (requiresUiThreadForClose(receiver) && !Boolean.TRUE.equals(activeUiTurn.get())) {
                rejectIfEdtCallbackActive(memberName);
                result = runOnUiThread(receiver, unregisterCall);
            } else {
                result = unregisterCall.call();
            }
            untrackAndReleaseCallbacks(registration);
            return new InvokeResponse(result, List.of());
        }
        if (DISMISS_MEMBER_NAME.equals(memberName)
                && args.length == 0
                && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle)) {
            final AutoCloseable dismissable = (AutoCloseable) receiver;
            final Callable<Object> dismissCall = () -> {
                if (receiver instanceof ProgressDialogHandle progressDialog) {
                    progressDialog.dismiss();
                } else {
                    ((CanvasHintHandle) receiver).dismiss();
                }
                return null;
            };
            final Object result;
            if (requiresUiThreadForClose(receiver) && !Boolean.TRUE.equals(activeUiTurn.get())) {
                rejectIfEdtCallbackActive(memberName);
                result = runOnUiThread(receiver, dismissCall);
            } else {
                result = dismissCall.call();
            }
            untrackAndReleaseCallbacks(dismissable);
            return new InvokeResponse(result, List.of());
        }
        throw new IllegalArgumentException(
                "No matching SDK overload for " + ownerBinaryName + "#" + memberName + "/" + args.length);
    }

    private static boolean requiresUiThreadForClose(final Object receiver) {
        if (receiver == null) {
            return false;
        }
        // Pure native or thread-safe non-UI handles: close directly on the cleanup thread to avoid
        // unnecessary EDT dispatch or blocking.
        if (receiver instanceof OwnedModel
                || receiver instanceof OwnedMoc
                || receiver instanceof CubismModel.ReadScope
                || receiver instanceof PreviewFrameSource
                || receiver instanceof FileChooserHistoryService.Registration
                || receiver instanceof UserFileHandle
                || receiver instanceof TaskHandle
                || receiver instanceof AsyncHostReadHandle
                || receiver instanceof ScriptRunHandle
                || receiver instanceof BoundedLineReader) {
            return false;
        }
        if (receiver instanceof HostViewPanelHandle
                || receiver instanceof MeshCanvasSession
                || receiver instanceof OwPreviewService.CameraScaleSubscription
                || receiver instanceof TurboismProgressDialog
                || receiver instanceof ProgressDialogHandle
                || receiver instanceof CanvasHintHandle
                || receiver instanceof dev.turboism.sdk.cubism.CubismFacade
                || receiver instanceof dev.turboism.sdk.menu.MenuRegistry) {
            return true;
        }
        final String sdkType = resolvePublicSdkTypeName(receiver.getClass());
        return sdkType.startsWith(CUBISM_SDK_PACKAGE_PREFIX)
                || sdkType.startsWith(UI_SDK_PACKAGE_PREFIX)
                || sdkType.startsWith(MENU_SDK_PACKAGE_PREFIX);
    }

    /**
     * Executes a deferred-commit transaction batch atomically in a single bounded UI-thread turn.
     * Fails closed whenever {@link AuthoringTransactionService} is missing or unavailable.
     *
     * @param label non-blank Undo history transaction label
     * @param operations recorded operation frames ({@code kind = "id" | "ov"})
     * @return serialized wire {@link AuthoringTransactionResult}
     * @throws Exception if validation, permission enforcement, availability, or execution fails
     */
    public Object handleTransactionBatch(final String label, final List<?> operations) throws Exception {
        return handleTransactionBatchWithMetadata(label, operations).wireValue();
    }

    /**
     * Executes a deferred-commit transaction batch atomically in a single bounded UI-thread turn
     * and returns both the serialized wire {@link AuthoringTransactionResult} and any call-scoped
     * callback IDs eligible for inline release on the {@code RES} frame.
     *
     * @param label non-blank Undo history transaction label
     * @param operations recorded operation frames ({@code kind = "id" | "ov"})
     * @return wire return value and inline callback release metadata
     * @throws Exception if validation, permission enforcement, availability, or execution fails
     */
    public InvokeResponse handleTransactionBatchWithMetadata(final String label, final List<?> operations)
            throws Exception {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(operations, "operations");
        final RecordedBatchExecution batch = new RecordedBatchExecution(operations.size());
        try {
            if (operations.size() > MAX_TRANSACTION_BATCH_OPS) {
                throw new IllegalArgumentException(
                        "Transaction batch exceeds " + MAX_TRANSACTION_BATCH_OPS + " operations");
            }
            requirePermission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            rejectIfEdtCallbackActive("authoringTransaction");
            return (InvokeResponse) runOnUiThread(null, () -> {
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

    private InvokeResponse finalizeTransactionBatchResult(
            final AuthoringTransactionResult<List<Object>> txResult,
            final RecordedBatchExecution batch,
            final List<?> operations)
            throws Exception {
        final boolean successful = txResult.outcome() == AuthoringTransactionOutcome.COMMITTED
                || txResult.outcome() == AuthoringTransactionOutcome.NO_CHANGE;
        if (!successful) {
            final List<Integer> releasedCallbacks = cleanupFailedTransactionBatch(batch, operations, false);
            try {
                return new InvokeResponse(toWire(txResult), releasedCallbacks);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                notifyReleaseCallbacks(releasedCallbacks);
                throw failure;
            }
        }
        if (txResult.value().isEmpty()) {
            return new InvokeResponse(toWire(txResult), List.of());
        }
        final List<Object> rawValues = txResult.value().get();
        final LinkedHashSet<Integer> releasedCallbacks = new LinkedHashSet<>();
        final BatchResultList batchResultList =
                new BatchResultList(rawValues, batch.resultScopes, batch.resultCallbackContexts, releasedCallbacks);
        final AuthoringTransactionResult<Object> contextualResult = new AuthoringTransactionResult<>(
                txResult.outcome(), Optional.of(batchResultList), txResult.receipt(), txResult.diagnosticId());
        final Object encodedRecord = dispatcher.tryEncodeRecord(contextualResult, this);
        if (encodedRecord != null) {
            return new InvokeResponse(encodedRecord, List.copyOf(releasedCallbacks));
        }
        encodeBatchResultList(batchResultList);
        return new InvokeResponse(toWire(txResult), List.copyOf(releasedCallbacks));
    }

    private List<Object> encodeBatchResultList(final BatchResultList batchResultList) throws Exception {
        final List<Object> rawValues = batchResultList.results();
        final List<Object> out = new ArrayList<>(rawValues.size());
        for (int i = 0; i < rawValues.size(); i++) {
            final Object item = rawValues.get(i);
            final HandleCapabilityScope itemScope = i < batchResultList.scopes().size()
                    ? batchResultList.scopes().get(i)
                    : null;
            final CallCallbackContext itemCallbackContext =
                    i < batchResultList.callbackContexts().size()
                            ? batchResultList.callbackContexts().get(i)
                            : null;
            final InvokeResponse itemResponse = withExecutionContext(
                    new CallExecutionContext(itemScope, itemCallbackContext),
                    () -> finalizeInvokeResponse(item, itemCallbackContext));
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
        for (CallCallbackContext context : batch.allCallbackContexts) {
            context.disarmPendingCleanables();
        }
        cleanupBatchIntermediateHandles(batch.results);
        if (sendReleaseNotification) {
            notifyReleaseCallbacks(batchCallbackIds);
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
        if (isSessionOwnedCloseable(value)) {
            final AutoCloseable closeable = (AutoCloseable) value;
            trackedRegistrations.untrackEntry(closeable);
            closeTrackedHandleDeterministically(closeable);
        }
    }

    private static List<Integer> extractBatchCallbackIds(final List<?> operations) {
        if (operations == null || operations.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Integer> found = null;
        for (Object rawOp : operations) {
            if (rawOp instanceof Map<?, ?> op) {
                found = collectWireCallbackIds(op.get("a"), found);
            }
        }
        return found == null ? List.of() : List.copyOf(found);
    }

    private static final class RecordedBatchExecution {
        private final List<Object> results;
        private final List<HandleCapabilityScope> resultScopes;
        private final List<CallCallbackContext> resultCallbackContexts;
        private final List<CallCallbackContext> allCallbackContexts;
        private final AtomicBoolean cleanedUp = new AtomicBoolean(false);

        private RecordedBatchExecution(final int capacity) {
            this.results = new ArrayList<>(capacity);
            this.resultScopes = new ArrayList<>(capacity);
            this.resultCallbackContexts = new ArrayList<>(capacity);
            this.allCallbackContexts = new ArrayList<>(capacity);
        }
    }

    private record BatchResultList(
            List<Object> results,
            List<HandleCapabilityScope> scopes,
            List<CallCallbackContext> callbackContexts,
            LinkedHashSet<Integer> releasedCallbackIds) {}

    private AuthoringTransactionService resolveAuthoringTransactionService() {
        AuthoringTransactionService txService = effectiveContext
                .services()
                .find(AuthoringTransactionService.class)
                .orElse(null);
        if (txService == null || isUnavailableSentinel(txService)) {
            try {
                txService = effectiveContext.cubism().authoringTransactions();
            } catch (RuntimeException unavailable) {
                txService = null;
            }
        }
        if (txService == null || isUnavailableSentinel(txService)) {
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
                final int methodId = translateMethodId(rawMethodId);
                final String ownerBinaryName = dispatcher.ownerBinaryName(methodId);
                final String member = dispatcher.memberName(methodId);
                final LazyCallbackIds opCallbackIds = arr.length == 0 ? null : new LazyCallbackIds(arr);
                final boolean opOneShot =
                        opCallbackIds != null && isCallScopedSynchronousMethod(ownerBinaryName, receiver, member);
                final CallCallbackContext opCallbackContext =
                        opCallbackIds == null ? null : new CallCallbackContext(opCallbackIds, opOneShot);
                if (opCallbackContext != null) {
                    batch.allCallbackContexts.add(opCallbackContext);
                }
                final HandleCapabilityScope callScope = receiver == null
                        ? checkStaticCallPermissions(ownerBinaryName, member, arr, dispatcher.isStaticCall(methodId))
                        : checkReceiverPermissions(
                                receiver, receiverScope, member, arr.length, dispatcher.isReadOnly(methodId));
                enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                final Object effectiveReceiver = receiver instanceof EventBus bus ? effectiveEventBus(bus) : receiver;
                if (effectiveReceiver instanceof EventBus bus) {
                    if ("subscribe".equals(member) && arr.length >= 2) {
                        enforceEventBusSubscribeType(arr[0]);
                    }
                    if ("publishCustom".equals(member) && arr.length == 2) {
                        invokePublishCustomEvent(bus, callScope, arr);
                        batch.results.add(null);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(opCallbackContext);
                        continue;
                    }
                }
                final CallExecutionContext opExecutionContext = new CallExecutionContext(callScope, opCallbackContext);
                batch.results.add(withExecutionContext(
                        opExecutionContext, () -> dispatcher.invoke(methodId, effectiveReceiver, arr, this)));
                untrackIfExplicitClose(receiver, member);
                batch.resultScopes.add(callScope);
                batch.resultCallbackContexts.add(opCallbackContext);
            } else if ("ov".equals(kind)) {
                final String owner = String.valueOf(op.get("o"));
                final String member = String.valueOf(op.get("n"));
                final LazyCallbackIds opCallbackIds = arr.length == 0 ? null : new LazyCallbackIds(arr);
                if (receiver instanceof EventBus bus && "publishCustom".equals(member) && arr.length == 2) {
                    final HandleCapabilityScope callScope =
                            checkReceiverPermissions(receiver, receiverScope, member, arr.length, false);
                    invokePublishCustomEvent(effectiveEventBus(bus), callScope, arr);
                    batch.results.add(null);
                    batch.resultScopes.add(callScope);
                    batch.resultCallbackContexts.add(null);
                    continue;
                }
                final int methodId = resolveTargetMethodId(owner, member, receiver, arr);
                final boolean readOnly = methodId >= 0 && dispatcher.isReadOnly(methodId);
                final HandleCapabilityScope callScope = receiver == null
                        ? checkStaticCallPermissions(
                                owner, member, arr, methodId < 0 || dispatcher.isStaticCall(methodId))
                        : checkReceiverPermissions(receiver, receiverScope, member, arr.length, readOnly);
                enforceOwProjectSaveAsFileWriteIfNeeded(receiver, member, methodId, arr);
                if (methodId < 0) {
                    if (CLOSE_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof AutoCloseable closeable) {
                        batch.results.add(withCapabilityScope(callScope, () -> {
                            closeable.close();
                            return null;
                        }));
                        untrackAndReleaseCallbacks(closeable);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    if (UNREGISTER_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && receiver instanceof FileChooserHistoryService.Registration registration) {
                        batch.results.add(withCapabilityScope(callScope, () -> {
                            registration.unregister();
                            return null;
                        }));
                        untrackAndReleaseCallbacks(registration);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    if (DISMISS_MEMBER_NAME.equals(member)
                            && arr.length == 0
                            && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle)) {
                        final AutoCloseable dismissable = (AutoCloseable) receiver;
                        batch.results.add(withCapabilityScope(callScope, () -> {
                            if (receiver instanceof ProgressDialogHandle progressDialog) {
                                progressDialog.dismiss();
                            } else {
                                ((CanvasHintHandle) receiver).dismiss();
                            }
                            return null;
                        }));
                        untrackAndReleaseCallbacks(dismissable);
                        batch.resultScopes.add(callScope);
                        batch.resultCallbackContexts.add(null);
                        continue;
                    }
                    throw new IllegalArgumentException("Unknown batch overload: " + owner + "#" + member);
                }
                final String resolvedOwner = dispatcher.ownerBinaryName(methodId);
                final String effectiveOwner = resolvedOwner != null && !resolvedOwner.isEmpty() ? resolvedOwner : owner;
                final boolean opOneShot =
                        opCallbackIds != null && isCallScopedSynchronousMethod(effectiveOwner, receiver, member);
                final CallCallbackContext opCallbackContext =
                        opCallbackIds == null ? null : new CallCallbackContext(opCallbackIds, opOneShot);
                if (opCallbackContext != null) {
                    batch.allCallbackContexts.add(opCallbackContext);
                }
                final Object effectiveReceiver = receiver instanceof EventBus bus ? effectiveEventBus(bus) : receiver;
                if (effectiveReceiver instanceof EventBus && "subscribe".equals(member) && arr.length >= 2) {
                    enforceEventBusSubscribeType(arr[0]);
                }
                final CallExecutionContext opExecutionContext = new CallExecutionContext(callScope, opCallbackContext);
                batch.results.add(withExecutionContext(
                        opExecutionContext, () -> dispatcher.invoke(methodId, effectiveReceiver, arr, this)));
                untrackIfExplicitClose(receiver, member);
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
                return new ObjectHandleRegistry.ResolvedHandle(decodeDynamicWire(resolvedWire), null);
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
                final CallCallbackContext cbContext =
                        refIdx < batch.resultCallbackContexts.size() ? batch.resultCallbackContexts.get(refIdx) : null;
                return withExecutionContext(
                        new CallExecutionContext(scope, cbContext), () -> toWire(batch.results.get(refIdx)));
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

    private int resolveTargetMethodId(
            final String declaredOwner, final String memberName, final Object receiver, final Object[] args) {
        final int direct = dispatcher.resolveMethodId(declaredOwner, memberName, args, this);
        if (direct >= 0 || receiver == null) {
            return direct;
        }
        for (Class<?> iface : collectPublicSdkTypes(receiver.getClass())) {
            final int match = dispatcher.resolveMethodId(iface.getName(), memberName, args, this);
            if (match >= 0) {
                return match;
            }
        }
        return -1;
    }

    private volatile Runnable permissionCheckObserver;

    void setPermissionCheckObserverForTest(final Runnable observer) {
        this.permissionCheckObserver = observer;
    }

    /**
     * Validates that an out-of-process Python event subscription does not request
     * {@link EventThreadAffinity#UI}.
     *
     * <p>Python callbacks run across IPC and must never block or hold the Swing EDT; callers that
     * need UI mutations should subscribe with {@link EventThreadAffinity#ASYNC} and marshal work
     * via {@code UiScheduler.runOnUiThread} or {@code AuthoringTransactionService}.</p>
     *
     * @param threadAffinity requested thread affinity
     * @return the validated affinity ({@link EventThreadAffinity#ASYNC})
     * @throws UnsupportedOperationException when {@code threadAffinity} is {@link EventThreadAffinity#UI}
     */
    public static EventThreadAffinity requirePythonThreadAffinity(final EventThreadAffinity threadAffinity) {
        final EventThreadAffinity effective = Objects.requireNonNull(threadAffinity, "threadAffinity");
        if (effective == EventThreadAffinity.UI) {
            throw new UnsupportedOperationException(
                    "UI thread affinity is not supported for out-of-process Python event subscribers; "
                            + "use EventThreadAffinity.ASYNC and marshal UI work via UiScheduler.runOnUiThread "
                            + "or AuthoringTransactionService");
        }
        return effective;
    }

    private static String wireEnumType(final Object wireValue) {
        if (wireValue instanceof Map<?, ?> map && map.get("$e") instanceof String enumType) {
            return enumType;
        }
        return null;
    }

    private EventBus effectiveEventBus(final EventBus bus) {
        final EventBus remoteAware = asRemoteAsyncEventBus(bus);
        final EventBus permissionAware = narrowed
                ? GatewayPermissionPolicy.ensureNarrowedEventBus(remoteAware, sessionPermissionChecker)
                : remoteAware;
        return permissionAware instanceof PythonGatewayEventBus
                ? permissionAware
                : new PythonGatewayEventBus(permissionAware);
    }

    private PermissionChecker resolveNarrowedEventBusChecker(final EventBus bus) {
        Object current = bus;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof EventBus eventBus) {
                final PermissionChecker checker = GatewayPermissionPolicy.narrowedEventBusChecker(eventBus);
                if (checker != null) {
                    return checker;
                }
            }
            final Object next;
            if (current instanceof PythonGatewayEventBus gatewayBus) {
                next = gatewayBus.delegate;
            } else if (current instanceof EventBus eventBus) {
                final EventBus narrowedDelegate = GatewayPermissionPolicy.unwrapNarrowedEventBus(eventBus);
                next = narrowedDelegate != eventBus ? narrowedDelegate : SdkBoundaryProxyHandle.unwrap(eventBus);
            } else {
                next = SdkBoundaryProxyHandle.unwrap(current);
            }
            if (next == current) {
                break;
            }
            current = next;
        }
        return narrowed ? sessionPermissionChecker : null;
    }

    /**
     * Resolves the backing {@link PluginEventBus} through {@code PythonGatewayEventBus},
     * {@code NarrowedEventBus}, and {@link SdkBoundaryProxyHandle} wrappers.
     *
     * @param bus candidate event bus facade (may be {@code null} or wrapped)
     * @return the underlying {@link PluginEventBus}, or {@code null} when not backed by one
     */
    public static PluginEventBus unwrapPluginEventBus(final EventBus bus) {
        Object current = bus;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof PluginEventBus peb) {
                return peb;
            }
            final Object next;
            if (current instanceof PythonGatewayEventBus gatewayBus) {
                next = gatewayBus.delegate;
            } else if (current instanceof EventBus eventBus) {
                final EventBus narrowedDelegate = GatewayPermissionPolicy.unwrapNarrowedEventBus(eventBus);
                next = narrowedDelegate != eventBus ? narrowedDelegate : SdkBoundaryProxyHandle.unwrap(eventBus);
            } else {
                next = SdkBoundaryProxyHandle.unwrap(current);
            }
            if (next == current) {
                break;
            }
            current = next;
        }
        return null;
    }

    /**
     * Returns an {@link EventBus} view whose underlying {@link PluginEventBus} (if any) is marked
     * for remote asynchronous delivery while preserving all outer {@link SdkBoundaryProxyHandle},
     * {@code NarrowedEventBus}, and {@code PythonGatewayEventBus} guards.
     *
     * @param bus candidate event bus facade, may be {@code null}
     * @return remote-async-aware event bus preserving all outer guards, or {@code null} if input is {@code null}
     */
    public static EventBus asRemoteAsyncEventBus(final EventBus bus) {
        if (bus == null) {
            return null;
        }
        if (bus instanceof PluginEventBus peb) {
            return peb.asRemoteAsync();
        }
        if (bus instanceof PythonGatewayEventBus gatewayBus) {
            final EventBus updated = asRemoteAsyncEventBus(gatewayBus.delegate);
            return updated == gatewayBus.delegate ? gatewayBus : new PythonGatewayEventBus(updated);
        }
        final EventBus mappedNarrowed = GatewayPermissionPolicy.mapNarrowedEventBusDelegate(
                bus, PythonSdkGatewaySession::asRemoteAsyncEventBus);
        if (mappedNarrowed != null) {
            return mappedNarrowed;
        }
        return SdkBoundaryProxyHandle.transformDelegate(
                bus, EventBus.class, PythonSdkGatewaySession::asRemoteAsyncEventBus);
    }

    private static final class PythonGatewayEventBus implements EventBus {
        private final EventBus delegate;

        private PythonGatewayEventBus(final EventBus delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            return delegate.subscribe(type, listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
            return delegate.subscribe(type, priority, listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventThreadAffinity threadAffinity, final Consumer<T> listener) {
            return delegate.subscribe(type, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<T> listener) {
            return delegate.subscribe(type, priority, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public <T extends TurboismEvent> void publish(final T event) {
            delegate.publish(event);
        }

        @Override
        public void publishCustom(final String eventId, final Map<String, ?> payload) {
            delegate.publishCustom(eventId, payload);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId, final String eventId, final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, priority, listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(
                    providerId, eventId, priority, requirePythonThreadAffinity(threadAffinity), listener);
        }
    }

    private HandleCapabilityScope checkStaticCallPermissions(
            final String ownerBinaryName, final String memberName, final Object[] wireArgs, final boolean staticCall) {
        final Runnable observer = permissionCheckObserver;
        if (observer != null) {
            observer.run();
        }
        final List<GatewayPermissionPolicy.StaticHandleArgument> handleArgs = collectStaticHandleArguments(wireArgs);
        return GatewayPermissionPolicy.checkStaticCallPermissions(
                ownerBinaryName,
                memberName,
                wireArgs == null ? 0 : wireArgs.length,
                staticCall,
                handleArgs,
                grantedPermissionIds,
                narrowed);
    }

    private List<GatewayPermissionPolicy.StaticHandleArgument> collectStaticHandleArguments(final Object[] wireArgs) {
        if (wireArgs == null || wireArgs.length == 0) {
            return List.of();
        }
        List<GatewayPermissionPolicy.StaticHandleArgument> collected = null;
        for (final Object wireArg : wireArgs) {
            collected = collectStaticHandleArgumentsFromValue(wireArg, 0, collected);
        }
        return collected == null ? List.of() : collected;
    }

    private List<GatewayPermissionPolicy.StaticHandleArgument> collectStaticHandleArgumentsFromValue(
            final Object value, final int depth, List<GatewayPermissionPolicy.StaticHandleArgument> collected) {
        if (value == null || depth > 16) {
            return collected;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                final long handleId = hid.longValue();
                final ObjectHandleRegistry.ResolvedHandle resolved = handles.resolveWithScope(ownerId, handleId);
                if (collected == null) {
                    collected = new ArrayList<>(4);
                }
                collected.add(new GatewayPermissionPolicy.StaticHandleArgument(
                        resolved.target(), resolved.capabilityScope()));
                return collected;
            }
            if (map.containsKey("$e") || map.containsKey("$cls") || map.containsKey("$cb") || map.containsKey("$cbm")) {
                return collected;
            }
            for (final Object entryValue : map.values()) {
                collected = collectStaticHandleArgumentsFromValue(entryValue, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof Collection<?> collection) {
            for (final Object element : collection) {
                collected = collectStaticHandleArgumentsFromValue(element, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof Object[] array) {
            for (final Object element : array) {
                collected = collectStaticHandleArgumentsFromValue(element, depth + 1, collected);
            }
            return collected;
        }
        if (value instanceof String
                || value instanceof Number
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof byte[]
                || value instanceof Class<?>
                || value instanceof Enum<?>
                || value.getClass().isRecord()) {
            return collected;
        }
        if (collected == null) {
            collected = new ArrayList<>(4);
        }
        collected.add(new GatewayPermissionPolicy.StaticHandleArgument(value, null));
        return collected;
    }

    private Class<? extends EventBus.TurboismEvent> enforceEventBusSubscribeType(final Object wireEventType)
            throws Exception {
        final Class<?> rawEventType = fromWire(wireEventType, Class.class);
        if (rawEventType == null || !EventBus.TurboismEvent.class.isAssignableFrom(rawEventType)) {
            throw new IllegalArgumentException("Event type must implement TurboismEvent: "
                    + (rawEventType == null ? "null" : rawEventType.getName()));
        }
        final Class<? extends EventBus.TurboismEvent> eventType = rawEventType.asSubclass(EventBus.TurboismEvent.class);
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(eventType, sessionPermissionChecker);
        return eventType;
    }

    private HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final boolean readOnly) {
        final Runnable observer = permissionCheckObserver;
        if (observer != null) {
            observer.run();
        }
        return GatewayPermissionPolicy.checkReceiverPermissions(
                receiver, capabilityScope, memberName, argCount, readOnly, grantedPermissionIds, narrowed);
    }

    private void enforceOwProjectSaveAsFileWriteIfNeeded(
            final Object receiver, final String memberName, final int methodId, final Object[] args) {
        if (!(receiver instanceof OwProjectService)
                || !"saveProjectAs".equals(memberName)
                || args == null
                || args.length != 1) {
            return;
        }
        if ((methodId >= 0 && methodId == owProjectSaveAsUserFileHandleMethodId) || isUserFileHandleWireArg(args[0])) {
            GatewayPermissionPolicy.checkOwProjectSaveAsUserFileHandle(grantedPermissionIds);
        }
    }

    private boolean isUserFileHandleWireArg(final Object wireArg) {
        if (wireArg instanceof UserFileHandle) {
            return true;
        }
        if (wireArg instanceof Map<?, ?> map && map.get("$h") instanceof Number handleNum) {
            return handles.resolve(ownerId, handleNum.longValue()) instanceof UserFileHandle;
        }
        return false;
    }

    private volatile Runnable capabilityScopeMutationObserver;

    void setCapabilityScopeMutationObserverForTest(final Runnable observer) {
        this.capabilityScopeMutationObserver = observer;
    }

    HandleCapabilityScope currentCapabilityScopeForTest() {
        return activeCapabilityScope.get();
    }

    <T> T withCapabilityScope(final HandleCapabilityScope scope, final Callable<T> action) throws Exception {
        final HandleCapabilityScope previous = activeCapabilityScope.get();
        if (Objects.equals(previous, scope)) {
            return action.call();
        }
        final Runnable observer = capabilityScopeMutationObserver;
        if (scope == null) {
            activeCapabilityScope.remove();
        } else {
            activeCapabilityScope.set(scope);
        }
        if (observer != null) {
            observer.run();
        }
        try {
            return action.call();
        } finally {
            if (previous == null) {
                activeCapabilityScope.remove();
            } else {
                activeCapabilityScope.set(previous);
            }
            if (observer != null) {
                observer.run();
            }
        }
    }

    private void requirePermission(final String permissionId) {
        GatewayPermissionPolicy.requirePermission(grantedPermissionIds, permissionId);
    }

    private Object runOnUiThread(final Object receiver, final Callable<Object> operation) throws Exception {
        if (!java.awt.GraphicsEnvironment.isHeadless() || receiver instanceof dev.turboism.sdk.cubism.CubismFacade) {
            // Direct bounded EdtDispatch avoids deadlocking with plugin scheduler admission during hotLoad/enable.
            try {
                return EdtDispatch.callExact("python sdk gateway EDT call", uiTimeout, () -> {
                    activeUiTurn.set(Boolean.TRUE);
                    try {
                        return operation.call();
                    } finally {
                        activeUiTurn.remove();
                    }
                });
            } catch (EdtDispatchException dispatch) {
                if (dispatch.reason() == EdtDispatchException.Reason.INTERRUPTED) {
                    throw new InterruptedException(dispatch.getMessage());
                }
                final TimeoutException timeout = new TimeoutException(dispatch.getMessage());
                timeout.initCause(dispatch);
                throw timeout;
            }
        }
        final CompletableFuture<Object> future = new CompletableFuture<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final Registration registration = effectiveContext.uiScheduler().runOnUiThread(() -> {
            if (cancelled.get()) {
                future.completeExceptionally(new InterruptedException("Python SDK UI call was cancelled"));
                return;
            }
            activeUiTurn.set(Boolean.TRUE);
            try {
                future.complete(operation.call());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                future.completeExceptionally(failure);
            } finally {
                activeUiTurn.remove();
            }
        });
        try {
            return future.get(uiTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException exec) {
            final Throwable cause = exec.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw FatalErrors.propagate(cause);
        } finally {
            cancelled.set(true);
            registration.close();
        }
    }

    private Map<String, Object> wrapCompletionStage(final CompletionStage<?> stage) throws Exception {
        final HandleCapabilityScope capturedScope = activeCapabilityScope.get();
        final CompletableFuture<?> cf = stage.toCompletableFuture();
        final long futureHandleId = handles.register(ownerId, cf, CompletionStage.class.getName());
        if (cf.isDone()) {
            final Map<String, Object> out = new LinkedHashMap<>(6);
            out.put("$fut", futureHandleId);
            out.put("done", Boolean.TRUE);
            if (cf.isCompletedExceptionally()) {
                Throwable cause;
                try {
                    cf.join();
                    cause = new IllegalStateException("Async operation failed");
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    cause = unwrapCompletionThrowable(failure);
                }
                out.put("ok", Boolean.FALSE);
                out.put("err", buildWireFutureError(cause));
            } else {
                out.put("ok", Boolean.TRUE);
                out.put("v", withCapabilityScope(capturedScope, () -> toWire(cf.getNow(null))));
            }
            return out;
        }
        cf.whenComplete((val, err) -> {
            if (err == null) {
                try {
                    final Object wireVal = withCapabilityScope(capturedScope, () -> toWire(val));
                    callbackSender.sendFutureCompleted(futureHandleId, true, wireVal, null);
                } catch (Throwable encodeErr) {
                    FatalErrors.rethrowIfFatal(encodeErr);
                    callbackSender.sendFutureCompleted(futureHandleId, false, null, buildWireFutureError(encodeErr));
                }
            } else {
                final Throwable cause = unwrapCompletionThrowable(err);
                callbackSender.sendFutureCompleted(futureHandleId, false, null, buildWireFutureError(cause));
            }
        });
        return Map.of("$fut", futureHandleId, "done", Boolean.FALSE);
    }

    private static Throwable unwrapCompletionThrowable(final Throwable err) {
        Throwable cur = err;
        while ((cur instanceof CompletionException || cur instanceof ExecutionException) && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }

    private Map<String, Object> buildWireFutureError(final Throwable cause) {
        final Map<String, Object> err = new LinkedHashMap<>(6);
        final String code = cause instanceof CancellationException ? "FUTURE_CANCELLED" : "SDK_CALL_FAILED";
        final String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                ? cause.getMessage()
                : cause.getClass().getSimpleName();
        err.put("code", code);
        err.put("msg", msg);
        err.put("type", cause.getClass().getName());
        final Map<String, Object> fields = encodeExceptionFields(cause);
        if (!fields.isEmpty()) {
            err.put("fields", fields);
        }
        return err;
    }

    /**
     * Serializes structured domain fields for admitted public SDK exception subclasses into a
     * wire-ready map without reflection so Python plugins can call typed exception accessors.
     *
     * @param failure thrown or marshaled exception instance
     * @return map of snake_case accessor names to wire-encoded values, or an empty map
     */
    public Map<String, Object> encodeExceptionFields(final Throwable failure) {
        if (failure == null) {
            return Map.of();
        }
        try {
            if (failure instanceof CubismServiceException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(6);
                fields.put("code", toWire(ex.code()));
                fields.put("message", toWire(ex.message()));
                if (failure instanceof EditCancelledException cancelled) {
                    fields.put("source", toWire(cancelled.source()));
                }
                return fields;
            }
            if (failure instanceof ModelObjectOperationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("code", toWire(ex.code()));
                fields.put("committed_reference", toWire(ex.committedReference()));
                return fields;
            }
            if (failure instanceof ConfigRegistrationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("error", toWire(ex.error()));
                return fields;
            }
            if (failure instanceof ConfigSchemaValidationException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(2);
                fields.put("error", toWire(ex.error()));
                return fields;
            }
            if (failure instanceof CubismEditorApiUnavailableException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(6);
                fields.put("api_id", toWire(ex.apiId()));
                fields.put("active_version", toWire(ex.activeVersion()));
                fields.put("supported_versions", toWire(ex.supportedVersions()));
                return fields;
            }
            if (failure instanceof TextureAtlasPackingException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("texture_id", toWire(ex.textureId()));
                fields.put("reason", toWire(ex.reason()));
                return fields;
            }
            if (failure instanceof PluginServiceUnavailableException ex) {
                final Map<String, Object> fields = new LinkedHashMap<>(4);
                fields.put("service_type", toWire(ex.serviceType()));
                fields.put("service", toWire(ex.service()));
                return fields;
            }
        } catch (Throwable encodeFailure) {
            FatalErrors.rethrowIfFatal(encodeFailure);
        }
        return Map.of();
    }

    // -----------------------------------------------------------------------
    // SdkValueBridge Implementation (Three-Tier Payload Marshaling)
    // -----------------------------------------------------------------------

    @Override
    // Wire deserialization constructs generic collections/enums dynamically from SdkTypeDescriptor.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Object fromWire(final Object wireValue, final SdkTypeDescriptor targetType) throws Exception {
        Objects.requireNonNull(targetType, "targetType");
        final Class<?> rawType = targetType.rawType();
        if (!targetType.isParameterized()) {
            return fromWire(wireValue, rawType);
        }
        if (wireValue == null) {
            if (rawType == Optional.class) {
                return Optional.empty();
            }
            return null;
        }
        if (rawType == Optional.class) {
            if (targetType.typeArgumentCount() != 1) {
                throw new IllegalArgumentException(
                        "Optional type descriptor requires 1 type argument, got " + targetType.typeArgumentCount());
            }
            return Optional.ofNullable(fromWire(wireValue, targetType.typeArgument(0)));
        }
        if (Map.class.isAssignableFrom(rawType)) {
            if (targetType.typeArgumentCount() != 2) {
                throw new IllegalArgumentException(
                        "Map type descriptor requires 2 type arguments, got " + targetType.typeArgumentCount());
            }
            if (wireValue instanceof Map<?, ?> map) {
                if (map.get("$h") instanceof Number hid) {
                    return rawType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                final SdkTypeDescriptor keyType = targetType.typeArgument(0);
                final SdkTypeDescriptor valueType = targetType.typeArgument(1);
                if (map.get("$map") instanceof List<?> entries) {
                    return decodeTypedMap(entries, keyType, valueType);
                }
                final Map<Object, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put(fromWire(e.getKey(), keyType), fromWire(e.getValue(), valueType));
                }
                return unmodifiableMapSafe(out);
            }
            if (rawType.isInstance(wireValue)) {
                return rawType.cast(wireValue);
            }
            throw new IllegalArgumentException(
                    "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType);
        }
        if (Set.class.isAssignableFrom(rawType)
                || Collection.class.isAssignableFrom(rawType)
                || Iterable.class.isAssignableFrom(rawType)) {
            if (targetType.typeArgumentCount() != 1) {
                throw new IllegalArgumentException(
                        "Collection type descriptor requires 1 type argument, got " + targetType.typeArgumentCount());
            }
            if (wireValue instanceof Map<?, ?> map && map.get("$h") instanceof Number hid) {
                return rawType.cast(handles.resolve(ownerId, hid.longValue()));
            }
            if (wireValue instanceof Collection<?> coll) {
                final SdkTypeDescriptor elementType = targetType.typeArgument(0);
                final List<Object> decoded = new ArrayList<>(coll.size());
                for (Object item : coll) {
                    decoded.add(fromWire(item, elementType));
                }
                if (Set.class.isAssignableFrom(rawType)) {
                    return Set.copyOf(decoded);
                }
                return List.copyOf(decoded);
            }
            if (rawType.isInstance(wireValue)) {
                return rawType.cast(wireValue);
            }
            throw new IllegalArgumentException(
                    "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType);
        }
        if (wireValue instanceof Map<?, ?> map && rawType.isInterface()) {
            if (map.get("$cbm") instanceof Map<?, ?> rawMethodMap) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return createMultiMethodCallbackProxy(targetType, parseCallbackMethodMap(rawMethodMap), syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return createCallbackProxy(targetType, cbId.intValue(), syncMarked);
            }
        }
        return fromWire(wireValue, rawType);
    }

    @Override
    // Wire deserialization branches verify targetType before casting each constructed value to T.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <T> T fromWire(final Object wireValue, final Class<T> targetType) throws Exception {
        if (wireValue == null) {
            if (targetType == Optional.class) {
                return (T) Optional.empty();
            }
            if (targetType == OptionalInt.class) {
                return (T) OptionalInt.empty();
            }
            if (targetType == OptionalDouble.class) {
                return (T) OptionalDouble.empty();
            }
            if (targetType.isPrimitive()) {
                throw new IllegalArgumentException(
                        "Null wire value cannot convert to primitive " + targetType.getName());
            }
            return null;
        }
        if (targetType == Object.class) {
            return (T) decodeDynamicWire(wireValue);
        }
        if (targetType == Optional.class) {
            return (T) Optional.ofNullable(decodeDynamicWire(wireValue));
        }
        if (targetType == OptionalInt.class) {
            return (T) OptionalInt.of(((Number) wireValue).intValue());
        }
        if (targetType == OptionalDouble.class) {
            return (T) OptionalDouble.of(((Number) wireValue).doubleValue());
        }
        if (targetType == String.class) {
            if (wireValue instanceof Map<?, ?> map && map.containsKey("$p")) {
                return (T) resolveHostPath(wireValue).toString();
            }
            return (T) String.valueOf(wireValue);
        }
        if (targetType == Boolean.class || targetType == boolean.class) {
            if (wireValue instanceof Boolean b) {
                return (T) b;
            }
            throw new IllegalArgumentException(
                    "Expected boolean, got " + wireValue.getClass().getSimpleName());
        }
        if (targetType == Integer.class || targetType == int.class) {
            return (T) Integer.valueOf(((Number) wireValue).intValue());
        }
        if (targetType == Long.class || targetType == long.class) {
            return (T) Long.valueOf(((Number) wireValue).longValue());
        }
        if (targetType == Short.class || targetType == short.class) {
            return (T) Short.valueOf(((Number) wireValue).shortValue());
        }
        if (targetType == Byte.class || targetType == byte.class) {
            return (T) Byte.valueOf(((Number) wireValue).byteValue());
        }
        if (targetType == Float.class || targetType == float.class) {
            return (T) Float.valueOf(((Number) wireValue).floatValue());
        }
        if (targetType == Double.class || targetType == double.class) {
            return (T) Double.valueOf(((Number) wireValue).doubleValue());
        }
        if (targetType == Character.class || targetType == char.class) {
            final String s = String.valueOf(wireValue);
            if (s.isEmpty()) {
                throw new IllegalArgumentException("Empty string cannot convert to char");
            }
            return (T) Character.valueOf(s.charAt(0));
        }
        if (targetType == Path.class) {
            return (T) resolveHostPath(wireValue);
        }
        if (targetType == java.net.URI.class) {
            return (T) java.net.URI.create(String.valueOf(wireValue));
        }
        if (targetType == Duration.class) {
            final double seconds = ((Number) wireValue).doubleValue();
            return (T) Duration.ofNanos(Math.round(seconds * 1_000_000_000.0));
        }
        if (targetType == Instant.class) {
            final double epochSeconds = ((Number) wireValue).doubleValue();
            final long secs = (long) Math.floor(epochSeconds);
            final long nanos = Math.round((epochSeconds - secs) * 1_000_000_000.0);
            return (T) Instant.ofEpochSecond(secs, nanos);
        }
        if (targetType == Locale.class) {
            return (T) Locale.forLanguageTag(String.valueOf(wireValue));
        }
        if (targetType == PluginCustomEvent.class) {
            return (T) decodeCustomEvent(wireValue);
        }
        if (targetType == Class.class) {
            if (wireValue instanceof Map<?, ?> map && map.get("$cls") instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
            }
            if (wireValue instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
            }
        }
        if (targetType == Enum.class) {
            if (wireValue instanceof Map<?, ?> map
                    && map.get("$e") instanceof String etype
                    && map.get("v") instanceof String ename) {
                return (T) dispatcher.decodeValueType(etype, ename, this);
            }
        }
        if (targetType.isEnum()) {
            if (wireValue instanceof Map<?, ?> map && map.get("v") instanceof String ename) {
                return (T) Enum.valueOf((Class<? extends Enum>) targetType.asSubclass(Enum.class), ename);
            }
            if (wireValue instanceof String ename) {
                return (T) Enum.valueOf((Class<? extends Enum>) targetType.asSubclass(Enum.class), ename);
            }
        }
        if (Throwable.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof Map<?, ?> map) {
                if (map.get("$h") instanceof Number hid) {
                    final Object resolved = handles.resolve(ownerId, hid.longValue());
                    return targetType.cast(resolved);
                }
                if (map.containsKey("$err")) {
                    return decodeThrowable(map, targetType);
                }
            }
            if (targetType.isInstance(wireValue)) {
                return targetType.cast(wireValue);
            }
        }
        if (targetType == InputStream.class) {
            if (wireValue instanceof byte[] bytes) {
                return (T) new ByteArrayInputStream(bytes);
            }
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$stream") instanceof Number sid) {
                    return targetType.cast(handles.resolve(ownerId, sid.longValue()));
                }
                if (m.get("$h") instanceof Number hid) {
                    return targetType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                if (m.get("$shm") != null && sharedMemory != null) {
                    final byte[] bytes = sharedMemory.readBytes(
                            ((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
                    return (T) new ByteArrayInputStream(bytes);
                }
                if (m.get("$arr") instanceof byte[] bytes) {
                    return (T) new ByteArrayInputStream(bytes);
                }
            }
        }
        if (targetType == Reader.class) {
            if (wireValue instanceof String s) {
                return (T) new StringReader(s);
            }
            if (wireValue instanceof byte[] bytes) {
                return (T) new StringReader(new String(bytes, StandardCharsets.UTF_8));
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$h") instanceof Number hid) {
                return targetType.cast(handles.resolve(ownerId, hid.longValue()));
            }
        }
        if (targetType == OutputStream.class) {
            if (wireValue instanceof OutputStream existing) {
                return (T) existing;
            }
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$h") instanceof Number hid) {
                    return targetType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                if (m.get("$cbm") instanceof Map<?, ?> rawMethodMap) {
                    return (T) createCallbackOutputStream(parseCallbackMethodMap(rawMethodMap));
                }
            }
        }
        if (targetType.isArray()) {
            return (T) decodeArray(wireValue, targetType);
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                final Object resolved = handles.resolve(ownerId, hid.longValue());
                return targetType.cast(resolved);
            }
            if (map.get("$r") instanceof String rtype) {
                final Object rec = dispatcher.decodeValueType(rtype, map.get("f"), this);
                return targetType.cast(rec);
            }
            if (map.get("$e") instanceof String etype && map.get("v") instanceof String ename) {
                final Object enumVal = dispatcher.decodeValueType(etype, ename, this);
                return targetType.cast(enumVal);
            }
            if (map.get("$cbm") instanceof Map<?, ?> rawMethodMap && targetType.isInterface()) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return (T) createMultiMethodCallbackProxy(
                        SdkTypeDescriptor.of(targetType), parseCallbackMethodMap(rawMethodMap), syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId && targetType.isInterface()) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return (T) createCallbackProxy(SdkTypeDescriptor.of(targetType), cbId.intValue(), syncMarked);
            }
            if (targetType.isRecord()) {
                return targetType.cast(dispatcher.decodeValueType(targetType.getName(), map, this));
            }
            if (Map.class.isAssignableFrom(targetType)) {
                if (map.get("$map") instanceof List<?> entries) {
                    return (T) decodeTypedMap(entries);
                }
                final Map<Object, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put(decodeDynamicWire(e.getKey()), decodeDynamicWire(e.getValue()));
                }
                return (T) unmodifiableMapSafe(out);
            }
        }
        if (wireValue instanceof List<?> list) {
            final List<Object> decoded = new ArrayList<>(list.size());
            for (Object item : list) {
                decoded.add(decodeDynamicWire(item));
            }
            if (Set.class.isAssignableFrom(targetType)) {
                return (T) Set.copyOf(decoded);
            }
            if (Collection.class.isAssignableFrom(targetType) || Iterable.class.isAssignableFrom(targetType)) {
                return (T) List.copyOf(decoded);
            }
        }
        if (targetType.isInstance(wireValue)) {
            return targetType.cast(wireValue);
        }
        throw new IllegalArgumentException(
                "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType.getName());
    }

    private Object decodeDynamicWire(final Object wireValue) throws Exception {
        if (wireValue == null
                || wireValue instanceof Boolean
                || wireValue instanceof Number
                || wireValue instanceof String
                || wireValue instanceof byte[]) {
            return wireValue;
        }
        if (wireValue instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(decodeDynamicWire(item));
            }
            return List.copyOf(out);
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$map") instanceof List<?> entries) {
                return decodeTypedMap(entries);
            }
            if (map.containsKey("$err")) {
                return decodeThrowable(map, Throwable.class);
            }
            if (map.get("$h") instanceof Number hid) {
                return handles.resolve(ownerId, hid.longValue());
            }
            if (map.get("$e") instanceof String etype && map.get("v") instanceof String ename) {
                return dispatcher.decodeValueType(etype, ename, this);
            }
            if (map.get("$r") instanceof String rtype) {
                if (PluginCustomEvent.class.getName().equals(rtype)) {
                    return decodeCustomEvent(map);
                }
                return dispatcher.decodeValueType(rtype, map.get("f"), this);
            }
            if (map.get("$cls") instanceof String cname) {
                return dispatcher.resolveSdkClass(cname);
            }
            if (map.containsKey("$p")) {
                return resolveHostPath(map);
            }
            final Map<Object, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                out.put(decodeDynamicWire(e.getKey()), decodeDynamicWire(e.getValue()));
            }
            return unmodifiableMapSafe(out);
        }
        return wireValue;
    }

    private Map<Object, Object> decodeTypedMap(final List<?> entries) throws Exception {
        final Map<Object, Object> out = new LinkedHashMap<>(entries.size() * 2);
        for (Object rawPair : entries) {
            if (!(rawPair instanceof List<?> pair) || pair.size() != 2) {
                throw new IllegalArgumentException("Malformed $map entry pair");
            }
            out.put(decodeDynamicWire(pair.get(0)), decodeDynamicWire(pair.get(1)));
        }
        return unmodifiableMapSafe(out);
    }

    private Map<Object, Object> decodeTypedMap(
            final List<?> entries, final SdkTypeDescriptor keyType, final SdkTypeDescriptor valueType)
            throws Exception {
        final Map<Object, Object> out = new LinkedHashMap<>(entries.size() * 2);
        for (Object rawPair : entries) {
            if (!(rawPair instanceof List<?> pair) || pair.size() != 2) {
                throw new IllegalArgumentException("Malformed $map entry pair");
            }
            out.put(fromWire(pair.get(0), keyType), fromWire(pair.get(1), valueType));
        }
        return unmodifiableMapSafe(out);
    }

    private static Map<Object, Object> unmodifiableMapSafe(final Map<Object, Object> map) {
        return Collections.unmodifiableMap(map);
    }

    private static <T> T decodeThrowable(final Map<?, ?> map, final Class<T> targetType) throws Exception {
        final String errType = map.get("$err") instanceof String s ? s : "";
        final String rawMsg = map.get("msg") != null ? String.valueOf(map.get("msg")) : "";
        final String message = !rawMsg.isEmpty() ? rawMsg : errType;
        if (targetType == Throwable.class || targetType == Exception.class || targetType == RuntimeException.class) {
            return targetType.cast(new RuntimeException(message));
        }
        try {
            return targetType.cast(
                    ReflectAccess.publicConstructor(targetType, String.class).newInstance(message));
        } catch (NoSuchMethodException noStringCtor) {
            throw new IllegalArgumentException(
                    "Cannot construct Throwable subtype " + targetType.getName(), noStringCtor);
        }
    }

    private Object decodeArray(final Object wireValue, final Class<?> arrayType) throws Exception {
        final Class<?> componentType = arrayType.getComponentType();
        if (componentType == byte.class && wireValue instanceof byte[] b) {
            return b;
        }
        if (WireArrayCodec.isBinaryArrayWireMap(wireValue)) {
            return WireArrayCodec.decode((Map<?, ?>) wireValue, arrayType, sharedMemory);
        }
        if (componentType == double.class && wireValue instanceof List<?> list) {
            final double[] out = new double[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).doubleValue();
            }
            return out;
        }
        if (componentType == float.class && wireValue instanceof List<?> list) {
            final float[] out = new float[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).floatValue();
            }
            return out;
        }
        if (componentType == int.class && wireValue instanceof List<?> list) {
            final int[] out = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).intValue();
            }
            return out;
        }
        if (wireValue instanceof List<?> list) {
            final Object arr = Array.newInstance(componentType, list.size());
            for (int i = 0; i < list.size(); i++) {
                Array.set(arr, i, fromWire(list.get(i), componentType));
            }
            return arr;
        }
        throw new IllegalArgumentException("Cannot decode array of " + componentType.getName());
    }

    @Override
    public Object toWire(final Object javaValue) throws Exception {
        if (javaValue == null
                || javaValue instanceof Boolean
                || javaValue instanceof Integer
                || javaValue instanceof Long
                || javaValue instanceof Short
                || javaValue instanceof Byte
                || javaValue instanceof Double
                || javaValue instanceof Float
                || javaValue instanceof String) {
            return javaValue;
        }
        if (javaValue instanceof BigInteger bigInt) {
            return encodeBigInteger(bigInt);
        }
        if (javaValue instanceof BigDecimal bigDec) {
            return encodeBigDecimal(bigDec);
        }
        if (javaValue instanceof Character ch) {
            return ch.toString();
        }
        if (javaValue instanceof Optional<?> opt) {
            return opt.isPresent() ? toWire(opt.orElseThrow()) : null;
        }
        if (javaValue instanceof OptionalInt optInt) {
            return optInt.isPresent() ? optInt.getAsInt() : null;
        }
        if (javaValue instanceof OptionalDouble optDouble) {
            return optDouble.isPresent() ? optDouble.getAsDouble() : null;
        }
        if (javaValue instanceof Path path) {
            return issueHostPathEnvelope(path);
        }
        if (javaValue instanceof java.net.URI uri) {
            return uri.toString();
        }
        if (javaValue instanceof Duration duration) {
            return duration.toNanos() / 1_000_000_000.0;
        }
        if (javaValue instanceof Instant instant) {
            return instant.getEpochSecond() + (instant.getNano() / 1_000_000_000.0);
        }
        if (javaValue instanceof Locale locale) {
            return locale.toLanguageTag();
        }
        if (javaValue instanceof Class<?> cls) {
            return Map.of("$cls", cls.getName());
        }
        if (javaValue instanceof Enum<?> e && !shouldSerializeEnumAsHandle(e)) {
            return Map.of("$e", e.getDeclaringClass().getName(), "v", e.name());
        }
        if (javaValue instanceof byte[] bytes) {
            if (sharedMemory != null && bytes.length >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeBytes(
                        bytes, "|u1", new SharedMemoryArena.ListShape(new int[] {bytes.length}));
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            return bytes;
        }
        if (javaValue instanceof double[] doubles) {
            if (sharedMemory != null
                    && doubles.length * Double.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeDoubles(doubles);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Double> out = new ArrayList<>(doubles.length);
            for (double v : doubles) {
                out.add(v);
            }
            return out;
        }
        if (javaValue instanceof float[] floats) {
            if (sharedMemory != null && floats.length * Float.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeFloats(floats);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Double> out = new ArrayList<>(floats.length);
            for (float v : floats) {
                out.add((double) v);
            }
            return out;
        }
        if (javaValue instanceof int[] ints) {
            if (sharedMemory != null && ints.length * Integer.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeInts(ints);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Integer> out = new ArrayList<>(ints.length);
            for (int v : ints) {
                out.add(v);
            }
            return out;
        }
        if (javaValue.getClass().isArray()) {
            final int len = Array.getLength(javaValue);
            final List<Object> out = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                out.add(toWire(Array.get(javaValue, i)));
            }
            return out;
        }
        if (javaValue instanceof CompletionStage<?> stage) {
            return wrapCompletionStage(stage);
        }
        if (javaValue instanceof InputStream stream) {
            return registerStreamHandle(stream);
        }
        if (javaValue instanceof Throwable failure) {
            final Map<String, Object> out = new LinkedHashMap<>(6);
            out.put("$err", failure.getClass().getName());
            out.put("msg", failure.getMessage() != null ? failure.getMessage() : "");
            final Map<String, Object> fields = encodeExceptionFields(failure);
            if (!fields.isEmpty()) {
                out.put("fields", fields);
            }
            return out;
        }
        if (javaValue instanceof BatchResultList batchResultList) {
            return encodeBatchResultList(batchResultList);
        }
        if (javaValue instanceof PluginCustomEvent customEvent) {
            return encodeCustomEvent(customEvent);
        }
        if (javaValue instanceof Record) {
            final Object encodedRecord = dispatcher.tryEncodeRecord(javaValue, this);
            if (encodedRecord != null) {
                return encodedRecord;
            }
        }
        if (javaValue instanceof Map<?, ?> map) {
            boolean allPlainStringKeys = true;
            for (Object key : map.keySet()) {
                if (!(key instanceof String s) || RESERVED_WIRE_TAGS.contains(s)) {
                    allPlainStringKeys = false;
                    break;
                }
            }
            if (allPlainStringKeys) {
                final Map<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put((String) e.getKey(), toWire(e.getValue()));
                }
                return out;
            }
            final List<Object> entries = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> e : map.entrySet()) {
                final List<Object> pair = new ArrayList<>(2);
                pair.add(toWire(e.getKey()));
                pair.add(toWire(e.getValue()));
                entries.add(pair);
            }
            return Map.of("$map", entries);
        }
        if (javaValue instanceof Iterable<?> iter) {
            final List<Object> out = new ArrayList<>();
            for (Object item : iter) {
                out.add(toWire(item));
            }
            return out;
        }
        final GatewayPermissionPolicy.ClassPermissionMetadata typeMeta =
                GatewayPermissionPolicy.metadataFor(javaValue.getClass());
        final String sdkType = typeMeta.primarySdkTypeName();
        final HandleCapabilityScope propagatedScope =
                typeMeta.canReceivePropagatedScope() ? activeCapabilityScope.get() : null;
        final AutoCloseable trackedCloseable = isSessionOwnedCloseable(javaValue) ? (AutoCloseable) javaValue : null;
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        final List<Integer> associatedCallbacks =
                trackedCloseable != null && activeContext != null && !activeContext.callScopedOneShot
                        ? activeContext.resolveCallbackIds()
                        : List.of();
        boolean tracked = false;
        if (trackedCloseable != null) {
            tracked = trackedRegistrations.track(trackedCloseable, associatedCallbacks);
            if (activeContext != null && !activeContext.callScopedOneShot) {
                activeContext.markTrackedByRegistration();
            }
            if (!tracked) {
                // Close immediately when the session has already drained to prevent orphaned handles.
                closeTrackedHandleDeterministically(trackedCloseable);
                notifyReleaseCallbacks(associatedCallbacks);
            }
        }
        final long handleId;
        try {
            handleId = handles.register(ownerId, javaValue, sdkType, propagatedScope);
        } catch (RuntimeException failure) {
            if (tracked) {
                final SessionRegistrationTracker.TrackedEntry removed =
                        trackedRegistrations.untrackEntry(trackedCloseable);
                if (removed != null) {
                    closeTrackedHandleDeterministically(trackedCloseable);
                    notifyReleaseCallbacks(removed.callbackIds());
                }
            }
            throw failure;
        }
        return Map.of("$h", handleId, "$t", sdkType);
    }

    private static Map<String, Object> encodeCustomEvent(final PluginCustomEvent event) {
        final Map<String, Object> fields = new LinkedHashMap<>(8);
        fields.put("provider_id", event.providerId());
        fields.put("event_id", event.eventId());
        fields.put("contract_version", event.contractVersion());
        fields.put("payload", encodeCustomEventPayload(event.payload()));
        final Map<String, Object> envelope = new LinkedHashMap<>(4);
        envelope.put("$r", PluginCustomEvent.class.getName());
        envelope.put("f", fields);
        return envelope;
    }

    private static Object encodeCustomEventPayload(final Object value) {
        if (value == null
                || value instanceof Boolean
                || value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Float
                || value instanceof Double
                || value instanceof String) {
            return value;
        }
        if (value instanceof byte[] bytes) {
            return bytes.clone();
        }
        if (value instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(encodeCustomEventPayload(item));
            }
            return out;
        }
        if (value instanceof Map<?, ?> map) {
            boolean allPlainStringKeys = true;
            for (Object key : map.keySet()) {
                if (!(key instanceof String s) || RESERVED_WIRE_TAGS.contains(s)) {
                    allPlainStringKeys = false;
                    break;
                }
            }
            if (allPlainStringKeys) {
                final Map<String, Object> out = new LinkedHashMap<>(map.size() * 2);
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    out.put((String) entry.getKey(), encodeCustomEventPayload(entry.getValue()));
                }
                return out;
            }
            final List<Object> entries = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                final List<Object> pair = new ArrayList<>(2);
                pair.add(encodeCustomEventPayload(entry.getKey()));
                pair.add(encodeCustomEventPayload(entry.getValue()));
                entries.add(pair);
            }
            return Map.of("$map", entries);
        }
        throw new IllegalArgumentException("Unsupported PluginCustomEvent payload value type: "
                + value.getClass().getName());
    }

    private static PluginCustomEvent decodeCustomEvent(final Object wireValue) {
        if (wireValue instanceof PluginCustomEvent existing) {
            return existing;
        }
        if (!(wireValue instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("Expected PluginCustomEvent wire map, got "
                    + wireValue.getClass().getName());
        }
        final Map<?, ?> fields;
        if (rawMap.get("$r") instanceof String rtype) {
            if (!PluginCustomEvent.class.getName().equals(rtype)) {
                throw new IllegalArgumentException("Unexpected record type for PluginCustomEvent: " + rtype);
            }
            if (!(rawMap.get("f") instanceof Map<?, ?> fieldMap)) {
                throw new IllegalArgumentException("Malformed PluginCustomEvent record fields");
            }
            fields = fieldMap;
        } else {
            if (isWireTagMap(rawMap)) {
                throw new IllegalArgumentException("Host handles and wire tags are forbidden in PluginCustomEvent");
            }
            fields = rawMap;
        }
        final Object providerId =
                fields.containsKey("provider_id") ? fields.get("provider_id") : fields.get("providerId");
        final Object eventId = fields.containsKey("event_id") ? fields.get("event_id") : fields.get("eventId");
        final Object contractVersion =
                fields.containsKey("contract_version") ? fields.get("contract_version") : fields.get("contractVersion");
        if (!(providerId instanceof String p)
                || !(eventId instanceof String e)
                || !(contractVersion instanceof String v)) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent requires String providerId, eventId, and contractVersion");
        }
        final Map<String, ?> payload = decodeCustomEventPayload(fields.get("payload"));
        return new PluginCustomEvent(p, e, v, payload);
    }

    private static Map<String, ?> decodeCustomEventPayload(final Object wireValue) {
        if (wireValue == null) {
            return Map.of();
        }
        if (!(wireValue instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("PluginCustomEvent payload must be a string-keyed map, got "
                    + wireValue.getClass().getName());
        }
        final Map<String, Object> decoded = decodeCustomPayloadMap(map, 1);
        return PluginCustomEvent.sanitizePayload(decoded);
    }

    private static Map<String, Object> decodeCustomPayloadMap(final Map<?, ?> map, final int depth) {
        if (depth > PluginCustomEvent.MAX_PAYLOAD_DEPTH) {
            throw new IllegalArgumentException("PluginCustomEvent payload nesting depth exceeds maximum of "
                    + PluginCustomEvent.MAX_PAYLOAD_DEPTH);
        }
        if (map.size() == 1 && map.get("$map") instanceof List<?> entries) {
            final Map<String, Object> out = new LinkedHashMap<>(entries.size() * 2);
            for (Object rawPair : entries) {
                if (!(rawPair instanceof List<?> pair) || pair.size() != 2 || !(pair.get(0) instanceof String key)) {
                    throw new IllegalArgumentException(
                            "PluginCustomEvent payload map keys must be non-null String values");
                }
                out.put(key, decodeCustomPayloadValue(pair.get(1), depth + 1));
            }
            return out;
        }
        if (isWireTagMap(map)) {
            throw new IllegalArgumentException(
                    "Host handles and reserved wire tags are forbidden in PluginCustomEvent payloads");
        }
        final Map<String, Object> out = new LinkedHashMap<>(map.size() * 2);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("PluginCustomEvent payload map keys must be non-null String values");
            }
            out.put(key, decodeCustomPayloadValue(entry.getValue(), depth + 1));
        }
        return out;
    }

    private static Object decodeCustomPayloadValue(final Object wireValue, final int depth) {
        if (wireValue == null
                || wireValue instanceof Boolean
                || wireValue instanceof Byte
                || wireValue instanceof Short
                || wireValue instanceof Integer
                || wireValue instanceof Long
                || wireValue instanceof Float
                || wireValue instanceof Double
                || wireValue instanceof String) {
            return wireValue;
        }
        if (wireValue instanceof byte[] bytes) {
            return bytes.clone();
        }
        if (wireValue instanceof List<?> list) {
            if (depth > PluginCustomEvent.MAX_PAYLOAD_DEPTH) {
                throw new IllegalArgumentException("PluginCustomEvent payload nesting depth exceeds maximum of "
                        + PluginCustomEvent.MAX_PAYLOAD_DEPTH);
            }
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(decodeCustomPayloadValue(item, depth + 1));
            }
            return out;
        }
        if (wireValue instanceof Map<?, ?> map) {
            return decodeCustomPayloadMap(map, depth);
        }
        throw new IllegalArgumentException("Unsupported PluginCustomEvent payload value type: "
                + wireValue.getClass().getName());
    }

    private static Map<String, Object> sliceToMap(final SharedMemoryArena.Slice slice) {
        final List<Integer> shape = new ArrayList<>(slice.shape().length);
        for (int d : slice.shape()) {
            shape.add(d);
        }
        final Map<String, Object> out = new LinkedHashMap<>(8);
        out.put("$shm", slice.path());
        out.put("off", slice.offset());
        out.put("len", slice.length());
        out.put("dt", slice.dtype());
        out.put("sh", shape);
        return out;
    }

    @Override
    public int compatibilityScore(final Object wireValue, final Class<?> targetType) {
        if (wireValue == null) {
            if (targetType.isPrimitive()) {
                return -1;
            }
            if (targetType == Optional.class || targetType == OptionalInt.class || targetType == OptionalDouble.class) {
                return 5;
            }
            return 1;
        }
        if (targetType == OptionalInt.class && (wireValue instanceof Integer || wireValue instanceof Long)) {
            return 8;
        }
        if (targetType == OptionalDouble.class && wireValue instanceof Number) {
            return 7;
        }
        if ((targetType == String.class) && wireValue instanceof String) {
            return 10;
        }
        if ((targetType == boolean.class || targetType == Boolean.class) && wireValue instanceof Boolean) {
            return 10;
        }
        if ((targetType == int.class
                        || targetType == Integer.class
                        || targetType == long.class
                        || targetType == Long.class)
                && (wireValue instanceof Integer || wireValue instanceof Long)) {
            return 10;
        }
        if ((targetType == double.class
                        || targetType == Double.class
                        || targetType == float.class
                        || targetType == Float.class)
                && wireValue instanceof Number) {
            return 9;
        }
        if (targetType == byte[].class && wireValue instanceof byte[]) {
            return 10;
        }
        if (targetType.isArray() && WireArrayCodec.isBinaryArrayWireMap(wireValue)) {
            return WireArrayCodec.compatibilityScore((Map<?, ?>) wireValue, targetType);
        }
        if (InputStream.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof byte[]) {
                return 8;
            }
            if (wireValue instanceof Map<?, ?> m && (m.containsKey("$shm") || m.get("$arr") instanceof byte[])) {
                return 8;
            }
        }
        if (Reader.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof String) {
                return 8;
            }
            if (wireValue instanceof byte[]) {
                return 7;
            }
        }
        if (OutputStream.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$h") instanceof Number hid) {
                    try {
                        final Object obj = handles.resolve(ownerId, hid.longValue());
                        return targetType.isInstance(obj) ? 10 : -1;
                    } catch (RuntimeException invalid) {
                        return -1;
                    }
                }
                if (targetType == OutputStream.class
                        && m.get("$cbm") instanceof Map<?, ?> rawMethodMap
                        && rawMethodMap.get("write") instanceof Number) {
                    return 8;
                }
            }
            if (targetType.isInstance(wireValue)) {
                return 10;
            }
            return -1;
        }
        if (Throwable.class.isAssignableFrom(targetType)) {
            if (targetType.isInstance(wireValue)) {
                return 10;
            }
            if (wireValue instanceof Map<?, ?> m && m.containsKey("$err")) {
                return 9;
            }
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                try {
                    final Object obj = handles.resolve(ownerId, hid.longValue());
                    if (targetType.isInstance(obj)) {
                        return 10;
                    }
                    return targetType == Optional.class ? 3 : -1;
                } catch (RuntimeException invalid) {
                    return -1;
                }
            }
            if ((map.get("$cb") != null || map.get("$cbm") != null) && targetType.isInterface()) {
                return 8;
            }
            if (map.get("$cls") != null && targetType == Class.class) {
                return 10;
            }
            if (map.containsKey("$p")) {
                if (targetType == Path.class) {
                    return tryResolveHostPath(map) != null ? 10 : -1;
                }
                if (targetType == String.class) {
                    return tryResolveHostPath(map) != null ? 9 : -1;
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$e") instanceof String etype) {
                if (targetType.getName().equals(etype)) {
                    return 10;
                }
                if (targetType == Enum.class) {
                    return 8;
                }
                try {
                    final Class<?> resolved = dispatcher.resolveSdkClass(etype);
                    if (targetType.isAssignableFrom(resolved)) {
                        return 9;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Not an admitted SDK class
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$r") instanceof String rtype) {
                if (targetType.getName().equals(rtype)) {
                    return 10;
                }
                try {
                    final Class<?> resolved = dispatcher.resolveSdkClass(rtype);
                    if (targetType.isAssignableFrom(resolved)) {
                        return 9;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Not an admitted SDK class
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$map") instanceof List<?>) {
                if (Map.class.isAssignableFrom(targetType)) {
                    return 10;
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (!isWireTagMap(map) && Map.class.isAssignableFrom(targetType)) {
                return 8;
            }
        }
        if (wireValue instanceof List<?> && (Collection.class.isAssignableFrom(targetType) || targetType.isArray())) {
            return 7;
        }
        if (targetType == Optional.class) {
            return 3;
        }
        if (targetType == Object.class) {
            return 1;
        }
        return -1;
    }

    /**
     * Dispatches a declared {@link dev.turboism.sdk.cubism.CubismPlugin} hook method to Python
     * using this session's wire codecs, {@link CubismHookDispatchCatalog}, bounded EDT-safe
     * synchronous callback dispatch, and asynchronous callback telemetry.
     *
     * <p>Non-{@code void} transform hooks and the 13 synchronous {@code void} lifecycle/pre-operation
     * hooks registered in {@link CubismHookDispatchCatalog#synchronousVoidHooks()} execute via
     * {@link #dispatchSyncCallback}. All remaining 46 observation {@code void} hooks dispatch via
     * {@link #sendAsyncCallbackWithTelemetry} with normalized {@code <Interface>#<method>}
     * diagnostic metadata.
     *
     * @param method Java hook interface method being invoked
     * @param callbackId Python-registered callback identifier for the declared hook
     * @param methodArgs Java hook invocation arguments
     * @return decoded hook return value, or {@code null} for {@code void} hooks
     * @throws Exception if synchronous dispatch fails, times out, or the worker disconnects
     */
    public Object invokeHookCallback(final Method method, final int callbackId, final Object[] methodArgs)
            throws Exception {
        final List<Object> encodedArgs = encodeArgs(methodArgs);
        final CubismHookDispatchCatalog.HookDispatchMetadata metadata = CubismHookDispatchCatalog.metadata(method);
        if (metadata != null) {
            return switch (metadata.mode()) {
                case SYNC_VOID -> {
                    dispatchSyncCallback(
                            method.getDeclaringClass(), method, callbackId, method.getName(), methodArgs, encodedArgs);
                    yield null;
                }
                case ASYNC_OBSERVE -> {
                    sendAsyncCallbackWithTelemetry(
                            callbackId, method.getName(), encodedArgs, metadata.diagnosticName());
                    yield null;
                }
                case SYNC_TRANSFORM -> {
                    final Object wireResult = dispatchSyncCallback(
                            method.getDeclaringClass(), method, callbackId, method.getName(), methodArgs, encodedArgs);
                    yield fromWire(wireResult, CallbackReturnTypeResolver.resolve(method));
                }
            };
        }
        final Class<?> returnType = method.getReturnType();
        final boolean isVoid = returnType == void.class || returnType == Void.class;
        if (isVoid) {
            sendAsyncCallbackWithTelemetry(
                    callbackId, method.getName(), encodedArgs, CubismHookDispatchCatalog.diagnosticName(method));
            return null;
        }
        final Object wireResult = dispatchSyncCallback(
                method.getDeclaringClass(), method, callbackId, method.getName(), methodArgs, encodedArgs);
        return fromWire(wireResult, CallbackReturnTypeResolver.resolve(method));
    }

    /**
     * Forwards validated asynchronous callback telemetry reported by the Python worker into this
     * session's backing {@link PluginEventBus} diagnostics.
     *
     * @param status diagnostic status ({@code "failed"} or {@code "slow"})
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds, or {@code <= 0} if absent
     */
    public void reportAsyncCallbackDiagnostic(
            final String status, final String eventTypeName, final long elapsedNanos) {
        reportAsyncCallbackDiagnostic(status, eventTypeName, elapsedNanos, 0L, -1, null, null);
    }

    /**
     * Forwards validated asynchronous callback telemetry reported by the Python worker into this
     * session's backing {@link PluginEventBus} diagnostics, route-level quarantine tracking, and
     * structured failure collection.
     *
     * @param status diagnostic status ({@code "failed"}, {@code "slow"}, or {@code "ok"})
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds, or {@code <= 0} if absent
     * @param routeId broker subscription sequence ID, or {@code <= 0} if absent
     * @param callbackId Python callback identifier, or {@code < 0} if absent
     * @param errType Python exception class name, or {@code null}
     * @param msg formatted Python exception message, or {@code null}
     */
    public void reportAsyncCallbackDiagnostic(
            final String status,
            final String eventTypeName,
            final long elapsedNanos,
            final long routeId,
            final int callbackId,
            final String errType,
            final String msg) {
        if (pluginEventBus == null || eventTypeName == null || eventTypeName.isBlank()) {
            return;
        }
        if ("failed".equals(status)) {
            pluginEventBus.reportAsyncSubscriberFailure(eventTypeName, routeId, callbackId, errType, msg);
            if (elapsedNanos >= 0L) {
                pluginEventBus.reportAsyncSubscriberDuration(eventTypeName, elapsedNanos, routeId);
            }
        } else if ("slow".equals(status) && elapsedNanos > 0L) {
            pluginEventBus.reportAsyncSubscriberDuration(eventTypeName, elapsedNanos, routeId);
        } else if ("ok".equals(status) && routeId > 0L) {
            pluginEventBus.reportAsyncSubscriberDuration(eventTypeName, Math.max(0L, elapsedNanos), routeId);
        }
    }

    /**
     * Dispatches a kernel-registered {@code @subscribe_event} callback to Python using the same
     * {@link RuntimeEventContractCatalog#isPythonSynchronousEventType(Class)} 3-tier routing contract
     * as proxy callbacks:
     * <ul>
     *   <li>{@code SYNCHRONOUS_INTERCEPT} ({@link dev.turboism.sdk.event.CancellableEvent}) and
     *       {@code SYNCHRONOUS_LIFECYCLE_BARRIER} (editor exit and project-file lifecycle phases)
     *       run synchronously with bounded timeouts and shutdown/unload deadlock protection.</li>
     *   <li>{@code SYNCHRONOUS_OBSERVATION} and {@code ASYNC} events are sent as one-way
     *       asynchronous callbacks with slow-delivery telemetry metadata.</li>
     * </ul>
     *
     * @param callbackId Python-registered callback identifier for the subscriber
     * @param canonicalSignature canonical diagnostic signature of the subscriber
     * @param event delivered {@link EventBus.TurboismEvent} instance
     * @throws Exception if encoding, synchronous dispatch, or a synchronous Python subscriber fails
     */
    public void invokeEventSubscriberCallback(
            final int callbackId, final String canonicalSignature, final EventBus.TurboismEvent event)
            throws Exception {
        Objects.requireNonNull(event, "event");
        final String label = canonicalSignature != null && !canonicalSignature.isBlank()
                ? canonicalSignature
                : "EventSubscriber#" + callbackId;
        final Object[] rawArgs = new Object[] {event};
        final List<Object> encodedArgs = withCapabilityScope(
                GatewayPermissionPolicy.eventSubscriberCapabilityScope(), () -> encodeArgs(rawArgs));
        dispatchVoidCallback(label, callbackId, "accept", null, rawArgs, encodedArgs, false);
    }

    private static Map<String, Integer> parseCallbackMethodMap(final Map<?, ?> rawMethodMap) {
        final Map<String, Integer> methodMap = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawMethodMap.entrySet()) {
            if (entry.getKey() != null && entry.getValue() instanceof Number cid) {
                methodMap.put(String.valueOf(entry.getKey()), cid.intValue());
            }
        }
        return Map.copyOf(methodMap);
    }

    private static boolean isWireTagMap(final Map<?, ?> map) {
        for (Object key : map.keySet()) {
            if (key instanceof String s && RESERVED_WIRE_TAGS.contains(s)) {
                return true;
            }
        }
        return false;
    }

    private Object createCallbackProxy(
            final SdkTypeDescriptor interfaceDescriptor, final int callbackId, final boolean syncMarked) {
        final Class<?> interfaceType = interfaceDescriptor.rawType();
        final HandleCapabilityScope callbackScope = activeCapabilityScope.get();
        final Object proxy = Proxy.newProxyInstance(
                interfaceType.getClassLoader(), new Class<?>[] {interfaceType}, (p, method, methodArgs) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(
                                p,
                                method,
                                methodArgs,
                                "PythonCallbackProxy[" + interfaceType.getSimpleName() + "#" + callbackId + "]");
                    }
                    return invokeProxyMethod(
                            interfaceDescriptor,
                            method,
                            callbackId,
                            method.getName(),
                            methodArgs,
                            syncMarked,
                            callbackScope);
                });
        registerProxyCleanerIfNeeded(proxy, List.of(callbackId));
        return proxy;
    }

    private Object createMultiMethodCallbackProxy(
            final SdkTypeDescriptor interfaceDescriptor,
            final Map<String, Integer> methodMap,
            final boolean syncMarked) {
        final Class<?> interfaceType = interfaceDescriptor.rawType();
        final HandleCapabilityScope callbackScope = activeCapabilityScope.get();
        final Object proxy = Proxy.newProxyInstance(
                interfaceType.getClassLoader(), new Class<?>[] {interfaceType}, (p, method, methodArgs) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(
                                p,
                                method,
                                methodArgs,
                                "PythonMultiCallbackProxy[" + interfaceType.getSimpleName() + methodMap.keySet() + "]");
                    }
                    Integer cbId = methodMap.get(method.getName());
                    if (cbId == null) {
                        cbId = methodMap.get(camelToSnake(method.getName()));
                    }
                    if (cbId == null) {
                        if (method.isDefault()) {
                            return InvocationHandler.invokeDefault(p, method, methodArgs);
                        }
                        throw new UnsupportedOperationException("Python callback object for "
                                + interfaceType.getSimpleName()
                                + " does not implement method "
                                + method.getName());
                    }
                    return invokeProxyMethod(
                            interfaceDescriptor, method, cbId, method.getName(), methodArgs, syncMarked, callbackScope);
                });
        final LinkedHashSet<Integer> distinctIds = new LinkedHashSet<>(methodMap.values());
        registerProxyCleanerIfNeeded(proxy, List.copyOf(distinctIds));
        return proxy;
    }

    private static Number encodeBigInteger(final BigInteger value) {
        if (value.bitLength() <= SIGNED_LONG_BIT_LENGTH) {
            return value.longValueExact();
        }
        final double asDouble = value.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException(
                    "BigInteger value exceeds finite IEEE-754 double range and cannot be encoded on the wire");
        }
        return asDouble;
    }

    private static Number encodeBigDecimal(final BigDecimal value) {
        if (value.signum() == 0) {
            if (value.scale() <= 0) {
                return 0L;
            }
            return 0.0d;
        }
        if (value.scale() <= 0 && (long) value.precision() - (long) value.scale() <= MAX_LONG_DECIMAL_DIGITS) {
            final BigInteger exactInt = value.toBigIntegerExact();
            if (exactInt.bitLength() <= SIGNED_LONG_BIT_LENGTH) {
                return exactInt.longValueExact();
            }
        }
        final double asDouble = value.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException(
                    "BigDecimal value exceeds finite IEEE-754 double range and cannot be encoded on the wire");
        }
        return asDouble;
    }

    private OutputStream createCallbackOutputStream(final Map<String, Integer> methodMap) {
        final Integer writeCallbackId = methodMap.get("write");
        if (writeCallbackId == null) {
            throw new IllegalArgumentException("Python OutputStream callback object must implement write(bytes)");
        }
        final Integer flushCallbackId = methodMap.get("flush");
        final Integer closeCallbackId = methodMap.get(CLOSE_MEMBER_NAME);
        final PythonCallbackOutputStream stream =
                new PythonCallbackOutputStream(writeCallbackId, flushCallbackId, closeCallbackId);
        final LinkedHashSet<Integer> distinctIds = new LinkedHashSet<>(methodMap.values());
        registerProxyCleanerIfNeeded(stream, List.copyOf(distinctIds));
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        if (activeContext != null) {
            activeContext.registerOutputStream(stream);
        }
        return stream;
    }

    private final class PythonCallbackOutputStream extends OutputStream {
        private final int writeCallbackId;
        private final Integer flushCallbackId;
        private final Integer closeCallbackId;
        private final byte[] buffer = new byte[OUTPUT_STREAM_BUFFER_BYTES];
        private final Object lock = new Object();
        private int buffered;
        private boolean closed;

        private PythonCallbackOutputStream(
                final int writeCallbackId, final Integer flushCallbackId, final Integer closeCallbackId) {
            this.writeCallbackId = writeCallbackId;
            this.flushCallbackId = flushCallbackId;
            this.closeCallbackId = closeCallbackId;
        }

        @Override
        public void write(final int b) throws IOException {
            synchronized (lock) {
                ensureOpen();
                buffer[buffered++] = (byte) b;
                if (buffered == buffer.length) {
                    flushBufferLocked();
                }
            }
        }

        @Override
        public void write(final byte[] b, final int off, final int len) throws IOException {
            Objects.requireNonNull(b, "b");
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return;
            }
            synchronized (lock) {
                ensureOpen();
                if (len <= buffer.length - buffered) {
                    System.arraycopy(b, off, buffer, buffered, len);
                    buffered += len;
                    if (buffered == buffer.length) {
                        flushBufferLocked();
                    }
                    return;
                }
                flushBufferLocked();
                if (len < buffer.length) {
                    System.arraycopy(b, off, buffer, 0, len);
                    buffered = len;
                    return;
                }
                int cursor = off;
                int remaining = len;
                while (remaining > 0) {
                    final int chunkLen = Math.min(remaining, DEFAULT_STREAM_CHUNK_BYTES);
                    final byte[] chunk = Arrays.copyOfRange(b, cursor, cursor + chunkLen);
                    writeChunkLocked(chunk);
                    cursor += chunkLen;
                    remaining -= chunkLen;
                }
            }
        }

        @Override
        public void flush() throws IOException {
            synchronized (lock) {
                ensureOpen();
                flushBufferLocked();
                if (flushCallbackId != null) {
                    invokeStreamCallback(flushCallbackId, "flush", List.of());
                }
            }
        }

        @Override
        public void close() throws IOException {
            synchronized (lock) {
                if (closed) {
                    return;
                }
                try {
                    flushBufferLocked();
                    if (closeCallbackId != null) {
                        invokeStreamCallback(closeCallbackId, CLOSE_MEMBER_NAME, List.of());
                    }
                } finally {
                    closed = true;
                }
            }
        }

        private void flushBufferedOnly() throws IOException {
            synchronized (lock) {
                if (!closed) {
                    flushBufferLocked();
                }
            }
        }

        private void ensureOpen() throws IOException {
            if (closed) {
                throw new IOException("Python OutputStream proxy is closed");
            }
        }

        private void flushBufferLocked() throws IOException {
            if (buffered == 0) {
                return;
            }
            final byte[] chunk = Arrays.copyOf(buffer, buffered);
            buffered = 0;
            writeChunkLocked(chunk);
        }

        private void writeChunkLocked(final byte[] chunk) throws IOException {
            invokeStreamCallback(writeCallbackId, "write", List.of(chunk));
        }

        private void invokeStreamCallback(final int callbackId, final String methodName, final List<Object> encodedArgs)
                throws IOException {
            try {
                dispatchSyncCallback("OutputStream#" + methodName, callbackId, methodName, EMPTY_ARGS, encodedArgs);
            } catch (RuntimeException failure) {
                if (failure.getCause() instanceof InterruptedException
                        || Thread.currentThread().isInterrupted()) {
                    final InterruptedIOException interrupted = new InterruptedIOException(
                            "Python OutputStream." + methodName + "() interrupted: " + failure.getMessage());
                    interrupted.initCause(failure);
                    throw interrupted;
                }
                final String detail = failure.getMessage();
                throw new IOException(
                        "Python OutputStream."
                                + methodName
                                + "() failed"
                                + (detail != null && !detail.isBlank() ? ": " + detail : ""),
                        failure);
            }
        }
    }

    private void registerProxyCleanerIfNeeded(final Object proxy, final List<Integer> callbackIds) {
        if (callbackIds == null || callbackIds.isEmpty()) {
            return;
        }
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        if (activeContext != null && activeContext.callScopedOneShot) {
            activeContext.recordDeferredProxy(proxy, callbackIds);
            return;
        }
        final AtomicBoolean active = new AtomicBoolean(true);
        final Cleaner.Cleanable cleanable = CALLBACK_PROXY_CLEANER.register(
                proxy, new CallbackProxyCleanerAction(active, sessionClosed, callbackSender, callbackIds));
        if (activeContext != null) {
            activeContext.registerCleanable(new ArmedCleanable(active, cleanable));
        }
    }

    private Object invokeProxyMethod(
            final SdkTypeDescriptor interfaceDescriptor,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] methodArgs,
            final boolean syncMarked,
            final HandleCapabilityScope callbackScope)
            throws Exception {
        final List<Object> encodedArgs = withCapabilityScope(callbackScope, () -> encodeArgs(methodArgs));
        final Class<?> returnType = method.getReturnType();
        final boolean isVoid = returnType == void.class || returnType == Void.class;
        if (isVoid) {
            dispatchVoidCallback(
                    interfaceDescriptor.rawType().getSimpleName() + "#" + method.getName(),
                    callbackId,
                    methodName,
                    method,
                    methodArgs,
                    encodedArgs,
                    syncMarked);
            return null;
        }
        final Object wireResult = dispatchSyncCallback(
                interfaceDescriptor.rawType(), method, callbackId, methodName, methodArgs, encodedArgs);
        return fromWire(wireResult, CallbackReturnTypeResolver.resolve(interfaceDescriptor, method));
    }

    private void dispatchVoidCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Method method,
            final Object[] rawArgs,
            final List<Object> encodedArgs,
            final boolean syncMarked) {
        if (!syncMarked && !isSynchronousVoidInvocation(method, rawArgs)) {
            sendAsyncCallbackWithTelemetry(callbackId, methodName, encodedArgs, extractEventTypeName(rawArgs));
            return;
        }
        dispatchSyncCallback(callbackLabel, callbackId, methodName, rawArgs, encodedArgs);
    }

    private void sendAsyncCallbackWithTelemetry(
            final int callbackId, final String methodName, final List<Object> encodedArgs, final String eventTypeName) {
        if (eventTypeName != null && pluginEventBus != null) {
            callbackSender.sendAsyncCallback(
                    callbackId,
                    methodName,
                    rootContextHandleId,
                    encodedArgs,
                    eventTypeName,
                    pluginEventBus.slowDeliveryThreshold().toNanos(),
                    RuntimeEventBroker.currentDeliveryRouteId());
        } else {
            callbackSender.sendAsyncCallback(callbackId, methodName, rootContextHandleId, encodedArgs);
        }
    }

    private Object dispatchSyncCallback(
            final Class<?> interfaceType,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs) {
        return dispatchSyncCallback(
                interfaceType.getSimpleName() + "#" + method.getName(), callbackId, methodName, rawArgs, encodedArgs);
    }

    private Object dispatchSyncCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs) {
        if (sessionClosed.get()) {
            throw new IllegalStateException(
                    "Gateway session is closed for owner: " + ownerId + " (" + callbackLabel + ")");
        }
        final boolean onEdt = SwingUtilities.isEventDispatchThread();
        if (onEdt && activeEdtCallbacks.get() > 0) {
            throw new IllegalStateException(
                    "Reentrant synchronous Python callback on Swing EDT is not permitted: " + callbackLabel);
        }
        final Duration effectiveTimeout = onEdt ? edtCallbackTimeout : callbackTimeout;
        final long deadlineNanos = System.nanoTime() + effectiveTimeout.toNanos();
        final Set<Object> scopedEvents = collectEventArguments(rawArgs);
        final SyncCallbackTurn turn = new SyncCallbackTurn(Thread.currentThread(), onEdt, deadlineNanos, scopedEvents);
        // Enable pumping before starting the callback so immediate reentrant/read-only RPCs enqueue safely.
        turn.pumping = true;
        // Publish turn before incrementing activeEdtCallbacks so concurrent read-only RPCs always observe it.
        activeSyncTurns.add(turn);
        if (onEdt) {
            activeEdtCallbacks.incrementAndGet();
        }
        CompletableFuture<Object> asyncFuture = null;
        try {
            if (sessionClosed.get()) {
                throw new IllegalStateException(
                        "Gateway session is closed for owner: " + ownerId + " (" + callbackLabel + ")");
            }
            final InlineRpcAcceptor inlineRpcAcceptor = (rpcTask, onTurnClosed) ->
                    turn.offerInlineRpc(rpcTask, onTurnClosed, this::runInlineRpcWithCleanThreadState);
            asyncFuture = callbackSender.startSyncCallback(
                    callbackId, methodName, rootContextHandleId, encodedArgs, effectiveTimeout, inlineRpcAcceptor);
            if (asyncFuture != null) {
                turn.attachCallbackFuture(asyncFuture);
                return turn.awaitWithPump(asyncFuture, effectiveTimeout, callbackId);
            }
            turn.pumping = false;
            return callbackSender.sendSyncCallback(
                    callbackId, methodName, rootContextHandleId, encodedArgs, effectiveTimeout);
        } catch (RuntimeException runtime) {
            throw runtime;
        } catch (Exception failure) {
            throw new IllegalStateException("Synchronous Python callback failed: " + failure.getMessage(), failure);
        } finally {
            if (asyncFuture != null && !asyncFuture.isDone()) {
                asyncFuture.cancel(false);
            }
            if (onEdt) {
                activeEdtCallbacks.decrementAndGet();
            }
            turn.close();
            activeSyncTurns.remove(turn);
        }
    }

    private List<Object> encodeArgs(final Object[] methodArgs) throws Exception {
        final List<Object> encodedArgs = new ArrayList<>(methodArgs == null ? 0 : methodArgs.length);
        if (methodArgs != null) {
            for (Object a : methodArgs) {
                encodedArgs.add(toWire(a));
            }
        }
        return encodedArgs;
    }

    private static Object handleObjectMethod(
            final Object proxy, final Method method, final Object[] methodArgs, final String toStringLabel) {
        return switch (method.getName()) {
            case "toString" -> toStringLabel;
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == (methodArgs != null && methodArgs.length > 0 ? methodArgs[0] : null);
            default -> null;
        };
    }

    private static boolean isSynchronousVoidInvocation(final Method method, final Object[] methodArgs) {
        if (method != null) {
            for (Class<?> paramType : method.getParameterTypes()) {
                if (RuntimeEventContractCatalog.isPythonSynchronousEventType(paramType)) {
                    return true;
                }
            }
        }
        if (methodArgs != null) {
            for (Object arg : methodArgs) {
                if (arg != null && RuntimeEventContractCatalog.isPythonSynchronousEventType(arg.getClass())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String extractEventTypeName(final Object[] methodArgs) {
        if (methodArgs == null) {
            return null;
        }
        for (Object arg : methodArgs) {
            if (arg instanceof EventBus.TurboismEvent) {
                return arg.getClass().getName();
            }
        }
        return null;
    }

    private static Set<Object> collectEventArguments(final Object[] rawArgs) {
        if (rawArgs == null || rawArgs.length == 0) {
            return Set.of();
        }
        Set<Object> events = null;
        for (Object arg : rawArgs) {
            if (arg instanceof EventBus.TurboismEvent) {
                if (events == null) {
                    events = Collections.newSetFromMap(new IdentityHashMap<>());
                }
                events.add(arg);
            }
        }
        return events == null ? Set.of() : events;
    }

    private SyncCallbackTurn findScopedEventTurn(final Object receiver) {
        if (!(receiver instanceof EventBus.TurboismEvent)) {
            return null;
        }
        for (SyncCallbackTurn turn : activeSyncTurns) {
            if (turn.ownsEvent(receiver)) {
                return turn;
            }
        }
        return null;
    }

    private SyncCallbackTurn findActiveEdtTurn() {
        for (SyncCallbackTurn turn : activeSyncTurns) {
            if (turn.isActiveEdtTurn()) {
                return turn;
            }
        }
        return null;
    }

    private void runInlineRpcWithCleanThreadState(final Runnable rpcTask) {
        final Boolean previousUiTurn = activeUiTurn.get();
        final HandleCapabilityScope previousScope = activeCapabilityScope.get();
        final CallCallbackContext previousCallbackContext = activeCallCallbackContext.get();
        activeUiTurn.remove();
        activeCapabilityScope.remove();
        activeCallCallbackContext.remove();
        try {
            rpcTask.run();
        } finally {
            if (Boolean.TRUE.equals(previousUiTurn)) {
                activeUiTurn.set(Boolean.TRUE);
            } else {
                activeUiTurn.remove();
            }
            if (previousScope != null) {
                activeCapabilityScope.set(previousScope);
            } else {
                activeCapabilityScope.remove();
            }
            if (previousCallbackContext != null) {
                activeCallCallbackContext.set(previousCallbackContext);
            } else {
                activeCallCallbackContext.remove();
            }
        }
    }

    private Object withActiveUiTurn(final Callable<Object> task) throws Exception {
        final Boolean previous = activeUiTurn.get();
        activeUiTurn.set(Boolean.TRUE);
        try {
            return task.call();
        } finally {
            if (Boolean.TRUE.equals(previous)) {
                activeUiTurn.set(Boolean.TRUE);
            } else {
                activeUiTurn.remove();
            }
        }
    }

    private void rejectIfEdtCallbackActive(final String memberName) {
        if (activeEdtCallbacks.get() > 0) {
            throw new IllegalStateException(
                    "Nested EDT-bound host RPC is not permitted during an active Swing EDT Python callback: "
                            + memberName);
        }
    }

    private void rejectIfUiThreadActiveForOffEdtMethod(final String memberName) {
        if (activeEdtCallbacks.get() > 0
                || Boolean.TRUE.equals(activeUiTurn.get())
                || SwingUtilities.isEventDispatchThread()) {
            final String asyncMember = memberName + "Async";
            final String pythonAsyncMember = camelToSnake(memberName) + "_async";
            throw new IllegalStateException("Synchronous "
                    + memberName
                    + " cannot be invoked on the Swing EDT or during an active Swing EDT Python callback; use "
                    + asyncMember
                    + " ("
                    + pythonAsyncMember
                    + ") instead.");
        }
    }

    private static String camelToSnake(final String name) {
        final StringBuilder sb = new StringBuilder(name.length() + 4);
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) {
                    sb.append('_');
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static final class SyncCallbackTurn {
        private final Thread ownerThread;
        private final boolean edtOwned;
        private final long deadlineNanos;
        private final Set<Object> scopedEvents;
        private final BlockingQueue<Runnable> pumpQueue = new LinkedBlockingQueue<>();
        private final Object pumpLifecycleLock = new Object();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private volatile boolean pumping;
        private volatile CompletableFuture<Object> attachedFuture;
        private volatile Throwable abortCause;

        private SyncCallbackTurn(
                final Thread ownerThread,
                final boolean edtOwned,
                final long deadlineNanos,
                final Set<Object> scopedEvents) {
            this.ownerThread = ownerThread;
            this.edtOwned = edtOwned;
            this.deadlineNanos = deadlineNanos;
            this.scopedEvents = scopedEvents;
        }

        private boolean ownsEvent(final Object receiver) {
            return !closed.get() && scopedEvents.contains(receiver);
        }

        private boolean isActiveEdtTurn() {
            return edtOwned && pumping && !closed.get();
        }

        private long remainingNanos() {
            return deadlineNanos - System.nanoTime();
        }

        private boolean offerInlineRpc(
                final Runnable rpcTask, final Runnable onTurnClosed, final Consumer<Runnable> isolatedRunner) {
            synchronized (pumpLifecycleLock) {
                if (closed.get() || !pumping) {
                    return false;
                }
                return pumpQueue.offer(new InlineRpcTask(rpcTask, onTurnClosed, isolatedRunner));
            }
        }

        private Object executeOnOwnerThread(final Callable<Object> task, final Duration timeout) throws Exception {
            return executeOnOwnerThread(task, timeout.toNanos());
        }

        private Object executeOnOwnerThread(final Callable<Object> task, final long timeoutNanos) throws Exception {
            if (closed.get()) {
                throw new IllegalStateException("Callback scope is already closed");
            }
            if (timeoutNanos <= 0L) {
                throw new IllegalStateException(
                        "Callback deadline exceeded before executing host RPC",
                        new TimeoutException("Callback deadline exceeded"));
            }
            if (Thread.currentThread() == ownerThread) {
                return task.call();
            }
            final PumpedTask pumped = new PumpedTask(task);
            final boolean accepted;
            synchronized (pumpLifecycleLock) {
                accepted = !closed.get() && pumpQueue.offer(pumped);
            }
            if (!accepted) {
                throw new IllegalStateException("Callback scope is already closed");
            }
            return pumped.await(timeoutNanos);
        }

        private Object awaitWithPump(
                final CompletableFuture<Object> callbackFuture, final Duration timeout, final int callbackId)
                throws Exception {
            pumping = true;
            callbackFuture.whenComplete((ignoredVal, ignoredErr) -> pumpQueue.offer(WAKEUP_SENTINEL));
            while (!callbackFuture.isDone()) {
                final long remainingNanos = remainingNanos();
                if (remainingNanos <= 0L) {
                    throw new IllegalStateException(
                            "Python callback timed out after " + timeout.toMillis() + "ms (callbackId=" + callbackId
                                    + ")",
                            new TimeoutException("Python callback timed out after " + timeout.toMillis() + "ms"));
                }
                final Runnable next;
                try {
                    next = pumpQueue.poll(remainingNanos, TimeUnit.NANOSECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted awaiting Python callback " + callbackId, interrupted);
                }
                if (next != null && next != WAKEUP_SENTINEL) {
                    next.run();
                }
            }
            try {
                return callbackFuture.get();
            } catch (ExecutionException exec) {
                final Throwable cause = exec.getCause();
                if (cause instanceof Exception ex) {
                    throw ex;
                }
                throw FatalErrors.propagate(cause);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted awaiting Python callback " + callbackId, interrupted);
            }
        }

        private void attachCallbackFuture(final CompletableFuture<Object> future) {
            attachedFuture = future;
            final Throwable cause = abortCause;
            if (cause != null) {
                future.completeExceptionally(cause);
                pumpQueue.offer(WAKEUP_SENTINEL);
            }
        }

        private void abort(final Throwable cause) {
            abortCause = cause;
            final CompletableFuture<Object> future = attachedFuture;
            if (future != null) {
                future.completeExceptionally(cause);
            }
            close();
            pumpQueue.offer(WAKEUP_SENTINEL);
        }

        private void close() {
            final List<Runnable> drained = new ArrayList<>();
            synchronized (pumpLifecycleLock) {
                closed.set(true);
                pumping = false;
                pumpQueue.drainTo(drained);
            }
            for (Runnable pending : drained) {
                if (pending instanceof PumpedTask pumped) {
                    pumped.failClosed();
                } else if (pending instanceof InlineRpcTask inline) {
                    inline.onTurnClosed();
                }
            }
        }

        private static final class InlineRpcTask implements Runnable {
            private final Runnable rpcTask;
            private final Runnable onTurnClosed;
            private final Consumer<Runnable> isolatedRunner;

            private InlineRpcTask(
                    final Runnable rpcTask, final Runnable onTurnClosed, final Consumer<Runnable> isolatedRunner) {
                this.rpcTask = rpcTask;
                this.onTurnClosed = onTurnClosed;
                this.isolatedRunner = isolatedRunner;
            }

            @Override
            public void run() {
                isolatedRunner.accept(rpcTask);
            }

            private void onTurnClosed() {
                if (onTurnClosed != null) {
                    onTurnClosed.run();
                }
            }
        }

        private static final class PumpedTask implements Runnable {
            private final Callable<Object> task;
            private final CompletableFuture<Object> result = new CompletableFuture<>();

            private PumpedTask(final Callable<Object> task) {
                this.task = task;
            }

            @Override
            public void run() {
                try {
                    result.complete(task.call());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    result.completeExceptionally(failure);
                }
            }

            private void failClosed() {
                result.completeExceptionally(new IllegalStateException("Callback scope is already closed"));
            }

            private Object await(final long timeoutNanos) throws Exception {
                try {
                    return result.get(timeoutNanos, TimeUnit.NANOSECONDS);
                } catch (ExecutionException exec) {
                    final Throwable cause = exec.getCause();
                    if (cause instanceof Exception ex) {
                        throw ex;
                    }
                    throw FatalErrors.propagate(cause);
                }
            }
        }
    }

    private static List<Class<?>> collectPublicSdkTypes(final Class<?> concreteClass) {
        return GatewayPermissionPolicy.collectPublicSdkTypes(concreteClass);
    }

    private static String resolvePublicSdkTypeName(final Class<?> concreteClass) {
        return GatewayPermissionPolicy.primarySdkTypeName(concreteClass);
    }

    static boolean isUnavailableSentinel(final Object service) {
        if (!(service instanceof Enum<?> e)) {
            return false;
        }
        final Class<?> declaringClass = e.getDeclaringClass();
        final String simpleName = declaringClass.getSimpleName();
        if ("Unavailable".equals(simpleName)) {
            return true;
        }
        return simpleName.startsWith("Unavailable")
                && !collectPublicSdkTypes(declaringClass).isEmpty();
    }

    static boolean shouldSerializeEnumAsHandle(final Enum<?> e) {
        if (e == null) {
            return false;
        }
        return isUnavailableSentinel(e) || ENUM_SERIALIZE_AS_HANDLE.get(e.getDeclaringClass());
    }

    private static boolean computeSerializeEnumAsHandle(final Class<?> declaringClass) {
        final List<Class<?>> publicSdkTypes = collectPublicSdkTypes(declaringClass);
        if (publicSdkTypes.isEmpty()) {
            return false;
        }
        return !Modifier.isPublic(declaringClass.getModifiers())
                || !declaringClass.getName().startsWith("dev.turboism.sdk.");
    }

    private Map<String, Object> issueHostPathEnvelope(final Path path) {
        final String token;
        synchronized (pathTokensLock) {
            if (pathTokensClosed) {
                throw new IllegalStateException("Gateway session is closed for owner: " + ownerId);
            }
            String candidate;
            do {
                candidate = generatePathToken();
            } while (issuedHostPaths.containsKey(candidate));
            issuedHostPaths.put(candidate, new IssuedHostPath(ownerId, path));
            token = candidate;
        }
        return Map.of("$p", token, "v", path.toString());
    }

    private Path resolveHostPath(final Object wireValue) {
        final Path resolved = tryResolveHostPath(wireValue);
        if (resolved != null) {
            return resolved;
        }
        throw new SecurityException("Direct host filesystem Path construction from guest wire is forbidden");
    }

    private Path tryResolveHostPath(final Object wireValue) {
        if (wireValue instanceof Map<?, ?> map && map.get("$p") instanceof String token && !token.isEmpty()) {
            final IssuedHostPath issued;
            synchronized (pathTokensLock) {
                issued = pathTokensClosed ? null : issuedHostPaths.get(token);
            }
            if (issued != null && ownerId.equals(issued.ownerId())) {
                return issued.path();
            }
        }
        return null;
    }

    private static String generatePathToken() {
        final byte[] randomBytes = new byte[PATH_TOKEN_BYTES];
        PATH_TOKEN_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private record IssuedHostPath(String ownerId, Path path) {}
}
