package dev.turboism.adapter.cubism.optimization.meshedit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Unit and fail-closed verification tests for mesh-edit geometry, grid, and transformer bridges. */
final class MeshEditAccelerationParityTest {

    private static final int GRID_COLS = 6;
    private static final int GRID_ROWS = 6;
    private static final int STRIDE_XY = 2;
    private static final int STRIDE_XYZW = 4;
    private static final int TRI_STRIDE = 3;
    private static final int OUTSIDE_OFFSET = 100;
    private static final int QUERY_GRID_SAMPLES = 9;
    private static final float CELL_SCALE = 1.0f;
    private static final float DELTA_TOLERANCE = 1.0e-5f;
    private static final double DOUBLE_TOLERANCE = 1.0e-5;
    private static final float SHIFT_X = 2.0f;
    private static final float SHIFT_Y = -3.0f;

    private static final String GVEC2_INTERNAL = "com/live2d/graphics3d/type/GVector2";
    private static final String PITD_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/PointInTriangleD";
    private static final String PIT_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/PointInTriangle";
    private static final String MEDGE_INTERNAL = "com/live2d/graphics3d/editableMesh/MEdge";
    private static final String MEDGE_TYPE_INTERNAL = "com/live2d/graphics3d/editableMesh/MEdge$EdgeType";
    private static final String MPOINT_INTERNAL = "com/live2d/graphics3d/editableMesh/MPoint";
    private static final String GEDITABLE_MESH2_INTERNAL = "com/live2d/graphics3d/editableMesh/GEditableMesh2";

