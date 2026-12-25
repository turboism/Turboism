package dev.turboism.adapter.cubism.optimization.meshedit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Unit tests for {@link SubdivisionUtilsAccelerator} covering signature-erased {@code invokeExact}
 * bindings, direct linear and cubic Bezier interpolation fast paths, zero host {@code transform}
 * calls on regular meshes, and fail-closed fallback on degenerate, self-overlapping, or malformed
 * meshes.
 */
final class SubdivisionUtilsAcceleratorTest {

    private static final int STRIDE_XY = 2;
    private static final int TRI_STRIDE = 3;
    private static final float FLOAT_TOL = 1.0e-5f;

    private static final String SOURCE_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    private static final String FORM_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";
    private static final String GVEC2_INTERNAL = "com/live2d/graphics3d/type/GVector2";
    private static final String GL_MESH_INTERNAL = OptimizationHostNames.GL_MESH_CLASS.replace('.', '/');
    private static final String FLOAT_BUF_INTERNAL = OptimizationHostNames.FLOAT_BUF_CLASS.replace('.', '/');
    private static final String INT_BUF_INTERNAL = OptimizationHostNames.INT_BUF_CLASS.replace('.', '/');
    private static final String DEFORMER_INTERNAL = OptimizationHostNames.SUBDIV_DEFORMER_CLASS.replace('.', '/');
    private static final String HANDLE_ENTRY_INTERNAL =
            OptimizationHostNames.SUBDIV_HANDLE_ENTRY_CLASS.replace('.', '/');

