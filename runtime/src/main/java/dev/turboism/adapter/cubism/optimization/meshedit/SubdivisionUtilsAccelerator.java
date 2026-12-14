package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Accelerates {@code com.live2d.cubism.doc.model.drawable.artMesh.subdivision.SubdivisionUtils}
 * by replacing O(div) index loops and boxed {@code GVector2}/{@code Float}/{@code Integer}
 * collections with closed-form indexing and direct primitive arrays.
 */
public final class SubdivisionUtilsAccelerator {

    private static final int TRIANGLE_STRIDE = 3;
    private static final int VERTEX_STRIDE = 2;
    private static final int DEFAULT_TRANSFORM_FLAGS = 0;

    private static final String SUBDIV_DEFORMER_CLASS = OptimizationHostNames.SUBDIV_DEFORMER_CLASS;
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String GET_POSITIONS = "getPositions";
    private static final String GET_INDICES = "getIndices";
    private static final String GET_UVS = "getUvs";
    private static final String SET_UVS = "setUvs";
    private static final String SET_POSITIONS = "setPositions";
    private static final String SET_INDICES = "setIndices";
    private static final String GET_POSITIONS_BUFFER = "getPositionsBuffer";
    private static final String GET_UVS_BUFFER = "getUvsBuffer";
    private static final String GET_INDICES_BUFFER = "getIndicesBuffer";
    private static final String MARK_BUFFER_UPDATED = OptimizationHostNames.MARK_BUFFER_UPDATED;
    private static final String DEFORMER_APPLY_FORM = OptimizationHostNames.DEFORMER_APPLY_FORM;
    private static final String DEFORMER_TRANSFORM = "transform";
    private static final String SET_X = "setX";
    private static final String SET_Y = "setY";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";

    private static final ClassValue<HostBindings> BINDINGS = new ClassValue<>() {
        @Override
        protected HostBindings computeValue(final Class<?> sourceClass) {
            return resolveBindings(sourceClass);
        }
    };

    private SubdivisionUtilsAccelerator() {}

    /**
     * Computes the triangular grid vertex offset in O(1) time.
     *
     * @param divisions subdivision count per edge
     * @param row row index
     * @param col column index
     * @return flat local vertex index matching {@code SubdivisionUtils.a(int, int, int)}
     */
    public static int triangleVertexIndex(final int divisions, final int row, final int col) {
        if (row <= 0) {
            return col;
        }
        return row * (divisions + 1) - ((row * (row - 1)) / 2) + col;
    }

