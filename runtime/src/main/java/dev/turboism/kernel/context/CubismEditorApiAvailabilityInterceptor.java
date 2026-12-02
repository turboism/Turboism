package dev.turboism.kernel.context;

import dev.turboism.compatibility.policy.CubismEditorAvailabilityPolicy;
import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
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
import java.util.function.Function;
import java.util.function.Supplier;

/** Applies exact Cubism Editor availability policy to one plugin's SDK object graph. */
final class CubismEditorApiAvailabilityInterceptor {

    private final Supplier<Optional<String>> activeVersion;
    private final Supplier<Set<String>> admittedCapabilities;
    // Both sides must be weak: a strongly cached proxy retains its delegate through Handler.
    private final ReferenceQueue<Object> collectedDelegates = new ReferenceQueue<>();
    private final Map<IdentityWeakReference, Map<Class<?>, WeakReference<Object>>> proxies = new LinkedHashMap<>();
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
        final Set<String> requiredCapabilities = REQUIRED_CAPABILITIES.getOrDefault(sdkInterface, Set.of());
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Handler handler
                && handler.owner == this) {
            return value;
        }
        synchronized (proxies) {
            for (Reference<?> collected; (collected = collectedDelegates.poll()) != null; ) {
                proxies.remove(collected);
            }
            final IdentityWeakReference lookup = new IdentityWeakReference(value, null);
            Map<Class<?>, WeakReference<Object>> byInterface = proxies.get(lookup);
            if (byInterface == null) {
                byInterface = new LinkedHashMap<>();
                proxies.put(new IdentityWeakReference(value, collectedDelegates), byInterface);
            }
            final WeakReference<Object> cached = byInterface.get(sdkInterface);
            final Object existing = cached == null ? null : cached.get();
            if (existing != null) return existing;
            final Object created = Proxy.newProxyInstance(
                    sdkInterface.getClassLoader(),
                    new Class<?>[] {sdkInterface},
                    new Handler(value, sdkInterface, requiredCapabilities));
            byInterface.put(sdkInterface, new WeakReference<>(created));
            return created;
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
        private final Set<String> requiredCapabilities;

        private Handler(final Object delegate, final Class<?> sdkInterface, final Set<String> requiredCapabilities) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.sdkInterface = Objects.requireNonNull(sdkInterface, "sdkInterface");
            this.requiredCapabilities = requiredCapabilities;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] arguments) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, arguments);
            }
            enforce(sdkInterface, method, METHOD_CAPABILITIES.getOrDefault(method, requiredCapabilities));
            final Object[] unwrapped = unwrapArguments(arguments);
            try {
                final Object result = method.invoke(delegate, unwrapped);
                return wrapMethodResult(method, arguments, result);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }

        private Object wrapMethodResult(final Method method, final Object[] arguments, final Object result) {
            if (arguments != null
                    && arguments.length == 1
                    && arguments[0] instanceof Class<?> serviceType
                    && (PluginServiceDirectory.class.isAssignableFrom(sdkInterface)
                            || PluginServiceDirectory.class.isAssignableFrom(method.getDeclaringClass()))) {
                if ("find".equals(method.getName()) && result instanceof Optional<?> optional) {
                    return optional.map(service -> wrapInterface(service, serviceType));
                }
                if ("require".equals(method.getName())) {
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

    private void enforce(final Class<?> sdkInterface, final Method method, final Set<String> requiredCapabilities) {
        final CubismEditorAvailabilityPolicy.Resolution resolution =
                CubismEditorAvailabilityResolver.resolve(sdkInterface, method);
        if (!resolution.restricted()) {
            return;
        }
        final Optional<String> current = Objects.requireNonNull(activeVersion.get(), "activeVersion.get()");
        final Set<String> capabilities =
                Objects.requireNonNull(admittedCapabilities.get(), "admittedCapabilities.get()");
        // Contract provenance never overrides exact versions, exclusions or
        // range boundaries declared for the host that is actually running.
        if (capabilities.containsAll(requiredCapabilities)
                && (!isTextureWrite(method) || capabilities.contains("cubism.editor-model.texture.write"))
                && current.isPresent()
                && resolution.permits(current.orElseThrow())) {
            return;
        }
        throw new CubismEditorApiUnavailableException(apiId(method), current, resolution.supportedVersions());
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
