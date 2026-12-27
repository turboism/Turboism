package dev.turboism.plugin.declarativemesh;

import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable strongly-typed Declarative ArtMesh Topology recipe (Schema v1).
 *
 * <p>Represents topology intent exclusively in Crop UV and intrinsic geometric parameter spaces
 * without raw pixel coordinates or triangle indices.
 *
 * @param schemaVersion recipe schema version (must equal {@link #SCHEMA_VERSION_V1})
 * @param topology active declarative topology primitive
 * @param outerMarginPx anti-clipping outward margin in pixels
 * @param alphaThreshold minimum alpha value in {@code [1, 255]} considered opaque
 * @param maxVertices maximum allowed vertex count for the solved mesh
 * @param concentricRadial parameters for {@link TopologyPrimitive#CONCENTRIC_RADIAL}, defaulted when active and {@code null}
 * @param medialAxisStrip parameters for {@link TopologyPrimitive#MEDIAL_AXIS_STRIP}, defaulted when active and {@code null}
 * @param contourOffsetGrid parameters for {@link TopologyPrimitive#CONTOUR_OFFSET_GRID}, defaulted when active and {@code null}
 * @param featureAnchoredPatch parameters for {@link TopologyPrimitive#FEATURE_ANCHORED_PATCH}, defaulted when active and {@code null}
 */
public record DeclarativeMeshRecipe(
        int schemaVersion,
        TopologyPrimitive topology,
        double outerMarginPx,
        int alphaThreshold,
        int maxVertices,
        ConcentricRadialSpec concentricRadial,
        MedialAxisStripSpec medialAxisStrip,
        ContourOffsetGridSpec contourOffsetGrid,
        FeatureAnchoredPatchSpec featureAnchoredPatch) {

    /** Supported declarative topology schema version. */
    public static final int SCHEMA_VERSION_V1 = 1;

    /** Default outward anti-clipping margin in pixels. */
    public static final double DEFAULT_OUTER_MARGIN_PX = 2.0;

    /** Minimum allowed outward margin in pixels. */
    public static final double MIN_OUTER_MARGIN_PX = 0.0;

    /** Maximum allowed outward margin in pixels. */
    public static final double MAX_OUTER_MARGIN_PX = 32.0;

    /** Default alpha threshold separating visible artwork from transparent background. */
    public static final int DEFAULT_ALPHA_THRESHOLD = 16;

    /** Minimum alpha threshold. */
    public static final int MIN_ALPHA_THRESHOLD = 1;

    /** Maximum alpha threshold. */
    public static final int MAX_ALPHA_THRESHOLD = 255;

    /** Default maximum vertex budget for generated topology. */
    public static final int DEFAULT_MAX_VERTICES = 2048;

    /** Minimum vertex budget. */
    public static final int MIN_MAX_VERTICES = 3;

    /** Maximum vertex budget aligned with MCP ArtMesh limits. */
    public static final int MAX_MAX_VERTICES = 4096;

    private static final String KEY_SCHEMA_VERSION = "schema_version";
    private static final String KEY_TOPOLOGY = "topology";
    private static final String KEY_OUTER_MARGIN_PX = "outer_margin_px";
    private static final String KEY_ALPHA_THRESHOLD = "alpha_threshold";
    private static final String KEY_MAX_VERTICES = "max_vertices";
    private static final String KEY_CONCENTRIC_RADIAL = "concentric_radial";
    private static final String KEY_MEDIAL_AXIS_STRIP = "medial_axis_strip";
    private static final String KEY_CONTOUR_OFFSET_GRID = "contour_offset_grid";
    private static final String KEY_FEATURE_ANCHORED_PATCH = "feature_anchored_patch";

    private static final Set<String> TOP_LEVEL_KEYS = Set.of(
            KEY_SCHEMA_VERSION,
            KEY_TOPOLOGY,
            KEY_OUTER_MARGIN_PX,
            KEY_ALPHA_THRESHOLD,
            KEY_MAX_VERTICES,
            KEY_CONCENTRIC_RADIAL,
            KEY_MEDIAL_AXIS_STRIP,
            KEY_CONTOUR_OFFSET_GRID,
            KEY_FEATURE_ANCHORED_PATCH);

    /**
     * Validates cross-field recipe invariants and active primitive specification presence.
     *
     * @param schemaVersion recipe schema version (must equal {@link #SCHEMA_VERSION_V1})
     * @param topology active declarative topology primitive
     * @param outerMarginPx anti-clipping outward margin in pixels
     * @param alphaThreshold minimum alpha value in {@code [1, 255]} considered opaque
     * @param maxVertices maximum allowed vertex count for the solved mesh
     * @param concentricRadial parameters for {@link TopologyPrimitive#CONCENTRIC_RADIAL}
     * @param medialAxisStrip parameters for {@link TopologyPrimitive#MEDIAL_AXIS_STRIP}
     * @param contourOffsetGrid parameters for {@link TopologyPrimitive#CONTOUR_OFFSET_GRID}
     * @param featureAnchoredPatch parameters for {@link TopologyPrimitive#FEATURE_ANCHORED_PATCH}
     */
    public DeclarativeMeshRecipe {
        if (schemaVersion != SCHEMA_VERSION_V1) {
            throw new IllegalArgumentException("schema_version must be " + SCHEMA_VERSION_V1);
        }
        topology = Objects.requireNonNull(topology, "topology");
        requireFiniteRange(outerMarginPx, MIN_OUTER_MARGIN_PX, MAX_OUTER_MARGIN_PX, KEY_OUTER_MARGIN_PX);
        if (alphaThreshold < MIN_ALPHA_THRESHOLD || alphaThreshold > MAX_ALPHA_THRESHOLD) {
            throw new IllegalArgumentException(
                    KEY_ALPHA_THRESHOLD + " must be in [" + MIN_ALPHA_THRESHOLD + ", " + MAX_ALPHA_THRESHOLD + "]");
        }
        if (maxVertices < MIN_MAX_VERTICES || maxVertices > MAX_MAX_VERTICES) {
            throw new IllegalArgumentException(
                    KEY_MAX_VERTICES + " must be in [" + MIN_MAX_VERTICES + ", " + MAX_MAX_VERTICES + "]");
        }
        switch (topology) {
            case CONCENTRIC_RADIAL -> {
                if (concentricRadial == null) {
                    concentricRadial = ConcentricRadialSpec.defaults();
                }
            }
            case MEDIAL_AXIS_STRIP -> {
                if (medialAxisStrip == null) {
                    medialAxisStrip = MedialAxisStripSpec.defaults();
                }
            }
            case CONTOUR_OFFSET_GRID -> {
                if (contourOffsetGrid == null) {
                    contourOffsetGrid = ContourOffsetGridSpec.defaults();
                }
            }
            case FEATURE_ANCHORED_PATCH -> {
                if (featureAnchoredPatch == null) {
                    featureAnchoredPatch = FeatureAnchoredPatchSpec.defaults();
                }
            }
        }
    }

    /** Supported v1 declarative topology primitives. */
    public enum TopologyPrimitive {
        /** Polar concentric rings and radial rays suited for round, floral, or star-like parts. */
        CONCENTRIC_RADIAL("concentric_radial"),
        /** Medial-axis centerline strip suited for ribbons, strands, belts, and chains. */
        MEDIAL_AXIS_STRIP("medial_axis_strip"),
        /** Inward-offset contour rings with relaxed interior grid suited for cloth and general silhouettes. */
        CONTOUR_OFFSET_GRID("contour_offset_grid"),
        /** Contour-offset base grid enhanced with local density regions and anchor polylines. */
        FEATURE_ANCHORED_PATCH("feature_anchored_patch");

        private final String wireName;

        TopologyPrimitive(final String wireName) {
            this.wireName = wireName;
        }

        /**
         * Returns the canonical JSON wire token for this topology primitive.
         *
         * @return snake_case JSON wire token
         */
        public String wireName() {
            return wireName;
        }

        /**
         * Resolves a canonical wire token into its enum constant.
         *
         * @param value snake_case JSON wire token
         * @return matching topology primitive constant
         */
        public static TopologyPrimitive fromWireName(final String value) {
            Objects.requireNonNull(value, "topology");
            for (final TopologyPrimitive primitive : values()) {
                if (primitive.wireName.equals(value)) {
                    return primitive;
                }
            }
            throw new IllegalArgumentException("Unsupported topology primitive: " + value);
        }
    }

    /**
     * Normalized point in Level 1 Crop UV space {@code [0, 1]^2}.
     *
     * @param u horizontal normalized crop coordinate in {@code [0, 1]}
     * @param v vertical normalized crop coordinate in {@code [0, 1]}
     */
    public record CropUvPoint(double u, double v) {
        private static final double MIN_UV = 0.0;
        private static final double MAX_UV = 1.0;

        /**
         * Validates finite normalized crop coordinates.
         *
         * @param u horizontal normalized crop coordinate in {@code [0, 1]}
         * @param v vertical normalized crop coordinate in {@code [0, 1]}
         */
        public CropUvPoint {
            requireFiniteRange(u, MIN_UV, MAX_UV, "u");
            requireFiniteRange(v, MIN_UV, MAX_UV, "v");
        }

        /**
         * Converts this point into a JSON-encodable map.
         *
         * @return unmodifiable map containing {@code u} and {@code v}
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("u", u);
            map.put("v", v);
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Parameters for {@link TopologyPrimitive#CONCENTRIC_RADIAL}.
     *
     * @param pivot optional normalized Crop UV center override; {@code null} uses the silhouette interior center
     * @param ringRatios strictly increasing radial ring fractions in {@code (0, 1)}
     * @param raySamples number of polar rays sampled around the contour
     * @param peakProminence relative prominence threshold for radial peak detection
     * @param minPeakSeparationDeg minimum angular separation in degrees between adjacent detected peaks
     * @param angularSegments fallback uniform angular segment count when no sharp peaks are detected
     * @param flankTolerancePx flank polyline simplification tolerance in pixels
     * @param includeCenterVertex whether to emit a center vertex connecting the innermost ring
     */
    public record ConcentricRadialSpec(
            CropUvPoint pivot,
            List<Double> ringRatios,
            int raySamples,
            double peakProminence,
            double minPeakSeparationDeg,
            int angularSegments,
            double flankTolerancePx,
            boolean includeCenterVertex) {

        /** Default concentric ring ratios in intrinsic polar coordinates. */
        public static final List<Double> DEFAULT_RING_RATIOS = List.of(0.30, 0.62, 0.85);

        /** Default ray count for high-density polar contour measurement. */
        public static final int DEFAULT_RAY_SAMPLES = 720;

        /** Minimum ray count for polar contour measurement. */
        public static final int MIN_RAY_SAMPLES = 90;

        /** Maximum ray count for polar contour measurement. */
        public static final int MAX_RAY_SAMPLES = 1440;

        /** Default relative radial peak prominence threshold. */
        public static final double DEFAULT_PEAK_PROMINENCE = 0.06;

        /** Default minimum angular separation between adjacent detected peaks in degrees. */
        public static final double DEFAULT_MIN_PEAK_SEPARATION_DEG = 5.0;

        /** Default angular segment count when the silhouette has no sharp peaks (e.g. iris/circle). */
        public static final int DEFAULT_ANGULAR_SEGMENTS = 24;

        /** Default flank subdivision tolerance in pixels. */
        public static final double DEFAULT_FLANK_TOLERANCE_PX = 1.5;

        private static final int MAX_RING_COUNT = 12;
        private static final int MIN_ANGULAR_SEGMENTS = 6;
        private static final int MAX_ANGULAR_SEGMENTS = 180;
        private static final double MIN_PEAK_PROMINENCE = 0.01;
        private static final double MAX_PEAK_PROMINENCE = 0.8;
        private static final double MIN_PEAK_SEP_DEG = 2.0;
        private static final double MAX_PEAK_SEP_DEG = 120.0;
        private static final double MIN_FLANK_TOL_PX = 0.25;
        private static final double MAX_FLANK_TOL_PX = 32.0;
        private static final double MIN_RING_RATIO = 0.02;
        private static final double MAX_RING_RATIO = 0.98;

        /**
         * Validates concentric radial solver bounds and strictly ascending ring ratios.
         *
         * @param pivot optional normalized Crop UV center override
         * @param ringRatios strictly increasing radial ring fractions in {@code (0, 1)}
         * @param raySamples number of polar rays sampled around the contour
         * @param peakProminence relative prominence threshold for radial peak detection
         * @param minPeakSeparationDeg minimum angular separation in degrees between adjacent peaks
         * @param angularSegments fallback uniform angular segment count
         * @param flankTolerancePx flank polyline simplification tolerance in pixels
         * @param includeCenterVertex whether to emit a center vertex
         */
        public ConcentricRadialSpec {
            ringRatios = List.copyOf(Objects.requireNonNull(ringRatios, "ring_ratios"));
            if (ringRatios.size() > MAX_RING_COUNT) {
                throw new IllegalArgumentException("ring_ratios supports at most " + MAX_RING_COUNT + " rings");
            }
            double prev = 0.0;
            for (final Double ratio : ringRatios) {
                Objects.requireNonNull(ratio, "ring_ratios element");
                requireFiniteRange(ratio, MIN_RING_RATIO, MAX_RING_RATIO, "ring_ratios");
                if (ratio <= prev) {
                    throw new IllegalArgumentException("ring_ratios must be strictly increasing");
                }
                prev = ratio;
            }
            if (raySamples < MIN_RAY_SAMPLES || raySamples > MAX_RAY_SAMPLES) {
                throw new IllegalArgumentException(
                        "ray_samples must be in [" + MIN_RAY_SAMPLES + ", " + MAX_RAY_SAMPLES + "]");
            }
            requireFiniteRange(peakProminence, MIN_PEAK_PROMINENCE, MAX_PEAK_PROMINENCE, "peak_prominence");
            requireFiniteRange(minPeakSeparationDeg, MIN_PEAK_SEP_DEG, MAX_PEAK_SEP_DEG, "min_peak_separation_deg");
            if (angularSegments < MIN_ANGULAR_SEGMENTS || angularSegments > MAX_ANGULAR_SEGMENTS) {
                throw new IllegalArgumentException(
                        "angular_segments must be in [" + MIN_ANGULAR_SEGMENTS + ", " + MAX_ANGULAR_SEGMENTS + "]");
            }
            requireFiniteRange(flankTolerancePx, MIN_FLANK_TOL_PX, MAX_FLANK_TOL_PX, "flank_tolerance_px");
        }

        /**
         * Returns balanced defaults for flowers, irises, and badges.
         *
         * @return default concentric radial specification
         */
        public static ConcentricRadialSpec defaults() {
            return new ConcentricRadialSpec(
                    null,
                    DEFAULT_RING_RATIOS,
                    DEFAULT_RAY_SAMPLES,
                    DEFAULT_PEAK_PROMINENCE,
                    DEFAULT_MIN_PEAK_SEPARATION_DEG,
                    DEFAULT_ANGULAR_SEGMENTS,
                    DEFAULT_FLANK_TOLERANCE_PX,
                    true);
        }

        /**
         * Serializes this specification into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this specification
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            if (pivot != null) {
                map.put("pivot", pivot.toMap());
            }
            map.put("ring_ratios", ringRatios);
            map.put("ray_samples", raySamples);
            map.put("peak_prominence", peakProminence);
            map.put("min_peak_separation_deg", minPeakSeparationDeg);
            map.put("angular_segments", angularSegments);
            map.put("flank_tolerance_px", flankTolerancePx);
            map.put("include_center_vertex", includeCenterVertex);
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Parameters for {@link TopologyPrimitive#MEDIAL_AXIS_STRIP}.
     *
     * @param lengthSegments number of subdivisions along the medial-axis centerline
     * @param crossRatios strictly ascending lateral offsets spanning {@code [-1.0, 1.0]}
     * @param smoothingPasses number of Laplacian smoothing passes applied to the centerline
     * @param endCapMarginPx extra outward extension in pixels at strip endpoints
     */
    public record MedialAxisStripSpec(
            int lengthSegments, List<Double> crossRatios, int smoothingPasses, double endCapMarginPx) {

        /** Default segment count along the normalized skeleton arc length. */
        public static final int DEFAULT_LENGTH_SEGMENTS = 16;

        /** Minimum segment count along the skeleton. */
        public static final int MIN_LENGTH_SEGMENTS = 2;

        /** Maximum segment count along the skeleton. */
        public static final int MAX_LENGTH_SEGMENTS = 128;

        /** Default symmetric cross-sectional lateral ratios across {@code [-1, 1]}. */
        public static final List<Double> DEFAULT_CROSS_RATIOS = List.of(-1.0, 0.0, 1.0);

        /** Default centerline Laplacian smoothing passes. */
        public static final int DEFAULT_SMOOTHING_PASSES = 3;

        /** Default extra tip extension margin in pixels. */
        public static final double DEFAULT_END_CAP_MARGIN_PX = 0.0;

        private static final int MIN_CROSS_COLUMNS = 2;
        private static final int MAX_CROSS_COLUMNS = 15;
        private static final int MAX_SMOOTHING_PASSES = 16;
        private static final double MIN_END_CAP_PX = 0.0;
        private static final double MAX_END_CAP_PX = 24.0;
        private static final double RATIO_BOUND = 1.0;
        private static final double RATIO_EPS = 1.0e-6;

        /**
         * Validates strip length segments and strictly ascending cross-sectional ratios spanning [-1, 1].
         *
         * @param lengthSegments number of subdivisions along the medial-axis centerline
         * @param crossRatios strictly ascending lateral offsets spanning {@code [-1.0, 1.0]}
         * @param smoothingPasses number of Laplacian smoothing passes applied to the centerline
         * @param endCapMarginPx extra outward extension in pixels at strip endpoints
         */
        public MedialAxisStripSpec {
            if (lengthSegments < MIN_LENGTH_SEGMENTS || lengthSegments > MAX_LENGTH_SEGMENTS) {
                throw new IllegalArgumentException(
                        "length_segments must be in [" + MIN_LENGTH_SEGMENTS + ", " + MAX_LENGTH_SEGMENTS + "]");
            }
            crossRatios = List.copyOf(Objects.requireNonNull(crossRatios, "cross_ratios"));
            if (crossRatios.size() < MIN_CROSS_COLUMNS || crossRatios.size() > MAX_CROSS_COLUMNS) {
                throw new IllegalArgumentException("cross_ratios must contain between " + MIN_CROSS_COLUMNS + " and "
                        + MAX_CROSS_COLUMNS + " values");
            }
            double prev = -Double.MAX_VALUE;
            for (final Double ratio : crossRatios) {
                Objects.requireNonNull(ratio, "cross_ratios element");
                requireFiniteRange(ratio, -RATIO_BOUND, RATIO_BOUND, "cross_ratios");
                if (ratio <= prev) {
                    throw new IllegalArgumentException("cross_ratios must be strictly increasing");
                }
                prev = ratio;
            }
            if (Math.abs(crossRatios.get(0) + RATIO_BOUND) > RATIO_EPS
                    || Math.abs(crossRatios.get(crossRatios.size() - 1) - RATIO_BOUND) > RATIO_EPS) {
                throw new IllegalArgumentException("cross_ratios must start at -1.0 and end at 1.0");
            }
            if (smoothingPasses < 0 || smoothingPasses > MAX_SMOOTHING_PASSES) {
                throw new IllegalArgumentException("smoothing_passes must be in [0, " + MAX_SMOOTHING_PASSES + "]");
            }
            requireFiniteRange(endCapMarginPx, MIN_END_CAP_PX, MAX_END_CAP_PX, "end_cap_margin_px");
        }

        /**
         * Returns balanced defaults for ribbons, belts, hair strands, and chains.
         *
         * @return default medial-axis strip specification
         */
        public static MedialAxisStripSpec defaults() {
            return new MedialAxisStripSpec(
                    DEFAULT_LENGTH_SEGMENTS, DEFAULT_CROSS_RATIOS, DEFAULT_SMOOTHING_PASSES, DEFAULT_END_CAP_MARGIN_PX);
        }

        /**
         * Serializes this specification into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this specification
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("length_segments", lengthSegments);
            map.put("cross_ratios", crossRatios);
            map.put("smoothing_passes", smoothingPasses);
            map.put("end_cap_margin_px", endCapMarginPx);
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Parameters for {@link TopologyPrimitive#CONTOUR_OFFSET_GRID}.
     *
     * @param boundarySpacingPx optional target vertex spacing along the outer contour in pixels
     * @param interiorSpacingPx optional target interior site spacing in pixels
     * @param insetRings number of inward-offset contour buffer rings
     * @param poissonRelaxationIterations number of interior site relaxation passes
     * @param simplifyTolerancePx contour simplification tolerance in pixels
     */
    public record ContourOffsetGridSpec(
            Double boundarySpacingPx,
            Double interiorSpacingPx,
            int insetRings,
            int poissonRelaxationIterations,
            double simplifyTolerancePx) {

        /** Default inward buffer ring count. */
        public static final int DEFAULT_INSET_RINGS = 1;

        /** Default Lloyd/barycentric relaxation iterations for interior sites. */
        public static final int DEFAULT_RELAXATION_ITERATIONS = 3;

        /** Default contour simplification tolerance in pixels. */
        public static final double DEFAULT_SIMPLIFY_TOLERANCE_PX = 1.5;

        private static final double MIN_SPACING_PX = 3.0;
        private static final double MAX_SPACING_PX = 512.0;
        private static final int MAX_INSET_RINGS = 8;
        private static final int MAX_RELAXATION_ITERATIONS = 10;
        private static final double MIN_SIMPLIFY_PX = 0.25;
        private static final double MAX_SIMPLIFY_PX = 24.0;

        /**
         * Validates contour offset grid spacing and relaxation bounds.
         *
         * @param boundarySpacingPx optional target vertex spacing along the outer contour in pixels
         * @param interiorSpacingPx optional target interior site spacing in pixels
         * @param insetRings number of inward-offset contour buffer rings
         * @param poissonRelaxationIterations number of interior site relaxation passes
         * @param simplifyTolerancePx contour simplification tolerance in pixels
         */
        public ContourOffsetGridSpec {
            if (boundarySpacingPx != null) {
                requireFiniteRange(boundarySpacingPx, MIN_SPACING_PX, MAX_SPACING_PX, "boundary_spacing_px");
            }
            if (interiorSpacingPx != null) {
                requireFiniteRange(interiorSpacingPx, MIN_SPACING_PX, MAX_SPACING_PX, "interior_spacing_px");
            }
            if (insetRings < 0 || insetRings > MAX_INSET_RINGS) {
                throw new IllegalArgumentException("inset_rings must be in [0, " + MAX_INSET_RINGS + "]");
            }
            if (poissonRelaxationIterations < 0 || poissonRelaxationIterations > MAX_RELAXATION_ITERATIONS) {
                throw new IllegalArgumentException(
                        "poisson_relaxation_iterations must be in [0, " + MAX_RELAXATION_ITERATIONS + "]");
            }
            requireFiniteRange(simplifyTolerancePx, MIN_SIMPLIFY_PX, MAX_SIMPLIFY_PX, "simplify_tolerance_px");
        }

        /**
         * Returns balanced defaults for skirts, sleeves, and general cloth silhouettes.
         *
         * @return default contour-offset grid specification
         */
        public static ContourOffsetGridSpec defaults() {
            return new ContourOffsetGridSpec(
                    null, null, DEFAULT_INSET_RINGS, DEFAULT_RELAXATION_ITERATIONS, DEFAULT_SIMPLIFY_TOLERANCE_PX);
        }

        /**
         * Serializes this specification into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this specification
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            if (boundarySpacingPx != null) {
                map.put("boundary_spacing_px", boundarySpacingPx);
            }
            if (interiorSpacingPx != null) {
                map.put("interior_spacing_px", interiorSpacingPx);
            }
            map.put("inset_rings", insetRings);
            map.put("poisson_relaxation_iterations", poissonRelaxationIterations);
            map.put("simplify_tolerance_px", simplifyTolerancePx);
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Normalized Crop-UV region of interest specifying local mesh densification.
     *
     * @param uMin minimum normalized horizontal Crop UV bound in {@code [0, 1]}
     * @param vMin minimum normalized vertical Crop UV bound in {@code [0, 1]}
     * @param uMax maximum normalized horizontal Crop UV bound in {@code (uMin, 1]}
     * @param vMax maximum normalized vertical Crop UV bound in {@code (vMin, 1]}
     * @param densityMultiplier local subdivision factor in {@code [1.0, 6.0]}
     * @param elliptical {@code true} for an elliptical region, {@code false} for an axis-aligned box
     */
    public record DensityRegion(
            double uMin, double vMin, double uMax, double vMax, double densityMultiplier, boolean elliptical) {

        /** Minimum density multiplier (1.0 leaves base spacing unchanged). */
        public static final double MIN_MULTIPLIER = 1.0;

        /** Maximum density multiplier. */
        public static final double MAX_MULTIPLIER = 6.0;

        private static final double MIN_UV = 0.0;
        private static final double MAX_UV = 1.0;

        /**
         * Validates normalized region bounds and positive multiplier.
         *
         * @param uMin minimum normalized horizontal Crop UV bound
         * @param vMin minimum normalized vertical Crop UV bound
         * @param uMax maximum normalized horizontal Crop UV bound
         * @param vMax maximum normalized vertical Crop UV bound
         * @param densityMultiplier local subdivision factor
         * @param elliptical {@code true} for an elliptical region, {@code false} for a box
         */
        public DensityRegion {
            requireFiniteRange(uMin, MIN_UV, MAX_UV, "u_min");
            requireFiniteRange(vMin, MIN_UV, MAX_UV, "v_min");
            requireFiniteRange(uMax, MIN_UV, MAX_UV, "u_max");
            requireFiniteRange(vMax, MIN_UV, MAX_UV, "v_max");
            if (!(uMax > uMin) || !(vMax > vMin)) {
                throw new IllegalArgumentException("ROI region requires u_max > u_min and v_max > v_min");
            }
            requireFiniteRange(densityMultiplier, MIN_MULTIPLIER, MAX_MULTIPLIER, "density_multiplier");
        }

        /**
         * Serializes this ROI into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this density region
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("u_min", uMin);
            map.put("v_min", vMin);
            map.put("u_max", uMax);
            map.put("v_max", vMax);
            map.put("density_multiplier", densityMultiplier);
            map.put("shape", elliptical ? "ellipse" : "box");
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Parameters for {@link TopologyPrimitive#FEATURE_ANCHORED_PATCH}.
     *
     * @param baseGrid underlying contour-offset grid configuration
     * @param regions local density-multiplier regions in normalized Crop UV coordinates
     * @param anchorPolylines feature polylines whose vertices are preserved in the triangulated patch
     */
    public record FeatureAnchoredPatchSpec(
            ContourOffsetGridSpec baseGrid, List<DensityRegion> regions, List<List<CropUvPoint>> anchorPolylines) {

        private static final int MAX_REGIONS = 16;
        private static final int MAX_POLYLINES = 32;
        private static final int MIN_POLYLINE_POINTS = 2;
        private static final int MAX_POLYLINE_POINTS = 128;

        /**
         * Validates base grid settings, ROI bounds, and anchor polylines.
         *
         * @param baseGrid underlying contour-offset grid configuration
         * @param regions local density-multiplier regions
         * @param anchorPolylines feature polylines to preserve in the triangulated patch
         */
        public FeatureAnchoredPatchSpec {
            baseGrid = baseGrid == null ? ContourOffsetGridSpec.defaults() : baseGrid;
            regions = List.copyOf(Objects.requireNonNull(regions, "regions"));
            if (regions.size() > MAX_REGIONS) {
                throw new IllegalArgumentException("regions supports at most " + MAX_REGIONS + " entries");
            }
            for (final DensityRegion region : regions) {
                Objects.requireNonNull(region, "region");
            }
            Objects.requireNonNull(anchorPolylines, "anchor_polylines");
            if (anchorPolylines.size() > MAX_POLYLINES) {
                throw new IllegalArgumentException("anchor_polylines supports at most " + MAX_POLYLINES + " entries");
            }
            final List<List<CropUvPoint>> copied = new ArrayList<>(anchorPolylines.size());
            for (final List<CropUvPoint> line : anchorPolylines) {
                Objects.requireNonNull(line, "anchor_polyline");
                if (line.size() < MIN_POLYLINE_POINTS || line.size() > MAX_POLYLINE_POINTS) {
                    throw new IllegalArgumentException("Each anchor polyline must contain between "
                            + MIN_POLYLINE_POINTS
                            + " and "
                            + MAX_POLYLINE_POINTS
                            + " points");
                }
                for (final CropUvPoint pt : line) {
                    Objects.requireNonNull(pt, "anchor_polyline point");
                }
                copied.add(List.copyOf(line));
            }
            anchorPolylines = List.copyOf(copied);
        }

        /**
         * Returns balanced defaults with no additional ROI densification zones.
         *
         * @return default feature-anchored patch specification
         */
        public static FeatureAnchoredPatchSpec defaults() {
            return new FeatureAnchoredPatchSpec(ContourOffsetGridSpec.defaults(), List.of(), List.of());
        }

        /**
         * Serializes this specification into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this specification
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>(baseGrid.toMap());
            final List<Map<String, Object>> regionRows = new ArrayList<>(regions.size());
            for (final DensityRegion region : regions) {
                regionRows.add(region.toMap());
            }
            map.put("regions", Collections.unmodifiableList(regionRows));
            if (!anchorPolylines.isEmpty()) {
                final List<List<Map<String, Object>>> lines = new ArrayList<>(anchorPolylines.size());
                for (final List<CropUvPoint> line : anchorPolylines) {
                    final List<Map<String, Object>> pts = new ArrayList<>(line.size());
                    for (final CropUvPoint pt : line) {
                        pts.add(pt.toMap());
                    }
                    lines.add(Collections.unmodifiableList(pts));
                }
                map.put("anchor_polylines", Collections.unmodifiableList(lines));
            }
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Parses and validates a recipe JSON string into a strongly-typed {@link DeclarativeMeshRecipe}.
     *
     * @param jsonText JSON object string conforming to Declarative Topology Schema v1
     * @return validated recipe instance
     */
    public static DeclarativeMeshRecipe parseJson(final String jsonText) {
        Objects.requireNonNull(jsonText, "jsonText");
        final Map<String, ?> raw = Json.parseObject(jsonText);
        return fromMap(raw);
    }

    /**
     * Parses and validates a decoded JSON object map into a {@link DeclarativeMeshRecipe}.
     *
     * @param raw decoded JSON map
     * @return validated recipe instance
     */
    public static DeclarativeMeshRecipe fromMap(final Map<?, ?> raw) {
        final Map<String, Object> checked = requireObject(raw, "recipe");
        for (final String key : checked.keySet()) {
            if (!TOP_LEVEL_KEYS.contains(key)) {
                throw new IllegalArgumentException("Unknown recipe field: " + key);
            }
        }
        final int version = optionalInt(checked.get(KEY_SCHEMA_VERSION), SCHEMA_VERSION_V1, KEY_SCHEMA_VERSION);
        final String topologyText = requiredString(checked.get(KEY_TOPOLOGY), KEY_TOPOLOGY);
        final TopologyPrimitive primitive = TopologyPrimitive.fromWireName(topologyText);
        final double outerMargin =
                optionalDouble(checked.get(KEY_OUTER_MARGIN_PX), DEFAULT_OUTER_MARGIN_PX, KEY_OUTER_MARGIN_PX);
        final int alphaThreshold =
                optionalInt(checked.get(KEY_ALPHA_THRESHOLD), DEFAULT_ALPHA_THRESHOLD, KEY_ALPHA_THRESHOLD);
        final int maxVertices = optionalInt(checked.get(KEY_MAX_VERTICES), DEFAULT_MAX_VERTICES, KEY_MAX_VERTICES);

        final ConcentricRadialSpec radial = checked.get(KEY_CONCENTRIC_RADIAL) == null
                ? null
                : parseConcentricRadial(requireObject(checked.get(KEY_CONCENTRIC_RADIAL), KEY_CONCENTRIC_RADIAL));
        final MedialAxisStripSpec strip = checked.get(KEY_MEDIAL_AXIS_STRIP) == null
                ? null
                : parseMedialAxisStrip(requireObject(checked.get(KEY_MEDIAL_AXIS_STRIP), KEY_MEDIAL_AXIS_STRIP));
        final ContourOffsetGridSpec contour = checked.get(KEY_CONTOUR_OFFSET_GRID) == null
                ? null
                : parseContourOffsetGrid(requireObject(checked.get(KEY_CONTOUR_OFFSET_GRID), KEY_CONTOUR_OFFSET_GRID));
        final FeatureAnchoredPatchSpec patch = checked.get(KEY_FEATURE_ANCHORED_PATCH) == null
                ? null
                : parseFeatureAnchoredPatch(
                        requireObject(checked.get(KEY_FEATURE_ANCHORED_PATCH), KEY_FEATURE_ANCHORED_PATCH));

        return new DeclarativeMeshRecipe(
                version, primitive, outerMargin, alphaThreshold, maxVertices, radial, strip, contour, patch);
    }

    /**
     * Serializes this recipe into a canonical JSON-encodable map.
     *
     * @return unmodifiable map representation of this recipe
     */
    public Map<String, Object> toMap() {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put(KEY_SCHEMA_VERSION, schemaVersion);
        map.put(KEY_TOPOLOGY, topology.wireName());
        map.put(KEY_OUTER_MARGIN_PX, outerMarginPx);
        map.put(KEY_ALPHA_THRESHOLD, alphaThreshold);
        map.put(KEY_MAX_VERTICES, maxVertices);
        switch (topology) {
            case CONCENTRIC_RADIAL -> map.put(KEY_CONCENTRIC_RADIAL, concentricRadial.toMap());
            case MEDIAL_AXIS_STRIP -> map.put(KEY_MEDIAL_AXIS_STRIP, medialAxisStrip.toMap());
            case CONTOUR_OFFSET_GRID -> map.put(KEY_CONTOUR_OFFSET_GRID, contourOffsetGrid.toMap());
            case FEATURE_ANCHORED_PATCH -> map.put(KEY_FEATURE_ANCHORED_PATCH, featureAnchoredPatch.toMap());
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Returns the canonical JSON Schema object describing Declarative Topology Recipe v1.
     *
     * @return unmodifiable JSON Schema object map
     */
    public static Map<String, Object> jsonSchema() {
        final Map<String, Object> uvPoint = strictObject(
                Map.of(
                        "u", Map.of("type", "number", "minimum", 0, "maximum", 1),
                        "v", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                List.of("u", "v"));
        final Map<String, Object> concentricSchema = strictObject(
                linked(
                        "pivot", uvPoint,
                        "ring_ratios",
                                Map.of(
                                        "type",
                                        "array",
                                        "maxItems",
                                        12,
                                        "items",
                                        Map.of("type", "number", "minimum", 0.02, "maximum", 0.98)),
                        "ray_samples",
                                Map.of(
                                        "type", "integer",
                                        "minimum", ConcentricRadialSpec.MIN_RAY_SAMPLES,
                                        "maximum", ConcentricRadialSpec.MAX_RAY_SAMPLES),
                        "peak_prominence", Map.of("type", "number", "minimum", 0.01, "maximum", 0.8),
                        "min_peak_separation_deg", Map.of("type", "number", "minimum", 2.0, "maximum", 120.0),
                        "angular_segments", Map.of("type", "integer", "minimum", 6, "maximum", 180),
                        "flank_tolerance_px", Map.of("type", "number", "minimum", 0.25, "maximum", 32.0),
                        "include_center_vertex", Map.of("type", "boolean")),
                List.of());
        final Map<String, Object> stripSchema = strictObject(
                linked(
                        "length_segments",
                                Map.of(
                                        "type", "integer",
                                        "minimum", MedialAxisStripSpec.MIN_LENGTH_SEGMENTS,
                                        "maximum", MedialAxisStripSpec.MAX_LENGTH_SEGMENTS),
                        "cross_ratios",
                                Map.of(
                                        "type",
                                        "array",
                                        "minItems",
                                        2,
                                        "maxItems",
                                        15,
                                        "items",
                                        Map.of("type", "number", "minimum", -1.0, "maximum", 1.0)),
                        "smoothing_passes", Map.of("type", "integer", "minimum", 0, "maximum", 16),
                        "end_cap_margin_px", Map.of("type", "number", "minimum", 0.0, "maximum", 24.0)),
                List.of());
        final Map<String, Object> contourSchema = strictObject(
                linked(
                        "boundary_spacing_px", Map.of("type", "number", "minimum", 3.0, "maximum", 512.0),
                        "interior_spacing_px", Map.of("type", "number", "minimum", 3.0, "maximum", 512.0),
                        "inset_rings", Map.of("type", "integer", "minimum", 0, "maximum", 8),
                        "poisson_relaxation_iterations", Map.of("type", "integer", "minimum", 0, "maximum", 10),
                        "simplify_tolerance_px", Map.of("type", "number", "minimum", 0.25, "maximum", 24.0)),
                List.of());
        final Map<String, Object> regionSchema = strictObject(
                linked(
                        "u_min", Map.of("type", "number", "minimum", 0, "maximum", 1),
                        "v_min", Map.of("type", "number", "minimum", 0, "maximum", 1),
                        "u_max", Map.of("type", "number", "minimum", 0, "maximum", 1),
                        "v_max", Map.of("type", "number", "minimum", 0, "maximum", 1),
                        "density_multiplier",
                                Map.of(
                                        "type", "number",
                                        "minimum", DensityRegion.MIN_MULTIPLIER,
                                        "maximum", DensityRegion.MAX_MULTIPLIER),
                        "shape", Map.of("type", "string", "enum", List.of("box", "ellipse"))),
                List.of("u_min", "v_min", "u_max", "v_max", "density_multiplier"));
        final Map<String, Object> patchProps = new LinkedHashMap<>();
        patchProps.put("boundary_spacing_px", Map.of("type", "number", "minimum", 3.0, "maximum", 512.0));
        patchProps.put("interior_spacing_px", Map.of("type", "number", "minimum", 3.0, "maximum", 512.0));
        patchProps.put("inset_rings", Map.of("type", "integer", "minimum", 0, "maximum", 8));
        patchProps.put("poisson_relaxation_iterations", Map.of("type", "integer", "minimum", 0, "maximum", 10));
        patchProps.put("simplify_tolerance_px", Map.of("type", "number", "minimum", 0.25, "maximum", 24.0));
        patchProps.put("regions", Map.of("type", "array", "maxItems", 16, "items", regionSchema));
        patchProps.put(
                "anchor_polylines",
                Map.of(
                        "type",
                        "array",
                        "maxItems",
                        32,
                        "items",
                        Map.of("type", "array", "minItems", 2, "maxItems", 128, "items", uvPoint)));
        final Map<String, Object> patchSchema = strictObject(patchProps, List.of());

        final Map<String, Object> props = new LinkedHashMap<>();
        props.put(KEY_SCHEMA_VERSION, Map.of("type", "integer", "const", SCHEMA_VERSION_V1));
        props.put(
                KEY_TOPOLOGY,
                Map.of(
                        "type",
                        "string",
                        "enum",
                        List.of(
                                TopologyPrimitive.CONCENTRIC_RADIAL.wireName(),
                                TopologyPrimitive.MEDIAL_AXIS_STRIP.wireName(),
                                TopologyPrimitive.CONTOUR_OFFSET_GRID.wireName(),
                                TopologyPrimitive.FEATURE_ANCHORED_PATCH.wireName())));
        props.put(
                KEY_OUTER_MARGIN_PX,
                Map.of("type", "number", "minimum", MIN_OUTER_MARGIN_PX, "maximum", MAX_OUTER_MARGIN_PX));
        props.put(
                KEY_ALPHA_THRESHOLD,
                Map.of("type", "integer", "minimum", MIN_ALPHA_THRESHOLD, "maximum", MAX_ALPHA_THRESHOLD));
        props.put(
                KEY_MAX_VERTICES, Map.of("type", "integer", "minimum", MIN_MAX_VERTICES, "maximum", MAX_MAX_VERTICES));
        props.put(KEY_CONCENTRIC_RADIAL, concentricSchema);
        props.put(KEY_MEDIAL_AXIS_STRIP, stripSchema);
        props.put(KEY_CONTOUR_OFFSET_GRID, contourSchema);
        props.put(KEY_FEATURE_ANCHORED_PATCH, patchSchema);
        return strictObject(props, List.of(KEY_TOPOLOGY));
    }

    private static ConcentricRadialSpec parseConcentricRadial(final Map<String, Object> map) {
        rejectUnknown(
                map,
                Set.of(
                        "pivot",
                        "ring_ratios",
                        "ray_samples",
                        "peak_prominence",
                        "min_peak_separation_deg",
                        "angular_segments",
                        "flank_tolerance_px",
                        "include_center_vertex"),
                KEY_CONCENTRIC_RADIAL);
        final CropUvPoint pivot =
                map.get("pivot") == null ? null : parseCropUvPoint(requireObject(map.get("pivot"), "pivot"));
        final List<Double> rings = map.get("ring_ratios") == null
                ? ConcentricRadialSpec.DEFAULT_RING_RATIOS
                : parseDoubleList(map.get("ring_ratios"), "ring_ratios");
        final int raySamples =
                optionalInt(map.get("ray_samples"), ConcentricRadialSpec.DEFAULT_RAY_SAMPLES, "ray_samples");
        final double prominence = optionalDouble(
                map.get("peak_prominence"), ConcentricRadialSpec.DEFAULT_PEAK_PROMINENCE, "peak_prominence");
        final double minPeakSep = optionalDouble(
                map.get("min_peak_separation_deg"),
                ConcentricRadialSpec.DEFAULT_MIN_PEAK_SEPARATION_DEG,
                "min_peak_separation_deg");
        final int angularSegments = optionalInt(
                map.get("angular_segments"), ConcentricRadialSpec.DEFAULT_ANGULAR_SEGMENTS, "angular_segments");
        final double flankTol = optionalDouble(
                map.get("flank_tolerance_px"), ConcentricRadialSpec.DEFAULT_FLANK_TOLERANCE_PX, "flank_tolerance_px");
        final boolean includeCenter = optionalBoolean(map.get("include_center_vertex"), true, "include_center_vertex");
        return new ConcentricRadialSpec(
                pivot, rings, raySamples, prominence, minPeakSep, angularSegments, flankTol, includeCenter);
    }

    private static MedialAxisStripSpec parseMedialAxisStrip(final Map<String, Object> map) {
        rejectUnknown(
                map,
                Set.of("length_segments", "cross_ratios", "smoothing_passes", "end_cap_margin_px"),
                KEY_MEDIAL_AXIS_STRIP);
        final int lengthSegments =
                optionalInt(map.get("length_segments"), MedialAxisStripSpec.DEFAULT_LENGTH_SEGMENTS, "length_segments");
        final List<Double> crossRatios = map.get("cross_ratios") == null
                ? MedialAxisStripSpec.DEFAULT_CROSS_RATIOS
                : parseDoubleList(map.get("cross_ratios"), "cross_ratios");
        final int smoothingPasses = optionalInt(
                map.get("smoothing_passes"), MedialAxisStripSpec.DEFAULT_SMOOTHING_PASSES, "smoothing_passes");
        final double endCapMarginPx = optionalDouble(
                map.get("end_cap_margin_px"), MedialAxisStripSpec.DEFAULT_END_CAP_MARGIN_PX, "end_cap_margin_px");
        return new MedialAxisStripSpec(lengthSegments, crossRatios, smoothingPasses, endCapMarginPx);
    }

    private static ContourOffsetGridSpec parseContourOffsetGrid(final Map<String, Object> map) {
        rejectUnknown(
                map,
                Set.of(
                        "boundary_spacing_px",
                        "interior_spacing_px",
                        "inset_rings",
                        "poisson_relaxation_iterations",
                        "simplify_tolerance_px"),
                KEY_CONTOUR_OFFSET_GRID);
        return parseContourOffsetFields(map);
    }

    private static ContourOffsetGridSpec parseContourOffsetFields(final Map<String, Object> map) {
        final Double boundarySpacing = optionalNullableDouble(map.get("boundary_spacing_px"), "boundary_spacing_px");
        final Double interiorSpacing = optionalNullableDouble(map.get("interior_spacing_px"), "interior_spacing_px");
        final int insetRings =
                optionalInt(map.get("inset_rings"), ContourOffsetGridSpec.DEFAULT_INSET_RINGS, "inset_rings");
        final int relaxation = optionalInt(
                map.get("poisson_relaxation_iterations"),
                ContourOffsetGridSpec.DEFAULT_RELAXATION_ITERATIONS,
                "poisson_relaxation_iterations");
        final double simplify = optionalDouble(
                map.get("simplify_tolerance_px"),
                ContourOffsetGridSpec.DEFAULT_SIMPLIFY_TOLERANCE_PX,
                "simplify_tolerance_px");
        return new ContourOffsetGridSpec(boundarySpacing, interiorSpacing, insetRings, relaxation, simplify);
    }

    private static FeatureAnchoredPatchSpec parseFeatureAnchoredPatch(final Map<String, Object> map) {
        rejectUnknown(
                map,
                Set.of(
                        "boundary_spacing_px",
                        "interior_spacing_px",
                        "inset_rings",
                        "poisson_relaxation_iterations",
                        "simplify_tolerance_px",
                        "regions",
                        "anchor_polylines"),
                KEY_FEATURE_ANCHORED_PATCH);
        final ContourOffsetGridSpec baseGrid = parseContourOffsetFields(map);
        final List<DensityRegion> regions = new ArrayList<>();
        if (map.get("regions") != null) {
            final List<?> rawRegions = requireList(map.get("regions"), "regions");
            for (final Object item : rawRegions) {
                final Map<String, Object> regionMap = requireObject(item, "regions[]");
                rejectUnknown(
                        regionMap,
                        Set.of("u_min", "v_min", "u_max", "v_max", "density_multiplier", "shape"),
                        "regions[]");
                final double uMin = requiredDouble(regionMap.get("u_min"), "u_min");
                final double vMin = requiredDouble(regionMap.get("v_min"), "v_min");
                final double uMax = requiredDouble(regionMap.get("u_max"), "u_max");
                final double vMax = requiredDouble(regionMap.get("v_max"), "v_max");
                final double multiplier = requiredDouble(regionMap.get("density_multiplier"), "density_multiplier");
                final String shape =
                        regionMap.get("shape") == null ? "box" : requiredString(regionMap.get("shape"), "shape");
                final boolean elliptical =
                        switch (shape) {
                            case "box" -> false;
                            case "ellipse" -> true;
                            default -> throw new IllegalArgumentException("ROI shape must be 'box' or 'ellipse'");
                        };
                regions.add(new DensityRegion(uMin, vMin, uMax, vMax, multiplier, elliptical));
            }
        }
        final List<List<CropUvPoint>> polylines = new ArrayList<>();
        if (map.get("anchor_polylines") != null) {
            final List<?> rawLines = requireList(map.get("anchor_polylines"), "anchor_polylines");
            for (final Object rawLine : rawLines) {
                final List<?> pts = requireList(rawLine, "anchor_polylines[]");
                final List<CropUvPoint> line = new ArrayList<>(pts.size());
                for (final Object rawPt : pts) {
                    line.add(parseCropUvPoint(requireObject(rawPt, "anchor_polylines[][]")));
                }
                polylines.add(line);
            }
        }
        return new FeatureAnchoredPatchSpec(baseGrid, regions, polylines);
    }

    private static CropUvPoint parseCropUvPoint(final Map<String, Object> map) {
        rejectUnknown(map, Set.of("u", "v"), "crop_uv_point");
        return new CropUvPoint(requiredDouble(map.get("u"), "u"), requiredDouble(map.get("v"), "v"));
    }

    private static void rejectUnknown(final Map<String, Object> map, final Set<String> allowed, final String context) {
        for (final String key : map.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException("Unknown field in " + context + ": " + key);
            }
        }
    }

    private static Map<String, Object> requireObject(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        final Map<String, Object> out = new LinkedHashMap<>(map.size());
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(name + " contains a non-string key");
            }
            out.put(key, entry.getValue());
        }
        return out;
    }

    private static List<?> requireList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(name + " must be an array");
        }
        return list;
    }

    private static List<Double> parseDoubleList(final Object raw, final String name) {
        final List<?> list = requireList(raw, name);
        final List<Double> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            out.add(requiredDouble(item, name + "[]"));
        }
        return out;
    }

    private static String requiredString(final Object raw, final String name) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return text.strip();
    }

    private static double requiredDouble(final Object raw, final String name) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    private static double optionalDouble(final Object raw, final double fallback, final String name) {
        if (raw == null) {
            return fallback;
        }
        return requiredDouble(raw, name);
    }

    private static Double optionalNullableDouble(final Object raw, final String name) {
        if (raw == null) {
            return null;
        }
        return requiredDouble(raw, name);
    }

    private static int optionalInt(final Object raw, final int fallback, final String name) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    private static boolean optionalBoolean(final Object raw, final boolean fallback, final String name) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return flag;
    }

    private static void requireFiniteRange(final double value, final double min, final double max, final String name) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]");
        }
    }

    private static Map<String, Object> strictObject(final Map<String, Object> properties, final List<String> required) {
        final Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Collections.unmodifiableMap(new LinkedHashMap<>(properties)));
        if (!required.isEmpty()) {
            schema.put("required", List.copyOf(required));
        }
        schema.put("additionalProperties", false);
        return Collections.unmodifiableMap(schema);
    }

    private static Map<String, Object> linked(final Object... pairs) {
        final Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
