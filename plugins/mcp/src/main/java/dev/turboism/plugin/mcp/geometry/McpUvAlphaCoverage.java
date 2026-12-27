package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Stateless, request-driven UV Alpha coverage analyzer for ArtMesh geometry.
 *
 * <p>Downsamples the source texture alpha channel to a bounded grid (longest side at most
 * {@value #MAX_GRID_SIDE}), transforms mesh UVs through {@link TexturePixels#uvToPixel} to honor
 * host mipmap padding, and scanline-rasterizes UV triangles under a hard pixel-cell test budget.</p>
 */
public final class McpUvAlphaCoverage {

    static final int MAX_GRID_SIDE = 256;
    static final int DEFAULT_ALPHA_THRESHOLD = 8;
    static final double DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION = 0.01;
    static final double DEFAULT_MAX_TRANSPARENT_COVERAGE_FRACTION = 0.35;
    /** Default pixel-cell test budget per UV alpha coverage request. */
    public static final long DEFAULT_PIXEL_TEST_BUDGET = 8_000_000L;

    private static final int ATLAS_UV_BOUNDS_PAD_PIXELS = 2;
    private static final double UV_EPSILON = 1.0e-5;
    private static final double PIXEL_EPSILON = 1.0e-4;
    private static final double DEGENERATE_AREA_EPSILON = 1.0e-9;
    private static final double EDGE_EPSILON_SCALE = 1.0e-6;

    private McpUvAlphaCoverage() {}

    /** Scope of opaque-pixel accounting relative to the bound texture raster. */
    public enum CoverageScope {
        /** Full model image bounds. */
        MODEL_IMAGE_FULL,
        /** Padded UV bounding box inside a shared texture atlas. */
        ATLAS_UV_BOUNDS
    }

    /** Execution outcome of one UV Alpha coverage analysis. */
    public enum Status {
        /** Completed within the pixel-cell test budget. */
        ANALYZED,
        /** Texture pixels were unavailable from the host. */
        TEXTURE_UNAVAILABLE,
        /** Pixel-cell test budget was exhausted before completing all triangles. */
        BUDGET_EXCEEDED
    }

    /**
     * Validated thresholds controlling alpha binarization and coverage findings.
     *
     * @param alphaThreshold minimum alpha value (1..255) treated as opaque
     * @param maximumUncoveredOpaqueFraction maximum allowed uncovered opaque pixel fraction
     * @param maximumTransparentCoverageFraction maximum allowed transparent covered pixel fraction
     */
    public record Thresholds(
            int alphaThreshold, double maximumUncoveredOpaqueFraction, double maximumTransparentCoverageFraction) {

        /**
         * Validates threshold ranges.
         *
         * @param alphaThreshold minimum alpha value (1..255) treated as opaque
         * @param maximumUncoveredOpaqueFraction maximum allowed uncovered opaque pixel fraction
         * @param maximumTransparentCoverageFraction maximum allowed transparent covered pixel fraction
         */
        public Thresholds {
            if (alphaThreshold < 1
                    || alphaThreshold > 255
                    || !Double.isFinite(maximumUncoveredOpaqueFraction)
                    || maximumUncoveredOpaqueFraction < 0.0
                    || maximumUncoveredOpaqueFraction > 1.0
                    || !Double.isFinite(maximumTransparentCoverageFraction)
                    || maximumTransparentCoverageFraction < 0.0
                    || maximumTransparentCoverageFraction > 1.0) {
                throw new IllegalArgumentException("Invalid texture coverage thresholds");
            }
        }

        /**
         * Returns the default UV alpha coverage thresholds.
         *
         * @return default thresholds
         */
        public static Thresholds defaults() {
            return new Thresholds(
                    DEFAULT_ALPHA_THRESHOLD,
                    DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION,
                    DEFAULT_MAX_TRANSPARENT_COVERAGE_FRACTION);
        }

        /**
         * Parses optional threshold overrides from a JSON object map.
         *
         * @param raw raw threshold map, or {@code null} for defaults
         * @return validated thresholds
         */
        public static Thresholds parse(final Object raw) {
            if (raw == null) {
                return defaults();
            }
            final Map<String, Object> fields = McpDomainSupport.requireObject(
                    raw,
                    "textureCoverageThresholds",
                    Set.of("alphaThreshold", "maximumUncoveredOpaqueFraction", "maximumTransparentCoverageFraction"));
            final int alpha = fields.containsKey("alphaThreshold")
                    ? McpDomainSupport.integer(fields.get("alphaThreshold"))
                    : DEFAULT_ALPHA_THRESHOLD;
            final double maxUncovered = fields.containsKey("maximumUncoveredOpaqueFraction")
                    ? McpDomainSupport.number(fields.get("maximumUncoveredOpaqueFraction"))
                    : DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION;
            final double maxTransparent = fields.containsKey("maximumTransparentCoverageFraction")
                    ? McpDomainSupport.number(fields.get("maximumTransparentCoverageFraction"))
                    : DEFAULT_MAX_TRANSPARENT_COVERAGE_FRACTION;
            return new Thresholds(alpha, maxUncovered, maxTransparent);
        }
    }

    /**
     * Deterministic UV Alpha coverage metrics and structured findings.
     *
     * @param status analysis execution status
     * @param coverageScope opaque-pixel accounting scope
     * @param alphaThreshold alpha binarization threshold used
     * @param pixelStep downsampling stride in pixels
     * @param sampledPixels total sampled grid cells
     * @param coveredPixels sampled cells covered by UV triangles
     * @param transparentCoveredPixels covered cells below alpha threshold
     * @param opaquePixels sampled cells at or above alpha threshold
     * @param uncoveredOpaquePixels opaque cells not covered by UV triangles
     * @param transparentCoverageFraction ratio of transparent covered cells to covered cells
     * @param uncoveredOpaqueFraction ratio of uncovered opaque cells to opaque cells
     * @param outOfBoundsTriangles number of triangles with out-of-bounds UVs
     * @param scanlinesTested total scanlines rasterized
     * @param pixelCellsTested total pixel cells tested
     * @param findings retained finding maps
     * @param findingCount total finding count before truncation
     * @param findingsTruncated whether findings were truncated at {@code maxFindings}
     */
    public record Report(
            Status status,
            CoverageScope coverageScope,
            int alphaThreshold,
            int pixelStep,
            int sampledPixels,
            int coveredPixels,
            int transparentCoveredPixels,
            int opaquePixels,
            int uncoveredOpaquePixels,
            double transparentCoverageFraction,
            double uncoveredOpaqueFraction,
            int outOfBoundsTriangles,
            long scanlinesTested,
            long pixelCellsTested,
            List<Map<String, Object>> findings,
            int findingCount,
            boolean findingsTruncated) {

        /**
         * Returns whether analysis stopped due to pixel-cell budget exhaustion.
         *
         * @return {@code true} when {@link Status#BUDGET_EXCEEDED}
         */
        public boolean budgetExceeded() {
            return status == Status.BUDGET_EXCEEDED;
        }

        /**
         * Returns whether texture pixels were unavailable.
         *
         * @return {@code true} when {@link Status#TEXTURE_UNAVAILABLE}
         */
        public boolean textureUnavailable() {
            return status == Status.TEXTURE_UNAVAILABLE;
        }

        /**
         * Serializes coverage metrics into a schema-compliant summary map.
         *
         * @return unmodifiable summary map
         */
        public Map<String, Object> toSummaryMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", status.name());
            out.put("coverageScope", coverageScope.name());
            out.put("alphaThreshold", alphaThreshold);
            out.put("pixelStep", pixelStep);
            out.put("sampledPixels", sampledPixels);
            out.put("coveredPixels", coveredPixels);
            out.put("transparentCoveredPixels", transparentCoveredPixels);
            out.put("opaquePixels", opaquePixels);
            out.put("uncoveredOpaquePixels", uncoveredOpaquePixels);
            out.put("transparentCoverageFraction", transparentCoverageFraction);
            out.put("uncoveredOpaqueFraction", uncoveredOpaqueFraction);
            out.put("outOfBoundsTriangles", outOfBoundsTriangles);
            out.put("scanlinesTested", scanlinesTested);
            out.put("pixelCellsTested", pixelCellsTested);
            return Collections.unmodifiableMap(out);
        }
    }

    static CoverageScope resolveScope(final Optional<ArtMeshTextureInput> textureInput) {
        if (textureInput != null
                && textureInput.isPresent()
                && textureInput.orElseThrow().kind() == ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION) {
            return CoverageScope.ATLAS_UV_BOUNDS;
        }
        return CoverageScope.MODEL_IMAGE_FULL;
    }

    static Report unavailable(final Optional<ArtMeshTextureInput> textureInput, final Thresholds thresholds) {
        Objects.requireNonNull(thresholds, "thresholds");
        return new Report(
                Status.TEXTURE_UNAVAILABLE,
                resolveScope(textureInput),
                thresholds.alphaThreshold(),
                1,
                0,
                0,
                0,
                0,
                0,
                0.0,
                0.0,
                0,
                0L,
                0L,
                List.of(),
                0,
                false);
    }

    /**
     * Analyzes UV alpha coverage for {@code geometry} using the default pixel-cell test budget.
     *
     * @param geometry source ArtMesh geometry
     * @param maybePixels optional texture pixels
     * @param textureInput optional texture input metadata
     * @param thresholds coverage thresholds
     * @param maxFindings maximum retained findings
     * @return deterministic coverage report
     */
    public static Report analyze(
            final ArtMeshGeometry geometry,
            final Optional<TexturePixels> maybePixels,
            final Optional<ArtMeshTextureInput> textureInput,
            final Thresholds thresholds,
            final int maxFindings) {
        return analyze(geometry, maybePixels, textureInput, thresholds, maxFindings, DEFAULT_PIXEL_TEST_BUDGET);
    }

    /**
     * Analyzes UV alpha coverage for {@code geometry} under an explicit pixel-cell test budget.
     *
     * @param geometry source ArtMesh geometry
     * @param maybePixels optional texture pixels
     * @param textureInput optional texture input metadata
     * @param thresholds coverage thresholds
     * @param maxFindings maximum retained findings
     * @param pixelTestBudget maximum pixel cells to test
     * @return deterministic coverage report
     */
    public static Report analyze(
            final ArtMeshGeometry geometry,
            final Optional<TexturePixels> maybePixels,
            final Optional<ArtMeshTextureInput> textureInput,
            final Thresholds thresholds,
            final int maxFindings,
            final long pixelTestBudget) {
        Objects.requireNonNull(geometry, "geometry");
        return analyze(
                geometry.uvs(),
                geometry.triangleIndices(),
                maybePixels,
                textureInput,
                thresholds,
                maxFindings,
                pixelTestBudget);
    }

    static Report analyze(
            final List<Point2> uvs,
            final List<Integer> indices,
            final Optional<TexturePixels> maybePixels,
            final Optional<ArtMeshTextureInput> textureInput,
            final Thresholds thresholds,
            final int maxFindings,
            final long pixelTestBudget) {
        Objects.requireNonNull(uvs, "uvs");
        Objects.requireNonNull(indices, "indices");
        Objects.requireNonNull(thresholds, "thresholds");
        if (maxFindings < 0) {
            throw new IllegalArgumentException("maxFindings must be non-negative");
        }
        if (pixelTestBudget < 0L) {
            throw new IllegalArgumentException("pixelTestBudget must be non-negative");
        }
        if (maybePixels == null || maybePixels.isEmpty()) {
            return unavailable(textureInput, thresholds);
        }
        final TexturePixels pixels = maybePixels.orElseThrow();
        final CoverageScope scope = resolveScope(textureInput);
        final int vertexCount = uvs.size();
        final int triangleCount = indices.size() / 3;
        final int width = pixels.width();
        final int height = pixels.height();

        final double[] px = new double[vertexCount];
        final double[] py = new double[vertexCount];
        final boolean[] vertexFinite = new boolean[vertexCount];
        final boolean[] vertexOob = new boolean[vertexCount];
        final double[] vertexExcursion = new double[vertexCount];
        final double[] mapped = new double[2];

        for (int i = 0; i < vertexCount; i++) {
            final Point2 uv = uvs.get(i);
            final double u = uv.x();
            final double v = uv.y();
            if (!Double.isFinite(u) || !Double.isFinite(v)) {
                vertexFinite[i] = false;
                vertexOob[i] = true;
                vertexExcursion[i] = Double.NaN;
                continue;
            }
            pixels.uvToPixel(u, v, mapped);
            if (!Double.isFinite(mapped[0]) || !Double.isFinite(mapped[1])) {
                vertexFinite[i] = false;
                vertexOob[i] = true;
                vertexExcursion[i] = Double.NaN;
                continue;
            }
            px[i] = mapped[0];
            py[i] = mapped[1];
            vertexFinite[i] = true;

            final double uvDist = Math.max(
                    Math.max(0.0, -u),
                    Math.max(Math.max(0.0, u - 1.0), Math.max(Math.max(0.0, -v), Math.max(0.0, v - 1.0))));
            final double pxDist = Math.max(
                    Math.max(0.0, -mapped[0]),
                    Math.max(
                            Math.max(0.0, mapped[0] - width),
                            Math.max(Math.max(0.0, -mapped[1]), Math.max(0.0, mapped[1] - height))));
            if (uvDist > UV_EPSILON || pxDist > PIXEL_EPSILON) {
                vertexOob[i] = true;
                vertexExcursion[i] = uvDist > UV_EPSILON ? uvDist : pxDist / Math.max(1.0, Math.max(width, height));
            }
        }

        final List<Map<String, Object>> findings = new ArrayList<>();
        int findingCount = 0;
        int outOfBoundsTriangles = 0;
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
            if (vertexOob[i0] || vertexOob[i1] || vertexOob[i2]) {
                outOfBoundsTriangles++;
                final Double observed =
                        maxFiniteExcursion(vertexExcursion[i0], vertexExcursion[i1], vertexExcursion[i2]);
                findingCount++;
                if (findings.size() < maxFindings) {
                    findings.add(findingRow("UV_OUT_OF_BOUNDS", t, List.of(i0, i1, i2), observed, 0.0));
                }
            }
        }

        final int roiX0;
        final int roiY0;
        final int roiX1;
        final int roiY1;
        if (scope == CoverageScope.ATLAS_UV_BOUNDS) {
            final int[] roi = computeAtlasRoi(vertexFinite, px, py, indices, width, height);
            if (roi == null) {
                return new Report(
                        Status.ANALYZED,
                        scope,
                        thresholds.alphaThreshold(),
                        1,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0.0,
                        0.0,
                        outOfBoundsTriangles,
                        0L,
                        0L,
                        List.copyOf(findings),
                        findingCount,
                        findings.size() < findingCount);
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
        final int alphaThreshold = thresholds.alphaThreshold();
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

        final double transparentCoverageFraction =
                coveredPixels == 0 ? 0.0 : (double) transparentCoveredPixels / coveredPixels;
        final double uncoveredOpaqueFraction = opaquePixels == 0 ? 0.0 : (double) uncoveredOpaquePixels / opaquePixels;

        if (!budgetExceeded) {
            if (uncoveredOpaqueFraction > thresholds.maximumUncoveredOpaqueFraction()) {
                findingCount++;
                if (findings.size() < maxFindings) {
                    findings.add(findingRow(
                            "UNCOVERED_OPAQUE_PIXELS",
                            null,
                            List.of(),
                            uncoveredOpaqueFraction,
                            thresholds.maximumUncoveredOpaqueFraction()));
                }
            }
            if (transparentCoverageFraction > thresholds.maximumTransparentCoverageFraction()) {
                findingCount++;
                if (findings.size() < maxFindings) {
                    findings.add(findingRow(
                            "EXCESSIVE_TRANSPARENT_COVERAGE",
                            null,
                            List.of(),
                            transparentCoverageFraction,
                            thresholds.maximumTransparentCoverageFraction()));
                }
            }
        }

        return new Report(
                budgetExceeded ? Status.BUDGET_EXCEEDED : Status.ANALYZED,
                scope,
                alphaThreshold,
                pixelStep,
                sampledPixels,
                coveredPixels,
                transparentCoveredPixels,
                opaquePixels,
                uncoveredOpaquePixels,
                transparentCoverageFraction,
                uncoveredOpaqueFraction,
                outOfBoundsTriangles,
                scanlinesTested,
                pixelCellsTested,
                List.copyOf(findings),
                findingCount,
                findings.size() < findingCount);
    }

    /**
     * Returns the JSON schema for optional {@code textureCoverageThresholds} input.
     *
     * @return schema map
     */
    public static Map<String, Object> thresholdsSchema() {
        return object(
                properties(
                        entry("alphaThreshold", integer(1, 255)),
                        entry("maximumUncoveredOpaqueFraction", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                        entry(
                                "maximumTransparentCoverageFraction",
                                Map.of("type", "number", "minimum", 0, "maximum", 1))),
                List.of());
    }

    /**
     * Returns the JSON schema for the {@code textureCoverage} output summary object.
     *
     * @return schema map
     */
    public static Map<String, Object> summarySchema() {
        return object(properties(
                entry("status", enumSchema(List.of("ANALYZED", "TEXTURE_UNAVAILABLE", "BUDGET_EXCEEDED"))),
                entry("coverageScope", enumSchema(List.of("MODEL_IMAGE_FULL", "ATLAS_UV_BOUNDS"))),
                entry("alphaThreshold", integer(1, 255)),
                entry("pixelStep", Map.of("type", "integer", "minimum", 1)),
                entry("sampledPixels", nonNegativeInteger()),
                entry("coveredPixels", nonNegativeInteger()),
                entry("transparentCoveredPixels", nonNegativeInteger()),
                entry("opaquePixels", nonNegativeInteger()),
                entry("uncoveredOpaquePixels", nonNegativeInteger()),
                entry("transparentCoverageFraction", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                entry("uncoveredOpaqueFraction", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                entry("outOfBoundsTriangles", nonNegativeInteger()),
                entry("scanlinesTested", nonNegativeInteger()),
                entry("pixelCellsTested", nonNegativeInteger())));
    }

    private static boolean isValidVertexIndex(final Integer index, final int vertexCount) {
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
            for (Integer rawIndex : indices) {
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

    private static Double maxFiniteExcursion(final double a, final double b, final double c) {
        double best = -1.0;
        if (Double.isFinite(a)) {
            best = Math.max(best, a);
        }
        if (Double.isFinite(b)) {
            best = Math.max(best, b);
        }
        if (Double.isFinite(c)) {
            best = Math.max(best, c);
        }
        return best < 0.0 ? null : best;
    }

    private static Map<String, Object> findingRow(
            final String code,
            final Integer triangleIndex,
            final List<Integer> indices,
            final Double observed,
            final Double threshold) {
        final Map<String, Object> row = new LinkedHashMap<>();
        row.put("code", code);
        row.put("severity", "WARNING");
        row.put("scope", "uv");
        row.put("formGuid", null);
        row.put("triangleIndex", triangleIndex);
        row.put("relatedTriangleIndex", null);
        row.put("indices", List.copyOf(indices));
        row.put("observed", observed);
        row.put("threshold", threshold);
        return Collections.unmodifiableMap(row);
    }
}
