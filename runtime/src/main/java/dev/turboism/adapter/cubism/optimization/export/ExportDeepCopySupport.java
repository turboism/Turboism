package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * Produces the export clone of one model through the host copy engine instead of a serialization
 * round trip, and refuses the fast clone whenever the host copy engine cannot deliver one.
 *
 * <p>The host serializer clones a model by writing it to an XML document and reading it back. That
 * round trip costs far more than the copy the host performs for its own in-memory edits, and the
 * host exposes that copy through {@code CModelSource.deepCopy}. This support class reproduces the
 * host copy exactly: build the host copy context, let the context drive
 * {@code CModelSource.deepCopy}, and then apply the same post-clone steps the serialization path
 * applies — reference verification, the extended-interpolation rebuild, and clean atlas state.</p>
 *
 * <p>A fast clone is only acceptable when it is indistinguishable from the serialized clone for
 * every model. Some models make the host copy engine throw while it rebuilds its parameter bindings,
 * so every failure of the copy engine returns {@code null} and lets the caller run the serialization
 * path. The caller therefore never trades correctness for speed: it either receives a verified
 * clone or the untouched fallback.</p>
 *
 * <p>All host types resolve through the class loader of the model being cloned, never through the
 * runtime's own loader, so the support works for every reviewed host release and for host classes
 * the agent never links against.</p>
 */
public final class ExportDeepCopySupport {

    private static final String TABLE = "export-deep-copy";
    private static final String FUNCTION0_INVOKE = "invoke";
    private static final String FUNCTION0_ARITY = "getArity";
    private static final String OBJECT_HASH_CODE = "hashCode";
    private static final String OBJECT_EQUALS = "equals";
    private static final String OBJECT_TO_STRING = "toString";
    private static final String PROXY_DESCRIPTION = "turboism-export-deep-copy";
    private static final boolean VERIFY_THOROUGHLY = true;

    /** The host copy driver must generate fresh guids, so the export clone never aliases the source. */
    private static final boolean KEEP_COPY_IDENTITIES = false;

    private static final int FUNCTION0_ARITY_VALUE = 0;

    private static final ReflectCaches.PerClassCache<MethodHandle> PROGRESS_SETTERS =
            ReflectCaches.perClass(progressClass -> {
                try {
                    return HostTableHandleBinder.forLoader(TABLE, progressClass.getClassLoader())
                            .virtual(
                                    progressClass,
                                    "progress.setEnabled",
                                    MethodType.methodType(void.class, Object.class, boolean.class));
                } catch (final HostHandles.HostMemberRefused refusal) {
                    throw new IllegalStateException("Turboism cannot reach host export progress setter", refusal);
                }
            });

    private static volatile Handles handles;

    private ExportDeepCopySupport() {}

