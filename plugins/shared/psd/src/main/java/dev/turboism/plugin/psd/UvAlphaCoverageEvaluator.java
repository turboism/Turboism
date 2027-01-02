package dev.turboism.plugin.psd;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Stateless, bounded UV alpha coverage evaluator shared by PSD reload diagnostics and plugins.
 *
 * <p>Downsamples each texture alpha channel to at most {@value #MAX_GRID_SIDE} cells on the
 * longest side, maps UV coordinates through {@link TexturePixels#uvToPixel}, and enforces a
 * single shared pixel-cell test budget across all ArtMeshes in a batch.</p>
 */
public final class UvAlphaCoverageEvaluator {

    /** Maximum downsampled grid dimension along the longest side. */
    public static final int MAX_GRID_SIDE = 256;
    /** Default alpha threshold (1..255) treated as opaque. */
    public static final int DEFAULT_ALPHA_THRESHOLD = 8;
    /** Default maximum allowed uncovered opaque pixel fraction before alerting. */
    public static final double DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION = 0.01;
    /** Default pixel-cell test budget shared across one coverage batch. */
    public static final long DEFAULT_PIXEL_TEST_BUDGET = 8_000_000L;

    private static final int ATLAS_UV_BOUNDS_PAD_PIXELS = 2;
    private static final double DEGENERATE_AREA_EPSILON = 1.0e-9;
    private static final double EDGE_EPSILON_SCALE = 1.0e-6;

    private UvAlphaCoverageEvaluator() {}

    /** Scope of opaque-pixel accounting relative to the bound texture raster. */
    public enum CoverageScope {
        /** Full model image bounds. */
        MODEL_IMAGE_FULL,
        /** Padded UV bounding box inside a shared texture atlas. */
        ATLAS_UV_BOUNDS
    }

    /** Execution status for one ArtMesh coverage evaluation. */
    public enum Status {
        /** Completed within the pixel-cell test budget. */
        ANALYZED,
        /** Texture pixels or drawable geometry were unavailable from the host. */
        TEXTURE_UNAVAILABLE,
        /** Shared pixel-cell test budget was exhausted before completing this mesh. */
        BUDGET_EXCEEDED
    }

    /**
     * Raw single-mesh rasterization metrics produced by
     * {@link #evaluateRaster(ArtMeshGeometry, TexturePixels, CoverageScope, int, long)}.
     *
     * @param pixelStep downsampling stride in pixels (at least 1)
     * @param sampledPixels total sampled grid cells
     * @param coveredPixels sampled cells covered by UV triangles
     * @param opaquePixels sampled cells at or above {@code alphaThreshold}
     * @param uncoveredOpaquePixels opaque cells not covered by UV triangles
     * @param transparentCoveredPixels covered cells below {@code alphaThreshold}
     * @param scanlinesTested total scanlines rasterized
     * @param pixelCellsTested total pixel cells tested
     * @param budgetExceeded whether {@code pixelTestBudget} was exhausted before completing all triangles
     */
    public record RasterMetrics(
            int pixelStep,
            int sampledPixels,
            int coveredPixels,
            int opaquePixels,
            int uncoveredOpaquePixels,
            int transparentCoveredPixels,
            long scanlinesTested,
            long pixelCellsTested,
            boolean budgetExceeded) {}

    /**
     * Coverage metrics for a single ArtMesh.
     *
     * @param artMeshId target ArtMesh identifier
     * @param status evaluation status
     * @param coverageScope opaque-pixel accounting scope
     * @param sampledPixels total sampled grid cells
     * @param coveredPixels sampled cells covered by UV triangles
     * @param opaquePixels sampled cells at or above alpha threshold
     * @param uncoveredOpaquePixels opaque cells not covered by UV triangles
     * @param uncoveredOpaqueFraction ratio of uncovered opaque cells to opaque cells
     * @param uncoveredExceeded whether {@code uncoveredOpaqueFraction} exceeded the configured threshold
     * @param pixelCellsTested pixel-cell tests consumed by this mesh
     */
    public record MeshReport(
            ArtMeshId artMeshId,
            Status status,
            CoverageScope coverageScope,
            int sampledPixels,
            int coveredPixels,
            int opaquePixels,
            int uncoveredOpaquePixels,
            double uncoveredOpaqueFraction,
            boolean uncoveredExceeded,
            long pixelCellsTested) {

        /**
         * Validates non-null fields.
         *
         * @param artMeshId target ArtMesh identifier
         * @param status evaluation status
         * @param coverageScope opaque-pixel accounting scope
         * @param sampledPixels total sampled grid cells
         * @param coveredPixels sampled cells covered by UV triangles
         * @param opaquePixels sampled cells at or above alpha threshold
         * @param uncoveredOpaquePixels opaque cells not covered by UV triangles
         * @param uncoveredOpaqueFraction ratio of uncovered opaque cells to opaque cells
         * @param uncoveredExceeded whether uncovered threshold was exceeded
         * @param pixelCellsTested pixel-cell tests consumed
         */
        public MeshReport {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            status = Objects.requireNonNull(status, "status");
            coverageScope = Objects.requireNonNull(coverageScope, "coverageScope");
        }

        /**
         * Serializes this per-mesh report into a JSON-encodable map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("artMeshId", artMeshId.value());
            out.put("status", status.name());
            out.put("coverageScope", coverageScope.name());
            out.put("sampledPixels", sampledPixels);
            out.put("coveredPixels", coveredPixels);
            out.put("opaquePixels", opaquePixels);
            out.put("uncoveredOpaquePixels", uncoveredOpaquePixels);
            out.put("uncoveredOpaqueFraction", uncoveredOpaqueFraction);
            out.put("uncoveredExceeded", uncoveredExceeded);
            out.put("pixelCellsTested", pixelCellsTested);
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Aggregated UV alpha coverage summary across a batch of affected ArtMeshes.
     *
     * @param status overall batch status ({@code ANALYZED}, {@code BUDGET_EXCEEDED}, or {@code TEXTURE_UNAVAILABLE})
     * @param alphaThreshold alpha threshold used
     * @param maximumUncoveredOpaqueFraction configured uncovered opaque alert threshold
     * @param totalMeshes total ArtMeshes evaluated
     * @param analyzedMeshes ArtMeshes fully analyzed within budget
     * @param budgetExceededMeshes ArtMeshes truncated due to budget exhaustion
     * @param textureUnavailableMeshes ArtMeshes without readable texture pixels
     * @param uncoveredAlertCount number of analyzed ArtMeshes exceeding {@code maximumUncoveredOpaqueFraction}
     * @param maxUncoveredOpaqueFraction highest observed {@code uncoveredOpaqueFraction} among analyzed meshes
     * @param totalPixelCellsTested total pixel-cell tests consumed across the batch
     * @param pixelTestBudget configured pixel-cell test budget
     * @param meshes ordered per-mesh reports
     */
    public record BatchReport(
            Status status,
            int alphaThreshold,
            double maximumUncoveredOpaqueFraction,
            int totalMeshes,
            int analyzedMeshes,
            int budgetExceededMeshes,
            int textureUnavailableMeshes,
            int uncoveredAlertCount,
            double maxUncoveredOpaqueFraction,
            long totalPixelCellsTested,
            long pixelTestBudget,
            List<MeshReport> meshes) {

        /**
         * Validates and defensively copies batch fields.
         *
         * @param status overall batch status
         * @param alphaThreshold alpha threshold used
         * @param maximumUncoveredOpaqueFraction uncovered alert threshold
         * @param totalMeshes total meshes
         * @param analyzedMeshes analyzed meshes
         * @param budgetExceededMeshes budget-exceeded meshes
         * @param textureUnavailableMeshes unavailable meshes
         * @param uncoveredAlertCount alert count
         * @param maxUncoveredOpaqueFraction max uncovered fraction
         * @param totalPixelCellsTested total pixel cells tested
         * @param pixelTestBudget configured pixel test budget
         * @param meshes per-mesh reports
         */
        public BatchReport {
            status = Objects.requireNonNull(status, "status");
            meshes = List.copyOf(Objects.requireNonNull(meshes, "meshes"));
        }

        /**
         * Returns the IDs of ArtMeshes that triggered an uncovered-pixel alert.
         *
         * @return list of alerted ArtMesh IDs
         */
        public List<ArtMeshId> alertedArtMeshIds() {
            return meshes.stream()
                    .filter(MeshReport::uncoveredExceeded)
                    .map(MeshReport::artMeshId)
                    .toList();
        }

        /**
         * Serializes this batch summary into a JSON-encodable map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", status.name());
            out.put("alphaThreshold", alphaThreshold);
            out.put("maximumUncoveredOpaqueFraction", maximumUncoveredOpaqueFraction);
            out.put("totalMeshes", totalMeshes);
            out.put("analyzedMeshes", analyzedMeshes);
            out.put("budgetExceededMeshes", budgetExceededMeshes);
            out.put("textureUnavailableMeshes", textureUnavailableMeshes);
            out.put("uncoveredAlertCount", uncoveredAlertCount);
            out.put("maxUncoveredOpaqueFraction", maxUncoveredOpaqueFraction);
            out.put("totalPixelCellsTested", totalPixelCellsTested);
            out.put("pixelTestBudget", pixelTestBudget);
            out.put("meshes", meshes.stream().map(MeshReport::toMap).toList());
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Evaluates UV alpha coverage for all {@code artMeshIds} on {@code model} under the default
     * thresholds and {@link #DEFAULT_PIXEL_TEST_BUDGET}.
     *
     * @param model active Cubism model
     * @param artMeshIds ordered list of ArtMesh identifiers to inspect
     * @return aggregated batch coverage report
     */
    public static BatchReport analyzeBatch(final CubismModel model, final List<ArtMeshId> artMeshIds) {
        return analyzeBatch(
                model,
                artMeshIds,
                DEFAULT_ALPHA_THRESHOLD,
                DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION,
                DEFAULT_PIXEL_TEST_BUDGET);
    }

    /**
     * Evaluates UV alpha coverage for all {@code artMeshIds} on {@code model} within a single
     * shared {@code pixelTestBudget}.
     *
     * @param model active Cubism model
     * @param artMeshIds ordered list of ArtMesh identifiers to inspect
     * @param alphaThreshold minimum alpha value (1..255) treated as opaque
     * @param maxUncoveredOpaqueFraction maximum uncovered opaque fraction allowed before alerting
     * @param pixelTestBudget shared pixel-cell test budget across the entire batch
     * @return aggregated batch coverage report
     */
    public static BatchReport analyzeBatch(
            final CubismModel model,
            final List<ArtMeshId> artMeshIds,
            final int alphaThreshold,
            final double maxUncoveredOpaqueFraction,
            final long pixelTestBudget) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(artMeshIds, "artMeshIds");
        validateParameters(alphaThreshold, maxUncoveredOpaqueFraction, pixelTestBudget);

        final ModelTextures textures = resolveTextures(model);
        final Map<ArtMeshId, Optional<ArtMeshTextureInput>> prefetchedInputs =
                observeTextureInputsBatch(textures, artMeshIds);
        final Map<ResourceKey, Optional<TexturePixels>> pixelCache = new HashMap<>();
        final List<MeshReport> reports = new ArrayList<>(artMeshIds.size());
        long remainingBudget = pixelTestBudget;
        long totalTested = 0L;
        int analyzed = 0;
        int budgetExceeded = 0;
        int unavailable = 0;
        int alerts = 0;
        double maxUncovered = 0.0;

        for (final ArtMeshId meshId : artMeshIds) {
            final Optional<ArtMeshTextureInput> textureInput = prefetchedInputs != null
                    ? normalizeTextureInput(prefetchedInputs.get(meshId))
                    : observeTextureInput(textures, meshId);
            final CoverageScope scope = resolveScope(textureInput);
            if (remainingBudget <= 0L) {
                budgetExceeded++;
                reports.add(new MeshReport(meshId, Status.BUDGET_EXCEEDED, scope, 0, 0, 0, 0, 0.0, false, 0L));
                continue;
            }
            final Drawable drawable = findDrawable(model, meshId);
            if (drawable == null) {
                unavailable++;
                reports.add(new MeshReport(meshId, Status.TEXTURE_UNAVAILABLE, scope, 0, 0, 0, 0, 0.0, false, 0L));
                continue;
            }
            final ArtMeshGeometry geometry = safeGeometry(drawable);
            final Optional<TexturePixels> pixels = readCachedPixels(drawable, textureInput, pixelCache);
            if (geometry == null || pixels.isEmpty()) {
                unavailable++;
                reports.add(new MeshReport(meshId, Status.TEXTURE_UNAVAILABLE, scope, 0, 0, 0, 0, 0.0, false, 0L));
                continue;
            }
            final MeshReport report = analyzeMesh(
                    meshId,
                    geometry,
                    pixels.orElseThrow(),
                    scope,
                    alphaThreshold,
                    maxUncoveredOpaqueFraction,
                    remainingBudget);
            reports.add(report);
            totalTested += report.pixelCellsTested();
            remainingBudget = Math.max(0L, remainingBudget - report.pixelCellsTested());
            switch (report.status()) {
                case ANALYZED -> {
                    analyzed++;
                    if (report.uncoveredOpaqueFraction() > maxUncovered) {
                        maxUncovered = report.uncoveredOpaqueFraction();
                    }
                    if (report.uncoveredExceeded()) {
                        alerts++;
                    }
                }
                case BUDGET_EXCEEDED -> budgetExceeded++;
                case TEXTURE_UNAVAILABLE -> unavailable++;
            }
        }

        final Status overallStatus;
        if (budgetExceeded > 0) {
            overallStatus = Status.BUDGET_EXCEEDED;
        } else if (analyzed == 0 && unavailable > 0) {
            overallStatus = Status.TEXTURE_UNAVAILABLE;
        } else {
            overallStatus = Status.ANALYZED;
        }

        return new BatchReport(
                overallStatus,
                alphaThreshold,
                maxUncoveredOpaqueFraction,
                artMeshIds.size(),
                analyzed,
                budgetExceeded,
                unavailable,
                alerts,
                maxUncovered,
                totalTested,
                pixelTestBudget,
                reports);
    }

    /**
     * Analyzes UV alpha coverage for one ArtMesh geometry against its texture pixels under an
     * explicit pixel-cell test budget.
     *
     * @param artMeshId target ArtMesh identifier
     * @param geometry ArtMesh geometry containing UVs and triangle indices
     * @param pixels texture pixel raster
     * @param scope opaque-pixel accounting scope
     * @param alphaThreshold minimum alpha value (1..255) treated as opaque
     * @param maxUncoveredOpaqueFraction alert threshold for uncovered opaque fraction
     * @param pixelTestBudget maximum pixel cells to test
     * @return per-mesh coverage report
     */
    public static MeshReport analyzeMesh(
            final ArtMeshId artMeshId,
            final ArtMeshGeometry geometry,
            final TexturePixels pixels,
            final CoverageScope scope,
            final int alphaThreshold,
            final double maxUncoveredOpaqueFraction,
            final long pixelTestBudget) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(pixels, "pixels");
        Objects.requireNonNull(scope, "scope");
        validateParameters(alphaThreshold, maxUncoveredOpaqueFraction, pixelTestBudget);

        final RasterMetrics metrics = evaluateRaster(geometry, pixels, scope, alphaThreshold, pixelTestBudget);
        final double uncoveredOpaqueFraction =
                metrics.opaquePixels() == 0 ? 0.0 : (double) metrics.uncoveredOpaquePixels() / metrics.opaquePixels();
        final boolean uncoveredExceeded =
                !metrics.budgetExceeded() && uncoveredOpaqueFraction > maxUncoveredOpaqueFraction;

        return new MeshReport(
                artMeshId,
                metrics.budgetExceeded() ? Status.BUDGET_EXCEEDED : Status.ANALYZED,
                scope,
                metrics.sampledPixels(),
                metrics.coveredPixels(),
                metrics.opaquePixels(),
                metrics.uncoveredOpaquePixels(),
                uncoveredOpaqueFraction,
                uncoveredExceeded,
                metrics.pixelCellsTested());
    }

    /**
     * Maps ArtMesh UV coordinates through {@link TexturePixels#uvToPixel} and evaluates single-mesh
     * raster coverage metrics under an explicit pixel-cell test budget.
     *
     * @param geometry ArtMesh geometry containing UVs and triangle indices
     * @param pixels texture pixel raster
     * @param scope opaque-pixel accounting scope
     * @param alphaThreshold minimum alpha value (1..255) treated as opaque
     * @param pixelTestBudget maximum pixel cells to test
     * @return raw rasterization metrics
     */
    public static RasterMetrics evaluateRaster(
            final ArtMeshGeometry geometry,
            final TexturePixels pixels,
            final CoverageScope scope,
            final int alphaThreshold,
            final long pixelTestBudget) {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(pixels, "pixels");
        Objects.requireNonNull(scope, "scope");
        validateRasterParameters(alphaThreshold, pixelTestBudget);

        final List<Point2> uvs = geometry.uvs();
        final int vertexCount = uvs.size();
        final double[] px = new double[vertexCount];
        final double[] py = new double[vertexCount];
        final boolean[] vertexFinite = new boolean[vertexCount];
        final double[] mapped = new double[2];

        for (int i = 0; i < vertexCount; i++) {
            final Point2 uv = uvs.get(i);
            final double u = uv.x();
            final double v = uv.y();
            if (!Double.isFinite(u) || !Double.isFinite(v)) {
                continue;
            }
            pixels.uvToPixel(u, v, mapped);
            if (!Double.isFinite(mapped[0]) || !Double.isFinite(mapped[1])) {
                continue;
            }
            px[i] = mapped[0];
            py[i] = mapped[1];
            vertexFinite[i] = true;
        }

        return evaluateRaster(
                px, py, vertexFinite, geometry.triangleIndices(), pixels, scope, alphaThreshold, pixelTestBudget);
    }

    /**
     * Evaluates single-mesh raster coverage metrics from pre-mapped vertex pixel coordinates under
     * an explicit pixel-cell test budget.
     *
     * @param px pre-mapped vertex X coordinates in texture pixel space
     * @param py pre-mapped vertex Y coordinates in texture pixel space
     * @param vertexFinite per-vertex flag indicating whether {@code px[i]} and {@code py[i]} are finite
     * @param indices triangle vertex index list (triples)
     * @param pixels texture pixel raster
     * @param scope opaque-pixel accounting scope
     * @param alphaThreshold minimum alpha value (1..255) treated as opaque
     * @param pixelTestBudget maximum pixel cells to test
     * @return raw rasterization metrics
     */
    public static RasterMetrics evaluateRaster(
            final double[] px,
            final double[] py,
            final boolean[] vertexFinite,
            final List<Integer> indices,
            final TexturePixels pixels,
            final CoverageScope scope,
            final int alphaThreshold,
            final long pixelTestBudget) {
        Objects.requireNonNull(px, "px");
        Objects.requireNonNull(py, "py");
        Objects.requireNonNull(vertexFinite, "vertexFinite");
        Objects.requireNonNull(indices, "indices");
        Objects.requireNonNull(pixels, "pixels");
        Objects.requireNonNull(scope, "scope");
        if (px.length != py.length || px.length != vertexFinite.length) {
            throw new IllegalArgumentException("Vertex pixel coordinate arrays must have matching lengths");
        }
        validateRasterParameters(alphaThreshold, pixelTestBudget);

        final int vertexCount = vertexFinite.length;
        final int triangleCount = indices.size() / 3;
        final int width = pixels.width();
        final int height = pixels.height();

        final int roiX0;
        final int roiY0;
        final int roiX1;
        final int roiY1;
        if (scope == CoverageScope.ATLAS_UV_BOUNDS) {
            final int[] roi = computeAtlasRoi(vertexFinite, px, py, indices, width, height);
            if (roi == null) {
                return new RasterMetrics(1, 0, 0, 0, 0, 0, 0L, 0L, false);
            }
            roiX0 = roi[0];
            roiY0 = roi[1];
            roiX1 = roi[2];
            roiY1 = roi[3];
        } else {
            roiX0 = 0;
            roiY0 = 0;
            roiX1 = width;
            roiY1 = height;
        }

        final int roiWidth = roiX1 - roiX0;
        final int roiHeight = roiY1 - roiY0;
        final int longestSide = Math.max(roiWidth, roiHeight);
        final int pixelStep = Math.max(1, (longestSide + MAX_GRID_SIDE - 1) / MAX_GRID_SIDE);
        final int gridWidth = (roiWidth + pixelStep - 1) / pixelStep;
        final int gridHeight = (roiHeight + pixelStep - 1) / pixelStep;
        final int sampledPixels = gridWidth * gridHeight;

        final boolean[] opaque = new boolean[sampledPixels];
        final int[] argb = pixels.argb();
        int opaquePixels = 0;
        final int halfStep = pixelStep / 2;
        for (int gy = 0; gy < gridHeight; gy++) {
            final int sy = Math.min(roiY0 + gy * pixelStep + halfStep, roiY1 - 1);
            final int srcRow = sy * width;
            final int gridRow = gy * gridWidth;
            for (int gx = 0; gx < gridWidth; gx++) {
                final int sx = Math.min(roiX0 + gx * pixelStep + halfStep, roiX1 - 1);
                final int alpha = (argb[srcRow + sx] >>> 24) & 0xFF;
                if (alpha >= alphaThreshold) {
                    opaque[gridRow + gx] = true;
                    opaquePixels++;
                }
            }
        }

        final boolean[] covered = new boolean[sampledPixels];
        long scanlinesTested = 0L;
        long pixelCellsTested = 0L;
        boolean budgetExceeded = false;
        final double invStep = 1.0 / pixelStep;

        for (int t = 0; t < triangleCount; t++) {
            final Integer raw0 = indices.get(t * 3);
            final Integer raw1 = indices.get(t * 3 + 1);
            final Integer raw2 = indices.get(t * 3 + 2);
            if (!isValidVertexIndex(raw0, vertexCount)
                    || !isValidVertexIndex(raw1, vertexCount)
                    || !isValidVertexIndex(raw2, vertexCount)) {
                continue;
            }
            final int i0 = raw0;
            final int i1 = raw1;
            final int i2 = raw2;
            if (!vertexFinite[i0] || !vertexFinite[i1] || !vertexFinite[i2]) {
                continue;
            }
            final double x0 = (px[i0] - roiX0) * invStep;
            final double y0 = (py[i0] - roiY0) * invStep;
            final double x1 = (px[i1] - roiX0) * invStep;
            final double y1 = (py[i1] - roiY0) * invStep;
            final double x2 = (px[i2] - roiX0) * invStep;
            final double y2 = (py[i2] - roiY0) * invStep;

            final double area2 = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (Math.abs(area2) <= DEGENERATE_AREA_EPSILON) {
                continue;
            }
            final int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            final int maxY = Math.min(gridHeight - 1, (int) Math.floor(Math.max(y0, Math.max(y1, y2))));
            final int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            final int maxX = Math.min(gridWidth - 1, (int) Math.floor(Math.max(x0, Math.max(x1, x2))));
            if (minY > maxY || minX > maxX) {
                continue;
            }

            final double sign = area2 > 0.0 ? 1.0 : -1.0;
            final double eps = -EDGE_EPSILON_SCALE * Math.abs(area2);
            final double dx01 = (x1 - x0) * sign;
            final double dy01 = (y1 - y0) * sign;
            final double dx12 = (x2 - x1) * sign;
            final double dy12 = (y2 - y1) * sign;
            final double dx20 = (x0 - x2) * sign;
            final double dy20 = (y0 - y2) * sign;

            final double startX = minX + 0.5;
            final long spanWidth = (long) (maxX - minX + 1);
            for (int y = minY; y <= maxY; y++) {
                if (pixelCellsTested >= pixelTestBudget) {
                    budgetExceeded = true;
                    break;
                }
                final double sampleY = y + 0.5;
                double e0 = dx01 * (sampleY - y0) - dy01 * (startX - x0);
                double e1 = dx12 * (sampleY - y1) - dy12 * (startX - x1);
                double e2 = dx20 * (sampleY - y2) - dy20 * (startX - x2);
                final int rowOffset = y * gridWidth;
                scanlinesTested++;
                if (pixelCellsTested + spanWidth <= pixelTestBudget) {
                    pixelCellsTested += spanWidth;
                    for (int x = minX; x <= maxX; x++) {
                        if (e0 >= eps && e1 >= eps && e2 >= eps) {
                            covered[rowOffset + x] = true;
                        }
                        e0 -= dy01;
                        e1 -= dy12;
                        e2 -= dy20;
                    }
                } else {
                    long remaining = pixelTestBudget - pixelCellsTested;
                    for (int x = minX; x <= maxX && remaining > 0L; x++, remaining--) {
                        if (e0 >= eps && e1 >= eps && e2 >= eps) {
                            covered[rowOffset + x] = true;
                        }
                        e0 -= dy01;
                        e1 -= dy12;
                        e2 -= dy20;
                        pixelCellsTested++;
                    }
                    budgetExceeded = true;
                    break;
                }
            }
            if (budgetExceeded) {
                break;
            }
        }

        int coveredPixels = 0;
        int transparentCoveredPixels = 0;
        int uncoveredOpaquePixels = 0;
        for (int i = 0; i < sampledPixels; i++) {
            if (covered[i]) {
                coveredPixels++;
                if (!opaque[i]) {
                    transparentCoveredPixels++;
                }
            } else if (opaque[i]) {
                uncoveredOpaquePixels++;
            }
        }

        return new RasterMetrics(
                pixelStep,
                sampledPixels,
                coveredPixels,
                opaquePixels,
                uncoveredOpaquePixels,
                transparentCoveredPixels,
                scanlinesTested,
                pixelCellsTested,
                budgetExceeded);
    }

    private static void validateRasterParameters(final int alphaThreshold, final long pixelTestBudget) {
        if (alphaThreshold < 1 || alphaThreshold > 255) {
            throw new IllegalArgumentException("Invalid UV alpha coverage thresholds");
        }
        if (pixelTestBudget < 0L) {
            throw new IllegalArgumentException("pixelTestBudget must be non-negative");
        }
    }

    private static void validateParameters(
            final int alphaThreshold, final double maxUncoveredOpaqueFraction, final long pixelTestBudget) {
        if (alphaThreshold < 1
                || alphaThreshold > 255
                || !Double.isFinite(maxUncoveredOpaqueFraction)
                || maxUncoveredOpaqueFraction < 0.0
                || maxUncoveredOpaqueFraction > 1.0) {
            throw new IllegalArgumentException("Invalid UV alpha coverage thresholds");
        }
        if (pixelTestBudget < 0L) {
            throw new IllegalArgumentException("pixelTestBudget must be non-negative");
        }
    }

    /**
     * Resolves the opaque-pixel accounting scope from optional texture input metadata.
     *
     * @param textureInput optional texture input metadata for an ArtMesh
     * @return {@link CoverageScope#ATLAS_UV_BOUNDS} for texture atlas regions, otherwise
     *     {@link CoverageScope#MODEL_IMAGE_FULL}
     */
    public static CoverageScope resolveScope(final Optional<ArtMeshTextureInput> textureInput) {
        if (textureInput != null
                && textureInput.isPresent()
                && textureInput.orElseThrow().kind() == ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION) {
            return CoverageScope.ATLAS_UV_BOUNDS;
        }
        return CoverageScope.MODEL_IMAGE_FULL;
    }

    private static ModelTextures resolveTextures(final CubismModel model) {
        try {
            return model.textures();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Map<ArtMeshId, Optional<ArtMeshTextureInput>> observeTextureInputsBatch(
            final ModelTextures textures, final List<ArtMeshId> artMeshIds) {
        if (textures == null || artMeshIds.isEmpty()) {
            return Map.of();
        }
        try {
            return textures.textureInputs(artMeshIds);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Optional<ArtMeshTextureInput> normalizeTextureInput(final Optional<ArtMeshTextureInput> observed) {
        return observed != null ? observed : Optional.empty();
    }

    private static Optional<ArtMeshTextureInput> observeTextureInput(
            final ModelTextures textures, final ArtMeshId meshId) {
        if (textures == null) {
            return Optional.empty();
        }
        try {
            final Optional<ArtMeshTextureInput> observed = textures.textureInput(meshId);
            return observed != null ? observed : Optional.empty();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Drawable findDrawable(final CubismModel model, final ArtMeshId meshId) {
        try {
            return model.drawables().find(meshId);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static ArtMeshGeometry safeGeometry(final Drawable drawable) {
        try {
            return drawable.geometry();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Optional<TexturePixels> readCachedPixels(
            final Drawable drawable,
            final Optional<ArtMeshTextureInput> textureInput,
            final Map<ResourceKey, Optional<TexturePixels>> cache) {
        if (textureInput.isEmpty()) {
            return safePixels(drawable);
        }
        final ArtMeshTextureInput input = textureInput.orElseThrow();
        final ResourceKey key = new ResourceKey(input.kind(), input.modelImageId(), input.textureAtlasId());
        if (cache.containsKey(key)) {
            return cache.get(key);
        }
        final Optional<TexturePixels> pixels = safePixels(drawable);
        cache.put(key, pixels);
        return pixels;
    }

    private static Optional<TexturePixels> safePixels(final Drawable drawable) {
        try {
            final Optional<TexturePixels> pixels = drawable.texturePixels();
            return pixels != null ? pixels : Optional.empty();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    /**
     * Checks whether a nullable vertex index falls within {@code [0, vertexCount)}.
     *
     * @param index nullable vertex index
     * @param vertexCount total number of vertices
     * @return {@code true} if {@code index} is non-null and within bounds
     */
    public static boolean isValidVertexIndex(final Integer index, final int vertexCount) {
        return index != null && index >= 0 && index < vertexCount;
    }

    private static int[] computeAtlasRoi(
            final boolean[] vertexFinite,
            final double[] px,
            final double[] py,
            final List<Integer> indices,
            final int width,
            final int height) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        if (!indices.isEmpty()) {
            for (final Integer rawIndex : indices) {
                if (isValidVertexIndex(rawIndex, vertexFinite.length) && vertexFinite[rawIndex]) {
                    final int index = rawIndex;
                    minX = Math.min(minX, px[index]);
                    minY = Math.min(minY, py[index]);
                    maxX = Math.max(maxX, px[index]);
                    maxY = Math.max(maxY, py[index]);
                }
            }
        } else {
            for (int i = 0; i < vertexFinite.length; i++) {
                if (vertexFinite[i]) {
                    minX = Math.min(minX, px[i]);
                    minY = Math.min(minY, py[i]);
                    maxX = Math.max(maxX, px[i]);
                    maxY = Math.max(maxY, py[i]);
                }
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return null;
        }
        final int x0 = clampInt((int) Math.floor(minX) - ATLAS_UV_BOUNDS_PAD_PIXELS, 0, width - 1);
        final int y0 = clampInt((int) Math.floor(minY) - ATLAS_UV_BOUNDS_PAD_PIXELS, 0, height - 1);
        final int x1 = clampInt((int) Math.ceil(maxX) + ATLAS_UV_BOUNDS_PAD_PIXELS, x0 + 1, width);
        final int y1 = clampInt((int) Math.ceil(maxY) + ATLAS_UV_BOUNDS_PAD_PIXELS, y0 + 1, height);
        return new int[] {x0, y0, x1, y1};
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record ResourceKey(
            ArtMeshTextureInput.Kind kind,
            Optional<ModelImageId> modelImageId,
            Optional<TextureAtlasId> textureAtlasId) {}
}
