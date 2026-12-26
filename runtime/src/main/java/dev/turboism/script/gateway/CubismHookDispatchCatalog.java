package dev.turboism.script.gateway;

import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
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

    private static final Set<Class<?>> HOOK_INTERFACES = resolveHookInterfaces();

    private static final Set<HookMethodKey> SYNCHRONOUS_VOID_HOOKS = resolveSynchronousVoidHooks();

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
     * Reports whether {@code method} is one of the 13 declared synchronous {@code void} hooks.
     *
     * @param method hook interface method, may be {@code null}
     * @return {@code true} when {@code method} must dispatch synchronously despite returning {@code void}
     */
    public static boolean isSynchronousVoidHook(final Method method) {
        if (method == null) {
            return false;
        }
        return SYNCHRONOUS_VOID_HOOKS.contains(new HookMethodKey(method.getDeclaringClass(), method.getName()));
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
        final Class<?> declaring = method.getDeclaringClass();
        if (!HOOK_INTERFACES.contains(declaring)) {
            throw new IllegalArgumentException("Method is not declared on a CubismPlugin hook interface: " + method);
        }
        final Class<?> returnType = method.getReturnType();
        if (returnType != void.class && returnType != Void.class) {
            return DispatchMode.SYNC_TRANSFORM;
        }
        return isSynchronousVoidHook(method) ? DispatchMode.SYNC_VOID : DispatchMode.ASYNC_OBSERVE;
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
        return method.getDeclaringClass().getSimpleName() + "#" + method.getName();
    }
}
