package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.io.BoundedInput;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.task.PluginTaskAction;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.Cleaner;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Package-private collaborator managing Python callback proxy creation, call-scoped callback
 * tracking, and {@link Cleaner}-based callback ID reclamation for {@link PythonSdkGatewaySession}.
 */
final class GatewayCallbackLifecycle {

    private static final Cleaner CALLBACK_PROXY_CLEANER = Cleaner.create();
    private static final Map<String, Set<String>> ACTIVE_EDT_MUTATION_SCOPE_METHODS = Map.of(
            AuthoringTransactionService.class.getName(),
            Set.of("execute", "executeDryRun", "batchStoredSourceWrites"),
            ModelTextures.class.getName(),
            Set.of("withImageGroup"),
            UiScheduler.class.getName(),
            Set.of("callOnUiThread", "runUiTeardown"));

    private final PythonSdkGatewaySession session;
    private final AtomicBoolean sessionClosed;
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final ThreadLocal<CallCallbackContext> activeCallCallbackContext = new ThreadLocal<>();

    GatewayCallbackLifecycle(
            final PythonSdkGatewaySession session,
            final AtomicBoolean sessionClosed,
            final PythonSdkGatewaySession.CallbackSender callbackSender) {
        this.session = Objects.requireNonNull(session, "session");
        this.sessionClosed = Objects.requireNonNull(sessionClosed, "sessionClosed");
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
    }

    CallCallbackContext currentContext() {
        return activeCallCallbackContext.get();
    }

    CallCallbackContext pushContext(final CallCallbackContext context) {
        final CallCallbackContext previous = activeCallCallbackContext.get();
        if (context == null) {
            activeCallCallbackContext.remove();
        } else {
            activeCallCallbackContext.set(context);
        }
        return previous;
    }

    void clearContext() {
        activeCallCallbackContext.remove();
    }

    void restoreContext(final CallCallbackContext previous) {
        if (previous == null) {
            activeCallCallbackContext.remove();
        } else {
            activeCallCallbackContext.set(previous);
        }
    }

