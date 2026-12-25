package dev.turboism.plugin.turbomesh.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Verifies point-for-point equivalence, edge cases, tie-breaking determinism, and large-mesh
 * benchmark speedups for {@link UvToPosition}.
 */
class UvToPositionPerformanceTest {

    @Test
    void gridMeshEquivalenceSmallAndLarge() {
        verifyGridEquivalence(2, 2, 256, 101L); // 8 triangles (linear primitive path)
        verifyGridEquivalence(4, 2, 256, 102L); // 16 triangles (threshold boundary)
        verifyGridEquivalence(5, 4, 512, 103L); // 40 triangles (spatial grid path)
        verifyGridEquivalence(32, 32, 1024, 104L); // 2048 triangles (spatial grid path)
    }

    @Test
    void overlappingTrianglesPreserveFirstMatchDeterminism() {
        final List<Point2> uvs = new ArrayList<>();
        final List<Point2> positions = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();
        final Random rng = new Random(2026L);

        // 40 overlapping triangles with distinct position mappings so any order change is detectable.
        for (int i = 0; i < 40; i++) {
            final float cx = 0.2f + rng.nextFloat() * 0.6f;
            final float cy = 0.2f + rng.nextFloat() * 0.6f;
            final float r = 0.12f + rng.nextFloat() * 0.15f;
            final int base = uvs.size();
            uvs.add(new Point2(cx - r, cy - r * 0.5f));
            uvs.add(new Point2(cx + r, cy - r * 0.4f));
            uvs.add(new Point2(cx + r * 0.1f, cy + r));
            final float shift = i * 37.5f;
            positions.add(new Point2(shift + 1.0f, shift - 2.0f));
            positions.add(new Point2(shift + 11.0f, shift + 3.0f));
            positions.add(new Point2(shift - 4.0f, shift + 15.0f));
            indices.add(base);
            indices.add(base + 1);
            indices.add(base + 2);
        }

        final ReferenceUvToPosition ref = new ReferenceUvToPosition(uvs, positions, indices);
        final UvToPosition opt = UvToPosition.of(uvs, positions, indices);

        for (int i = 0; i < 1500; i++) {
            final double u = -0.1 + rng.nextDouble() * 1.2;
            final double v = -0.1 + rng.nextDouble() * 1.2;
            assertPointEquals(ref.map(u, v), opt.map(u, v), u, v);
        }
    }

    @Test
    void sharedEdgesAndToleranceBoundariesMatchReference() {
        // 5x5 grid = 50 triangles (exercises spatial grid path) with non-linear position warp.
        final MeshData mesh = warpedGridMesh(5, 5);
        final ReferenceUvToPosition ref = new ReferenceUvToPosition(mesh.uvs, mesh.positions, mesh.indices);
        final UvToPosition opt = UvToPosition.of(mesh.uvs, mesh.positions, mesh.indices);

        // Shared vertices, shared horizontal/vertical/diagonal edges, and tolerance boundaries.
        final double[] offsets = {
            -2.0e-4, -1.0e-4, -5.0e-5, -2.0e-6, -1.0e-6, -5.0e-7, 0.0, 5.0e-7, 1.0e-6, 2.0e-6, 5.0e-5, 1.0e-4, 2.0e-4
        };
        for (int gy = 0; gy <= 5; gy++) {
            final double vBase = gy / 5.0;
            for (int gx = 0; gx <= 5; gx++) {
                final double uBase = gx / 5.0;
                for (final double du : offsets) {
                    for (final double dv : offsets) {
                        final double u = uBase + du;
                        final double v = vBase + dv;
                        assertPointEquals(ref.map(u, v), opt.map(u, v), u, v);
                    }
                }
            }
        }
        // Diagonal shared edges inside each quad cell.
        for (int gy = 0; gy < 5; gy++) {
            for (int gx = 0; gx < 5; gx++) {
                for (int s = 1; s < 10; s++) {
                    final double t = s / 10.0;
                    final double u = (gx + t) / 5.0;
                    final double v = (gy + t) / 5.0;
                    assertPointEquals(ref.map(u, v), opt.map(u, v), u, v);
                    assertPointEquals(ref.map(u + 1.0e-7, v - 1.0e-7), opt.map(u + 1.0e-7, v - 1.0e-7), u, v);
                }
            }
        }
    }

