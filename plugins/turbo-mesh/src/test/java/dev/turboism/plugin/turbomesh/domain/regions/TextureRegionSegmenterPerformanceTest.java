package dev.turboism.plugin.turbomesh.domain.regions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies numerical and pixel-level equivalence, boundary inputs, primitive data structures, and
 * large-texture benchmark performance for {@link TextureRegionSegmenter}.
 */
class TextureRegionSegmenterPerformanceTest {

    private static final float SALIENCE_EPS = 1.0e-5f;

    @Test
    void salienceMatchesReferenceWithinFloatPrecision() {
        final RegionRaster raster = syntheticArtMeshRaster(96, 84);
        final int width = raster.width();
        final int height = raster.height();
        final float[] lab = raster.lab();
        final boolean[] mask = raster.mask();

        final float[] reference = referenceSalience(lab, width, height);
        final float[] fullOptimized = TextureRegionSegmenter.salience(lab, width, height);
        final float[] maskedOptimized = TextureRegionSegmenter.salience(lab, mask, width, height);

        assertEquals(reference.length, fullOptimized.length);
        assertEquals(reference.length, maskedOptimized.length);
        float maxFullError = 0.0f;
        float maxMaskedError = 0.0f;
        for (int i = 0; i < reference.length; i++) {
            final float fullErr = Math.abs(reference[i] - fullOptimized[i]);
            maxFullError = Math.max(maxFullError, fullErr);
            assertTrue(
                    fullErr <= SALIENCE_EPS,
                    "full salience mismatch at cell " + i + ": ref=" + reference[i] + " opt=" + fullOptimized[i]);
            if (mask[i]) {
                final float maskErr = Math.abs(reference[i] - maskedOptimized[i]);
                maxMaskedError = Math.max(maxMaskedError, maskErr);
                assertTrue(
                        maskErr <= SALIENCE_EPS,
                        "masked salience mismatch at solid cell " + i + ": ref=" + reference[i] + " opt="
                                + maskedOptimized[i]);
            } else {
                assertEquals(
                        0.0f, maskedOptimized[i], "transparent cell " + i + " outside mask must keep salience 0.0f");
            }
        }
        System.out.printf("salience equivalence: maxFullErr=%.2e maxMaskedErr=%.2e%n", maxFullError, maxMaskedError);
    }

