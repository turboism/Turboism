package dev.turboism.script.gateway;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeEventContractCatalog;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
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
 * Package-private collaborator managing EDT marshaling, synchronous callback turns,
 * inline reentrant RPC pumping, and asynchronous callback telemetry for
 * {@link PythonSdkGatewaySession}.
 */
final class GatewaySyncCallbackCoordinator {

    private static final Runnable WAKEUP_SENTINEL = () -> {};

    enum EdtCallbackMode {
        PASSIVE_HOST_EVENT,
        ACTIVE_SCOPE
    }

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final PluginContext effectiveContext;
    private final PluginEventBus pluginEventBus;
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final Duration uiTimeout;
    private final Duration callbackTimeout;
    private final Duration edtCallbackTimeout;
    private final long rootContextHandleId;
    private final AtomicBoolean sessionClosed;
    private final ThreadLocal<Boolean> activeUiTurn = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final AtomicInteger activePassiveEdtCallbacks = new AtomicInteger(0);
    private final AtomicInteger activeScopeEdtCallbacks = new AtomicInteger(0);
    private final CopyOnWriteArrayList<SyncCallbackTurn> activeSyncTurns = new CopyOnWriteArrayList<>();

    GatewaySyncCallbackCoordinator(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final PluginContext effectiveContext,
            final PluginEventBus pluginEventBus,
            final PythonSdkGatewaySession.CallbackSender callbackSender,
            final Duration uiTimeout,
            final Duration callbackTimeout,
            final Duration edtCallbackTimeout,
            final long rootContextHandleId,
            final AtomicBoolean sessionClosed) {
        this.session = Objects.requireNonNull(session, "session");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.effectiveContext = Objects.requireNonNull(effectiveContext, "effectiveContext");
        this.pluginEventBus = pluginEventBus;
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
        this.uiTimeout = Objects.requireNonNull(uiTimeout, "uiTimeout");
        this.callbackTimeout = Objects.requireNonNull(callbackTimeout, "callbackTimeout");
        this.edtCallbackTimeout = Objects.requireNonNull(edtCallbackTimeout, "edtCallbackTimeout");
        this.rootContextHandleId = rootContextHandleId;
        this.sessionClosed = Objects.requireNonNull(sessionClosed, "sessionClosed");
    }

    void abortAllActiveTurns(final Throwable cause) {
        for (SyncCallbackTurn turn : activeSyncTurns) {
            turn.abort(cause);
        }
    }

    Object runOnUiThread(final Object receiver, final Callable<Object> operation) throws Exception {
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

    Object invokeHookCallback(final Method method, final int callbackId, final Object[] methodArgs) throws Exception {
        final List<Object> encodedArgs = session.components().wireCodec.encodeArgs(methodArgs);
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
                    yield session.fromWire(wireResult, CallbackReturnTypeResolver.resolve(method));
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
        return session.fromWire(wireResult, CallbackReturnTypeResolver.resolve(method));
    }

    void reportAsyncCallbackDiagnostic(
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

    void invokeEventSubscriberCallback(
            final int callbackId, final String canonicalSignature, final EventBus.TurboismEvent event)
            throws Exception {
        Objects.requireNonNull(event, "event");
        final String label = canonicalSignature != null && !canonicalSignature.isBlank()
                ? canonicalSignature
                : "EventSubscriber#" + callbackId;
        final Object[] rawArgs = new Object[] {event};
        final List<Object> encodedArgs = session.withCapabilityScope(
                GatewayPermissionPolicy.eventSubscriberCapabilityScope(),
                () -> session.components().wireCodec.encodeArgs(rawArgs));
        dispatchVoidCallback(label, callbackId, "accept", null, rawArgs, encodedArgs, false);
    }

    void dispatchVoidCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Method method,
            final Object[] rawArgs,
            final List<Object> encodedArgs,
            final boolean syncMarked) {
        dispatchVoidCallback(
                callbackLabel,
                callbackId,
                methodName,
                method,
                rawArgs,
                encodedArgs,
                syncMarked,
                EdtCallbackMode.PASSIVE_HOST_EVENT);
    }

    void dispatchVoidCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Method method,
            final Object[] rawArgs,
            final List<Object> encodedArgs,
            final boolean syncMarked,
            final EdtCallbackMode edtCallbackMode) {
        if (!syncMarked && !isSynchronousVoidInvocation(method, rawArgs)) {
            sendAsyncCallbackWithTelemetry(callbackId, methodName, encodedArgs, extractEventTypeName(rawArgs));
            return;
        }
        dispatchSyncCallback(callbackLabel, callbackId, methodName, rawArgs, encodedArgs, edtCallbackMode);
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

    Object dispatchSyncCallback(
            final Class<?> interfaceType,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs) {
        return dispatchSyncCallback(
                interfaceType,
                method,
                callbackId,
                methodName,
                rawArgs,
                encodedArgs,
                EdtCallbackMode.PASSIVE_HOST_EVENT);
    }

    Object dispatchSyncCallback(
            final Class<?> interfaceType,
            final Method method,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs,
            final EdtCallbackMode edtCallbackMode) {
        return dispatchSyncCallback(
                interfaceType.getSimpleName() + "#" + method.getName(),
                callbackId,
                methodName,
                rawArgs,
                encodedArgs,
                edtCallbackMode);
    }

    Object dispatchSyncCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs) {
        return dispatchSyncCallback(
                callbackLabel, callbackId, methodName, rawArgs, encodedArgs, EdtCallbackMode.PASSIVE_HOST_EVENT);
    }

