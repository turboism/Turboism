package dev.turboism.plugin.mcp.geometry.quality;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure, raster-free evaluated mesh quality and deformation strain kernel shared by
 * {@link McpMeshRasterizer} strain heatmaps and {@link McpIntervalScanEngine}.
 *
 * <p>Compares evaluated vertex positions against rest positions without allocating any
 * {@link java.awt.image.BufferedImage} or {@link java.awt.Graphics2D} resources.</p>
 */
public final class McpEvaluatedMeshQuality {

    /** Minimum signed double-area magnitude treated as non-degenerate. */
    public static final double MIN_AREA_EPSILON = 1.0e-7;

    /** Log-stretch normalization scale corresponding to a 2x edge elongation or 0.5x compression. */
    public static final double STRAIN_LOG_SCALE = Math.log(2.0);

    /** Normalized strain threshold above which a triangle is counted as high-strain. */
    public static final double HIGH_STRAIN_THRESHOLD = 0.5;

    /** Minimum rest edge length eligible for stretch-ratio evaluation. */
    public static final double MIN_REST_EDGE_EPSILON = 1.0e-5;

    /** Lower floor on evaluated/rest edge length ratio before taking logarithms. */
    public static final double MIN_RATIO_FLOOR = 1.0e-4;

    /** Default edge-stretch ratio threshold above which an evaluated edge is flagged. */
    public static final double DEFAULT_MAX_EDGE_STRETCH = 2.5;

    /** Default evaluated/rest area ratio below which a triangle is counted as degenerate. */
    public static final double DEFAULT_DEGENERATE_AREA_RATIO = 1.0e-5;

    /** Default minimum interior angle warning threshold in degrees. */
    public static final double DEFAULT_MIN_ANGLE_DEGREES = 5.0;

    /** Default equilateral-normalized triangle aspect ratio warning threshold. */
    public static final double DEFAULT_MAX_ASPECT_RATIO = 20.0;

    /** Finite upper cap for triangle aspect ratio when a triangle collapses to near-zero area. */
    public static final double MAX_FINITE_ASPECT_RATIO = 1_000_000.0;

    private static final double EQUILATERAL_DENOMINATOR_FACTOR = 2.0 * Math.sqrt(3.0);
    private static final double FULL_ANGLE_DEGREES = 180.0;

    private McpEvaluatedMeshQuality() {}

    /**
     * Threshold configuration for evaluated mesh quality diagnostics.
     *
     * @param maxEdgeStretch maximum acceptable evaluated/rest edge length ratio (> 1.0)
     * @param degenerateAreaRatio evaluated/rest area ratio threshold for degenerate collapse ([0.0, 0.5])
     * @param minAngleDegrees minimum interior angle warning threshold in degrees ([0.0, 60.0])
     * @param maxAspectRatio maximum equilateral-normalized aspect ratio threshold (>= 1.0)
     */
    public record Thresholds(
            double maxEdgeStretch, double degenerateAreaRatio, double minAngleDegrees, double maxAspectRatio) {

        /**
         * Creates validated quality thresholds.
         *
         * @param maxEdgeStretch maximum acceptable evaluated/rest edge length ratio (> 1.0)
         * @param degenerateAreaRatio evaluated/rest area ratio threshold for degenerate collapse ([0.0, 0.5])
         * @param minAngleDegrees minimum interior angle warning threshold in degrees ([0.0, 60.0])
         * @param maxAspectRatio maximum equilateral-normalized aspect ratio threshold (>= 1.0)
         */
        public Thresholds {
            if (!Double.isFinite(maxEdgeStretch) || maxEdgeStretch <= 1.0 || maxEdgeStretch > 1000.0) {
                throw new IllegalArgumentException("maxEdgeStretch must be finite and in (1.0, 1000.0]");
            }
            if (!Double.isFinite(degenerateAreaRatio) || degenerateAreaRatio < 0.0 || degenerateAreaRatio > 0.5) {
                throw new IllegalArgumentException("degenerateAreaRatio must be finite and in [0.0, 0.5]");
            }
            if (!Double.isFinite(minAngleDegrees) || minAngleDegrees < 0.0 || minAngleDegrees > 60.0) {
                throw new IllegalArgumentException("minAngleDegrees must be finite and in [0.0, 60.0]");
            }
            if (!Double.isFinite(maxAspectRatio) || maxAspectRatio < 1.0 || maxAspectRatio > 10_000.0) {
                throw new IllegalArgumentException("maxAspectRatio must be finite and in [1.0, 10000.0]");
            }
        }

        /**
         * Returns default evaluated mesh quality thresholds.
         *
         * @return default threshold configuration
         */
        public static Thresholds defaults() {
            return new Thresholds(
                    DEFAULT_MAX_EDGE_STRETCH,
                    DEFAULT_DEGENERATE_AREA_RATIO,
                    DEFAULT_MIN_ANGLE_DEGREES,
                    DEFAULT_MAX_ASPECT_RATIO);
        }
    }

