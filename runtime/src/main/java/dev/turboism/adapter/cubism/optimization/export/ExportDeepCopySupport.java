package dev.turboism.adapter.cubism.optimization.export;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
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

    private static final String COPY_PARAM_CLASS = OptimizationPersistenceHostNames.COPY_PARAM_CLASS;
    private static final String COPY_PARAM_KIND_CLASS = OptimizationPersistenceHostNames.COPY_PARAM_KIND_CLASS;
    private static final String FUNCTION0_CLASS = "kotlin.jvm.functions.Function0";
    private static final String VERIFY_CONTEXT_CLASS = OptimizationPersistenceHostNames.VERIFY_CONTEXT_CLASS;
    private static final String EXTENDED_INTERPOLATION_CLASS =
            OptimizationPersistenceHostNames.EXTENDED_INTERPOLATION_CLASS;

    /** Copy-context kind whose copy result must carry freshly generated guids. */
    private static final String COPY_KIND_NEW_IDENTITIES = OptimizationPersistenceHostNames.COPY_KIND_NEW_IDENTITIES;

    /** Copy-context entry point that drives one copy and finishes its post-processing. */
    private static final String COPY_DRIVER = OptimizationPersistenceHostNames.COPY_DRIVER;

    private static final String DEEP_COPY = hostSymbol("randomPose.deepCopyMethod");
    private static final String VERIFY = "verify";
    private static final String SETUP = "setup";
    private static final String GET_TEXTURE_MANAGER = "getTextureManager";
    private static final String GET_TEXTURE_ATLASES = hostSymbol("textureManager.getTextureAtlases");
    private static final String PROGRESS_SETTER = OptimizationPersistenceHostNames.PROGRESS_SETTER;
    private static final String EXTENDED_INTERPOLATION_ENABLED =
            OptimizationPersistenceHostNames.EXTENDED_INTERPOLATION_ENABLED;
    private static final String EXTENDED_INTERPOLATION_SINGLETON =
            OptimizationPersistenceHostNames.EXTENDED_INTERPOLATION_SINGLETON;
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

    private static Object cloneThroughHostCopyEngine(final Object source) throws Exception {
        final Handles h = resolveHandles(source.getClass());
        final Object copyParam = HostHandleBinder.newInstance(h.newCopyParam, h.copyKind, KEEP_COPY_IDENTITIES);
        final Object clone = HostHandleBinder.invokeMethod(h.driveCopy, copyParam, copyFunction(h, source, copyParam));
        if (!h.modelClass.isInstance(clone)) {
            return null;
        }
        verifyThoroughly(h, clone);
        rebuildExtendedInterpolation(h, source, clone);
        restoreCleanAtlases(h, clone);
        return clone;
    }

    private static void verifyThoroughly(final Handles h, final Object clone) throws Exception {
        if (h.verify != null) {
            HostHandleBinder.invokeMethod(h.verify, clone, VERIFY_THOROUGHLY, null);
        }
    }

    /**
     * Runs the extended-interpolation rebuild the serialization path runs after its clone, because
     * that rebuild derives form structure the exporter reads. A model without extended
     * interpolation carries nothing to rebuild, so the pass is skipped there.
     */
    private static void rebuildExtendedInterpolation(final Handles h, final Object source, final Object clone)
            throws Exception {
        if (!RuntimeExportScope.needsExtendedInterpolationPass(source)) {
            return;
        }
        if (!h.hasExtendedInterpolation()) {
            throw new IllegalStateException("Turboism cannot rebuild extended interpolation for the export clone");
        }
        if (!(Boolean) HostHandleBinder.invokeMethod(h.extendedInterpolationEnabled, h.extendedInterpolation)) {
            return;
        }
        HostHandleBinder.invokeMethod(h.extendedInterpolationRebuild, h.extendedInterpolation, clone);
        if (h.setup != null) {
            HostHandleBinder.invokeMethod(h.setup, clone);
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
            final Object manager = HostHandleBinder.invokeMethod(h.getTextureManager, clone);
            if (manager == null) {
                return;
            }
            final Object atlases = HostHandleBinder.invokeMethod(h.textureAtlases, manager);
            if (atlases instanceof List<?> list) {
                for (final Object atlas : list) {
                    RuntimeExportScope.restoreCleanAtlasState(atlas);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void restoreProgress(final Object progress, final boolean state) throws Exception {
        if (progress == null) {
            return;
        }
        final Method setter = HostHandleBinder.open(
                HostHandleBinder.publicMethod(progress.getClass(), PROGRESS_SETTER, boolean.class));
        HostHandleBinder.invokeMethod(setter, progress, state);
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
            case FUNCTION0_INVOKE -> HostHandleBinder.invokeMethod(h.deepCopy, source, copyParam);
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
        private final Constructor<?> newCopyParam;
        private final Object copyKind;
        private final Class<?> function0Class;
        private final Method driveCopy;
        private final Method deepCopy;
        private final Method verify;
        private final Method setup;
        private final Method getTextureManager;
        private final Method textureAtlases;
        private final Object extendedInterpolation;
        private final Method extendedInterpolationEnabled;
        private final Method extendedInterpolationRebuild;

        Handles(final Class<?> modelClass) {
            this.modelClass = modelClass;
            try {
                final ClassLoader loader = modelClass.getClassLoader();
                final Class<?> copyParamClass = load(COPY_PARAM_CLASS, loader);
                final Class<?> copyKindClass = load(COPY_PARAM_KIND_CLASS, loader);
                this.function0Class = load(FUNCTION0_CLASS, loader);
                this.newCopyParam = HostHandleBinder.publicConstructor(copyParamClass, copyKindClass, boolean.class);
                this.copyKind = HostHandleBinder.open(
                                HostHandleBinder.publicField(copyKindClass, COPY_KIND_NEW_IDENTITIES))
                        .get(null);
                this.driveCopy = HostHandleBinder.open(
                        HostHandleBinder.publicMethod(copyParamClass, COPY_DRIVER, function0Class));
                this.deepCopy =
                        HostHandleBinder.open(HostHandleBinder.publicMethod(modelClass, DEEP_COPY, copyParamClass));
                this.verify = verify(optionalClass(VERIFY_CONTEXT_CLASS, loader), modelClass);
                this.setup = optionalMethod(modelClass, SETUP);
                this.getTextureManager = optionalMethod(modelClass, GET_TEXTURE_MANAGER);
                this.textureAtlases = textureAtlases(this.getTextureManager);
                final Class<?> extendedInterpolationClass = optionalClass(EXTENDED_INTERPOLATION_CLASS, loader);
                this.extendedInterpolation = extendedInterpolationClass == null
                        ? null
                        : HostHandleBinder.open(HostHandleBinder.publicField(
                                        extendedInterpolationClass, EXTENDED_INTERPOLATION_SINGLETON))
                                .get(null);
                this.extendedInterpolationEnabled = extendedInterpolationClass == null
                        ? null
                        : HostHandleBinder.open(HostHandleBinder.publicMethod(
                                extendedInterpolationClass, EXTENDED_INTERPOLATION_ENABLED));
                this.extendedInterpolationRebuild = extendedInterpolationClass == null
                        ? null
                        : HostHandleBinder.open(HostHandleBinder.publicMethod(
                                extendedInterpolationClass, EXTENDED_INTERPOLATION_ENABLED, modelClass));
            } catch (ReflectiveOperationException refusal) {
                throw new IllegalStateException("Turboism cannot reach the host export copy engine", refusal);
            }
        }

        private boolean hasExtendedInterpolation() {
            return extendedInterpolation != null
                    && extendedInterpolationEnabled != null
                    && extendedInterpolationRebuild != null;
        }

        private static Method textureAtlases(final Method getTextureManager) {
            if (getTextureManager == null) {
                return null;
            }
            try {
                return HostHandleBinder.open(
                        HostHandleBinder.publicMethod(getTextureManager.getReturnType(), GET_TEXTURE_ATLASES));
            } catch (NoSuchMethodException | SecurityException absent) {
                return null;
            }
        }

        private static Method verify(final Class<?> verifyContext, final Class<?> modelClass) {
            if (verifyContext == null) {
                return null;
            }
            return optionalMethod(modelClass, VERIFY, boolean.class, verifyContext);
        }

        private static Method optionalMethod(final Class<?> owner, final String name, final Class<?>... parameters) {
            try {
                return HostHandleBinder.open(HostHandleBinder.publicMethod(owner, name, parameters));
            } catch (NoSuchMethodException | SecurityException absent) {
                return null;
            }
        }

        private static Class<?> optionalClass(final String internalName, final ClassLoader loader) {
            try {
                return HostClassCache.load(loader, internalName, true);
            } catch (ClassNotFoundException absent) {
                return null;
            }
        }

        private static Class<?> load(final String name, final ClassLoader loader) throws ClassNotFoundException {
            return HostClassCache.load(loader, name, true);
        }
    }
}
