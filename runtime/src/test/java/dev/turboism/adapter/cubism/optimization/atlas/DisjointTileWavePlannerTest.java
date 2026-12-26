package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.atlas.DisjointTileWavePlanner.TileBounds;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;
import org.junit.jupiter.api.Test;

final class DisjointTileWavePlannerTest {

    @Test
    void computesClippedAndEmptyBoundsCleanly() {
        final AffineTransform identityShift = AffineTransform.getTranslateInstance(10, 20);
        assertEquals(
                new TileBounds(10, 20, 42, 68),
                DisjointTileWavePlanner.computeClippedBounds(32, 48, identityShift, 0, 128, 128));

        final AffineTransform offPage = AffineTransform.getTranslateInstance(-50, 0);
        assertTrue(DisjointTileWavePlanner.computeClippedBounds(32, 32, offPage, 0, 128, 128)
                .isEmpty());

        final AffineTransform rotated = AffineTransform.getQuadrantRotateInstance(1, 32, 32);
        final TileBounds rotBounds = DisjointTileWavePlanner.computeClippedBounds(16, 8, rotated, 2, 128, 128);
        assertFalse(rotBounds.isEmpty());
        assertEquals(new TileBounds(54, 0, 66, 18), rotBounds);
    }

    @Test
    void plansSingleWaveForDisjointTilesAndMultipleWavesPreservingPaintersOrder() {
        final List<TileBounds> disjoint = List.of(
                new TileBounds(0, 0, 64, 64),
                new TileBounds(64, 0, 128, 64),
                new TileBounds(0, 64, 64, 128),
                new TileBounds(64, 64, 128, 128));
        final List<int[]> oneWave = DisjointTileWavePlanner.planWaves(disjoint);
        assertEquals(1, oneWave.size());
        assertArrayEquals(new int[] {0, 1, 2, 3}, oneWave.get(0));

        // 0 overlaps 1; 2 overlaps 1; 3 is disjoint with all -> 3 waves, preserving order.
        final List<TileBounds> overlapping = List.of(
                new TileBounds(0, 0, 50, 50),
                new TileBounds(25, 25, 75, 75),
                new TileBounds(40, 40, 90, 90),
                TileBounds.EMPTY,
                new TileBounds(100, 100, 140, 140));
        final List<int[]> waves = DisjointTileWavePlanner.planWaves(overlapping);
        assertEquals(3, waves.size());
        assertArrayEquals(new int[] {0, 4}, waves.get(0));
        assertArrayEquals(new int[] {1}, waves.get(1));
        assertArrayEquals(new int[] {2}, waves.get(2));
    }

