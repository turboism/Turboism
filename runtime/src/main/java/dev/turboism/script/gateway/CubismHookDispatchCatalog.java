package dev.turboism.script.gateway;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Declarative gateway dispatch contract for all {@link dev.turboism.sdk.cubism.CubismPlugin} hook
 * interfaces.
 *
 * <p>Classifies every declared hook method across the 8 {@code *Hooks} interfaces into:
 * <ul>
 *   <li>{@link DispatchMode#SYNC_TRANSFORM}: 13 non-{@code void} {@code before*} value-rewriting
 *       hooks that execute synchronously and decode the returned wire value.</li>
 *   <li>{@link DispatchMode#SYNC_VOID}: 13 synchronous {@code void} lifecycle and pre-operation
 *       hooks that must finish before host startup, file operations, semantic operations, or
 *       editor shutdown proceed.</li>
 *   <li>{@link DispatchMode#ASYNC_OBSERVE}: 46 one-way asynchronous observation {@code void}
 *       hooks dispatched with slow-delivery and failure telemetry metadata.</li>
 * </ul>
 */
public final class CubismHookDispatchCatalog {

    /** Dispatch mode assigned to a {@link dev.turboism.sdk.cubism.CubismPlugin} hook method. */
    public enum DispatchMode {
        /** Synchronous non-{@code void} {@code before*} transform hook with wire return decoding. */
        SYNC_TRANSFORM,
        /** Synchronous {@code void} pre-operation or editor lifecycle hook. */
        SYNC_VOID,
        /** One-way asynchronous observation {@code void} hook with telemetry reporting. */
        ASYNC_OBSERVE
    }

    /**
     * Canonical identifier for a hook method declared on one of the {@code *Hooks} interfaces.
     *
     * @param declaringInterface the {@code *Hooks} interface declaring the method
     * @param methodName the Java method name
     */
    public record HookMethodKey(Class<?> declaringInterface, String methodName) {
        /**
         * Validates that both the declaring hook interface and method name are non-null.
         *
         * @param declaringInterface the {@code *Hooks} interface declaring the method
         * @param methodName the Java method name
         */
        public HookMethodKey {
            Objects.requireNonNull(declaringInterface, "declaringInterface");
            Objects.requireNonNull(methodName, "methodName");
        }
    }

    /**
     * Precomputed dispatch metadata for one declared {@link dev.turboism.sdk.cubism.CubismPlugin}
     * hook method.
     *
     * @param mode authoritative dispatch mode for the hook method
     * @param synchronousVoid {@code true} when the method is one of the 13 synchronous {@code void} hooks
     * @param diagnosticName preformatted {@code <DeclaringInterfaceSimpleName>#<methodName>} identifier
     */
    public record HookDispatchMetadata(DispatchMode mode, boolean synchronousVoid, String diagnosticName) {
        /**
         * Validates that the dispatch mode and diagnostic identifier are non-null.
         *
         * @param mode authoritative dispatch mode for the hook method
         * @param synchronousVoid {@code true} when the method is one of the 13 synchronous {@code void} hooks
         * @param diagnosticName preformatted {@code <DeclaringInterfaceSimpleName>#<methodName>} identifier
         */
        public HookDispatchMetadata {
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(diagnosticName, "diagnosticName");
        }
    }

    private static final Set<Class<?>> HOOK_INTERFACES = resolveHookInterfaces();

    private static final Set<HookMethodKey> SYNCHRONOUS_VOID_HOOKS = resolveSynchronousVoidHooks();

    private static final Map<Method, HookDispatchMetadata> METHOD_METADATA = buildMethodMetadata();

    private static Set<Class<?>> resolveHookInterfaces() {
        final LinkedHashSet<Class<?>> interfaces = new LinkedHashSet<>();
        for (final Class<?> iface : CubismPlugin.class.getInterfaces()) {
            if (iface != TurboismPlugin.class) {
                interfaces.add(iface);
            }
        }
        return Set.copyOf(interfaces);
    }

    private static Set<HookMethodKey> resolveSynchronousVoidHooks() {
        final Class<?> editorLifecycleHooks = requireHookInterface("EditorLifecycleHooks");
        final Class<?> modelFileHooks = requireHookInterface("ModelFileHooks");
        final Class<?> animationFileHooks = requireHookInterface("AnimationFileHooks");
        final Class<?> semanticOperationHooks = requireHookInterface("SemanticOperationHooks");
        return Set.of(
                new HookMethodKey(editorLifecycleHooks, "beforeEditorStartup"),
                new HookMethodKey(editorLifecycleHooks, "beforeEditorExit"),
                new HookMethodKey(editorLifecycleHooks, "onEditorExiting"),
                new HookMethodKey(editorLifecycleHooks, "afterEditorExit"),
                new HookMethodKey(modelFileHooks, "beforeCreateModel"),
                new HookMethodKey(modelFileHooks, "beforeOpenModel"),
                new HookMethodKey(modelFileHooks, "beforeSaveModel"),
                new HookMethodKey(modelFileHooks, "beforeCloseModel"),
                new HookMethodKey(animationFileHooks, "beforeCreateAnimation"),
                new HookMethodKey(animationFileHooks, "beforeOpenAnimation"),
                new HookMethodKey(animationFileHooks, "beforeSaveAnimation"),
                new HookMethodKey(animationFileHooks, "beforeCloseAnimation"),
                new HookMethodKey(semanticOperationHooks, "beforeCubismOperation"));
    }

    private static Map<Method, HookDispatchMetadata> buildMethodMetadata() {
        final Map<Method, HookDispatchMetadata> metadata = new HashMap<>(128);
        for (final Class<?> iface : HOOK_INTERFACES) {
            final String simpleName = iface.getSimpleName();
            for (final Method method : HostHandleBinder.declaredMethods(iface)) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                final Class<?> returnType = method.getReturnType();
                final boolean isVoid = returnType == void.class || returnType == Void.class;
                final boolean syncVoid =
                        isVoid && SYNCHRONOUS_VOID_HOOKS.contains(new HookMethodKey(iface, method.getName()));
                final DispatchMode mode = !isVoid
                        ? DispatchMode.SYNC_TRANSFORM
                        : (syncVoid ? DispatchMode.SYNC_VOID : DispatchMode.ASYNC_OBSERVE);
                final String diagnosticName = simpleName + "#" + method.getName();
                metadata.put(method, new HookDispatchMetadata(mode, syncVoid, diagnosticName));
            }
        }
        return Map.copyOf(metadata);
    }

    private static Class<?> requireHookInterface(final String simpleName) {
        for (final Class<?> iface : HOOK_INTERFACES) {
            if (iface.getSimpleName().equals(simpleName)) {
                return iface;
            }
        }
        throw new IllegalStateException("Missing expected CubismPlugin hook interface: " + simpleName);
    }

    private CubismHookDispatchCatalog() {}

    /**
     * Returns the immutable set of all 8 {@code *Hooks} interfaces inherited by
     * {@link dev.turboism.sdk.cubism.CubismPlugin}.
     *
     * @return immutable set of hook interface classes
     */
    public static Set<Class<?>> hookInterfaces() {
        return HOOK_INTERFACES;
    }

    /**
     * Returns the authoritative immutable set of all 13 synchronous {@code void} hook methods.
     *
     * @return immutable set of synchronous {@code void} hook keys
     */
    public static Set<HookMethodKey> synchronousVoidHooks() {
        return SYNCHRONOUS_VOID_HOOKS;
    }

    /**
     * Returns the precomputed dispatch metadata for a declared {@link dev.turboism.sdk.cubism.CubismPlugin}
     * hook method without allocating temporary keys or strings.
     *
     * @param method hook interface method, may be {@code null}
     * @return precomputed {@link HookDispatchMetadata}, or {@code null} when {@code method} is not
     *     declared on one of the 8 {@code *Hooks} interfaces
     */
    public static HookDispatchMetadata metadata(final Method method) {
        return method == null ? null : METHOD_METADATA.get(method);
    }

    /**
     * Reports whether {@code method} is one of the 13 declared synchronous {@code void} hooks.
     *
     * @param method hook interface method, may be {@code null}
     * @return {@code true} when {@code method} must dispatch synchronously despite returning {@code void}
     */
    public static boolean isSynchronousVoidHook(final Method method) {
        if (method == null) {
            return false;
        }
        final HookDispatchMetadata entry = METHOD_METADATA.get(method);
        return entry != null && entry.synchronousVoid();
    }

    /**
     * Classifies a declared {@link dev.turboism.sdk.cubism.CubismPlugin} hook method into its
     * authoritative {@link DispatchMode}.
     *
     * @param method hook method declared on one of the 8 {@code *Hooks} interfaces
     * @return assigned {@link DispatchMode}
     * @throws IllegalArgumentException if {@code method} is not declared on a known hook interface
     */
    public static DispatchMode classify(final Method method) {
        Objects.requireNonNull(method, "method");
        final HookDispatchMetadata entry = METHOD_METADATA.get(method);
        if (entry == null) {
            throw new IllegalArgumentException("Method is not declared on a CubismPlugin hook interface: " + method);
        }
        return entry.mode();
    }

    /**
     * Returns the normalized diagnostic identifier ({@code <DeclaringInterfaceSimpleName>#<methodName>})
     * used for asynchronous callback slow-delivery and failure telemetry.
     *
     * @param method hook interface method
     * @return normalized diagnostic identifier
     */
    public static String diagnosticName(final Method method) {
        Objects.requireNonNull(method, "method");
        final HookDispatchMetadata entry = METHOD_METADATA.get(method);
        if (entry != null) {
            return entry.diagnosticName();
        }
        return method.getDeclaringClass().getSimpleName() + "#" + method.getName();
    }
}
