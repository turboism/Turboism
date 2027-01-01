package dev.turboism.plugin.mcp.geometry.quality;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.psd.UvAlphaCoverageEvaluator;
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

    static final int MAX_GRID_SIDE = UvAlphaCoverageEvaluator.MAX_GRID_SIDE;
    static final int DEFAULT_ALPHA_THRESHOLD = UvAlphaCoverageEvaluator.DEFAULT_ALPHA_THRESHOLD;
    static final double DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION =
            UvAlphaCoverageEvaluator.DEFAULT_MAX_UNCOVERED_OPAQUE_FRACTION;
    static final double DEFAULT_MAX_TRANSPARENT_COVERAGE_FRACTION = 0.35;
    /** Default pixel-cell test budget per UV alpha coverage request. */
    public static final long DEFAULT_PIXEL_TEST_BUDGET = UvAlphaCoverageEvaluator.DEFAULT_PIXEL_TEST_BUDGET;

    private static final double UV_EPSILON = 1.0e-5;
    private static final double PIXEL_EPSILON = 1.0e-4;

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
        return fromEvaluatorScope(UvAlphaCoverageEvaluator.resolveScope(textureInput));
    }

    private static CoverageScope fromEvaluatorScope(final UvAlphaCoverageEvaluator.CoverageScope scope) {
        return scope == UvAlphaCoverageEvaluator.CoverageScope.ATLAS_UV_BOUNDS
                ? CoverageScope.ATLAS_UV_BOUNDS
                : CoverageScope.MODEL_IMAGE_FULL;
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
        final UvAlphaCoverageEvaluator.CoverageScope evaluatorScope =
                UvAlphaCoverageEvaluator.resolveScope(textureInput);
        final CoverageScope scope = fromEvaluatorScope(evaluatorScope);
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
            if (!UvAlphaCoverageEvaluator.isValidVertexIndex(raw0, vertexCount)
                    || !UvAlphaCoverageEvaluator.isValidVertexIndex(raw1, vertexCount)
                    || !UvAlphaCoverageEvaluator.isValidVertexIndex(raw2, vertexCount)) {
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

        final int alphaThreshold = thresholds.alphaThreshold();
        final UvAlphaCoverageEvaluator.RasterMetrics metrics = UvAlphaCoverageEvaluator.evaluateRaster(
                px, py, vertexFinite, indices, pixels, evaluatorScope, alphaThreshold, pixelTestBudget);

        final double transparentCoverageFraction = metrics.coveredPixels() == 0
                ? 0.0
                : (double) metrics.transparentCoveredPixels() / metrics.coveredPixels();
        final double uncoveredOpaqueFraction =
                metrics.opaquePixels() == 0 ? 0.0 : (double) metrics.uncoveredOpaquePixels() / metrics.opaquePixels();

        if (!metrics.budgetExceeded()) {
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
                metrics.budgetExceeded() ? Status.BUDGET_EXCEEDED : Status.ANALYZED,
                scope,
                alphaThreshold,
                metrics.pixelStep(),
                metrics.sampledPixels(),
                metrics.coveredPixels(),
                metrics.transparentCoveredPixels(),
                metrics.opaquePixels(),
                metrics.uncoveredOpaquePixels(),
                transparentCoverageFraction,
                uncoveredOpaqueFraction,
                outOfBoundsTriangles,
                metrics.scanlinesTested(),
                metrics.pixelCellsTested(),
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
