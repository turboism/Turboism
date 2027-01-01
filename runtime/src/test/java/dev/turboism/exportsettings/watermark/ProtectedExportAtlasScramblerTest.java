package dev.turboism.exportsettings.watermark;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.exportsettings.moc3.Moc3UvMaskUtils;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Bit-for-bit equivalence, maximal-rect pruning, and large-atlas scale regression tests for
 * {@link ProtectedExportAtlasScrambler}.
 */
final class ProtectedExportAtlasScramblerTest {

    private static final int SOURCE_MARGIN_PX = 2;
    private static final int GUTTER_PX = 4;
    private static final int MAX_ATLAS_DIMENSION = 4096;
    private static final int ROTATION_COUNT = 4;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final String SEED_DOMAIN = "turboism-atlas-scramble-v1:";

    @TempDir
    Path tempDir;

    @Test
    void splitFreeRectsMatchesBaselineOrderAndPreservesSingleCopyOnEqualSplits() {
        final List<ProtectedExportAtlasScrambler.Rect> actual = new ArrayList<>();
        final List<ProtectedExportAtlasScrambler.Rect> baseline = new ArrayList<>();
        actual.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 1024, 1024));
        baseline.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 1024, 1024));

        final Random rng = new Random(0x5EED_1234L);
        for (int step = 0; step < 200; step++) {
            final int w = 16 + rng.nextInt(80);
            final int h = 16 + rng.nextInt(80);
            final ProtectedExportAtlasScrambler.Rect chosen = pickBestFreeRect(actual, w, h);
            if (chosen == null) {
                break;
            }
            ProtectedExportAtlasScrambler.splitFreeRects(actual, chosen);
            baselineSplitFreeRects(baseline, chosen);

            assertEquals(baseline, actual, "maximal free-rect list diverged at step " + step);
            assertContainmentFree(actual);
        }

        // Explicitly verify that two equal newly split rectangles retain one copy rather than dropping both.
        final List<ProtectedExportAtlasScrambler.Rect> equalSplitCase = new ArrayList<>();
        equalSplitCase.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 20, 10));
        equalSplitCase.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 10, 20));
        ProtectedExportAtlasScrambler.splitFreeRects(
                equalSplitCase, new ProtectedExportAtlasScrambler.Rect(10, 0, 10, 10));
        assertContainmentFree(equalSplitCase);
        assertTrue(
                equalSplitCase.contains(new ProtectedExportAtlasScrambler.Rect(0, 0, 10, 20)),
                "non-intersecting rect must be retained");

        final List<ProtectedExportAtlasScrambler.Rect> duplicateSplits = new ArrayList<>();
        duplicateSplits.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 10, 10));
        duplicateSplits.add(new ProtectedExportAtlasScrambler.Rect(0, 0, 10, 10));
        ProtectedExportAtlasScrambler.splitFreeRects(
                duplicateSplits, new ProtectedExportAtlasScrambler.Rect(5, 0, 5, 10));
        assertEquals(List.of(new ProtectedExportAtlasScrambler.Rect(0, 0, 5, 10)), duplicateSplits);
    }

    @Test
    void scramblePagesMatchesBaselineBitForBitAcrossRotationsClippingAndGutterBleed() throws Exception {
        final int srcSize = 512;
        final float[][] uvRects = buildVariedGridUvRects(6, 6, srcSize, true);
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMultiMeshMoc3(uvRects);
        final int[] srcPixels = buildRichSourceAtlas(srcSize, srcSize, uvRects);

        for (String seedKey : List.of("bit-exact-seed-alpha", "bit-exact-seed-beta", "bit-exact-seed-gamma")) {
            final Moc3Binary actualMoc = Moc3Binary.parse(mocBytes.clone());
            final ProtectedExportTexturePage actualPage = ProtectedExportTexturePage.fromMemory(
                    tempDir.resolve("actual-" + seedKey + ".png"), srcSize, srcSize, srcPixels.clone());

            final ProtectedExportAtlasScrambler.ScrambleResult actualResult =
                    ProtectedExportAtlasScrambler.scramblePages(actualMoc, List.of(actualPage), seedKey);

            final Moc3Binary baselineMoc = Moc3Binary.parse(mocBytes.clone());
            final BaselinePageResult baselineResult =
                    baselineScrambleSinglePage(baselineMoc, srcSize, srcSize, srcPixels.clone(), seedKey);

            assertEquals(1, actualResult.pagesScrambled());
            assertEquals(uvRects.length, actualResult.islandsRepacked());
            assertEquals(0, actualResult.pagesSkipped());
            assertEquals(baselineResult.width, actualPage.width(), "output width mismatch for " + seedKey);
            assertEquals(baselineResult.height, actualPage.height(), "output height mismatch for " + seedKey);
            assertArrayEquals(
                    baselineMoc.readFloatSection(Moc3Binary.SEC_UVS, baselineMoc.uvFloatCount()),
                    actualMoc.readFloatSection(Moc3Binary.SEC_UVS, actualMoc.uvFloatCount()),
                    "remapped UVs must be bit-for-bit identical for " + seedKey);
            assertArrayEquals(
                    baselineResult.pixels,
                    actualPage.argb(),
                    "output ARGB pixels (including 4px gutter bleed) must be bit-for-bit identical for " + seedKey);
        }
    }

    @Test
    void packIslandsPrefilterHandlesOverflowAndNonSquareSourceDimensions() throws Exception {
        // Tightly packed 256x128 non-square atlas whose 4px gutters force upgrading to 512x512.
        final int srcW = 256;
        final int srcH = 128;
        final float[][] uvRects = new float[8][4];
        for (int i = 0; i < 8; i++) {
            final int col = i % 4;
            final int row = i / 4;
            final float u0 = (col * 64 + 1) / (float) srcW;
            final float v0 = (row * 64 + 1) / (float) srcH;
            final float u1 = ((col + 1) * 64 - 1) / (float) srcW;
            final float v1 = ((row + 1) * 64 - 1) / (float) srcH;
            uvRects[i] = new float[] {u0, v0, u1, v1};
        }
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMultiMeshMoc3(uvRects);
        final int[] srcPixels = buildRichSourceAtlas(srcW, srcH, uvRects);

        final Moc3Binary actualMoc = Moc3Binary.parse(mocBytes.clone());
        final ProtectedExportTexturePage actualPage =
                ProtectedExportTexturePage.fromMemory(tempDir.resolve("overflow.png"), srcW, srcH, srcPixels.clone());

        final ProtectedExportAtlasScrambler.ScrambleResult actualResult =
                ProtectedExportAtlasScrambler.scramblePages(actualMoc, List.of(actualPage), "overflow-seed");

        final Moc3Binary baselineMoc = Moc3Binary.parse(mocBytes.clone());
        final BaselinePageResult baselineResult =
                baselineScrambleSinglePage(baselineMoc, srcW, srcH, srcPixels.clone(), "overflow-seed");

        assertEquals(1, actualResult.pagesScrambled());
        assertEquals(uvRects.length, actualResult.islandsRepacked());
        assertTrue(actualPage.width() > srcW || actualPage.height() > srcH, "overflow must upgrade atlas dimension");
        assertEquals(baselineResult.width, actualPage.width());
        assertEquals(baselineResult.height, actualPage.height());
        assertArrayEquals(
                baselineMoc.readFloatSection(Moc3Binary.SEC_UVS, baselineMoc.uvFloatCount()),
                actualMoc.readFloatSection(Moc3Binary.SEC_UVS, actualMoc.uvFloatCount()));
        assertArrayEquals(baselineResult.pixels, actualPage.argb());
    }

    @Test
    void scramblesLarge4kAtlasWith625IslandsQuicklyAndLosslessly() throws Exception {
        final int atlasSize = 4096;
        final int grid = 25; // 625 ArtMesh islands
        final float[][] uvRects = buildVariedGridUvRects(grid, grid, atlasSize, false);
        final byte[] mocBytes = Moc3HardeningAndWatermarkTest.buildMultiMeshMoc3(uvRects);
        final int[] srcPixels = buildRichSourceAtlas(atlasSize, atlasSize, uvRects);

        final Moc3Binary moc = Moc3Binary.parse(mocBytes);
        final float[] beforeUvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        final int[] uvBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, moc.artMeshCount());
        final int[] idxBegins =
                moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, moc.artMeshCount());
        final int[] idxCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, moc.artMeshCount());
        final int[] indices = moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount());

        final ProtectedExportTexturePage page = ProtectedExportTexturePage.fromMemory(
                tempDir.resolve("large-4k.png"), atlasSize, atlasSize, srcPixels.clone());

        final long startNanos = System.nanoTime();
        final ProtectedExportAtlasScrambler.ScrambleResult result =
                ProtectedExportAtlasScrambler.scramblePages(moc, List.of(page), "large-4k-625-islands");
        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertEquals(1, result.pagesScrambled());
        assertEquals(grid * grid, result.islandsRepacked());
        assertEquals(0, result.pagesSkipped());
        assertTrue(
                elapsedMs < 15_000L,
                "625-island 4K atlas scramble should complete well under 15s, took " + elapsedMs + " ms");

        final float[] afterUvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        assertFalse(Arrays.equals(beforeUvs, afterUvs));

        final int dstW = page.width();
        final int dstH = page.height();
        final int[] dstPixels = page.argb();
        for (int m = 0; m < moc.artMeshCount(); m++) {
            final int ub = uvBegins[m];
            final int ib = idxBegins[m];
            final int ic = idxCounts[m];
            for (int t = 0; t + 2 < ic; t += 3) {
                final int v0 = indices[ib + t];
                final int v1 = indices[ib + t + 1];
                final int v2 = indices[ib + t + 2];
                final float bu = 0.273f * beforeUvs[ub + v0 * 2]
                        + 0.316f * beforeUvs[ub + v1 * 2]
                        + 0.411f * beforeUvs[ub + v2 * 2];
                final float bv = 0.273f * beforeUvs[ub + v0 * 2 + 1]
                        + 0.316f * beforeUvs[ub + v1 * 2 + 1]
                        + 0.411f * beforeUvs[ub + v2 * 2 + 1];
                final float au = 0.273f * afterUvs[ub + v0 * 2]
                        + 0.316f * afterUvs[ub + v1 * 2]
                        + 0.411f * afterUvs[ub + v2 * 2];
                final float av = 0.273f * afterUvs[ub + v0 * 2 + 1]
                        + 0.316f * afterUvs[ub + v1 * 2 + 1]
                        + 0.411f * afterUvs[ub + v2 * 2 + 1];
                final int bx = (int) Math.floor(bu * atlasSize);
                final int by = (int) Math.floor(bv * atlasSize);
                final int ax = (int) Math.floor(au * dstW);
                final int ay = (int) Math.floor(av * dstH);
                assertEquals(
                        srcPixels[by * atlasSize + bx], dstPixels[ay * dstW + ax], "pixel mismatch on 4K mesh " + m);
            }
        }
    }

    // ------------------------------------------------------------------
    // Test helpers & baseline reference implementation for bit-exactness
    // ------------------------------------------------------------------

    private static float[][] buildVariedGridUvRects(
            final int cols, final int rows, final int atlasSize, final boolean includeBoundaryTouching) {
        final float[][] rects = new float[cols * rows][4];
        final int cellW = atlasSize / cols;
        final int cellH = atlasSize / rows;
        final Random rng = new Random(0xC0FFEE_42L);
        int idx = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int x0 = c * cellW + 10 + rng.nextInt(Math.max(1, cellW / 6));
                int y0 = r * cellH + 10 + rng.nextInt(Math.max(1, cellH / 6));
                int w = Math.max(12, cellW / 2 - rng.nextInt(Math.max(1, cellW / 5)));
                int h = Math.max(12, cellH / 2 - rng.nextInt(Math.max(1, cellH / 5)));
                int x1 = Math.min((c + 1) * cellW - 8, x0 + w);
                int y1 = Math.min((r + 1) * cellH - 8, y0 + h);
                if (includeBoundaryTouching && r == 0 && c == 0) {
                    x0 = 0;
                    y0 = 0;
                }
                if (includeBoundaryTouching && r == rows - 1 && c == cols - 1) {
                    x1 = atlasSize;
                    y1 = atlasSize;
                }
                rects[idx++] = new float[] {
                    x0 / (float) atlasSize, y0 / (float) atlasSize, x1 / (float) atlasSize, y1 / (float) atlasSize
                };
            }
        }
        return rects;
    }

    private static int[] buildRichSourceAtlas(final int width, final int height, final float[][] uvRects) {
        final int[] pixels = new int[width * height];
        for (int m = 0; m < uvRects.length; m++) {
            final int x0 = Math.max(0, (int) Math.floor(uvRects[m][0] * width));
            final int y0 = Math.max(0, (int) Math.floor(uvRects[m][1] * height));
            final int x1 = Math.min(width, (int) Math.ceil(uvRects[m][2] * width));
            final int y1 = Math.min(height, (int) Math.ceil(uvRects[m][3] * height));
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    // Leave a few interior transparent pixels and include opaque-black pixels to exercise gutter rules.
                    if (((x - x0) == 2 && (y - y0) == 2)) {
                        pixels[y * width + x] = 0;
                    } else if ((x - x0) == 1 && (y - y0) == 1) {
                        pixels[y * width + x] = 0xFF000000;
                    } else {
                        final int alpha = ((x + y) % 5 == 0) ? 0x80 : 0xFF;
                        final int r = ((m * 37 + (x - x0) * 5) & 0xFF);
                        final int g = ((m * 73 + (y - y0) * 7) & 0xFF);
                        final int b = ((m * 19 + (x - x0) + (y - y0)) & 0xFF);
                        pixels[y * width + x] = (alpha << 24) | (r << 16) | (g << 8) | b;
                    }
                }
            }
        }
        return pixels;
    }

    private static ProtectedExportAtlasScrambler.Rect pickBestFreeRect(
            final List<ProtectedExportAtlasScrambler.Rect> freeRects, final int pw, final int ph) {
        int bestShort = Integer.MAX_VALUE;
        int bestLong = Integer.MAX_VALUE;
        ProtectedExportAtlasScrambler.Rect chosen = null;
        for (ProtectedExportAtlasScrambler.Rect free : freeRects) {
            if (pw <= free.w() && ph <= free.h()) {
                final int shortSide = Math.min(free.w() - pw, free.h() - ph);
                final int longSide = Math.max(free.w() - pw, free.h() - ph);
                if (shortSide < bestShort || (shortSide == bestShort && longSide < bestLong)) {
                    bestShort = shortSide;
                    bestLong = longSide;
                    chosen = new ProtectedExportAtlasScrambler.Rect(free.x(), free.y(), pw, ph);
                }
            }
        }
        return chosen;
    }

    private static void assertContainmentFree(final List<ProtectedExportAtlasScrambler.Rect> rects) {
        for (int i = 0; i < rects.size(); i++) {
            for (int j = 0; j < rects.size(); j++) {
                if (i != j) {
                    assertFalse(
                            rects.get(j).contains(rects.get(i)),
                            "rect " + rects.get(i) + " should not be contained by " + rects.get(j));
                }
            }
        }
    }

    private static void baselineSplitFreeRects(
            final List<ProtectedExportAtlasScrambler.Rect> freeRects, final ProtectedExportAtlasScrambler.Rect used) {
        final List<ProtectedExportAtlasScrambler.Rect> next = new ArrayList<>(freeRects.size() + 4);
        for (ProtectedExportAtlasScrambler.Rect free : freeRects) {
            if (!free.intersects(used)) {
                next.add(free);
                continue;
            }
            if (used.x() > free.x() && used.x() < free.x() + free.w()) {
                next.add(new ProtectedExportAtlasScrambler.Rect(free.x(), free.y(), used.x() - free.x(), free.h()));
            }
            if (used.x() + used.w() < free.x() + free.w()) {
                next.add(new ProtectedExportAtlasScrambler.Rect(
                        used.x() + used.w(), free.y(), (free.x() + free.w()) - (used.x() + used.w()), free.h()));
            }
            if (used.y() > free.y() && used.y() < free.y() + free.h()) {
                next.add(new ProtectedExportAtlasScrambler.Rect(free.x(), free.y(), free.w(), used.y() - free.y()));
            }
            if (used.y() + used.h() < free.y() + free.h()) {
                next.add(new ProtectedExportAtlasScrambler.Rect(
                        free.x(), used.y() + used.h(), free.w(), (free.y() + free.h()) - (used.y() + used.h())));
            }
        }
        freeRects.clear();
        for (int i = 0; i < next.size(); i++) {
            final ProtectedExportAtlasScrambler.Rect candidate = next.get(i);
            boolean contained = false;
            for (int j = 0; j < next.size(); j++) {
                if (i != j && next.get(j).contains(candidate)) {
                    contained = true;
                    break;
                }
            }
            if (!contained) {
                freeRects.add(candidate);
            }
        }
    }

    private record BaselinePageResult(int width, int height, int[] pixels) {}

    private static final class BaselineIsland {
        final int meshIndex;
        final int sx0;
        final int sy0;
        final int sw;
        final int sh;
        final boolean[] mask;
        int rotation;

        BaselineIsland(
                final int meshIndex, final int sx0, final int sy0, final int sw, final int sh, final boolean[] mask) {
            this.meshIndex = meshIndex;
            this.sx0 = sx0;
            this.sy0 = sy0;
            this.sw = sw;
            this.sh = sh;
            this.mask = mask;
        }

        int packedWidth() {
            final int rw = (rotation == 1 || rotation == 3) ? sh : sw;
            return rw + 2 * GUTTER_PX;
        }

        int packedHeight() {
            final int rh = (rotation == 1 || rotation == 3) ? sw : sh;
            return rh + 2 * GUTTER_PX;
        }
    }

    private record BaselinePlacement(BaselineIsland island, int innerX, int innerY, int rotation) {
        int rotatedWidth() {
            return (rotation == 1 || rotation == 3) ? island.sh : island.sw;
        }

        int rotatedHeight() {
            return (rotation == 1 || rotation == 3) ? island.sw : island.sh;
        }
    }

    private static BaselinePageResult baselineScrambleSinglePage(
            final Moc3Binary moc, final int srcW, final int srcH, final int[] srcPixels, final String seedKey) {
        final int meshCount = moc.artMeshCount();
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] uvBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, meshCount);
        final int[] idxBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, meshCount);
        final int[] idxCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, meshCount);
        final float[] uvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        final int[] vertexIndices = moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount());

        final List<BaselineIsland> islands = new ArrayList<>(meshCount);
        for (int m = 0; m < meshCount; m++) {
            float minU = Float.POSITIVE_INFINITY;
            float maxU = Float.NEGATIVE_INFINITY;
            float minV = Float.POSITIVE_INFINITY;
            float maxV = Float.NEGATIVE_INFINITY;
            for (int v = 0; v < vertexCounts[m]; v++) {
                final float u = uvs[uvBegins[m] + v * 2];
                final float vv = uvs[uvBegins[m] + v * 2 + 1];
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, vv);
                maxV = Math.max(maxV, vv);
            }
            final int sx0 = Math.max(0, (int) Math.floor(minU * srcW) - SOURCE_MARGIN_PX);
            final int sy0 = Math.max(0, (int) Math.floor(minV * srcH) - SOURCE_MARGIN_PX);
            final int sx1 = Math.min(srcW, (int) Math.ceil(maxU * srcW) + SOURCE_MARGIN_PX);
            final int sy1 = Math.min(srcH, (int) Math.ceil(maxV * srcH) + SOURCE_MARGIN_PX);
            final int sw = sx1 - sx0;
            final int sh = sy1 - sy0;
            final boolean[] raw = new boolean[sw * sh];
            Moc3UvMaskUtils.rasterizeMeshTriangles(
                    raw, sw, sh, sx0, sy0, uvBegins[m], idxBegins[m], idxCounts[m], uvs, vertexIndices, srcW, srcH);
            final boolean[] mask = Moc3UvMaskUtils.dilateMask(raw, sw, sh, SOURCE_MARGIN_PX);
            islands.add(new BaselineIsland(m, sx0, sy0, sw, sh, mask));
        }

        final long baseSeed = ByteBuffer.wrap(Sha256.bytes((SEED_DOMAIN + seedKey).getBytes(StandardCharsets.UTF_8)))
                .getLong(0);
        final Random rng = new Random(baseSeed);
        Collections.shuffle(islands, rng);
        for (BaselineIsland island : islands) {
            island.rotation = rng.nextInt(ROTATION_COUNT);
        }

        final List<int[]> candidateDims = new ArrayList<>();
        candidateDims.add(new int[] {srcW, srcH});
        int dim = Math.max(nextPowerOfTwo(Math.max(srcW, srcH)), 256);
        while (dim <= MAX_ATLAS_DIMENSION) {
            if (dim != srcW || dim != srcH) {
                candidateDims.add(new int[] {dim, dim});
            }
            dim *= 2;
        }
        final List<BaselineIsland> sorted = new ArrayList<>(islands);
        sorted.sort(Comparator.comparingInt((BaselineIsland is) -> Math.max(is.packedWidth(), is.packedHeight()))
                .thenComparingInt(is -> is.packedWidth() * is.packedHeight())
                .reversed());

        List<BaselinePlacement> placements = null;
        int dstW = 0;
        int dstH = 0;
        for (int[] dims : candidateDims) {
            placements = baselineTryMaxRectsBssf(sorted, dims[0], dims[1]);
            if (placements != null) {
                dstW = dims[0];
                dstH = dims[1];
                break;
            }
        }
        assertTrue(placements != null, "baseline packing must succeed");

        final int[] dstPixels = new int[dstW * dstH];
        for (BaselinePlacement placement : placements) {
            baselineBlitIslandWithGutter(srcPixels, srcW, srcH, dstPixels, dstW, dstH, placement);
            baselineRemapMeshUvs(
                    uvs,
                    uvBegins[placement.island.meshIndex],
                    vertexCounts[placement.island.meshIndex],
                    srcW,
                    srcH,
                    dstW,
                    dstH,
                    placement);
        }
        moc.writeFloatSection(Moc3Binary.SEC_UVS, uvs);
        return new BaselinePageResult(dstW, dstH, dstPixels);
    }

    private static List<BaselinePlacement> baselineTryMaxRectsBssf(
            final List<BaselineIsland> islands, final int binW, final int binH) {
        final List<ProtectedExportAtlasScrambler.Rect> freeRects = new ArrayList<>();
        freeRects.add(new ProtectedExportAtlasScrambler.Rect(0, 0, binW, binH));
        final List<BaselinePlacement> placements = new ArrayList<>(islands.size());

        for (BaselineIsland island : islands) {
            final int pw = island.packedWidth();
            final int ph = island.packedHeight();
            int bestShort = Integer.MAX_VALUE;
            int bestLong = Integer.MAX_VALUE;
            ProtectedExportAtlasScrambler.Rect chosen = null;
            int chosenRotation = island.rotation;

            for (ProtectedExportAtlasScrambler.Rect free : freeRects) {
                if (pw <= free.w() && ph <= free.h()) {
                    final int shortSide = Math.min(free.w() - pw, free.h() - ph);
                    final int longSide = Math.max(free.w() - pw, free.h() - ph);
                    if (shortSide < bestShort || (shortSide == bestShort && longSide < bestLong)) {
                        bestShort = shortSide;
                        bestLong = longSide;
                        chosen = new ProtectedExportAtlasScrambler.Rect(free.x(), free.y(), pw, ph);
                        chosenRotation = island.rotation;
                    }
                }
                if (ph <= free.w() && pw <= free.h()) {
                    final int shortSide = Math.min(free.w() - ph, free.h() - pw);
                    final int longSide = Math.max(free.w() - ph, free.h() - pw);
                    if (shortSide < bestShort || (shortSide == bestShort && longSide < bestLong)) {
                        bestShort = shortSide;
                        bestLong = longSide;
                        chosen = new ProtectedExportAtlasScrambler.Rect(free.x(), free.y(), ph, pw);
                        chosenRotation = (island.rotation + 1) % ROTATION_COUNT;
                    }
                }
            }
            if (chosen == null) {
                return null;
            }
            placements.add(
                    new BaselinePlacement(island, chosen.x() + GUTTER_PX, chosen.y() + GUTTER_PX, chosenRotation));
            baselineSplitFreeRects(freeRects, chosen);
        }
        return placements;
    }

    private static void baselineBlitIslandWithGutter(
            final int[] srcPixels,
            final int srcW,
            final int srcH,
            final int[] dstPixels,
            final int dstW,
            final int dstH,
            final BaselinePlacement placement) {
        final BaselineIsland is = placement.island;
        final int rw = placement.rotatedWidth();
        final int rh = placement.rotatedHeight();
        final int ox = placement.innerX;
        final int oy = placement.innerY;

        for (int j = 0; j < is.sh; j++) {
            final int sy = is.sy0 + j;
            for (int i = 0; i < is.sw; i++) {
                if (!is.mask[j * is.sw + i]) {
                    continue;
                }
                final int sx = is.sx0 + i;
                final int argb = srcPixels[sy * srcW + sx];
                final int dx;
                final int dy;
                switch (placement.rotation) {
                    case 0 -> {
                        dx = ox + i;
                        dy = oy + j;
                    }
                    case 1 -> {
                        dx = ox + (is.sh - 1 - j);
                        dy = oy + i;
                    }
                    case 2 -> {
                        dx = ox + (is.sw - 1 - i);
                        dy = oy + (is.sh - 1 - j);
                    }
                    case 3 -> {
                        dx = ox + j;
                        dy = oy + (is.sw - 1 - i);
                    }
                    default -> throw new IllegalStateException("unexpected rotation: " + placement.rotation);
                }
                if (dx >= 0 && dx < dstW && dy >= 0 && dy < dstH) {
                    dstPixels[dy * dstW + dx] = argb;
                }
            }
        }

        final int gx0 = Math.max(0, ox - GUTTER_PX);
        final int gy0 = Math.max(0, oy - GUTTER_PX);
        final int gx1 = Math.min(dstW, ox + rw + GUTTER_PX);
        final int gy1 = Math.min(dstH, oy + rh + GUTTER_PX);
        final int gw = gx1 - gx0;
        final int gh = gy1 - gy0;
        if (gw <= 0 || gh <= 0) {
            return;
        }
        int[] patch = new int[gw * gh];
        for (int y = 0; y < gh; y++) {
            System.arraycopy(dstPixels, (gy0 + y) * dstW + gx0, patch, y * gw, gw);
        }
        for (int step = 0; step < GUTTER_PX; step++) {
            final int[] next = Arrays.copyOf(patch, patch.length);
            for (int y = 0; y < gh; y++) {
                final int row = y * gw;
                for (int x = 0; x < gw; x++) {
                    if (patch[row + x] != 0) {
                        continue;
                    }
                    final int donor = baselineNearestColoredNeighbor(patch, gw, gh, x, y);
                    if (donor != 0) {
                        next[row + x] = donor & RGB_MASK;
                    }
                }
            }
            patch = next;
        }
        for (int y = 0; y < gh; y++) {
            System.arraycopy(patch, y * gw, dstPixels, (gy0 + y) * dstW + gx0, gw);
        }
    }

    private static int baselineNearestColoredNeighbor(
            final int[] patch, final int w, final int h, final int x, final int y) {
        final int[] offsets = {-1, 0, 1, 0, 0, -1, 0, 1};
        for (int i = 0; i < offsets.length; i += 2) {
            final int nx = x + offsets[i];
            final int ny = y + offsets[i + 1];
            if (nx >= 0 && nx < w && ny >= 0 && ny < h) {
                final int px = patch[ny * w + nx];
                if (((px >>> 24) & 0xFF) > 0 || (px & RGB_MASK) != 0) {
                    return px;
                }
            }
        }
        return 0;
    }

    private static void baselineRemapMeshUvs(
            final float[] uvs,
            final int uvBegin,
            final int vertexCount,
            final int srcW,
            final int srcH,
            final int dstW,
            final int dstH,
            final BaselinePlacement placement) {
        final BaselineIsland is = placement.island;
        final float ox = placement.innerX;
        final float oy = placement.innerY;
        for (int v = 0; v < vertexCount; v++) {
            final int idx = uvBegin + v * 2;
            final float lx = uvs[idx] * srcW - is.sx0;
            final float ly = uvs[idx + 1] * srcH - is.sy0;
            final float newPx;
            final float newPy;
            switch (placement.rotation) {
                case 0 -> {
                    newPx = ox + lx;
                    newPy = oy + ly;
                }
                case 1 -> {
                    newPx = ox + is.sh - ly;
                    newPy = oy + lx;
                }
                case 2 -> {
                    newPx = ox + is.sw - lx;
                    newPy = oy + is.sh - ly;
                }
                case 3 -> {
                    newPx = ox + ly;
                    newPy = oy + is.sw - lx;
                }
                default -> throw new IllegalStateException("unexpected rotation: " + placement.rotation);
            }
            uvs[idx] = newPx / dstW;
            uvs[idx + 1] = newPy / dstH;
        }
    }

    private static int nextPowerOfTwo(final int value) {
        int result = 1;
        while (result < value && result < MAX_ATLAS_DIMENSION) {
            result <<= 1;
        }
        return result;
    }
}