    @Test
    void waveParallelExecutionMatchesSequentialAlphaBlendingBitForBit() {
        final int pageW = 256;
        final int pageH = 256;
        final Random rng = new Random(777L);
        final List<BufferedImage> tiles = new ArrayList<>();
        final List<AffineTransform> transforms = new ArrayList<>();
        final List<TileBounds> boxes = new ArrayList<>();

        for (int i = 0; i < 16; i++) {
            final int w = 24 + rng.nextInt(40);
            final int h = 24 + rng.nextInt(40);
            final BufferedImage tile = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    final int a = 64 + rng.nextInt(192);
                    tile.setRGB(x, y, (a << 24) | (rng.nextInt(1 << 24)));
                }
            }
            final int tx = rng.nextInt(pageW - w);
            final int ty = rng.nextInt(pageH - h);
            final AffineTransform affine = AffineTransform.getTranslateInstance(tx, ty);
            tiles.add(tile);
            transforms.add(affine);
            boxes.add(DisjointTileWavePlanner.computeClippedBounds(w, h, affine, 0, pageW, pageH));
        }

        final BufferedImage seqCanvas = new BufferedImage(pageW, pageH, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D seqG = seqCanvas.createGraphics();
        try {
            for (int i = 0; i < tiles.size(); i++) {
                seqG.setTransform(transforms.get(i));
                assertTrue(DirectArgbTileBlitter.tryBlit(seqCanvas, seqG, tiles.get(i), 0, 0));
            }
        } finally {
            seqG.dispose();
        }

        final BufferedImage waveCanvas = new BufferedImage(pageW, pageH, BufferedImage.TYPE_INT_ARGB);
        final List<int[]> waves = DisjointTileWavePlanner.planWaves(boxes);
        for (final int[] wave : waves) {
            final List<ForkJoinTask<Void>> tasks = new ArrayList<>(wave.length);
            for (final int idx : wave) {
                final TileBounds box = boxes.get(idx);
                final BufferedImage tile = tiles.get(idx);
                final AffineTransform tx = transforms.get(idx);
                tasks.add(new RecursiveAction() {
                    @Override
                    protected void compute() {
                        final Graphics2D g = waveCanvas.createGraphics();
                        try {
                            g.setClip(box.x0(), box.y0(), box.x1() - box.x0(), box.y1() - box.y0());
                            g.setTransform(tx);
                            assertTrue(DirectArgbTileBlitter.tryBlit(waveCanvas, g, tile, 0, 0));
                        } finally {
                            g.dispose();
                        }
                    }
                });
            }
            ForkJoinTask.invokeAll(tasks);
        }

        assertArrayEquals(
                ((DataBufferInt) seqCanvas.getRaster().getDataBuffer()).getData(),
                ((DataBufferInt) waveCanvas.getRaster().getDataBuffer()).getData());
    }

    @Test
    void spatialGridPlannerMatchesQuadraticReferenceAcrossEdgeCasesAndLargeRandomLayouts() {
        // 1. Empty & all-empty inputs.
        assertTrue(DisjointTileWavePlanner.planWaves(List.of()).isEmpty());
        assertTrue(DisjointTileWavePlanner.planWaves(List.of(TileBounds.EMPTY, TileBounds.EMPTY))
                .isEmpty());

        // 2. Single box.
        assertWavesEqual(
                referenceQuadraticPlanWaves(List.of(new TileBounds(10, 10, 40, 40))),
                DisjointTileWavePlanner.planWaves(List.of(new TileBounds(10, 10, 40, 40))));

        // 3. Fully overlapping chain.
        final List<TileBounds> chain = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            chain.add(new TileBounds(i * 2, i * 2, i * 2 + 40, i * 2 + 40));
        }
        assertWavesEqual(referenceQuadraticPlanWaves(chain), DisjointTileWavePlanner.planWaves(chain));

        // 4. Large-span boxes mixed with tiny boxes and empty boxes (exercises largeIndices + grid).
        final List<TileBounds> mixedSpan = new ArrayList<>();
        final Random rng = new Random(0x5A11_711EL);
        for (int i = 0; i < 2500; i++) {
            final int kind = rng.nextInt(100);
            if (kind < 5) {
                mixedSpan.add(TileBounds.EMPTY);
            } else if (kind < 10) {
                // Large-span tile covering a large fraction of a 4096x4096 page.
                final int x0 = rng.nextInt(1024);
                final int y0 = rng.nextInt(1024);
                final int x1 = x0 + 1500 + rng.nextInt(1500);
                final int y1 = y0 + 1500 + rng.nextInt(1500);
                mixedSpan.add(new TileBounds(x0, y0, x1, y1));
            } else {
                // Typical small-to-medium atlas tile.
                final int w = 16 + rng.nextInt(160);
                final int h = 16 + rng.nextInt(160);
                final int x0 = rng.nextInt(4096 - w);
                final int y0 = rng.nextInt(4096 - h);
                mixedSpan.add(new TileBounds(x0, y0, x0 + w, y0 + h));
            }
        }
        final List<int[]> expected = referenceQuadraticPlanWaves(mixedSpan);
        final List<int[]> actual = DisjointTileWavePlanner.planWaves(mixedSpan);
        assertWavesEqual(expected, actual);
        assertWaveInvariants(mixedSpan, actual);
    }

    @Test
    void spatialGridWavePlannerBenchmarkScalesCleanlyToTwoThousandTiles() {
        final Random rng = new Random(0xB34C_4444L);
        for (final int count : new int[] {500, 1000, 2000}) {
            final List<TileBounds> boxes = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                final int w = 24 + rng.nextInt(96);
                final int h = 24 + rng.nextInt(96);
                final int x0 = rng.nextInt(4096 - w);
                final int y0 = rng.nextInt(4096 - h);
                boxes.add(new TileBounds(x0, y0, x0 + w, y0 + h));
            }
            // Warm up JIT.
            for (int w = 0; w < 3; w++) {
                DisjointTileWavePlanner.planWaves(boxes);
            }
            final long startNs = System.nanoTime();
            final List<int[]> waves = DisjointTileWavePlanner.planWaves(boxes);
            final long elapsedNs = System.nanoTime() - startNs;
            assertFalse(waves.isEmpty());
            assertWaveInvariants(boxes, waves);
            assertTrue(
                    elapsedNs < 500_000_000L,
                    "Expected spatial grid wave planning for " + count + " tiles < 500ms, took "
                            + (elapsedNs / 1_000_000.0) + " ms");
        }
    }

    private static List<int[]> referenceQuadraticPlanWaves(final List<TileBounds> boxes) {
        final int n = boxes.size();
        if (n == 0) {
            return List.of();
        }
        final int[] assigned = new int[n];
        final List<List<Integer>> waveLists = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final TileBounds bi = boxes.get(i);
            if (bi == null || bi.isEmpty()) {
                assigned[i] = -1;
                continue;
            }
            int wave = 0;
            for (int j = 0; j < i; j++) {
                if (assigned[j] < 0) {
                    continue;
                }
                if (bi.intersects(boxes.get(j))) {
                    final int candidate = assigned[j] + 1;
                    if (candidate > wave) {
                        wave = candidate;
                    }
                }
            }
            assigned[i] = wave;
            while (waveLists.size() <= wave) {
                waveLists.add(new ArrayList<>());
            }
            waveLists.get(wave).add(i);
        }
        final List<int[]> result = new ArrayList<>(waveLists.size());
        for (final List<Integer> list : waveLists) {
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            result.add(arr);
        }
        return result;
    }

    private static void assertWavesEqual(final List<int[]> expected, final List<int[]> actual) {
        assertEquals(expected.size(), actual.size(), "Wave count mismatch");
        for (int w = 0; w < expected.size(); w++) {
            assertArrayEquals(expected.get(w), actual.get(w), "Wave " + w + " mismatch");
        }
    }

    private static void assertWaveInvariants(final List<TileBounds> boxes, final List<int[]> waves) {
        final int[] waveOf = new int[boxes.size()];
        java.util.Arrays.fill(waveOf, -1);
        for (int w = 0; w < waves.size(); w++) {
            final int[] wave = waves.get(w);
            for (int a = 0; a < wave.length; a++) {
                final int idxA = wave[a];
                waveOf[idxA] = w;
                if (a > 0) {
                    assertTrue(wave[a] > wave[a - 1], "Indices within a wave must be strictly ascending");
                }
                final TileBounds boxA = boxes.get(idxA);
                for (int b = a + 1; b < wave.length; b++) {
                    assertFalse(
                            boxA.intersects(boxes.get(wave[b])), "Tiles in the same wave must be pairwise disjoint");
                }
            }
        }
        for (int i = 0; i < boxes.size(); i++) {
            final TileBounds bi = boxes.get(i);
            if (bi == null || bi.isEmpty()) {
                assertEquals(-1, waveOf[i]);
            } else {
                assertTrue(waveOf[i] >= 0, "Non-empty tile must be assigned to a wave");
            }
        }
    }
}
