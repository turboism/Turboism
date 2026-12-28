package dev.turboism.script.gateway;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Permission-scoped, EDT-safe gateway session bridging one out-of-process Python execution or
 * plugin to the generated {@link SdkDispatchTable}.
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

    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final Set<String> RESERVED_WIRE_TAGS = Set.of(
            "$h", "$t", "$e", "$r", "$cls", "$cb", "$cbm", "$shm", "$arr", "$err", "$map", "$tx_ref", "$fut", "$stream",
            "$p");

    private final String ownerId;
    private final PluginDescriptor pluginDescriptor;
    private final long rootContextHandleId;
    private final int[] methodIdRemap;
    private final String[] remappedMemberKeys;
    private final AtomicBoolean sessionClosed = new AtomicBoolean(false);
    private final GatewayInvocationPermissions invocationPermissions;
    private final GatewaySessionRegistrations sessionRegistrations;
    private final GatewayCallbackLifecycle callbackLifecycle;
    private final GatewaySyncCallbackCoordinator syncCoordinator;
    private final GatewayStreamAndFutureManager streamAndFutureManager;
    private final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec;
    private final GatewayWireCodec wireCodec;
    private final GatewayEventBusBridge eventBusBridge;
    private final GatewayTransactionBatchExecutor transactionBatchExecutor;
    private final GatewayInvocationDispatcher invocationDispatcher;

    /**
     * Wire return value paired with any call-scoped Python callback identifiers eligible for
     * immediate inline release on the {@code RES} frame.
     *
     * @param wireValue serialized wire return value
     * @param releasedCallbackIds immutable list of Python callback IDs to release inline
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
         * @return {@code true} if accepted for inline pumping, {@code false} otherwise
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
         * Dispatches a reverse callback invocation asynchronously with an optional target method name.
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
         * Dispatches a reverse callback invocation asynchronously with optional event diagnostic metadata.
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
         * Dispatches a reverse callback invocation asynchronously with event diagnostic metadata and route ID.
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
         * Dispatches a reverse callback invocation synchronously and waits up to {@code timeout}.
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
         * Dispatches a reverse callback invocation synchronously with an optional method name.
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
         * Starts a synchronous callback round-trip without blocking the calling thread.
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
         * Starts a synchronous callback round-trip with an inline reentrant RPC acceptor.
         *
         * @param callbackId Python-registered callback identifier
         * @param methodName optional target method name for multi-method proxies, or {@code null}
         * @param rootContextHandleId root {@link PluginContext} handle ID for thread binding
         * @param wireArgs serialized wire arguments
         * @param timeout strict per-call wait timeout
         * @param inlineRpcAcceptor sink accepting correlated reentrant host RPC tasks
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
         * Pushes an asynchronous {@code FUT_DONE} completion frame for a handle-backed {@link CompletionStage}.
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
                final Map<String, Object> wireError) {}

        /**
         * Pushes a one-way {@code CB_RELEASE} notification instructing the Python worker to release callback IDs.
         *
         * @param callbackIds non-empty list of Python callback IDs to release
         */
        default void sendReleaseCallbacks(final List<Integer> callbackIds) {}

        /**
         * Enqueues a non-blocking one-way {@code CB_RELEASE} notification without blocking the caller thread.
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
     * @param handles shared handle registry
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena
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
        this(ownerId, callerContext, allowedPermissions, handles, dispatcher, sharedMemory, callbackSender, uiTimeout,
                DEFAULT_CALLBACK_TIMEOUT);
    }

    /**
     * Creates a gateway session with an explicit synchronous callback timeout.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena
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
        this(ownerId, callerContext, allowedPermissions, handles, dispatcher, sharedMemory, callbackSender, uiTimeout,
                callbackTimeout, null, null);
    }

    /**
     * Creates a gateway session with an explicit synchronous callback timeout and optional method-ID remap table.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     * @param callbackTimeout strict per-call timeout for synchronous non-void Python callbacks
     * @param methodIdRemap optional flat array mapping worker method IDs to host method IDs
     * @param remappedMemberKeys optional worker canonical member keys aligned with {@code methodIdRemap}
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
        this(ownerId, callerContext, allowedPermissions, handles, dispatcher, sharedMemory, callbackSender, uiTimeout,
                callbackTimeout, methodIdRemap, remappedMemberKeys, null);
    }

    /**
     * Creates a gateway session with explicit timeouts, optional method-ID remap table, and plugin descriptor.
     *
     * @param ownerId handle registry bucket owner identifier
     * @param callerContext calling plugin's context
     * @param allowedPermissions narrowed script permissions, or {@code null} to inherit full caller permissions
     * @param handles shared handle registry
     * @param dispatcher compile-time generated SDK dispatch table
     * @param sharedMemory optional session shared-memory arena
     * @param callbackSender sink for reverse callbacks
     * @param uiTimeout bounded UI-thread wait timeout
     * @param callbackTimeout strict per-call timeout for synchronous non-void Python callbacks
     * @param methodIdRemap optional flat array mapping worker method IDs to host method IDs
     * @param remappedMemberKeys optional worker canonical member keys aligned with {@code methodIdRemap}
     * @param pluginDescriptor optional approved plugin descriptor carrying event contracts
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
        Objects.requireNonNull(handles, "handles");
        Objects.requireNonNull(dispatcher, "dispatcher");
        Objects.requireNonNull(callbackSender, "callbackSender");
        Objects.requireNonNull(uiTimeout, "uiTimeout");
        Objects.requireNonNull(callbackTimeout, "callbackTimeout");
        final PluginEventBus pluginEventBus = unwrapPluginEventBus(callerContext.eventBus());
        this.pluginDescriptor = pluginDescriptor != null ? pluginDescriptor : callerContext.descriptor();
        final int owProjectSaveAsMethodId =
                dispatcher.resolveMethodId(OwProjectService.class.getName(), "saveProjectAs", UserFileHandle.class);
        this.methodIdRemap = methodIdRemap == null ? null : methodIdRemap.clone();
        this.remappedMemberKeys = remappedMemberKeys == null ? null : remappedMemberKeys.clone();
        if (uiTimeout.isZero() || uiTimeout.isNegative()) {
            throw new IllegalArgumentException("uiTimeout must be positive");
        }
        if (callbackTimeout.isZero() || callbackTimeout.isNegative()) {
            throw new IllegalArgumentException("callbackTimeout must be positive");
        }
        final Duration edtCallbackTimeout = callbackTimeout.compareTo(DEFAULT_EDT_CALLBACK_TIMEOUT) < 0
                ? callbackTimeout
                : DEFAULT_EDT_CALLBACK_TIMEOUT;
        final Set<String> callerGranted = new LinkedHashSet<>();
        for (PluginPermission p : callerContext.permissions()) {
            callerGranted.add(p.id());
        }
        final boolean narrowed;
        final Set<String> grantedPermissionIds;
        final PermissionChecker sessionPermissionChecker;
        final PluginContext effectiveContext;
        if (allowedPermissions == null) {
            narrowed = false;
            grantedPermissionIds = Set.copyOf(callerGranted);
            sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(grantedPermissionIds);
            effectiveContext = callerContext;
        } else {
            for (String requested : allowedPermissions) {
                if (!callerGranted.contains(requested)) {
                    throw new CubismPermissionException("Calling plugin '"
                            + callerContext.descriptor().id()
                            + "' is not granted script permission: "
                            + requested);
                }
            }
            narrowed = true;
            grantedPermissionIds = Set.copyOf(allowedPermissions);
            sessionPermissionChecker = GatewayPermissionPolicy.checkerForPermissionIds(grantedPermissionIds);
            effectiveContext = GatewayPermissionPolicy.narrowContext(callerContext, grantedPermissionIds);
        }
        this.rootContextHandleId = handles.register(this.ownerId, effectiveContext, PluginContext.class.getName());
        this.invocationPermissions = new GatewayInvocationPermissions(
                this.ownerId, handles, grantedPermissionIds, narrowed, owProjectSaveAsMethodId);
        this.sessionRegistrations = new GatewaySessionRegistrations(callbackSender, uiTimeout);
        this.callbackLifecycle = new GatewayCallbackLifecycle(this, sessionClosed, callbackSender);
        this.syncCoordinator = new GatewaySyncCallbackCoordinator(
                this,
                this.ownerId,
                effectiveContext,
                pluginEventBus,
                callbackSender,
                uiTimeout,
                callbackTimeout,
                edtCallbackTimeout,
                this.rootContextHandleId,
                sessionClosed);
        this.streamAndFutureManager =
                new GatewayStreamAndFutureManager(this, this.ownerId, handles, sharedMemory, callbackSender);
        this.pathAndCustomEventCodec = new GatewayHostPathAndCustomEventCodec(this.ownerId);
        this.wireCodec = new GatewayWireCodec(
                this,
                this.ownerId,
                handles,
                dispatcher,
                sharedMemory,
                pathAndCustomEventCodec,
                streamAndFutureManager,
                callbackLifecycle,
                sessionRegistrations.tracker(),
                RESERVED_WIRE_TAGS);
        this.eventBusBridge = new GatewayEventBusBridge(this, sessionPermissionChecker, narrowed);
        this.transactionBatchExecutor =
                new GatewayTransactionBatchExecutor(this, this.ownerId, effectiveContext, handles, dispatcher);
        this.invocationDispatcher = new GatewayInvocationDispatcher(
                this,
                this.ownerId,
                handles,
                dispatcher,
                callbackSender,
                callbackTimeout,
                sessionClosed,
                invocationPermissions,
                sessionRegistrations,
                callbackLifecycle,
                syncCoordinator,
                wireCodec,
                eventBusBridge,
                RESERVED_WIRE_TAGS);
        handles.registerReleaseHook(this.ownerId, this::close);
    }

    /**
     * Closes session-local state such as issued host {@link Path} tokens and every {@link
     * Registration} handle this session exported to the Python worker.
     */
    public void close() {
        sessionClosed.set(true);
        final IllegalStateException closeAbort =
                new IllegalStateException("Gateway session closed during synchronous callback for owner: " + ownerId);
        syncCoordinator.abortAllActiveTurns(closeAbort);
        sessionRegistrations.closeAllRegistrations();
        pathAndCustomEventCodec.closePathTokens();
    }

    /** Marks the start of a Python plugin's {@code enable()} phase. */
    public void beginEnablePhase() {
        sessionRegistrations.beginEnablePhase();
    }

    /** Closes every {@link Registration} handle created since the last {@link #beginEnablePhase()}. */
    public void closeEnablePhaseRegistrations() {
        sessionRegistrations.closeEnablePhaseRegistrations();
    }

    /**
     * Returns the number of exported {@link Registration} handles still owned by this session.
     *
     * @return live tracked registration count
     */
    public int liveRegistrationCount() {
        return sessionRegistrations.liveRegistrationCount();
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
     * Returns the handle ID registered for this session's root {@link PluginContext}.
     *
     * @return root context handle ID
     */
    public long rootContextHandleId() {
        return rootContextHandleId;
    }

    /**
     * Returns the approved {@link PluginDescriptor} associated with this gateway session.
     *
     * @return plugin descriptor carrying declared permissions and event contracts
     */
    public PluginDescriptor pluginDescriptor() {
        return pluginDescriptor;
    }

    /**
     * Returns {@code true} when method-ID remapping is active for a version-skewed Python SDK wheel.
     *
     * @return {@code true} if method-ID remapping is active
     */
    public boolean hasMethodIdRemap() {
        return methodIdRemap != null;
    }

    int translateMethodId(final int incomingMethodId) {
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
     * Handles a direct {@code methodId} invocation frame ({@code INV}) with a handle or value receiver.
     *
     * @param methodId build-time method identifier
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null}
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if receiver decoding, permission checks, UI dispatch, or the target method fail
     */
    public Object handleInvoke(final int methodId, final Object wireReceiver, final List<?> wireArgs) throws Exception {
        return handleInvokeWithMetadata(methodId, wireReceiver, wireArgs).wireValue();
    }

    /**
     * Handles a direct {@code methodId} invocation frame ({@code INV}) with inline callback release metadata.
     *
     * @param methodId build-time method identifier
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null}
     * @param wireArgs wire argument list
     * @return wire return value and inline callback release metadata
     * @throws Exception if receiver decoding, permission checks, UI dispatch, or the target method fail
     */
    public InvokeResponse handleInvokeWithMetadata(
            final int methodId, final Object wireReceiver, final List<?> wireArgs) throws Exception {
        final int hostMethodId = translateMethodId(methodId);
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                invocationDispatcher.resolveWireReceiverWithScope(wireReceiver);
        return invocationDispatcher.invokeWithResolvedReceiver(
                hostMethodId,
                resolvedReceiver.target(),
                resolvedReceiver.capabilityScope(),
                toArgArray(wireArgs),
                null);
    }

    /**
     * Cancels a handle-backed {@link CompletionStage} future registered in this session.
     *
     * @param futureHandleId registered future handle ID
     * @return {@code true} if the underlying future transitioned to cancelled
     */
    public boolean handleFutureCancel(final long futureHandleId) {
        return streamAndFutureManager.handleFutureCancel(futureHandleId);
    }

    /**
     * Reads up to {@code maxBytes} from a managed {@link InputStream} handle owned by this session.
     *
     * @param streamHandleId registered stream handle ID
     * @param maxBytes maximum bytes to read
     * @return inline {@code byte[]} or {@code $shm} slice descriptor, or empty {@code byte[]} at EOF
     * @throws Exception if handle validation, size bounds, or stream I/O fail
     */
    public Object handleStreamRead(final long streamHandleId, final int maxBytes) throws Exception {
        return streamAndFutureManager.handleStreamRead(streamHandleId, maxBytes);
    }

    /**
     * Idempotently closes and releases a managed {@link InputStream} handle owned by this session.
     *
     * @param streamHandleId registered stream handle ID
     * @return {@code true} if closed by this call, {@code false} if already closed
     */
    public boolean handleStreamClose(final long streamHandleId) {
        return streamAndFutureManager.handleStreamClose(streamHandleId);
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
     * Handles a dynamic overload invocation frame ({@code OVL}) with a handle or value receiver.
     *
     * @param ownerBinaryName public SDK class binary name
     * @param memberName Java method name or {@code "<init>"}
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null}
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
     * Handles a dynamic overload invocation frame ({@code OVL}) with inline callback release metadata.
     *
     * @param ownerBinaryName public SDK class binary name
     * @param memberName Java method name or {@code "<init>"}
     * @param wireReceiver receiver handle ID, value-marshaled receiver map, or {@code null}
     * @param wireArgs wire argument list
     * @return wire return value and inline callback release metadata
     * @throws Exception if receiver decoding, overload resolution, permission checks, or invocation fail
     */
    public InvokeResponse handleOverloadWithMetadata(
            final String ownerBinaryName, final String memberName, final Object wireReceiver, final List<?> wireArgs)
            throws Exception {
        final ObjectHandleRegistry.ResolvedHandle resolvedReceiver =
                invocationDispatcher.resolveWireReceiverWithScope(wireReceiver);
        final Object[] args = toArgArray(wireArgs);
        final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds =
                args.length == 0 ? null : new GatewayCallbackLifecycle.LazyCallbackIds(args);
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
                sessionRegistrations.notifyReleaseCallbacks(overloadCallbackIds.resolve());
            }
            throw failure;
        }
    }

    private InvokeResponse handleOverloadInternal(
            final String ownerBinaryName,
            final String memberName,
            final Object receiver,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds)
            throws Exception {
        if (receiver instanceof EventBus bus
                && "subscribe".equals(memberName)
                && (args.length == 2 || args.length == 3 || args.length == 4)) {
            return eventBusBridge.handleSubscribe(bus, receiverScope, args, overloadCallbackIds);
        }
        if (receiver instanceof EventBus bus
                && "subscribeDescriptor".equals(memberName)
                && args.length == 1
                && args[0] instanceof Map<?, ?> descMap) {
            final boolean isCustom = descMap.get("providerId") != null || descMap.get("eventId") != null;
            return eventBusBridge.handleSubscribeDescriptor(
                    bus,
                    receiverScope,
                    isCustom,
                    descMap.get("providerId"),
                    descMap.get("eventId"),
                    isCustom ? null : Objects.requireNonNull(descMap.get("eventType"), "eventType"),
                    Objects.requireNonNull(descMap.get("listener"), "listener"),
                    descMap.get("priority"),
                    descMap.get("threadAffinity"),
                    descMap.get("signature"),
                    descMap.get("failureBoundary"),
                    Boolean.TRUE.equals(descMap.get("noFailureInterception")),
                    overloadCallbackIds);
        }
        if (receiver instanceof EventBus bus && "publishCustom".equals(memberName) && args.length == 2) {
            final HandleCapabilityScope callScope = invocationPermissions.checkReceiverPermissions(
                    receiver, receiverScope, memberName, args.length, false);
            final EventBus effectiveBus = eventBusBridge.effectiveEventBus(bus);
            return withCapabilityScope(callScope, () -> {
                final String eventId = fromWire(args[0], String.class);
                final Map<String, ?> payload =
                        GatewayHostPathAndCustomEventCodec.decodeCustomEventPayload(args[1], RESERVED_WIRE_TAGS);
                effectiveBus.publishCustom(eventId, payload);
                return new InvokeResponse(null, List.of());
            });
        }
        if (receiver instanceof EventBus bus
                && "subscribeCustom".equals(memberName)
                && (args.length == 3 || args.length == 4 || args.length == 5)) {
            return eventBusBridge.handleSubscribeCustom(bus, receiverScope, args, overloadCallbackIds);
        }
        final int methodId = resolveTargetMethodId(ownerBinaryName, memberName, receiver, args);
        if (methodId >= 0) {
            return invocationDispatcher.invokeWithResolvedReceiver(
                    methodId, receiver, receiverScope, args, overloadCallbackIds);
        }
        return invocationDispatcher.handleFallbackCloseOrUnregister(
                ownerBinaryName, memberName, receiver, receiverScope, args);
    }

    /**
     * Executes a deferred-commit transaction batch atomically in a single bounded UI-thread turn.
     *
     * @param label undo/transaction label
     * @param operations ordered list of recorded operation maps
     * @return serialized wire {@link AuthoringTransactionResult}
     * @throws Exception if validation, permission enforcement, availability, or execution fails
     */
    public Object handleTransactionBatch(final String label, final List<?> operations) throws Exception {
        return transactionBatchExecutor.handleTransactionBatch(label, operations);
    }

    int resolveTargetMethodId(
            final String declaredOwner, final String memberName, final Object receiver, final Object[] args) {
        return invocationDispatcher.resolveTargetMethodId(declaredOwner, memberName, receiver, args);
    }

    /**
     * Validates that an out-of-process Python event subscription does not request {@link EventThreadAffinity#UI}.
     *
     * @param threadAffinity requested thread affinity
     * @return the validated affinity ({@link EventThreadAffinity#ASYNC})
     */
    public static EventThreadAffinity requirePythonThreadAffinity(final EventThreadAffinity threadAffinity) {
        return GatewayEventBusBridge.requirePythonThreadAffinity(threadAffinity);
    }

    /**
     * Resolves the backing {@link PluginEventBus} through gateway and permission wrappers.
     *
     * @param bus candidate event bus facade (may be {@code null} or wrapped)
     * @return the underlying {@link PluginEventBus}, or {@code null} when not backed by one
     */
    public static PluginEventBus unwrapPluginEventBus(final EventBus bus) {
        return GatewayEventBusBridge.unwrapPluginEventBus(bus);
    }

    /**
     * Returns an {@link EventBus} view whose underlying {@link PluginEventBus} is marked for remote async delivery.
     *
     * @param bus candidate event bus facade, may be {@code null}
     * @return remote-async-aware event bus preserving all outer guards, or {@code null}
     */
    public static EventBus asRemoteAsyncEventBus(final EventBus bus) {
        return GatewayEventBusBridge.asRemoteAsyncEventBus(bus);
    }

    /**
     * Serializes structured domain fields for admitted public SDK exception subclasses into a wire-ready map.
     *
     * @param failure thrown or marshaled exception instance
     * @return map of snake_case accessor names to wire-encoded values, or an empty map
     */
    public Map<String, Object> encodeExceptionFields(final Throwable failure) {
        return streamAndFutureManager.encodeExceptionFields(failure);
    }

    @Override
    public Object fromWire(final Object wireValue, final SdkTypeDescriptor targetType) throws Exception {
        return wireCodec.fromWire(wireValue, targetType);
    }

    @Override
    public <T> T fromWire(final Object wireValue, final Class<T> targetType) throws Exception {
        return wireCodec.fromWire(wireValue, targetType);
    }

    @Override
    public Object toWire(final Object javaValue) throws Exception {
        return wireCodec.toWire(javaValue);
    }

    @Override
    public int compatibilityScore(final Object wireValue, final Class<?> targetType) {
        return wireCodec.compatibilityScore(wireValue, targetType);
    }

    /**
     * Dispatches a declared {@link dev.turboism.sdk.cubism.CubismPlugin} hook method to Python.
     *
     * @param method Java hook interface method being invoked
     * @param callbackId Python-registered callback identifier
     * @param methodArgs Java hook invocation arguments
     * @return decoded hook return value, or {@code null} for {@code void} hooks
     * @throws Exception if synchronous dispatch fails, times out, or the worker disconnects
     */
    public Object invokeHookCallback(final Method method, final int callbackId, final Object[] methodArgs)
            throws Exception {
        return syncCoordinator.invokeHookCallback(method, callbackId, methodArgs);
    }

    /**
     * Forwards validated asynchronous callback telemetry into this session's {@link PluginEventBus} diagnostics.
     *
     * @param status diagnostic status ({@code "failed"} or {@code "slow"})
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds, or {@code <= 0}
     */
    public void reportAsyncCallbackDiagnostic(
            final String status, final String eventTypeName, final long elapsedNanos) {
        reportAsyncCallbackDiagnostic(status, eventTypeName, elapsedNanos, 0L, -1, null, null);
    }

    /**
     * Forwards validated asynchronous callback telemetry with route and error metadata into {@link PluginEventBus}.
     *
     * @param status diagnostic status ({@code "failed"}, {@code "slow"}, or {@code "ok"})
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds, or {@code <= 0}
     * @param routeId broker subscription sequence ID, or {@code <= 0}
     * @param callbackId Python callback identifier, or {@code < 0}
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
        syncCoordinator.reportAsyncCallbackDiagnostic(
                status, eventTypeName, elapsedNanos, routeId, callbackId, errType, msg);
    }

    /**
     * Dispatches a kernel-registered {@code @subscribe_event} callback to Python.
     *
     * @param callbackId Python-registered callback identifier for the subscriber
     * @param canonicalSignature canonical diagnostic signature of the subscriber
     * @param event delivered {@link EventBus.TurboismEvent} instance
     * @throws Exception if encoding, synchronous dispatch, or a synchronous Python subscriber fails
     */
    public void invokeEventSubscriberCallback(
            final int callbackId, final String canonicalSignature, final EventBus.TurboismEvent event)
            throws Exception {
        syncCoordinator.invokeEventSubscriberCallback(callbackId, canonicalSignature, event);
    }

    // Package-private hooks for gateway collaborators and unit tests

    void setPermissionCheckObserverForTest(final Runnable observer) {
        invocationPermissions.setPermissionCheckObserverForTest(observer);
    }

    void setCapabilityScopeMutationObserverForTest(final Runnable observer) {
        invocationPermissions.setCapabilityScopeMutationObserverForTest(observer);
    }

    HandleCapabilityScope currentCapabilityScopeForTest() {
        return invocationPermissions.currentCapabilityScope();
    }

    <T> T withCapabilityScope(final HandleCapabilityScope scope, final Callable<T> action) throws Exception {
        return invocationPermissions.withCapabilityScope(scope, action);
    }

    GatewayInvocationPermissions invocationPermissions() {
        return invocationPermissions;
    }

    GatewaySessionRegistrations sessionRegistrations() {
        return sessionRegistrations;
    }

    GatewayCallbackLifecycle callbackLifecycle() {
        return callbackLifecycle;
    }

    GatewaySyncCallbackCoordinator syncCoordinator() {
        return syncCoordinator;
    }

    GatewayWireCodec wireCodec() {
        return wireCodec;
    }

    GatewayEventBusBridge eventBusBridge() {
        return eventBusBridge;
    }

    static boolean isSessionOwnedCloseable(final Object value) {
        return GatewaySessionRegistrations.isSessionOwnedCloseable(value);
    }

    static boolean isUnavailableSentinel(final Object service) {
        return service instanceof Enum<?> e
                && "Unavailable".equals(e.getDeclaringClass().getSimpleName());
    }

    private static Object[] toArgArray(final List<?> wireArgs) {
        return (wireArgs == null || wireArgs.isEmpty()) ? EMPTY_ARGS : wireArgs.toArray();
    }
}
