package dev.turboism.kernel.context;

import dev.turboism.compatibility.policy.CubismEditorAvailabilityPolicy;
import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

/** Applies exact Cubism Editor availability policy to one plugin's SDK object graph. */
final class CubismEditorApiAvailabilityInterceptor {

    private static final int DRAIN_MASK = 0x3F;

    private final Supplier<Optional<String>> activeVersion;
    private final Supplier<Set<String>> admittedCapabilities;
    // Both sides must be weak: a strongly cached proxy retains its delegate through Handler.
    private final ReferenceQueue<Object> collectedDelegates = new ReferenceQueue<>();
    private final ConcurrentHashMap<IdentityWeakReference, ConcurrentHashMap<Class<?>, WeakReference<Object>>> proxies =
            new ConcurrentHashMap<>();
    private final AtomicInteger wrapCalls = new AtomicInteger();
    private volatile PolicySnapshot policySnapshot;
    private final SdkCarrierTraversal.InterfaceWrapper interfaceWrapper = this::wrapInterface;
    private final Function<Object, Object> ownedProxyUnwrapper = this::unwrapOwnedProxy;

    /**
     * Capability ids that must be admitted for each intercepted SDK surface.
     * Unlisted interceptable interfaces carry no extra capability requirement —
     * their {@code @CubismEditor} declarations are the only gate. The sets are
     * declared against record {@code capabilityIds}, so a slice that admitted
     * structurally but had a capability stripped (for example a hook-bound edit
     * surface) still fails closed here.
     */
    private static final Map<Class<?>, Set<String>> REQUIRED_CAPABILITIES = requiredCapabilities();

    /**
     * Per-method capability overrides for a surface whose methods read different slices.
     *
     * <p>{@code EditorCommandService} replays the native menu bar for menu and parameterized
     * commands and the document, scene and app-controller selectors for file commands. The two
     * families bind different records, so one interface-wide requirement would either refuse file
     * commands on a host that lacks the menu bar or admit menu clicks on a host that never
     * verified them. An unlisted method keeps its interface requirement.</p>
     */
    private static final Map<Method, Set<String>> METHOD_CAPABILITIES = methodCapabilities();

