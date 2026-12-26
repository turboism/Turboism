package dev.turboism.script.gateway;

import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import java.lang.reflect.Method;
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

    @SuppressWarnings("deprecation") // References legacy *Hooks interfaces for gateway dispatch classification
    private static final Set<Class<?>> HOOK_INTERFACES = Set.of(
            EditorLifecycleHooks.class,
            ModelFileHooks.class,
            AnimationFileHooks.class,
            SemanticOperationHooks.class,
            ParameterHooks.class,
            PartHooks.class,
            DrawableHooks.class,
            DeformerHooks.class);

    @SuppressWarnings("deprecation") // References legacy *Hooks interfaces for gateway dispatch classification
    private static final Set<HookMethodKey> SYNCHRONOUS_VOID_HOOKS = Set.of(
            new HookMethodKey(EditorLifecycleHooks.class, "beforeEditorStartup"),
            new HookMethodKey(EditorLifecycleHooks.class, "beforeEditorExit"),
            new HookMethodKey(EditorLifecycleHooks.class, "onEditorExiting"),
            new HookMethodKey(EditorLifecycleHooks.class, "afterEditorExit"),
            new HookMethodKey(ModelFileHooks.class, "beforeCreateModel"),
            new HookMethodKey(ModelFileHooks.class, "beforeOpenModel"),
            new HookMethodKey(ModelFileHooks.class, "beforeSaveModel"),
            new HookMethodKey(ModelFileHooks.class, "beforeCloseModel"),
            new HookMethodKey(AnimationFileHooks.class, "beforeCreateAnimation"),
            new HookMethodKey(AnimationFileHooks.class, "beforeOpenAnimation"),
            new HookMethodKey(AnimationFileHooks.class, "beforeSaveAnimation"),
            new HookMethodKey(AnimationFileHooks.class, "beforeCloseAnimation"),
            new HookMethodKey(SemanticOperationHooks.class, "beforeCubismOperation"));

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