    /**
     * Populates a subdivided GL mesh directly from primitive arrays without intermediate boxing.
     *
     * @param source host {@code CArtMeshSource}
     * @param artMesh host {@code CArtMesh}
     * @param form host {@code CArtMeshForm}
     * @param glMesh host {@code com.live2d.graphics3d.mesh.a}
     * @param divisions subdivision count per edge
     * @return {@code true} when acceleration succeeded, or {@code false} to fall back
     */
    public static boolean tryBuildSubdividedMesh(
            final Object source, final Object artMesh, final Object form, final Object glMesh, final int divisions) {
        if (source == null || artMesh == null || form == null || glMesh == null || divisions <= 0) {
            return false;
        }
        final HostBindings bindings = BINDINGS.get(source.getClass());
        if (bindings == null) {
            return false;
        }
        try {
            final float[] srcPositions = (float[]) bindings.sourceGetPositions.invoke(source);
            final int[] srcIndices = (int[]) bindings.sourceGetIndices.invoke(source);
            final float[] srcUvs = (float[]) bindings.sourceGetUvs.invoke(source);
            final float[] formPositions = (float[]) bindings.formGetPositions.invoke(form);
            if (srcPositions == null || srcIndices == null || srcUvs == null || formPositions == null) {
                return false;
            }
            final int triCount = srcIndices.length / TRIANGLE_STRIDE;
            final int pointsPerTri = ((divisions + 1) * (divisions + 2)) / 2;
            final long totalPointsLong = (long) triCount * pointsPerTri;
            final long totalIndicesLong = (long) triCount * divisions * divisions * TRIANGLE_STRIDE;
            if (totalPointsLong > Integer.MAX_VALUE / VERTEX_STRIDE || totalIndicesLong > Integer.MAX_VALUE) {
                return false;
            }
            final int totalPoints = (int) totalPointsLong;
            final int totalIndices = (int) totalIndicesLong;
            final int vertexCount = Math.min(srcPositions.length, srcUvs.length) / VERTEX_STRIDE;

            final Object deformer = bindings.deformerCtor.invoke(srcPositions, srcIndices, VERTEX_STRIDE);
            bindings.deformerApplyForm.invoke(deformer, formPositions);

            final float[] outUvs = new float[totalPoints * VERTEX_STRIDE];
            final float[] outPositions = new float[totalPoints * VERTEX_STRIDE];
            final int[] outIndices = new int[totalIndices];

            final float[] weights = new float[divisions + 1];
            final float invDiv = (float) divisions;
            for (int s = 0; s <= divisions; s++) {
                weights[s] = (float) s / invDiv;
            }

            final int localIndicesPerTri = divisions * divisions * TRIANGLE_STRIDE;
            final int[] localPattern = buildLocalTrianglePattern(divisions, localIndicesPerTri);
            final Object inVec = bindings.vecCtor.invoke();
            final Object outVec = bindings.vecCtor.invoke();

            int vertCursor = 0;
            int idxCursor = 0;
            for (int t = 0; t < triCount; t++) {
                final int base = t * TRIANGLE_STRIDE;
                final int i0 = srcIndices[base];
                final int i1 = srcIndices[base + 1];
                final int i2 = srcIndices[base + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                    return false;
                }
                final int baseVertex = vertCursor;
                final float u0 = srcUvs[i0 * VERTEX_STRIDE];
                final float v0 = srcUvs[i0 * VERTEX_STRIDE + 1];
                final float u1 = srcUvs[i1 * VERTEX_STRIDE];
                final float v1 = srcUvs[i1 * VERTEX_STRIDE + 1];
                final float u2 = srcUvs[i2 * VERTEX_STRIDE];
                final float v2 = srcUvs[i2 * VERTEX_STRIDE + 1];

                final float x0 = srcPositions[i0 * VERTEX_STRIDE];
                final float y0 = srcPositions[i0 * VERTEX_STRIDE + 1];
                final float x1 = srcPositions[i1 * VERTEX_STRIDE];
                final float y1 = srcPositions[i1 * VERTEX_STRIDE + 1];
                final float x2 = srcPositions[i2 * VERTEX_STRIDE];
                final float y2 = srcPositions[i2 * VERTEX_STRIDE + 1];

                for (int i = 0; i <= divisions; i++) {
                    final float wu = weights[i];
                    final float u0w = u0 * wu;
                    final float v0w = v0 * wu;
                    final float x0w = x0 * wu;
                    final float y0w = y0 * wu;
                    final int maxJ = divisions - i;
                    for (int j = 0; j <= maxJ; j++) {
                        final float wv = weights[j];
                        final float ww = weights[maxJ - j];
                        final float uvX = (u0w + (u1 * wv)) + (u2 * ww);
                        final float uvY = (v0w + (v1 * wv)) + (v2 * ww);
                        final float posX = (x0w + (x1 * wv)) + (x2 * ww);
                        final float posY = (y0w + (y1 * wv)) + (y2 * ww);

                        bindings.vecSetX.invoke(inVec, posX);
                        bindings.vecSetY.invoke(inVec, posY);
                        bindings.deformerTransform.invoke(deformer, inVec, outVec, DEFAULT_TRANSFORM_FLAGS);

                        final int outOff = vertCursor * VERTEX_STRIDE;
                        outUvs[outOff] = uvX;
                        outUvs[outOff + 1] = uvY;
                        outPositions[outOff] = (float) bindings.vecGetX.invoke(outVec);
                        outPositions[outOff + 1] = (float) bindings.vecGetY.invoke(outVec);
                        vertCursor++;
                    }
                }

                for (int k = 0; k < localIndicesPerTri; k++) {
                    outIndices[idxCursor++] = baseVertex + localPattern[k];
                }
            }

            bindings.glMeshSetUvs.invoke(glMesh, outUvs);
            bindings.glMeshSetPositions.invoke(glMesh, outPositions);
            bindings.glMeshSetIndices.invoke(glMesh, outIndices);
            final Object posBuf = bindings.glMeshGetPosBuffer.invoke(glMesh);
            final Object uvsBuf = bindings.glMeshGetUvsBuffer.invoke(glMesh);
            final Object idxBuf = bindings.glMeshGetIdxBuffer.invoke(glMesh);
            bindings.floatBufMarkUpdated.invoke(posBuf);
            bindings.floatBufMarkUpdated.invoke(uvsBuf);
            bindings.intBufMarkUpdated.invoke(idxBuf);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static int[] buildLocalTrianglePattern(final int divisions, final int count) {
        final int[] pattern = new int[count];
        int cursor = 0;
        for (int i = 0; i < divisions; i++) {
            final int maxJ = divisions - i - 1;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j);
                pattern[cursor++] = p0;
                pattern[cursor++] = p0 + 1;
                pattern[cursor++] = triangleVertexIndex(divisions, i + 1, j);
            }
        }
        for (int i = 0; i <= divisions - 2; i++) {
            final int maxJ = divisions - i - 2;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j + 1);
                final int p1 = triangleVertexIndex(divisions, i + 1, j + 1);
                pattern[cursor++] = p0;
                pattern[cursor++] = p1;
                pattern[cursor++] = p1 - 1;
            }
        }
        return pattern;
    }

    private static HostBindings resolveBindings(final Class<?> sourceClass) {
        try {
            final ClassLoader loader = sourceClass.getClassLoader();
            final Class<?> formClass =
                    Class.forName("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm", false, loader);
            final Class<?> glMeshClass = Class.forName(OptimizationHostNames.GL_MESH_CLASS, false, loader);
            final Class<?> floatBufClass = Class.forName(OptimizationHostNames.FLOAT_BUF_CLASS, false, loader);
            final Class<?> intBufClass = Class.forName(OptimizationHostNames.INT_BUF_CLASS, false, loader);
            final Class<?> deformerClass = Class.forName(SUBDIV_DEFORMER_CLASS, false, loader);
            final Class<?> vecClass = Class.forName(GVECTOR2_CLASS, false, loader);

            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            return new HostBindings(
                    lookup.findVirtual(sourceClass, GET_POSITIONS, MethodType.methodType(float[].class)),
                    lookup.findVirtual(sourceClass, GET_INDICES, MethodType.methodType(int[].class)),
                    lookup.findVirtual(sourceClass, GET_UVS, MethodType.methodType(float[].class)),
                    lookup.findVirtual(formClass, GET_POSITIONS, MethodType.methodType(float[].class)),
                    lookup.findConstructor(
                            deformerClass, MethodType.methodType(void.class, float[].class, int[].class, int.class)),
                    lookup.findVirtual(
                            deformerClass, DEFORMER_APPLY_FORM, MethodType.methodType(void.class, float[].class)),
                    lookup.findVirtual(
                            deformerClass,
                            DEFORMER_TRANSFORM,
                            MethodType.methodType(vecClass, vecClass, vecClass, int.class)),
                    lookup.findConstructor(vecClass, MethodType.methodType(void.class)),
                    lookup.findVirtual(vecClass, SET_X, MethodType.methodType(void.class, float.class)),
                    lookup.findVirtual(vecClass, SET_Y, MethodType.methodType(void.class, float.class)),
                    lookup.findVirtual(vecClass, GET_X, MethodType.methodType(float.class)),
                    lookup.findVirtual(vecClass, GET_Y, MethodType.methodType(float.class)),
                    lookup.findVirtual(glMeshClass, SET_UVS, MethodType.methodType(void.class, float[].class)),
                    lookup.findVirtual(glMeshClass, SET_POSITIONS, MethodType.methodType(void.class, float[].class)),
                    lookup.findVirtual(glMeshClass, SET_INDICES, MethodType.methodType(void.class, int[].class)),
                    lookup.findVirtual(glMeshClass, GET_POSITIONS_BUFFER, MethodType.methodType(floatBufClass)),
                    lookup.findVirtual(glMeshClass, GET_UVS_BUFFER, MethodType.methodType(floatBufClass)),
                    lookup.findVirtual(glMeshClass, GET_INDICES_BUFFER, MethodType.methodType(intBufClass)),
                    lookup.findVirtual(floatBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class)),
                    lookup.findVirtual(intBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class)));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private record HostBindings(
            MethodHandle sourceGetPositions,
            MethodHandle sourceGetIndices,
            MethodHandle sourceGetUvs,
            MethodHandle formGetPositions,
            MethodHandle deformerCtor,
            MethodHandle deformerApplyForm,
            MethodHandle deformerTransform,
            MethodHandle vecCtor,
            MethodHandle vecSetX,
            MethodHandle vecSetY,
            MethodHandle vecGetX,
            MethodHandle vecGetY,
            MethodHandle glMeshSetUvs,
            MethodHandle glMeshSetPositions,
            MethodHandle glMeshSetIndices,
            MethodHandle glMeshGetPosBuffer,
            MethodHandle glMeshGetUvsBuffer,
            MethodHandle glMeshGetIdxBuffer,
            MethodHandle floatBufMarkUpdated,
            MethodHandle intBufMarkUpdated) {}
}