    <T> T withCallCallbackContext(final CallCallbackContext context, final Callable<T> action) throws Exception {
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
            restoreContext(previous);
        }
    }

    record CallExecutionContext(HandleCapabilityScope capabilityScope, CallCallbackContext callbackContext) {}

    <T> T withExecutionContext(final CallExecutionContext executionContext, final Callable<T> action) throws Exception {
        if (executionContext == null) {
            return action.call();
        }
        return withCallCallbackContext(
                executionContext.callbackContext(),
                () -> session.withCapabilityScope(executionContext.capabilityScope(), action));
    }

    boolean requiresSynchronousVoidCallback(final Class<?> interfaceType) {
        return SyncVoidCallbackContracts.requiresSynchronousProxy(interfaceType, activeCallCallbackContext.get());
    }

    Object createCallbackProxy(
            final SdkTypeDescriptor interfaceDescriptor, final int callbackId, final boolean syncMarked) {
        final Class<?> interfaceType = interfaceDescriptor.rawType();
        final boolean effectiveSyncMarked = syncMarked || requiresSynchronousVoidCallback(interfaceType);
        final HandleCapabilityScope callbackScope =
                session.components().invocationPermissions.currentCapabilityScope();
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        final boolean activeEdtMutationScope = activeContext != null && activeContext.activeEdtMutationScope;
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
                            effectiveSyncMarked,
                            activeEdtMutationScope,
                            callbackScope);
                });
        registerProxyCleanerIfNeeded(proxy, List.of(callbackId));
        return proxy;
    }

    Object createMultiMethodCallbackProxy(
            final SdkTypeDescriptor interfaceDescriptor,
            final Map<String, Integer> methodMap,
            final boolean syncMarked) {
        final Class<?> interfaceType = interfaceDescriptor.rawType();
        final boolean effectiveSyncMarked = syncMarked || requiresSynchronousVoidCallback(interfaceType);
        final HandleCapabilityScope callbackScope =
                session.components().invocationPermissions.currentCapabilityScope();
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        final boolean activeEdtMutationScope = activeContext != null && activeContext.activeEdtMutationScope;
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
                            interfaceDescriptor,
                            method,
                            cbId,
                            method.getName(),
                            methodArgs,
                            effectiveSyncMarked,
                            activeEdtMutationScope,
                            callbackScope);
                });
        final LinkedHashSet<Integer> distinctIds = new LinkedHashSet<>(methodMap.values());
        registerProxyCleanerIfNeeded(proxy, List.copyOf(distinctIds));
        return proxy;
    }

    OutputStream createCallbackOutputStream(final Map<String, Integer> methodMap) {
        final Integer writeCallbackId = methodMap.get("write");
        if (writeCallbackId == null) {
            throw new IllegalArgumentException("Python OutputStream callback object must implement write(bytes)");
        }
        final Integer flushCallbackId = methodMap.get("flush");
        final Integer closeCallbackId = methodMap.get(GatewaySessionRegistrations.CLOSE_MEMBER_NAME);
        final GatewayCallbackOutputStream stream = new GatewayCallbackOutputStream(
                session.components().syncCoordinator, writeCallbackId, flushCallbackId, closeCallbackId);
        final LinkedHashSet<Integer> distinctIds = new LinkedHashSet<>(methodMap.values());
        registerProxyCleanerIfNeeded(stream, List.copyOf(distinctIds));
        final CallCallbackContext activeContext = activeCallCallbackContext.get();
        if (activeContext != null) {
            activeContext.registerOutputStream(stream);
        }
        return stream;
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
            final boolean activeEdtMutationScope,
            final HandleCapabilityScope callbackScope)
            throws Exception {
        final List<Object> encodedArgs = session.withCapabilityScope(
                callbackScope, () -> session.components().wireCodec.encodeArgs(methodArgs));
        final GatewaySyncCallbackCoordinator.EdtCallbackMode edtCallbackMode = activeEdtMutationScope
                ? GatewaySyncCallbackCoordinator.EdtCallbackMode.ACTIVE_SCOPE
                : GatewaySyncCallbackCoordinator.EdtCallbackMode.PASSIVE_HOST_EVENT;
        final Class<?> returnType = method.getReturnType();
        final boolean isVoid = returnType == void.class || returnType == Void.class;
        if (isVoid) {
            session.components()
                    .syncCoordinator
                    .dispatchVoidCallback(
                            interfaceDescriptor.rawType().getSimpleName() + "#" + method.getName(),
                            callbackId,
                            methodName,
                            method,
                            methodArgs,
                            encodedArgs,
                            syncMarked || activeEdtMutationScope,
                            edtCallbackMode);
            return null;
        }
        final Object wireResult = session.components()
                .syncCoordinator
                .dispatchSyncCallback(
                        interfaceDescriptor.rawType(),
                        method,
                        callbackId,
                        methodName,
                        methodArgs,
                        encodedArgs,
                        edtCallbackMode);
        return session.fromWire(wireResult, CallbackReturnTypeResolver.resolve(interfaceDescriptor, method));
    }

    static List<Integer> extractWireCallbackIds(final Object... args) {
        if (args == null || args.length == 0) {
            return List.of();
        }
        LinkedHashSet<Integer> found = null;
        for (Object arg : args) {
            found = collectWireCallbackIds(arg, found);
        }
        return found == null ? List.of() : List.copyOf(found);
    }

    static LinkedHashSet<Integer> collectWireCallbackIds(final Object wireValue, LinkedHashSet<Integer> out) {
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

    static boolean isCallScopedSynchronousMethod(
            final String ownerBinaryName, final Object receiver, final String memberName) {
        return SyncVoidCallbackContracts.isCallScopedSynchronousMethod(ownerBinaryName, receiver, memberName);
    }

    static boolean isActiveEdtMutationScopeMethod(
            final String ownerBinaryName, final Object receiver, final String memberName) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        if (ownerBinaryName != null && !ownerBinaryName.isEmpty()) {
            final Set<String> allowed = ACTIVE_EDT_MUTATION_SCOPE_METHODS.get(ownerBinaryName);
            if (allowed != null && allowed.contains(memberName)) {
                return true;
            }
        }
        if (receiver instanceof AuthoringTransactionService) {
            return ACTIVE_EDT_MUTATION_SCOPE_METHODS
                    .get(AuthoringTransactionService.class.getName())
                    .contains(memberName);
        }
        if (receiver instanceof ModelTextures) {
            return ACTIVE_EDT_MUTATION_SCOPE_METHODS
                    .get(ModelTextures.class.getName())
                    .contains(memberName);
        }
        if (receiver instanceof UiScheduler) {
            return ACTIVE_EDT_MUTATION_SCOPE_METHODS
                    .get(UiScheduler.class.getName())
                    .contains(memberName);
        }
        return false;
    }

    static Map<String, Integer> parseCallbackMethodMap(final Map<?, ?> rawMethodMap) {
        final Map<String, Integer> methodMap = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawMethodMap.entrySet()) {
            if (entry.getKey() != null && entry.getValue() instanceof Number cid) {
                methodMap.put(String.valueOf(entry.getKey()), cid.intValue());
            }
        }
        return Map.copyOf(methodMap);
    }

    static Object handleObjectMethod(
            final Object proxy, final Method method, final Object[] methodArgs, final String toStringLabel) {
        return switch (method.getName()) {
            case "toString" -> toStringLabel;
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == (methodArgs != null && methodArgs.length > 0 ? methodArgs[0] : null);
            default -> null;
        };
    }

    static String camelToSnake(final String name) {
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

    static final class CallCallbackContext {
        private final LazyCallbackIds lazyCallbackIds;
        final boolean callScopedOneShot;
        final boolean activeEdtMutationScope;
        final String ownerBinaryName;
        final Class<?> receiverType;
        final String memberName;
        private List<ArmedCleanable> pendingCleanables;
        private List<DeferredProxyRegistration> deferredProxies;
        private List<GatewayCallbackOutputStream> outputStreams;
        boolean trackedByRegistration;

        CallCallbackContext(final LazyCallbackIds lazyCallbackIds, final boolean callScopedOneShot) {
            this(lazyCallbackIds, callScopedOneShot, false, null, null, null);
        }

        CallCallbackContext(
                final LazyCallbackIds lazyCallbackIds,
                final boolean callScopedOneShot,
                final String ownerBinaryName,
                final Class<?> receiverType,
                final String memberName) {
            this(lazyCallbackIds, callScopedOneShot, false, ownerBinaryName, receiverType, memberName);
        }

        CallCallbackContext(
                final LazyCallbackIds lazyCallbackIds,
                final boolean callScopedOneShot,
                final boolean activeEdtMutationScope,
                final String ownerBinaryName,
                final Class<?> receiverType,
                final String memberName) {
            this.lazyCallbackIds = lazyCallbackIds;
            this.callScopedOneShot = callScopedOneShot;
            this.activeEdtMutationScope = activeEdtMutationScope;
            this.ownerBinaryName = ownerBinaryName;
            this.receiverType = receiverType;
            this.memberName = memberName;
        }

        List<Integer> resolveCallbackIds() {
            return lazyCallbackIds != null ? lazyCallbackIds.resolve() : List.of();
        }

        synchronized boolean isTrackedByRegistration() {
            return trackedByRegistration;
        }

        synchronized void registerOutputStream(final GatewayCallbackOutputStream stream) {
            if (outputStreams == null) {
                outputStreams = new ArrayList<>(1);
            }
            outputStreams.add(stream);
        }

        void flushOutputStreams() throws IOException {
            final List<GatewayCallbackOutputStream> toFlush;
            synchronized (this) {
                if (outputStreams == null || outputStreams.isEmpty()) {
                    return;
                }
                toFlush = outputStreams;
                outputStreams = null;
            }
            for (GatewayCallbackOutputStream stream : toFlush) {
                stream.flushBufferedOnly();
            }
        }

        void registerCleanable(final ArmedCleanable cleanable) {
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

        synchronized void recordDeferredProxy(final Object proxy, final List<Integer> proxyCallbackIds) {
            if (trackedByRegistration) {
                return;
            }
            if (deferredProxies == null) {
                deferredProxies = new ArrayList<>(2);
            }
            deferredProxies.add(new DeferredProxyRegistration(proxy, List.copyOf(proxyCallbackIds)));
        }

        void armDeferredCleanables(
                final AtomicBoolean sessionClosed, final PythonSdkGatewaySession.CallbackSender callbackSender) {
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

        void markTrackedByRegistration() {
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

        void disarmPendingCleanables() {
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

    static final class ArmedCleanable {
        private final AtomicBoolean active;
        private final Cleaner.Cleanable cleanable;

        ArmedCleanable(final AtomicBoolean active, final Cleaner.Cleanable cleanable) {
            this.active = active;
            this.cleanable = cleanable;
        }

        void disarm() {
            if (active.compareAndSet(true, false)) {
                cleanable.clean();
            }
        }
    }

    private static final class CallbackProxyCleanerAction implements Runnable {
        private final AtomicBoolean active;
        private final AtomicBoolean sessionClosed;
        private final PythonSdkGatewaySession.CallbackSender callbackSender;
        private final List<Integer> callbackIds;

        private CallbackProxyCleanerAction(
                final AtomicBoolean active,
                final AtomicBoolean sessionClosed,
                final PythonSdkGatewaySession.CallbackSender callbackSender,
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

    static final class LazyCallbackIds {
        private final Object[] args;
        private List<Integer> resolved;

        LazyCallbackIds(final Object[] args) {
            this.args = args;
        }

        synchronized List<Integer> resolve() {
            if (resolved == null) {
                resolved = extractWireCallbackIds(args);
            }
            return resolved;
        }
    }

    /**
     * Centralized declarative contract catalog determining when a Python {@code void} callback
     * must execute synchronously on the Java gateway instead of fire-and-forget async dispatch.
     */
    static final class SyncVoidCallbackContracts {

        /**
         * Declarative binding granting synchronous {@code void} callback semantics to a generic
         * functional interface when decoded during a specific host method call.
         *
         * @param ownerType host SDK class or interface declaring the method
         * @param memberName host method name
         * @param callbackType functional interface type whose proxy must run synchronously
         */
        record HostMethodSyncVoidBinding(Class<?> ownerType, String memberName, Class<?> callbackType) {
            HostMethodSyncVoidBinding {
                Objects.requireNonNull(ownerType, "ownerType");
                Objects.requireNonNull(memberName, "memberName");
                Objects.requireNonNull(callbackType, "callbackType");
            }
        }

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
                Set.of("encodeArgbToStream"),
                RuntimeExportPreflightEngine.class.getName(),
                Set.of("evaluate", "scanFidelity"));

        private static final Map<Class<?>, Set<String>> SYNCHRONOUS_VOID_INTERFACE_METHODS = Map.of(
                PluginTaskAction.class,
                Set.of("run"),
                CubismExportTexture.PngEncoder.class,
                Set.of("encodeArgbToStream"),
                SettingsBinding.class,
                Set.of("write"));

        private static final List<HostMethodSyncVoidBinding> HOST_METHOD_SYNC_VOID_BINDINGS = List.of(
                new HostMethodSyncVoidBinding(UiScheduler.class, "runUiTeardown", Runnable.class),
                new HostMethodSyncVoidBinding(SettingsBinding.class, "of", Consumer.class),
                new HostMethodSyncVoidBinding(DisposableScope.class, "register", AutoCloseable.class));

        private SyncVoidCallbackContracts() {}

        static Map<String, Set<String>> callScopedSyncCallbackMethods() {
            return CALL_SCOPED_SYNC_CALLBACK_METHODS;
        }

        static Map<Class<?>, Set<String>> synchronousVoidInterfaceMethods() {
            return SYNCHRONOUS_VOID_INTERFACE_METHODS;
        }

        static List<HostMethodSyncVoidBinding> hostMethodSyncVoidBindings() {
            return HOST_METHOD_SYNC_VOID_BINDINGS;
        }

        static boolean isCallScopedSynchronousMethod(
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
            if (receiver instanceof CubismExportTexture) {
                return CALL_SCOPED_SYNC_CALLBACK_METHODS
                        .get(CubismExportTexture.class.getName())
                        .contains(memberName);
            }
            if (receiver instanceof CubismExportTexture.PngEncoder) {
                return CALL_SCOPED_SYNC_CALLBACK_METHODS
                        .get(CubismExportTexture.PngEncoder.class.getName())
                        .contains(memberName);
            }
            return false;
        }

        static boolean requiresSynchronousProxy(final Class<?> interfaceType, final CallCallbackContext activeContext) {
            if (interfaceType == null) {
                return false;
            }
            if (activeContext != null && activeContext.callScopedOneShot) {
                return true;
            }
            if (isSynchronousVoidInterface(interfaceType)) {
                return true;
            }
            return matchesHostMethodBinding(activeContext, interfaceType);
        }

        static boolean isSynchronousVoidInterface(final Class<?> interfaceType) {
            if (interfaceType == null) {
                return false;
            }
            for (Class<?> contractType : SYNCHRONOUS_VOID_INTERFACE_METHODS.keySet()) {
                if (contractType.isAssignableFrom(interfaceType)) {
                    return true;
                }
            }
            return false;
        }

        static boolean isSynchronousVoidInterfaceMethod(final Method method) {
            if (method == null) {
                return false;
            }
            final Class<?> declaringClass = method.getDeclaringClass();
            final String methodName = method.getName();
            for (Map.Entry<Class<?>, Set<String>> entry : SYNCHRONOUS_VOID_INTERFACE_METHODS.entrySet()) {
                if (entry.getKey().isAssignableFrom(declaringClass)
                        && entry.getValue().contains(methodName)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean matchesHostMethodBinding(
                final CallCallbackContext activeContext, final Class<?> interfaceType) {
            if (activeContext == null || activeContext.memberName == null || activeContext.memberName.isEmpty()) {
                return false;
            }
            for (HostMethodSyncVoidBinding binding : HOST_METHOD_SYNC_VOID_BINDINGS) {
                if (!binding.memberName().equals(activeContext.memberName)) {
                    continue;
                }
                if (!binding.callbackType().isAssignableFrom(interfaceType)) {
                    continue;
                }
                if (binding.ownerType().getName().equals(activeContext.ownerBinaryName)
                        || (activeContext.receiverType != null
                                && binding.ownerType().isAssignableFrom(activeContext.receiverType))) {
                    return true;
                }
            }
            return false;
        }
    }
}
