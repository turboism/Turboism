package dev.turboism.exportsettings;

import dev.turboism.core.io.Sha256;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import javax.imageio.ImageIO;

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
    private static final int FLOATS_PER_UV = 2;
    private static final int INDICES_PER_TRIANGLE = 3;
    private static final int ALPHA_SHIFT = 24;
    private static final int BYTE_MASK = 0xFF;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final float UV_MIN_ALLOWED = -0.001f;
    private static final float UV_MAX_ALLOWED = 1.001f;
    private static final String PNG_FORMAT = "png";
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
        final int meshCount = moc.artMeshCount();
        if (meshCount == 0 || texturePaths.isEmpty()) {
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
            if (page >= 0 && page < texturePaths.size()) {
                meshesByPage.computeIfAbsent(page, k -> new ArrayList<>()).add(m);
            }
        }

        final long baseSeed = deriveSeed(seedKey == null ? "" : seedKey);
        int pagesScrambled = 0;
        int islandsRepacked = 0;
        int pagesSkipped = 0;
        boolean uvsModified = false;

        for (int page = 0; page < texturePaths.size(); page++) {
            final List<Integer> pageMeshes = meshesByPage.get(page);
            if (pageMeshes == null || pageMeshes.size() < 2) {
                pagesSkipped++;
                continue;
            }
            final Path pngPath = texturePaths.get(page);
            if (!Files.isRegularFile(pngPath)) {
                pagesSkipped++;
                continue;
            }
            final BufferedImage source = ImageIO.read(pngPath.toFile());
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                pagesSkipped++;
                continue;
            }
            final int srcW = source.getWidth();
            final int srcH = source.getHeight();
            final int[] srcPixels = source.getRGB(0, 0, srcW, srcH, null, 0, srcW);

            final List<Island> islands = extractIslands(
                    pageMeshes, vertexCounts, uvBegins, idxBegins, idxCounts, uvs, vertexIndices, srcW, srcH);
            if (islands == null || islands.size() < 2) {
                pagesSkipped++;
                continue;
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
                pagesSkipped++;
                continue;
            }

            final int dstW = plan.width;
            final int dstH = plan.height;
            final int[] dstPixels = new int[dstW * dstH];
            for (Placement placement : plan.placements) {
                blitIslandWithGutter(srcPixels, srcW, srcH, dstPixels, dstW, dstH, placement);
                remapMeshUvs(
                        uvs,
                        uvBegins[placement.island.meshIndex],
                        vertexCounts[placement.island.meshIndex],
                        srcW,
                        srcH,
                        dstW,
                        dstH,
                        placement);
            }

            final BufferedImage outImage = new BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_ARGB);
            outImage.setRGB(0, 0, dstW, dstH, dstPixels, 0, dstW);
            if (!ImageIO.write(outImage, PNG_FORMAT, pngPath.toFile())) {
                throw new IOException("failed to write scrambled atlas png: " + pngPath);
            }
            pagesScrambled++;
            islandsRepacked += plan.placements.size();
            uvsModified = true;
        }

        if (uvsModified) {
            moc.writeFloatSection(Moc3Binary.SEC_UVS, uvs);
        }
        return new ScrambleResult(pagesScrambled, islandsRepacked, pagesSkipped);
    }

    private static List<Island> extractIslands(
            final List<Integer> pageMeshes,
            final int[] vertexCounts,
            final int[] uvBegins,
            final int[] idxBegins,
            final int[] idxCounts,
            final float[] uvs,
            final int[] vertexIndices,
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
            final boolean[] mask = rasterizeTriangleMask(
                    ub, idxBegins[m], idxCounts[m], uvs, vertexIndices, srcW, srcH, sx0, sy0, sw, sh);
            islands.add(new Island(m, sx0, sy0, sw, sh, mask));
        }
        return islands;
    }

    /** Rasterizes all ArtMesh triangles into a dilated pixel mask so neighboring islands are excluded. */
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
            final int sh) {
        final boolean[] raw = new boolean[sw * sh];
        for (int t = 0; t + INDICES_PER_TRIANGLE - 1 < idxCount; t += INDICES_PER_TRIANGLE) {
            final int i0 = indices[idxBegin + t];
            final int i1 = indices[idxBegin + t + 1];
            final int i2 = indices[idxBegin + t + 2];
            final float x0 = uvs[uvBegin + i0 * FLOATS_PER_UV] * srcW - sx0;
            final float y0 = uvs[uvBegin + i0 * FLOATS_PER_UV + 1] * srcH - sy0;
            final float x1 = uvs[uvBegin + i1 * FLOATS_PER_UV] * srcW - sx0;
            final float y1 = uvs[uvBegin + i1 * FLOATS_PER_UV + 1] * srcH - sy0;
            final float x2 = uvs[uvBegin + i2 * FLOATS_PER_UV] * srcW - sx0;
            final float y2 = uvs[uvBegin + i2 * FLOATS_PER_UV + 1] * srcH - sy0;

            final int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            final int maxX = Math.min(sw - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
            final int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            final int maxY = Math.min(sh - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));

            for (int y = minY; y <= maxY; y++) {
                final float py = y + 0.5f;
                for (int x = minX; x <= maxX; x++) {
                    final float px = x + 0.5f;
                    if (pointInTriangleOrEdge(px, py, x0, y0, x1, y1, x2, y2)) {
                        raw[y * sw + x] = true;
                    }
                }
            }
        }
        // Dilate mask by SOURCE_MARGIN_PX so 1-pixel antialiased fringes and bilinear filter taps are kept verbatim.
        return dilateMask(raw, sw, sh, SOURCE_MARGIN_PX);
    }

    private static boolean pointInTriangleOrEdge(
            final float px,
            final float py,
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final float x2,
            final float y2) {
        final float d1 = edgeCross(px, py, x0, y0, x1, y1);
        final float d2 = edgeCross(px, py, x1, y1, x2, y2);
        final float d3 = edgeCross(px, py, x2, y2, x0, y0);
        final boolean hasNeg = (d1 < -1e-4f) || (d2 < -1e-4f) || (d3 < -1e-4f);
        final boolean hasPos = (d1 > 1e-4f) || (d2 > 1e-4f) || (d3 > 1e-4f);
        return !(hasNeg && hasPos);
    }

    private static float edgeCross(
            final float px, final float py, final float ax, final float ay, final float bx, final float by) {
        return (px - bx) * (ay - by) - (ax - bx) * (py - by);
    }

    private static boolean[] dilateMask(final boolean[] mask, final int w, final int h, final int radius) {
        boolean[] current = mask;
        for (int step = 0; step < radius; step++) {
            final boolean[] next = Arrays.copyOf(current, current.length);
            for (int y = 0; y < h; y++) {
                final int row = y * w;
                for (int x = 0; x < w; x++) {
                    if (current[row + x]) {
                        continue;
                    }
                    if ((x > 0 && current[row + x - 1])
                            || (x + 1 < w && current[row + x + 1])
                            || (y > 0 && current[row - w + x])
                            || (y + 1 < h && current[row + w + x])) {
                        next[row + x] = true;
                    }
                }
            }
            current = next;
        }
        return current;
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

        for (int[] dims : candidateDims) {
            final List<Placement> placements = tryMaxRectsBssf(sorted, dims[0], dims[1]);
            if (placements != null) {
                return new PackingPlan(dims[0], dims[1], placements);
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

    private static void splitFreeRects(final List<Rect> freeRects, final Rect used) {
        final List<Rect> next = new ArrayList<>(freeRects.size() + 4);
        for (Rect free : freeRects) {
            if (!free.intersects(used)) {
                next.add(free);
                continue;
            }
            if (used.x > free.x && used.x < free.x + free.w) {
                next.add(new Rect(free.x, free.y, used.x - free.x, free.h));
            }
            if (used.x + used.w < free.x + free.w) {
                next.add(new Rect(used.x + used.w, free.y, (free.x + free.w) - (used.x + used.w), free.h));
            }
            if (used.y > free.y && used.y < free.y + free.h) {
                next.add(new Rect(free.x, free.y, free.w, used.y - free.y));
            }
            if (used.y + used.h < free.y + free.h) {
                next.add(new Rect(free.x, used.y + used.h, free.w, (free.y + free.h) - (used.y + used.h)));
            }
        }
        freeRects.clear();
        for (int i = 0; i < next.size(); i++) {
            final Rect candidate = next.get(i);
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

    private static void blitIslandWithGutter(
            final int[] srcPixels,
            final int srcW,
            final int srcH,
            final int[] dstPixels,
            final int dstW,
            final int dstH,
            final Placement placement) {
        final Island is = placement.island;
        final int rw = placement.rotatedWidth();
        final int rh = placement.rotatedHeight();
        final int ox = placement.innerX;
        final int oy = placement.innerY;

        // Copy rotated island pixels masked to the ArtMesh's dilated triangle footprint.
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
                    final int donor = nearestColoredNeighbor(patch, gw, gh, x, y);
                    if (donor != 0) {
                        // Preserve zero alpha outside triangles while setting RGB to prevent black bilinear fringes.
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

    private static int nearestColoredNeighbor(final int[] patch, final int w, final int h, final int x, final int y) {
        final int[] offsets = {-1, 0, 1, 0, 0, -1, 0, 1};
        for (int i = 0; i < offsets.length; i += 2) {
            final int nx = x + offsets[i];
            final int ny = y + offsets[i + 1];
            if (nx >= 0 && nx < w && ny >= 0 && ny < h) {
                final int px = patch[ny * w + nx];
                if (((px >>> ALPHA_SHIFT) & BYTE_MASK) > 0 || (px & RGB_MASK) != 0) {
                    return px;
                }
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
            final Placement placement) {
        final Island is = placement.island;
        final float ox = placement.innerX;
        final float oy = placement.innerY;
        for (int v = 0; v < vertexCount; v++) {
            final int idx = uvBegin + v * FLOATS_PER_UV;
            final float lx = uvs[idx] * srcW - is.sx0;
            final float ly = uvs[idx + 1] * srcH - is.sy0;
            final float newPx;
            final float newPy;
            switch (placement.rotation) {
                case ROT_0 -> {
                    newPx = ox + lx;
                    newPy = oy + ly;
                }
                case ROT_90 -> {
                    newPx = ox + is.sh - ly;
                    newPy = oy + lx;
                }
                case ROT_180 -> {
                    newPx = ox + is.sw - lx;
                    newPy = oy + is.sh - ly;
                }
                case ROT_270 -> {
                    newPx = ox + ly;
                    newPy = oy + is.sw - lx;
                }
                default -> throw new IllegalStateException("unexpected rotation: " + placement.rotation);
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
        final boolean[] mask;
        int rotation;

        Island(final int meshIndex, final int sx0, final int sy0, final int sw, final int sh, final boolean[] mask) {
            this.meshIndex = meshIndex;
            this.sx0 = sx0;
            this.sy0 = sy0;
            this.sw = sw;
            this.sh = sh;
            this.mask = mask;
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

    private record Placement(Island island, int innerX, int innerY, int rotation) {
        int rotatedWidth() {
            return (rotation == ROT_90 || rotation == ROT_270) ? island.sh : island.sw;
        }

        int rotatedHeight() {
            return (rotation == ROT_90 || rotation == ROT_270) ? island.sw : island.sh;
        }
    }

    private record PackingPlan(int width, int height, List<Placement> placements) {}

    private record Rect(int x, int y, int w, int h) {
        boolean intersects(final Rect other) {
            return !(other.x >= x + w || other.x + other.w <= x || other.y >= y + h || other.y + other.h <= y);
        }

        boolean contains(final Rect other) {
            return other.x >= x && other.y >= y && other.x + other.w <= x + w && other.y + other.h <= y + h;
        }
    }
}
