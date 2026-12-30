package dev.turboism.plugin.declarativemesh.model;

import static dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** JSON parsing and schema serialization helpers for {@link DeclarativeMeshRecipe}. */
final class DeclarativeMeshRecipeCodec {

    private DeclarativeMeshRecipeCodec() {}

    static DeclarativeMeshRecipe fromMap(final Map<?, ?> raw) {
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

    static Map<String, Object> jsonSchema() {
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
