package dev.turboism.kernel.context;

import dev.turboism.compatibility.policy.CubismEditorAvailabilityPolicy;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.kernel.context.capability.BoundaryServiceGateway;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkBoundaryNarrowable;
import dev.turboism.permissions.SdkBoundaryProxyHandle;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Unified single-layer SDK boundary proxy consolidating generation admission, Cubism Editor
 * availability enforcement, {@link ServiceGate} authorization and registration adoption, and
 * Python script-session permission narrowing into one {@link InvocationHandler} dispatch pipeline.
 *
 * <p>Key performance invariants:</p>
 * <ul>
 *   <li>Lock-free proxy cache backed by {@link ConcurrentHashMap} with call-amortized
 *       {@link ReferenceQueue} cleanup ({@code DRAIN_MASK = 0x3F}) and no timers or polling.</li>
 *   <li>Precompiled {@link MethodHandle} dispatch metadata cached per SDK interface via
 *       {@link ClassValue} (falling back to {@link Method#invoke} only when inaccessible).</li>
 *   <li>Single-pass {@link SdkCarrierTraversal#unwrapArguments} and
 *       {@link SdkCarrierTraversal#wrapMethodReturnValue} per invocation.</li>
 *   <li>Single-layer proxy collapse: wrapping a handle already backed by another boundary proxy
 *       or {@link ServiceGateInstaller} proxy unwraps to the underlying delegate and merges
 *       policies instead of nesting proxies.</li>
 * </ul>
 */
public final class SdkBoundaryProxy implements BoundaryServiceGateway {

    private static final int DRAIN_MASK = 0x3F;
    private static final ThreadLocal<LookupProbe> LOOKUP_PROBE = ThreadLocal.withInitial(LookupProbe::new);

    private static final Set<String> DIAGNOSTIC_ACCESSORS =
            Set.of("descriptor", "logger", "localization", "permissions", "diagnostics");

    private static final Set<String> TERMINAL_OPERATIONS =
            Set.of("close", "cancel", "dispose", "release", "unregister");

    private static final String UI_TEARDOWN_OPERATION = "runUiTeardown";

    private static final SdkBoundaryCapabilityContract CAPABILITY_CONTRACT =
            SdkBoundaryCapabilityContract.loadDefault();
    private static final Map<Class<?>, Set<String>> REQUIRED_CAPABILITIES = CAPABILITY_CONTRACT.requiredCapabilities();
    private static final Map<Method, Set<String>> METHOD_CAPABILITIES = CAPABILITY_CONTRACT.methodCapabilities();
    private static final Class<?> TEXTURE_WRITE_OWNER = CAPABILITY_CONTRACT.textureWriteOwner();
    private static final Set<String> TEXTURE_WRITE_METHODS = CAPABILITY_CONTRACT.textureWriteMethods();
    private static final String TEXTURE_WRITE_CAPABILITY = CAPABILITY_CONTRACT.textureWriteCapability();

    private static final ReflectCaches.PerClassCache<Boolean> SDK_PACKAGE_INTERFACE = ReflectCaches.perClass(type -> {
        if (!type.isInterface()) {
            return Boolean.FALSE;
        }
        final Package typePackage = type.getPackage();
        return typePackage != null && typePackage.getName().startsWith("dev.turboism.sdk.");
    });

    private static final ReflectCaches.PerClassCache<Boolean> ANNOTATED_AVAILABILITY_INTERFACE =
            ReflectCaches.perClass(type -> {
                if (!type.isInterface()) {
                    return Boolean.FALSE;
                }
                return hasTypeAvailability(type, new LinkedHashSet<>()) || declaresAnnotatedMethod(type);
            });

    private static final ReflectCaches.PerClassCache<ConcurrentHashMap<Method, BoundaryMethodDispatch>>
            METHOD_DISPATCH = ReflectCaches.perClass(type -> new ConcurrentHashMap<>());

    private final BoundaryPolicy policy;
    // Both sides must be weak: a strongly cached proxy retains its delegate through Handler.
    private final ReferenceQueue<Object> collectedDelegates = new ReferenceQueue<>();
    private final ConcurrentHashMap<IdentityKey, ConcurrentHashMap<Class<?>, WeakReference<Object>>> proxies =
            new ConcurrentHashMap<>();
    private final SdkCarrierTraversal.InterfaceWrapper interfaceWrapper = this::wrapInterface;
    private final Function<Object, Object> ownedProxyUnwrapper = this::unwrapOwnedProxy;

    /**
     * Creates a unified SDK boundary proxy governed by {@code policy}.
     *
     * @param policy composable boundary policy; must not be null
     */
    public SdkBoundaryProxy(final BoundaryPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Returns the policy governing this boundary proxy.
     *
     * @return the boundary policy
     */
    public BoundaryPolicy policy() {
        return policy;
    }

    /**
     * Derives a narrowed boundary proxy sharing this proxy's generation gate, availability policy,
     * and base service gates while adding {@code narrowing}.
     *
     * @param narrowing the script-session narrowing policy; must not be null
     * @return a derived narrowed boundary proxy
     */
    public SdkBoundaryProxy deriveNarrowed(final BoundaryNarrowingPolicy narrowing) {
        return new SdkBoundaryProxy(policy.withNarrowing(narrowing));
    }

    /**
     * Wraps {@code value} as a single-layer boundary proxy implementing {@code sdkInterface}, or
     * returns {@code value} unchanged if {@code sdkInterface} is not wrappable under this policy.
     *
     * @param <T> the declared SDK interface type
     * @param value the delegate instance to wrap
     * @param sdkInterface the declared SDK interface class
     * @return the wrapped handle or original value
     */
    @Override
    public <T> T wrap(final T value, final Class<T> sdkInterface) {
        return sdkInterface.cast(wrapInterface(value, sdkInterface));
    }

    @Override
    public void registerServiceGate(
            final Class<?> api,
            final PermissionChecker checker,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier scopeActive,
            final java.util.List<ServiceGate> rows,
            final boolean enforceAvailability) {
        policy.registerServiceGate(api, checker, scope, scopeActive, rows, enforceAvailability);
    }

    /**
     * Returns the underlying delegate behind a proxy created by {@link SdkBoundaryProxy} (or
     * {@link ServiceGateInstaller}), or the input unchanged.
     *
     * @param value candidate service or handle
     * @return the real delegate behind the boundary proxy, or {@code value} unchanged
     */
    public static Object unwrap(final Object value) {
        if (value == null || !Proxy.isProxyClass(value.getClass())) {
            return value;
        }
        final InvocationHandler handler = Proxy.getInvocationHandler(value);
        if (handler instanceof Handler boundaryHandler) {
            return boundaryHandler.delegate;
        }
        final ServiceGateInstaller.InstalledGate installed = ServiceGateInstaller.unwrapInstalled(value);
        return installed != null ? installed.delegate() : value;
    }

    Object wrapInterface(final Object value, final Class<?> sdkInterface) {
        // Deformers.all/find declare the base interface. Preserve this closed SDK union
        // before proxying, while keeping every subtype method behind the same guard.
        if (sdkInterface == dev.turboism.sdk.cubism.model.Deformer.class) {
            if (value instanceof dev.turboism.sdk.cubism.model.WarpDeformer) {
                return wrapInterface(value, dev.turboism.sdk.cubism.model.WarpDeformer.class);
            }
            if (value instanceof dev.turboism.sdk.cubism.model.RotationDeformer) {
                return wrapInterface(value, dev.turboism.sdk.cubism.model.RotationDeformer.class);
            }
        }
        if (value == null || !isWrappableInterface(sdkInterface)) {
            return value;
        }
        Object targetDelegate = value;
        SdkBoundaryProxy targetOwner = this;
        if (Proxy.isProxyClass(value.getClass())) {
            final InvocationHandler existingHandler = Proxy.getInvocationHandler(value);
            if (existingHandler instanceof Handler boundaryHandler) {
                if (boundaryHandler.owner == this && sdkInterface.isInstance(value)) {
                    return value;
                }
                targetDelegate = boundaryHandler.delegate;
                if (!this.policy.covers(boundaryHandler.owner.policy)) {
                    targetOwner = new SdkBoundaryProxy(BoundaryPolicy.merge(this.policy, boundaryHandler.owner.policy));
                }
            } else {
                final ServiceGateInstaller.InstalledGate installed = ServiceGateInstaller.unwrapInstalled(value);
                if (installed != null) {
                    targetDelegate = installed.delegate();
                    if (!this.policy.hasServiceGate(installed.api())) {
                        final BoundaryPolicy merged =
                                BoundaryPolicy.merge(this.policy, BoundaryPolicy.create(null, null));
                        merged.registerServiceGateEntry(
                                installed.api(),
                                new BoundaryPolicy.ServiceGateEntry(
                                        installed.api(),
                                        installed.checker(),
                                        installed.scope(),
                                        installed.scopeActive(),
                                        installed.table()));
                        targetOwner = new SdkBoundaryProxy(merged);
                    }
                }
            }
        }
        if (targetOwner != this) {
            return targetOwner.wrapRawDelegate(targetDelegate, sdkInterface);
        }
        return wrapRawDelegate(targetDelegate, sdkInterface);
    }

    private Object wrapRawDelegate(final Object delegate, final Class<?> sdkInterface) {
        final LookupProbe probe = LOOKUP_PROBE.get();
        if (probe.shouldDrain()) {
            drainCollectedDelegates();
        }
        ConcurrentHashMap<Class<?>, WeakReference<Object>> byInterface;
        probe.reset(delegate);
        try {
            byInterface = proxies.get(probe);
        } finally {
            probe.clear();
        }
        if (byInterface == null) {
            drainCollectedDelegates();
            final ConcurrentHashMap<Class<?>, WeakReference<Object>> fresh = new ConcurrentHashMap<>(2);
            final ConcurrentHashMap<Class<?>, WeakReference<Object>> raced =
                    proxies.putIfAbsent(new IdentityWeakReference(delegate, collectedDelegates), fresh);
            byInterface = raced != null ? raced : fresh;
        }
        final WeakReference<Object> cached = byInterface.get(sdkInterface);
        final Object existing = cached == null ? null : cached.get();
        if (existing != null) {
            return existing;
        }
        final Object[] holder = new Object[1];
        byInterface.compute(sdkInterface, (iface, currentRef) -> {
            final Object live = currentRef == null ? null : currentRef.get();
            if (live != null) {
                holder[0] = live;
                return currentRef;
            }
            final Object created = Proxy.newProxyInstance(
                    sdkInterface.getClassLoader(), new Class<?>[] {sdkInterface}, new Handler(delegate, sdkInterface));
            holder[0] = created;
            return new WeakReference<>(created);
        });
        return holder[0];
    }

    private void drainCollectedDelegates() {
        for (Reference<?> collected; (collected = collectedDelegates.poll()) != null; ) {
            if (collected instanceof IdentityKey key) {
                proxies.remove(key);
            }
        }
    }

    int cachedDelegateCountForTesting() {
        drainCollectedDelegates();
        return proxies.size();
    }

    private boolean isWrappableInterface(final Class<?> type) {
        if (!type.isInterface()) {
            return false;
        }
        if (SDK_PACKAGE_INTERFACE.get(type)) {
            return true;
        }
        if (policy.hasServiceGate(type)) {
            return true;
        }
        if (policy.narrowingPolicy() != null && policy.narrowingPolicy().serviceGateTable(type) != null) {
            return true;
        }
        return policy.availabilityPolicy() != null && ANNOTATED_AVAILABILITY_INTERFACE.get(type);
    }

    private Object wrapMethodReturnValue(final Method method, final Object result) {
        return SdkCarrierTraversal.wrapMethodReturnValue(method, result, interfaceWrapper);
    }

    private Object[] unwrapArguments(final Object[] arguments) {
        return SdkCarrierTraversal.unwrapArguments(arguments, ownedProxyUnwrapper);
    }

    private Object unwrapOwnedProxy(final Object value) {
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Handler handler
                && (handler.owner == this || policy.covers(handler.owner.policy))) {
            return handler.delegate;
        }
        return value;
    }

    private interface IdentityKey {
        Object target();
    }

    private static final class LookupProbe implements IdentityKey {
        private Object target;
        private int identityHash;
        private int calls;

        @Override
        public Object target() {
            return target;
        }

        private void reset(final Object target) {
            this.target = target;
            this.identityHash = System.identityHashCode(target);
        }

        private void clear() {
            this.target = null;
            this.identityHash = 0;
        }

        private boolean shouldDrain() {
            return (++calls & DRAIN_MASK) == 0;
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object value = target;
            return value != null && other instanceof IdentityKey key && value == key.target();
        }
    }

    private static final class IdentityWeakReference extends WeakReference<Object> implements IdentityKey {
        private final int identityHash;

        private IdentityWeakReference(final Object value, final ReferenceQueue<Object> queue) {
            super(value, queue);
            identityHash = System.identityHashCode(value);
        }

        @Override
        public Object target() {
            return get();
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object value = get();
            return value != null && other instanceof IdentityKey key && value == key.target();
        }
    }

    private final class Handler implements InvocationHandler, SdkBoundaryNarrowable, SdkBoundaryProxyHandle {
        private final SdkBoundaryProxy owner = SdkBoundaryProxy.this;
        private final Object delegate;
        private final Class<?> sdkInterface;
        private final ConcurrentHashMap<Method, BoundaryMethodDispatch> dispatchTable;

        private Handler(final Object delegate, final Class<?> sdkInterface) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.sdkInterface = Objects.requireNonNull(sdkInterface, "sdkInterface");
            this.dispatchTable = METHOD_DISPATCH.get(sdkInterface);
        }

        @Override
        public Object boundaryDelegate() {
            return delegate;
        }

        @Override
        public <T> T rewrapBoundary(final T replacement, final Class<T> targetInterface) {
            return owner.wrap(replacement, targetInterface);
        }

        @Override
        public PluginContext narrow(final BoundaryNarrowingPolicy narrowingPolicy) {
            Objects.requireNonNull(narrowingPolicy, "narrowingPolicy");
            if (!(delegate instanceof PluginContext pluginContext)) {
                throw new IllegalStateException(
                        "Cannot narrow non-PluginContext boundary proxy: " + sdkInterface.getName());
            }
            return deriveNarrowed(narrowingPolicy).wrap(pluginContext, PluginContext.class);
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] arguments) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, arguments);
            }
            BoundaryMethodDispatch dispatch = dispatchTable.get(method);
            if (dispatch == null) {
                dispatch = dispatchTable.computeIfAbsent(method, key -> computeDispatch(sdkInterface, key));
            }
            final BoundaryNarrowingPolicy narrowing = policy.narrowingPolicy();
            if (narrowing != null && dispatch.pluginContextNoArg) {
                if ("permissions".equals(method.getName())) {
                    return narrowing.filteredPermissions();
                }
                final Object unavailable = narrowing.unavailableContextAccessor(method.getName());
                if (unavailable != null) {
                    return unavailable;
                }
            }
            // Diagnostic accessors stay available while fenced and do not count in-flight.
            if (dispatch.diagnosticAccessor) {
                return dispatch.invoke(delegate, method, arguments);
            }
            final BoundaryPolicy.GenerationGate generationGate = policy.generationGate();
            if (generationGate != null) {
                final boolean terminal = dispatch.terminalVerb || dispatch.uiTeardown;
                if (terminal) {
                    generationGate.enterTerminal();
                } else {
                    generationGate.enter();
                }
            }
            try {
                if (narrowing != null && dispatch.pluginServiceDirectory) {
                    if (arguments != null && arguments.length == 1 && arguments[0] instanceof Class<?> serviceType) {
                        if (!narrowing.isServicePermitted(serviceType)) {
                            if (dispatch.pluginServiceDirectoryFind) {
                                return Optional.empty();
                            }
                            if (dispatch.pluginServiceDirectoryRequire) {
                                throw new PluginServiceUnavailableException(
                                        serviceType,
                                        PluginService.forType(serviceType).orElse(null));
                            }
                        }
                    }
                }
                if (narrowing != null) {
                    final Map<String, ServiceGate> narrowedTable = narrowing.serviceGateTable(sdkInterface);
                    if (narrowedTable != null) {
                        BoundaryPolicy.ServiceGateEntry.enforceNarrowedTable(
                                sdkInterface,
                                method,
                                dispatch.terminalVerb,
                                narrowedTable,
                                narrowing.narrowedChecker());
                    }
                }
                final BoundaryPolicy.ServiceGateEntry baseGate = policy.serviceGate(sdkInterface);
                final BoundaryPolicy.AvailabilityPolicy availability = policy.availabilityPolicy();
                if (availability != null && (baseGate == null || baseGate.enforceAvailability())) {
                    availability.enforce(dispatch);
                }
                if (baseGate != null) {
                    baseGate.enforce(method, dispatch.terminalVerb);
                }
                final Object[] unwrapped = unwrapArguments(arguments);
                Object result = dispatch.invoke(delegate, method, unwrapped);
                if (baseGate != null && result instanceof Registration registration) {
                    result = baseGate.adopt(registration);
                }
                if (narrowing != null && dispatch.pluginServiceDirectoryInstalled && result instanceof Set<?> rawSet) {
                    return filterInstalledServices(rawSet, narrowing);
                }
                if (narrowing != null
                        && dispatch.pluginContextNoArg
                        && "eventBus".equals(method.getName())
                        && result instanceof EventBus eventBus) {
                    result = narrowing.narrowEventBus(eventBus);
                }
                if (narrowing != null
                        && dispatch.pluginContextNoArg
                        && "cubism".equals(method.getName())
                        && result instanceof CubismFacade cubismFacade) {
                    final Object unwrappedCubism = unwrap(cubismFacade);
                    result = narrowing.narrowCubismFacade(
                            unwrappedCubism instanceof CubismFacade rawCubism ? rawCubism : cubismFacade);
                }
                return wrapInvocationResult(dispatch, method, arguments, result);
            } finally {
                if (generationGate != null) {
                    generationGate.exit();
                }
            }
        }

        private Set<PluginService> filterInstalledServices(
                final Set<?> rawSet, final BoundaryNarrowingPolicy narrowing) {
            final EnumSet<PluginService> filtered = EnumSet.noneOf(PluginService.class);
            for (final Object element : rawSet) {
                if (element instanceof PluginService service && narrowing.isServicePermitted(service.type())) {
                    filtered.add(service);
                }
            }
            return Collections.unmodifiableSet(filtered);
        }

        private Object wrapInvocationResult(
                final BoundaryMethodDispatch dispatch,
                final Method method,
                final Object[] arguments,
                final Object result) {
            if (dispatch.pluginServiceDirectory
                    && arguments != null
                    && arguments.length == 1
                    && arguments[0] instanceof Class<?> serviceType) {
                if (dispatch.pluginServiceDirectoryFind && result instanceof Optional<?> optional) {
                    return optional.map(service -> wrapInterface(service, serviceType));
                }
                if (dispatch.pluginServiceDirectoryRequire) {
                    return wrapInterface(result, serviceType);
                }
            }
            return wrapMethodReturnValue(method, result);
        }

        private Object objectMethod(final Object proxy, final Method method, final Object[] arguments) {
            return switch (method.getName()) {
                case "equals" -> proxy == arguments[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> "SdkBoundaryProxy[" + sdkInterface.getName() + "]";
                default -> throw new IllegalStateException("Unexpected Object method: " + method);
            };
        }
    }

    static final class BoundaryMethodDispatch {
        private final CubismEditorAvailabilityPolicy.Resolution resolution;
        private final Set<String> requiredCapabilities;
        private final boolean methodCapabilityRestricted;
        private final boolean textureWrite;
        private final String apiId;
        private final MethodHandle handle;
        private final int parameterCount;
        private final boolean diagnosticAccessor;
        private final boolean terminalVerb;
        private final boolean uiTeardown;
        private final boolean pluginContextNoArg;
        private final boolean pluginServiceDirectory;
        private final boolean pluginServiceDirectoryFind;
        private final boolean pluginServiceDirectoryRequire;
        private final boolean pluginServiceDirectoryInstalled;

        private BoundaryMethodDispatch(
                final CubismEditorAvailabilityPolicy.Resolution resolution,
                final Set<String> requiredCapabilities,
                final boolean methodCapabilityRestricted,
                final boolean textureWrite,
                final String apiId,
                final MethodHandle handle,
                final int parameterCount,
                final boolean diagnosticAccessor,
                final boolean terminalVerb,
                final boolean uiTeardown,
                final boolean pluginContextNoArg,
                final boolean pluginServiceDirectory,
                final boolean pluginServiceDirectoryFind,
                final boolean pluginServiceDirectoryRequire,
                final boolean pluginServiceDirectoryInstalled) {
            this.resolution = resolution;
            this.requiredCapabilities = requiredCapabilities;
            this.methodCapabilityRestricted = methodCapabilityRestricted;
            this.textureWrite = textureWrite;
            this.apiId = apiId;
            this.handle = handle;
            this.parameterCount = parameterCount;
            this.diagnosticAccessor = diagnosticAccessor;
            this.terminalVerb = terminalVerb;
            this.uiTeardown = uiTeardown;
            this.pluginContextNoArg = pluginContextNoArg;
            this.pluginServiceDirectory = pluginServiceDirectory;
            this.pluginServiceDirectoryFind = pluginServiceDirectoryFind;
            this.pluginServiceDirectoryRequire = pluginServiceDirectoryRequire;
            this.pluginServiceDirectoryInstalled = pluginServiceDirectoryInstalled;
        }

        CubismEditorAvailabilityPolicy.Resolution resolution() {
            return resolution;
        }

        Set<String> requiredCapabilities() {
            return requiredCapabilities;
        }

        boolean methodCapabilityRestricted() {
            return methodCapabilityRestricted;
        }

        boolean textureWrite() {
            return textureWrite;
        }

        String apiId() {
            return apiId;
        }

        Object invoke(final Object delegate, final Method method, final Object[] unwrapped) throws Throwable {
            if (handle != null) {
                if (parameterCount == 0) {
                    return handle.invokeExact(delegate);
                }
                return handle.invokeExact(delegate, unwrapped);
            }
            try {
                return HostHandleBinder.invokeMethod(method, delegate, unwrapped);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }
    }

    private static BoundaryMethodDispatch computeDispatch(final Class<?> sdkInterface, final Method method) {
        final CubismEditorAvailabilityPolicy.Resolution resolution =
                CubismEditorAvailabilityResolver.resolve(sdkInterface, method);
        final Set<String> interfaceCapabilities = REQUIRED_CAPABILITIES.getOrDefault(sdkInterface, Set.of());
        final Set<String> methodOverride = METHOD_CAPABILITIES.get(method);
        final Set<String> requiredCapabilities = methodOverride != null ? methodOverride : interfaceCapabilities;
        final boolean methodCapabilityRestricted = methodOverride != null && !methodOverride.isEmpty();
        final boolean textureWrite = isTextureWrite(method);
        final int parameterCount = method.getParameterCount();
        final MethodHandle handle = unreflectOrNull(method, parameterCount);
        final String name = method.getName();
        final boolean pluginContextNoArg = method.getDeclaringClass() == PluginContext.class && parameterCount == 0;
        final boolean diagnosticAccessor = pluginContextNoArg && DIAGNOSTIC_ACCESSORS.contains(name);
        final boolean terminalVerb = parameterCount == 0 && TERMINAL_OPERATIONS.contains(name);
        final boolean uiTeardown =
                method.getDeclaringClass() == UiScheduler.class && UI_TEARDOWN_OPERATION.equals(name);
        final boolean pluginServiceDirectory = PluginServiceDirectory.class.isAssignableFrom(sdkInterface)
                || PluginServiceDirectory.class.isAssignableFrom(method.getDeclaringClass());
        return new BoundaryMethodDispatch(
                resolution,
                requiredCapabilities,
                methodCapabilityRestricted,
                textureWrite,
                apiId(method),
                handle,
                parameterCount,
                diagnosticAccessor,
                terminalVerb,
                uiTeardown,
                pluginContextNoArg,
                pluginServiceDirectory,
                pluginServiceDirectory && "find".equals(name),
                pluginServiceDirectory && "require".equals(name),
                pluginServiceDirectory && "installed".equals(name) && parameterCount == 0);
    }

    private static MethodHandle unreflectOrNull(final Method method, final int parameterCount) {
        MethodHandle raw = null;
        try {
            raw = MethodHandles.publicLookup().unreflect(method);
        } catch (IllegalAccessException | RuntimeException unavailable) {
            try {
                raw = MethodHandles.lookup().unreflect(method);
            } catch (IllegalAccessException | RuntimeException fallbackUnavailable) {
                return null;
            }
        }
        final MethodHandle fixed = raw.asFixedArity();
        if (parameterCount == 0) {
            return fixed.asType(MethodType.methodType(Object.class, Object.class));
        }
        return fixed.asSpreader(Object[].class, parameterCount)
                .asType(MethodType.methodType(Object.class, Object.class, Object[].class));
    }

    static String textureWriteCapability() {
        return TEXTURE_WRITE_CAPABILITY;
    }

    private static boolean isTextureWrite(final Method method) {
        return method.getDeclaringClass() == TEXTURE_WRITE_OWNER && TEXTURE_WRITE_METHODS.contains(method.getName());
    }

    private static boolean declaresAnnotatedMethod(final Class<?> type) {
        for (final Method method : type.getMethods()) {
            if (method.isAnnotationPresent(CubismEditor.class)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTypeAvailability(final Class<?> type, final Set<Class<?>> visited) {
        if (!visited.add(type)) {
            return false;
        }
        if (type.isAnnotationPresent(CubismEditor.class)) {
            return true;
        }
        for (final Class<?> parent : type.getInterfaces()) {
            if (hasTypeAvailability(parent, visited)) {
                return true;
            }
        }
        return false;
    }

    private static String apiId(final Method method) {
        final ArrayList<String> parameters = new ArrayList<>();
        for (final Class<?> parameter : method.getParameterTypes()) {
            parameters.add(parameter.getTypeName());
        }
        return method.getDeclaringClass().getName() + "#" + method.getName() + "(" + String.join(",", parameters) + ")";
    }
}