    @Test
    void mergeMatchesReferencePixelForPixel() {
        final RegionRaster raster = syntheticArtMeshRaster(120, 110);
        final int width = raster.width();
        final int height = raster.height();
        final float[] lab = raster.lab();
        final boolean[] mask = raster.mask();
        final float[] salience = TextureRegionSegmenter.salience(lab, mask, width, height);

        // Build a fine multi-region initial label map with >100 regions including sub-noise tiles.
        final int[] initialLabels = new int[width * height];
        final int tileSize = 8;
        final int tilesX = (width + tileSize - 1) / tileSize;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                if (!mask[cell]) {
                    continue;
                }
                initialLabels[cell] = (y / tileSize) * tilesX + (x / tileSize) + 1;
            }
        }
        // Compact labels so IDs are dense 1..k.
        final int[] compact = compactNonZero(initialLabels);
        final double contrast = raster.autoContrast();
        final int minArea = Math.max(TextureRegionSegmenter.MIN_AREA_FLOOR_PIXELS, (int)
                (raster.solidCount() * RegionPlacementParams.DEFAULT_MIN_REGION_RATIO));

        final int[] expectedFine = referenceMerge(
                compact, lab, salience, width, height, contrast * TextureRegionSegmenter.FINE_THRESHOLD_SCALE, minArea);
        final int[] actualFine = TextureRegionSegmenter.merge(
                compact, lab, salience, width, height, contrast * TextureRegionSegmenter.FINE_THRESHOLD_SCALE, minArea);
        assertArrayEquals(expectedFine, actualFine, "fine merge must produce pixel-for-pixel identical labels");

        final int[] expectedMedium = referenceMerge(expectedFine, lab, salience, width, height, contrast, 0);
        final int[] actualMedium = TextureRegionSegmenter.merge(actualFine, lab, salience, width, height, contrast, 0);
        assertArrayEquals(expectedMedium, actualMedium, "medium merge must produce pixel-for-pixel identical labels");

        final int[] expectedCoarse = referenceMerge(
                expectedMedium,
                lab,
                salience,
                width,
                height,
                contrast * TextureRegionSegmenter.COARSE_THRESHOLD_SCALE,
                0);
        final int[] actualCoarse = TextureRegionSegmenter.merge(
                actualMedium,
                lab,
                salience,
                width,
                height,
                contrast * TextureRegionSegmenter.COARSE_THRESHOLD_SCALE,
                0);
        assertArrayEquals(expectedCoarse, actualCoarse, "coarse merge must produce pixel-for-pixel identical labels");
    }

    @Test
    void edgeCasesAreHandledCleanly() {
        // 1. Large pure transparent margin surrounding a small solid patch.
        final int marginSize = 64;
        final int[] marginArgb = new int[marginSize * marginSize];
        for (int y = 28; y < 36; y++) {
            for (int x = 28; x < 36; x++) {
                marginArgb[y * marginSize + x] = 0xFFCC8844;
            }
        }
        final RegionRaster marginRaster = RegionRaster.cropped(marginArgb, marginSize, marginSize, 0.0);
        final int[] marginLabels = TextureRegionSegmenter.segmentLevel(
                marginRaster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, marginRaster.autoContrast(), 2);
        assertMaskMatchesLabels(marginRaster.mask(), marginLabels);
        assertEquals(
                1, RegionArrays.maxLabel(marginLabels), "uniform patch with transparent margin should be 1 region");

        // 2. Single-pixel-wide horizontal and vertical thin strips (exercises border-only salience and zero diagonals).
        final int[] hStripArgb = new int[32 * 5];
        for (int x = 4; x < 28; x++) {
            hStripArgb[2 * 32 + x] = x < 16 ? 0xFFE03030 : 0xFF3060E0;
        }
        final RegionRaster hStripRaster = RegionRaster.cropped(hStripArgb, 32, 5, 0.0);
        final int[] hStripLabels = TextureRegionSegmenter.segmentLevel(
                hStripRaster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, hStripRaster.autoContrast(), 3);
        assertMaskMatchesLabels(hStripRaster.mask(), hStripLabels);
        assertTrue(RegionArrays.maxLabel(hStripLabels) >= 1, "1px horizontal strip must keep solid pixels labelled");

        final int[] vStripArgb = new int[5 * 32];
        for (int y = 4; y < 28; y++) {
            vStripArgb[y * 5 + 2] = y < 16 ? 0xFF20A040 : 0xFFF0D020;
        }
        final RegionRaster vStripRaster = RegionRaster.cropped(vStripArgb, 5, 32, 0.0);
        final int[] vStripLabels = TextureRegionSegmenter.segmentLevel(
                vStripRaster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, vStripRaster.autoContrast(), 3);
        assertMaskMatchesLabels(vStripRaster.mask(), vStripLabels);
        assertTrue(RegionArrays.maxLabel(vStripLabels) >= 1, "1px vertical strip must keep solid pixels labelled");

        // 3. Multiple disconnected components.
        final int multiSize = 96;
        final int[] multiArgb = new int[multiSize * multiSize];
        for (int y = 8; y < 32; y++) {
            for (int x = 8; x < 32; x++) {
                multiArgb[y * multiSize + x] = 0xFFD06040;
            }
        }
        for (int y = 56; y < 84; y++) {
            for (int x = 56; x < 84; x++) {
                multiArgb[y * multiSize + x] = 0xFFD06040;
            }
        }
        final RegionRaster multiRaster = RegionRaster.cropped(multiArgb, multiSize, multiSize, 0.0);
        final int[] multiLabels = TextureRegionSegmenter.segmentLevel(
                multiRaster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, multiRaster.autoContrast(), 1);
        assertMaskMatchesLabels(multiRaster.mask(), multiLabels);
        assertEquals(2, RegionArrays.maxLabel(multiLabels), "disconnected components must stay separate regions");

        // 4. Extreme black-and-white contrast stripes.
        final int contrastSize = 96;
        final int[] contrastArgb = new int[contrastSize * contrastSize];
        for (int y = 8; y < 88; y++) {
            for (int x = 8; x < 88; x++) {
                contrastArgb[y * contrastSize + x] = (x < 48) ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        final RegionRaster contrastRaster = RegionRaster.cropped(contrastArgb, contrastSize, contrastSize, 0.0);
        final int[] contrastLabels = TextureRegionSegmenter.segmentLevel(
                contrastRaster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, contrastRaster.autoContrast(), 1);
        assertMaskMatchesLabels(contrastRaster.mask(), contrastLabels);
        assertEquals(2, RegionArrays.maxLabel(contrastLabels), "extreme black/white halves must stay 2 regions");
    }

    @Test
    void primitiveDataStructuresHandleResizeDeletionAndOrdering() {
        // PrimitiveBorderTable: insert, accumulate, delete with backward-shift, mergeFromAndRemove.
        final PrimitiveBorderTable table = new PrimitiveBorderTable(4);
        final Map<Long, double[]> mirror = new HashMap<>();
        final Random rng = new Random(42L);
        for (int i = 1; i <= 500; i++) {
            final long key = ((long) i << 32) | (i + 1000L);
            final double s = rng.nextDouble();
            final double c = rng.nextDouble() * 50.0;
            table.add(key, s, c, 1L);
            mirror.merge(key, new double[] {s, c, 1.0}, (a, b) -> new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]});
        }
        assertEquals(mirror.size(), table.size());
        for (int i = 1; i <= 400; i += 2) {
            final long src = ((long) i << 32) | (i + 1000L);
            final long dst = ((long) (i + 1) << 32) | (i + 1001L);
            table.mergeFromAndRemove(src, dst);
            final double[] moved = mirror.remove(src);
            mirror.merge(dst, moved, (a, b) -> new double[] {a[0] + b[0], a[1] + b[1], a[2] + b[2]});
        }
        assertEquals(mirror.size(), table.size());
        for (final Map.Entry<Long, double[]> entry : mirror.entrySet()) {
            final int slot = table.findSlot(entry.getKey());
            assertTrue(slot >= 0, "missing key after backward-shift deletions: " + entry.getKey());
            assertEquals(entry.getValue()[0] / entry.getValue()[2], table.meanSalienceAt(slot), 1.0e-12);
            assertEquals(entry.getValue()[1] / entry.getValue()[2], table.meanColourJumpAt(slot), 1.0e-12);
        }

        // PrimitiveIntSet: insert, resize, remove, clear.
        final PrimitiveIntSet intSet = new PrimitiveIntSet();
        final Set<Integer> refSet = new HashSet<>();
        for (int i = 1; i <= 250; i++) {
            assertEquals(refSet.add(i * 3), intSet.add(i * 3));
        }
        for (int i = 1; i <= 250; i += 2) {
            assertEquals(refSet.remove(i * 3), intSet.remove(i * 3));
        }
        assertEquals(refSet.size(), intSet.size());
        for (int i = 1; i <= 250; i++) {
            assertEquals(refSet.contains(i * 3), intSet.contains(i * 3));
        }
        intSet.clear();
        assertEquals(0, intSet.size());
        assertFalse(intSet.contains(6));

        // PrimitiveMergeHeap: deterministic ordering on weights and tie-breaking by (a, b).
        final PrimitiveMergeHeap heap = new PrimitiveMergeHeap(4);
        heap.push(2.0, 3, 5);
        heap.push(1.0, 4, 8);
        heap.push(1.0, 2, 9);
        heap.push(1.0, 2, 7);
        heap.push(0.5, 9, 10);
        assertEquals(0.5, heap.peekWeight());
        heap.pop();
        assertEquals(1.0, heap.peekWeight());
        assertEquals(2, heap.peekA());
        assertEquals(7, heap.peekB());
        heap.pop();
        assertEquals(2, heap.peekA());
        assertEquals(9, heap.peekB());
        heap.pop();
        assertEquals(4, heap.peekA());
        assertEquals(8, heap.peekB());
        heap.pop();
        assertEquals(2.0, heap.peekWeight());
        heap.pop();
        assertTrue(heap.isEmpty());
    }

    @Test
    void syntheticArtMeshBenchmarks() {
        final int[] sizes = {512, 1024, 2048};
        for (final int size : sizes) {
            final RegionRaster raster = syntheticArtMeshRaster(size, size);
            final double contrast = raster.autoContrast();
            if (size == 512) {
                TextureRegionSegmenter.segmentLevel(
                        raster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, contrast, 2);
            }
            final long allocBefore = currentThreadAllocatedBytes();
            final long startNanos = System.nanoTime();
            final int[] labels = TextureRegionSegmenter.segmentLevel(
                    raster, RegionPlacementParams.DEFAULT_MIN_REGION_RATIO, contrast, 2);
            final long elapsedNanos = System.nanoTime() - startNanos;
            final long allocAfter = currentThreadAllocatedBytes();
            final double elapsedMs = elapsedNanos / 1_000_000.0;
            final double allocMb =
                    (allocAfter >= 0 && allocBefore >= 0) ? (allocAfter - allocBefore) / (1024.0 * 1024.0) : -1.0;
            final int regions = RegionArrays.maxLabel(labels);
            System.out.printf(
                    "BENCH %dx%d (crop=%dx%d, solid=%d/%d): time=%.2f ms, alloc=%.2f MB, regions=%d%n",
                    size,
                    size,
                    raster.width(),
                    raster.height(),
                    raster.solidCount(),
                    raster.width() * raster.height(),
                    elapsedMs,
                    allocMb,
                    regions);
            assertMaskMatchesLabels(raster.mask(), labels);
            assertTrue(regions >= 2, "synthetic ArtMesh must segment into multiple regions at " + size);
        }
    }

    private static void assertMaskMatchesLabels(final boolean[] mask, final int[] labels) {
        assertEquals(mask.length, labels.length);
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                assertTrue(labels[i] > 0, "solid pixel " + i + " must have positive region label");
            } else {
                assertEquals(0, labels[i], "transparent pixel " + i + " must have label 0");
            }
        }
    }

    private static int[] compactNonZero(final int[] labels) {
        final int max = RegionArrays.maxLabel(labels);
        final int[] rank = new int[max + 1];
        int next = 1;
        for (final int label : labels) {
            if (label > 0 && rank[label] == 0) {
                rank[label] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[labels[i]];
        }
        return out;
    }

    /**
     * Generates a realistic synthetic ArtMesh texture with a curved transparent silhouette (~50%
     * coverage), 4 shaded colour blocks, and 2px dark line-art creases.
     */
    static RegionRaster syntheticArtMeshRaster(final int width, final int height) {
        final int[] argb = new int[width * height];
        final double cx = width * 0.5;
        final double cy = height * 0.5;
        final double rx = width * 0.38;
        final double ry = height * 0.42;
        for (int y = 0; y < height; y++) {
            final double dy = (y - cy) / ry;
            for (int x = 0; x < width; x++) {
                final double dx = (x - cx) / rx;
                final double angle = Math.atan2(dy, dx);
                final double radiusScale = 1.0 + 0.14 * Math.sin(3.0 * angle) + 0.08 * Math.cos(5.0 * angle);
                if (dx * dx + dy * dy > radiusScale * radiusScale) {
                    continue;
                }
                final double seamY = cy - height * 0.08 + height * 0.06 * Math.sin(x * 6.0 / width);
                final double seamX = cx + width * 0.04 + width * 0.05 * Math.cos(y * 6.0 / height);
                if (Math.abs(y - seamY) < 1.2 || Math.abs(x - seamX) < 1.2) {
                    argb[y * width + x] = 0xFF28201C;
                    continue;
                }
                final int base =
                        y < seamY ? (x < seamX ? 0xFFE65A4F : 0xFFF2C14E) : (x < seamX ? 0xFF3E7CB1 : 0xFF4FB286);
                final double radial = Math.min(1.0, dx * dx + dy * dy);
                final double shade = 0.86 + 0.14 * (1.0 - radial);
                final int r = Math.min(255, (int) (((base >> 16) & 0xFF) * shade));
                final int g = Math.min(255, (int) (((base >> 8) & 0xFF) * shade));
                final int b = Math.min(255, (int) ((base & 0xFF) * shade));
                argb[y * width + x] = (0xFF << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return RegionRaster.cropped(argb, width, height, 0.0);
    }

    private static long currentThreadAllocatedBytes() {
        final java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            return sunBean.getCurrentThreadAllocatedBytes();
        }
        return -1L;
    }

    // --- Pre-optimization reference implementations for equivalence verification ---

    private static float[] referenceSalience(final float[] lab, final int width, final int height) {
        final double[] axes = {0.0, 45.0, 90.0, 135.0};
        final int[] halfWidths = {1, 2, 3};
        final double[] axisX = new double[axes.length];
        final double[] axisY = new double[axes.length];
        for (int i = 0; i < axes.length; i++) {
            axisX[i] = Math.cos(Math.toRadians(axes[i]));
            axisY[i] = Math.sin(Math.toRadians(axes[i]));
        }
        final float[] out = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double sum = 0.0;
                for (int channel = 0; channel < 3; channel++) {
                    double alongX = 0.0;
                    double alongY = 0.0;
                    for (int oy = -1; oy <= 1; oy++) {
                        for (int ox = -1; ox <= 1; ox++) {
                            if (ox == 0 && oy == 0) {
                                continue;
                            }
                            final int col = Math.max(0, Math.min(width - 1, x + ox));
                            final int row = Math.max(0, Math.min(height - 1, y + oy));
                            final double w = (ox == 0 || oy == 0) ? 10.0 : 3.0;
                            final double tapped = lab[3 * (row * width + col) + channel] * w;
                            alongX += tapped * ox;
                            alongY += tapped * oy;
                        }
                    }
                    sum += (alongX * alongX + alongY * alongY) / (32.0 * 32.0);
                }
                final double gradient = Math.sqrt(sum) / TextureRegionSegmenter.GRADIENT_SALIENCE_SCALE;
                final double centre = lab[3 * (y * width + x)];
                double bestRidge = 0.0;
                for (int a = 0; a < axes.length; a++) {
                    for (final int hw : halfWidths) {
                        final double sx = hw * axisX[a];
                        final double sy = hw * axisY[a];
                        final double fwd = refSample(lab, width, height, x + sx, y + sy);
                        final double bwd = refSample(lab, width, height, x - sx, y - sy);
                        final double dark = Math.min(fwd - centre, bwd - centre);
                        final double bright = Math.min(centre - fwd, centre - bwd);
                        bestRidge = Math.max(bestRidge, Math.max(dark, bright));
                    }
                }
                final double ridge = bestRidge / TextureRegionSegmenter.RIDGE_SALIENCE_SCALE;
                out[y * width + x] = (float) Math.min(1.0, Math.max(0.0, Math.max(gradient, ridge)));
            }
        }
        return out;
    }

    private static double refSample(
            final float[] lab, final int width, final int height, final double x, final double y) {
        final double cx = Math.max(0.0, Math.min(width - 1.0, x));
        final double cy = Math.max(0.0, Math.min(height - 1.0, y));
        final int left = (int) Math.floor(cx);
        final int top = (int) Math.floor(cy);
        final int right = Math.min(width - 1, left + 1);
        final int bottom = Math.min(height - 1, top + 1);
        final double fx = cx - left;
        final double fy = cy - top;
        final double upper = lab[3 * (top * width + left)] * (1.0 - fx) + lab[3 * (top * width + right)] * fx;
        final double lower = lab[3 * (bottom * width + left)] * (1.0 - fx) + lab[3 * (bottom * width + right)] * fx;
        return upper * (1.0 - fy) + lower * fy;
    }

    private record RefBorder(double salience, double colourJump, long pixels) {
        static RefBorder merge(final RefBorder first, final RefBorder second) {
            if (first == null) {
                return second == null ? new RefBorder(0.0, 0.0, 0L) : second;
            }
            return second == null
                    ? first
                    : new RefBorder(
                            first.salience + second.salience,
                            first.colourJump + second.colourJump,
                            first.pixels + second.pixels);
        }

        double meanSalience() {
            return pixels == 0L ? 0.0 : salience / pixels;
        }

        double meanColourJump() {
            return pixels == 0L ? 0.0 : colourJump / pixels;
        }
    }

    private record RefMerge(double weight, int a, int b) implements Comparable<RefMerge> {
        @Override
        public int compareTo(final RefMerge other) {
            int result = Double.compare(weight, other.weight);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(a, other.a);
            return result != 0 ? result : Integer.compare(b, other.b);
        }
    }

    private static int[] referenceMerge(
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int width,
            final int height,
            final double threshold,
            final int minArea) {
        final int labelCount = RegionArrays.maxLabel(labels) + 1;
        final long[] counts = new long[labelCount];
        final double[] sumL = new double[labelCount];
        final double[] sumA = new double[labelCount];
        final double[] sumB = new double[labelCount];
        for (int i = 0; i < labels.length; i++) {
            final int label = labels[i];
            counts[label]++;
            sumL[label] += lab[3 * i];
            sumA[label] += lab[3 * i + 1];
            sumB[label] += lab[3 * i + 2];
        }
        final List<Set<Integer>> adjacency = new ArrayList<>(labelCount);
        for (int i = 0; i < labelCount; i++) {
            adjacency.add(new HashSet<>());
        }
        final Map<Long, RefBorder> borders = new HashMap<>();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                if (x + 1 < width) {
                    refCollect(adjacency, borders, labels, lab, salience, cell, cell + 1);
                }
                if (y + 1 < height) {
                    refCollect(adjacency, borders, labels, lab, salience, cell, cell + width);
                }
            }
        }
        final int[] parent = new int[labelCount];
        for (int i = 0; i < labelCount; i++) {
            parent[i] = i;
        }
        final PriorityQueue<RefMerge> queue = new PriorityQueue<>();
        for (int a = 1; a < labelCount; a++) {
            for (final int b : adjacency.get(a)) {
                if (a < b) {
                    queue.add(new RefMerge(refWeight(a, b, counts, sumL, sumA, sumB, borders, minArea), a, b));
                }
            }
        }
        while (!queue.isEmpty()) {
            final RefMerge candidate = queue.poll();
            final int a = candidate.a();
            final int b = candidate.b();
            if (parent[a] != a || parent[b] != b || !adjacency.get(a).contains(b)) {
                continue;
            }
            final double current = refWeight(a, b, counts, sumL, sumA, sumB, borders, minArea);
            if (Math.abs(candidate.weight() - current) > TextureRegionSegmenter.WEIGHT_DRIFT_EPS) {
                queue.add(new RefMerge(current, a, b));
                continue;
            }
            if (current > threshold) {
                queue.clear();
                break;
            }
            parent[b] = a;
            counts[a] += counts[b];
            sumL[a] += sumL[b];
            sumA[a] += sumA[b];
            sumB[a] += sumB[b];
            final Set<Integer> neighbours = new HashSet<>(adjacency.get(a));
            neighbours.addAll(adjacency.get(b));
            neighbours.remove(a);
            neighbours.remove(b);
            adjacency.set(a, neighbours);
            for (final int neighbour : neighbours) {
                adjacency.get(neighbour).remove(b);
                adjacency.get(neighbour).remove(a);
                adjacency.get(neighbour).add(a);
                borders.put(
                        refPairKey(a, neighbour),
                        RefBorder.merge(
                                borders.remove(refPairKey(b, neighbour)), borders.get(refPairKey(a, neighbour))));
                queue.add(new RefMerge(
                        refWeight(a, neighbour, counts, sumL, sumA, sumB, borders, minArea),
                        Math.min(a, neighbour),
                        Math.max(a, neighbour)));
            }
        }
        final boolean[] present = new boolean[parent.length];
        final int[] resolved = new int[labels.length];
        present[DisjointSets.find(parent, 0)] = true;
        for (int i = 0; i < labels.length; i++) {
            resolved[i] = DisjointSets.find(parent, labels[i]);
            present[resolved[i]] = true;
        }
        final int[] rank = new int[parent.length];
        int next = 0;
        for (int root = 0; root < parent.length; root++) {
            if (present[root]) {
                rank[root] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[resolved[i]];
        }
        return out;
    }

    private static void refCollect(
            final List<Set<Integer>> adjacency,
            final Map<Long, RefBorder> borders,
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int first,
            final int second) {
        final int low = Math.min(labels[first], labels[second]);
        final int high = Math.max(labels[first], labels[second]);
        if (low == high || low == 0) {
            return;
        }
        adjacency.get(low).add(high);
        adjacency.get(high).add(low);
        final double dl = lab[3 * first] - lab[3 * second];
        final double da = lab[3 * first + 1] - lab[3 * second + 1];
        final double db = lab[3 * first + 2] - lab[3 * second + 2];
        final double pairColour = Math.sqrt(dl * dl + da * da + db * db);
        final double pairSalience = Math.max(salience[first], salience[second]);
        borders.merge(refPairKey(low, high), new RefBorder(pairSalience, pairColour, 1L), RefBorder::merge);
    }

    private static long refPairKey(final int a, final int b) {
        final int low = Math.min(a, b);
        final int high = Math.max(a, b);
        return ((long) low << 32) | (high & 0xFFFF_FFFFL);
    }

    private static double refWeight(
            final int a,
            final int b,
            final long[] counts,
            final double[] sumL,
            final double[] sumA,
            final double[] sumB,
            final Map<Long, RefBorder> borders,
            final int minArea) {
        final double dl = sumL[a] / counts[a] - sumL[b] / counts[b];
        final double da = sumA[a] / counts[a] - sumA[b] / counts[b];
        final double db = sumB[a] / counts[a] - sumB[b] / counts[b];
        final double meanColour = Math.sqrt(dl * dl + da * da + db * db);
        final RefBorder border = borders.get(refPairKey(a, b));
        final double borderColour = border == null ? 0.0 : border.meanColourJump();
        final double ridgeBarrier =
                TextureRegionSegmenter.RIDGE_MERGE_WEIGHT * (border == null ? 0.0 : border.meanSalience());
        final double borderSignal = Math.max(borderColour, ridgeBarrier);
        final double smoothGate = Math.min(1.0, borderSignal / TextureRegionSegmenter.SMOOTH_BORDER_GATE);
        final double effectiveColour =
                Math.max(meanColour * smoothGate, TextureRegionSegmenter.LOCAL_BORDER_COLOUR_WEIGHT * borderColour);
        final double distance = effectiveColour + ridgeBarrier;
        final long smaller = Math.min(counts[a], counts[b]);
        if (smaller < TextureRegionSegmenter.MIN_NOISE_PIXELS) {
            return distance / TextureRegionSegmenter.SMALL_AREA_WEIGHT_DIVISOR;
        }
        return smaller < minArea ? distance / TextureRegionSegmenter.SUB_THRESHOLD_WEIGHT_DIVISOR : distance;
    }
}