    /**
     * Per-triangle evaluated quality and strain metrics.
     *
     * @param triangleIndex 0-based triangle index in the mesh index buffer
     * @param i0 first vertex index
     * @param i1 second vertex index
     * @param i2 third vertex index
     * @param inverted whether the evaluated triangle reversed winding relative to rest pose
     * @param degenerate whether the evaluated triangle collapsed to near-zero area
     * @param strain normalized deformation strain in {@code [0.0, 1.0]}
     * @param maxEdgeStretch maximum evaluated/rest edge length ratio across valid edges
     * @param minAngleDegrees minimum interior angle in degrees
     * @param aspectRatio equilateral-normalized triangle aspect ratio
     */
    public record TriangleMetrics(
            int triangleIndex,
            int i0,
            int i1,
            int i2,
            boolean inverted,
            boolean degenerate,
            double strain,
            double maxEdgeStretch,
            double minAngleDegrees,
            double aspectRatio) {}

    /** Callback invoked for each evaluated triangle (used by rasterizer heatmaps without extra allocation). */
    @FunctionalInterface
    public interface TriangleConsumer {
        /**
         * Receives metrics for one evaluated triangle.
         *
         * @param triangleIndex 0-based triangle index in the mesh index buffer
         * @param i0 first vertex index
         * @param i1 second vertex index
         * @param i2 third vertex index
         * @param inverted whether the evaluated triangle reversed winding relative to rest pose
         * @param degenerate whether the evaluated triangle collapsed to near-zero area
         * @param strain normalized deformation strain in {@code [0.0, 1.0]}
         * @param maxEdgeStretch maximum evaluated/rest edge length ratio across valid edges
         * @param minAngleDegrees minimum interior angle in degrees
         * @param aspectRatio equilateral-normalized triangle aspect ratio
         */
        void accept(
                int triangleIndex,
                int i0,
                int i1,
                int i2,
                boolean inverted,
                boolean degenerate,
                double strain,
                double maxEdgeStretch,
                double minAngleDegrees,
                double aspectRatio);
    }