    @Test
    void edgeCasesHandledCleanly() {
        // 1. Empty indices.
        final List<Point2> baseUvs = List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f));
        final List<Point2> basePos = List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 20f));
        final ReferenceUvToPosition refEmpty = new ReferenceUvToPosition(baseUvs, basePos, List.of());
        final UvToPosition optEmpty = UvToPosition.of(baseUvs, basePos, List.of());
        assertPointEquals(refEmpty.map(0.25, 0.25), optEmpty.map(0.25, 0.25), 0.25, 0.25);

        // 2. Trailing non-multiple-of-3 indices.
        final List<Integer> trailing = List.of(0, 1, 2, 0, 1);
        final ReferenceUvToPosition refTrailing = new ReferenceUvToPosition(baseUvs, basePos, trailing);
        final UvToPosition optTrailing = UvToPosition.of(baseUvs, basePos, trailing);
        assertPointEquals(refTrailing.map(0.25, 0.25), optTrailing.map(0.25, 0.25), 0.25, 0.25);
        assertPointEquals(refTrailing.map(2.0, 2.0), optTrailing.map(2.0, 2.0), 2.0, 2.0);

        // 3. All-degenerate triangles (collinear / zero-width UV envelope).
        final List<Point2> colUvs = List.of(new Point2(0.5f, 0f), new Point2(0.5f, 0.5f), new Point2(0.5f, 1f));
        final List<Point2> colPos = List.of(new Point2(0f, 0f), new Point2(0f, 50f), new Point2(0f, 100f));
        final ReferenceUvToPosition refDegen = new ReferenceUvToPosition(colUvs, colPos, List.of(0, 1, 2));
        final UvToPosition optDegen = UvToPosition.of(colUvs, colPos, List.of(0, 1, 2));
        assertPointEquals(refDegen.map(0.5, 0.25), optDegen.map(0.5, 0.25), 0.5, 0.25);

        // 4. Mix of degenerate and valid triangles (> 16 valid triangles).
        final MeshData mixed = warpedGridMesh(5, 5);
        final List<Integer> mixedIndices = new ArrayList<>();
        // Prepend degenerate triangles (repeated vertex index) interleaved with valid ones.
        for (int t = 0; t + 2 < mixed.indices.size(); t += 3) {
            mixedIndices.add(mixed.indices.get(t));
            mixedIndices.add(mixed.indices.get(t));
            mixedIndices.add(mixed.indices.get(t + 1));
            mixedIndices.add(mixed.indices.get(t));
            mixedIndices.add(mixed.indices.get(t + 1));
            mixedIndices.add(mixed.indices.get(t + 2));
        }
        final ReferenceUvToPosition refMixed = new ReferenceUvToPosition(mixed.uvs, mixed.positions, mixedIndices);
        final UvToPosition optMixed = UvToPosition.of(mixed.uvs, mixed.positions, mixedIndices);
        final Random rng = new Random(303L);
        for (int i = 0; i < 300; i++) {
            final double u = -0.2 + rng.nextDouble() * 1.4;
            final double v = -0.2 + rng.nextDouble() * 1.4;
            assertPointEquals(refMixed.map(u, v), optMixed.map(u, v), u, v);
        }

        // 5. Extreme aspect ratio mesh (wide and tall).
        verifyScaledGridEquivalence(10, 4, 1000.0f, 0.01f, 304L);
        verifyScaledGridEquivalence(4, 10, 0.01f, 1000.0f, 305L);

        // 6. Giant overlapping triangles that trigger the grid entry cap fallback to primitive linear scan.
        final List<Point2> giantUvs = new ArrayList<>();
        final List<Point2> giantPos = new ArrayList<>();
        final List<Integer> giantIdx = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            final int base = giantUvs.size();
            final float eps = i * 1.0e-5f;
            giantUvs.add(new Point2(0.0f + eps, 0.0f));
            giantUvs.add(new Point2(1.0f, 0.0f + eps));
            giantUvs.add(new Point2(0.0f, 1.0f - eps));
            giantPos.add(new Point2(i, 0f));
            giantPos.add(new Point2(i + 10f, 0f));
            giantPos.add(new Point2(i, 10f));
            giantIdx.add(base);
            giantIdx.add(base + 1);
            giantIdx.add(base + 2);
        }
        final ReferenceUvToPosition refGiant = new ReferenceUvToPosition(giantUvs, giantPos, giantIdx);
        final UvToPosition optGiant = UvToPosition.of(giantUvs, giantPos, giantIdx);
        for (int i = 0; i < 100; i++) {
            final double u = -0.1 + rng.nextDouble() * 1.2;
            final double v = -0.1 + rng.nextDouble() * 1.2;
            assertPointEquals(refGiant.map(u, v), optGiant.map(u, v), u, v);
        }

        // 7. Non-finite query coordinates (NaN / +Inf / -Inf) bypass the spatial grid and delegate
        //    to affine.map(u, v), matching the reference implementation's IllegalArgumentException
        //    from Point2's finite-coordinate contract rather than failing inside grid indexing.
        final double[][] nonFiniteQueries = {
            {Double.NaN, 0.5},
            {0.5, Double.NaN},
            {Double.POSITIVE_INFINITY, 0.5},
            {0.5, Double.NEGATIVE_INFINITY},
            {Double.NaN, Double.NaN}
        };
        for (final double[] q : nonFiniteQueries) {
            assertThrows(IllegalArgumentException.class, () -> refMixed.map(q[0], q[1]));
            assertThrows(IllegalArgumentException.class, () -> optMixed.map(q[0], q[1]));
        }
    }

    @Test
    void benchmarkLargeMeshesShowsSpeedupAndExactEquivalence() {
        runBenchmarkCase("T=8192/V=4096", 64, 64, 4096, 401L);
        runBenchmarkCase("T=16200/V=8192", 90, 90, 8192, 402L);
    }

    private static void runBenchmarkCase(
            final String label, final int cols, final int rows, final int queryCount, final long seed) {
        final MeshData mesh = warpedGridMesh(cols, rows);
        final Random rng = new Random(seed);
        final double[] qu = new double[queryCount];
        final double[] qv = new double[queryCount];
        for (int i = 0; i < queryCount; i++) {
            // ~80% interior, ~20% exterior (matches adaptive/region expansion workload).
            qu[i] = -0.1 + rng.nextDouble() * 1.2;
            qv[i] = -0.1 + rng.nextDouble() * 1.2;
        }

        // Warmup + exact equivalence check.
        final ReferenceUvToPosition refWarm = new ReferenceUvToPosition(mesh.uvs, mesh.positions, mesh.indices);
        final UvToPosition optWarm = UvToPosition.of(mesh.uvs, mesh.positions, mesh.indices);
        for (int i = 0; i < queryCount; i++) {
            assertPointEquals(refWarm.map(qu[i], qv[i]), optWarm.map(qu[i], qv[i]), qu[i], qv[i]);
        }

        final int runs = 3;
        final double[] refMs = new double[runs];
        final double[] optMs = new double[runs];
        double checksumRef = 0.0;
        double checksumOpt = 0.0;

        for (int r = 0; r < runs; r++) {
            final long t0 = System.nanoTime();
            final ReferenceUvToPosition ref = new ReferenceUvToPosition(mesh.uvs, mesh.positions, mesh.indices);
            for (int i = 0; i < queryCount; i++) {
                final Point2 p = ref.map(qu[i], qv[i]);
                checksumRef += p.x() + p.y();
            }
            refMs[r] = (System.nanoTime() - t0) / 1_000_000.0;

            final long t1 = System.nanoTime();
            final UvToPosition opt = UvToPosition.of(mesh.uvs, mesh.positions, mesh.indices);
            for (int i = 0; i < queryCount; i++) {
                final Point2 p = opt.map(qu[i], qv[i]);
                checksumOpt += p.x() + p.y();
            }
            optMs[r] = (System.nanoTime() - t1) / 1_000_000.0;
        }

        Arrays.sort(refMs);
        Arrays.sort(optMs);
        final double medianRef = refMs[runs / 2];
        final double medianOpt = optMs[runs / 2];
        final double speedup = medianRef / Math.max(medianOpt, 1.0e-6);
        System.out.printf(
                "BENCH UvToPosition %s (T=%d, V=%d): ref=%.2f ms, opt=%.2f ms, speedup=%.1fx%n",
                label, mesh.indices.size() / 3, queryCount, medianRef, medianOpt, speedup);
        assertEquals(checksumRef, checksumOpt, 1.0e-3);
        assertTrue(
                medianOpt < medianRef,
                label + ": optimized median (" + medianOpt + " ms) must beat reference (" + medianRef + " ms)");
    }

    private static void verifyGridEquivalence(final int cols, final int rows, final int queries, final long seed) {
        final MeshData mesh = warpedGridMesh(cols, rows);
        final ReferenceUvToPosition ref = new ReferenceUvToPosition(mesh.uvs, mesh.positions, mesh.indices);
        final UvToPosition opt = UvToPosition.of(mesh.uvs, mesh.positions, mesh.indices);
        final Random rng = new Random(seed);
        for (int i = 0; i < queries; i++) {
            final double u = -0.25 + rng.nextDouble() * 1.5;
            final double v = -0.25 + rng.nextDouble() * 1.5;
            assertPointEquals(ref.map(u, v), opt.map(u, v), u, v);
        }
    }

    private static void verifyScaledGridEquivalence(
            final int cols, final int rows, final float scaleU, final float scaleV, final long seed) {
        final MeshData base = warpedGridMesh(cols, rows);
        final List<Point2> scaledUvs = new ArrayList<>(base.uvs.size());
        for (final Point2 p : base.uvs) {
            scaledUvs.add(new Point2(p.x() * scaleU, p.y() * scaleV));
        }
        final ReferenceUvToPosition ref = new ReferenceUvToPosition(scaledUvs, base.positions, base.indices);
        final UvToPosition opt = UvToPosition.of(scaledUvs, base.positions, base.indices);
        final Random rng = new Random(seed);
        for (int i = 0; i < 300; i++) {
            final double u = (-0.1 + rng.nextDouble() * 1.2) * scaleU;
            final double v = (-0.1 + rng.nextDouble() * 1.2) * scaleV;
            assertPointEquals(ref.map(u, v), opt.map(u, v), u, v);
        }
    }

    private static void assertPointEquals(final Point2 expected, final Point2 actual, final double u, final double v) {
        assertEquals(
                expected.x(), actual.x(), "X mismatch at (" + u + ", " + v + "): exp=" + expected + " act=" + actual);
        assertEquals(
                expected.y(), actual.y(), "Y mismatch at (" + u + ", " + v + "): exp=" + expected + " act=" + actual);
    }

    private record MeshData(List<Point2> uvs, List<Point2> positions, List<Integer> indices) {}

    private static MeshData warpedGridMesh(final int cols, final int rows) {
        final List<Point2> uvs = new ArrayList<>((cols + 1) * (rows + 1));
        final List<Point2> positions = new ArrayList<>((cols + 1) * (rows + 1));
        for (int y = 0; y <= rows; y++) {
            final double v = (double) y / rows;
            for (int x = 0; x <= cols; x++) {
                final double u = (double) x / cols;
                uvs.add(new Point2((float) u, (float) v));
                final double px = u * 200.0 - 100.0 + 12.0 * Math.sin(v * Math.PI * 2.0);
                final double py = v * 200.0 - 100.0 + 12.0 * Math.cos(u * Math.PI * 2.0);
                positions.add(new Point2((float) px, (float) py));
            }
        }
        final List<Integer> indices = new ArrayList<>(cols * rows * 6);
        final int stride = cols + 1;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                final int i00 = y * stride + x;
                final int i10 = i00 + 1;
                final int i01 = i00 + stride;
                final int i11 = i01 + 1;
                indices.add(i00);
                indices.add(i10);
                indices.add(i11);
                indices.add(i00);
                indices.add(i11);
                indices.add(i01);
            }
        }
        return new MeshData(uvs, positions, indices);
    }

    /** Pre-optimization linear-scan reference implementation for exact equivalence checks. */
    private static final class ReferenceUvToPosition {
        private final List<Point2> uvs;
        private final List<Point2> positions;
        private final List<Integer> indices;
        private final UvToPosition.UvAffine affine;

        ReferenceUvToPosition(final List<Point2> uvs, final List<Point2> positions, final List<Integer> indices) {
            this.uvs = uvs;
            this.positions = positions;
            this.indices = indices;
            this.affine = UvToPosition.UvAffine.fit(uvs, positions);
        }

        Point2 map(final double u, final double v) {
            for (int t = 0; t + 2 < indices.size(); t += 3) {
                final Point2 a = uvs.get(indices.get(t));
                final Point2 b = uvs.get(indices.get(t + 1));
                final Point2 c = uvs.get(indices.get(t + 2));
                if (u < Math.min(a.x(), Math.min(b.x(), c.x())) - 1.0e-6
                        || u > Math.max(a.x(), Math.max(b.x(), c.x())) + 1.0e-6
                        || v < Math.min(a.y(), Math.min(b.y(), c.y())) - 1.0e-6
                        || v > Math.max(a.y(), Math.max(b.y(), c.y())) + 1.0e-6) {
                    continue;
                }
                final double det = (b.y() - c.y()) * (a.x() - c.x()) + (c.x() - b.x()) * (a.y() - c.y());
                if (Math.abs(det) < 1.0e-12) {
                    continue;
                }
                final double w0 = ((b.y() - c.y()) * (u - c.x()) + (c.x() - b.x()) * (v - c.y())) / det;
                final double w1 = ((c.y() - a.y()) * (u - c.x()) + (a.x() - c.x()) * (v - c.y())) / det;
                final double w2 = 1.0 - w0 - w1;
                final double eps = -1.0e-4;
                if (w0 >= eps && w1 >= eps && w2 >= eps) {
                    final Point2 pa = positions.get(indices.get(t));
                    final Point2 pb = positions.get(indices.get(t + 1));
                    final Point2 pc = positions.get(indices.get(t + 2));
                    return new Point2((float) (w0 * pa.x() + w1 * pb.x() + w2 * pc.x()), (float)
                            (w0 * pa.y() + w1 * pb.y() + w2 * pc.y()));
                }
            }
            return affine.map(u, v);
        }
    }
}
