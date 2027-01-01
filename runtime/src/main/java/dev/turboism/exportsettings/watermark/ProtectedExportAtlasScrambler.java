package dev.turboism.exportsettings.watermark;

import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.exportsettings.moc3.Moc3UvMaskUtils;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Scrambles staged texture-atlas pages by repacking ArtMesh islands with deterministic
 * permutation and lossless 90-degree rotations, updating {@code .moc3} UVs in place.
 *
 * <p>Every rotation is an exact integer pixel transposition (0, 90, 180, or 270 degrees)
 * surrounded by an edge-bleed gutter so GPU bilinear sampling renders identically while the
 * exported PNG atlas loses its visual layout and body-part grouping.</p>
 */
final class ProtectedExportAtlasScrambler {

    private static final int SOURCE_MARGIN_PX = 2;
    private static final int GUTTER_PX = 4;
    private static final int MAX_ATLAS_DIMENSION = 4096;
    private static final int ROTATION_COUNT = 4;
    private static final int ROT_0 = 0;
    private static final int ROT_90 = 1;
    private static final int ROT_180 = 2;
    private static final int ROT_270 = 3;
    private static final int FLOATS_PER_UV = Moc3UvMaskUtils.FLOATS_PER_UV;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final float UV_MIN_ALLOWED = -0.001f;
    private static final float UV_MAX_ALLOWED = 1.001f;
    private static final long BYTES_PER_ARGB_PIXEL = 4L;
    private static final long WORKSPACE_BYTES_PER_SOURCE_PIXEL = 2L;
    private static final long WORKSPACE_FIXED_OVERHEAD_BYTES = 64L * 1024L;
    private static final int DEFAULT_UNLOADED_DIMENSION = 2048;
    private static final long DEFAULT_UNLOADED_PAGE_BYTES =
            estimateWorkingSetBytes(DEFAULT_UNLOADED_DIMENSION, DEFAULT_UNLOADED_DIMENSION);
    private static final String SEED_DOMAIN = "turboism-atlas-scramble-v1:";

    private ProtectedExportAtlasScrambler() {}

    /** Summary of one texture-atlas scrambling pass. */
    record ScrambleResult(int pagesScrambled, int islandsRepacked, int pagesSkipped) {}

    /**
     * Scrambles eligible texture pages referenced by {@code texturePaths} and rewrites
     * corresponding ArtMesh UV coordinates inside {@code moc} in place.
     */
    static ScrambleResult scramble(final Moc3Binary moc, final List<Path> texturePaths, final String seedKey)
            throws IOException {
        Objects.requireNonNull(moc, "moc");
        Objects.requireNonNull(texturePaths, "texturePaths");
        if (moc.artMeshCount() == 0 || texturePaths.isEmpty()) {
            return new ScrambleResult(0, 0, 0);
        }
        final List<ProtectedExportTexturePage> pages = new ArrayList<>(texturePaths.size());
        for (Path texturePath : texturePaths) {
            pages.add(ProtectedExportTexturePage.fromDisk(texturePath));
        }
        final ScrambleResult result = scramblePages(moc, pages, seedKey);
        ProtectedExportTextureEncoder.writeDirtyPages(pages);
        return result;
    }

    /**
     * Scrambles eligible in-memory texture pages in place without encoding PNGs to disk, rewriting
     * corresponding ArtMesh UV coordinates inside {@code moc} and updating each scrambled page's
     * pixel buffer and dimensions.
     */
    static ScrambleResult scramblePages(
            final Moc3Binary moc, final List<ProtectedExportTexturePage> texturePages, final String seedKey)
            throws IOException {
        return scramblePages(
                moc,
                texturePages,
                seedKey,
                ProtectedExportPageExecutor.defaultBudget(),
                ProtectedExportPageExecutor.defaultWorkerCount());
    }

