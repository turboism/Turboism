package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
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
 * </ul>
 */
public final class PythonSdkGatewaySession implements SdkValueBridge {

    /** Default bounded timeout for a single UI-thread marshaled SDK operation. */
    public static final Duration DEFAULT_UI_TIMEOUT = Duration.ofSeconds(15);

    /** Default bounded timeout for a synchronous Java-to-Python callback round-trip. */
    public static final Duration DEFAULT_CALLBACK_TIMEOUT = Duration.ofSeconds(10);

    /** Maximum operations allowed inside a single deferred-commit transaction batch. */
    public static final int MAX_TRANSACTION_BATCH_OPS = 16_384;

    private static final String CLOSE_MEMBER_NAME = "close";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String UI_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.ui.";
    private static final String MENU_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.menu.";
    private static final Set<String> RESERVED_WIRE_TAGS =
            Set.of("$h", "$t", "$e", "$r", "$cls", "$cb", "$shm", "$arr", "$err", "$map", "$tx_ref", "$fut");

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
    private final long rootContextHandleId;
    private final ThreadLocal<Boolean> activeUiTurn = ThreadLocal.withInitial(() -> Boolean.FALSE);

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
        checkReceiverPermissions(receiver, dispatcher.memberName(methodId), args.length);
        final Callable<Object> call = () -> dispatcher.invoke(methodId, receiver, args, this);
        final Object raw;
        if (dispatcher.requiresUiThread(methodId) && !Boolean.TRUE.equals(activeUiTurn.get())) {
            raw = runOnUiThread(receiver, call);
        } else {
            raw = call.call();
        }
        return toWire(raw);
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
        Objects.requireNonNull(ownerBinaryName, "ownerBinaryName");
        Objects.requireNonNull(memberName, "memberName");
        final Object receiver = handleId == null ? null : handles.resolve(ownerId, handleId);
        final Object[] args = wireArgs == null ? new Object[0] : wireArgs.toArray();
        checkReceiverPermissions(receiver, memberName, args.length);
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
            final Object receiver = resolveBatchReceiver(op.get("h"), results);
            final List<?> args = op.get("a") instanceof List<?> l ? l : List.of();
            final Object[] arr = resolveBatchArgs(args, results);
            if ("id".equals(kind)) {
                final int methodId = ((Number) Objects.requireNonNull(op.get("m"), "methodId")).intValue();
                checkReceiverPermissions(receiver, dispatcher.memberName(methodId), arr.length);
                results.add(dispatcher.invoke(methodId, receiver, arr, this));
            } else if ("ov".equals(kind)) {
                final String owner = String.valueOf(op.get("o"));
                final String member = String.valueOf(op.get("n"));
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

    private Object resolveBatchReceiver(final Object rawHandle, final List<Object> results) {
        if (rawHandle == null) {
            return null;
        }
        if (rawHandle instanceof Number n) {
            return handles.resolve(ownerId, n.longValue());
        }
        if (rawHandle instanceof Map<?, ?> m && m.get("$tx_ref") instanceof Number refNum) {
            final int refIdx = refNum.intValue();
            if (refIdx < 0 || refIdx >= results.size()) {
                throw new IllegalArgumentException(
                        "Invalid $tx_ref index " + refIdx + " (completed ops: " + results.size() + ")");
            }
            Object resolved = results.get(refIdx);
            if (resolved instanceof Optional<?> opt) {
                resolved = opt.orElse(null);
            }
            return resolved;
        }
        throw new IllegalArgumentException("Malformed transaction batch receiver handle: " + rawHandle);
    }

    private Object[] resolveBatchArgs(final List<?> args, final List<Object> results) throws Exception {
        final Object[] resolved = new Object[args.size()];
        for (int i = 0; i < args.size(); i++) {
            resolved[i] = resolveBatchValue(args.get(i), results);
        }
        return resolved;
    }

    private Object resolveBatchValue(final Object value, final List<Object> results) throws Exception {
        if (value instanceof Map<?, ?> m) {
            if (m.get("$tx_ref") instanceof Number refNum) {
                final int refIdx = refNum.intValue();
                if (refIdx < 0 || refIdx >= results.size()) {
                    throw new IllegalArgumentException(
                            "Invalid $tx_ref index " + refIdx + " (completed ops: " + results.size() + ")");
                }
                return toWire(results.get(refIdx));
            }
            final Map<Object, Object> out = new LinkedHashMap<>(m.size() * 2);
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                out.put(resolveBatchValue(entry.getKey(), results), resolveBatchValue(entry.getValue(), results));
            }
            return out;
        }
        if (value instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(resolveBatchValue(item, results));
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

    private Map<String, Object> wrapCompletionStage(final CompletionStage<?> stage) throws Exception {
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
                out.put("v", toWire(cf.getNow(null)));
            }
            return out;
        }
        cf.whenComplete((val, err) -> {
            if (err == null) {
                try {
                    final Object wireVal = toWire(val);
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

    private static Map<String, Object> buildWireFutureError(final Throwable cause) {
        final Map<String, Object> err = new LinkedHashMap<>(4);
        final String code = cause instanceof CancellationException ? "FUTURE_CANCELLED" : "SDK_CALL_FAILED";
        final String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                ? cause.getMessage()
                : cause.getClass().getSimpleName();
        err.put("code", code);
        err.put("msg", msg);
        err.put("type", cause.getClass().getName());
        return err;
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
            if (map.get("$cb") instanceof Number cbId && targetType.isInterface()) {
                return (T) createCallbackProxy(targetType, cbId.intValue());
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
                return dispatcher.decodeValueType(rtype, map.get("f"), this);
            }
            if (map.get("$cls") instanceof String cname) {
                return dispatcher.resolveSdkClass(cname);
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
            return targetType.getConstructor(String.class).newInstance(message);
        } catch (NoSuchMethodException noStringCtor) {
            throw new IllegalArgumentException(
                    "Cannot construct Throwable subtype " + targetType.getName(), noStringCtor);
        }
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
        if (javaValue instanceof CompletionStage<?> stage) {
            return wrapCompletionStage(stage);
        }
        if (javaValue instanceof Throwable failure) {
            final Map<String, Object> out = new LinkedHashMap<>(4);
            out.put("$err", failure.getClass().getName());
            out.put("msg", failure.getMessage() != null ? failure.getMessage() : "");
            return out;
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
        if (targetType == byte[].class) {
            if (wireValue instanceof byte[]) {
                return 10;
            }
            if (wireValue instanceof Map<?, ?> m && (m.containsKey("$shm") || m.get("$arr") instanceof byte[])) {
                return 9;
            }
        }
        if ((targetType == double[].class || targetType == float[].class || targetType == int[].class)
                && wireValue instanceof Map<?, ?> m
                && (m.containsKey("$shm") || m.get("$arr") instanceof byte[])) {
            return 9;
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
            if (map.get("$cb") != null && targetType.isInterface()) {
                return 8;
            }
            if (map.get("$cls") != null && targetType == Class.class) {
                return 10;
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

    private static boolean isWireTagMap(final Map<?, ?> map) {
        for (Object key : map.keySet()) {
            if (key instanceof String s && RESERVED_WIRE_TAGS.contains(s)) {
                return true;
            }
        }
        return false;
    }

    private Object createCallbackProxy(final Class<?> interfaceType, final int callbackId) {
        return Proxy.newProxyInstance(
                interfaceType.getClassLoader(), new Class<?>[] {interfaceType}, (proxy, method, methodArgs) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" ->
                                "PythonCallbackProxy[" + interfaceType.getSimpleName() + "#" + callbackId + "]";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" ->
                                proxy == (methodArgs != null && methodArgs.length > 0 ? methodArgs[0] : null);
                            default -> null;
                        };
                    }
                    final List<Object> encodedArgs = new ArrayList<>(methodArgs == null ? 0 : methodArgs.length);
                    if (methodArgs != null) {
                        for (Object a : methodArgs) {
                            encodedArgs.add(toWire(a));
                        }
                    }
                    final Class<?> returnType = method.getReturnType();
                    if (returnType == void.class || returnType == Void.class) {
                        callbackSender.sendAsyncCallback(callbackId, rootContextHandleId, encodedArgs);
                        return null;
                    }
                    if (SwingUtilities.isEventDispatchThread()) {
                        throw new IllegalStateException("Synchronous Python callback cannot block the Swing EDT: "
                                + interfaceType.getSimpleName()
                                + "#"
                                + method.getName());
                    }
                    try {
                        final Object wireResult = callbackSender.sendSyncCallback(
                                callbackId, rootContextHandleId, encodedArgs, callbackTimeout);
                        return fromWire(wireResult, returnType);
                    } catch (RuntimeException runtime) {
                        throw runtime;
                    } catch (Exception failure) {
                        throw new IllegalStateException(
                                "Synchronous Python callback failed: " + failure.getMessage(), failure);
                    }
                });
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
