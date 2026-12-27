package dev.turboism.plugin.atlasdalsoo.dalsoo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class KernelAllocationRegressionTest {

    @Test
    void convexPrimitiveHullMatchesAreaAndDoesNotAliasOnCopy() {
        final double[][] base = {{0, 0}, {10, 0}, {10, 4}, {4, 4}, {4, 10}, {0, 10}};
        final Convex original = new Convex(base);
        assertEquals(Geom.area(original.vertices()), original.area());

        final Convex trial = new Convex();
        final Convex best = new Convex();
        final Random random = new Random(1337);

        trial.copyFrom(original);
        best.copyFrom(trial);
        final double[][] bestBefore = best.vertices();
        final double bestAreaBefore = best.area();

        for (int i = 0; i < 64; i++) {
            final double x = random.nextDouble() * 40 - 10;
            final double y = random.nextDouble() * 40 - 10;
            trial.incrementHull(x, y);
            assertEquals(Geom.area(trial.vertices()), trial.area());
        }

        // Mutating trial must never alias into best or original.
        assertEquals(bestAreaBefore, best.area());
        final double[][] bestAfter = best.vertices();
        assertEquals(bestBefore.length, bestAfter.length);
        for (int i = 0; i < bestBefore.length; i++) {
            assertArrayEquals(bestBefore[i], bestAfter[i]);
        }
        assertEquals(Geom.area(original.vertices()), original.area());
        assertEquals(bestAreaBefore, original.area());

        // Resetting from a fresh ring replaces all prior vertices cleanly.
        final double[][] triangle = {{2, 2}, {12, 2}, {2, 12}};
        trial.resetFrom(triangle);
        assertEquals(50.0, trial.area(), 1e-9);
        assertEquals(Geom.area(trial.vertices()), trial.area());
    }

    @Test
    void geomScratchHelpersMatchAllocatingImplementations() {
        final Random random = new Random(4242);
        final double[] bbScratch = new double[4];
        final double[] centerScratch = new double[2];
        final double[] crossings = new double[32];

        for (int n = 3; n <= 20; n++) {
            final double[][] ring = new double[n][2];
            final double[] xs = new double[n];
            final double[] ys = new double[n];
            for (int i = 0; i < n; i++) {
                final double angle = 2 * Math.PI * i / n;
                final double radius = i % 2 == 0 ? 12.0 : 5.0;
                final double x = radius * Math.cos(angle);
                final double y = radius * Math.sin(angle);
                ring[i][0] = x;
                ring[i][1] = y;
                xs[i] = x;
                ys[i] = y;
            }

            Geom.boundingBoxInto(ring, bbScratch);
            assertArrayEquals(Geom.boundingBox(ring), bbScratch);

            Geom.centroidInto(ring, centerScratch);
            assertArrayEquals(Geom.centroid(ring), centerScratch);

            for (int i = 0; i < 40; i++) {
                final double[] p = {random.nextDouble() * 30 - 15, random.nextDouble() * 30 - 15};
                final boolean expected = Geom.insidePolygon(p, ring);
                assertEquals(expected, Geom.insidePolygon(p, ring, crossings));
                assertEquals(expected, Geom.insidePolygon(p[0], p[1], xs, ys, n, crossings));
            }
            for (int i = 0; i < n; i++) {
                final boolean expectedVertex = Geom.insidePolygon(ring[i], ring);
                assertEquals(expectedVertex, Geom.insidePolygon(ring[i], ring, crossings));
                assertEquals(expectedVertex, Geom.insidePolygon(xs[i], ys[i], xs, ys, n, crossings));
            }
        }
    }

    @Test
    void repeatedPackingPreservesHashesAndStaysWithinAllocationBounds() throws Exception {
        final Map<String, String> expectedHashes = Map.of(
                "lshape-QUARTER", "8a13864480d6786cea1c412c48610b56c815fcaa85def8ecea25d9723ab4e37e",
                "lshape-FREE", "c5fa6c966b1321499d2bdb2b0a648d05c460a76468153b1540a60b63ae45ead8",
                "star-QUARTER", "103639c3139093ca9e8744293c1c05ccbdd6189a9d0e6253421099303aa7f5aa",
                "star-FREE", "985ea03187907e13bda1992453df1ea033b2d8ab971ceb03a57919e17fb5ca5f");
        final ThreadMXBean memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        final boolean trackAlloc = memory.isThreadAllocatedMemorySupported() && memory.isThreadAllocatedMemoryEnabled();

        final List<String> shapes = List.of("lshape", "star");
        final List<TextureAtlasRotationMode> rotations =
                List.of(TextureAtlasRotationMode.QUARTER, TextureAtlasRotationMode.FREE);
        // Warm up all scenarios before measuring so C2 compilation / scalar replacement settles
        // for every rotation path (notably lshape-FREE) even on contended CI runners.
        final int warmupRounds = 3;
        for (int round = 0; round < warmupRounds; round++) {
            for (final String shape : shapes) {
                final int count = shape.equals("star") ? 25 : 60;
                for (final TextureAtlasRotationMode rotation : rotations) {
                    final boolean abey = rotation == TextureAtlasRotationMode.FREE;
                    final List<SourcePoly> sources = PolygonPackCompatibilityTest.sources(shape, count);
                    new PolygonPack(300, 300, rotation, abey, .7, null).pack(sources, () -> false, ignored -> {});
                }
            }
        }

        final int measuredRuns = 5;
        for (final String shape : shapes) {
            final int count = shape.equals("star") ? 25 : 60;
            for (final TextureAtlasRotationMode rotation : rotations) {
                final boolean abey = rotation == TextureAtlasRotationMode.FREE;
                final String key = shape + "-" + rotation;
                long minMeasuredBytes = Long.MAX_VALUE;
                for (int run = 0; run < measuredRuns; run++) {
                    final List<SourcePoly> sources = PolygonPackCompatibilityTest.sources(shape, count);
                    final long before = trackAlloc
                            ? memory.getThreadAllocatedBytes(
                                    Thread.currentThread().getId())
                            : 0;
                    final PolygonPack.Result result = new PolygonPack(300, 300, rotation, abey, .7, null)
                            .pack(sources, () -> false, ignored -> {});
                    final long after = trackAlloc
                            ? memory.getThreadAllocatedBytes(
                                    Thread.currentThread().getId())
                            : 0;
                    final String hash = HexFormat.of()
                            .formatHex(MessageDigest.getInstance("SHA-256")
                                    .digest(PolygonPackCompatibilityTest.signature(result)
                                            .getBytes(StandardCharsets.UTF_8)));
                    assertEquals(expectedHashes.get(key), hash, key + " run=" + run);
                    if (trackAlloc) {
                        minMeasuredBytes = Math.min(minMeasuredBytes, after - before);
                    }
                }
                if (trackAlloc) {
                    final double allocatedMb = minMeasuredBytes / 1048576.0;
                    // Baseline before scratch reuse was 5.04-23.19 MB; keep a generous 2.0 MB ceiling.
                    assertTrue(allocatedMb < 2.0, () -> key + " allocated " + allocatedMb + " MB (expected < 2.0 MB)");
                }
            }
        }
    }
}