    @Test
    void regularHighDensityUndeformedGridSkipsDeformerCompletelyAndMatchesExactInterpolation() throws Exception {
        final SyntheticSubdivHost host = new SyntheticSubdivHost(true);
        // 32x32 grid => 2 * 31 * 31 = 1,922 triangles (close to 2,000), subdivided at div=4 => 28,830 vertices.
        final GridMesh mesh = buildGrid(33, 33);
        assertTrue(mesh.indices.length / TRI_STRIDE >= 2000);

        for (final int divisions : new int[] {1, 4, 8}) {
            host.resetCounts();
            final Object source = host.newSource(mesh.srcPositions, mesh.indices, mesh.uvs);
            final Object form = host.newForm(mesh.srcPositions.clone());
            final Object glMesh = host.newGlMesh();

            assertTrue(
                    SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, divisions));
            assertEquals(0, host.deformerCtorCalls(), "Undeformed mesh must not construct host deformer");
            assertEquals(0, host.deformerApplyCalls(), "Undeformed mesh must not call applyForm");
            assertEquals(0, host.deformerTransformCalls(), "Undeformed mesh must make 0 host transform calls");
            assertEquals(1, host.posBufDirtyMarks(glMesh));
            assertEquals(1, host.uvsBufDirtyMarks(glMesh));
            assertEquals(1, host.idxBufDirtyMarks(glMesh));

            final int triCount = mesh.indices.length / TRI_STRIDE;
            final int pointsPerTri = ((divisions + 1) * (divisions + 2)) / 2;
            final float[] outPos = host.glPositions(glMesh);
            final float[] outUvs = host.glUvs(glMesh);
            final int[] outIdx = host.glIndices(glMesh);
            assertEquals(triCount * pointsPerTri * STRIDE_XY, outPos.length);
            assertEquals(triCount * pointsPerTri * STRIDE_XY, outUvs.length);
            assertEquals(triCount * divisions * divisions * TRI_STRIDE, outIdx.length);

            // Spot-check first and last triangle vertices against exact barycentric formula.
            assertTriangleLinearMatch(mesh.srcPositions, mesh.uvs, mesh.indices, 0, divisions, outPos, outUvs);
            assertTriangleLinearMatch(
                    mesh.srcPositions, mesh.uvs, mesh.indices, triCount - 1, divisions, outPos, outUvs);
        }
    }

    @Test
    void deformedNonOverlappingMeshEvaluatesDirectBezierWithoutCallingHostTransform() throws Exception {
        final SyntheticSubdivHost host = new SyntheticSubdivHost(true);
        final GridMesh mesh = buildGrid(5, 5);
        final float[] formPos = mesh.srcPositions.clone();
        for (int i = 0; i < formPos.length; i += STRIDE_XY) {
            final float x = formPos[i];
            final float y = formPos[i + 1];
            formPos[i] = x * 1.15f + 0.08f * y * y;
            formPos[i + 1] = y * 0.9f + 0.12f * (float) Math.sin(x);
        }

        host.resetCounts();
        final Object source = host.newSource(mesh.srcPositions, mesh.indices, mesh.uvs);
        final Object form = host.newForm(formPos);
        final Object glMesh = host.newGlMesh();

        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, 5));
        assertEquals(1, host.deformerCtorCalls(), "Curved deformed mesh constructs deformer once");
        assertEquals(1, host.deformerApplyCalls(), "Curved deformed mesh applies form once");
        assertEquals(0, host.deformerTransformCalls(), "Curved deformed mesh must make 0 host transform calls");

        // Verify output matches direct cubic Bezier evaluation with the synthetic curved handles.
        final float[] outPos = host.glPositions(glMesh);
        final int triCount = mesh.indices.length / TRI_STRIDE;
        final int pointsPerTri = (6 * 7) / 2;
        assertEquals(triCount * pointsPerTri * STRIDE_XY, outPos.length);
        // Check corners of triangle 0 match deformed formPositions exactly.
        final int i0 = mesh.indices[0];
        final int i1 = mesh.indices[1];
        final int i2 = mesh.indices[2];
        // (i=0, j=0) => ww=1 => P2
        assertEquals(formPos[i2 * 2], outPos[0], FLOAT_TOL);
        assertEquals(formPos[i2 * 2 + 1], outPos[1], FLOAT_TOL);
        // (i=0, j=5) => wv=1 => P1
        assertEquals(formPos[i1 * 2], outPos[5 * 2], FLOAT_TOL);
        assertEquals(formPos[i1 * 2 + 1], outPos[5 * 2 + 1], FLOAT_TOL);
        // (i=5, j=0) => wu=1 => P0 (last point of triangle 0)
        final int lastOff = (pointsPerTri - 1) * 2;
        assertEquals(formPos[i0 * 2], outPos[lastOff], FLOAT_TOL);
        assertEquals(formPos[i0 * 2 + 1], outPos[lastOff + 1], FLOAT_TOL);
    }

    @Test
    void degenerateZeroAreaTriangleFallsBackToErasedInvokeExactHostTransform() throws Exception {
        final SyntheticSubdivHost host = new SyntheticSubdivHost(true);
        // Triangle 0 is valid; triangle 1 is collinear (zero area).
        final float[] srcPos = new float[] {
            0.0f, 0.0f,
            2.0f, 0.0f,
            0.0f, 2.0f,
            3.0f, 0.0f,
            4.0f, 0.0f,
            5.0f, 0.0f
        };
        final float[] formPos = srcPos.clone();
        final float[] uvs = new float[] {
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            0.2f, 0.2f,
            0.4f, 0.2f,
            0.6f, 0.2f
        };
        final int[] indices = new int[] {0, 1, 2, 3, 4, 5};
        assertFalse(SubdivisionUtilsAccelerator.canUseDirectInterpolation(srcPos, formPos, indices, 2, 6));

        host.resetCounts();
        final Object source = host.newSource(srcPos, indices, uvs);
        final Object form = host.newForm(formPos);
        final Object glMesh = host.newGlMesh();
        final int divisions = 3;

        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, divisions));
        final int expectedPoints = 2 * ((divisions + 1) * (divisions + 2)) / 2;
        assertEquals(expectedPoints, host.deformerTransformCalls());

        // Synthetic deformer shifts X by +10 and Y by -5 so we can confirm every point went through invokeExact.
        final float[] outPos = host.glPositions(glMesh);
        assertEquals(srcPos[4] + 10.0f, outPos[0], FLOAT_TOL);
        assertEquals(srcPos[5] - 5.0f, outPos[1], FLOAT_TOL);
    }

    @Test
    void selfOverlappingTrianglesFallBackToErasedInvokeExactHostTransform() throws Exception {
        final SyntheticSubdivHost host = new SyntheticSubdivHost(true);
        // Two triangles whose interiors overlap on (0..2, 0..2).
        final float[] srcPos = new float[] {
            0.0f, 0.0f,
            3.0f, 0.0f,
            0.0f, 3.0f,
            0.5f, 0.5f,
            3.5f, 0.5f,
            0.5f, 3.5f
        };
        final float[] formPos = srcPos.clone();
        final float[] uvs = new float[] {
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            0.1f, 0.1f,
            0.9f, 0.1f,
            0.1f, 0.9f
        };
        final int[] indices = new int[] {0, 1, 2, 3, 4, 5};
        assertFalse(SubdivisionUtilsAccelerator.canUseDirectInterpolation(srcPos, formPos, indices, 2, 6));

        host.resetCounts();
        final Object source = host.newSource(srcPos, indices, uvs);
        final Object form = host.newForm(formPos);
        final Object glMesh = host.newGlMesh();
        final int divisions = 2;

        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, divisions));
        final int expectedPoints = 2 * ((divisions + 1) * (divisions + 2)) / 2;
        assertEquals(expectedPoints, host.deformerTransformCalls());
    }

    @Test
    void handlesDivisionsBoundariesEmptyMeshAndFormLengthMismatchCleanly() throws Exception {
        final SyntheticSubdivHost host = new SyntheticSubdivHost(false);
        final GridMesh mesh = buildGrid(3, 3);
        final Object source = host.newSource(mesh.srcPositions, mesh.indices, mesh.uvs);
        final Object form = host.newForm(mesh.srcPositions.clone());
        final Object glMesh = host.newGlMesh();

        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, 0));
        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), form, glMesh, -3));
        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(null, new Object(), form, glMesh, 2));

        // Empty triangle list should succeed with empty buffers and 0 deformer calls.
        host.resetCounts();
        final Object emptySource = host.newSource(new float[0], new int[0], new float[0]);
        final Object emptyForm = host.newForm(new float[0]);
        final Object emptyGlMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                emptySource, new Object(), emptyForm, emptyGlMesh, 4));
        assertEquals(0, host.deformerCtorCalls());
        assertEquals(0, host.deformerTransformCalls());
        assertArrayEquals(new float[0], host.glPositions(emptyGlMesh));
        assertArrayEquals(new int[0], host.glIndices(emptyGlMesh));

        // Mismatched formPositions length must fail the direct guard and fall back to host deformer.
        final float[] truncatedFormPos = new float[mesh.srcPositions.length - 2];
        assertFalse(SubdivisionUtilsAccelerator.canUseDirectInterpolation(
                mesh.srcPositions,
                truncatedFormPos,
                mesh.indices,
                mesh.indices.length / TRI_STRIDE,
                mesh.srcPositions.length / 2));
        host.resetCounts();
        final Object mismatchForm = host.newForm(truncatedFormPos);
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, new Object(), mismatchForm, glMesh, 2));
        assertTrue(host.deformerTransformCalls() > 0);
    }

    private static void assertTriangleLinearMatch(
            final float[] pos,
            final float[] uvs,
            final int[] indices,
            final int triIdx,
            final int divisions,
            final float[] outPos,
            final float[] outUvs) {
        final int pointsPerTri = ((divisions + 1) * (divisions + 2)) / 2;
        final int base = triIdx * TRI_STRIDE;
        final int o0 = indices[base] * STRIDE_XY;
        final int o1 = indices[base + 1] * STRIDE_XY;
        final int o2 = indices[base + 2] * STRIDE_XY;
        int cursor = triIdx * pointsPerTri;
        for (int i = 0; i <= divisions; i++) {
            final float wu = (float) i / (float) divisions;
            final int maxJ = divisions - i;
            for (int j = 0; j <= maxJ; j++) {
                final float wv = (float) j / (float) divisions;
                final float ww = (float) (maxJ - j) / (float) divisions;
                final float ex = (pos[o0] * wu + pos[o1] * wv) + pos[o2] * ww;
                final float ey = (pos[o0 + 1] * wu + pos[o1 + 1] * wv) + pos[o2 + 1] * ww;
                final float eu = (uvs[o0] * wu + uvs[o1] * wv) + uvs[o2] * ww;
                final float ev = (uvs[o0 + 1] * wu + uvs[o1 + 1] * wv) + uvs[o2 + 1] * ww;
                assertEquals(ex, outPos[cursor * 2], FLOAT_TOL);
                assertEquals(ey, outPos[cursor * 2 + 1], FLOAT_TOL);
                assertEquals(eu, outUvs[cursor * 2], FLOAT_TOL);
                assertEquals(ev, outUvs[cursor * 2 + 1], FLOAT_TOL);
                cursor++;
            }
        }
    }

    private static GridMesh buildGrid(final int cols, final int rows) {
        final int vCount = cols * rows;
        final float[] pos = new float[vCount * STRIDE_XY];
        final float[] uvs = new float[vCount * STRIDE_XY];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                final int idx = (y * cols + x) * STRIDE_XY;
                pos[idx] = x * 10.0f;
                pos[idx + 1] = y * 10.0f;
                uvs[idx] = (float) x / (float) (cols - 1);
                uvs[idx + 1] = (float) y / (float) (rows - 1);
            }
        }
        final int triCount = (cols - 1) * (rows - 1) * 2;
        final int[] indices = new int[triCount * TRI_STRIDE];
        int k = 0;
        for (int y = 0; y < rows - 1; y++) {
            for (int x = 0; x < cols - 1; x++) {
                final int v00 = y * cols + x;
                final int v10 = v00 + 1;
                final int v01 = v00 + cols;
                final int v11 = v01 + 1;
                indices[k++] = v00;
                indices[k++] = v10;
                indices[k++] = v11;
                indices[k++] = v00;
                indices[k++] = v11;
                indices[k++] = v01;
            }
        }
        return new GridMesh(pos, uvs, indices);
    }

    private record GridMesh(float[] srcPositions, float[] uvs, int[] indices) {}

    /**
     * Defines synthetic host classes with the exact Cubism class/member names in an isolated
     * {@link ClassLoader} so {@link SubdivisionUtilsAccelerator} can be unit tested without a host
     * JAR.
     */
    private static final class SyntheticSubdivHost extends ClassLoader {

        private final Class<?> vecClass;
        private final Class<?> handleEntryClass;
        private final Class<?> floatBufClass;
        private final Class<?> intBufClass;
        private final Class<?> glMeshClass;
        private final Class<?> sourceClass;
        private final Class<?> formClass;
        private final Class<?> deformerClass;
        private final AtomicInteger ctorCalls;
        private final AtomicInteger applyCalls;
        private final AtomicInteger transformCalls;

        SyntheticSubdivHost(final boolean withHandleMap) throws Exception {
            super(SubdivisionUtilsAcceleratorTest.class.getClassLoader());
            this.vecClass = defineVec2();
            this.handleEntryClass = withHandleMap ? defineHandleEntry() : null;
            this.floatBufClass = defineBuffer(FLOAT_BUF_INTERNAL);
            this.intBufClass = defineBuffer(INT_BUF_INTERNAL);
            this.glMeshClass = defineGlMesh();
            this.sourceClass = defineSource();
            this.formClass = defineForm();
            this.deformerClass = defineDeformer(withHandleMap);
            this.ctorCalls =
                    (AtomicInteger) this.deformerClass.getField("CTOR_CALLS").get(null);
            this.applyCalls =
                    (AtomicInteger) this.deformerClass.getField("APPLY_CALLS").get(null);
            this.transformCalls = (AtomicInteger)
                    this.deformerClass.getField("TRANSFORM_CALLS").get(null);
        }

        void resetCounts() {
            ctorCalls.set(0);
            applyCalls.set(0);
            transformCalls.set(0);
        }

        int deformerCtorCalls() {
            return ctorCalls.get();
        }

        int deformerApplyCalls() {
            return applyCalls.get();
        }

        int deformerTransformCalls() {
            return transformCalls.get();
        }

        Object newSource(final float[] pos, final int[] idx, final float[] uvs) throws Exception {
            return sourceClass
                    .getConstructor(float[].class, int[].class, float[].class)
                    .newInstance(pos, idx, uvs);
        }

        Object newForm(final float[] pos) throws Exception {
            return formClass.getConstructor(float[].class).newInstance((Object) pos);
        }

        Object newGlMesh() throws Exception {
            return glMeshClass.getConstructor().newInstance();
        }

        float[] glPositions(final Object glMesh) throws Exception {
            return (float[]) glMeshClass.getField("positions").get(glMesh);
        }

        float[] glUvs(final Object glMesh) throws Exception {
            return (float[]) glMeshClass.getField("uvs").get(glMesh);
        }

        int[] glIndices(final Object glMesh) throws Exception {
            return (int[]) glMeshClass.getField("indices").get(glMesh);
        }

        int posBufDirtyMarks(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getPositionsBuffer").invoke(glMesh);
            return floatBufClass.getField("dirtyMarks").getInt(buf);
        }

        int uvsBufDirtyMarks(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getUvsBuffer").invoke(glMesh);
            return floatBufClass.getField("dirtyMarks").getInt(buf);
        }

        int idxBufDirtyMarks(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getIndicesBuffer").invoke(glMesh);
            return intBufClass.getField("dirtyMarks").getInt(buf);
        }

        private Class<?> defineVec2() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    GVEC2_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PUBLIC, "x", "F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "y", "F", null, null).visitEnd();

            final MethodVisitor init0 = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init0.visitCode();
            init0.visitVarInsn(Opcodes.ALOAD, 0);
            init0.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init0.visitInsn(Opcodes.RETURN);
            init0.visitMaxs(0, 0);
            init0.visitEnd();

            final MethodVisitor init2 = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            init2.visitCode();
            init2.visitVarInsn(Opcodes.ALOAD, 0);
            init2.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init2.visitVarInsn(Opcodes.ALOAD, 0);
            init2.visitVarInsn(Opcodes.FLOAD, 1);
            init2.visitFieldInsn(Opcodes.PUTFIELD, GVEC2_INTERNAL, "x", "F");
            init2.visitVarInsn(Opcodes.ALOAD, 0);
            init2.visitVarInsn(Opcodes.FLOAD, 2);
            init2.visitFieldInsn(Opcodes.PUTFIELD, GVEC2_INTERNAL, "y", "F");
            init2.visitInsn(Opcodes.RETURN);
            init2.visitMaxs(0, 0);
            init2.visitEnd();

            emitGetter(cw, GVEC2_INTERNAL, "getX", "x", "F", Opcodes.FRETURN);
            emitGetter(cw, GVEC2_INTERNAL, "getY", "y", "F", Opcodes.FRETURN);
            emitSetter(cw, GVEC2_INTERNAL, "setX", "x", "F", Opcodes.FLOAD);
            emitSetter(cw, GVEC2_INTERNAL, "setY", "y", "F", Opcodes.FLOAD);

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GVEC2_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineHandleEntry() {
            final String vecDesc = "L" + GVEC2_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    HANDLE_ENTRY_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "vec", vecDesc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + vecDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, HANDLE_ENTRY_INTERNAL, "vec", vecDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitGetter(
                    cw,
                    HANDLE_ENTRY_INTERNAL,
                    OptimizationHostNames.SUBDIV_HANDLE_GET_VECTOR,
                    "vec",
                    vecDesc,
                    Opcodes.ARETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(HANDLE_ENTRY_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineBuffer(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC, "dirtyMarks", "I", null, null).visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor mark = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    OptimizationHostNames.MARK_BUFFER_UPDATED,
                    "()V",
                    null,
                    null);
            mark.visitCode();
            mark.visitVarInsn(Opcodes.ALOAD, 0);
            mark.visitInsn(Opcodes.DUP);
            mark.visitFieldInsn(Opcodes.GETFIELD, internalName, "dirtyMarks", "I");
            mark.visitInsn(Opcodes.ICONST_1);
            mark.visitInsn(Opcodes.IADD);
            mark.visitFieldInsn(Opcodes.PUTFIELD, internalName, "dirtyMarks", "I");
            mark.visitInsn(Opcodes.RETURN);
            mark.visitMaxs(0, 0);
            mark.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineGlMesh() {
            final String fbDesc = "L" + FLOAT_BUF_INTERNAL + ";";
            final String ibDesc = "L" + INT_BUF_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    GL_MESH_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PUBLIC, "positions", "[F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "uvs", "[F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "indices", "[I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "posBuf", fbDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "uvsBuf", fbDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "idxBuf", ibDesc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitTypeInsn(Opcodes.NEW, FLOAT_BUF_INTERNAL);
            init.visitInsn(Opcodes.DUP);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, FLOAT_BUF_INTERNAL, "<init>", "()V", false);
            init.visitFieldInsn(Opcodes.PUTFIELD, GL_MESH_INTERNAL, "posBuf", fbDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitTypeInsn(Opcodes.NEW, FLOAT_BUF_INTERNAL);
            init.visitInsn(Opcodes.DUP);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, FLOAT_BUF_INTERNAL, "<init>", "()V", false);
            init.visitFieldInsn(Opcodes.PUTFIELD, GL_MESH_INTERNAL, "uvsBuf", fbDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitTypeInsn(Opcodes.NEW, INT_BUF_INTERNAL);
            init.visitInsn(Opcodes.DUP);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, INT_BUF_INTERNAL, "<init>", "()V", false);
            init.visitFieldInsn(Opcodes.PUTFIELD, GL_MESH_INTERNAL, "idxBuf", ibDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitSetter(cw, GL_MESH_INTERNAL, "setPositions", "positions", "[F", Opcodes.ALOAD);
            emitSetter(cw, GL_MESH_INTERNAL, "setUvs", "uvs", "[F", Opcodes.ALOAD);
            emitSetter(cw, GL_MESH_INTERNAL, "setIndices", "indices", "[I", Opcodes.ALOAD);
            emitGetter(cw, GL_MESH_INTERNAL, "getPositionsBuffer", "posBuf", fbDesc, Opcodes.ARETURN);
            emitGetter(cw, GL_MESH_INTERNAL, "getUvsBuffer", "uvsBuf", fbDesc, Opcodes.ARETURN);
            emitGetter(cw, GL_MESH_INTERNAL, "getIndicesBuffer", "idxBuf", ibDesc, Opcodes.ARETURN);

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GL_MESH_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineSource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    SOURCE_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "positions", "[F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "indices", "[I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "uvs", "[F", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([F[I[F)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, SOURCE_INTERNAL, "positions", "[F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, SOURCE_INTERNAL, "indices", "[I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, SOURCE_INTERNAL, "uvs", "[F");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitGetter(cw, SOURCE_INTERNAL, "getPositions", "positions", "[F", Opcodes.ARETURN);
            emitGetter(cw, SOURCE_INTERNAL, "getIndices", "indices", "[I", Opcodes.ARETURN);
            emitGetter(cw, SOURCE_INTERNAL, "getUvs", "uvs", "[F", Opcodes.ARETURN);

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(SOURCE_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineForm() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, FORM_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "positions", "[F", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([F)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, FORM_INTERNAL, "positions", "[F");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitGetter(cw, FORM_INTERNAL, "getPositions", "positions", "[F", Opcodes.ARETURN);

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(FORM_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineDeformer(final boolean withHandleMap) {
            final String atomicDesc = "Ljava/util/concurrent/atomic/AtomicInteger;";
            final String vecDesc = "L" + GVEC2_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    DEFORMER_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "CTOR_CALLS",
                            atomicDesc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "APPLY_CALLS",
                            atomicDesc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "TRANSFORM_CALLS",
                            atomicDesc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "indices", "[I", null, null)
                    .visitEnd();
            if (withHandleMap) {
                cw.visitField(
                                Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                                OptimizationHostNames.SUBDIV_DEFORMER_HANDLE_MAP_FIELD,
                                "Ljava/util/HashMap;",
                                null,
                                null)
                        .visitEnd();
            }

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            for (final String name : new String[] {"CTOR_CALLS", "APPLY_CALLS", "TRANSFORM_CALLS"}) {
                clinit.visitTypeInsn(Opcodes.NEW, "java/util/concurrent/atomic/AtomicInteger");
                clinit.visitInsn(Opcodes.DUP);
                clinit.visitMethodInsn(
                        Opcodes.INVOKESPECIAL, "java/util/concurrent/atomic/AtomicInteger", "<init>", "()V", false);
                clinit.visitFieldInsn(Opcodes.PUTSTATIC, DEFORMER_INTERNAL, name, atomicDesc);
            }
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([F[II)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, DEFORMER_INTERNAL, "indices", "[I");
            if (withHandleMap) {
                init.visitVarInsn(Opcodes.ALOAD, 0);
                init.visitTypeInsn(Opcodes.NEW, "java/util/HashMap");
                init.visitInsn(Opcodes.DUP);
                init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
                init.visitFieldInsn(
                        Opcodes.PUTFIELD,
                        DEFORMER_INTERNAL,
                        OptimizationHostNames.SUBDIV_DEFORMER_HANDLE_MAP_FIELD,
                        "Ljava/util/HashMap;");
            }
            init.visitFieldInsn(Opcodes.GETSTATIC, DEFORMER_INTERNAL, "CTOR_CALLS", atomicDesc);
            init.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/util/concurrent/atomic/AtomicInteger",
                    "incrementAndGet",
                    "()I",
                    false);
            init.visitInsn(Opcodes.POP);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor apply = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    OptimizationHostNames.DEFORMER_APPLY_FORM,
                    "([F)V",
                    null,
                    null);
            apply.visitCode();
            apply.visitFieldInsn(Opcodes.GETSTATIC, DEFORMER_INTERNAL, "APPLY_CALLS", atomicDesc);
            apply.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/util/concurrent/atomic/AtomicInteger",
                    "incrementAndGet",
                    "()I",
                    false);
            apply.visitInsn(Opcodes.POP);
            if (withHandleMap) {
                // Put one curved tangent handle for edge (indices[0] -> indices[1]) when formPositions has >= 2
                // vertices.
                apply.visitVarInsn(Opcodes.ALOAD, 0);
                apply.visitFieldInsn(Opcodes.GETFIELD, DEFORMER_INTERNAL, "indices", "[I");
                apply.visitInsn(Opcodes.ARRAYLENGTH);
                apply.visitInsn(Opcodes.ICONST_3);
                final org.objectweb.asm.Label done = new org.objectweb.asm.Label();
                apply.visitJumpInsn(Opcodes.IF_ICMPLT, done);
                apply.visitVarInsn(Opcodes.ALOAD, 0);
                apply.visitFieldInsn(
                        Opcodes.GETFIELD,
                        DEFORMER_INTERNAL,
                        OptimizationHostNames.SUBDIV_DEFORMER_HANDLE_MAP_FIELD,
                        "Ljava/util/HashMap;");
                apply.visitVarInsn(Opcodes.ALOAD, 0);
                apply.visitFieldInsn(Opcodes.GETFIELD, DEFORMER_INTERNAL, "indices", "[I");
                apply.visitInsn(Opcodes.ICONST_0);
                apply.visitInsn(Opcodes.IALOAD);
                apply.visitInsn(Opcodes.I2L);
                apply.visitIntInsn(Opcodes.BIPUSH, 32);
                apply.visitInsn(Opcodes.LSHL);
                apply.visitVarInsn(Opcodes.ALOAD, 0);
                apply.visitFieldInsn(Opcodes.GETFIELD, DEFORMER_INTERNAL, "indices", "[I");
                apply.visitInsn(Opcodes.ICONST_1);
                apply.visitInsn(Opcodes.IALOAD);
                apply.visitInsn(Opcodes.I2L);
                apply.visitInsn(Opcodes.LOR);
                apply.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Long", "valueOf", "(J)Ljava/lang/Long;", false);
                apply.visitTypeInsn(Opcodes.NEW, HANDLE_ENTRY_INTERNAL);
                apply.visitInsn(Opcodes.DUP);
                apply.visitTypeInsn(Opcodes.NEW, GVEC2_INTERNAL);
                apply.visitInsn(Opcodes.DUP);
                apply.visitLdcInsn(2.5f);
                apply.visitLdcInsn(1.25f);
                apply.visitMethodInsn(Opcodes.INVOKESPECIAL, GVEC2_INTERNAL, "<init>", "(FF)V", false);
                apply.visitMethodInsn(
                        Opcodes.INVOKESPECIAL, HANDLE_ENTRY_INTERNAL, "<init>", "(" + vecDesc + ")V", false);
                apply.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        "java/util/HashMap",
                        "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                        false);
                apply.visitInsn(Opcodes.POP);
                apply.visitLabel(done);
            }
            apply.visitInsn(Opcodes.RETURN);
            apply.visitMaxs(0, 0);
            apply.visitEnd();

            // transform(inVec, outVec, flags): increments TRANSFORM_CALLS and writes (in.x + 10, in.y - 5).
            final MethodVisitor transform = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    "transform",
                    "(" + vecDesc + vecDesc + "I)" + vecDesc,
                    null,
                    null);
            transform.visitCode();
            transform.visitFieldInsn(Opcodes.GETSTATIC, DEFORMER_INTERNAL, "TRANSFORM_CALLS", atomicDesc);
            transform.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/util/concurrent/atomic/AtomicInteger",
                    "incrementAndGet",
                    "()I",
                    false);
            transform.visitInsn(Opcodes.POP);
            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitVarInsn(Opcodes.ALOAD, 1);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "getX", "()F", false);
            transform.visitLdcInsn(10.0f);
            transform.visitInsn(Opcodes.FADD);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "setX", "(F)V", false);
            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitVarInsn(Opcodes.ALOAD, 1);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "getY", "()F", false);
            transform.visitLdcInsn(5.0f);
            transform.visitInsn(Opcodes.FSUB);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "setY", "(F)V", false);
            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitInsn(Opcodes.ARETURN);
            transform.visitMaxs(0, 0);
            transform.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(DEFORMER_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private static void emitGetter(
                final ClassWriter cw,
                final String owner,
                final String methodName,
                final String fieldName,
                final String fieldDesc,
                final int returnOpcode) {
            final MethodVisitor mv =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, methodName, "()" + fieldDesc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, fieldName, fieldDesc);
            mv.visitInsn(returnOpcode);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitSetter(
                final ClassWriter cw,
                final String owner,
                final String methodName,
                final String fieldName,
                final String fieldDesc,
                final int loadOpcode) {
            final MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, methodName, "(" + fieldDesc + ")V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(loadOpcode, 1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, owner, fieldName, fieldDesc);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }
}
