package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded offscreen clipping-mask alpha buffer and model-space mask coverage evaluator
 * for {@link McpMeshRasterizer}.
 *
 * <p>Each cached mask group stores only the cropped pixel bounding box intersecting the canvas
 * (or the zero-byte {@link MaskLayer#EMPTY} singleton when offscreen/empty), bounded by a total
 * byte budget and a safety entry cap so complex models with many interleaved clipping masks avoid
 * cache thrashing without unbounded memory allocation.</p>
 */
final class McpClippingMaskBuffer {

    static final long MAX_CACHE_BYTES = 8L * 1024L * 1024L;
    static final int MAX_CACHED_MASKS = 128;
    private static final double MIN_AREA_EPSILON = 1.0e-7;
    private static final double CHANNEL_SCALE = 255.0;
    private static final int ALPHA_SHIFT = 24;
    private static final int CHANNEL_MASK = 0xFF;

    /**
     * Cropped offscreen alpha layer covering only the union screen-space bounding box of a mask
     * group intersected with the target canvas.
     */
    record MaskLayer(int minX, int minY, int width, int height, byte[] alpha) {

        static final MaskLayer EMPTY = new MaskLayer(0, 0, 0, 0, new byte[0]);

        int sampleAlpha(final int px, final int py) {
            final int lx = px - minX;
            final int ly = py - minY;
            if (lx < 0 || ly < 0 || lx >= width || ly >= height) {
                return 0;
            }
            return alpha[ly * width + lx] & CHANNEL_MASK;
        }

        int byteSize() {
            return alpha.length;
        }
    }

    private record ProjectedMaskMesh(McpMeshRasterizer.RenderMesh mesh, double[] sx, double[] sy) {}

    /**
     * Absolute rejection tolerance in model units, mirroring
     * {@code McpMeshRasterizer.MIN_EXTENT_EPSILON}: a point on a shared triangle edge must be
     * accepted by the pick search and by this sampler alike, so both reject with the same slack.
     */
    private static final double POINT_TOLERANCE = 1.0e-5;

    /**
     * Count of mask-mesh geometry walks performed by point coverage sampling. One plain field write
     * per mask (never per triangle) keeps the hot loop untouched; only tests read it, so a
     * concurrent pick losing an increment is acceptable.
     */
    private static long maskGeometryWalkCount;

    /**
     * Count of triangle area tests that survived both bounding-box rejections. Written only for
     * triangles that reach the barycentric math, so a rejected mask still costs nothing extra; only
     * tests read it.
     */
    private static long triangleAreaTestCount;

    private final int width;
    private final int height;
    private final double scale;
    private final double offsetX;
    private final double offsetY;
    private final double minModelX;
    private final double minModelY;
    private final Map<String, McpMeshRasterizer.RenderMesh> meshesById;
    private final long maxCacheBytes;
    private final int maxCachedMasks;
    private final LinkedHashMap<List<String>, MaskLayer> cache;
    private long cachedBytes;
    private long cacheHitCount;
    private long cacheMissCount;

    McpClippingMaskBuffer(
            final int width,
            final int height,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final Map<String, McpMeshRasterizer.RenderMesh> meshesById) {
        this(
                width,
                height,
                scale,
                offsetX,
                offsetY,
                minModelX,
                minModelY,
                meshesById,
                MAX_CACHE_BYTES,
                MAX_CACHED_MASKS);
    }

    McpClippingMaskBuffer(
            final int width,
            final int height,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final Map<String, McpMeshRasterizer.RenderMesh> meshesById,
            final long maxCacheBytes,
            final int maxCachedMasks) {
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.minModelX = minModelX;
        this.minModelY = minModelY;
        this.meshesById = meshesById;
        this.maxCacheBytes = Math.max(0L, maxCacheBytes);
        this.maxCachedMasks = Math.max(1, maxCachedMasks);
        this.cache = new LinkedHashMap<>(16, 0.75F, true);
    }

    /**
     * Returns a cropped offscreen alpha layer ({@code 0..255} per pixel) representing the
     * Porter-Duff union of all referenced mask ArtMeshes, or {@code null} when {@code maskIds} is
     * empty.
     */
    MaskLayer resolveMaskAlpha(final List<String> maskIds) {
        if (maskIds == null || maskIds.isEmpty()) {
            return null;
        }
        final MaskLayer cached = cache.get(maskIds);
        if (cached != null) {
            cacheHitCount++;
            return cached;
        }
        cacheMissCount++;
        final List<String> key = List.copyOf(maskIds);
        if (width <= 0 || height <= 0) {
            putInCache(key, MaskLayer.EMPTY);
            return MaskLayer.EMPTY;
        }

        int unionMinX = width;
        int unionMinY = height;
        int unionMaxX = -1;
        int unionMaxY = -1;
        final List<ProjectedMaskMesh> projected = new ArrayList<>(maskIds.size());

        for (String maskId : maskIds) {
            final McpMeshRasterizer.RenderMesh maskMesh = meshesById.get(maskId);
            if (maskMesh == null) {
                continue;
            }
            final float[] pos = maskMesh.positions();
            final int[] indices = maskMesh.indices();
            final int vertexCount = pos.length / 2;
            if (vertexCount < 3 || indices.length < 3) {
                continue;
            }
            final double[] sx = new double[vertexCount];
            final double[] sy = new double[vertexCount];
            for (int v = 0; v < vertexCount; v++) {
                sx[v] = offsetX + (pos[v * 2] - minModelX) * scale;
                sy[v] = offsetY + (pos[v * 2 + 1] - minModelY) * scale;
            }
            boolean meshIntersectsCanvas = false;
            for (int t = 0; t + 2 < indices.length; t += 3) {
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                    continue;
                }
                final double x0 = sx[i0];
                final double y0 = sy[i0];
                final double x1 = sx[i1];
                final double y1 = sy[i1];
                final double x2 = sx[i2];
                final double y2 = sy[i2];
                final double minX = Math.min(x0, Math.min(x1, x2));
                final double maxX = Math.max(x0, Math.max(x1, x2));
                final double minY = Math.min(y0, Math.min(y1, y2));
                final double maxY = Math.max(y0, Math.max(y1, y2));
                if (!Double.isFinite(minX)
                        || !Double.isFinite(maxX)
                        || !Double.isFinite(minY)
                        || !Double.isFinite(maxY)) {
                    continue;
                }
                final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
                if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                    continue;
                }
                final int triMinPx = Math.max(0, (int) Math.floor(minX));
                final int triMaxPx = Math.min(width - 1, (int) Math.ceil(maxX));
                final int triMinPy = Math.max(0, (int) Math.floor(minY));
                final int triMaxPy = Math.min(height - 1, (int) Math.ceil(maxY));
                if (triMinPx > triMaxPx || triMinPy > triMaxPy) {
                    continue;
                }
                unionMinX = Math.min(unionMinX, triMinPx);
                unionMinY = Math.min(unionMinY, triMinPy);
                unionMaxX = Math.max(unionMaxX, triMaxPx);
                unionMaxY = Math.max(unionMaxY, triMaxPy);
                meshIntersectsCanvas = true;
            }
            if (meshIntersectsCanvas) {
                projected.add(new ProjectedMaskMesh(maskMesh, sx, sy));
            }
        }

        if (unionMinX > unionMaxX || unionMinY > unionMaxY) {
            putInCache(key, MaskLayer.EMPTY);
            return MaskLayer.EMPTY;
        }

        final int maskW = unionMaxX - unionMinX + 1;
        final int maskH = unionMaxY - unionMinY + 1;
        final MaskLayer layer = new MaskLayer(unionMinX, unionMinY, maskW, maskH, new byte[maskW * maskH]);
        final double[] texCoord = new double[2];
        for (ProjectedMaskMesh item : projected) {
            rasterizeMaskMesh(layer, item, texCoord);
        }
        putInCache(key, layer);
        return layer;
    }

    private void putInCache(final List<String> key, final MaskLayer layer) {
        final MaskLayer previous = cache.put(key, layer);
        if (previous != null) {
            cachedBytes -= previous.byteSize();
        }
        cachedBytes += layer.byteSize();
        final Iterator<Map.Entry<List<String>, MaskLayer>> it = cache.entrySet().iterator();
        while (cache.size() > 1 && (cachedBytes > maxCacheBytes || cache.size() > maxCachedMasks) && it.hasNext()) {
            final Map.Entry<List<String>, MaskLayer> eldest = it.next();
            cachedBytes -= eldest.getValue().byteSize();
            it.remove();
        }
    }

    int cachedMaskCount() {
        return cache.size();
    }

    long cachedBytes() {
        return cachedBytes;
    }

    long cacheHitCount() {
        return cacheHitCount;
    }

    long cacheMissCount() {
        return cacheMissCount;
    }

    private void rasterizeMaskMesh(final MaskLayer layer, final ProjectedMaskMesh projected, final double[] texCoord) {
        final McpMeshRasterizer.RenderMesh maskMesh = projected.mesh();
        final double[] sx = projected.sx();
        final double[] sy = projected.sy();
        final float[] uvs = maskMesh.uvs();
        final int[] indices = maskMesh.indices();
        final int vertexCount = sx.length;
        final int uvCount = uvs.length / 2;
        final TexturePixels pixels = maskMesh.pixels();
        for (int t = 0; t + 2 < indices.length; t += 3) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final boolean hasUvs = pixels != null && i0 < uvCount && i1 < uvCount && i2 < uvCount;
            rasterizeMaskTriangle(
                    layer,
                    sx[i0],
                    sy[i0],
                    hasUvs ? uvs[i0 * 2] : 0.0,
                    hasUvs ? uvs[i0 * 2 + 1] : 0.0,
                    sx[i1],
                    sy[i1],
                    hasUvs ? uvs[i1 * 2] : 0.0,
                    hasUvs ? uvs[i1 * 2 + 1] : 0.0,
                    sx[i2],
                    sy[i2],
                    hasUvs ? uvs[i2 * 2] : 0.0,
                    hasUvs ? uvs[i2 * 2 + 1] : 0.0,
                    hasUvs ? pixels : null,
                    texCoord);
        }
    }

    private void rasterizeMaskTriangle(
            final MaskLayer layer,
            final double x0,
            final double y0,
            final double u0,
            final double v0,
            final double x1,
            final double y1,
            final double u1,
            final double v1,
            final double x2,
            final double y2,
            final double u2,
            final double v2,
            final TexturePixels pixels,
            final double[] texCoord) {
        final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
            return;
        }
        final int maskMinX = layer.minX();
        final int maskMinY = layer.minY();
        final int maskW = layer.width();
        final int maskMaxX = maskMinX + maskW - 1;
        final int maskMaxY = maskMinY + layer.height() - 1;
        final int minPx = Math.max(maskMinX, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        final int maxPx = Math.min(maskMaxX, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        final int minPy = Math.max(maskMinY, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        final int maxPy = Math.min(maskMaxY, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minPx > maxPx || minPy > maxPy) {
            return;
        }
        final byte[] alphaBuf = layer.alpha();
        final double invArea = 1.0 / area;

        for (int py = minPy; py <= maxPy; py++) {
            final double sampleY = py + 0.5;
            final int rowOffset = (py - maskMinY) * maskW;
            for (int px = minPx; px <= maxPx; px++) {
                final double sampleX = px + 0.5;
                final double w0 = edgeFunction(x1, y1, x2, y2, sampleX, sampleY) * invArea;
                if (w0 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double w1 = edgeFunction(x2, y2, x0, y0, sampleX, sampleY) * invArea;
                if (w1 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double w2 = 1.0 - w0 - w1;
                if (w2 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double srcA;
                if (pixels != null) {
                    final double u = w0 * u0 + w1 * u1 + w2 * u2;
                    final double v = w0 * v0 + w1 * v1 + w2 * v2;
                    pixels.uvToPixel(u, v, texCoord);
                    final int sampled = McpMeshRasterizer.sampleBilinear(pixels, texCoord[0], texCoord[1]);
                    srcA = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                } else {
                    srcA = 1.0;
                }
                if (srcA <= 0.0) {
                    continue;
                }
                final int idx = rowOffset + (px - maskMinX);
                final double dstA = (alphaBuf[idx] & CHANNEL_MASK) / CHANNEL_SCALE;
                final double outA = srcA + dstA * (1.0 - srcA);
                alphaBuf[idx] = (byte) clampInt((int) Math.round(outA * CHANNEL_SCALE), 0, 255);
            }
        }
    }

    /**
     * Evaluates clipping-mask coverage in {@code [0, 1]} at one model-space point {@code (mx, my)}
     * for CPU hit-picking, applying Porter-Duff union across {@code maskIds} and optional inversion.
     *
     * @param mx the model-space x of the query point
     * @param my the model-space y of the query point
     * @param maskIds the mask ArtMesh ids to union
     * @param invertedMask whether the clipped mesh inverts the combined mask
     * @param meshesById the candidate mask meshes by ArtMesh id
     * @return the coverage the clipped mesh keeps at {@code (mx, my)}
     */
    static double evaluateModelPointCoverage(
            final double mx,
            final double my,
            final List<String> maskIds,
            final boolean invertedMask,
            final Map<String, McpRasterPickTypes.PickMesh> meshesById) {
        if (maskIds == null || maskIds.isEmpty()) {
            return 1.0;
        }
        final double coverage = evaluateModelPointRawCoverage(mx, my, maskIds, meshesById);
        return invertedMask ? invertCoverage(coverage) : coverage;
    }

    /**
     * Evaluates the un-inverted Porter-Duff union coverage in {@code [0, 1]} of {@code maskIds} at
     * one model-space point, so a single query point can reuse one result for every mesh clipped by
     * the same mask group regardless of each mesh's own inversion flag.
     *
     * @param mx the model-space x of the query point
     * @param my the model-space y of the query point
     * @param maskIds the mask ArtMesh ids to union
     * @param meshesById the candidate mask meshes by ArtMesh id
     * @return the union coverage before inversion, {@code 0.0} for an empty mask list
     */
    static double evaluateModelPointRawCoverage(
            final double mx,
            final double my,
            final List<String> maskIds,
            final Map<String, McpRasterPickTypes.PickMesh> meshesById) {
        if (maskIds == null || maskIds.isEmpty()) {
            return 0.0;
        }
        double coverage = 0.0;
        final double[] texCoord = new double[2];
        for (String maskId : maskIds) {
            final McpRasterPickTypes.PickMesh maskMesh = meshesById.get(maskId);
            if (maskMesh == null) {
                continue;
            }
            // Mesh-level rejection: a point outside the mask's position bounds cannot be covered
            // by any of its triangles, so the whole geometry walk is skippable.
            if (aabbExcludesPoint(maskMesh.aabb(), mx, my)) {
                continue;
            }
            maskGeometryWalkCount++;
            final double a = sampleMeshAlphaAtModelPoint(mx, my, maskMesh, texCoord);
            if (a > 0.0) {
                coverage = coverage + a * (1.0 - coverage);
                if (coverage >= 1.0 - 1.0e-6) {
                    coverage = 1.0;
                    break;
                }
            }
        }
        return coverage;
    }

    /**
     * Applies clipping-mask inversion, clamping so the result stays a {@code [0, 1]} coverage.
     *
     * @param rawCoverage the un-inverted union coverage
     * @return the inverted coverage
     */
    static double invertCoverage(final double rawCoverage) {
        return Math.max(0.0, Math.min(1.0, 1.0 - rawCoverage));
    }

    /**
     * Reports whether a precomputed position bounds can be rejected for {@code (mx, my)}. The
     * margin matches the pick search so a point on the bounds edge, or one the barycentric test
     * would still accept through its tolerance, is never rejected here.
     */
    private static boolean aabbExcludesPoint(final double[] aabb, final double mx, final double my) {
        if (aabb == null || aabb.length < 4) {
            return false;
        }
        final double marginX = POINT_TOLERANCE + (aabb[2] - aabb[0]) * (2.0 * MIN_AREA_EPSILON);
        final double marginY = POINT_TOLERANCE + (aabb[3] - aabb[1]) * (2.0 * MIN_AREA_EPSILON);
        return mx < aabb[0] - marginX || mx > aabb[2] + marginX || my < aabb[1] - marginY || my > aabb[3] + marginY;
    }

    /**
     * Returns how many mask-mesh geometry walks point coverage sampling has performed since the
     * last {@link #resetSamplingCounts()}; tests use it to prove the mesh-level rejection.
     *
     * @return the number of walks
     */
    static long maskGeometryWalkCount() {
        return maskGeometryWalkCount;
    }

    /**
     * Returns how many triangle area tests survived both bounding-box rejections since the last
     * {@link #resetSamplingCounts()}; tests use it to prove the triangle-level rejection.
     *
     * @return the number of area tests
     */
    static long triangleAreaTestCount() {
        return triangleAreaTestCount;
    }

    /** Resets the sampling counters so one test can measure a single sampling round. */
    static void resetSamplingCounts() {
        maskGeometryWalkCount = 0L;
        triangleAreaTestCount = 0L;
    }

    private static double sampleMeshAlphaAtModelPoint(
            final double mx, final double my, final McpRasterPickTypes.PickMesh mesh, final double[] texCoord) {
        final float[] pos = mesh.positions();
        final float[] uvs = mesh.uvs();
        final int[] indices = mesh.indices();
        final int vertexCount = pos.length / 2;
        final int uvCount = uvs.length / 2;
        if (vertexCount < 3 || indices.length < 3) {
            return 0.0;
        }
        final TexturePixels pixels = mesh.pixels();
        double maxAlpha = 0.0;
        for (int t = 0; t + 2 < indices.length; t += 3) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final double x0 = pos[i0 * 2];
            final double y0 = pos[i0 * 2 + 1];
            final double x1 = pos[i1 * 2];
            final double y1 = pos[i1 * 2 + 1];
            final double x2 = pos[i2 * 2];
            final double y2 = pos[i2 * 2 + 1];
            // Triangle-level rejection before any edge-function area math, using the same margins
            // the pick search uses for its own triangle bounds.
            final double triMinX = Math.min(x0, Math.min(x1, x2));
            final double triMaxX = Math.max(x0, Math.max(x1, x2));
            final double triMinY = Math.min(y0, Math.min(y1, y2));
            final double triMaxY = Math.max(y0, Math.max(y1, y2));
            final double marginX = POINT_TOLERANCE + (triMaxX - triMinX) * (2.0 * MIN_AREA_EPSILON);
            final double marginY = POINT_TOLERANCE + (triMaxY - triMinY) * (2.0 * MIN_AREA_EPSILON);
            if (mx < triMinX - marginX || mx > triMaxX + marginX || my < triMinY - marginY || my > triMaxY + marginY) {
                continue;
            }
            triangleAreaTestCount++;
            final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
            if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                continue;
            }
            final double invArea = 1.0 / area;
            final double w0 = edgeFunction(x1, y1, x2, y2, mx, my) * invArea;
            if (w0 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double w1 = edgeFunction(x2, y2, x0, y0, mx, my) * invArea;
            if (w1 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double w2 = 1.0 - w0 - w1;
            if (w2 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double a;
            if (pixels != null && i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                final double u = w0 * uvs[i0 * 2] + w1 * uvs[i1 * 2] + w2 * uvs[i2 * 2];
                final double v = w0 * uvs[i0 * 2 + 1] + w1 * uvs[i1 * 2 + 1] + w2 * uvs[i2 * 2 + 1];
                pixels.uvToPixel(u, v, texCoord);
                final int sampled = McpMeshRasterizer.sampleBilinear(pixels, texCoord[0], texCoord[1]);
                a = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
            } else {
                a = 1.0;
            }
            if (a > maxAlpha) {
                maxAlpha = a;
                if (maxAlpha >= 1.0 - 1.0e-6) {
                    return 1.0;
                }
            }
        }
        return maxAlpha;
    }

    private static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }
}
