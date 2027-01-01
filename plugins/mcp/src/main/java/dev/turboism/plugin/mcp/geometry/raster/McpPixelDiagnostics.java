package dev.turboism.plugin.mcp.geometry.raster;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.model.BlendMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Same-frame rectangular-region pixel attribution and single-mesh exclusion ablation diagnostics
 * for {@code turboism.render.inspect}.
 *
 * <p>Operates strictly on the frozen {@link McpMeshRasterizer} canvas, projected geometry, and
 * {@link McpClippingMaskBuffer} captured for a single inspection render, before diagnostic overlays
 * are painted, and enforces deterministic pass, pixel, and scanline-run budgets.</p>
 */
public final class McpPixelDiagnostics {

    /** Default per-channel delta threshold for pixel diagnostics. */
    public static final int DEFAULT_THRESHOLD = 1;

    /** Maximum allowed per-channel delta threshold for pixel diagnostics. */
    public static final int MAX_THRESHOLD = 255;

    static final int MAX_PASSES = 64;
    static final long MAX_PASS_PIXELS = 4_000_000L;
    static final int MAX_VISIBLE_RUNS = 16_384;
    static final int MAX_RESPONSE_BYTES = 240 * 1024;

    /** Attribution mode for standard source-over compositing. */
    public static final String ATTRIBUTION_SOURCE_OVER = "source_over";

    /** Attribution mode when non-source-over blend modes are present. */
    public static final String ATTRIBUTION_UNSUPPORTED_COMPOSITING = "unsupported_compositing";

    /** Layer kind identifier for ArtMesh draw layers. */
    public static final String KIND_ART_MESH = "art_mesh";

    /** Layer kind identifier for ArtPath draw layers. */
    public static final String KIND_ART_PATH = "art_path";

    private static final int ALPHA_SHIFT = 24;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int CHANNEL_MASK = 0xFF;
    private static final double CHANNEL_SCALE = 255.0;

    private McpPixelDiagnostics() {}

    /** Missing target ArtMesh exception mapped to wire error code {@code MISSING_MESH}. */
    public static final class MissingMesh extends NoSuchElementException {
        /**
         * Creates a missing mesh exception.
         *
         * @param message the error detail message
         */
        public MissingMesh(final String message) {
            super(message);
        }
    }

    /**
     * Parsed request parameters for same-frame pixel diagnostics.
     *
     * @param left left region pixel bound (inclusive)
     * @param top top region pixel bound (inclusive)
     * @param right right region pixel bound (exclusive)
     * @param bottom bottom region pixel bound (exclusive)
     * @param threshold per-channel delta threshold
     * @param withoutArtMeshId optional ArtMesh ID to exclude for ablation
     */
    public record Request(int left, int top, int right, int bottom, int threshold, String withoutArtMeshId) {
        int width() {
            return right - left;
        }

        int height() {
            return bottom - top;
        }

        boolean isSinglePixel() {
            return width() == 1 && height() == 1;
        }

        /**
         * Returns a copy of this request with a resolved {@code withoutArtMeshId}.
         *
         * @param resolvedId the resolved canonical ArtMesh ID
         * @return updated request
         */
        public Request withResolvedWithoutArtMeshId(final String resolvedId) {
            return new Request(left, top, right, bottom, threshold, resolvedId);
        }
    }

    /**
     * One active visible draw layer captured during base scene rasterization in forward draw order
     * ({@code drawOrder} asc, {@code kindOrder} asc, {@code stableOrder} asc).
     */
    record ActiveLayer(
            String id,
            String name,
            String kind,
            int drawOrder,
            BlendMode blendMode,
            List<String> maskIds,
            boolean invertedMask,
            McpClippingMaskBuffer.MaskLayer maskLayer,
            double minX,
            double minY,
            double maxX,
            double maxY,
            McpMeshRasterizer.RenderMesh mesh,
            float effectiveOpacity,
            double[] sx,
            double[] sy,
            int vertexCount,
            McpMeshRasterizer.RenderArtPath artPath) {

        boolean intersectsRegion(final int left, final int top, final int right, final int bottom) {
            if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(maxX) || !Double.isFinite(maxY)) {
                return false;
            }
            final int layerMinPx = (int) Math.floor(minX);
            final int layerMaxPx = (int) Math.ceil(maxX);
            final int layerMinPy = (int) Math.floor(minY);
            final int layerMaxPy = (int) Math.ceil(maxY);
            return layerMaxPx >= left && layerMinPx < right && layerMaxPy >= top && layerMinPy < bottom;
        }