    Object dispatchSyncCallback(
            final String callbackLabel,
            final int callbackId,
            final String methodName,
            final Object[] rawArgs,
            final List<Object> encodedArgs,
            final EdtCallbackMode edtCallbackMode) {
        final EdtCallbackMode effectiveMode = Objects.requireNonNull(edtCallbackMode, "edtCallbackMode");
        if (sessionClosed.get()) {
            throw new IllegalStateException(
                    "Gateway session is closed for owner: " + ownerId + " (" + callbackLabel + ")");
        }
        final boolean onEdt = SwingUtilities.isEventDispatchThread();
        if (onEdt && activePassiveEdtCallbacks.get() > 0) {
            throw new IllegalStateException(
                    "Reentrant synchronous Python callback on Swing EDT is not permitted: " + callbackLabel);
        }
        final Duration effectiveTimeout = onEdt ? edtCallbackTimeout : callbackTimeout;
        final long deadlineNanos = System.nanoTime() + effectiveTimeout.toNanos();
        final Set<Object> scopedEvents = collectEventArguments(rawArgs);
        final SyncCallbackTurn turn =
                new SyncCallbackTurn(Thread.currentThread(), onEdt, effectiveMode, deadlineNanos, scopedEvents);
        // Enable pumping before starting the callback so immediate reentrant/read-only RPCs enqueue safely.
        turn.pumping = true;
        // Publish turn before incrementing active EDT callback counters so concurrent RPCs always observe it.
        activeSyncTurns.add(turn);
        if (onEdt) {
            if (effectiveMode == EdtCallbackMode.ACTIVE_SCOPE) {
                activeScopeEdtCallbacks.incrementAndGet();
            } else {
                activePassiveEdtCallbacks.incrementAndGet();
            }
        }
        CompletableFuture<Object> asyncFuture = null;
        try {
            if (sessionClosed.get()) {
                throw new IllegalStateException(
                        "Gateway session is closed for owner: " + ownerId + " (" + callbackLabel + ")");
            }
            final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor = (rpcTask, onTurnClosed) ->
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
            turn.close();
            activeSyncTurns.remove(turn);
            if (onEdt) {
                if (effectiveMode == EdtCallbackMode.ACTIVE_SCOPE) {
                    activeScopeEdtCallbacks.decrementAndGet();
                } else {
                    activePassiveEdtCallbacks.decrementAndGet();
                }
            }
        }
    }

    SyncCallbackTurn findScopedEventTurn(final Object receiver) {
        if (!(receiver instanceof EventBus.TurboismEvent)) {
            return null;
        }
        final SyncCallbackTurn[] snapshot = activeSyncTurns.toArray(new SyncCallbackTurn[0]);
        for (int i = snapshot.length - 1; i >= 0; i--) {
            final SyncCallbackTurn turn = snapshot[i];
            if (turn.ownsEvent(receiver)) {
                return turn;
            }
        }
        return null;
    }