    // Interface shape and annotations never change for a loaded class; cache the recursive
    // hierarchy and method scan performed for every wrapped carrier element.
    private static final ClassValue<Boolean> INTERCEPTABLE_SDK_INTERFACE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return computeInterceptableSdkInterface(type);
        }
    };

    // Per-interface method dispatch metadata: resolved availability policy, required capabilities,
    // texture-write flag, and compiled MethodHandle (with Method.invoke fallback when inaccessible).
    private static final ClassValue<ConcurrentHashMap<Method, MethodDispatch>> METHOD_DISPATCH = new ClassValue<>() {
        @Override
        protected ConcurrentHashMap<Method, MethodDispatch> computeValue(final Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    @SuppressWarnings(
            "deprecation") // Retains deprecated PhysicsEditorService capability mapping for plugin compatibility
    private static Map<Class<?>, Set<String>> requiredCapabilities() {
        final Map<Class<?>, Set<String>> required = new LinkedHashMap<>();
        final Set<String> editorRead = Set.of("cubism.editor-model.read");
        required.put(dev.turboism.sdk.cubism.CubismFacade.class, editorRead);
        required.put(dev.turboism.sdk.cubism.service.query.SelectionQueryService.class, editorRead);
        required.put(dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService.class, editorRead);
        required.put(dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class, editorRead);
        required.put(dev.turboism.sdk.cubism.model.ModelObjectService.class, editorRead);
        required.put(dev.turboism.sdk.cubism.model.CubismModel.class, editorRead);
        required.put(dev.turboism.sdk.cubism.model.ModelTextures.class, Set.of("cubism.editor-model.texture.read"));
        required.put(
                dev.turboism.sdk.cubism.physics.PhysicsEditorService.class, Set.of("cubism.editor-model.physics.read"));
        required.put(
                dev.turboism.sdk.ui.table.HostTableSurfaceService.class, Set.of("cubism.editor-model.physics.read"));
        required.put(
                dev.turboism.sdk.ui.surface.HostPanelSurfaceService.class, Set.of("cubism.editor-model.physics.read"));
        required.put(
                dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.class, Set.of("cubism.clipmask.read"));
        required.put(dev.turboism.sdk.cubism.command.EditorCommandService.class, Set.of("cubism.editor-ui.top-menu"));
        required.put(
                dev.turboism.sdk.cubism.backup.EditorAutoBackupService.class,
                Set.of("cubism.autobackup.settings", "cubism.autobackup.backup"));
        // Nested surfaces reached through the root services: undo observation
        // and the edit-protocol session family depend on hook-installed bridges
        // that compatibility admission strips from the contract.
        required.put(dev.turboism.sdk.cubism.history.CubismHistory.class, Set.of("cubism.editor-history.read"));
        required.put(
                dev.turboism.sdk.cubism.transaction.AuthoringTransactionService.class,
                Set.of("cubism.editor-model.write"));
        required.put(
                dev.turboism.sdk.cubism.edit.EditSessionService.class,
                Set.of("cubism.editor-model.edit.session.edit-begin"));
        required.put(dev.turboism.sdk.cubism.mirror.WarpMirrorService.class, Set.of("cubism.editor-model.warp-mirror"));
        return Map.copyOf(required);
    }

    private static Map<Method, Set<String>> methodCapabilities() {
        final Map<Method, Set<String>> overrides = new LinkedHashMap<>();
        final Class<?> commandService = dev.turboism.sdk.cubism.command.EditorCommandService.class;
        overrides.put(
                method(commandService, "execute", dev.turboism.sdk.cubism.command.EditorFileCommandRequest.class),
                Set.of("cubism.editor-ui.file-commands"));
        // Liveness answers whether a backend object exists, not which slice backs it.
        overrides.put(method(commandService, "isAvailable"), Set.of());
        final Class<?> cubismModel = dev.turboism.sdk.cubism.model.CubismModel.class;
        overrides.put(
                method(cubismModel, "physicsSettings"),
                Set.of("cubism.editor-model.read", "cubism.editor-model.physics.read"));
        overrides.put(
                method(
                        cubismModel,
                        "replacePhysicsSettings",
                        dev.turboism.sdk.cubism.model.PhysicsSettings.DocumentSpec.class),
                Set.of("cubism.editor-model.read", "cubism.editor-model.physics.write"));
        final Class<?> bindingOps = dev.turboism.sdk.cubism.model.ParameterBindingOperations.class;
        overrides.put(
                method(bindingOps, "interpolation", dev.turboism.sdk.cubism.model.ParameterBindingTarget.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.read"));
        overrides.put(
                method(
                        bindingOps,
                        "interpolationDiagnostics",
                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.read"));
        overrides.put(
                method(
                        bindingOps,
                        "setInterpolation",
                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.class,
                        dev.turboism.sdk.cubism.model.ParameterInterpolation.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.write"));
        final Class<?> morphTargets = dev.turboism.sdk.cubism.model.MorphTargets.class;
        overrides.put(
                method(morphTargets, "interpolationDiagnostics", dev.turboism.sdk.cubism.id.ParameterId.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.read"));
        final Class<?> blendShapeOps = dev.turboism.sdk.cubism.model.BlendShapeOperations.class;
        overrides.put(
                method(blendShapeOps, "interpolation"),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.read"));
        overrides.put(
                method(blendShapeOps, "interpolationDiagnostics"),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.read"));
        overrides.put(
                method(blendShapeOps, "setInterpolation", dev.turboism.sdk.cubism.model.ParameterInterpolation.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.write"));
        overrides.put(
                method(blendShapeOps, "removeInterpolation"),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.write"));
        overrides.put(
                method(blendShapeOps, "bakeExtendedInterpolation"),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.write"));
        final Class<?> bindingBatchOps = dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations.class;
        overrides.put(
                method(
                        bindingBatchOps,
                        "setInterpolations",
                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.class,
                        Map.class),
                Set.of("cubism.editor-model.art-mesh.parameter-interpolation.write"));
        return Map.copyOf(overrides);
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException(
                    "intercepted SDK method is missing: " + owner.getName() + '.' + name, missing);
        }
    }

    CubismEditorApiAvailabilityInterceptor(final Supplier<Optional<String>> activeVersion) {
        this(activeVersion, Set::of, activeVersion);
    }

    CubismEditorApiAvailabilityInterceptor(
            final Supplier<Optional<String>> activeVersion, final Supplier<Set<String>> admittedCapabilities) {
        this(activeVersion, admittedCapabilities, activeVersion);
    }

    /**
     * @param activeVersion the host-declared version used for all version restrictions
     * @param admittedCapabilities the capability ids the active session admitted;
     *     an empty set fails every gated surface closed
     * @param admittedGeneration contract provenance supplied by the session;
     *     it cannot substitute for the host version in SDK restrictions
     */
    CubismEditorApiAvailabilityInterceptor(
            final Supplier<Optional<String>> activeVersion,
            final Supplier<Set<String>> admittedCapabilities,
            final Supplier<Optional<String>> admittedGeneration) {
        this.activeVersion = Objects.requireNonNull(activeVersion, "activeVersion");
        this.admittedCapabilities = Objects.requireNonNull(admittedCapabilities, "admittedCapabilities");
        Objects.requireNonNull(admittedGeneration, "admittedGeneration");
    }

    @SuppressWarnings("deprecation") // Retains deprecated PhysicsEditorService interception for plugin compatibility
    CubismContextServices intercept(final CubismContextServices services) {
        Objects.requireNonNull(services, "services");
        return new CubismContextServices(
                wrap(services.cubismFacade(), dev.turboism.sdk.cubism.CubismFacade.class),
                wrap(
                        services.selectionQueryService(),
                        dev.turboism.sdk.cubism.service.query.SelectionQueryService.class),
                wrap(
                        services.modelHierarchyQueryService(),
                        dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService.class),
                wrap(
                        services.cubismReadCapabilityService(),
                        dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class),
                wrap(services.modelObjectService(), dev.turboism.sdk.cubism.model.ModelObjectService.class),
                wrap(services.physicsEditorService(), dev.turboism.sdk.cubism.physics.PhysicsEditorService.class),
                wrap(services.hostTableSurfaceService(), dev.turboism.sdk.ui.table.HostTableSurfaceService.class),
                wrap(services.hostPanelSurfaceService(), dev.turboism.sdk.ui.surface.HostPanelSurfaceService.class),
                wrap(
                        services.cubismClipMaskService(),
                        dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.class),
                wrap(services.editorCommandService(), dev.turboism.sdk.cubism.command.EditorCommandService.class),
                wrap(services.backupService(), dev.turboism.sdk.cubism.backup.EditorAutoBackupService.class));
    }

    <T> T wrapForTesting(final T value, final Class<T> sdkInterface) {
        return wrap(value, sdkInterface);
    }

    /**
     * Returns the delegate behind a proxy created by this interceptor family, or the input
     * unchanged. Used to compare the underlying service against {@code unavailable()} sentinels
     * without defeating version gating for callers.
     */
    static Object unwrap(final Object value) {
        if (value != null
                && Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Handler handler) {
            return handler.delegate;
        }
        return value;
    }

    private <T> T wrap(final T value, final Class<T> sdkInterface) {
        return sdkInterface.cast(wrapInterface(value, sdkInterface));
    }

    private Object wrapInterface(final Object value, final Class<?> sdkInterface) {
        // Deformers.all/find declare the base interface. Preserve this closed SDK union
        // before proxying, while keeping every subtype method behind the same guard.
        if (sdkInterface == dev.turboism.sdk.cubism.model.Deformer.class) {
            if (value instanceof dev.turboism.sdk.cubism.model.WarpDeformer)
                return wrapInterface(value, dev.turboism.sdk.cubism.model.WarpDeformer.class);
            if (value instanceof dev.turboism.sdk.cubism.model.RotationDeformer)
                return wrapInterface(value, dev.turboism.sdk.cubism.model.RotationDeformer.class);
        }
        if (value == null || !isInterceptableSdkInterface(sdkInterface)) {
            return value;
        }
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Handler handler
                && handler.owner == this) {
            return value;
        }
        if ((wrapCalls.incrementAndGet() & DRAIN_MASK) == 0) {
            drainCollectedDelegates();
        }
        final IdentityWeakReference lookup = new IdentityWeakReference(value, null);
        ConcurrentHashMap<Class<?>, WeakReference<Object>> byInterface = proxies.get(lookup);
        if (byInterface == null) {
            drainCollectedDelegates();
            final ConcurrentHashMap<Class<?>, WeakReference<Object>> fresh = new ConcurrentHashMap<>(2);
            final ConcurrentHashMap<Class<?>, WeakReference<Object>> raced =
                    proxies.putIfAbsent(new IdentityWeakReference(value, collectedDelegates), fresh);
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
                    sdkInterface.getClassLoader(), new Class<?>[] {sdkInterface}, new Handler(value, sdkInterface));
            holder[0] = created;
            return new WeakReference<>(created);
        });
        return holder[0];
    }

    private void drainCollectedDelegates() {
        for (Reference<?> collected; (collected = collectedDelegates.poll()) != null; ) {
            proxies.remove(collected);
        }
    }

    private static final class IdentityWeakReference extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakReference(final Object value, final ReferenceQueue<Object> queue) {
            super(value, queue);
            identityHash = System.identityHashCode(value);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) return true;
            final Object value = get();
            return value != null && other instanceof IdentityWeakReference reference && value == reference.get();
        }
    }

    private final class Handler implements InvocationHandler {
        private final CubismEditorApiAvailabilityInterceptor owner = CubismEditorApiAvailabilityInterceptor.this;
        private final Object delegate;
        private final Class<?> sdkInterface;
        private final ConcurrentHashMap<Method, MethodDispatch> dispatchTable;

        private Handler(final Object delegate, final Class<?> sdkInterface) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.sdkInterface = Objects.requireNonNull(sdkInterface, "sdkInterface");
            this.dispatchTable = METHOD_DISPATCH.get(sdkInterface);
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] arguments) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, arguments);
            }
            MethodDispatch dispatch = dispatchTable.get(method);
            if (dispatch == null) {
                dispatch = dispatchTable.computeIfAbsent(method, key -> computeDispatch(sdkInterface, key));
            }
            enforce(dispatch);
            final Object[] unwrapped = unwrapArguments(arguments);
            final Object result = dispatch.invoke(delegate, method, unwrapped);
            return wrapMethodResult(dispatch, method, arguments, result);
        }

        private Object wrapMethodResult(
                final MethodDispatch dispatch, final Method method, final Object[] arguments, final Object result) {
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
                case "toString" -> "CubismEditorApiProxy[" + sdkInterface.getName() + "]";
                default -> throw new IllegalStateException("Unexpected Object method: " + method);
            };
        }
    }

    private void enforce(final MethodDispatch dispatch) {
        final CubismEditorAvailabilityPolicy.Resolution resolution = dispatch.resolution;
        if (!resolution.restricted() && !dispatch.methodCapabilityRestricted) {
            return;
        }
        final Optional<String> current = Objects.requireNonNull(activeVersion.get(), "activeVersion.get()");
        final Set<String> capabilities =
                Objects.requireNonNull(admittedCapabilities.get(), "admittedCapabilities.get()");
        PolicySnapshot snapshot = policySnapshot;
        if (snapshot == null || !snapshot.matches(current, capabilities)) {
            snapshot = new PolicySnapshot(current, Set.copyOf(capabilities));
            policySnapshot = snapshot;
        }
        Boolean permitted = snapshot.verdicts.get(dispatch);
        if (permitted == null) {
            permitted = evaluatePermission(dispatch, snapshot.version, snapshot.capabilities);
            snapshot.verdicts.putIfAbsent(dispatch, permitted);
        }
        if (permitted) {
            return;
        }
        throw new CubismEditorApiUnavailableException(dispatch.apiId, current, resolution.supportedVersions());
    }

    private static boolean evaluatePermission(
            final MethodDispatch dispatch, final Optional<String> current, final Set<String> capabilities) {
        // Contract provenance never overrides exact versions, exclusions or
        // range boundaries declared for the host that is actually running.
        return capabilities.containsAll(dispatch.requiredCapabilities)
                && (!dispatch.textureWrite || capabilities.contains("cubism.editor-model.texture.write"))
                && (!dispatch.resolution.restricted()
                        || (current.isPresent() && dispatch.resolution.permits(current.orElseThrow())));
    }

    private static MethodDispatch computeDispatch(final Class<?> sdkInterface, final Method method) {
        final CubismEditorAvailabilityPolicy.Resolution resolution =
                CubismEditorAvailabilityResolver.resolve(sdkInterface, method);
        final Set<String> interfaceCapabilities = REQUIRED_CAPABILITIES.getOrDefault(sdkInterface, Set.of());
        final Set<String> methodOverride = METHOD_CAPABILITIES.get(method);
        final Set<String> requiredCapabilities = methodOverride != null ? methodOverride : interfaceCapabilities;
        final boolean methodCapabilityRestricted = methodOverride != null && !methodOverride.isEmpty();
        final boolean textureWrite = isTextureWrite(method);
        final int parameterCount = method.getParameterCount();
        final MethodHandle handle = unreflectOrNull(method, parameterCount);
        final boolean pluginServiceDirectory = PluginServiceDirectory.class.isAssignableFrom(sdkInterface)
                || PluginServiceDirectory.class.isAssignableFrom(method.getDeclaringClass());
        return new MethodDispatch(
                resolution,
                requiredCapabilities,
                methodCapabilityRestricted,
                textureWrite,
                apiId(method),
                handle,
                parameterCount,
                pluginServiceDirectory,
                pluginServiceDirectory && "find".equals(method.getName()),
                pluginServiceDirectory && "require".equals(method.getName()));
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

    private static final class MethodDispatch {
        private final CubismEditorAvailabilityPolicy.Resolution resolution;
        private final Set<String> requiredCapabilities;
        private final boolean methodCapabilityRestricted;
        private final boolean textureWrite;
        private final String apiId;
        private final MethodHandle handle;
        private final int parameterCount;
        private final boolean pluginServiceDirectory;
        private final boolean pluginServiceDirectoryFind;
        private final boolean pluginServiceDirectoryRequire;

        private MethodDispatch(
                final CubismEditorAvailabilityPolicy.Resolution resolution,
                final Set<String> requiredCapabilities,
                final boolean methodCapabilityRestricted,
                final boolean textureWrite,
                final String apiId,
                final MethodHandle handle,
                final int parameterCount,
                final boolean pluginServiceDirectory,
                final boolean pluginServiceDirectoryFind,
                final boolean pluginServiceDirectoryRequire) {
            this.resolution = resolution;
            this.requiredCapabilities = requiredCapabilities;
            this.methodCapabilityRestricted = methodCapabilityRestricted;
            this.textureWrite = textureWrite;
            this.apiId = apiId;
            this.handle = handle;
            this.parameterCount = parameterCount;
            this.pluginServiceDirectory = pluginServiceDirectory;
            this.pluginServiceDirectoryFind = pluginServiceDirectoryFind;
            this.pluginServiceDirectoryRequire = pluginServiceDirectoryRequire;
        }

        private Object invoke(final Object delegate, final Method method, final Object[] unwrapped) throws Throwable {
            if (handle != null) {
                if (parameterCount == 0) {
                    return handle.invokeExact(delegate);
                }
                return handle.invokeExact(delegate, unwrapped);
            }
            try {
                return method.invoke(delegate, unwrapped);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }
    }

    private static final class PolicySnapshot {
        private final Optional<String> version;
        private final Set<String> capabilities;
        private final ConcurrentHashMap<MethodDispatch, Boolean> verdicts = new ConcurrentHashMap<>();

        private PolicySnapshot(final Optional<String> version, final Set<String> capabilities) {
            this.version = version;
            this.capabilities = capabilities;
        }

        private boolean matches(final Optional<String> currentVersion, final Set<String> currentCapabilities) {
            return version.equals(currentVersion)
                    && (capabilities == currentCapabilities || capabilities.equals(currentCapabilities));
        }
    }

    private static boolean isTextureWrite(final Method method) {
        if (method.getDeclaringClass() != dev.turboism.sdk.cubism.model.ModelTextures.class) {
            return false;
        }
        return switch (method.getName()) {
            case "addModelImageGroup",
                    "removeModelImage",
                    "addTextureAtlas",
                    "removeTextureAtlas",
                    "resizeTextureAtlas",
                    "removeRawImage",
                    "appendTextureAtlasPages" -> true;
            default -> false;
        };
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
                && handler.owner == this) {
            return handler.delegate;
        }
        return value;
    }

    private static boolean isInterceptableSdkInterface(final Class<?> type) {
        return INTERCEPTABLE_SDK_INTERFACE.get(type);
    }

    private static boolean computeInterceptableSdkInterface(final Class<?> type) {
        if (!type.isInterface()) return false;
        final Package typePackage = type.getPackage();
        // Every SDK interface is part of the plugin object graph.  Unannotated
        // carriers (CubismModelAccess, Parts, Parameters, Drawables, ...) would
        // otherwise let annotated descendants escape exact-version enforcement.
        return (typePackage != null && typePackage.getName().startsWith("dev.turboism.sdk."))
                || hasTypeAvailability(type, new LinkedHashSet<>())
                || declaresAnnotatedMethod(type);
    }

    private static boolean declaresAnnotatedMethod(final Class<?> type) {
        for (Method method : type.getMethods()) {
            if (method.isAnnotationPresent(CubismEditor.class)) return true;
        }
        return false;
    }

    private static boolean hasTypeAvailability(final Class<?> type, final Set<Class<?>> visited) {
        if (!visited.add(type)) return false;
        if (type.isAnnotationPresent(CubismEditor.class)) return true;
        for (Class<?> parent : type.getInterfaces()) {
            if (hasTypeAvailability(parent, visited)) return true;
        }
        return false;
    }

    private static String apiId(final Method method) {
        final ArrayList<String> parameters = new ArrayList<>();
        for (Class<?> parameter : method.getParameterTypes()) parameters.add(parameter.getTypeName());
        return method.getDeclaringClass().getName() + "#" + method.getName() + "(" + String.join(",", parameters) + ")";
    }
}
