package dev.turboism.script.gateway;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
 *       execute atomically inside a single bounded UI-thread {@link AuthoringTransactionService}
 *       callback rather than holding an open EDT lock across IPC round-trips.</li>
 * </ol>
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

    private static final String CLOSE_MEMBER_NAME = "close";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String UI_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.ui.";
    private static final String MENU_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.menu.";
    private static final Runnable WAKEUP_SENTINEL = () -> {};

    private final String ownerId;
    private final PluginContext effectiveContext;
    private final Set<String> grantedPermissionIds;
    private final boolean narrowed;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final SharedMemoryArena sharedMemory;
    private final CallbackSender callbackSender;
    private final Duration uiTimeout;
    private final Duration callbackTimeout;
    private final Duration edtCallbackTimeout;
    private final long rootContextHandleId;
    private final ThreadLocal<Boolean> activeUiTurn = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final AtomicInteger activeEdtCallbacks = new AtomicInteger(0);
    private final CopyOnWriteArrayList<SyncCallbackTurn> activeSyncTurns = new CopyOnWriteArrayList<>();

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
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(callerContext, "callerContext");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.sharedMemory = sharedMemory;
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
        this.uiTimeout = Objects.requireNonNull(uiTimeout, "uiTimeout");
        this.callbackTimeout = Objects.requireNonNull(callbackTimeout, "callbackTimeout");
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
            this.effectiveContext = GatewayPermissionPolicy.narrowContext(callerContext, this.grantedPermissionIds);
        }
        this.rootContextHandleId = handles.register(this.ownerId, this.effectiveContext, PluginContext.class.getName());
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
     * Handles a direct {@code methodId} invocation frame ({@code INV}).
     *
     * @param methodId build-time method identifier
     * @param handleId receiver handle ID, or {@code null} for static/constructor calls
     * @param wireArgs wire argument list
     * @return serialized wire return value
     * @throws Exception if permission checks, UI dispatch, or the target method fail
     */
    public Object handleInvoke(final int methodId, final Long handleId, final List<?> wireArgs) throws Exception {
        final Object receiver = handleId == null ? null : handles.resolve(ownerId, handleId);
        final Object[] args = wireArgs == null ? new Object[0] : wireArgs.toArray();
        final String member = dispatcher.memberName(methodId);
        checkReceiverPermissions(receiver, member, args.length);
        final Callable<Object> call = () -> dispatcher.invoke(methodId, receiver, args, this);
        final Object raw;
        final SyncCallbackTurn scopedTurn = findScopedEventTurn(receiver);
        if (scopedTurn != null) {
            raw = scopedTurn.executeOnOwnerThread(call, callbackTimeout);
        } else if (dispatcher.requiresUiThread(methodId) && !Boolean.TRUE.equals(activeUiTurn.get())) {
            rejectIfEdtCallbackActive(member);
            raw = runOnUiThread(receiver, call);
        } else {
            raw = call.call();
        }
        return toWire(unwrapAsyncIfNeeded(raw));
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
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Object handleOverload(
            final String ownerBinaryName, final String memberName, final Long handleId, final List<?> wireArgs)
            throws Exception {
        Objects.requireNonNull(ownerBinaryName, "ownerBinaryName");
        Objects.requireNonNull(memberName, "memberName");
        final Object receiver = handleId == null ? null : handles.resolve(ownerId, handleId);
        final Object[] args = wireArgs == null ? new Object[0] : wireArgs.toArray();
        checkReceiverPermissions(receiver, memberName, args.length);
        if (receiver instanceof EventBus bus && "subscribe".equals(memberName) && args.length == 3) {
            final Class<?> rawEventType = fromWire(args[0], Class.class);
            if (!EventBus.TurboismEvent.class.isAssignableFrom(rawEventType)) {
                throw new IllegalArgumentException(
                        "Event type must implement TurboismEvent: " + rawEventType.getName());
            }
            final EventPriority priority = fromWire(args[1], EventPriority.class);
            final Consumer listener = fromWire(args[2], Consumer.class);
            final Registration reg = bus instanceof PluginEventBus pluginBus
                    ? pluginBus.subscribe((Class) rawEventType, priority, listener)
                    : bus.subscribe((Class) rawEventType, listener);
            return toWire(reg);
        }
        final int methodId = resolveTargetMethodId(ownerBinaryName, memberName, receiver, args);
        if (methodId >= 0) {
            return handleInvoke(methodId, handleId, wireArgs);
        }
        if (CLOSE_MEMBER_NAME.equals(memberName) && args.length == 0 && receiver instanceof AutoCloseable closeable) {
            final Callable<Object> closeCall = () -> {
                closeable.close();
                return null;
            };
            if (requiresUiThreadForClose(receiver) && !Boolean.TRUE.equals(activeUiTurn.get())) {
                rejectIfEdtCallbackActive(memberName);
                return runOnUiThread(receiver, closeCall);
            }
            return closeCall.call();
        }
        throw new IllegalArgumentException(
                "No matching SDK overload for " + ownerBinaryName + "#" + memberName + "/" + args.length);
    }

    private static boolean requiresUiThreadForClose(final Object receiver) {
        if (receiver == null) {
            return false;
        }
        if (receiver instanceof dev.turboism.sdk.cubism.CubismFacade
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
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(operations, "operations");
        if (operations.size() > MAX_TRANSACTION_BATCH_OPS) {
            throw new IllegalArgumentException(
                    "Transaction batch exceeds " + MAX_TRANSACTION_BATCH_OPS + " operations");
        }
        requirePermission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        rejectIfEdtCallbackActive("authoringTransaction");
        return runOnUiThread(null, () -> {
            final AuthoringTransactionService txService = resolveAuthoringTransactionService();
            final AuthoringTransactionResult<List<Object>> txResult =
                    txService.execute(AuthoringTransactionOptions.of(label), () -> executeRecordedBatch(operations));
            return toWire(txResult);
        });
    }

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

    private List<Object> executeRecordedBatch(final List<?> operations) throws Exception {
        final List<Object> results = new ArrayList<>(operations.size());
        for (Object rawOp : operations) {
            if (!(rawOp instanceof Map<?, ?> op)) {
                throw new IllegalArgumentException("Malformed transaction batch operation");
            }
            final String kind = String.valueOf(op.get("kind"));
            final Object rawHandle = op.get("h");
            final Long handleId = rawHandle instanceof Number n ? n.longValue() : null;
            final List<?> args = op.get("a") instanceof List<?> l ? l : List.of();
            if ("id".equals(kind)) {
                final int methodId = ((Number) Objects.requireNonNull(op.get("m"), "methodId")).intValue();
                final Object receiver = handleId == null ? null : handles.resolve(ownerId, handleId);
                final Object[] arr = args.toArray();
                checkReceiverPermissions(receiver, dispatcher.memberName(methodId), arr.length);
                results.add(dispatcher.invoke(methodId, receiver, arr, this));
            } else if ("ov".equals(kind)) {
                final String owner = String.valueOf(op.get("o"));
                final String member = String.valueOf(op.get("n"));
                final Object receiver = handleId == null ? null : handles.resolve(ownerId, handleId);
                final Object[] arr = args.toArray();
                checkReceiverPermissions(receiver, member, arr.length);
                final int methodId = resolveTargetMethodId(owner, member, receiver, arr);
                if (methodId < 0) {
                    throw new IllegalArgumentException("Unknown batch overload: " + owner + "#" + member);
                }
                results.add(dispatcher.invoke(methodId, receiver, arr, this));
            } else {
                throw new IllegalArgumentException("Unknown transaction batch kind: " + kind);
            }
        }
        return results;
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

    private void checkReceiverPermissions(final Object receiver, final String memberName, final int argCount) {
        GatewayPermissionPolicy.checkReceiverPermissions(
                receiver, memberName, argCount, grantedPermissionIds, narrowed);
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

    private Object unwrapAsyncIfNeeded(final Object raw) throws Exception {
        if (raw instanceof CompletionStage<?> stage) {
            try {
                return stage.toCompletableFuture().get(uiTimeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            } catch (ExecutionException exec) {
                final Throwable cause = exec.getCause();
                if (cause instanceof Exception ex) {
                    throw ex;
                }
                throw FatalErrors.propagate(cause);
            }
        }
        return raw;
    }

    // -----------------------------------------------------------------------
    // SdkValueBridge Implementation (Three-Tier Payload Marshaling)
    // -----------------------------------------------------------------------

    @Override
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
            throw new SecurityException("Direct host filesystem Path construction from guest wire is forbidden");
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
        if (targetType == Class.class) {
            if (wireValue instanceof Map<?, ?> map && map.get("$cls") instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
            }
            if (wireValue instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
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
        if (targetType.isArray()) {
            return (T) decodeArray(wireValue, targetType.getComponentType());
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
            if (map.get("$cbm") instanceof Map<?, ?> rawMethodMap && targetType.isInterface()) {
                final Map<String, Integer> methodMap = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : rawMethodMap.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() instanceof Number cid) {
                        methodMap.put(String.valueOf(entry.getKey()), cid.intValue());
                    }
                }
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return (T) createMultiMethodCallbackProxy(targetType, Map.copyOf(methodMap), syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId && targetType.isInterface()) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return (T) createCallbackProxy(targetType, cbId.intValue(), syncMarked);
            }
            if (targetType.isRecord()) {
                return targetType.cast(dispatcher.decodeValueType(targetType.getName(), map, this));
            }
            if (Map.class.isAssignableFrom(targetType)) {
                final Map<Object, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put(decodeDynamicWire(e.getKey()), decodeDynamicWire(e.getValue()));
                }
                return (T) Map.copyOf(out);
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
            if (map.get("$h") instanceof Number hid) {
                return handles.resolve(ownerId, hid.longValue());
            }
            if (map.get("$e") instanceof String etype && map.get("v") instanceof String ename) {
                return dispatcher.decodeValueType(etype, ename, this);
            }
            if (map.get("$r") instanceof String rtype) {
                return dispatcher.decodeValueType(rtype, map.get("f"), this);
            }
            if (map.get("$cls") instanceof String cname) {
                return dispatcher.resolveSdkClass(cname);
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                out.put(String.valueOf(e.getKey()), decodeDynamicWire(e.getValue()));
            }
            return Map.copyOf(out);
        }
        return wireValue;
    }

    private Object decodeArray(final Object wireValue, final Class<?> componentType) throws Exception {
        if (componentType == byte.class) {
            if (wireValue instanceof byte[] b) {
                return b;
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$shm") != null && sharedMemory != null) {
                return sharedMemory.readBytes(((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$arr") instanceof byte[] b) {
                return b;
            }
        }
        if (componentType == double.class) {
            if (wireValue instanceof Map<?, ?> m && m.get("$shm") != null && sharedMemory != null) {
                return sharedMemory.readDoubles(((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$arr") instanceof byte[] raw) {
                final ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                final double[] out = new double[raw.length / Double.BYTES];
                buf.asDoubleBuffer().get(out);
                return out;
            }
            if (wireValue instanceof List<?> list) {
                final double[] out = new double[list.size()];
                for (int i = 0; i < list.size(); i++) {
                    out[i] = ((Number) list.get(i)).doubleValue();
                }
                return out;
            }
        }
        if (componentType == float.class) {
            if (wireValue instanceof Map<?, ?> m && m.get("$shm") != null && sharedMemory != null) {
                return sharedMemory.readFloats(((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$arr") instanceof byte[] raw) {
                final ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                final float[] out = new float[raw.length / Float.BYTES];
                buf.asFloatBuffer().get(out);
                return out;
            }
            if (wireValue instanceof List<?> list) {
                final float[] out = new float[list.size()];
                for (int i = 0; i < list.size(); i++) {
                    out[i] = ((Number) list.get(i)).floatValue();
                }
                return out;
            }
        }
        if (componentType == int.class) {
            if (wireValue instanceof Map<?, ?> m && m.get("$shm") != null && sharedMemory != null) {
                return sharedMemory.readInts(((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$arr") instanceof byte[] raw) {
                final ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                final int[] out = new int[raw.length / Integer.BYTES];
                buf.asIntBuffer().get(out);
                return out;
            }
            if (wireValue instanceof List<?> list) {
                final int[] out = new int[list.size()];
                for (int i = 0; i < list.size(); i++) {
                    out[i] = ((Number) list.get(i)).intValue();
                }
                return out;
            }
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
            return path.toString();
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
        if (javaValue instanceof Enum<?> e) {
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
        if (javaValue instanceof Record) {
            final Object encodedRecord = dispatcher.tryEncodeRecord(javaValue, this);
            if (encodedRecord != null) {
                return encodedRecord;
            }
        }
        if (javaValue instanceof Map<?, ?> map) {
            final Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                out.put(String.valueOf(e.getKey()), toWire(e.getValue()));
            }
            return out;
        }
        if (javaValue instanceof Iterable<?> iter) {
            final List<Object> out = new ArrayList<>();
            for (Object item : iter) {
                out.add(toWire(item));
            }
            return out;
        }
        final String sdkType = resolvePublicSdkTypeName(javaValue.getClass());
        final long handleId = handles.register(ownerId, javaValue, sdkType);
        return Map.of("$h", handleId, "$t", sdkType);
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
            return targetType.isPrimitive() ? -1 : 1;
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
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                try {
                    final Object obj = handles.resolve(ownerId, hid.longValue());
                    return targetType.isInstance(obj) ? 10 : -1;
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
            if (map.get("$e") instanceof String etype && targetType.getName().equals(etype)) {
                return 10;
            }
            if (map.get("$r") instanceof String rtype && targetType.getName().equals(rtype)) {
                return 10;
            }
        }
        if (wireValue instanceof List<?> && (Collection.class.isAssignableFrom(targetType) || targetType.isArray())) {
            return 7;
        }
        if (targetType == Object.class) {
            return 1;
        }
        return -1;
    }

    /**
     * Dispatches a declared {@link dev.turboism.sdk.cubism.CubismPlugin} hook method to Python
     * using this session's wire codecs and bounded EDT-safe callback dispatch.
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
        final Class<?> returnType = method.getReturnType();
        final boolean isVoid = returnType == void.class || returnType == Void.class;
        final boolean sync = !isVoid || method.getName().startsWith("before");
        if (!sync) {
            callbackSender.sendAsyncCallback(callbackId, method.getName(), rootContextHandleId, encodedArgs);
            return null;
        }
        final Object wireResult = dispatchSyncCallback(
                method.getDeclaringClass(), method, callbackId, method.getName(), methodArgs, encodedArgs);
        return isVoid ? null : fromWire(wireResult, returnType);
    }

    private Object createCallbackProxy(final Class<?> interfaceType, final int callbackId, final boolean syncMarked) {
        return Proxy.newProxyInstance(
                interfaceType.getClassLoader(), new Class<?>[] {interfaceType}, (proxy, method, methodArgs) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(
                                proxy,
                                method,
                                methodArgs,
                                "PythonCallbackProxy[" + interfaceType.getSimpleName() + "#" + callbackId + "]");
                    }
                    return invokeProxyMethod(
                            interfaceType, method, callbackId, method.getName(), methodArgs, syncMarked);
                });
    }

    private Object createMultiMethodCallbackProxy(
            final Class<?> interfaceType, final Map<String, Integer> methodMap, final boolean syncMarked) {
        return Proxy.newProxyInstance(
                interfaceType.getClassLoader(), new Class<?>[] {interfaceType}, (proxy, method, methodArgs) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(
                                proxy,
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
                            return InvocationHandler.invokeDefault(proxy, method, methodArgs);
                        }
                        throw new UnsupportedOperationException("Python callback object for "
                                + interfaceType.getSimpleName()
                                + " does not implement method "
                                + method.getName());
                    }
                    return invokeProxyMethod(interfaceType, method, cbId, method.getName(), methodArgs, syncMarked);
                });
    }

    private Object invokeProxyMethod(
            final Class<?> interfaceType,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] methodArgs,
            final boolean syncMarked)
            throws Exception {
        final List<Object> encodedArgs = encodeArgs(methodArgs);
        final Class<?> returnType = method.getReturnType();
        final boolean isVoid = returnType == void.class || returnType == Void.class;
        if (isVoid && !syncMarked && !isSynchronousVoidInvocation(method, methodArgs)) {
            callbackSender.sendAsyncCallback(callbackId, methodName, rootContextHandleId, encodedArgs);
            return null;
        }
        final Object wireResult =
                dispatchSyncCallback(interfaceType, method, callbackId, methodName, methodArgs, encodedArgs);
        return isVoid ? null : fromWire(wireResult, returnType);
    }

    private Object dispatchSyncCallback(
            final Class<?> interfaceType,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs) {
        final boolean onEdt = SwingUtilities.isEventDispatchThread();
        if (onEdt && activeEdtCallbacks.get() > 0) {
            throw new IllegalStateException("Reentrant synchronous Python callback on Swing EDT is not permitted: "
                    + interfaceType.getSimpleName()
                    + "#"
                    + method.getName());
        }
        final Duration effectiveTimeout = onEdt ? edtCallbackTimeout : callbackTimeout;
        final Set<Object> scopedEvents = collectEventArguments(rawArgs);
        final SyncCallbackTurn turn = new SyncCallbackTurn(Thread.currentThread(), scopedEvents);
        if (onEdt) {
            activeEdtCallbacks.incrementAndGet();
        }
        activeSyncTurns.add(turn);
        try {
            final CompletableFuture<Object> asyncFuture = callbackSender.startSyncCallback(
                    callbackId, methodName, rootContextHandleId, encodedArgs, effectiveTimeout);
            if (asyncFuture != null) {
                return turn.awaitWithPump(asyncFuture, effectiveTimeout, callbackId);
            }
            return callbackSender.sendSyncCallback(
                    callbackId, methodName, rootContextHandleId, encodedArgs, effectiveTimeout);
        } catch (RuntimeException runtime) {
            throw runtime;
        } catch (Exception failure) {
            throw new IllegalStateException("Synchronous Python callback failed: " + failure.getMessage(), failure);
        } finally {
            activeSyncTurns.remove(turn);
            turn.close();
            if (onEdt) {
                activeEdtCallbacks.decrementAndGet();
            }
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
        for (Class<?> paramType : method.getParameterTypes()) {
            if (isSynchronousEventType(paramType)) {
                return true;
            }
        }
        if (methodArgs != null) {
            for (Object arg : methodArgs) {
                if (arg instanceof CancellableEvent) {
                    return true;
                }
                if (arg instanceof EventBus.TurboismEvent && isBeforeEventType(arg.getClass())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isSynchronousEventType(final Class<?> type) {
        if (CancellableEvent.class.isAssignableFrom(type)) {
            return true;
        }
        return EventBus.TurboismEvent.class.isAssignableFrom(type) && isBeforeEventType(type);
    }

    private static boolean isBeforeEventType(final Class<?> type) {
        final String simple = type.getSimpleName();
        if ("Before".equals(simple) || simple.endsWith("Before")) {
            return true;
        }
        for (Class<?> iface : type.getInterfaces()) {
            final String ifaceSimple = iface.getSimpleName();
            if ("Before".equals(ifaceSimple) || ifaceSimple.endsWith("Before")) {
                return true;
            }
        }
        return false;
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

    private void rejectIfEdtCallbackActive(final String memberName) {
        if (activeEdtCallbacks.get() > 0) {
            throw new IllegalStateException(
                    "Nested EDT-bound host RPC is not permitted during an active Swing EDT Python callback: "
                            + memberName);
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
        private final Set<Object> scopedEvents;
        private final BlockingQueue<Runnable> pumpQueue = new LinkedBlockingQueue<>();
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private SyncCallbackTurn(final Thread ownerThread, final Set<Object> scopedEvents) {
            this.ownerThread = ownerThread;
            this.scopedEvents = scopedEvents;
        }

        private boolean ownsEvent(final Object receiver) {
            return !closed.get() && scopedEvents.contains(receiver);
        }

        private Object executeOnOwnerThread(final Callable<Object> task, final Duration timeout) throws Exception {
            if (Thread.currentThread() == ownerThread) {
                return task.call();
            }
            final CompletableFuture<Object> result = new CompletableFuture<>();
            if (closed.get()) {
                throw new IllegalStateException("Callback scope is already closed");
            }
            pumpQueue.offer(() -> {
                try {
                    result.complete(task.call());
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    result.completeExceptionally(failure);
                }
            });
            try {
                return result.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (ExecutionException exec) {
                final Throwable cause = exec.getCause();
                if (cause instanceof Exception ex) {
                    throw ex;
                }
                throw FatalErrors.propagate(cause);
            }
        }

        private Object awaitWithPump(
                final CompletableFuture<Object> callbackFuture, final Duration timeout, final int callbackId)
                throws Exception {
            callbackFuture.whenComplete((ignoredVal, ignoredErr) -> pumpQueue.offer(WAKEUP_SENTINEL));
            final long deadlineNanos = System.nanoTime() + timeout.toNanos();
            while (!callbackFuture.isDone()) {
                final long remainingNanos = deadlineNanos - System.nanoTime();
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

        private void close() {
            closed.set(true);
            pumpQueue.clear();
        }
    }

    private static List<Class<?>> collectPublicSdkTypes(final Class<?> concreteClass) {
        return GatewayPermissionPolicy.collectPublicSdkTypes(concreteClass);
    }

    private static String resolvePublicSdkTypeName(final Class<?> concreteClass) {
        final List<Class<?>> matches = collectPublicSdkTypes(concreteClass);
        return matches.isEmpty() ? Object.class.getName() : matches.get(0).getName();
    }

    private static boolean isUnavailableSentinel(final Object service) {
        return service instanceof Enum<?> e
                && "Unavailable".equals(e.getDeclaringClass().getSimpleName());
    }
}