    SyncCallbackTurn findActiveEdtTurn() {
        final SyncCallbackTurn[] snapshot = activeSyncTurns.toArray(new SyncCallbackTurn[0]);
        for (int i = snapshot.length - 1; i >= 0; i--) {
            final SyncCallbackTurn turn = snapshot[i];
            if (turn.isActiveEdtTurn()) {
                return turn;
            }
        }
        return null;
    }

    Object runOnEdtOrActiveTurn(
            final Object receiver, final String memberName, final boolean readOnly, final Callable<Object> call)
            throws Exception {
        if (isActiveUiTurn()) {
            return call.call();
        }
        if (hasActiveEdtCallbacks()) {
            if (!readOnly && hasActivePassiveEdtCallbacks()) {
                throw nestedEdtCallbackException(memberName);
            }
            final SyncCallbackTurn edtTurn = findActiveEdtTurn();
            if (edtTurn == null) {
                if (hasActiveEdtCallbacks()) {
                    throw nestedEdtCallbackException(memberName);
                }
                return runOnUiThread(receiver, call);
            }
            if (!readOnly && (!edtTurn.isActiveScopeEdtTurn() || hasActivePassiveEdtCallbacks())) {
                throw nestedEdtCallbackException(memberName);
            }
            return edtTurn.executeOnOwnerThread(() -> withActiveUiTurn(call), edtTurn.remainingNanos());
        }
        return runOnUiThread(receiver, call);
    }

    private void runInlineRpcWithCleanThreadState(final Runnable rpcTask) {
        final Boolean previousUiTurn = activeUiTurn.get();
        final HandleCapabilityScope previousScope =
                session.components().invocationPermissions.currentCapabilityScope();
        final GatewayCallbackLifecycle.CallCallbackContext previousCallbackContext =
                session.components().callbackLifecycle.currentContext();
        activeUiTurn.remove();
        session.components().invocationPermissions.clearCapabilityScope();
        session.components().callbackLifecycle.clearContext();
        try {
            DeferredSemanticLifecycleScope.runWithSnapshot(DeferredSemanticLifecycleScope.emptySnapshot(), rpcTask);
        } finally {
            if (Boolean.TRUE.equals(previousUiTurn)) {
                activeUiTurn.set(Boolean.TRUE);
            } else {
                activeUiTurn.remove();
            }
            session.components().invocationPermissions.restoreCapabilityScope(previousScope);
            session.components().callbackLifecycle.restoreContext(previousCallbackContext);
        }
    }