    @Test
    void pointInTriangleGridMatchesBruteForceAndHandlesBoundariesAndOutOfBounds() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vecClass = host.defineVector2();
        final Class<?> pitdClass = host.definePointInTriangle(PITD_INTERNAL, "D");
        final Class<?> pitClass = host.definePointInTriangle(PIT_INTERNAL, "F");
        final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);

        final MeshFixture fixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        assertTrue(fixture.indices.length / TRI_STRIDE >= 24);

        final int[] outTri = new int[TRI_STRIDE];
        for (int ix = 0; ix < GRID_COLS - 1; ix++) {
            for (int iy = 0; iy < GRID_ROWS - 1; iy++) {
                final float qx = ix + 0.35f;
                final float qy = iy + 0.65f;
                final Object vec = vecCtor.newInstance(qx, qy);

                final Object pitd =
                        PointInTriangleAccelerator.findDouble(vec, fixture.srcPos, fixture.indices, STRIDE_XY, true);
                assertNotNull(pitd);
                assertFalse(pitd == PointInTriangleAccelerator.NULL_SENTINEL);
                assertSame(pitdClass, pitd.getClass());
                assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, pitd, qx, qy, true);

                final Object pit =
                        PointInTriangleAccelerator.findFloat(vec, fixture.srcPos, fixture.indices, STRIDE_XY, true);
                assertNotNull(pit);
                assertFalse(pit == PointInTriangleAccelerator.NULL_SENTINEL);
                assertSame(pitClass, pit.getClass());
                assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, pit, qx, qy, false);

                final int strictStatus = PointInTriangleAccelerator.findStrictTriangle(
                        fixture.srcPos, fixture.indices, STRIDE_XY, vec, outTri);
                assertEquals(1, strictStatus);
            }
        }

        final Object outsideVec = vecCtor.newInstance(OUTSIDE_OFFSET, OUTSIDE_OFFSET);
        assertSame(
                PointInTriangleAccelerator.NULL_SENTINEL,
                PointInTriangleAccelerator.findDouble(outsideVec, fixture.srcPos, fixture.indices, STRIDE_XY, true));
        final Object nearest =
                PointInTriangleAccelerator.findDouble(outsideVec, fixture.srcPos, fixture.indices, STRIDE_XY, false);
        assertNotNull(nearest);
        assertFalse(nearest == PointInTriangleAccelerator.NULL_SENTINEL);
        assertEquals(
                0,
                PointInTriangleAccelerator.findStrictTriangle(
                        fixture.srcPos, fixture.indices, STRIDE_XY, outsideVec, outTri));

        final Object vertexVec = vecCtor.newInstance(0.0f, 0.0f);
        assertEquals(
                0,
                PointInTriangleAccelerator.findStrictTriangle(
                        fixture.srcPos, fixture.indices, STRIDE_XY, vertexVec, outTri));

        assertEquals(
                -1,
                PointInTriangleAccelerator.findStrictTriangle(fixture.srcPos, fixture.indices, 1, vertexVec, outTri));
        assertNull(PointInTriangleAccelerator.findDouble(null, fixture.srcPos, fixture.indices, STRIDE_XY, true));
    }

    @Test
    void pointInTriangleManagedArraysUseZeroFingerprintScansAcrossRepeatedQueries() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vecClass = host.defineVector2();
        host.definePointInTriangle(PITD_INTERNAL, "D");
        host.definePointInTriangle(PIT_INTERNAL, "F");
        final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);

        final MeshFixture fixture = buildGridMesh(10, 10, STRIDE_XY);
        PointInTriangleAccelerator.registerManagedPositions(fixture.srcPos);
        PointInTriangleAccelerator.registerManagedIndices(fixture.indices);
        final boolean prevHooks = MeshEditMutationPatcher.isArtMeshMutationHooksActive();
        MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(true);
        try {
            // Warm up to promote the mesh into the cached TriangleGrid.
            final Object warmupVec = vecCtor.newInstance(1.25f, 1.75f);
            for (int i = 0; i < 4; i++) {
                assertNotNull(PointInTriangleAccelerator.findDouble(
                        warmupVec, fixture.srcPos, fixture.indices, STRIDE_XY, true));
            }

            PointInTriangleAccelerator.resetFingerprintScanCountForTest();
            for (int q = 0; q < 50; q++) {
                final float qx = (q % 9) + 0.35f;
                final float qy = ((q / 9) % 9) + 0.65f;
                final Object vec = vecCtor.newInstance(qx, qy);
                final Object pitd =
                        PointInTriangleAccelerator.findDouble(vec, fixture.srcPos, fixture.indices, STRIDE_XY, true);
                assertNotNull(pitd);
                assertFalse(pitd == PointInTriangleAccelerator.NULL_SENTINEL);
                assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, pitd, qx, qy, true);

                final Object pit =
                        PointInTriangleAccelerator.findFloat(vec, fixture.srcPos, fixture.indices, STRIDE_XY, false);
                assertNotNull(pit);
                assertFalse(pit == PointInTriangleAccelerator.NULL_SENTINEL);
                assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, pit, qx, qy, false);
            }
            // Outside nearest-weight queries on managed arrays also require 0 fingerprint scans.
            final Object outside = vecCtor.newInstance(25.0f, -4.5f);
            assertNotNull(
                    PointInTriangleAccelerator.findDouble(outside, fixture.srcPos, fixture.indices, STRIDE_XY, false));
            assertNotNull(
                    PointInTriangleAccelerator.findFloat(outside, fixture.srcPos, fixture.indices, STRIDE_XY, false));

            assertEquals(
                    0,
                    PointInTriangleAccelerator.fingerprintScanCountForTest(),
                    "Repeated queries on managed arrays with active hooks must perform 0 fingerprint scans");
        } finally {
            MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(prevHooks);
        }
    }

    @Test
    void pointInTriangleManagedArraysInvalidateImmediatelyOnMutationEvents() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vecClass = host.defineVector2();
        host.definePointInTriangle(PITD_INTERNAL, "D");
        host.definePointInTriangle(PIT_INTERNAL, "F");
        final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);

        final MeshFixture fixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        PointInTriangleAccelerator.registerManagedPositions(fixture.srcPos);
        PointInTriangleAccelerator.registerManagedIndices(fixture.indices);
        final boolean prevHooks = MeshEditMutationPatcher.isArtMeshMutationHooksActive();
        MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(true);
        try {
            // Promote to cached grid.
            final Object probe = vecCtor.newInstance(0.25f, 0.25f);
            for (int i = 0; i < 4; i++) {
                final Object r =
                        PointInTriangleAccelerator.findDouble(probe, fixture.srcPos, fixture.indices, STRIDE_XY, true);
                assertNotNull(r);
                assertFalse(r == PointInTriangleAccelerator.NULL_SENTINEL);
            }

            // 1. Shift all vertex positions in place by +50 and emit onPositionsMutated.
            for (int i = 0; i < fixture.srcPos.length; i += STRIDE_XY) {
                fixture.srcPos[i] += 50.0f;
                fixture.srcPos[i + 1] += 50.0f;
            }
            PointInTriangleAccelerator.onPositionsMutated(fixture.srcPos);

            // Old coordinate must now miss; shifted coordinate must hit with exact barycentrics.
            assertSame(
                    PointInTriangleAccelerator.NULL_SENTINEL,
                    PointInTriangleAccelerator.findDouble(probe, fixture.srcPos, fixture.indices, STRIDE_XY, true));
            final Object shiftedProbe = vecCtor.newInstance(50.25f, 50.25f);
            final Object shiftedHit = PointInTriangleAccelerator.findDouble(
                    shiftedProbe, fixture.srcPos, fixture.indices, STRIDE_XY, true);
            assertNotNull(shiftedHit);
            assertFalse(shiftedHit == PointInTriangleAccelerator.NULL_SENTINEL);
            assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, shiftedHit, 50.25f, 50.25f, true);

            // 2. Replace triangle 0's indices in place and emit onIndicesMutated.
            final int lastTriBase = fixture.indices.length - TRI_STRIDE;
            fixture.indices[0] = fixture.indices[lastTriBase];
            fixture.indices[1] = fixture.indices[lastTriBase + 1];
            fixture.indices[2] = fixture.indices[lastTriBase + 2];
            PointInTriangleAccelerator.onIndicesMutated(fixture.indices);

            final Object rebuiltHit = PointInTriangleAccelerator.findFloat(
                    shiftedProbe, fixture.srcPos, fixture.indices, STRIDE_XY, true);
            // Triangle 0 no longer covers (50.25, 50.25), only triangle 1 (0, 1, 7 -> lower-right vs upper-left).
            // Verify against brute-force containment.
            final int expectedTri = referenceFindInclusive(fixture.srcPos, fixture.indices, STRIDE_XY, 50.25f, 50.25f);
            if (expectedTri < 0) {
                assertSame(PointInTriangleAccelerator.NULL_SENTINEL, rebuiltHit);
            } else {
                assertNotNull(rebuiltHit);
                assertFalse(rebuiltHit == PointInTriangleAccelerator.NULL_SENTINEL);
                assertBarycentricReconstructs(fixture.srcPos, STRIDE_XY, rebuiltHit, 50.25f, 50.25f, false);
            }
        } finally {
            MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(prevHooks);
        }
    }

    @Test
    void pointInTriangleFallsBackToFullFingerprintWhenUnmanagedOrHooksInactive() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vecClass = host.defineVector2();
        host.definePointInTriangle(PITD_INTERNAL, "D");
        final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);

        final boolean prevHooks = MeshEditMutationPatcher.isArtMeshMutationHooksActive();
        try {
            // Case 1: Unmanaged arrays with hooks active must still scan fingerprint and detect silent in-place edits.
            MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(true);
            final MeshFixture unmanaged = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
            final Object probe = vecCtor.newInstance(0.25f, 0.25f);
            for (int i = 0; i < 4; i++) {
                assertNotNull(PointInTriangleAccelerator.findDouble(
                        probe, unmanaged.srcPos, unmanaged.indices, STRIDE_XY, true));
            }
            PointInTriangleAccelerator.resetFingerprintScanCountForTest();
            for (int i = 0; i < unmanaged.srcPos.length; i += STRIDE_XY) {
                unmanaged.srcPos[i] += 20.0f;
                unmanaged.srcPos[i + 1] += 20.0f;
            }
            assertSame(
                    PointInTriangleAccelerator.NULL_SENTINEL,
                    PointInTriangleAccelerator.findDouble(probe, unmanaged.srcPos, unmanaged.indices, STRIDE_XY, true));
            assertTrue(
                    PointInTriangleAccelerator.fingerprintScanCountForTest() > 0,
                    "Unmanaged arrays must fall back to full fingerprint validation");

            // Case 2: Managed arrays when mutation hooks are inactive/rejected must fall back to full fingerprint.
            MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(false);
            final MeshFixture managedDegraded = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
            PointInTriangleAccelerator.registerManagedPositions(managedDegraded.srcPos);
            PointInTriangleAccelerator.registerManagedIndices(managedDegraded.indices);
            for (int i = 0; i < 4; i++) {
                assertNotNull(PointInTriangleAccelerator.findDouble(
                        probe, managedDegraded.srcPos, managedDegraded.indices, STRIDE_XY, true));
            }
            PointInTriangleAccelerator.resetFingerprintScanCountForTest();
            for (int i = 0; i < managedDegraded.srcPos.length; i += STRIDE_XY) {
                managedDegraded.srcPos[i] += 30.0f;
                managedDegraded.srcPos[i + 1] += 30.0f;
            }
            assertSame(
                    PointInTriangleAccelerator.NULL_SENTINEL,
                    PointInTriangleAccelerator.findDouble(
                            probe, managedDegraded.srcPos, managedDegraded.indices, STRIDE_XY, true));
            assertTrue(
                    PointInTriangleAccelerator.fingerprintScanCountForTest() > 0,
                    "Degraded/inactive hooks must fail closed to full fingerprint validation");
        } finally {
            MeshEditMutationPatcher.setArtMeshMutationHooksActiveForTest(prevHooks);
        }
    }

    @Test
    void pointInTriangleNearestWeightGridPruningMatchesBruteForceAcrossEdgeCases() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vecClass = host.defineVector2();
        host.definePointInTriangle(PITD_INTERNAL, "D");
        host.definePointInTriangle(PIT_INTERNAL, "F");
        final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);

        // 1. Dense 25x25 grid (1,152 triangles): promote to cached grid, then compare outside/boundary/near queries.
        final MeshFixture dense = buildGridMesh(25, 25, STRIDE_XY);
        final Object warmup = vecCtor.newInstance(1.25f, 1.25f);
        for (int i = 0; i < 4; i++) {
            assertNotNull(PointInTriangleAccelerator.findDouble(warmup, dense.srcPos, dense.indices, STRIDE_XY, true));
        }

        final float[][] denseQueries = new float[][] {
            {-0.01f, 0.5f},
            {-5.25f, 12.3f},
            {24.001f, 24.001f},
            {35.0f, -10.0f},
            {12.0f, -0.25f},
            {12.0f, 26.5f},
            {0.0f, 0.0f},
            {24.0f, 24.0f},
            {11.5f, 7.25f}
        };
        for (final float[] q : denseQueries) {
            final Object vec = vecCtor.newInstance(q[0], q[1]);
            final Object gotDouble =
                    PointInTriangleAccelerator.findDouble(vec, dense.srcPos, dense.indices, STRIDE_XY, false);
            assertNearestWeightMatchesReference(dense.srcPos, dense.indices, STRIDE_XY, q[0], q[1], gotDouble, true);
            final Object gotFloat =
                    PointInTriangleAccelerator.findFloat(vec, dense.srcPos, dense.indices, STRIDE_XY, false);
            assertNearestWeightMatchesReference(dense.srcPos, dense.indices, STRIDE_XY, q[0], q[1], gotFloat, false);
        }

        // 2. Exact symmetric tie across 24+ triangles (promoted to grid): smallest triangle index must win.
        final float[] tiePos = new float[26 * 2];
        final int[] tieIdx = new int[26 * 3];
        // Triangles 0 and 1 are mirror-symmetric around x = 0; query at (0, -1) has identical weight sums.
        tiePos[0] = -2.0f;
        tiePos[1] = 0.0f;
        tiePos[2] = -1.0f;
        tiePos[3] = 0.0f;
        tiePos[4] = -1.0f;
        tiePos[5] = 1.0f;
        tiePos[6] = 2.0f;
        tiePos[7] = 0.0f;
        tiePos[8] = 1.0f;
        tiePos[9] = 0.0f;
        tiePos[10] = 1.0f;
        tiePos[11] = 1.0f;
        tieIdx[0] = 0;
        tieIdx[1] = 1;
        tieIdx[2] = 2;
        tieIdx[3] = 3;
        tieIdx[4] = 4;
        tieIdx[5] = 5;
        // Include a collinear degenerate triangle at index 2 and 23 distant triangles to exceed grid threshold.
        tiePos[12] = 0.0f;
        tiePos[13] = 0.0f;
        tiePos[14] = 0.5f;
        tiePos[15] = 0.0f;
        tiePos[16] = 1.0f;
        tiePos[17] = 0.0f;
        tieIdx[6] = 6;
        tieIdx[7] = 7;
        tieIdx[8] = 8;
        for (int t = 3; t < 26; t++) {
            final int v = 9 + (t - 3) % 15;
            if (v * 2 + 1 < tiePos.length) {
                tiePos[v * 2] = 10.0f + (t - 3);
                tiePos[v * 2 + 1] = 10.0f;
            }
            tieIdx[t * 3] = 0;
            tieIdx[t * 3 + 1] = 1;
            tieIdx[t * 3 + 2] = 2;
        }
        final Object tieQuery = vecCtor.newInstance(0.0f, -1.0f);
        for (int i = 0; i < 4; i++) {
            final Object gotDouble = PointInTriangleAccelerator.findDouble(tieQuery, tiePos, tieIdx, STRIDE_XY, false);
            assertNearestWeightMatchesReference(tiePos, tieIdx, STRIDE_XY, 0.0f, -1.0f, gotDouble, true);
            assertEquals(0, readIntField(gotDouble.getClass(), gotDouble, "ptIndex1"));
            final Object gotFloat = PointInTriangleAccelerator.findFloat(tieQuery, tiePos, tieIdx, STRIDE_XY, false);
            assertNearestWeightMatchesReference(tiePos, tieIdx, STRIDE_XY, 0.0f, -1.0f, gotFloat, false);
            assertEquals(0, readIntField(gotFloat.getClass(), gotFloat, "ptIndex1"));
        }

        // 3. Sentinel (-1, -1, -1) triangle in promoted mesh must trigger null fallback (preserving native semantics).
        final int[] sentinelIdx = dense.indices.clone();
        sentinelIdx[3] = -1;
        sentinelIdx[4] = -1;
        sentinelIdx[5] = -1;
        final Object outVec = vecCtor.newInstance(-5.0f, -5.0f);
        for (int i = 0; i < 4; i++) {
            assertNull(PointInTriangleAccelerator.findDouble(outVec, dense.srcPos, sentinelIdx, STRIDE_XY, false));
            assertNull(PointInTriangleAccelerator.findFloat(outVec, dense.srcPos, sentinelIdx, STRIDE_XY, false));
        }

        // 4. Non-finite query coordinates must not crash and must return NULL_SENTINEL / null safely.
        final Object nanVec = vecCtor.newInstance(Float.NaN, 1.0f);
        assertSame(
                PointInTriangleAccelerator.NULL_SENTINEL,
                PointInTriangleAccelerator.findDouble(nanVec, dense.srcPos, dense.indices, STRIDE_XY, true));
        assertSame(
                PointInTriangleAccelerator.NULL_SENTINEL,
                PointInTriangleAccelerator.findDouble(nanVec, dense.srcPos, dense.indices, STRIDE_XY, false));
    }

    @Test
    void pointInTriangleAcceleratorHotPathsContainNoPolymorphicMethodHandleInvoke() throws Exception {
        final String resource = "/" + PointInTriangleAccelerator.class.getName().replace('.', '/') + ".class";
        final byte[] classBytes;
        try (var in = PointInTriangleAccelerator.class.getResourceAsStream(resource)) {
            assertNotNull(in, "Could not load PointInTriangleAccelerator.class");
            classBytes = in.readAllBytes();
        }
        final List<String> polymorphicCalls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(classBytes)
                .accept(
                        new org.objectweb.asm.ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if ("java/lang/invoke/MethodHandle".equals(owner) && "invoke".equals(mName)) {
                                            polymorphicCalls.add(name + descriptor + " -> " + mName + mDesc);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertTrue(
                polymorphicCalls.isEmpty(),
                "PointInTriangleAccelerator must use invokeExact instead of polymorphic invoke: " + polymorphicCalls);
    }

    private static int referenceFindInclusive(
            final float[] pos, final int[] indices, final int step, final float qx, final float qy) {
        final int triCount = indices.length / TRI_STRIDE;
        for (int t = 0; t < triCount; t++) {
            final int i0 = indices[t * TRI_STRIDE];
            final int i1 = indices[t * TRI_STRIDE + 1];
            final int i2 = indices[t * TRI_STRIDE + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0) {
                continue;
            }
            if (PointInTriangleAccelerator.isInTriangleInclusive(
                    qx,
                    qy,
                    pos[i0 * step],
                    pos[i0 * step + 1],
                    pos[i1 * step],
                    pos[i1 * step + 1],
                    pos[i2 * step],
                    pos[i2 * step + 1])) {
                return t;
            }
        }
        return -1;
    }

    private static void assertNearestWeightMatchesReference(
            final float[] pos,
            final int[] indices,
            final int step,
            final float qx,
            final float qy,
            final Object actual,
            final boolean isDouble)
            throws Exception {
        final int inclusive = referenceFindInclusive(pos, indices, step, qx, qy);
        int expectedTri = inclusive;
        double expectedW0 = 0.0;
        double expectedW1 = 0.0;
        double expectedW2 = 0.0;
        if (expectedTri >= 0) {
            final int i0 = indices[expectedTri * TRI_STRIDE];
            final int i1 = indices[expectedTri * TRI_STRIDE + 1];
            final int i2 = indices[expectedTri * TRI_STRIDE + 2];
            if (isDouble) {
                final double[] w = new double[3];
                assertTrue(PointInTriangleAccelerator.computeBarycentricDouble(
                        qx,
                        qy,
                        pos[i0 * step],
                        pos[i0 * step + 1],
                        pos[i1 * step],
                        pos[i1 * step + 1],
                        pos[i2 * step],
                        pos[i2 * step + 1],
                        w));
                expectedW0 = w[0];
                expectedW1 = w[1];
                expectedW2 = w[2];
            } else {
                final float[] w = new float[3];
                assertTrue(PointInTriangleAccelerator.computeBarycentricFloat(
                        qx,
                        qy,
                        pos[i0 * step],
                        pos[i0 * step + 1],
                        pos[i1 * step],
                        pos[i1 * step + 1],
                        pos[i2 * step],
                        pos[i2 * step + 1],
                        w));
                expectedW0 = w[0];
                expectedW1 = w[1];
                expectedW2 = w[2];
            }
        } else {
            double minSum = Double.MAX_VALUE;
            float minSumF = Float.MAX_VALUE;
            final double[] wd = new double[3];
            final float[] wf = new float[3];
            final int triCount = indices.length / TRI_STRIDE;
            for (int t = 0; t < triCount; t++) {
                final int i0 = indices[t * TRI_STRIDE];
                final int i1 = indices[t * TRI_STRIDE + 1];
                final int i2 = indices[t * TRI_STRIDE + 2];
                if (isDouble) {
                    if (!PointInTriangleAccelerator.computeBarycentricDouble(
                            qx,
                            qy,
                            pos[i0 * step],
                            pos[i0 * step + 1],
                            pos[i1 * step],
                            pos[i1 * step + 1],
                            pos[i2 * step],
                            pos[i2 * step + 1],
                            wd)) {
                        continue;
                    }
                    final double sum = Math.abs(wd[0]) + Math.abs(wd[1]) + Math.abs(wd[2]);
                    if (sum < minSum) {
                        minSum = sum;
                        expectedTri = t;
                        expectedW0 = wd[0];
                        expectedW1 = wd[1];
                        expectedW2 = wd[2];
                    }
                } else {
                    if (!PointInTriangleAccelerator.computeBarycentricFloat(
                            qx,
                            qy,
                            pos[i0 * step],
                            pos[i0 * step + 1],
                            pos[i1 * step],
                            pos[i1 * step + 1],
                            pos[i2 * step],
                            pos[i2 * step + 1],
                            wf)) {
                        continue;
                    }
                    final float sum = Math.abs(wf[0]) + Math.abs(wf[1]) + Math.abs(wf[2]);
                    if (sum < minSumF) {
                        minSumF = sum;
                        expectedTri = t;
                        expectedW0 = wf[0];
                        expectedW1 = wf[1];
                        expectedW2 = wf[2];
                    }
                }
            }
        }
        assertNotNull(actual);
        assertFalse(actual == PointInTriangleAccelerator.NULL_SENTINEL);
        assertTrue(expectedTri >= 0);
        final Class<?> cls = actual.getClass();
        assertEquals(indices[expectedTri * TRI_STRIDE], readIntField(cls, actual, "ptIndex1"));
        assertEquals(indices[expectedTri * TRI_STRIDE + 1], readIntField(cls, actual, "ptIndex2"));
        assertEquals(indices[expectedTri * TRI_STRIDE + 2], readIntField(cls, actual, "ptIndex3"));
        if (isDouble) {
            assertEquals(expectedW0, readDoubleField(cls, actual, "weight1"), 0.0);
            assertEquals(expectedW1, readDoubleField(cls, actual, "weight2"), 0.0);
            assertEquals(expectedW2, readDoubleField(cls, actual, "weight3"), 0.0);
        } else {
            assertEquals((float) expectedW0, readFloatField(cls, actual, "weight1"), 0.0f);
            assertEquals((float) expectedW1, readFloatField(cls, actual, "weight2"), 0.0f);
            assertEquals((float) expectedW2, readFloatField(cls, actual, "weight3"), 0.0f);
        }
    }

    @Test
    void tryTransformBatchPreservesAffineAndGridMappingsForStridedCoordinates() {
        final MeshFixture fixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XYZW);
        final float[] inputs = new float[] {0.25f, 0.25f, 2.7f, 1.3f, 4.1f, 3.8f};
        final float[] outputs = new float[inputs.length];

        final float[] returned = PointInTriangleAccelerator.tryTransformBatch(
                fixture.srcPos, fixture.dstPos, fixture.indices, STRIDE_XYZW, inputs, outputs);
        assertSame(outputs, returned);
        for (int i = 0; i < inputs.length; i += STRIDE_XY) {
            assertEquals(inputs[i] + SHIFT_X, outputs[i], DELTA_TOLERANCE);
            assertEquals(inputs[i + 1] + SHIFT_Y, outputs[i + 1], DELTA_TOLERANCE);
        }

        assertNull(PointInTriangleAccelerator.tryTransformBatch(
                fixture.srcPos, fixture.dstPos, fixture.indices, STRIDE_XYZW, new float[3], new float[3]));
    }

    @Test
    void tryTransformBatchSupportsInPlaceAliasedOutputsAndEmptyArrays() {
        final MeshFixture fixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XYZW);
        final float[] original = new float[] {0.25f, 0.25f, 2.7f, 1.3f, 4.1f, 3.8f};
        final float[] inPlace = original.clone();

        final float[] returned = PointInTriangleAccelerator.tryTransformBatch(
                fixture.srcPos, fixture.dstPos, fixture.indices, STRIDE_XYZW, inPlace, inPlace);
        assertSame(inPlace, returned);
        for (int i = 0; i < original.length; i += STRIDE_XY) {
            assertEquals(original[i] + SHIFT_X, inPlace[i], DELTA_TOLERANCE);
            assertEquals(original[i + 1] + SHIFT_Y, inPlace[i + 1], DELTA_TOLERANCE);
        }

        final float[] empty = new float[0];
        assertSame(
                empty,
                PointInTriangleAccelerator.tryTransformBatch(
                        fixture.srcPos, fixture.dstPos, fixture.indices, STRIDE_XYZW, empty, empty));
    }

    @Test
    void tryTransformBatchLeavesAliasedBuffersUnchangedOnMidBatchFallback() {
        // Triangle 0 is non-degenerate; triangle 1 is collinear (zero-area) so isInTriangleInclusive matches
        // while computeBarycentricDouble returns false, forcing a mid-batch null fallback on vertex 1.
        final float[] srcPositions = new float[] {
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            2.0f, 0.0f,
            3.0f, 0.0f,
            4.0f, 0.0f
        };
        final float[] dstPositions = new float[] {
            0.0f + SHIFT_X, 0.0f + SHIFT_Y,
            1.0f + SHIFT_X, 0.0f + SHIFT_Y,
            0.0f + SHIFT_X, 1.0f + SHIFT_Y,
            2.0f + SHIFT_X, 0.0f + SHIFT_Y,
            3.0f + SHIFT_X, 0.0f + SHIFT_Y,
            4.0f + SHIFT_X, 0.0f + SHIFT_Y
        };
        final int[] indices = new int[] {0, 1, 2, 3, 4, 5};

        final float[] aliasedInOut = new float[] {0.25f, 0.25f, 3.0f, 0.0f};
        final float[] expectedInOut = aliasedInOut.clone();
        assertNull(PointInTriangleAccelerator.tryTransformBatch(
                srcPositions, dstPositions, indices, STRIDE_XY, aliasedInOut, aliasedInOut));
        assertArrayEquals(expectedInOut, aliasedInOut);

        final float[] meshLengthInputs = new float[] {
            0.25f, 0.25f,
            3.0f, 0.0f,
            0.25f, 0.25f,
            0.25f, 0.25f,
            0.25f, 0.25f,
            0.25f, 0.25f
        };

        final float[] srcCopy = srcPositions.clone();
        assertNull(PointInTriangleAccelerator.tryTransformBatch(
                srcCopy, dstPositions, indices, STRIDE_XY, meshLengthInputs, srcCopy));
        assertArrayEquals(srcPositions, srcCopy);

        final float[] dstCopy = dstPositions.clone();
        assertNull(PointInTriangleAccelerator.tryTransformBatch(
                srcPositions, dstCopy, indices, STRIDE_XY, meshLengthInputs, dstCopy));
        assertArrayEquals(dstPositions, dstCopy);
    }

    @Test
    void tryTransformBatchStagesOutputsAliasingSourceOrDestinationMeshBuffers() {
        final float[] srcPositions = new float[] {
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f
        };
        final float[] dstPositions = new float[] {
            0.0f + SHIFT_X, 0.0f + SHIFT_Y,
            1.0f + SHIFT_X, 0.0f + SHIFT_Y,
            0.0f + SHIFT_X, 1.0f + SHIFT_Y
        };
        final int[] indices = new int[] {0, 1, 2};
        final float[] inputs = new float[] {0.25f, 0.25f, 0.5f, 0.25f, 0.25f, 0.5f};

        final float[] expected = new float[inputs.length];
        assertSame(
                expected,
                PointInTriangleAccelerator.tryTransformBatch(
                        srcPositions, dstPositions, indices, STRIDE_XY, inputs, expected));

        final float[] srcAliased = srcPositions.clone();
        assertSame(
                srcAliased,
                PointInTriangleAccelerator.tryTransformBatch(
                        srcAliased, dstPositions, indices, STRIDE_XY, inputs, srcAliased));
        assertArrayEquals(expected, srcAliased, DELTA_TOLERANCE);

        final float[] dstAliased = dstPositions.clone();
        assertSame(
                dstAliased,
                PointInTriangleAccelerator.tryTransformBatch(
                        srcPositions, dstAliased, indices, STRIDE_XY, inputs, dstAliased));
        assertArrayEquals(expected, dstAliased, DELTA_TOLERANCE);
    }

    @Test
    void autoMeshThinningMatchesReferenceZhangSuenBitIdenticallyAcrossShapesAndImageTypes() {
        final int width = 96;
        final int height = 72;
        final BufferedImage gray = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        final Graphics2D g = gray.createGraphics();
        g.setColor(Color.WHITE);
        // Thick branching hair-like stroke, hollow ring, border-touching bar, and 1px segment.
        g.fillOval(8, 8, 36, 36);
        g.setColor(Color.BLACK);
        g.fillOval(18, 18, 16, 16);
        g.setColor(Color.WHITE);
        g.fillRect(0, 50, 28, 12);
        g.fillPolygon(new int[] {45, 88, 72, 55}, new int[] {6, 18, 66, 40}, 4);
        g.drawLine(4, 68, 40, 68);
        g.dispose();

        final BufferedImage argb = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                argb.setRGB(x, y, gray.getRGB(x, y));
            }
        }

        final byte[] expected = referenceZhangSuenThin(gray);
        final BufferedImage fromGray = AutoMeshThinningAccelerator.tryThin(gray);
        final BufferedImage fromArgb = AutoMeshThinningAccelerator.tryThin(argb);
        assertNotNull(fromGray);
        assertNotNull(fromArgb);
        assertEquals(BufferedImage.TYPE_BYTE_GRAY, fromGray.getType());
        assertEquals(BufferedImage.TYPE_BYTE_GRAY, fromArgb.getType());
        final byte[] actualGray = ((DataBufferByte) fromGray.getRaster().getDataBuffer()).getData();
        final byte[] actualArgb = ((DataBufferByte) fromArgb.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actualGray[i], "gray pixel mismatch at " + i);
            assertEquals(expected[i], actualArgb[i], "argb pixel mismatch at " + i);
        }

        final BufferedImage empty = new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY);
        final BufferedImage emptyOut = AutoMeshThinningAccelerator.tryThin(empty);
        assertNotNull(emptyOut);
        for (final byte px : ((DataBufferByte) emptyOut.getRaster().getDataBuffer()).getData()) {
            assertEquals(0, px);
        }
        assertNull(AutoMeshThinningAccelerator.tryThin(null));
    }

    @Test
    void meshSubdivideMatchesReferenceLinearDeduplicationBitExactly() {
        final float epsilon = 1.0e-6f;
        // Include shared edges, negative coordinates, and vertices separated by 0.4e-6f and 2.5e-6f.
        final float[] positions = new float[] {
            -125.5f,
            -40.25f,
            10.0f,
            -40.25f,
            10.0f,
            80.75f,
            -125.5f,
            80.75f,
            10.0f + 0.4e-6f,
            -40.25f,
            145.25f,
            15.5f,
            10.0f + 2.5e-6f,
            80.75f
        };
        final int[] indices = new int[] {
            0, 1, 2,
            0, 2, 3,
            4, 5, 2,
            1, 5, 6
        };

        for (final int divisions : new int[] {1, 2, 3, 4}) {
            final MeshSubdivideAccelerator.SubdividedMesh fast =
                    MeshSubdivideAccelerator.subdivide(positions, indices, divisions, epsilon);
            final MeshSubdivideAccelerator.SubdividedMesh ref =
                    referenceSubdivide(positions, indices, divisions, epsilon);
            assertNotNull(fast);
            assertArrayEquals(ref.positions(), fast.positions(), "positions mismatch for div=" + divisions);
            assertArrayEquals(ref.indices(), fast.indices(), "indices mismatch for div=" + divisions);
        }

        final MeshSubdivideAccelerator.SubdividedMesh empty =
                MeshSubdivideAccelerator.subdivide(new float[0], new int[0], 2, epsilon);
        assertNotNull(empty);
        assertEquals(0, empty.positions().length);
        assertEquals(0, empty.indices().length);
        assertNull(MeshSubdivideAccelerator.subdivide(positions, indices, 0, epsilon));
    }

    @Test
    void subdivisionUtilsTriangleVertexIndexMatchesReferenceLoop() {
        for (int div = 1; div <= 10; div++) {
            for (int row = -2; row <= div; row++) {
                for (int col = 0; col <= Math.max(0, div - Math.max(0, row)); col++) {
                    int expected = 0;
                    for (int k = 0; k < row; k++) {
                        expected += (div - k + 1);
                    }
                    expected += col;
                    assertEquals(expected, SubdivisionUtilsAccelerator.triangleVertexIndex(div, row, col));
                }
            }
        }
    }

    @Test
    void subdivisionUtilsAcceleratorDirectPathSkipsHostDeformerOnRegularAndHighDensityMeshes() throws Exception {
        final SyntheticSubdivisionHost host =
                new SyntheticSubdivisionHost(getClass().getClassLoader());
        final Object artMesh = new Object();

        // 1. Single isolated triangle (linear barycentric sub-case) across divisions 1, 2, 4, 10.
        final float[] singleSrc = new float[] {0.0f, 0.0f, 4.0f, 0.0f, 1.0f, 3.0f};
        final float[] singleUvs = new float[] {0.0f, 0.0f, 1.0f, 0.0f, 0.25f, 1.0f};
        final float[] singleForm = new float[] {10.0f, -5.0f, 18.0f, -3.0f, 12.0f, 4.0f};
        final int[] singleIdx = new int[] {0, 1, 2};
        for (final int div : new int[] {1, 2, 4, 10}) {
            host.resetDeformerCounts();
            final Object source = host.newSource(singleSrc, singleIdx, singleUvs);
            final Object form = host.newForm(singleForm);
            final Object glMesh = host.newGlMesh();
            assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, artMesh, form, glMesh, div));
            assertEquals(0, host.deformerCtorCount(), "Direct path must skip deformer ctor for div=" + div);
            assertEquals(0, host.deformerApplyFormCount(), "Direct path must skip applyForm for div=" + div);
            assertEquals(0, host.deformerTransformCount(), "Direct path must skip deformerTransform for div=" + div);
            assertEquals(1, host.posBufMarkedCount(glMesh));
            assertEquals(1, host.uvsBufMarkedCount(glMesh));
            assertEquals(1, host.idxBufMarkedCount(glMesh));

            final int pts = ((div + 1) * (div + 2)) / 2;
            final float[] outPos = host.meshPositions(glMesh);
            final float[] outUvs = host.meshUvs(glMesh);
            final int[] outIdx = host.meshIndices(glMesh);
            assertEquals(pts * STRIDE_XY, outPos.length);
            assertEquals(pts * STRIDE_XY, outUvs.length);
            assertEquals(div * div * TRI_STRIDE, outIdx.length);

            int cursor = 0;
            for (int i = 0; i <= div; i++) {
                final float wu = (float) i / (float) div;
                for (int j = 0; j <= div - i; j++) {
                    final float wv = (float) j / (float) div;
                    final float ww = (float) (div - i - j) / (float) div;
                    final float expectedX = (singleForm[0] * wu + singleForm[2] * wv) + singleForm[4] * ww;
                    final float expectedY = (singleForm[1] * wu + singleForm[3] * wv) + singleForm[5] * ww;
                    assertEquals(expectedX, outPos[cursor * 2], DELTA_TOLERANCE);
                    assertEquals(expectedY, outPos[cursor * 2 + 1], DELTA_TOLERANCE);
                    cursor++;
                }
            }
        }

        // 2. High-density non-overlapping 32x32 grid (2,048 triangles) at divisions = 4 and 10.
        final int gridDim = 33;
        final MeshFixture dense = buildGridMesh(gridDim, gridDim, STRIDE_XY);
        final int triCount = dense.indices.length / TRI_STRIDE;
        assertEquals(2048, triCount);
        final float[] denseUvs = new float[dense.srcPos.length];
        final float[] curvedForm = dense.dstPos.clone();
        for (int v = 0; v < dense.srcPos.length / STRIDE_XY; v++) {
            final float x = dense.srcPos[v * STRIDE_XY];
            final float y = dense.srcPos[v * STRIDE_XY + 1];
            denseUvs[v * STRIDE_XY] = x / (gridDim - 1);
            denseUvs[v * STRIDE_XY + 1] = y / (gridDim - 1);
            curvedForm[v * STRIDE_XY] = x + 0.15f * y * y * 0.01f;
            curvedForm[v * STRIDE_XY + 1] = y + (float) Math.sin(x * 0.2) * 0.5f;
        }
        for (final int div : new int[] {4, 10}) {
            host.resetDeformerCounts();
            final Object source = host.newSource(dense.srcPos, dense.indices, denseUvs);
            final Object form = host.newForm(curvedForm);
            final Object glMesh = host.newGlMesh();
            assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(source, artMesh, form, glMesh, div));
            assertEquals(0, host.deformerCtorCount(), "High-density direct path must skip deformer ctor");
            assertEquals(0, host.deformerTransformCount(), "High-density direct path must skip deformerTransform");
            final int expectedPts = triCount * (((div + 1) * (div + 2)) / 2);
            assertEquals(expectedPts * STRIDE_XY, host.meshPositions(glMesh).length);
            assertEquals(expectedPts * STRIDE_XY, host.meshUvs(glMesh).length);
            assertEquals(triCount * div * div * TRI_STRIDE, host.meshIndices(glMesh).length);
        }

        // 3. Empty mesh (triCount == 0) succeeds without constructing deformer; invalid inputs return false.
        host.resetDeformerCounts();
        final Object emptySrc = host.newSource(new float[0], new int[0], new float[0]);
        final Object emptyForm = host.newForm(new float[0]);
        final Object emptyGlMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(emptySrc, artMesh, emptyForm, emptyGlMesh, 3));
        assertEquals(0, host.deformerCtorCount());
        assertEquals(0, host.meshPositions(emptyGlMesh).length);
        assertEquals(1, host.posBufMarkedCount(emptyGlMesh));

        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(emptySrc, artMesh, emptyForm, emptyGlMesh, 0));
        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(emptySrc, artMesh, emptyForm, emptyGlMesh, -2));
        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(null, artMesh, emptyForm, emptyGlMesh, 2));
        final Object badIdxSrc = host.newSource(singleSrc, new int[] {0, 1, 99}, singleUvs);
        assertFalse(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                badIdxSrc, artMesh, host.newForm(singleForm), host.newGlMesh(), 2));
    }

    @Test
    void subdivisionUtilsAcceleratorFallsBackViaInvokeExactOnDegenerateOverlappingAndMismatchedMeshes()
            throws Exception {
        final SyntheticSubdivisionHost host =
                new SyntheticSubdivisionHost(getClass().getClassLoader());
        final Object artMesh = new Object();
        final int div = 3;
        final int ptsPerTri = ((div + 1) * (div + 2)) / 2;

        // 1. Zero-area collinear triangle triggers erased invokeExact host deformer fallback.
        final float[] degSrc = new float[] {0.0f, 0.0f, 1.0f, 0.0f, 2.0f, 0.0f};
        final float[] degUvs = new float[] {0.0f, 0.0f, 0.5f, 0.0f, 1.0f, 0.0f};
        final int[] degIdx = new int[] {0, 1, 2};
        host.resetDeformerCounts();
        final Object degMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                host.newSource(degSrc, degIdx, degUvs), artMesh, host.newForm(degSrc.clone()), degMesh, div));
        assertEquals(1, host.deformerCtorCount());
        assertEquals(1, host.deformerApplyFormCount());
        assertEquals(ptsPerTri, host.deformerTransformCount());
        assertEquals(degSrc[4] + SHIFT_X, host.meshPositions(degMesh)[0], DELTA_TOLERANCE);
        assertEquals(degSrc[5] + SHIFT_Y, host.meshPositions(degMesh)[1], DELTA_TOLERANCE);

        // 2. Shared-edge folded (self-overlapping) triangles trigger fallback.
        final float[] foldSrc = new float[] {0.0f, 0.0f, 2.0f, 0.0f, 1.0f, 2.0f, 1.0f, 1.0f};
        final float[] foldUvs = new float[] {0.0f, 0.0f, 1.0f, 0.0f, 0.5f, 1.0f, 0.5f, 0.5f};
        final int[] foldIdx = new int[] {0, 1, 2, 0, 1, 3};
        host.resetDeformerCounts();
        final Object foldMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                host.newSource(foldSrc, foldIdx, foldUvs), artMesh, host.newForm(foldSrc.clone()), foldMesh, div));
        assertEquals(1, host.deformerCtorCount());
        assertEquals(2 * ptsPerTri, host.deformerTransformCount());

        // 3. Disjoint-vertex crossing (self-overlapping) triangles trigger fallback.
        final float[] crossSrc = new float[] {0.0f, 0.0f, 3.0f, 0.0f, 1.5f, 3.0f, 0.0f, 2.0f, 3.0f, 2.0f, 1.5f, -1.0f};
        final float[] crossUvs = new float[crossSrc.length];
        final int[] crossIdx = new int[] {0, 1, 2, 3, 4, 5};
        host.resetDeformerCounts();
        final Object crossMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                host.newSource(crossSrc, crossIdx, crossUvs), artMesh, host.newForm(crossSrc.clone()), crossMesh, div));
        assertEquals(1, host.deformerCtorCount());
        assertEquals(2 * ptsPerTri, host.deformerTransformCount());

        // 4. Mismatched formPositions length triggers fallback.
        final float[] okSrc = new float[] {0.0f, 0.0f, 2.0f, 0.0f, 0.0f, 2.0f};
        final float[] shortForm = new float[] {0.0f, 0.0f, 2.0f, 0.0f};
        host.resetDeformerCounts();
        final Object mismatchMesh = host.newGlMesh();
        assertTrue(SubdivisionUtilsAccelerator.tryBuildSubdividedMesh(
                host.newSource(okSrc, new int[] {0, 1, 2}, degUvs),
                artMesh,
                host.newForm(shortForm),
                mismatchMesh,
                div));
        assertEquals(1, host.deformerCtorCount());
        assertEquals(ptsPerTri, host.deformerTransformCount());
    }

    @Test
    void autoMeshContourWhitePixelScanMatchesGetRgbAcrossImageTypes() {
        final int width = 64;
        final int height = 48;
        final int[] types =
                new int[] {BufferedImage.TYPE_BYTE_GRAY, BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_INT_RGB};
        for (final int type : types) {
            final BufferedImage empty = new BufferedImage(width, height, type);
            assertEquals(-1L, AutoMeshContourAccelerator.findFirstWhitePixelPacked(empty, width, height));
            assertFalse(AutoMeshContourAccelerator.isWhitePixel(empty, 10, 12));

            empty.setRGB(37, 29, 0xFFFFFFFF);
            empty.setRGB(5, 40, 0xFFFFFFFF);
            final long packed = AutoMeshContourAccelerator.findFirstWhitePixelPacked(empty, width, height);
            assertEquals(37, (int) (packed >>> 32));
            assertEquals(29, (int) packed);
            assertTrue(AutoMeshContourAccelerator.isWhitePixel(empty, 37, 29));
            assertFalse(AutoMeshContourAccelerator.isWhitePixel(empty, 36, 29));
        }
    }

    private static MeshSubdivideAccelerator.SubdividedMesh referenceSubdivide(
            final float[] positions, final int[] indices, final int divisions, final float epsilon) {
        final List<float[]> rawPoints = new java.util.ArrayList<>();
        final List<Integer> rawIndices = new java.util.ArrayList<>();
        final int triCount = indices.length / 3;
        for (int t = 0; t < triCount; t++) {
            final int i0 = indices[t * 3];
            final int i1 = indices[t * 3 + 1];
            final int i2 = indices[t * 3 + 2];
            final float x0 = positions[i0 * 2];
            final float y0 = positions[i0 * 2 + 1];
            final float x1 = positions[i1 * 2];
            final float y1 = positions[i1 * 2 + 1];
            final float x2 = positions[i2 * 2];
            final float y2 = positions[i2 * 2 + 1];
            final int base = rawPoints.size();
            for (int i = 0; i <= divisions; i++) {
                for (int j = 0; j <= divisions; j++) {
                    if (i + j <= divisions) {
                        final int k = divisions - (i + j);
                        final float u = (float) i / (float) divisions;
                        final float v = (float) j / (float) divisions;
                        final float w = (float) k / (float) divisions;
                        rawPoints.add(new float[] {(x0 * u + x1 * v) + x2 * w, (y0 * u + y1 * v) + y2 * w});
                    }
                }
            }
            for (int i = 0; i <= divisions - 1; i++) {
                for (int j = 0; j <= divisions - i - 1; j++) {
                    final int p0 = SubdivisionUtilsAccelerator.triangleVertexIndex(divisions, i, j);
                    final int p1 = p0 + 1;
                    final int p2 = SubdivisionUtilsAccelerator.triangleVertexIndex(divisions, i + 1, j);
                    rawIndices.add(base + p0);
                    rawIndices.add(base + p1);
                    rawIndices.add(base + p2);
                }
            }
            for (int i = 0; i <= divisions - 2; i++) {
                for (int j = 0; j <= divisions - i - 2; j++) {
                    final int p0 = SubdivisionUtilsAccelerator.triangleVertexIndex(divisions, i, j + 1);
                    final int p1 = SubdivisionUtilsAccelerator.triangleVertexIndex(divisions, i + 1, j + 1);
                    final int p2 = p1 - 1;
                    rawIndices.add(base + p0);
                    rawIndices.add(base + p1);
                    rawIndices.add(base + p2);
                }
            }
        }
        final List<float[]> unique = new java.util.ArrayList<>();
        final int[] remap = new int[rawPoints.size()];
        for (int idx = 0; idx < rawPoints.size(); idx++) {
            final float[] p = rawPoints.get(idx);
            int found = -1;
            for (int u = 0; u < unique.size(); u++) {
                final float[] q = unique.get(u);
                if (Math.abs(q[0] - p[0]) + Math.abs(q[1] - p[1]) < epsilon) {
                    found = u;
                    break;
                }
            }
            if (found < 0) {
                found = unique.size();
                unique.add(p);
            }
            remap[idx] = found;
        }
        final float[] outPos = new float[unique.size() * 2];
        for (int u = 0; u < unique.size(); u++) {
            outPos[u * 2] = unique.get(u)[0];
            outPos[u * 2 + 1] = unique.get(u)[1];
        }
        final int[] outIdx = new int[rawIndices.size()];
        for (int i = 0; i < rawIndices.size(); i++) {
            outIdx[i] = remap[rawIndices.get(i)];
        }
        return new MeshSubdivideAccelerator.SubdividedMesh(outPos, outIdx);
    }

    private static byte[] referenceZhangSuenThin(final BufferedImage source) {
        final int w = source.getWidth();
        final int h = source.getHeight();
        final byte[] grid = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (source.getRGB(x, y) == 0xFFFFFFFF) {
                    grid[y * w + x] = (byte) 0xFF;
                }
            }
        }
        final int[][] dirs = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};
        boolean c1;
        boolean c2;
        do {
            c1 = referenceThinPass(grid, w, h, dirs, true);
            c2 = referenceThinPass(grid, w, h, dirs, false);
        } while (c1 || c2);
        return grid;
    }

    private static boolean referenceThinPass(
            final byte[] grid, final int w, final int h, final int[][] dirs, final boolean first) {
        final java.util.List<Integer> del = new java.util.ArrayList<>();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final int idx = y * w + x;
                if (grid[idx] == 0) {
                    continue;
                }
                final boolean[] black = new boolean[8];
                int blackCount = 0;
                for (int d = 0; d < 8; d++) {
                    final int nx = x + dirs[d][0];
                    final int ny = y + dirs[d][1];
                    black[d] = nx < 0 || nx >= w || ny < 0 || ny >= h || grid[ny * w + nx] == 0;
                    if (black[d]) {
                        blackCount++;
                    }
                }
                if (blackCount < 2 || blackCount > 6) {
                    continue;
                }
                int transitions = 0;
                for (int d = 0; d < 8; d++) {
                    if (black[d] && !black[(d + 1) % 8]) {
                        transitions++;
                    }
                }
                if (transitions != 1) {
                    continue;
                }
                final boolean ok = first
                        ? (black[0] || black[2] || black[4]) && (black[2] || black[4] || black[6])
                        : (black[0] || black[2] || black[6]) && (black[0] || black[4] || black[6]);
                if (ok) {
                    del.add(idx);
                }
            }
        }
        for (final int idx : del) {
            grid[idx] = 0;
        }
        return !del.isEmpty();
    }

    @Test
    void topologyPrimitivesPreserveEmptyContractsAndGridBounds() {
        assertNull(EditableMeshTopologyOptimizer.buildIncidentEdgeMatrix(null, List.of()));
        assertEquals(0, EditableMeshTopologyOptimizer.buildIncidentEdgeMatrix(List.of(), List.of()).length);
        final long[] emptyEdgeTable = EditableMeshTopologyOptimizer.buildUndirectedEdgeTable(List.of());
        assertTrue(emptyEdgeTable.length > 0);
        assertFalse(EditableMeshTopologyOptimizer.containsUndirectedEdge(emptyEdgeTable, 0, 1));
        final int[] dims = MeshArrayFingerprint.gridDimensions(4.0, 2.0, 24);
        assertTrue(dims[0] >= 4 && dims[1] >= 4);
    }

    @Test
    void edgeLookupFastHandlesBothVertexOrdersSelfLoopsAbsentAndNullMesh() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> edgeTypeClass = host.defineEdgeType();
        final Class<?> edgeClass = host.defineMEdge();
        final Class<?> pointClass = host.defineMPoint();
        final Class<?> meshClass = host.defineEditableMesh();

        final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Object userType = edgeTypeClass.getField("USER_TRIANGULATION").get(null);
        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class, int.class, long.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Constructor<?> meshCtor = meshClass.getConstructor(List.class, List.class, int.class, int.class);

        final List<Object> points = List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 100L),
                pointCtor.newInstance(1.0f, 0.0f, 1, 101L),
                pointCtor.newInstance(1.0f, 1.0f, 2, 102L),
                pointCtor.newInstance(0.0f, 1.0f, 3, 103L));
        final Object edge01 = edgeCtor.newInstance(0, 1, userType);
        final Object edge12 = edgeCtor.newInstance(1, 2, autoType);
        final Object edge03 = edgeCtor.newInstance(0, 3, userType);
        final List<Object> edges = List.of(edge01, edge12, edge03);
        final Object mesh = meshCtor.newInstance(points, edges, 1, 1);

        // Ascending and descending vertex orders must resolve identically.
        assertEquals(0, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 1));
        assertEquals(0, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 1, 0));
        assertSame(edge01, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, 1));
        assertSame(edge01, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 1, 0));

        assertEquals(1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 1, 2));
        assertEquals(1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 1));
        assertSame(edge12, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 1, 2));
        assertSame(edge12, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 2, 1));

        assertEquals(2, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 3));
        assertEquals(2, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 3, 0));
        assertSame(edge03, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, 3));
        assertSame(edge03, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 3, 0));

        // Self-loops must return -1 / NO_MATCH_SENTINEL.
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 0));
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 2));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, 0));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 2, 2));

        // Absent pairs in either order, negative indices, and out-of-range indices must miss cleanly.
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 2));
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 0));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, 2));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 2, 0));

        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, -1, 0));
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, -1));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.getEdgeFast(mesh, -1, 0));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, -1));

        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 3, 99));
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 99, 3));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.getEdgeFast(mesh, 3, 99));
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.getEdgeFast(mesh, 99, 3));

        // Null mesh must signal fallback.
        assertEquals(Integer.MIN_VALUE, EditableMeshTopologyOptimizer.getEdgeIndexFast(null, 0, 1));
        assertEquals(Integer.MIN_VALUE, EditableMeshTopologyOptimizer.getEdgeIndexFast(null, 1, 0));
        assertNull(EditableMeshTopologyOptimizer.getEdgeFast(null, 0, 1));
        assertNull(EditableMeshTopologyOptimizer.getEdgeFast(null, 1, 0));
    }

    @Test
    void findSimilarEdgeFastDetectsCollinearNeighborsAcrossEndpointOrderings() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> edgeTypeClass = host.defineEdgeType();
        final Class<?> edgeClass = host.defineMEdge();
        final Class<?> pointClass = host.defineMPoint();
        final Class<?> meshClass = host.defineEditableMesh();

        final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class, int.class, long.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Constructor<?> meshCtor = meshClass.getConstructor(List.class, List.class, int.class, int.class);
        final float minRequiredDeg = 5.0f;

        // 1. u == i2 and other > i2 (midpoint has index 2 > i2 == 1).
        final List<Object> highOtherPoints = List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 300L),
                pointCtor.newInstance(2.0f, 0.0f, 1, 301L),
                pointCtor.newInstance(1.0f, 0.0f, 2, 302L));
        final Object highOtherMesh =
                meshCtor.newInstance(highOtherPoints, List.of(edgeCtor.newInstance(1, 2, normalType)), 1, 1);
        assertEquals(2, EditableMeshTopologyOptimizer.findSimilarEdgeFast(highOtherMesh, 0, 1, minRequiredDeg));

        // 2. other < i1 (midpoint has index 0 < i1 == 1 < i2 == 2), incident to i1 and to i2.
        final List<Object> lowOtherPoints = List.of(
                pointCtor.newInstance(1.0f, 0.0f, 0, 310L),
                pointCtor.newInstance(0.0f, 0.0f, 1, 311L),
                pointCtor.newInstance(2.0f, 0.0f, 2, 312L));
        final Object lowOtherInc1 =
                meshCtor.newInstance(lowOtherPoints, List.of(edgeCtor.newInstance(0, 1, normalType)), 1, 1);
        assertEquals(0, EditableMeshTopologyOptimizer.findSimilarEdgeFast(lowOtherInc1, 1, 2, minRequiredDeg));
        final Object lowOtherInc2 =
                meshCtor.newInstance(lowOtherPoints, List.of(edgeCtor.newInstance(0, 2, normalType)), 1, 1);
        assertEquals(0, EditableMeshTopologyOptimizer.findSimilarEdgeFast(lowOtherInc2, 1, 2, minRequiredDeg));

        // 3. i1 < other < i2 (midpoint has index 1 between i1 == 0 and i2 == 2), incident to i1 and to i2.
        final List<Object> midOtherPoints = List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 320L),
                pointCtor.newInstance(1.0f, 0.0f, 1, 321L),
                pointCtor.newInstance(2.0f, 0.0f, 2, 322L));
        final Object midOtherInc1 =
                meshCtor.newInstance(midOtherPoints, List.of(edgeCtor.newInstance(0, 1, normalType)), 1, 1);
        assertEquals(1, EditableMeshTopologyOptimizer.findSimilarEdgeFast(midOtherInc1, 0, 2, minRequiredDeg));
        final Object midOtherInc2 =
                meshCtor.newInstance(midOtherPoints, List.of(edgeCtor.newInstance(1, 2, normalType)), 1, 1);
        assertEquals(1, EditableMeshTopologyOptimizer.findSimilarEdgeFast(midOtherInc2, 0, 2, minRequiredDeg));

        // 4. Non-collinear incident edges (including u == i2, other > i2) must not match.
        final List<Object> nonCollinearPoints = List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 330L),
                pointCtor.newInstance(2.0f, 0.0f, 1, 331L),
                pointCtor.newInstance(1.0f, 1.0f, 2, 332L));
        final Object nonCollinearMesh = meshCtor.newInstance(
                nonCollinearPoints,
                List.of(edgeCtor.newInstance(0, 2, normalType), edgeCtor.newInstance(1, 2, normalType)),
                1,
                1);
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.findSimilarEdgeFast(nonCollinearMesh, 0, 1, minRequiredDeg));

        // 5. Auto-triangulation edges must be excluded even when collinear with u == i2, other > i2.
        final Object autoEdgeMesh =
                meshCtor.newInstance(highOtherPoints, List.of(edgeCtor.newInstance(1, 2, autoType)), 1, 1);
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.findSimilarEdgeFast(autoEdgeMesh, 0, 1, minRequiredDeg));

        // 6. Exact, reversed exact (u == i2, v == i1), and degenerate self-loop edges must be skipped.
        final Object degenerateOnlyMesh = meshCtor.newInstance(
                highOtherPoints,
                List.of(
                        edgeCtor.newInstance(0, 1, normalType),
                        edgeCtor.newInstance(1, 0, normalType),
                        edgeCtor.newInstance(0, 0, normalType),
                        edgeCtor.newInstance(1, 1, normalType)),
                1,
                1);
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.findSimilarEdgeFast(degenerateOnlyMesh, 0, 1, minRequiredDeg));

        final Object degeneratePlusMatchMesh = meshCtor.newInstance(
                highOtherPoints,
                List.of(
                        edgeCtor.newInstance(0, 1, normalType),
                        edgeCtor.newInstance(1, 0, normalType),
                        edgeCtor.newInstance(0, 0, normalType),
                        edgeCtor.newInstance(1, 1, normalType),
                        edgeCtor.newInstance(1, 2, normalType)),
                1,
                1);
        assertEquals(
                2, EditableMeshTopologyOptimizer.findSimilarEdgeFast(degeneratePlusMatchMesh, 0, 1, minRequiredDeg));
    }

    @Test
    void strictEdgeVersionRebuildsOnInPlaceEdgeMutationsInteriorSwapsAndScopeTransitions() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> edgeTypeClass = host.defineEdgeType();
        final Class<?> edgeClass = host.defineMEdge();
        final Class<?> pointClass = host.defineMPoint();
        final Class<?> meshClass = host.defineEditableMesh();

        final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Object userType = edgeTypeClass.getField("USER_TRIANGULATION").get(null);
        final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class, int.class, long.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Constructor<?> meshCtor = meshClass.getConstructor(List.class, List.class, int.class, int.class);

        final Field edgeIndex1 = edgeClass.getDeclaredField("index1");
        final Field edgeIndex2 = edgeClass.getDeclaredField("index2");
        final Field edgeTypeField = edgeClass.getDeclaredField("type");
        final Field edgeVersionField = meshClass.getDeclaredField("edgeEditVersion");
        edgeIndex1.setAccessible(true);
        edgeIndex2.setAccessible(true);
        edgeTypeField.setAccessible(true);
        edgeVersionField.setAccessible(true);

        final List<Object> points = List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 200L),
                pointCtor.newInstance(1.0f, 0.0f, 1, 201L),
                pointCtor.newInstance(2.0f, 0.0f, 2, 202L),
                pointCtor.newInstance(2.0f, 1.0f, 3, 203L),
                pointCtor.newInstance(1.0f, 1.0f, 4, 204L),
                pointCtor.newInstance(0.0f, 1.0f, 5, 205L));
        final List<Object> edges = new java.util.ArrayList<>(List.of(
                edgeCtor.newInstance(0, 1, normalType),
                edgeCtor.newInstance(1, 2, normalType),
                edgeCtor.newInstance(2, 3, userType),
                edgeCtor.newInstance(3, 4, normalType),
                edgeCtor.newInstance(4, 5, normalType)));
        final Object mesh = meshCtor.newInstance(points, edges, 1, 1);

        EditableMeshTopologyOptimizer.resetBuildCountForTest();
        assertEquals(0, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 1));
        assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 1. In-place MEdge endpoint mutation with bumped edgeVer must rebuild instead of adopting version.
        edgeIndex1.setInt(edges.get(1), 0);
        edgeIndex2.setInt(edges.get(1), 4);
        edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 1, 2));
        assertEquals(1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 4));
        assertEquals(2, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 2. In-place MEdge EdgeType mutation with bumped edgeVer must rebuild and update excludeTriangulation.
        assertEquals(0, EditableMeshTopologyOptimizer.findExistingEdgeIndex(mesh, 0, 1, true));
        edgeTypeField.set(edges.get(0), autoType);
        edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
        assertSame(
                EditableMeshTopologyOptimizer.NO_MATCH_SENTINEL,
                EditableMeshTopologyOptimizer.findExistingEdgeIndex(mesh, 0, 1, true));
        assertEquals(0, EditableMeshTopologyOptimizer.findExistingEdgeIndex(mesh, 0, 1, false));
        assertEquals(3, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 3. Interior edge object swap (index 3 is neither 0, mid=2, nor last=4) with bumped edgeVer must rebuild.
        final Object swappedEdge = edgeCtor.newInstance(0, 5, normalType);
        edges.set(3, swappedEdge);
        edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
        assertEquals(-1, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 3, 4));
        assertEquals(3, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 0, 5));
        assertSame(swappedEdge, EditableMeshTopologyOptimizer.getEdgeFast(mesh, 0, 5));
        assertEquals(4, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 4. Active addEdge scope reuses unchanged cache in O(1) across setEdgeUpdated() and incremental append.
        EditableMeshTopologyOptimizer.onAddEdgeEnter(mesh);
        edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
        EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
        assertEquals(3, EditableMeshTopologyOptimizer.findExistingEdgeIndex(mesh, 0, 5, true));
        assertEquals(4, EditableMeshTopologyOptimizer.fullBuildCountForTest());
        edges.add(edgeCtor.newInstance(2, 5, normalType));
        EditableMeshTopologyOptimizer.onEdgeAdded(mesh, 5);
        EditableMeshTopologyOptimizer.onAddEdgeExit(mesh);
        assertEquals(5, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 5));
        assertEquals(4, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 5. External onEdgeUpdated outside addEdge scope invalidates cached topology immediately.
        EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
        assertEquals(5, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 5));
        assertEquals(5, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 6. Rejected addEdge (returns null after bumping edgeVer) must not adopt the bumped version.
        EditableMeshTopologyOptimizer.onAddEdgeEnter(mesh);
        edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
        EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
        assertEquals(5, EditableMeshTopologyOptimizer.findExistingEdgeIndex(mesh, 2, 5, true));
        assertEquals(5, EditableMeshTopologyOptimizer.fullBuildCountForTest());
        EditableMeshTopologyOptimizer.onEdgeAdded(mesh, null);
        EditableMeshTopologyOptimizer.onAddEdgeExit(mesh);
        assertEquals(5, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 5));
        assertEquals(6, EditableMeshTopologyOptimizer.fullBuildCountForTest());

        // 7. Exception exit from addEdge pops scope so a later onEdgeUpdated still invalidates the cache.
        EditableMeshTopologyOptimizer.onAddEdgeEnter(mesh);
        EditableMeshTopologyOptimizer.onAddEdgeExit(mesh);
        EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
        assertEquals(5, EditableMeshTopologyOptimizer.getEdgeIndexFast(mesh, 2, 5));
        assertEquals(7, EditableMeshTopologyOptimizer.fullBuildCountForTest());
    }

    @Test
    void transformerIsFailClosedOnUnrelatedAndMalformedClasses() {
        final MeshEditAccelerationTransformer transformer = new MeshEditAccelerationTransformer();
        assertNull(transformer.transform(
                getClass().getClassLoader(), "com/example/UnrelatedClass", null, null, new byte[] {1, 2, 3}));
        assertEquals(MeshEditAccelerationTransformer.Outcome.NOT_APPLICABLE, transformer.outcome());

        final ClassWriter malformed = new ClassWriter(0);
        malformed.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                MeshEditGeometryPatcher.MESH_UTILS_INTERNAL,
                null,
                "java/lang/Object",
                null);
        malformed.visitEnd();
        final byte[] malformedBytes = malformed.toByteArray();

        assertNull(transformer.transform(
                getClass().getClassLoader(), MeshEditGeometryPatcher.MESH_UTILS_INTERNAL, null, null, malformedBytes));
        assertEquals(
                MeshEditAccelerationTransformer.Outcome.SHAPE_REJECTED,
                transformer.outcomeFor(MeshEditGeometryPatcher.MESH_UTILS_INTERNAL));
        assertFalse(transformer
                .diagnosticFor(MeshEditGeometryPatcher.MESH_UTILS_INTERNAL)
                .isEmpty());
    }

    @Test
    void overlayCacheUsesZeroScanEpochWhenTopologyPatchedAndFallsBackWhenUnpatched() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> edgeTypeClass = host.defineEdgeType();
        final Class<?> edgeClass = host.defineMEdge();
        final Class<?> pointClass = host.defineMPoint();
        final Class<?> meshClass = host.defineEditableMesh();

        final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
        final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class, int.class, long.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Constructor<?> meshCtor = meshClass.getConstructor(List.class, List.class, int.class, int.class);

        final List<Object> points = new java.util.ArrayList<>(List.of(
                pointCtor.newInstance(0.0f, 0.0f, 0, 1L),
                pointCtor.newInstance(1.0f, 0.0f, 1, 2L),
                pointCtor.newInstance(0.0f, 1.0f, 2, 3L)));
        final List<Object> edges = new java.util.ArrayList<>(List.of(edgeCtor.newInstance(0, 1, normalType)));
        final Object mesh = meshCtor.newInstance(points, edges, 1, 1);

        final Object entity = new Object();
        final Object baseSetting = new Object();
        final Object drawSetting = new Object();

        final boolean previousPatched = MeshEditTopologyPatcher.isEditableMeshPatched();
        try {
            // 1. Topology instrumentation active -> O(1) epoch hits perform 0 point/edge digest scans.
            MeshEditTopologyPatcher.setEditableMeshPatched(true);
            EditableMeshRenderOptimizer.recordOverlayUpdate(entity, mesh, baseSetting, drawSetting);
            EditableMeshRenderOptimizer.resetScanCountsForTest();
            for (int i = 0; i < 5; i++) {
                assertTrue(
                        EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            }
            assertEquals(0, EditableMeshRenderOptimizer.pointDigestScanCountForTest());
            assertEquals(0, EditableMeshRenderOptimizer.edgeDigestScanCountForTest());

            // 2. Topology invalidation events immediately invalidate overlay cache without version bumps.
            EditableMeshTopologyOptimizer.invalidateMesh(mesh);
            assertFalse(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            EditableMeshRenderOptimizer.recordOverlayUpdate(entity, mesh, baseSetting, drawSetting);
            assertTrue(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));

            EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
            assertFalse(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            EditableMeshRenderOptimizer.recordOverlayUpdate(entity, mesh, baseSetting, drawSetting);
            assertTrue(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));

            EditableMeshTopologyOptimizer.onTypedEdgeChecked(mesh, 0);
            assertFalse(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            EditableMeshRenderOptimizer.recordOverlayUpdate(entity, mesh, baseSetting, drawSetting);
            assertTrue(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));

            // 3. SHAPE_REJECTED on GEditableMesh2 disables epoch tracking and forces full digest fallback.
            final ClassWriter malformedMesh = new ClassWriter(0);
            malformedMesh.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            malformedMesh.visitEnd();
            final MeshEditAccelerationTransformer transformer = new MeshEditAccelerationTransformer();
            assertNull(transformer.transform(
                    getClass().getClassLoader(),
                    MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL,
                    null,
                    null,
                    malformedMesh.toByteArray()));
            assertFalse(MeshEditTopologyPatcher.isEditableMeshPatched());

            EditableMeshRenderOptimizer.resetScanCountsForTest();
            assertTrue(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            assertEquals(1, EditableMeshRenderOptimizer.pointDigestScanCountForTest());
            assertEquals(1, EditableMeshRenderOptimizer.edgeDigestScanCountForTest());

            // Silent in-place point mutation without epoch callback must be detected by fallback digest scan.
            points.set(0, pointCtor.newInstance(9.0f, -4.0f, 0, 1L));
            assertFalse(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
            EditableMeshRenderOptimizer.recordOverlayUpdate(entity, mesh, baseSetting, drawSetting);
            assertTrue(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));

            // Silent in-place edge mutation without epoch callback must be detected by fallback digest scan.
            edges.set(0, edgeCtor.newInstance(0, 1, autoType));
            assertFalse(EditableMeshRenderOptimizer.isOverlayCacheValid(entity, mesh, baseSetting, drawSetting, null));
        } finally {
            EditableMeshRenderOptimizer.invalidateRenderState(entity);
            MeshEditTopologyPatcher.setEditableMeshPatched(previousPatched);
        }
    }

    @Test
    void topologyCoordinateEpochSkipsDigestScansAndFallsBackOnShapeRejected() throws Exception {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> vec2Class = host.defineVector2();
        final Class<?> edgeTypeClass = host.defineEdgeType();
        final Class<?> edgeClass = host.defineMEdge();
        final Class<?> pointClass = host.defineMPoint();
        final Class<?> meshClass = host.defineEditableMesh();

        final Object normalType = edgeTypeClass.getField("NORMAL").get(null);
        final Constructor<?> vec2Ctor = vec2Class.getConstructor(float.class, float.class);
        final Constructor<?> pointCtor = pointClass.getConstructor(float.class, float.class, int.class, long.class);
        final Constructor<?> edgeCtor = edgeClass.getConstructor(int.class, int.class, edgeTypeClass);
        final Constructor<?> meshCtor = meshClass.getConstructor(List.class, List.class, int.class, int.class);
        final Field edgeVersionField = meshClass.getDeclaredField("edgeEditVersion");
        final Field posVersionField = meshClass.getDeclaredField("posEditVersion");
        edgeVersionField.setAccessible(true);
        posVersionField.setAccessible(true);

        final List<Object> points = new java.util.ArrayList<>();
        final List<Object> edges = new java.util.ArrayList<>();
        final int verticalEdgeCount = 25;
        for (int k = 0; k < verticalEdgeCount; k++) {
            final float x = k * 2.0f;
            final int bottomIdx = k * 2;
            final int topIdx = bottomIdx + 1;
            points.add(pointCtor.newInstance(x, 0.0f, bottomIdx, 1000L + bottomIdx));
            points.add(pointCtor.newInstance(x, 2.0f, topIdx, 1000L + topIdx));
            edges.add(edgeCtor.newInstance(bottomIdx, topIdx, normalType));
        }
        final int ptAIdx = points.size();
        points.add(pointCtor.newInstance(1.0f, 1.0f, ptAIdx, 2000L));
        final int ptBIdx = points.size();
        points.add(pointCtor.newInstance(3.0f, 1.0f, ptBIdx, 2001L));
        final int ptCIdx = points.size();
        points.add(pointCtor.newInstance(1.0f, 3.0f, ptCIdx, 2002L));
        final int ptDIdx = points.size();
        points.add(pointCtor.newInstance(3.0f, 3.0f, ptDIdx, 2003L));
        final int collinearIdx = points.size();
        points.add(pointCtor.newInstance(4.0f, 4.0f, collinearIdx, 2004L));

        final Object mesh = meshCtor.newInstance(points, edges, 1, 1);
        final Object p1Cross = vec2Ctor.newInstance(1.0f, 1.0f);
        final Object p1Clear = vec2Ctor.newInstance(1.0f, 3.0f);

        final boolean previousPatched = MeshEditTopologyPatcher.isEditableMeshPatched();
        try {
            // 1. Patched mode: repeated checkCrossFast and findSimilarEdgeFast perform 0 point digest scans.
            MeshEditTopologyPatcher.setEditableMeshPatched(true);
            EditableMeshTopologyOptimizer.resetBuildCountForTest();
            EditableMeshTopologyOptimizer.resetPointDigestScanCountForTest();

            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(1, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            for (int i = 0; i < 4; i++) {
                assertEquals(
                        1,
                        EditableMeshTopologyOptimizer.checkCrossFast(
                                mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
                assertEquals(
                        0,
                        EditableMeshTopologyOptimizer.checkCrossFast(
                                mesh, p1Clear, ptCIdx, ptDIdx, false, false, null, false, 1.0f));
                assertEquals(5, EditableMeshTopologyOptimizer.findSimilarEdgeFast(mesh, 4, collinearIdx, 1.0f));
            }
            assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(1, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            // 2. Interleaved addEdge scope, onEdgeUpdated, onEdgeAdded, and onTypedEdgeChecked avoid redundant
            // coordinate/grid reloads and digest scans.
            EditableMeshTopologyOptimizer.onAddEdgeEnter(mesh);
            edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
            EditableMeshTopologyOptimizer.onEdgeUpdated(mesh);
            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            edges.add(edgeCtor.newInstance(ptCIdx, ptDIdx, normalType));
            EditableMeshTopologyOptimizer.onEdgeAdded(mesh, edges.size() - 1);
            EditableMeshTopologyOptimizer.onAddEdgeExit(mesh);
            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(5, EditableMeshTopologyOptimizer.findSimilarEdgeFast(mesh, 4, collinearIdx, 1.0f));
            EditableMeshTopologyOptimizer.onTypedEdgeChecked(mesh, edges.size() - 1);
            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(1, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            // 3. External onMeshMutated before onEdgeAdded must not be masked by incremental edge callbacks.
            points.set(3, pointCtor.newInstance(2.0f, 0.5f, 3, 1003L));
            EditableMeshRenderOptimizer.onMeshMutated(mesh);
            edges.add(edgeCtor.newInstance(ptAIdx, ptCIdx, normalType));
            edgeVersionField.setInt(mesh, edgeVersionField.getInt(mesh) + 1);
            EditableMeshTopologyOptimizer.onEdgeAdded(mesh, edges.size() - 1);
            assertEquals(
                    0,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(2, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            // 4. posVersion bump immediately reloads coordinates and spatial grid.
            points.set(3, pointCtor.newInstance(2.0f, 2.0f, 3, 1003L));
            posVersionField.setInt(mesh, posVersionField.getInt(mesh) + 1);
            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(1, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(3, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            // 5. invalidateMesh drops index and reloads coordinates on next query.
            points.set(3, pointCtor.newInstance(2.0f, 0.5f, 3, 1003L));
            EditableMeshTopologyOptimizer.invalidateMesh(mesh);
            assertEquals(
                    0,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(2, EditableMeshTopologyOptimizer.fullBuildCountForTest());
            assertEquals(4, EditableMeshTopologyOptimizer.coordLoadCountForTest());
            assertEquals(0, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());

            // 6. SHAPE_REJECTED on GEditableMesh2 disables epoch trust and falls back to computePointDigest,
            // detecting silent in-place coordinate edits without posVersion bumps.
            final ClassWriter malformedMesh = new ClassWriter(0);
            malformedMesh.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            malformedMesh.visitEnd();
            final MeshEditAccelerationTransformer transformer = new MeshEditAccelerationTransformer();
            assertNull(transformer.transform(
                    getClass().getClassLoader(),
                    MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL,
                    null,
                    null,
                    malformedMesh.toByteArray()));
            assertFalse(MeshEditTopologyPatcher.isEditableMeshPatched());

            assertEquals(
                    0,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(1, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());
            assertEquals(4, EditableMeshTopologyOptimizer.coordLoadCountForTest());

            points.set(3, pointCtor.newInstance(2.0f, 2.0f, 3, 1003L));
            assertEquals(
                    1,
                    EditableMeshTopologyOptimizer.checkCrossFast(
                            mesh, p1Cross, ptAIdx, ptBIdx, false, false, null, false, 1.0f));
            assertEquals(2, EditableMeshTopologyOptimizer.pointDigestScanCountForTest());
            assertEquals(5, EditableMeshTopologyOptimizer.coordLoadCountForTest());
        } finally {
            EditableMeshTopologyOptimizer.invalidateMesh(mesh);
            MeshEditTopologyPatcher.setEditableMeshPatched(previousPatched);
        }
    }

    @Test
    void compiledFieldSnapshotterDetectsAllPrimitivesAndColorsWithoutRetainingReflectFields() throws Throwable {
        final SyntheticHostLoader host = new SyntheticHostLoader(getClass().getClassLoader());
        final Class<?> cColorCls = host.defineCColor();
        final Constructor<?> cColorCtor = cColorCls.getConstructor(float.class, float.class, float.class, float.class);
        final Field rField = cColorCls.getDeclaredField("r");
        rField.setAccessible(true);

        final Object color = cColorCtor.newInstance(0.2f, 0.4f, 0.6f, 1.0f);
        final AllPrimitivesSetting setting = new AllPrimitivesSetting(color);
        final long baseline = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertEquals(baseline, EditableMeshRenderOptimizer.snapshotDigestForTest(setting));

        // Static field mutations must be ignored.
        AllPrimitivesSetting.staticCounter++;
        assertEquals(baseline, EditableMeshRenderOptimizer.snapshotDigestForTest(setting));

        // Every non-static primitive field mutation must change the digest.
        setting.intVal++;
        final long afterInt = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(baseline == afterInt);

        setting.floatVal += 0.5f;
        final long afterFloat = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterInt == afterFloat);

        setting.boolVal = !setting.boolVal;
        final long afterBool = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterFloat == afterBool);

        setting.longVal += 100L;
        final long afterLong = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterBool == afterLong);

        setting.doubleVal += 1.25;
        final long afterDouble = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterLong == afterDouble);

        setting.shortVal++;
        final long afterShort = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterDouble == afterShort);

        setting.byteVal++;
        final long afterByte = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterShort == afterByte);

        setting.charVal++;
        final long afterChar = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterByte == afterChar);

        // In-place CColor component mutation must change the digest even when object identity is unchanged.
        rField.setFloat(color, 0.9f);
        final long afterColorMutation = EditableMeshRenderOptimizer.snapshotDigestForTest(setting);
        assertFalse(afterChar == afterColorMutation);

        // Also verify a strongly-typed CColor field (FieldKind.CCOLOR fast path) detects in-place component mutation.
        final Class<?> typedHolderCls = host.defineTypedColorSetting();
        final Object typedHolder = typedHolderCls.getConstructor(cColorCls).newInstance(color);
        final long typedBefore = EditableMeshRenderOptimizer.snapshotDigestForTest(typedHolder);
        assertEquals(typedBefore, EditableMeshRenderOptimizer.snapshotDigestForTest(typedHolder));
        rField.setFloat(color, 0.15f);
        final long typedAfter = EditableMeshRenderOptimizer.snapshotDigestForTest(typedHolder);
        assertFalse(typedBefore == typedAfter);

        // Verify FieldSnapshotter class retains no java.lang.reflect.Field references.
        for (final Class<?> nested : EditableMeshRenderOptimizer.class.getDeclaredClasses()) {
            if ("FieldSnapshotter".equals(nested.getSimpleName()) || "FieldSlot".equals(nested.getSimpleName())) {
                for (final Field f : nested.getDeclaredFields()) {
                    assertFalse(
                            f.getType() == Field.class || f.getType() == Field[].class,
                            "Hot-path snapshotter must not retain java.lang.reflect.Field: " + f);
                }
            }
        }
    }

    @SuppressWarnings("unused")
    private static final class AllPrimitivesSetting {
        static int staticCounter = 1;
        int intVal = 1;
        float floatVal = 1.5f;
        boolean boolVal = true;
        long longVal = 10L;
        double doubleVal = 2.5;
        short shortVal = 3;
        byte byteVal = 4;
        char charVal = 'A';
        Object color;

        AllPrimitivesSetting(final Object color) {
            this.color = color;
        }
    }

    @Test
    void singlePointQueriesDeferGridBuildUntilRepeatedWhileBatchBuildsEagerly() throws Throwable {
        final SyntheticHostLoader host = new SyntheticHostLoader(MeshEditAccelerationParityTest.class.getClassLoader());
        final Class<?> vecCls = host.defineVector2();
        final Constructor<?> vecCtor = vecCls.getConstructor(float.class, float.class);
        final Class<?> pitdCls = host.definePointInTriangle(PITD_INTERNAL, "D");
        final Class<?> pitCls = host.definePointInTriangle(PIT_INTERNAL, "F");
        assertNotNull(pitdCls);
        assertNotNull(pitCls);

        final MeshFixture strictFixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        final Object queryInside = vecCtor.newInstance(2.25f, 2.75f);
        final Object queryOutside = vecCtor.newInstance(OUTSIDE_OFFSET + 2.25f, OUTSIDE_OFFSET + 2.75f);
        final int[] outTri = new int[TRI_STRIDE];
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY));
        assertEquals(
                1,
                PointInTriangleAccelerator.findStrictTriangle(
                        strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY, queryInside, outTri));
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY));
        assertEquals(
                0,
                PointInTriangleAccelerator.findStrictTriangle(
                        strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY, queryOutside, outTri));
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY));
        assertEquals(
                1,
                PointInTriangleAccelerator.findStrictTriangle(
                        strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY, queryInside, outTri));
        assertTrue(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                strictFixture.srcPos(), strictFixture.indices(), STRIDE_XY));

        final MeshFixture floatFixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        final Object float1 = PointInTriangleAccelerator.findFloat(
                queryInside, floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY, false);
        assertNotNull(float1);
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY));
        assertSame(
                PointInTriangleAccelerator.NULL_SENTINEL,
                PointInTriangleAccelerator.findFloat(
                        queryOutside, floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY, true));
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY));
        final Object float3 = PointInTriangleAccelerator.findFloat(
                queryInside, floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY, false);
        assertNotNull(float3);
        assertTrue(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                floatFixture.srcPos(), floatFixture.indices(), STRIDE_XY));
        assertBarycentricReconstructs(floatFixture.srcPos(), STRIDE_XY, float3, 2.25f, 2.75f, false);

        final MeshFixture doubleFixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        final Object dbl1 = PointInTriangleAccelerator.findDouble(
                queryInside, doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY, false);
        assertNotNull(dbl1);
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY));
        assertNotNull(PointInTriangleAccelerator.findDouble(
                queryInside, doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY, false));
        assertFalse(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY));
        final Object dbl3 = PointInTriangleAccelerator.findDouble(
                queryInside, doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY, false);
        assertNotNull(dbl3);
        assertTrue(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                doubleFixture.srcPos(), doubleFixture.indices(), STRIDE_XY));
        assertBarycentricReconstructs(doubleFixture.srcPos(), STRIDE_XY, dbl3, 2.25f, 2.75f, true);

        final MeshFixture batchFixture = buildGridMesh(GRID_COLS, GRID_ROWS, STRIDE_XY);
        final float[] batchOut = new float[2];
        assertNotNull(PointInTriangleAccelerator.tryTransformBatch(
                batchFixture.srcPos(),
                batchFixture.dstPos(),
                batchFixture.indices(),
                STRIDE_XY,
                new float[] {2.25f, 2.75f},
                batchOut));
        assertTrue(PointInTriangleAccelerator.hasCachedGridForCurrentThread(
                batchFixture.srcPos(), batchFixture.indices(), STRIDE_XY));
    }

    @Test
    void polygonMakerAcceleratorMatchesHostReferenceSemantics() {
        final java.util.Random rng = new java.util.Random(42L);
        final int pointCount = 240;
        final double mergeRadius = 4.5;
        final java.util.ArrayList<java.awt.geom.Point2D.Double> refPoints = new java.util.ArrayList<>(pointCount);
        final java.util.ArrayList<java.awt.geom.Point2D.Double> accPoints = new java.util.ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            final double x = rng.nextDouble() * 40.0;
            final double y = rng.nextDouble() * 40.0;
            refPoints.add(new java.awt.geom.Point2D.Double(x, y));
            accPoints.add(new java.awt.geom.Point2D.Double(x, y));
        }

        final double distSq = mergeRadius * mergeRadius;
        final java.util.ArrayList<java.awt.geom.Point2D.Double> work = new java.util.ArrayList<>(refPoints);
        while (!work.isEmpty()) {
            final java.awt.geom.Point2D.Double p = work.remove(0);
            final java.util.ArrayList<java.awt.geom.Point2D.Double> near = new java.util.ArrayList<>();
            for (final java.awt.geom.Point2D.Double q : work) {
                if (q.distanceSq(p) < distSq) {
                    near.add(q);
                }
            }
            if (!near.isEmpty()) {
                final java.awt.geom.Point2D.Double target = new java.awt.geom.Point2D.Double(p.x, p.y);
                p.setLocation(target);
                for (final java.awt.geom.Point2D.Double q : near) {
                    q.setLocation(target);
                    work.remove(q);
                }
            }
        }
        assertTrue(AutoMeshPolygonMakerAccelerator.tryMergeClosePoints(accPoints, mergeRadius));
        assertEquals(refPoints, accPoints);

        final java.awt.geom.Point2D.Double p0 = new java.awt.geom.Point2D.Double(1.0, 2.0);
        final java.awt.geom.Point2D.Double p1 = new java.awt.geom.Point2D.Double(1.0, 2.0);
        final java.awt.geom.Point2D.Double p2 = new java.awt.geom.Point2D.Double(5.0, 6.0);
        final java.awt.geom.Point2D.Double p3 = new java.awt.geom.Point2D.Double(1.0, 2.0);
        final java.util.ArrayList<java.awt.geom.Point2D.Double> cyclic =
                new java.util.ArrayList<>(java.util.List.of(p0, p1, p2, p3));
        assertTrue(AutoMeshPolygonMakerAccelerator.tryCompactAdjacentDuplicates(cyclic));
        assertEquals(2, cyclic.size());
        assertEquals(p2, cyclic.get(0));
        assertEquals(p3, cyclic.get(1));

        final int w = 16;
        final int h = 12;
        final short[] labelsA = new short[w * h];
        final short[] labelsB = new short[w * h];
        labelsA[5 + 4 * w] = 3;
        labelsA[11 + 8 * w] = 7;
        System.arraycopy(labelsA, 0, labelsB, 0, labelsA.length);
        final byte[] distA = new byte[w * h];
        final byte[] distB = new byte[w * h];
        java.util.Arrays.fill(distA, (byte) -1);
        java.util.Arrays.fill(distB, (byte) -1);
        final SyntheticDistanceMap accDist = new SyntheticDistanceMap(true, labelsA, distA, w, h);
        assertTrue(AutoMeshPolygonMakerAccelerator.tryComputeDistanceMap(accDist));
        referenceDistanceMap(true, labelsB, distB, w, h, 250);
        assertArrayEquals(distB, distA);
        assertArrayEquals(labelsB, labelsA);

        final short[] dilateA = new short[w * h];
        final short[] dilateB = new short[w * h];
        dilateA[4 + 4 * w] = 2;
        dilateA[10 + 7 * w] = 5;
        System.arraycopy(dilateA, 0, dilateB, 0, dilateA.length);
        final SyntheticLabelMap labelMap = new SyntheticLabelMap(dilateA, w, h);
        final SyntheticPolygonMaker maker = new SyntheticPolygonMaker(labelMap);
        assertTrue(AutoMeshPolygonMakerAccelerator.tryExpandLabels(maker, w, h, 2));
        referenceExpandLabels(dilateB, w, h, 2);
        assertArrayEquals(dilateB, dilateA);
        assertTrue(labelMap.h);

        final SyntheticRegionMap regionMap = new SyntheticRegionMap(maker, w, h);
        final java.awt.image.BufferedImage mask = AutoMeshContourAccelerator.tryBuildRegionMask(regionMap, 2);
        assertNotNull(mask);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final int expected = (dilateA[x + y * w] & 0xFFFF) == 2 ? 0xFFFFFFFF : 0xFF000000;
                assertEquals(expected, mask.getRGB(x, y));
            }
        }
    }

    private static void referenceDistanceMap(
            final boolean flag, final short[] labels, final byte[] dist, final int w, final int h, final int maxDist) {
        for (int y = 0; y < h; y++) {
            for (int x = 1; x < w; x++) {
                if (((labels[x + y * w] & 0xFFFF) != 0) == flag) {
                    dist[x + y * w] = 0;
                }
            }
            for (int x = 1; x < w; x++) {
                referenceRelax(flag, labels, dist, x + y * w, (x - 1) + y * w, maxDist);
            }
            for (int x = w - 2; x >= 0; x--) {
                referenceRelax(flag, labels, dist, x + y * w, (x + 1) + y * w, maxDist);
            }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 1; y < h; y++) {
                referenceRelax(flag, labels, dist, x + y * w, x + (y - 1) * w, maxDist);
            }
            for (int y = h - 2; y >= 0; y--) {
                referenceRelax(flag, labels, dist, x + y * w, x + (y + 1) * w, maxDist);
            }
        }
    }

    private static void referenceRelax(
            final boolean flag, final short[] labels, final byte[] dist, final int idx, final int nei, final int max) {
        final int cur = dist[idx] & 0xFF;
        final int nd = dist[nei] & 0xFF;
        if (nd + 1 < cur) {
            dist[idx] = (byte) Math.min(nd + 1, max);
            if (flag) {
                labels[idx] = labels[nei];
            }
        }
    }

    private static void referenceExpandLabels(final short[] data, final int w, final int h, final int r) {
        for (int y = 0; y < h; y++) {
            int carry = data[y * w] & 0xFFFF;
            int d = 0;
            for (int x = 1; x < w; x++) {
                final int cur = data[x + y * w] & 0xFFFF;
                if (d > r) {
                    d = 0;
                    carry = cur;
                } else if (cur == 0 && carry != 0) {
                    data[x + y * w] = (short) carry;
                } else {
                    carry = cur;
                    d = 0;
                }
                d++;
            }
            carry = data[(w - 1) + y * w] & 0xFFFF;
            d = 0;
            for (int x = w - 2; x >= 0; x--) {
                final int cur = data[x + y * w] & 0xFFFF;
                if (d > r) {
                    d = 0;
                    carry = cur;
                } else if (cur == 0 && carry != 0) {
                    data[x + y * w] = (short) carry;
                } else {
                    carry = cur;
                    d = 0;
                }
                d++;
            }
        }
        for (int x = 0; x < w; x++) {
            int carry = data[x] & 0xFFFF;
            int d = 0;
            for (int y = 1; y < h; y++) {
                final int cur = data[x + y * w] & 0xFFFF;
                if (d > r) {
                    d = 0;
                    carry = cur;
                } else if (cur == 0 && carry != 0) {
                    data[x + y * w] = (short) carry;
                } else {
                    carry = cur;
                    d = 0;
                }
                d++;
            }
            carry = data[x + (h - 1) * w] & 0xFFFF;
            d = 0;
            for (int y = h - 2; y >= 0; y--) {
                final int cur = data[x + y * w] & 0xFFFF;
                if (d > r) {
                    d = 0;
                    carry = cur;
                } else if (cur == 0 && carry != 0) {
                    data[x + y * w] = (short) carry;
                } else {
                    carry = cur;
                    d = 0;
                }
                d++;
            }
        }
    }

    @SuppressWarnings("unused")
    private static final class SyntheticDistanceMap {
        private static final int i = 250;
        private final boolean b;
        private final short[] c;
        private final byte[] d;
        private final int e;
        private final int f;

        SyntheticDistanceMap(final boolean b, final short[] c, final byte[] d, final int e, final int f) {
            this.b = b;
            this.c = c;
            this.d = d;
            this.e = e;
            this.f = f;
        }
    }

    @SuppressWarnings("unused")
    private static final class SyntheticLabelMap {
        final short[] a;
        final int b;
        final int c;
        boolean h;

        SyntheticLabelMap(final short[] a, final int b, final int c) {
            this.a = a;
            this.b = b;
            this.c = c;
        }
    }

    @SuppressWarnings("unused")
    private static final class SyntheticPolygonMaker {
        final SyntheticLabelMap j;

        SyntheticPolygonMaker(final SyntheticLabelMap j) {
            this.j = j;
        }
    }

    @SuppressWarnings("unused")
    public static final class SyntheticRegionMap {
        private final SyntheticPolygonMaker b;
        private final int width;
        private final int height;

        SyntheticRegionMap(final SyntheticPolygonMaker b, final int width, final int height) {
            this.b = b;
            this.width = width;
            this.height = height;
        }

        public int j() {
            return width;
        }

        public int k() {
            return height;
        }

        public int a(final int x, final int y) {
            return b.j.a[x + y * width] & 0xFFFF;
        }
    }

    private static void assertBarycentricReconstructs(
            final float[] pos,
            final int step,
            final Object result,
            final float expectedX,
            final float expectedY,
            final boolean isDouble)
            throws Exception {
        final Class<?> cls = result.getClass();
        final int i0 = readIntField(cls, result, "ptIndex1");
        final int i1 = readIntField(cls, result, "ptIndex2");
        final int i2 = readIntField(cls, result, "ptIndex3");
        final double w0 = isDouble ? readDoubleField(cls, result, "weight1") : readFloatField(cls, result, "weight1");
        final double w1 = isDouble ? readDoubleField(cls, result, "weight2") : readFloatField(cls, result, "weight2");
        final double w2 = isDouble ? readDoubleField(cls, result, "weight3") : readFloatField(cls, result, "weight3");
        final double rx = w0 * pos[i0 * step] + w1 * pos[i1 * step] + w2 * pos[i2 * step];
        final double ry = w0 * pos[i0 * step + 1] + w1 * pos[i1 * step + 1] + w2 * pos[i2 * step + 1];
        assertEquals(expectedX, rx, DOUBLE_TOLERANCE);
        assertEquals(expectedY, ry, DOUBLE_TOLERANCE);
    }

    private static int readIntField(final Class<?> cls, final Object target, final String name)
            throws ReflectiveOperationException {
        final Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(target);
    }

    private static float readFloatField(final Class<?> cls, final Object target, final String name)
            throws ReflectiveOperationException {
        final Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(target);
    }

    private static double readDoubleField(final Class<?> cls, final Object target, final String name)
            throws ReflectiveOperationException {
        final Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.getDouble(target);
    }

    private static MeshFixture buildGridMesh(final int cols, final int rows, final int stride) {
        final int vertexCount = cols * rows;
        final float[] src = new float[vertexCount * stride];
        final float[] dst = new float[vertexCount * stride];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final int off = (r * cols + c) * stride;
                src[off] = c * CELL_SCALE;
                src[off + 1] = r * CELL_SCALE;
                dst[off] = src[off] + SHIFT_X;
                dst[off + 1] = src[off + 1] + SHIFT_Y;
            }
        }
        final int quads = (cols - 1) * (rows - 1);
        final int[] indices = new int[quads * 2 * TRI_STRIDE];
        int p = 0;
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                final int v00 = r * cols + c;
                final int v10 = v00 + 1;
                final int v01 = v00 + cols;
                final int v11 = v01 + 1;
                indices[p++] = v00;
                indices[p++] = v10;
                indices[p++] = v11;
                indices[p++] = v00;
                indices[p++] = v11;
                indices[p++] = v01;
            }
        }
        return new MeshFixture(src, dst, indices);
    }

    private record MeshFixture(float[] srcPos, float[] dstPos, int[] indices) {}

    private static final class SyntheticHostLoader extends ClassLoader {

        SyntheticHostLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> defineVector2() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    GVEC2_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "x", "F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "y", "F", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, GVEC2_INTERNAL, "x", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, GVEC2_INTERNAL, "y", "F");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitGetter(cw, "getX", "x");
            emitGetter(cw, "getY", "y");
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GVEC2_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> definePointInTriangle(final String internalName, final String weightDesc) {
            final String desc = "(I" + weightDesc + "I" + weightDesc + "I" + weightDesc + ")V";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
            for (int k = 1; k <= TRI_STRIDE; k++) {
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ptIndex" + k, "I", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "weight" + k, weightDesc, null, null)
                        .visitEnd();
            }
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", desc, null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            int slot = 1;
            final int loadOp = "D".equals(weightDesc) ? Opcodes.DLOAD : Opcodes.FLOAD;
            final int slotStep = "D".equals(weightDesc) ? 2 : 1;
            for (int k = 1; k <= TRI_STRIDE; k++) {
                init.visitVarInsn(Opcodes.ALOAD, 0);
                init.visitVarInsn(Opcodes.ILOAD, slot++);
                init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "ptIndex" + k, "I");
                init.visitVarInsn(Opcodes.ALOAD, 0);
                init.visitVarInsn(loadOp, slot);
                init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "weight" + k, weightDesc);
                slot += slotStep;
            }
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineEdgeType() {
            final String desc = "L" + MEDGE_TYPE_INTERNAL + ";";
            final String arrayDesc = "[" + desc;
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_ENUM,
                    MEDGE_TYPE_INTERNAL,
                    "Ljava/lang/Enum<" + desc + ">;",
                    "java/lang/Enum",
                    null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM,
                            "AUTO_TRIANGULATION",
                            desc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM,
                            "USER_TRIANGULATION",
                            desc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM,
                            "NORMAL",
                            desc,
                            null,
                            null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC,
                            "$VALUES",
                            arrayDesc,
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, MEDGE_TYPE_INTERNAL);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitLdcInsn("AUTO_TRIANGULATION");
            clinit.visitInsn(Opcodes.ICONST_0);
            clinit.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, MEDGE_TYPE_INTERNAL, "<init>", "(Ljava/lang/String;I)V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MEDGE_TYPE_INTERNAL, "AUTO_TRIANGULATION", desc);

            clinit.visitTypeInsn(Opcodes.NEW, MEDGE_TYPE_INTERNAL);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitLdcInsn("USER_TRIANGULATION");
            clinit.visitInsn(Opcodes.ICONST_1);
            clinit.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, MEDGE_TYPE_INTERNAL, "<init>", "(Ljava/lang/String;I)V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MEDGE_TYPE_INTERNAL, "USER_TRIANGULATION", desc);

            clinit.visitTypeInsn(Opcodes.NEW, MEDGE_TYPE_INTERNAL);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitLdcInsn("NORMAL");
            clinit.visitInsn(Opcodes.ICONST_2);
            clinit.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, MEDGE_TYPE_INTERNAL, "<init>", "(Ljava/lang/String;I)V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MEDGE_TYPE_INTERNAL, "NORMAL", desc);

            clinit.visitInsn(Opcodes.ICONST_3);
            clinit.visitTypeInsn(Opcodes.ANEWARRAY, MEDGE_TYPE_INTERNAL);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitInsn(Opcodes.ICONST_0);
            clinit.visitFieldInsn(Opcodes.GETSTATIC, MEDGE_TYPE_INTERNAL, "AUTO_TRIANGULATION", desc);
            clinit.visitInsn(Opcodes.AASTORE);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitInsn(Opcodes.ICONST_1);
            clinit.visitFieldInsn(Opcodes.GETSTATIC, MEDGE_TYPE_INTERNAL, "USER_TRIANGULATION", desc);
            clinit.visitInsn(Opcodes.AASTORE);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitInsn(Opcodes.ICONST_2);
            clinit.visitFieldInsn(Opcodes.GETSTATIC, MEDGE_TYPE_INTERNAL, "NORMAL", desc);
            clinit.visitInsn(Opcodes.AASTORE);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, MEDGE_TYPE_INTERNAL, "$VALUES", arrayDesc);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "(Ljava/lang/String;I)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor values =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "values", "()" + arrayDesc, null, null);
            values.visitCode();
            values.visitFieldInsn(Opcodes.GETSTATIC, MEDGE_TYPE_INTERNAL, "$VALUES", arrayDesc);
            values.visitMethodInsn(Opcodes.INVOKEVIRTUAL, arrayDesc, "clone", "()Ljava/lang/Object;", false);
            values.visitTypeInsn(Opcodes.CHECKCAST, arrayDesc);
            values.visitInsn(Opcodes.ARETURN);
            values.visitMaxs(0, 0);
            values.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(MEDGE_TYPE_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineMEdge() {
            final String edgeTypeDesc = "L" + MEDGE_TYPE_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    MEDGE_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE, "index1", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "index2", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "type", edgeTypeDesc, null, null).visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(II" + edgeTypeDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, MEDGE_INTERNAL, "index1", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, MEDGE_INTERNAL, "index2", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, MEDGE_INTERNAL, "type", edgeTypeDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitFieldGetter(cw, MEDGE_INTERNAL, "getIndex1", "index1", "I", Opcodes.IRETURN);
            emitFieldGetter(cw, MEDGE_INTERNAL, "getIndex2", "index2", "I", Opcodes.IRETURN);
            emitFieldGetter(cw, MEDGE_INTERNAL, "getType", "type", edgeTypeDesc, Opcodes.ARETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(MEDGE_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineMPoint() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    MPOINT_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "x", "F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "y", "F", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "index", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "pointUid", "J", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FFIJ)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, MPOINT_INTERNAL, "x", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, MPOINT_INTERNAL, "y", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, MPOINT_INTERNAL, "index", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.LLOAD, 4);
            init.visitFieldInsn(Opcodes.PUTFIELD, MPOINT_INTERNAL, "pointUid", "J");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitFieldGetter(cw, MPOINT_INTERNAL, "getX", "x", "F", Opcodes.FRETURN);
            emitFieldGetter(cw, MPOINT_INTERNAL, "getY", "y", "F", Opcodes.FRETURN);
            emitFieldGetter(cw, MPOINT_INTERNAL, "getIndex", "index", "I", Opcodes.IRETURN);
            emitFieldGetter(cw, MPOINT_INTERNAL, "getPointUid", "pointUid", "J", Opcodes.LRETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(MPOINT_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineEditableMesh() {
            final String listDesc = "Ljava/util/List;";
            final String edgeDesc = "L" + MEDGE_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    GEDITABLE_MESH2_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "points", listDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "edges", listDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "edgeEditVersion", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "posEditVersion", "I", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + listDesc + listDesc + "II)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, GEDITABLE_MESH2_INTERNAL, "points", listDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, GEDITABLE_MESH2_INTERNAL, "edges", listDesc);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, GEDITABLE_MESH2_INTERNAL, "edgeEditVersion", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 4);
            init.visitFieldInsn(Opcodes.PUTFIELD, GEDITABLE_MESH2_INTERNAL, "posEditVersion", "I");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitFieldGetter(cw, GEDITABLE_MESH2_INTERNAL, "getPoints", "points", listDesc, Opcodes.ARETURN);
            emitFieldGetter(cw, GEDITABLE_MESH2_INTERNAL, "getEdges", "edges", listDesc, Opcodes.ARETURN);
            emitFieldGetter(
                    cw, GEDITABLE_MESH2_INTERNAL, "get_edge_edit_version", "edgeEditVersion", "I", Opcodes.IRETURN);
            emitFieldGetter(
                    cw, GEDITABLE_MESH2_INTERNAL, "get_postion_edit_version", "posEditVersion", "I", Opcodes.IRETURN);

            final MethodVisitor removeEdge = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "removeEdge", "(" + edgeDesc + ")V", null, null);
            removeEdge.visitCode();
            removeEdge.visitVarInsn(Opcodes.ALOAD, 0);
            removeEdge.visitFieldInsn(Opcodes.GETFIELD, GEDITABLE_MESH2_INTERNAL, "edges", listDesc);
            removeEdge.visitVarInsn(Opcodes.ALOAD, 1);
            removeEdge.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, "java/util/List", "remove", "(Ljava/lang/Object;)Z", true);
            removeEdge.visitInsn(Opcodes.POP);
            removeEdge.visitInsn(Opcodes.RETURN);
            removeEdge.visitMaxs(0, 0);
            removeEdge.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GEDITABLE_MESH2_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineCColor() {
            final String internal = "com/live2d/type/CColor";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE, "r", "F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "g", "F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "b", "F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "a", "F", null, null).visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FFFF)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "r", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "g", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 3);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "b", "F");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 4);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "a", "F");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitFieldGetter(cw, internal, "getRed", "r", "F", Opcodes.FRETURN);
            emitFieldGetter(cw, internal, "getGreen", "g", "F", Opcodes.FRETURN);
            emitFieldGetter(cw, internal, "getBlue", "b", "F", Opcodes.FRETURN);
            emitFieldGetter(cw, internal, "getAlpha", "a", "F", Opcodes.FRETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(internal.replace('/', '.'), bytes, 0, bytes.length);
        }

        Class<?> defineTypedColorSetting() {
            final String internal = "com/live2d/cubism/view/TypedColorSetting";
            final String colorDesc = "Lcom/live2d/type/CColor;";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "color", colorDesc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + colorDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "color", colorDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(internal.replace('/', '.'), bytes, 0, bytes.length);
        }

        private static void emitFieldGetter(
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

        private static void emitGetter(final ClassWriter cw, final String methodName, final String fieldName) {
            emitFieldGetter(cw, GVEC2_INTERNAL, methodName, fieldName, "F", Opcodes.FRETURN);
        }
    }

    private static final class SyntheticSubdivisionHost extends ClassLoader {

        private static final String SOURCE_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
        private static final String FORM_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";
        private static final String GL_MESH_INTERNAL = OptimizationMeshHostNames.GL_MESH_CLASS.replace('.', '/');
        private static final String FLOAT_BUF_INTERNAL = OptimizationMeshHostNames.FLOAT_BUF_CLASS.replace('.', '/');
        private static final String INT_BUF_INTERNAL = OptimizationMeshHostNames.INT_BUF_CLASS.replace('.', '/');
        private static final String DEFORMER_INTERNAL =
                OptimizationMeshHostNames.SUBDIV_DEFORMER_CLASS.replace('.', '/');
        private static final String MARK_UPDATED = OptimizationMeshHostNames.MARK_BUFFER_UPDATED;
        private static final String APPLY_FORM = OptimizationMeshHostNames.DEFORMER_APPLY_FORM;

        private final Class<?> sourceClass;
        private final Class<?> formClass;
        private final Class<?> glMeshClass;
        private final Class<?> deformerClass;

        SyntheticSubdivisionHost(final ClassLoader parent) {
            super(parent);
            defineVector2();
            defineBufferClass(FLOAT_BUF_INTERNAL);
            defineBufferClass(INT_BUF_INTERNAL);
            this.deformerClass = defineDeformer();
            this.sourceClass = defineSource();
            this.formClass = defineForm();
            this.glMeshClass = defineGlMesh();
        }

        Object newSource(final float[] positions, final int[] indices, final float[] uvs) throws Exception {
            return sourceClass
                    .getConstructor(float[].class, int[].class, float[].class)
                    .newInstance(positions, indices, uvs);
        }

        Object newForm(final float[] positions) throws Exception {
            return formClass.getConstructor(float[].class).newInstance((Object) positions);
        }

        Object newGlMesh() throws Exception {
            return glMeshClass.getConstructor().newInstance();
        }

        float[] meshPositions(final Object glMesh) throws Exception {
            return (float[]) glMeshClass.getField("positions").get(glMesh);
        }

        float[] meshUvs(final Object glMesh) throws Exception {
            return (float[]) glMeshClass.getField("uvs").get(glMesh);
        }

        int[] meshIndices(final Object glMesh) throws Exception {
            return (int[]) glMeshClass.getField("indices").get(glMesh);
        }

        int posBufMarkedCount(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getPositionsBuffer").invoke(glMesh);
            return buf.getClass().getField("markedCount").getInt(buf);
        }

        int uvsBufMarkedCount(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getUvsBuffer").invoke(glMesh);
            return buf.getClass().getField("markedCount").getInt(buf);
        }

        int idxBufMarkedCount(final Object glMesh) throws Exception {
            final Object buf = glMeshClass.getMethod("getIndicesBuffer").invoke(glMesh);
            return buf.getClass().getField("markedCount").getInt(buf);
        }

        void resetDeformerCounts() throws Exception {
            deformerClass.getField("ctorCalls").setInt(null, 0);
            deformerClass.getField("applyFormCalls").setInt(null, 0);
            deformerClass.getField("transformCalls").setInt(null, 0);
        }

        int deformerCtorCount() throws Exception {
            return deformerClass.getField("ctorCalls").getInt(null);
        }

        int deformerApplyFormCount() throws Exception {
            return deformerClass.getField("applyFormCalls").getInt(null);
        }

        int deformerTransformCount() throws Exception {
            return deformerClass.getField("transformCalls").getInt(null);
        }

        private Class<?> defineVector2() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    GVEC2_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PRIVATE, "x", "F", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE, "y", "F", null, null).visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitFloatSetter(cw, GVEC2_INTERNAL, "setX", "x");
            emitFloatSetter(cw, GVEC2_INTERNAL, "setY", "y");
            SyntheticHostLoader.emitFieldGetter(cw, GVEC2_INTERNAL, "getX", "x", "F", Opcodes.FRETURN);
            SyntheticHostLoader.emitFieldGetter(cw, GVEC2_INTERNAL, "getY", "y", "F", Opcodes.FRETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GVEC2_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineBufferClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC, "markedCount", "I", null, null).visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor mark = cw.visitMethod(Opcodes.ACC_PUBLIC, MARK_UPDATED, "()V", null, null);
            mark.visitCode();
            mark.visitVarInsn(Opcodes.ALOAD, 0);
            mark.visitInsn(Opcodes.DUP);
            mark.visitFieldInsn(Opcodes.GETFIELD, internalName, "markedCount", "I");
            mark.visitInsn(Opcodes.ICONST_1);
            mark.visitInsn(Opcodes.IADD);
            mark.visitFieldInsn(Opcodes.PUTFIELD, internalName, "markedCount", "I");
            mark.visitInsn(Opcodes.RETURN);
            mark.visitMaxs(0, 0);
            mark.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineDeformer() {
            final String vecDesc = "L" + GVEC2_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    DEFORMER_INTERNAL,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "ctorCalls", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "applyFormCalls", "I", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "transformCalls", "I", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "([F[II)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            emitStaticInc(init, DEFORMER_INTERNAL, "ctorCalls");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor apply = cw.visitMethod(Opcodes.ACC_PUBLIC, APPLY_FORM, "([F)V", null, null);
            apply.visitCode();
            emitStaticInc(apply, DEFORMER_INTERNAL, "applyFormCalls");
            apply.visitInsn(Opcodes.RETURN);
            apply.visitMaxs(0, 0);
            apply.visitEnd();

            final MethodVisitor transform = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "transform", "(" + vecDesc + vecDesc + "I)" + vecDesc, null, null);
            transform.visitCode();
            emitStaticInc(transform, DEFORMER_INTERNAL, "transformCalls");
            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitVarInsn(Opcodes.ALOAD, 1);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "getX", "()F", false);
            transform.visitLdcInsn(SHIFT_X);
            transform.visitInsn(Opcodes.FADD);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "setX", "(F)V", false);

            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitVarInsn(Opcodes.ALOAD, 1);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "getY", "()F", false);
            transform.visitLdcInsn(SHIFT_Y);
            transform.visitInsn(Opcodes.FADD);
            transform.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GVEC2_INTERNAL, "setY", "(F)V", false);

            transform.visitVarInsn(Opcodes.ALOAD, 2);
            transform.visitInsn(Opcodes.ARETURN);
            transform.visitMaxs(0, 0);
            transform.visitEnd();

            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(DEFORMER_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineSource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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

            SyntheticHostLoader.emitFieldGetter(
                    cw, SOURCE_INTERNAL, "getPositions", "positions", "[F", Opcodes.ARETURN);
            SyntheticHostLoader.emitFieldGetter(cw, SOURCE_INTERNAL, "getIndices", "indices", "[I", Opcodes.ARETURN);
            SyntheticHostLoader.emitFieldGetter(cw, SOURCE_INTERNAL, "getUvs", "uvs", "[F", Opcodes.ARETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(SOURCE_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineForm() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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

            SyntheticHostLoader.emitFieldGetter(cw, FORM_INTERNAL, "getPositions", "positions", "[F", Opcodes.ARETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(FORM_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private Class<?> defineGlMesh() {
            final String fBufDesc = "L" + FLOAT_BUF_INTERNAL + ";";
            final String iBufDesc = "L" + INT_BUF_INTERNAL + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "posBuf", fBufDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "uvsBuf", fBufDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "idxBuf", iBufDesc, null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            emitInitField(init, GL_MESH_INTERNAL, "posBuf", FLOAT_BUF_INTERNAL, fBufDesc);
            emitInitField(init, GL_MESH_INTERNAL, "uvsBuf", FLOAT_BUF_INTERNAL, fBufDesc);
            emitInitField(init, GL_MESH_INTERNAL, "idxBuf", INT_BUF_INTERNAL, iBufDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            emitObjectSetter(cw, GL_MESH_INTERNAL, "setPositions", "positions", "[F");
            emitObjectSetter(cw, GL_MESH_INTERNAL, "setUvs", "uvs", "[F");
            emitObjectSetter(cw, GL_MESH_INTERNAL, "setIndices", "indices", "[I");
            SyntheticHostLoader.emitFieldGetter(
                    cw, GL_MESH_INTERNAL, "getPositionsBuffer", "posBuf", fBufDesc, Opcodes.ARETURN);
            SyntheticHostLoader.emitFieldGetter(
                    cw, GL_MESH_INTERNAL, "getUvsBuffer", "uvsBuf", fBufDesc, Opcodes.ARETURN);
            SyntheticHostLoader.emitFieldGetter(
                    cw, GL_MESH_INTERNAL, "getIndicesBuffer", "idxBuf", iBufDesc, Opcodes.ARETURN);
            cw.visitEnd();
            final byte[] bytes = cw.toByteArray();
            return defineClass(GL_MESH_INTERNAL.replace('/', '.'), bytes, 0, bytes.length);
        }

        private static void emitInitField(
                final MethodVisitor mv,
                final String owner,
                final String fieldName,
                final String fieldTypeInternal,
                final String fieldDesc) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.NEW, fieldTypeInternal);
            mv.visitInsn(Opcodes.DUP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, fieldTypeInternal, "<init>", "()V", false);
            mv.visitFieldInsn(Opcodes.PUTFIELD, owner, fieldName, fieldDesc);
        }

        private static void emitFloatSetter(
                final ClassWriter cw, final String owner, final String methodName, final String fieldName) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "(F)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.FLOAD, 1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, owner, fieldName, "F");
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitObjectSetter(
                final ClassWriter cw,
                final String owner,
                final String methodName,
                final String fieldName,
                final String desc) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "(" + desc + ")V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, owner, fieldName, desc);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitStaticInc(final MethodVisitor mv, final String owner, final String fieldName) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, owner, fieldName, "I");
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IADD);
            mv.visitFieldInsn(Opcodes.PUTSTATIC, owner, fieldName, "I");
        }
    }
}
