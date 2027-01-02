package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

/**
 * MethodHandle-backed fallback implementation of {@link KeyformOps}.
 */
public final class EditSubtreeFallbackKeyformOps implements KeyformOps {

    private static final String TABLE = "edit-subtree-keyform";
    private static final String FALLBACK_FAILURE_MESSAGE = "Fallback KeyformOps invocation failed";

    /**
     * Executes {@code tryCreate}.
     * @param loader loader
     * @return result
     */
    public static KeyformOps tryCreate(final ClassLoader loader) {
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
            final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
            final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
            final MethodType objBinary = MethodType.methodType(Object.class, Object.class, Object.class);
            final MethodHandle gridBindings = binder.virtual("gridBindings", objUnary);
            final MethodHandle gridKeyforms = binder.virtual("gridKeyforms", objUnary);
            final MethodHandle bindGuid = binder.virtual("bindGuid", objUnary);
            final MethodHandle bindParam = binder.virtual("bindParam", objUnary);
            final MethodHandle bindKeys = binder.virtual("bindKeys", objUnary);
            final MethodHandle srcRepeat = binder.virtual("srcRepeat", boolUnary);
            final MethodHandle srcMin = binder.virtual("srcMin", floatUnary);
            final MethodHandle srcMax = binder.virtual("srcMax", floatUnary);
            final MethodHandle srcSnap = binder.virtual("srcSnap", floatUnary);
            final MethodHandle setGet = binder.virtual("setGet", objBinary);
            final MethodHandle paramVal = binder.virtual("paramVal", floatUnary);
            return new EditSubtreeFallbackKeyformOps(
                    gridBindings,
                    gridKeyforms,
                    bindGuid,
                    bindParam,
                    bindKeys,
                    srcRepeat,
                    srcMin,
                    srcMax,
                    srcSnap,
                    setGet,
                    paramVal);
        } catch (final Throwable unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            return null;
        }
    }

    private final MethodHandle gridBindings;
    private final MethodHandle gridKeyforms;
    private final MethodHandle bindGuid;
    private final MethodHandle bindParam;
    private final MethodHandle bindKeys;
    private final MethodHandle srcRepeat;
    private final MethodHandle srcMin;
    private final MethodHandle srcMax;
    private final MethodHandle srcSnap;
    private final MethodHandle setGet;
    private final MethodHandle paramVal;

    private EditSubtreeFallbackKeyformOps(
            final MethodHandle gridBindings,
            final MethodHandle gridKeyforms,
            final MethodHandle bindGuid,
            final MethodHandle bindParam,
            final MethodHandle bindKeys,
            final MethodHandle srcRepeat,
            final MethodHandle srcMin,
            final MethodHandle srcMax,
            final MethodHandle srcSnap,
            final MethodHandle setGet,
            final MethodHandle paramVal) {
        this.gridBindings = gridBindings;
        this.gridKeyforms = gridKeyforms;
        this.bindGuid = bindGuid;
        this.bindParam = bindParam;
        this.bindKeys = bindKeys;
        this.srcRepeat = srcRepeat;
        this.srcMin = srcMin;
        this.srcMax = srcMax;
        this.srcSnap = srcSnap;
        this.setGet = setGet;
        this.paramVal = paramVal;
    }

    @Override
    public List<?> gridGetKeyformBindings(final Object grid) {
        try {
            return (List<?>) (Object) gridBindings.invokeExact(grid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public List<?> gridGetKeyformsOnGrid(final Object grid) {
        try {
            return (List<?>) (Object) gridKeyforms.invokeExact(grid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public Object bindingGetParameterGuid(final Object binding) {
        try {
            return (Object) bindGuid.invokeExact(binding);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public Object bindingGetParameter(final Object binding) {
        try {
            return (Object) bindParam.invokeExact(binding);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public List<?> bindingGetKeys(final Object binding) {
        try {
            return (List<?>) (Object) bindKeys.invokeExact(binding);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public boolean paramSourceIsRepeat(final Object paramSource) {
        try {
            return (boolean) srcRepeat.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public float paramSourceGetRangeMin(final Object paramSource) {
        try {
            return (float) srcMin.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public float paramSourceGetRangeMax(final Object paramSource) {
        try {
            return (float) srcMax.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public float paramSourceGetSnapEpsilon(final Object paramSource) {
        try {
            return (float) srcSnap.invokeExact(paramSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public Object paramSetGet(final Object paramSet, final Object paramGuid) {
        try {
            return (Object) setGet.invokeExact(paramSet, paramGuid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    @Override
    public float paramGetValue(final Object param) {
        try {
            return (float) paramVal.invokeExact(param);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw fail(failure);
        }
    }

    private static RuntimeException fail(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException(FALLBACK_FAILURE_MESSAGE, failure);
    }
}