        boolean isNormalBlend() {
            return blendMode == null || blendMode == BlendMode.NORMAL;
        }
    }

    /** Per-layer attribution summary in reverse draw order. */
    record LayerReport(
            String id,
            String artMeshId,
            String name,
            String kind,
            int drawOrder,
            String blendMode,
            List<String> maskIds,
            boolean invertedMask,
            Integer visiblePixels,
            List<Integer> bounds,
            List<List<Integer>> visibleRuns,
            Integer coverageAlpha,
            Double contributionAlpha,
            List<Integer> isolatedRgba) {
        Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("artMeshId", artMeshId);
            out.put("name", name);
            out.put("kind", kind);
            out.put("drawOrder", drawOrder);
            out.put("blendMode", blendMode);
            out.put("maskIds", maskIds);
            out.put("invertedMask", invertedMask);
            if (visiblePixels != null) {
                out.put("visiblePixels", visiblePixels);
                out.put("bounds", bounds);
                out.put("visibleRuns", visibleRuns);
            }
            if (coverageAlpha != null) {
                out.put("coverageAlpha", coverageAlpha);
            }
            if (contributionAlpha != null) {
                out.put("contributionAlpha", contributionAlpha);
            }
            if (isolatedRgba != null) {
                out.put("isolatedRgba", isolatedRgba);
            }
            return out;
        }
    }

    /** Single-mesh exclusion ablation summary over the requested region. */
    record WithoutMeshReport(String artMeshId, int changedPixels, List<Integer> bounds, List<Integer> maxRgbaDelta) {
        Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("artMeshId", artMeshId);
            out.put("changedPixels", changedPixels);
            out.put("bounds", bounds);
            out.put("maxRgbaDelta", maxRgbaDelta);
            return out;
        }
    }

    /**
     * Complete pixel diagnostics report returned inside {@code turboism.render.inspect}.
     *
     * @param region inspected pixel region {@code [left, top, right, bottom]}
     * @param threshold per-channel delta threshold
     * @param attribution attribution mode string
     * @param rgba single-pixel RGBA values, or {@code null} for multi-pixel regions
     * @param frontArtMeshId frontmost contributing ArtMesh ID for a 1x1 probe, or {@code null}
     * @param layers per-layer contribution reports
     * @param withoutMesh optional single-mesh ablation report
     */
    public record Report(
            List<Integer> region,
            int threshold,
            String attribution,
            List<Integer> rgba,
            String frontArtMeshId,
            List<LayerReport> layers,
            WithoutMeshReport withoutMesh) {
        /**
         * Serializes this report to a JSON-compatible map.
         *
         * @return serialized report map
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("region", region);
            out.put("threshold", threshold);
            out.put("attribution", attribution);
            if (rgba != null) {
                out.put("rgba", rgba);
                out.put("frontArtMeshId", frontArtMeshId);
            }
            out.put("layers", layers.stream().map(LayerReport::toMap).toList());
            if (withoutMesh != null) {
                out.put("withoutMesh", withoutMesh.toMap());
            }
            return out;
        }
    }

    /**
     * Executes region pixel attribution and optional single-mesh ablation on the pre-overlay base
     * scene canvas.
     */
    static Report analyze(
            final Request request,
            final int[] baselineCanvas,
            final int outWidth,
            final int outHeight,
            final McpMeshRasterizer.ViewTransform transform,
            final List<ActiveLayer> activeLayers) {
        final int left = request.left();
        final int top = request.top();
        final int right = request.right();
        final int bottom = request.bottom();
        if (left < 0 || top < 0 || left >= right || top >= bottom || right > outWidth || bottom > outHeight) {
            throw new IllegalArgumentException("pixelDiagnostics.region ["
                    + left
                    + ", "
                    + top
                    + ", "
                    + right
                    + ", "
                    + bottom
                    + "] must satisfy 0 <= left < right <= "
                    + outWidth
                    + " and 0 <= top < bottom <= "
                    + outHeight);
        }

        final int regionW = request.width();
        final int regionH = request.height();
        final int regionPixels = regionW * regionH;
        final boolean singlePixel = request.isSinglePixel();

        final List<ActiveLayer> intersecting = new ArrayList<>();
        boolean allNormalBlend = true;
        for (ActiveLayer layer : activeLayers) {
            if (layer.intersectsRegion(left, top, right, bottom)) {
                intersecting.add(layer);
                if (!layer.isNormalBlend()) {
                    allNormalBlend = false;
                }
            }
        }

        final boolean hasAblation = request.withoutArtMeshId() != null;
        final int passes = intersecting.size() + (hasAblation ? 1 : 0);
        if (passes > MAX_PASSES) {
            throw new McpDomainSupport.Budget("Pixel diagnostics pass budget exceeded: " + passes + " > " + MAX_PASSES);
        }
        final int attributionRasterPasses = allNormalBlend || singlePixel ? intersecting.size() : 0;
        final int ablationRasterPasses = hasAblation ? intersecting.size() : 0;
        final long totalPassPixels = (long) (attributionRasterPasses + ablationRasterPasses) * (long) regionPixels;
        if (totalPassPixels > MAX_PASS_PIXELS) {
            throw new McpDomainSupport.Budget(
                    "Pixel diagnostics pixel budget exceeded: " + totalPassPixels + " > " + MAX_PASS_PIXELS);
        }

        final String attribution = allNormalBlend ? ATTRIBUTION_SOURCE_OVER : ATTRIBUTION_UNSUPPORTED_COMPOSITING;
        final List<Integer> finalRgba = singlePixel ? unpackRgba(baselineCanvas[top * outWidth + left]) : null;
        final List<LayerReport> layerReports = new ArrayList<>(intersecting.size());
        String frontArtMeshId = null;

        if (allNormalBlend) {
            final double[] transmission = new double[regionPixels];
            Arrays.fill(transmission, 1.0);
            final int[] layerBuf = new int[regionPixels];
            int totalVisibleRuns = 0;

            for (int i = intersecting.size() - 1; i >= 0; i--) {
                final ActiveLayer layer = intersecting.get(i);
                Arrays.fill(layerBuf, 0);
                rasterizeLayerToRegion(layer, layerBuf, left, top, regionW, regionH, transform);

                int coveragePixels = 0;
                int visiblePixels = 0;
                int minX = Integer.MAX_VALUE;
                int minY = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE;
                int maxY = Integer.MIN_VALUE;
                final List<List<Integer>> runs = new ArrayList<>();

                Integer singleCoverageAlpha = null;
                Double singleContributionAlpha = null;
                List<Integer> singleIsolatedRgba = null;

                for (int ly = 0; ly < regionH; ly++) {
                    final int py = top + ly;
                    final int rowOffset = ly * regionW;
                    int runStart = -1;
                    for (int lx = 0; lx < regionW; lx++) {
                        final int idx = rowOffset + lx;
                        final int argb = layerBuf[idx];
                        final int alpha = (argb >>> ALPHA_SHIFT) & CHANNEL_MASK;
                        if (alpha > 0) {
                            coveragePixels++;
                            final double contrib = alpha * transmission[idx];
                            transmission[idx] *= (1.0 - alpha / CHANNEL_SCALE);
                            if (singlePixel) {
                                singleCoverageAlpha = alpha;
                                singleContributionAlpha = contrib;
                                singleIsolatedRgba = unpackRgba(argb);
                            }
                            if (contrib > 0.0 && contrib >= request.threshold()) {
                                visiblePixels++;
                                final int px = left + lx;
                                if (px < minX) minX = px;
                                if (py < minY) minY = py;
                                if (px > maxX) maxX = px;
                                if (py > maxY) maxY = py;
                                if (runStart < 0) {
                                    runStart = px;
                                }
                            } else if (runStart >= 0) {
                                totalVisibleRuns++;
                                if (totalVisibleRuns > MAX_VISIBLE_RUNS) {
                                    throw new McpDomainSupport.Budget(
                                            "Pixel diagnostics visibleRuns budget exceeded: > " + MAX_VISIBLE_RUNS);
                                }
                                runs.add(List.of(py, runStart, left + lx));
                                runStart = -1;
                            }
                        } else if (runStart >= 0) {
                            totalVisibleRuns++;
                            if (totalVisibleRuns > MAX_VISIBLE_RUNS) {
                                throw new McpDomainSupport.Budget(
                                        "Pixel diagnostics visibleRuns budget exceeded: > " + MAX_VISIBLE_RUNS);
                            }
                            runs.add(List.of(py, runStart, left + lx));
                            runStart = -1;
                        }
                    }
                    if (runStart >= 0) {
                        totalVisibleRuns++;
                        if (totalVisibleRuns > MAX_VISIBLE_RUNS) {
                            throw new McpDomainSupport.Budget(
                                    "Pixel diagnostics visibleRuns budget exceeded: > " + MAX_VISIBLE_RUNS);
                        }
                        runs.add(List.of(py, runStart, right));
                    }
                }

                if (coveragePixels == 0) {
                    continue;
                }
                if (singlePixel && frontArtMeshId == null && KIND_ART_MESH.equals(layer.kind()) && visiblePixels > 0) {
                    frontArtMeshId = layer.id();
                }
                final List<Integer> bounds = visiblePixels > 0 ? List.of(minX, minY, maxX + 1, maxY + 1) : null;
                layerReports.add(new LayerReport(
                        layer.id(),
                        KIND_ART_MESH.equals(layer.kind()) ? layer.id() : null,
                        layer.name(),
                        layer.kind(),
                        layer.drawOrder(),
                        blendModeName(layer.blendMode()),
                        layer.maskIds(),
                        layer.invertedMask(),
                        visiblePixels,
                        bounds,
                        List.copyOf(runs),
                        singleCoverageAlpha,
                        singleContributionAlpha,
                        singleIsolatedRgba));
            }
        } else {
            final int[] layerBuf = singlePixel ? new int[1] : null;
            for (int i = intersecting.size() - 1; i >= 0; i--) {
                final ActiveLayer layer = intersecting.get(i);
                Integer singleCoverageAlpha = null;
                List<Integer> singleIsolatedRgba = null;
                if (singlePixel) {
                    layerBuf[0] = 0;
                    rasterizeLayerToRegion(layer, layerBuf, left, top, 1, 1, transform);
                    final int argb = layerBuf[0];
                    final int alpha = (argb >>> ALPHA_SHIFT) & CHANNEL_MASK;
                    if (alpha == 0) {
                        continue;
                    }
                    singleCoverageAlpha = alpha;
                    singleIsolatedRgba = unpackRgba(argb);
                }
                layerReports.add(new LayerReport(
                        layer.id(),
                        KIND_ART_MESH.equals(layer.kind()) ? layer.id() : null,
                        layer.name(),
                        layer.kind(),
                        layer.drawOrder(),
                        blendModeName(layer.blendMode()),
                        layer.maskIds(),
                        layer.invertedMask(),
                        null,
                        null,
                        null,
                        singleCoverageAlpha,
                        null,
                        singleIsolatedRgba));
            }
        }

        WithoutMeshReport withoutMeshReport = null;
        if (request.withoutArtMeshId() != null) {
            withoutMeshReport = computeWithoutMeshAblation(
                    request.withoutArtMeshId(),
                    baselineCanvas,
                    outWidth,
                    left,
                    top,
                    regionW,
                    regionH,
                    transform,
                    intersecting);
        }

        final Report report = new Report(
                List.of(left, top, right, bottom),
                request.threshold(),
                attribution,
                finalRgba,
                frontArtMeshId,
                List.copyOf(layerReports),
                withoutMeshReport);
        final int responseBytes = McpDomainSupport.bytes(report.toMap());
        if (responseBytes > MAX_RESPONSE_BYTES) {
            throw new McpDomainSupport.Budget("Pixel diagnostics response size budget exceeded: "
                    + responseBytes
                    + " > "
                    + MAX_RESPONSE_BYTES
                    + " bytes");
        }
        return report;
    }

    private static WithoutMeshReport computeWithoutMeshAblation(
            final String withoutArtMeshId,
            final int[] baselineCanvas,
            final int outWidth,
            final int left,
            final int top,
            final int regionW,
            final int regionH,
            final McpMeshRasterizer.ViewTransform transform,
            final List<ActiveLayer> intersectingLayers) {
        final int[] ablated = new int[regionW * regionH];
        for (ActiveLayer layer : intersectingLayers) {
            if (KIND_ART_MESH.equals(layer.kind()) && withoutArtMeshId.equals(layer.id())) {
                continue;
            }
            rasterizeLayerToRegion(layer, ablated, left, top, regionW, regionH, transform);
        }

        int changedPixels = 0;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxDr = 0;
        int maxDg = 0;
        int maxDb = 0;
        int maxDa = 0;

        for (int ly = 0; ly < regionH; ly++) {
            final int py = top + ly;
            final int baseRow = py * outWidth;
            final int ablRow = ly * regionW;
            for (int lx = 0; lx < regionW; lx++) {
                final int px = left + lx;
                final int baseArgb = baselineCanvas[baseRow + px];
                final int ablArgb = ablated[ablRow + lx];
                if (baseArgb != ablArgb) {
                    changedPixels++;
                    if (px < minX) minX = px;
                    if (py < minY) minY = py;
                    if (px > maxX) maxX = px;
                    if (py > maxY) maxY = py;
                    final int dr = Math.abs(
                            ((baseArgb >>> RED_SHIFT) & CHANNEL_MASK) - ((ablArgb >>> RED_SHIFT) & CHANNEL_MASK));
                    final int dg = Math.abs(
                            ((baseArgb >>> GREEN_SHIFT) & CHANNEL_MASK) - ((ablArgb >>> GREEN_SHIFT) & CHANNEL_MASK));
                    final int db = Math.abs((baseArgb & CHANNEL_MASK) - (ablArgb & CHANNEL_MASK));
                    final int da = Math.abs(
                            ((baseArgb >>> ALPHA_SHIFT) & CHANNEL_MASK) - ((ablArgb >>> ALPHA_SHIFT) & CHANNEL_MASK));
                    if (dr > maxDr) maxDr = dr;
                    if (dg > maxDg) maxDg = dg;
                    if (db > maxDb) maxDb = db;
                    if (da > maxDa) maxDa = da;
                }
            }
        }

        final List<Integer> bounds = changedPixels > 0 ? List.of(minX, minY, maxX + 1, maxY + 1) : null;
        return new WithoutMeshReport(withoutArtMeshId, changedPixels, bounds, List.of(maxDr, maxDg, maxDb, maxDa));
    }

    private static void rasterizeLayerToRegion(
            final ActiveLayer layer,
            final int[] targetBuffer,
            final int regionLeft,
            final int regionTop,
            final int regionWidth,
            final int regionHeight,
            final McpMeshRasterizer.ViewTransform transform) {
        if (KIND_ART_PATH.equals(layer.kind())) {
            McpMeshRasterizerPrimitives.rasterizeArtPathToRegion(
                    targetBuffer,
                    regionLeft,
                    regionTop,
                    regionWidth,
                    regionHeight,
                    layer.artPath(),
                    transform.scale(),
                    transform.offsetX(),
                    transform.offsetY(),
                    transform.minModelX(),
                    transform.minModelY(),
                    layer.maskLayer(),
                    layer.invertedMask());
            return;
        }
        final McpMeshRasterizer.RenderMesh mesh = layer.mesh();
        final float[] uvs = mesh.uvs();
        final int[] indices = mesh.indices();
        final int texturedVerts = Math.min(layer.vertexCount(), uvs.length / 2);
        final double[] sx = layer.sx();
        final double[] sy = layer.sy();
        for (int t = 0; t + 2 < indices.length; t += 3) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= texturedVerts || i1 >= texturedVerts || i2 >= texturedVerts) {
                continue;
            }
            McpMeshRasterizerPrimitives.rasterizeTriangleToRegion(
                    targetBuffer,
                    regionLeft,
                    regionTop,
                    regionWidth,
                    regionHeight,
                    sx[i0],
                    sy[i0],
                    uvs[i0 * 2],
                    uvs[i0 * 2 + 1],
                    sx[i1],
                    sy[i1],
                    uvs[i1 * 2],
                    uvs[i1 * 2 + 1],
                    sx[i2],
                    sy[i2],
                    uvs[i2 * 2],
                    uvs[i2 * 2 + 1],
                    mesh.pixels(),
                    layer.effectiveOpacity(),
                    mesh.blendMode(),
                    mesh.multiplyColor(),
                    mesh.screenColor(),
                    layer.maskLayer(),
                    layer.invertedMask());
        }
    }

    private static List<Integer> unpackRgba(final int argb) {
        return List.of(
                (argb >>> RED_SHIFT) & CHANNEL_MASK,
                (argb >>> GREEN_SHIFT) & CHANNEL_MASK,
                argb & CHANNEL_MASK,
                (argb >>> ALPHA_SHIFT) & CHANNEL_MASK);
    }

    private static String blendModeName(final BlendMode mode) {
        return mode == null ? BlendMode.NORMAL.name() : mode.name();
    }
}