    Object withActiveUiTurn(final Callable<Object> task) throws Exception {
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

    boolean isActiveUiTurn() {
        return Boolean.TRUE.equals(activeUiTurn.get());
    }

    boolean hasActiveEdtCallbacks() {
        return activePassiveEdtCallbacks.get() > 0 || activeScopeEdtCallbacks.get() > 0;
    }

    boolean hasActivePassiveEdtCallbacks() {
        return activePassiveEdtCallbacks.get() > 0;
    }

    private static IllegalStateException nestedEdtCallbackException(final String memberName) {
        return new IllegalStateException(
                "Nested EDT-bound host RPC is not permitted during an active Swing EDT Python callback: " + memberName);
    }

    boolean checkOffEdtMethodPolicy(final SdkDispatchTable dispatcher, final int methodId) {
        if (!dispatcher.forbidsUiThread(methodId)) {
            return false;
        }
        rejectIfUiThreadActiveForOffEdtMethod(dispatcher.memberName(methodId));
        return true;
    }

    void rejectOffEdtMethodInUiBoundContext(final SdkDispatchTable dispatcher, final int methodId) {
        if (dispatcher.forbidsUiThread(methodId)) {
            throw offEdtMethodOnUiThreadException(dispatcher.memberName(methodId));
        }
    }

    void rejectIfUiThreadActiveForOffEdtMethod(final String memberName) {
        if (hasActiveEdtCallbacks()
                || Boolean.TRUE.equals(activeUiTurn.get())
                || SwingUtilities.isEventDispatchThread()) {
            throw offEdtMethodOnUiThreadException(memberName);
        }
    }

    private static IllegalStateException offEdtMethodOnUiThreadException(final String memberName) {
        final String asyncMember = memberName + "Async";
        final String pythonAsyncMember = GatewayCallbackLifecycle.camelToSnake(memberName) + "_async";
        return new IllegalStateException("Synchronous "
                + memberName
                + " cannot be invoked on the Swing EDT, during an active Swing EDT Python callback, or inside an"
                + " authoring transaction; use "
                + asyncMember
                + " ("
                + pythonAsyncMember
                + ") instead.");
    }

    private static boolean isSynchronousVoidInvocation(final Method method, final Object[] methodArgs) {
        if (GatewayCallbackLifecycle.SyncVoidCallbackContracts.isSynchronousVoidInterfaceMethod(method)) {
            return true;
        }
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

    static final class SyncCallbackTurn {
        private final Thread ownerThread;
        private final boolean edtOwned;
        private final EdtCallbackMode edtCallbackMode;
        private final long deadlineNanos;
        private final Set<Object> scopedEvents;
        private final BlockingQueue<Runnable> pumpQueue = new LinkedBlockingQueue<>();
        private final Object pumpLifecycleLock = new Object();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private volatile boolean pumping;
        private volatile CompletableFuture<Object> attachedFuture;
        private volatile Throwable abortCause;

        SyncCallbackTurn(
                final Thread ownerThread,
                final boolean edtOwned,
                final EdtCallbackMode edtCallbackMode,
                final long deadlineNanos,
                final Set<Object> scopedEvents) {
            this.ownerThread = ownerThread;
            this.edtOwned = edtOwned;
            this.edtCallbackMode = Objects.requireNonNull(edtCallbackMode, "edtCallbackMode");
            this.deadlineNanos = deadlineNanos;
            this.scopedEvents = scopedEvents;
        }

        boolean ownsEvent(final Object receiver) {
            return !closed.get() && scopedEvents.contains(receiver);
        }

        boolean isActiveEdtTurn() {
            return edtOwned && pumping && !closed.get();
        }

        boolean isActiveScopeEdtTurn() {
            return isActiveEdtTurn() && edtCallbackMode == EdtCallbackMode.ACTIVE_SCOPE;
        }

        long remainingNanos() {
            return deadlineNanos - System.nanoTime();
        }

        boolean offerInlineRpc(
                final Runnable rpcTask, final Runnable onTurnClosed, final Consumer<Runnable> isolatedRunner) {
            synchronized (pumpLifecycleLock) {
                if (closed.get() || !pumping) {
                    return false;
                }
                return pumpQueue.offer(new InlineRpcTask(rpcTask, onTurnClosed, isolatedRunner));
            }
        }

        Object executeOnOwnerThread(final Callable<Object> task, final Duration timeout) throws Exception {
            return executeOnOwnerThread(task, timeout.toNanos());
        }

        Object executeOnOwnerThread(final Callable<Object> task, final long timeoutNanos) throws Exception {
            if (closed.get()) {
                throw new IllegalStateException("Callback scope is already closed");
            }
            if (timeoutNanos <= 0L) {
                throw new IllegalStateException(
                        "Callback deadline exceeded before executing host RPC",
                        new TimeoutException("Callback deadline exceeded"));
            }
            if (Thread.currentThread() == ownerThread) {
                return DeferredSemanticLifecycleScope.callWithSnapshot(
                        DeferredSemanticLifecycleScope.emptySnapshot(), task);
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

        Object awaitWithPump(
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

        void attachCallbackFuture(final CompletableFuture<Object> future) {
            attachedFuture = future;
            final Throwable cause = abortCause;
            if (cause != null) {
                future.completeExceptionally(cause);
                pumpQueue.offer(WAKEUP_SENTINEL);
            }
        }

        void abort(final Throwable cause) {
            abortCause = cause;
            final CompletableFuture<Object> future = attachedFuture;
            if (future != null) {
                future.completeExceptionally(cause);
            }
            close();
            pumpQueue.offer(WAKEUP_SENTINEL);
        }

        void close() {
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
                    result.complete(DeferredSemanticLifecycleScope.callWithSnapshot(
                            DeferredSemanticLifecycleScope.emptySnapshot(), task));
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
}