    /**
     * Clones {@code source} through the host copy engine and restores the host progress state.
     *
     * @param source model to clone
     * @param progress host export progress handle, nullable
     * @param progressFlag progress-enabled state the export held before the clone started
     * @return the verified clone, or {@code null} when the caller must run the serialization path
     */
    public static Object tryDeepCopyClone(final Object source, final Object progress, final int progressFlag) {
        if (source == null) {
            return null;
        }
        try {
            final Object clone = cloneThroughHostCopyEngine(source);
            if (clone == null) {
                return null;
            }
            restoreProgress(progress, progressFlag != 0);
            return clone;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Object cloneThroughHostCopyEngine(final Object source) throws Throwable {
        final Handles h = resolveHandles(source.getClass());
        final Object copyParam = h.newCopyParam.invokeExact(h.copyKind, KEEP_COPY_IDENTITIES);
        final Object clone = h.driveCopy.invokeExact(copyParam, copyFunction(h, source, copyParam));
        if (!h.modelClass.isInstance(clone)) {
            return null;
        }
        verifyThoroughly(h, clone);
        rebuildExtendedInterpolation(h, source, clone);
        restoreCleanAtlases(h, clone);
        return clone;
    }

    private static void verifyThoroughly(final Handles h, final Object clone) throws Throwable {
        if (h.verify != null) {
            h.verify.invokeExact(clone, VERIFY_THOROUGHLY, (Object) null);
        }
    }

    /**
     * Runs the extended-interpolation rebuild the serialization path runs after its clone, because
     * that rebuild derives form structure the exporter reads. A model without extended
     * interpolation carries nothing to rebuild, so the pass is skipped there.
     */
    private static void rebuildExtendedInterpolation(final Handles h, final Object source, final Object clone)
            throws Throwable {
        if (!RuntimeExportScope.needsExtendedInterpolationPass(source)) {
            return;
        }
        if (!h.hasExtendedInterpolation()) {
            throw new IllegalStateException("Turboism cannot rebuild extended interpolation for the export clone");
        }
        if (!(boolean) h.extendedInterpolationEnabled.invokeExact(h.extendedInterpolation)) {
            return;
        }
        h.extendedInterpolationRebuild.invokeExact(h.extendedInterpolation, clone);
        if (h.setup != null) {
            h.setup.invokeExact(clone);
        }
        verifyThoroughly(h, clone);
    }

    /**
     * Copies the clean atlas state the export scope captured onto the clone, so an unchanged atlas
     * page keeps its cache instead of being rebuilt.
     */
    private static void restoreCleanAtlases(final Handles h, final Object clone) {
        if (h.textureAtlases == null) {
            return;
        }
        try {
            final Object manager = h.getTextureManager.invokeExact(clone);
            if (manager == null) {
                return;
            }
            final Object atlases = h.textureAtlases.invokeExact(manager);
            if (atlases instanceof List<?> list) {
                for (final Object atlas : list) {
                    RuntimeExportScope.restoreCleanAtlasState(atlas);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void restoreProgress(final Object progress, final boolean state) throws Throwable {
        if (progress == null) {
            return;
        }
        PROGRESS_SETTERS.get(progress.getClass()).invokeExact(progress, state);
    }

    /**
     * Builds the host copy callback. The host copy driver accepts a Kotlin {@code Function0}, so the
     * callback is a proxy over the host's own interface and never a runtime-owned Kotlin type.
     */
    private static Object copyFunction(final Handles h, final Object source, final Object copyParam) {
        return Proxy.newProxyInstance(
                h.function0Class.getClassLoader(),
                new Class<?>[] {h.function0Class},
                copyCallback(h, source, copyParam));
    }

    private static InvocationHandler copyCallback(final Handles h, final Object source, final Object copyParam) {
        return (proxy, method, args) -> switch (method.getName()) {
            case FUNCTION0_INVOKE -> h.deepCopy.invokeExact(source, copyParam);
            case FUNCTION0_ARITY -> FUNCTION0_ARITY_VALUE;
            case OBJECT_HASH_CODE -> System.identityHashCode(proxy);
            case OBJECT_EQUALS -> args != null && args.length == 1 && referenceEquals(proxy, args[0]);
            case OBJECT_TO_STRING -> PROXY_DESCRIPTION;
            default -> defaultValue(method.getReturnType());
        };
    }

    /** Answers proxy identity, because a copy callback has no value semantics. */
    private static boolean referenceEquals(final Object left, final Object right) {
        return left == right;
    }

    /** Answers the Kotlin default accessors of the callback interface, which the driver never reads. */
    private static Object defaultValue(final Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return (char) 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == double.class) {
            return 0.0d;
        }
        return 0;
    }

    private static Handles resolveHandles(final Class<?> modelClass) {
        Handles cached = handles;
        if (cached != null && cached.modelClass == modelClass) {
            return cached;
        }
        synchronized (ExportDeepCopySupport.class) {
            cached = handles;
            if (cached != null && cached.modelClass == modelClass) {
                return cached;
            }
            cached = new Handles(modelClass);
            handles = cached;
            return cached;
        }
    }

    /** Host members the fast clone needs, resolved through the model's own class loader. */
    private static final class Handles {
        private final Class<?> modelClass;
        private final MethodHandle newCopyParam;
        private final Object copyKind;
        private final Class<?> function0Class;
        private final MethodHandle driveCopy;
        private final MethodHandle deepCopy;
        private final MethodHandle verify;
        private final MethodHandle setup;
        private final MethodHandle getTextureManager;
        private final MethodHandle textureAtlases;
        private final Object extendedInterpolation;
        private final MethodHandle extendedInterpolationEnabled;
        private final MethodHandle extendedInterpolationRebuild;

        Handles(final Class<?> modelClass) {
            this.modelClass = modelClass;
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(TABLE, modelClass.getClassLoader());
                this.function0Class = binder.loadClass("function0");
                this.newCopyParam = binder.construct(
                        "copyParam.ctor", MethodType.methodType(Object.class, Object.class, boolean.class));
                this.copyKind = binder.getter("copyKind.newIdentities", MethodType.methodType(Object.class))
                        .invokeExact();
                this.driveCopy = binder.virtual(
                        "copyParam.driveCopy", MethodType.methodType(Object.class, Object.class, Object.class));
                this.deepCopy = binder.virtual(
                        modelClass,
                        "modelSource.deepCopy",
                        MethodType.methodType(Object.class, Object.class, Object.class));
                this.verify = binder.optionalVirtual(
                        modelClass,
                        "modelSource.verify",
                        MethodType.methodType(void.class, Object.class, boolean.class, Object.class));
                this.setup = binder.optionalVirtual(
                        modelClass, "modelSource.setup", MethodType.methodType(void.class, Object.class));
                this.getTextureManager = binder.optionalVirtual(
                        modelClass, "modelSource.getTextureManager", MethodType.methodType(Object.class, Object.class));
                this.textureAtlases = this.getTextureManager == null
                        ? null
                        : binder.optionalVirtual(
                                "textureManager.getTextureAtlases", MethodType.methodType(Object.class, Object.class));

                final MethodHandle extSingletonGetter =
                        binder.optionalGetter("extendedInterpolation.singleton", MethodType.methodType(Object.class));
                this.extendedInterpolation = extSingletonGetter == null ? null : extSingletonGetter.invokeExact();
                this.extendedInterpolationEnabled = this.extendedInterpolation == null
                        ? null
                        : binder.optionalVirtual(
                                "extendedInterpolation.enabled", MethodType.methodType(boolean.class, Object.class));
                this.extendedInterpolationRebuild = this.extendedInterpolation == null
                        ? null
                        : binder.optionalVirtual(
                                "extendedInterpolation.rebuild",
                                MethodType.methodType(void.class, Object.class, Object.class));
            } catch (Throwable refusal) {
                FatalErrors.rethrowIfFatal(refusal);
                throw new IllegalStateException("Turboism cannot reach the host export copy engine", refusal);
            }
        }

        private boolean hasExtendedInterpolation() {
            return extendedInterpolation != null
                    && extendedInterpolationEnabled != null
                    && extendedInterpolationRebuild != null;
        }
    }
}