    /**
     * Aggregated quality and strain metrics for one evaluated ArtMesh.
     *
     * @param artMeshId ArtMesh identifier
     * @param name ArtMesh display name
     * @param evaluatedTriangleCount number of triangles evaluated
     * @param flippedTriangles count of winding-inverted triangles
     * @param degenerateTriangles count of area-collapsed triangles
     * @param highStrainTriangles count of triangles with strain >= {@link #HIGH_STRAIN_THRESHOLD}
     * @param maxEdgeStretch maximum evaluated/rest edge length ratio across the mesh
     * @param maxStrain maximum normalized strain in {@code [0.0, 1.0]}
     * @param strainSum sum of normalized triangle strains for exact cross-mesh averaging
     * @param meanStrain mean normalized strain in {@code [0.0, 1.0]}
     * @param minAngleDegrees minimum interior angle in degrees across evaluated triangles
     * @param maxAspectRatio maximum finite equilateral-normalized aspect ratio
     * @param worstTriangleIndices bounded list of worst triangle indices ranked by severity
     */
    public record MeshQualityReport(
            String artMeshId,
            String name,
            int evaluatedTriangleCount,
            int flippedTriangles,
            int degenerateTriangles,
            int highStrainTriangles,
            double maxEdgeStretch,
            double maxStrain,
            double strainSum,
            double meanStrain,
            double minAngleDegrees,
            double maxAspectRatio,
            List<Integer> worstTriangleIndices) {

        /**
         * Creates an immutable mesh quality report.
         *
         * @param artMeshId ArtMesh identifier
         * @param name ArtMesh display name
         * @param evaluatedTriangleCount number of triangles evaluated
         * @param flippedTriangles count of winding-inverted triangles
         * @param degenerateTriangles count of area-collapsed triangles
         * @param highStrainTriangles count of triangles with strain >= {@link #HIGH_STRAIN_THRESHOLD}
         * @param maxEdgeStretch maximum evaluated/rest edge length ratio across the mesh
         * @param maxStrain maximum normalized strain in {@code [0.0, 1.0]}
         * @param strainSum sum of normalized triangle strains for exact cross-mesh averaging
         * @param meanStrain mean normalized strain in {@code [0.0, 1.0]}
         * @param minAngleDegrees minimum interior angle in degrees across evaluated triangles
         * @param maxAspectRatio maximum finite equilateral-normalized aspect ratio
         * @param worstTriangleIndices bounded list of worst triangle indices ranked by severity
         */
        public MeshQualityReport {
            worstTriangleIndices = worstTriangleIndices == null ? List.of() : List.copyOf(worstTriangleIndices);
        }

        /**
         * Reports whether this mesh exhibits any threshold-exceeding geometric distortion.
         *
         * @param thresholds quality thresholds to test against
         * @return {@code true} if any triangle is flipped, degenerate, exceeds {@code maxEdgeStretch},
         *         falls below {@code minAngleDegrees}, or exceeds {@code maxAspectRatio}
         */
        public boolean hasProblem(final Thresholds thresholds) {
            if (evaluatedTriangleCount <= 0) {
                return false;
            }
            return flippedTriangles > 0
                    || degenerateTriangles > 0
                    || maxEdgeStretch > thresholds.maxEdgeStretch()
                    || (thresholds.minAngleDegrees() > 0.0 && minAngleDegrees < thresholds.minAngleDegrees())
                    || maxAspectRatio > thresholds.maxAspectRatio();
        }

        /**
         * Converts this mesh quality report to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("artMeshId", artMeshId);
            out.put("name", name);
            out.put("evaluatedTriangles", evaluatedTriangleCount);
            out.put("flippedTriangles", flippedTriangles);
            out.put("degenerateTriangles", degenerateTriangles);
            out.put("highStrainTriangles", highStrainTriangles);
            out.put("maxEdgeStretch", maxEdgeStretch);
            out.put("maxStrain", maxStrain);
            out.put("minAngleDegrees", minAngleDegrees);
            out.put("maxAspectRatio", maxAspectRatio);
            out.put("worstTriangleIndices", worstTriangleIndices);
            return Map.copyOf(out);
        }
    }

    /**
     * Evaluates geometric quality and deformation strain for one ArtMesh without rasterization.
     *
     * @param artMeshId ArtMesh identifier
     * @param name ArtMesh display name
     * @param evalPos flat evaluated vertex positions {@code [x0, y0, ...]}
     * @param restPos flat rest-pose vertex positions {@code [x0, y0, ...]}
     * @param indices triangle index buffer (3 vertex indices per triangle)
     * @param thresholds quality thresholds (defaults applied when {@code null})
     * @param maxWorstTriangles maximum number of worst triangle indices to retain ({@code >= 0})
     * @param consumer optional per-triangle callback, or {@code null}
     * @return aggregated quality report for this mesh
     */
    public static MeshQualityReport evaluateMesh(
            final String artMeshId,
            final String name,
            final float[] evalPos,
            final float[] restPos,
            final int[] indices,
            final Thresholds thresholds,
            final int maxWorstTriangles,
            final TriangleConsumer consumer) {
        final Thresholds effective = thresholds == null ? Thresholds.defaults() : thresholds;
        if (evalPos == null
                || restPos == null
                || indices == null
                || restPos.length != evalPos.length
                || evalPos.length < 6
                || indices.length < 3) {
            return new MeshQualityReport(
                    artMeshId, name, 0, 0, 0, 0, 1.0, 0.0, 0.0, 0.0, FULL_ANGLE_DEGREES, 1.0, List.of());
        }
        final int vertexCount = evalPos.length / 2;
        double maxStrain = 0.0;
        double strainSum = 0.0;
        double maxEdgeStretch = 0.0;
        double minAngleDegrees = FULL_ANGLE_DEGREES;
        double maxAspectRatio = 1.0;
        int evaluatedCount = 0;
        int highStrainCount = 0;
        int flippedCount = 0;
        int degenerateCount = 0;
        final List<RankedTriangle> ranked = maxWorstTriangles > 0 ? new ArrayList<>() : null;

        for (int t = 0, triIndex = 0; t + 2 < indices.length; t += 3, triIndex++) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final double rx0 = restPos[i0 * 2];
            final double ry0 = restPos[i0 * 2 + 1];
            final double rx1 = restPos[i1 * 2];
            final double ry1 = restPos[i1 * 2 + 1];
            final double rx2 = restPos[i2 * 2];
            final double ry2 = restPos[i2 * 2 + 1];
            final double ex0 = evalPos[i0 * 2];
            final double ey0 = evalPos[i0 * 2 + 1];
            final double ex1 = evalPos[i1 * 2];
            final double ey1 = evalPos[i1 * 2 + 1];
            final double ex2 = evalPos[i2 * 2];
            final double ey2 = evalPos[i2 * 2 + 1];

            final double restArea = signedDoubleArea(rx0, ry0, rx1, ry1, rx2, ry2);
            final double evalArea = signedDoubleArea(ex0, ey0, ex1, ey1, ex2, ey2);
            if (!Double.isFinite(restArea) || !Double.isFinite(evalArea)) {
                continue;
            }
            final double absRestArea = Math.abs(restArea);
            final double absEvalArea = Math.abs(evalArea);

            final boolean inverted = absRestArea > MIN_AREA_EPSILON
                    && ((restArea > 0.0 && evalArea < -MIN_AREA_EPSILON)
                            || (restArea < 0.0 && evalArea > MIN_AREA_EPSILON));
            final double degenerateLimit = Math.max(MIN_AREA_EPSILON, effective.degenerateAreaRatio() * absRestArea);
            final boolean degenerate = !inverted && absRestArea > MIN_AREA_EPSILON && absEvalArea <= degenerateLimit;

            final double r01 = Math.hypot(rx1 - rx0, ry1 - ry0);
            final double r12 = Math.hypot(rx2 - rx1, ry2 - ry1);
            final double r20 = Math.hypot(rx0 - rx2, ry0 - ry2);
            final double e01 = Math.hypot(ex1 - ex0, ey1 - ey0);
            final double e12 = Math.hypot(ex2 - ex1, ey2 - ey1);
            final double e20 = Math.hypot(ex0 - ex2, ey0 - ey2);

            final double stretch01 = edgeStretchRatio(r01, e01);
            final double stretch12 = edgeStretchRatio(r12, e12);
            final double stretch20 = edgeStretchRatio(r20, e20);
            final double triMaxStretch = Math.max(stretch01, Math.max(stretch12, stretch20));

            final double strain;
            if (inverted) {
                strain = 1.0;
                flippedCount++;
            } else {
                final double s01 = edgeLogStretch(r01, e01);
                final double s12 = edgeLogStretch(r12, e12);
                final double s20 = edgeLogStretch(r20, e20);
                strain = clamp01(Math.max(s01, Math.max(s12, s20)) / STRAIN_LOG_SCALE);
            }
            if (degenerate) {
                degenerateCount++;
            }

            final double triMinAngle = minTriangleAngleDegrees(ex0, ey0, ex1, ey1, ex2, ey2, e01, e12, e20);
            final double triAspect = triangleAspectRatio(e01, e12, e20, absEvalArea);

            evaluatedCount++;
            strainSum += strain;
            if (strain > maxStrain) {
                maxStrain = strain;
            }
            if (strain >= HIGH_STRAIN_THRESHOLD) {
                highStrainCount++;
            }
            if (triMaxStretch > maxEdgeStretch) {
                maxEdgeStretch = triMaxStretch;
            }
            if (triMinAngle < minAngleDegrees) {
                minAngleDegrees = triMinAngle;
            }
            if (triAspect > maxAspectRatio) {
                maxAspectRatio = triAspect;
            }
            final boolean poorAngle = effective.minAngleDegrees() > 0.0 && triMinAngle < effective.minAngleDegrees();
            final boolean poorAspect = triAspect > effective.maxAspectRatio();
            if (ranked != null
                    && (inverted
                            || degenerate
                            || triMaxStretch > effective.maxEdgeStretch()
                            || poorAngle
                            || poorAspect
                            || strain >= HIGH_STRAIN_THRESHOLD)) {
                final double anglePenalty =
                        poorAngle ? Math.min(50.0, effective.minAngleDegrees() / Math.max(0.1, triMinAngle)) : 0.0;
                final double aspectPenalty = poorAspect ? Math.min(50.0, triAspect / effective.maxAspectRatio()) : 0.0;
                final double rankScore = (inverted ? 1000.0 : 0.0)
                        + (degenerate ? 500.0 : 0.0)
                        + Math.min(200.0, triMaxStretch * 10.0)
                        + strain
                        + anglePenalty
                        + aspectPenalty;
                ranked.add(new RankedTriangle(triIndex, rankScore));
            }
            if (consumer != null) {
                consumer.accept(
                        triIndex, i0, i1, i2, inverted, degenerate, strain, triMaxStretch, triMinAngle, triAspect);
            }
        }

        final double meanStrain = evaluatedCount > 0 ? strainSum / evaluatedCount : 0.0;
        final double effectiveMinAngle = evaluatedCount > 0 ? minAngleDegrees : FULL_ANGLE_DEGREES;
        final double effectiveMaxStretch = evaluatedCount > 0 ? maxEdgeStretch : 1.0;
        final List<Integer> worstIndices;
        if (ranked == null || ranked.isEmpty()) {
            worstIndices = List.of();
        } else {
            ranked.sort(Comparator.comparingDouble(RankedTriangle::score)
                    .reversed()
                    .thenComparingInt(RankedTriangle::triangleIndex));
            final int limit = Math.min(maxWorstTriangles, ranked.size());
            final List<Integer> top = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) {
                top.add(ranked.get(i).triangleIndex());
            }
            worstIndices = List.copyOf(top);
        }
        return new MeshQualityReport(
                artMeshId,
                name,
                evaluatedCount,
                flippedCount,
                degenerateCount,
                highStrainCount,
                effectiveMaxStretch,
                maxStrain,
                strainSum,
                meanStrain,
                effectiveMinAngle,
                maxAspectRatio,
                worstIndices);
    }

    /**
     * Computes signed double area {@code (x1 - x0)*(y2 - y0) - (y1 - y0)*(x2 - x0)}.
     *
     * @param x0 first vertex x
     * @param y0 first vertex y
     * @param x1 second vertex x
     * @param y1 second vertex y
     * @param x2 third vertex x
     * @param y2 third vertex y
     * @return signed double area
     */
    public static double signedDoubleArea(
            final double x0, final double y0, final double x1, final double y1, final double x2, final double y2) {
        return (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
    }

    /**
     * Computes absolute log-stretch {@code |ln(max(1e-4, evalLen / restLen))|} for one edge.
     *
     * @param restLen rest edge length
     * @param evalLen evaluated edge length
     * @return absolute log-stretch, or {@code 0.0} when {@code restLen < MIN_REST_EDGE_EPSILON}
     */
    public static double edgeLogStretch(final double restLen, final double evalLen) {
        if (restLen < MIN_REST_EDGE_EPSILON) {
            return 0.0;
        }
        final double ratio = Math.max(MIN_RATIO_FLOOR, evalLen / restLen);
        return Math.abs(Math.log(ratio));
    }

    private static double edgeStretchRatio(final double restLen, final double evalLen) {
        if (restLen < MIN_REST_EDGE_EPSILON) {
            return 1.0;
        }
        final double ratio = evalLen / restLen;
        return Double.isFinite(ratio) ? ratio : MAX_FINITE_ASPECT_RATIO;
    }

    private static double minTriangleAngleDegrees(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double e01,
            final double e12,
            final double e20) {
        if (e01 <= MIN_REST_EDGE_EPSILON || e12 <= MIN_REST_EDGE_EPSILON || e20 <= MIN_REST_EDGE_EPSILON) {
            return 0.0;
        }
        final double a0 = vertexAngleDegrees(x1 - x0, y1 - y0, x2 - x0, y2 - y0, e01, e20);
        final double a1 = vertexAngleDegrees(x0 - x1, y0 - y1, x2 - x1, y2 - y1, e01, e12);
        final double a2 = vertexAngleDegrees(x0 - x2, y0 - y2, x1 - x2, y1 - y2, e20, e12);
        return Math.min(a0, Math.min(a1, a2));
    }

    private static double vertexAngleDegrees(
            final double ux, final double uy, final double vx, final double vy, final double lenU, final double lenV) {
        final double cos = Math.max(-1.0, Math.min(1.0, (ux * vx + uy * vy) / (lenU * lenV)));
        return Math.toDegrees(Math.acos(cos));
    }

    private static double triangleAspectRatio(
            final double e01, final double e12, final double e20, final double absDoubleArea) {
        if (absDoubleArea <= MIN_AREA_EPSILON) {
            return MAX_FINITE_ASPECT_RATIO;
        }
        final double sumSq = e01 * e01 + e12 * e12 + e20 * e20;
        final double ratio = sumSq / (EQUILATERAL_DENOMINATOR_FACTOR * absDoubleArea);
        if (!Double.isFinite(ratio)) {
            return MAX_FINITE_ASPECT_RATIO;
        }
        return Math.max(1.0, Math.min(MAX_FINITE_ASPECT_RATIO, ratio));
    }

    private static double clamp01(final double value) {
        if (value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    private record RankedTriangle(int triangleIndex, double score) {}
}
