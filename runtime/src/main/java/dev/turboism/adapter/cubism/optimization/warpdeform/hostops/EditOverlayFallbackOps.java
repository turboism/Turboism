package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;

/**
 * MethodHandle-backed fallback implementation of {@link OverlayOps}.
 */
public final class EditOverlayFallbackOps implements OverlayOps {

    private static final String FALLBACK_FAILURE_MESSAGE = "Fallback OverlayOps invocation failed";

    private final EditOverlayDrawHandles dh;

    /**
     * Creates a {@code EditOverlayFallbackOps} instance.
     * @param dh dh
     */
    public EditOverlayFallbackOps(final EditOverlayDrawHandles dh) {
        this.dh = dh;
    }

    @Override
    public Object entityGetTransform(final Object entity) {
        return invokeObj(dh.entityGetTransform(), entity);
    }

    @Override
    public Object transformGetPosition(final Object transform) {
        return invokeObj(dh.transformGetPosition(), transform);
    }

    @Override
    public void vec3SetZ(final Object vec3, final float z) {
        try {
            dh.vec3SetZ().invokeExact(vec3, z);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object simpleMeshEntityGetContainer(final Object entity) {
        return invokeObj(dh.simpleMeshEntityGetContainer(), entity);
    }

    @Override
    public Object simpleMeshEntityGetRenderer(final Object entity) {
        return invokeObj(dh.simpleMeshEntityGetRenderer(), entity);
    }

    @Override
    public Object meshContainerGetMesh(final Object container) {
        return invokeObj(dh.meshContainerGetMesh(), container);
    }

    @Override
    public Object rendererGetMaterial(final Object renderer) {
        return invokeObj(dh.meshRendererGetMaterial(), renderer);
    }

    @Override
    public Object simpleLinesEntityGetRenderer(final Object entity) {
        return invokeObj(dh.simpleLinesEntityGetRenderer(), entity);
    }

    @Override
    public void rendererSetSortingLayer(final Object renderer, final Object layer) {
        try {
            dh.lineRendererSetSortingLayer().invokeExact(renderer, layer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int lineRendererGetStep(final Object renderer) {
        try {
            return (int) dh.lineRendererGetStep().invokeExact(renderer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void lineRendererSetStep(final Object renderer, final int step) {
        try {
            dh.lineRendererSetStep().invokeExact(renderer, step);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float[] lineRendererGetPositions(final Object renderer) {
        try {
            return (float[]) dh.lineRendererGetPositions().invokeExact(renderer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void lineRendererSetPositions(final Object renderer, final float[] positions) {
        try {
            dh.lineRendererSetPositions().invokeExact(renderer, positions);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int[] lineRendererGetIndices(final Object renderer) {
        try {
            return (int[]) dh.lineRendererGetIndices().invokeExact(renderer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void lineRendererSetIndices(final Object renderer, final int[] indices) {
        try {
            dh.lineRendererSetIndices().invokeExact(renderer, indices);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void lineRendererUpdateMeshData(final Object renderer) {
        try {
            dh.lineRendererUpdateMeshData().invokeExact(renderer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object lineRendererGetPositionsBuffer(final Object renderer) {
        return invokeObj(dh.lineRendererGetPositionsBuffer(), renderer);
    }

    @Override
    public float[] meshGetPositions(final Object mesh) {
        try {
            return (float[]) dh.meshGetPositions().invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public int[] meshGetIndices(final Object mesh) {
        try {
            return (int[]) dh.meshGetIndices().invokeExact(mesh);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public Object meshGetPositionsBuffer(final Object mesh) {
        return invokeObj(dh.meshGetPositionsBuffer(), mesh);
    }

    @Override
    public Object meshGetIndicesBuffer(final Object mesh) {
        return invokeObj(dh.meshGetIndicesBuffer(), mesh);
    }

    @Override
    public void floatBufferUpload(final Object buffer) {
        try {
            dh.floatBufferUpload().invokeExact(buffer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public void intBufferUpload(final Object buffer) {
        try {
            dh.intBufferUpload().invokeExact(buffer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    @Override
    public float colorGetRed(final Object color) {
        return invokeFloat(dh.colorGetRed(), color);
    }

    @Override
    public float colorGetGreen(final Object color) {
        return invokeFloat(dh.colorGetGreen(), color);
    }

    @Override
    public float colorGetBlue(final Object color) {
        return invokeFloat(dh.colorGetBlue(), color);
    }

    @Override
    public float colorGetAlpha(final Object color) {
        return invokeFloat(dh.colorGetAlpha(), color);
    }

    private Object invokeObj(final MethodHandle mh, final Object arg) {
        try {
            return (Object) mh.invokeExact(arg);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    private float invokeFloat(final MethodHandle mh, final Object arg) {
        try {
            return (float) mh.invokeExact(arg);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw propagate(failure);
        }
    }

    private static RuntimeException propagate(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException(FALLBACK_FAILURE_MESSAGE, failure);
    }
}