    /** Test seam accepting explicit byte budget and worker concurrency bounds. */
    static ScrambleResult scramblePages(
            final Moc3Binary moc,
            final List<ProtectedExportTexturePage> texturePages,
            final String seedKey,
            final ProtectedExportPageExecutor.PageByteBudget budget,
            final int maxWorkers)
            throws IOException {
        Objects.requireNonNull(moc, "moc");
        Objects.requireNonNull(texturePages, "texturePages");
        Objects.requireNonNull(budget, "budget");
        final int meshCount = moc.artMeshCount();
        if (meshCount == 0 || texturePages.isEmpty()) {
            return new ScrambleResult(0, 0, 0);
        }

        final int[] textureNos = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, meshCount);
        final int[] vertexCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] uvBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, meshCount);
        final int[] idxBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, meshCount);
        final int[] idxCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, meshCount);
        final float[] uvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        final int[] vertexIndices = moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount());

        final Map<Integer, List<Integer>> meshesByPage = new HashMap<>();
        for (int m = 0; m < meshCount; m++) {
            final int page = textureNos[m];
            if (page >= 0 && page < texturePages.size()) {
                meshesByPage.computeIfAbsent(page, k -> new ArrayList<>()).add(m);
            }
        }

        final long baseSeed = deriveSeed(seedKey == null ? "" : seedKey);
        final List<PageScrambleResult> pageResults = ProtectedExportPageExecutor.executePages(
                texturePages.size(),
                page -> estimatePageWorkingSetBytes(texturePages.get(page)),
                ScrambleWorkspace::new,
                (page, workspace) -> scrambleSinglePage(
                        page,
                        meshesByPage.get(page),
                        texturePages.get(page),
                        vertexCounts,
                        uvBegins,
                        idxBegins,
                        idxCounts,
                        uvs,
                        vertexIndices,
                        baseSeed,
                        workspace),
                budget,
                maxWorkers);

        int pagesScrambled = 0;
        int islandsRepacked = 0;
        int pagesSkipped = 0;
        boolean uvsModified = false;

        for (int page = 0; page < pageResults.size(); page++) {
            final PageScrambleResult result = pageResults.get(page);
            if (result == null) {
                pagesSkipped++;
                continue;
            }
            for (UvRemap remap : result.uvRemaps) {
                remapMeshUvs(
                        uvs,
                        uvBegins[remap.meshIndex],
                        vertexCounts[remap.meshIndex],
                        result.srcW,
                        result.srcH,
                        result.dstW,
                        result.dstH,
                        remap);
            }
            pagesScrambled++;
            islandsRepacked += result.uvRemaps.size();
            uvsModified = true;
        }

        if (uvsModified) {
            moc.writeFloatSection(Moc3Binary.SEC_UVS, uvs);
        }
        return new ScrambleResult(pagesScrambled, islandsRepacked, pagesSkipped);
    }

    private static long estimatePageWorkingSetBytes(final ProtectedExportTexturePage texPage) {
        if (texPage == null) {
            return 0L;
        }
        if (texPage.isLoaded()) {
            return estimateWorkingSetBytes(texPage.width(), texPage.height());
        }
        return DEFAULT_UNLOADED_PAGE_BYTES;
    }

    private static long estimateWorkingSetBytes(final int srcW, final int srcH) {
        final long srcPixels = (long) srcW * srcH;
        if (srcPixels <= 0L) {
            return 0L;
        }
        // packIslands may upscale dstW x dstH to the next power-of-two square up to MAX_ATLAS_DIMENSION.
        final int basePow2 = Math.max(nextPowerOfTwo(Math.max(srcW, srcH)), 256);
        final int upscaledDim = Math.min(MAX_ATLAS_DIMENSION, basePow2 * 2);
        final long maxDstPixels = Math.max(srcPixels, (long) upscaledDim * upscaledDim);
        final long dstBytes = maxDstPixels * BYTES_PER_ARGB_PIXEL;
        // Include per-worker MaskWorkspace (2 boolean[]) and GutterBuffers (2 int[]) plus fixed scratch overhead.
        final long workspaceBytes = srcPixels * WORKSPACE_BYTES_PER_SOURCE_PIXEL + WORKSPACE_FIXED_OVERHEAD_BYTES;
        return dstBytes + workspaceBytes;
    }

    private static PageScrambleResult scrambleSinglePage(
            final int page,
            final List<Integer> pageMeshes,
            final ProtectedExportTexturePage texPage,
            final int[] vertexCounts,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] vertexIndices,
            final long baseSeed,
            final ScrambleWorkspace workspace)
            throws IOException {
        if (pageMeshes == null || pageMeshes.size() < 2) {
            return null;
        }
        if (texPage == null || !texPage.ensureLoaded()) {
            return null;
        }
        final int srcW = texPage.width();
        final int srcH = texPage.height();
        final int[] srcPixels = texPage.argb();

        final List<Island> islands = extractIslands(pageMeshes, vertexCounts, uvBegins, uvs, srcW, srcH);
        if (islands == null || islands.size() < 2) {
            return null;
        }

        // Deterministically shuffle order and assign lossless 90-degree rotations.
        final Random rng = new Random(baseSeed ^ ((long) page * 0x9E3779B97F4A7C15L));
        Collections.shuffle(islands, rng);
        for (Island island : islands) {
            island.rotation = rng.nextInt(ROTATION_COUNT);
        }

        // Pack into original dimensions first, then try larger powers of two up to MAX_ATLAS_DIMENSION.
        final PackingPlan plan = packIslands(islands, srcW, srcH);
        if (plan == null) {
            return null;
        }

        final int dstW = plan.width;
        final int dstH = plan.height;
        final int[] dstPixels = new int[dstW * dstH];
        final List<UvRemap> uvRemaps = new ArrayList<>(plan.placements.size());
        for (Placement placement : plan.placements) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Atlas scrambling cancelled on page " + page);
            }
            blitIslandWithGutter(
                    srcPixels,
                    srcW,
                    srcH,
                    dstPixels,
                    dstW,
                    dstH,
                    placement,
                    uvBegins,
                    idxBegins,
                    idxCounts,
                    uvs,
                    vertexIndices,
                    workspace);
            final Island island = placement.island;
            uvRemaps.add(new UvRemap(
                    island.meshIndex,
                    island.sx0,
                    island.sy0,
                    island.sw,
                    island.sh,
                    placement.innerX,
                    placement.innerY,
                    placement.rotation));
        }

        texPage.replacePixels(dstW, dstH, dstPixels);
        return new PageScrambleResult(srcW, srcH, dstW, dstH, uvRemaps);
    }

    private static List<Island> extractIslands(
            final List<Integer> pageMeshes,
            final int[] vertexCounts,
            final int[] uvBegins,
            final float[] uvs,
            final int srcW,
            final int srcH) {
        final List<Island> islands = new ArrayList<>(pageMeshes.size());
        for (int m : pageMeshes) {
            final int vc = vertexCounts[m];
            final int ub = uvBegins[m];
            if (vc <= 0 || ub < 0 || ub + vc * FLOATS_PER_UV > uvs.length) {
                return null;
            }
            float minU = Float.POSITIVE_INFINITY;
            float maxU = Float.NEGATIVE_INFINITY;
            float minV = Float.POSITIVE_INFINITY;
            float maxV = Float.NEGATIVE_INFINITY;
            for (int v = 0; v < vc; v++) {
                final float u = uvs[ub + v * FLOATS_PER_UV];
                final float vv = uvs[ub + v * FLOATS_PER_UV + 1];
                if (!Float.isFinite(u)
                        || !Float.isFinite(vv)
                        || u < UV_MIN_ALLOWED
                        || u > UV_MAX_ALLOWED
                        || vv < UV_MIN_ALLOWED
                        || vv > UV_MAX_ALLOWED) {
                    return null;
                }
                if (u < minU) {
                    minU = u;
                }
                if (u > maxU) {
                    maxU = u;
                }
                if (vv < minV) {
                    minV = vv;
                }
                if (vv > maxV) {
                    maxV = vv;
                }
            }
            final int sx0 = Math.max(0, (int) Math.floor(minU * srcW) - SOURCE_MARGIN_PX);
            final int sy0 = Math.max(0, (int) Math.floor(minV * srcH) - SOURCE_MARGIN_PX);
            final int sx1 = Math.min(srcW, (int) Math.ceil(maxU * srcW) + SOURCE_MARGIN_PX);
            final int sy1 = Math.min(srcH, (int) Math.ceil(maxV * srcH) + SOURCE_MARGIN_PX);
            final int sw = sx1 - sx0;
            final int sh = sy1 - sy0;
            if (sw <= 0 || sh <= 0) {
                return null;
            }
            islands.add(new Island(m, sx0, sy0, sw, sh));
        }
        return islands;
    }

    /** Rasterizes all ArtMesh triangles into a dilated pixel mask reusing ping-pong buffers in {@code workspace}. */
    private static boolean[] rasterizeTriangleMask(
            final int uvBegin,
            final int idxBegin,
            final int idxCount,
            final float[] uvs,
            final int[] indices,
            final int srcW,
            final int srcH,
            final int sx0,
            final int sy0,
            final int sw,
            final int sh,
            final Moc3UvMaskUtils.MaskWorkspace workspace) {
        final boolean[] raw = workspace.clearPrimary(sw * sh);
        Moc3UvMaskUtils.rasterizeMeshTriangles(
                raw, sw, sh, sx0, sy0, uvBegin, idxBegin, idxCount, uvs, indices, srcW, srcH);
        // Dilate mask by SOURCE_MARGIN_PX so 1-pixel antialiased fringes and bilinear filter taps are kept verbatim.
        return Moc3UvMaskUtils.dilateWorkspaceMask(workspace, sw, sh, SOURCE_MARGIN_PX);
    }

    private static PackingPlan packIslands(final List<Island> islands, final int srcW, final int srcH) {
        final List<int[]> candidateDims = new ArrayList<>();
        candidateDims.add(new int[] {srcW, srcH});
        int dim = Math.max(nextPowerOfTwo(Math.max(srcW, srcH)), 256);
        while (dim <= MAX_ATLAS_DIMENSION) {
            if (dim != srcW || dim != srcH) {
                candidateDims.add(new int[] {dim, dim});
            }
            dim *= 2;
        }

        // Pack larger islands first for high packing efficiency while preserving shuffled rotation diversity.
        final List<Island> sorted = new ArrayList<>(islands);
        sorted.sort(Comparator.comparingInt((Island is) -> Math.max(is.packedWidth(), is.packedHeight()))
                .thenComparingInt(is -> is.packedWidth() * is.packedHeight())
                .reversed());

        long totalPackedArea = 0L;
        int maxIslandShortSide = 0;
        int maxIslandLongSide = 0;
        for (Island island : sorted) {
            final int pw = island.packedWidth();
            final int ph = island.packedHeight();
            totalPackedArea += (long) pw * ph;
            final int shortSide = Math.min(pw, ph);
            final int longSide = Math.max(pw, ph);
            if (shortSide > maxIslandShortSide) {
                maxIslandShortSide = shortSide;
            }
            if (longSide > maxIslandLongSide) {
                maxIslandLongSide = longSide;
            }
        }

        for (int[] dims : candidateDims) {
            final int binW = dims[0];
            final int binH = dims[1];
            if ((long) binW * binH < totalPackedArea
                    || Math.min(binW, binH) < maxIslandShortSide
                    || Math.max(binW, binH) < maxIslandLongSide) {
                continue;
            }
            final List<Placement> placements = tryMaxRectsBssf(sorted, binW, binH);
            if (placements != null) {
                return new PackingPlan(binW, binH, placements);
            }
        }
        return null;
    }

    private static List<Placement> tryMaxRectsBssf(final List<Island> islands, final int binW, final int binH) {
        final List<Rect> freeRects = new ArrayList<>();
        freeRects.add(new Rect(0, 0, binW, binH));
        final List<Placement> placements = new ArrayList<>(islands.size());

        for (Island island : islands) {
            final int pw = island.packedWidth();
            final int ph = island.packedHeight();
            int bestShort = Integer.MAX_VALUE;
            int bestLong = Integer.MAX_VALUE;
            Rect chosen = null;
            int chosenRotation = island.rotation;

            for (Rect free : freeRects) {
                if (pw <= free.w && ph <= free.h) {
                    final int leftW = free.w - pw;
                    final int leftH = free.h - ph;
                    final int shortSide = Math.min(leftW, leftH);
                    final int longSide = Math.max(leftW, leftH);
                    if (shortSide < bestShort || (shortSide == bestShort && longSide < bestLong)) {
                        bestShort = shortSide;
                        bestLong = longSide;
                        chosen = new Rect(free.x, free.y, pw, ph);
                        chosenRotation = island.rotation;
                    }
                }
                if (ph <= free.w && pw <= free.h) {
                    final int leftW = free.w - ph;
                    final int leftH = free.h - pw;
                    final int shortSide = Math.min(leftW, leftH);
                    final int longSide = Math.max(leftW, leftH);
                    if (shortSide < bestShort || (shortSide == bestShort && longSide < bestLong)) {
                        bestShort = shortSide;
                        bestLong = longSide;
                        chosen = new Rect(free.x, free.y, ph, pw);
                        chosenRotation = (island.rotation + 1) % ROTATION_COUNT;
                    }
                }
            }
            if (chosen == null) {
                return null;
            }
            placements.add(new Placement(island, chosen.x + GUTTER_PX, chosen.y + GUTTER_PX, chosenRotation));
            splitFreeRects(freeRects, chosen);
        }
        return placements;
    }

    static void splitFreeRects(final List<Rect> freeRects, final Rect used) {
        final int initialSize = freeRects.size();
        if (initialSize == 0) {
            return;
        }
        final int[] unchangedOrder = new int[initialSize];
        final List<Rect> newSplits = new ArrayList<>();
        int[] splitOrder = new int[16];
        int unchangedCount = 0;

        for (int index = 0; index < initialSize; index++) {
            final Rect free = freeRects.get(index);
            if (!free.intersects(used)) {
                freeRects.set(unchangedCount, free);
                unchangedOrder[unchangedCount] = index;
                unchangedCount++;
                continue;
            }
            if (used.x > free.x && used.x < free.x + free.w) {
                splitOrder =
                        recordSplit(newSplits, splitOrder, new Rect(free.x, free.y, used.x - free.x, free.h), index);
            }
            if (used.x + used.w < free.x + free.w) {
                splitOrder = recordSplit(
                        newSplits,
                        splitOrder,
                        new Rect(used.x + used.w, free.y, (free.x + free.w) - (used.x + used.w), free.h),
                        index);
            }
            if (used.y > free.y && used.y < free.y + free.h) {
                splitOrder =
                        recordSplit(newSplits, splitOrder, new Rect(free.x, free.y, free.w, used.y - free.y), index);
            }
            if (used.y + used.h < free.y + free.h) {
                splitOrder = recordSplit(
                        newSplits,
                        splitOrder,
                        new Rect(free.x, used.y + used.h, free.w, (free.y + free.h) - (used.y + used.h)),
                        index);
            }
        }

        // The unchanged prefix is already containment-free, and no newly split sub-rectangle
        // can contain an unchanged rectangle (otherwise its parent intersecting rectangle would
        // have contained it already). Filter new splits against the unchanged prefix first,
        // then prune containment among surviving new splits and merge back in O(F + S) order.
        int survivingCount = 0;
        for (int index = 0; index < newSplits.size(); index++) {
            final Rect candidate = newSplits.get(index);
            if (!isContainedByAny(freeRects, unchangedCount, candidate)) {
                newSplits.set(survivingCount, candidate);
                splitOrder[survivingCount] = splitOrder[index];
                survivingCount++;
            }
        }

        if (survivingCount > 1) {
            final boolean[] discarded = new boolean[survivingCount];
            int keptCount = 0;
            for (int left = 0; left < survivingCount; left++) {
                if (discarded[left]) {
                    continue;
                }
                final Rect first = newSplits.get(left);
                for (int right = left + 1; right < survivingCount; right++) {
                    if (discarded[right]) {
                        continue;
                    }
                    final Rect second = newSplits.get(right);
                    if (first.contains(second)) {
                        discarded[right] = true;
                    } else if (second.contains(first)) {
                        discarded[left] = true;
                        break;
                    }
                }
                if (!discarded[left]) {
                    newSplits.set(keptCount, first);
                    splitOrder[keptCount] = splitOrder[left];
                    keptCount++;
                }
            }
            survivingCount = keptCount;
        }

        if (survivingCount == 0) {
            freeRects.subList(unchangedCount, freeRects.size()).clear();
            return;
        }

        final int total = unchangedCount + survivingCount;
        if (freeRects.size() > total) {
            freeRects.subList(total, freeRects.size()).clear();
        } else {
            while (freeRects.size() < total) {
                freeRects.add(null);
            }
        }
        int unchangedIdx = unchangedCount - 1;
        int splitIdx = survivingCount - 1;
        int outIdx = total - 1;
        while (splitIdx >= 0) {
            if (unchangedIdx >= 0 && unchangedOrder[unchangedIdx] > splitOrder[splitIdx]) {
                freeRects.set(outIdx--, freeRects.get(unchangedIdx--));
            } else {
                freeRects.set(outIdx--, newSplits.get(splitIdx--));
            }
        }
    }

    private static int[] recordSplit(
            final List<Rect> newSplits, final int[] splitOrder, final Rect split, final int originIndex) {
        final int pos = newSplits.size();
        final int[] orders = pos == splitOrder.length ? Arrays.copyOf(splitOrder, splitOrder.length * 2) : splitOrder;
        newSplits.add(split);
        orders[pos] = originIndex;
        return orders;
    }

    private static boolean isContainedByAny(final List<Rect> rects, final int count, final Rect candidate) {
        for (int index = 0; index < count; index++) {
            if (rects.get(index).contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static void blitIslandWithGutter(
            final int[] srcPixels,
            final int srcW,
            final int srcH,
            final int[] dstPixels,
            final int dstW,
            final int dstH,
            final Placement placement,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] vertexIndices,
            final ScrambleWorkspace workspace) {
        final Island is = placement.island;
        final int rw = placement.rotatedWidth();
        final int rh = placement.rotatedHeight();
        final int ox = placement.innerX;
        final int oy = placement.innerY;
        final boolean[] mask = rasterizeTriangleMask(
                uvBegins[is.meshIndex],
                idxBegins[is.meshIndex],
                idxCounts[is.meshIndex],
                uvs,
                vertexIndices,
                srcW,
                srcH,
                is.sx0,
                is.sy0,
                is.sw,
                is.sh,
                workspace.maskWorkspace);

        // Copy rotated island pixels masked to the ArtMesh's dilated triangle footprint.
        for (int j = 0; j < is.sh; j++) {
            final int sy = is.sy0 + j;
            for (int i = 0; i < is.sw; i++) {
                if (!mask[j * is.sw + i]) {
                    continue;
                }
                final int sx = is.sx0 + i;
                final int argb = srcPixels[sy * srcW + sx];
                final int dx;
                final int dy;
                switch (placement.rotation) {
                    case ROT_0 -> {
                        dx = ox + i;
                        dy = oy + j;
                    }
                    case ROT_90 -> {
                        dx = ox + (is.sh - 1 - j);
                        dy = oy + i;
                    }
                    case ROT_180 -> {
                        dx = ox + (is.sw - 1 - i);
                        dy = oy + (is.sh - 1 - j);
                    }
                    case ROT_270 -> {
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

        // Extend transparent border pixels with zero-alpha nearest-opaque RGB bleed inside the gutter.
        final int gx0 = Math.max(0, ox - GUTTER_PX);
        final int gy0 = Math.max(0, oy - GUTTER_PX);
        final int gx1 = Math.min(dstW, ox + rw + GUTTER_PX);
        final int gy1 = Math.min(dstH, oy + rh + GUTTER_PX);
        final int gw = gx1 - gx0;
        final int gh = gy1 - gy0;
        if (gw <= 0 || gh <= 0) {
            return;
        }
        final GutterBuffers gutterBuffers = workspace.gutterBuffers;
        gutterBuffers.ensureCapacity(gw * gh);
        int[] curr = gutterBuffers.bufA;
        int[] next = gutterBuffers.bufB;
        for (int y = 0; y < gh; y++) {
            System.arraycopy(dstPixels, (gy0 + y) * dstW + gx0, curr, y * gw, gw);
        }
        for (int step = 0; step < GUTTER_PX; step++) {
            for (int y = 0; y < gh; y++) {
                final int row = y * gw;
                for (int x = 0; x < gw; x++) {
                    final int idx = row + x;
                    final int px = curr[idx];
                    if (px != 0) {
                        next[idx] = px;
                    } else {
                        // Preserve zero alpha outside triangles while setting RGB to prevent black bilinear fringes.
                        next[idx] = nearestColoredNeighbor(curr, gw, gh, x, y) & RGB_MASK;
                    }
                }
            }
            final int[] tmp = curr;
            curr = next;
            next = tmp;
        }
        for (int y = 0; y < gh; y++) {
            System.arraycopy(curr, y * gw, dstPixels, (gy0 + y) * dstW + gx0, gw);
        }
    }

    private static int nearestColoredNeighbor(final int[] patch, final int w, final int h, final int x, final int y) {
        final int row = y * w;
        if (x > 0) {
            final int px = patch[row + x - 1];
            if (px != 0) {
                return px;
            }
        }
        if (x + 1 < w) {
            final int px = patch[row + x + 1];
            if (px != 0) {
                return px;
            }
        }
        if (y > 0) {
            final int px = patch[row - w + x];
            if (px != 0) {
                return px;
            }
        }
        if (y + 1 < h) {
            final int px = patch[row + w + x];
            if (px != 0) {
                return px;
            }
        }
        return 0;
    }

    private static void remapMeshUvs(
            final float[] uvs,
            final int uvBegin,
            final int vertexCount,
            final int srcW,
            final int srcH,
            final int dstW,
            final int dstH,
            final UvRemap remap) {
        final float ox = remap.innerX;
        final float oy = remap.innerY;
        for (int v = 0; v < vertexCount; v++) {
            final int idx = uvBegin + v * FLOATS_PER_UV;
            final float lx = uvs[idx] * srcW - remap.sx0;
            final float ly = uvs[idx + 1] * srcH - remap.sy0;
            final float newPx;
            final float newPy;
            switch (remap.rotation) {
                case ROT_0 -> {
                    newPx = ox + lx;
                    newPy = oy + ly;
                }
                case ROT_90 -> {
                    newPx = ox + remap.sh - ly;
                    newPy = oy + lx;
                }
                case ROT_180 -> {
                    newPx = ox + remap.sw - lx;
                    newPy = oy + remap.sh - ly;
                }
                case ROT_270 -> {
                    newPx = ox + ly;
                    newPy = oy + remap.sw - lx;
                }
                default -> throw new IllegalStateException("unexpected rotation: " + remap.rotation);
            }
            uvs[idx] = newPx / dstW;
            uvs[idx + 1] = newPy / dstH;
        }
    }

    private static long deriveSeed(final String seedKey) {
        final byte[] digest = Sha256.bytes((SEED_DOMAIN + seedKey).getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.wrap(digest).getLong(0);
    }

    private static int nextPowerOfTwo(final int value) {
        int result = 1;
        while (result < value && result < MAX_ATLAS_DIMENSION) {
            result <<= 1;
        }
        return result;
    }

    private static final class Island {
        final int meshIndex;
        final int sx0;
        final int sy0;
        final int sw;
        final int sh;
        int rotation;

        Island(final int meshIndex, final int sx0, final int sy0, final int sw, final int sh) {
            this.meshIndex = meshIndex;
            this.sx0 = sx0;
            this.sy0 = sy0;
            this.sw = sw;
            this.sh = sh;
        }

        int packedWidth() {
            final int rw = (rotation == ROT_90 || rotation == ROT_270) ? sh : sw;
            return rw + 2 * GUTTER_PX;
        }

        int packedHeight() {
            final int rh = (rotation == ROT_90 || rotation == ROT_270) ? sw : sh;
            return rh + 2 * GUTTER_PX;
        }
    }

    private record UvRemap(int meshIndex, int sx0, int sy0, int sw, int sh, int innerX, int innerY, int rotation) {}

    private record PageScrambleResult(int srcW, int srcH, int dstW, int dstH, List<UvRemap> uvRemaps) {}

    private static final class ScrambleWorkspace {
        final Moc3UvMaskUtils.MaskWorkspace maskWorkspace = new Moc3UvMaskUtils.MaskWorkspace();
        final GutterBuffers gutterBuffers = new GutterBuffers();
    }

    private record Placement(Island island, int innerX, int innerY, int rotation) {
        int rotatedWidth() {
            return (rotation == ROT_90 || rotation == ROT_270) ? island.sh : island.sw;
        }

        int rotatedHeight() {
            return (rotation == ROT_90 || rotation == ROT_270) ? island.sw : island.sh;
        }
    }

    private record PackingPlan(int width, int height, List<Placement> placements) {}

    private static final class GutterBuffers {
        private static final int[] EMPTY = new int[0];

        int[] bufA = EMPTY;
        int[] bufB = EMPTY;

        void ensureCapacity(final int requiredSize) {
            if (bufA.length < requiredSize) {
                bufA = new int[requiredSize];
                bufB = new int[requiredSize];
            }
        }
    }

    record Rect(int x, int y, int w, int h) {
        boolean intersects(final Rect other) {
            return !(other.x >= x + w || other.x + other.w <= x || other.y >= y + h || other.y + other.h <= y);
        }

        boolean contains(final Rect other) {
            return other.x >= x && other.y >= y && other.x + other.w <= x + w && other.y + other.h <= y + h;
        }
    }
}
