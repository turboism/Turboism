package dev.turboism.plugin.mcp.domain.keyform;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.util.*;

/** Converts bounded wire geometry into absolute native morph values. */
final class McpBlendShapeValues {
    private static final float ZERO_OFFSET = 0f;
    private static final int IDENTIFIER_LIMIT = 4096;

    private static final String FORM_GUID = "formGuid";
    private static final String GEOMETRY = "geometry";

    public static final int MAX_KEYS = 64, MAX_POINTS = 32768;
    public static final String POSITIONS = "positions",
            ROTATION = "rotation",
            ANGLE = "angle",
            X = "originX",
            Y = "originY",
            SCALE = "scale";
    public static final String PARAMETER = "parameterId", KEY = "key", WEIGHT = "weight", VALUE = "value";
    public static final String RED = "red", GREEN = "green", BLUE = "blue", ALPHA = "alpha";
    public static final int MIN_DRAW_ORDER = 0, MAX_DRAW_ORDER = 1000;
    private static final String INVALID = "Invalid blend payload.";
    private static final int COMPONENTS = 2, FIRST = 0, SECOND = 1;

    private McpBlendShapeValues() {}

    static float number(Object raw) {
        if (!(raw instanceof Number n) || !Double.isFinite(n.doubleValue()) || !Float.isFinite(n.floatValue()))
            throw new IllegalArgumentException(INVALID);
        return n.floatValue();
    }

    static int drawOrder(Object raw) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("drawOrder must be an integer in 0..1000");
        final double d = n.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d)) {
            throw new IllegalArgumentException("drawOrder must be an integer in 0..1000");
        }
        final int value = (int) d;
        if (value < MIN_DRAW_ORDER || value > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException("drawOrder must be within 0..1000");
        }
        return value;
    }

    static Color color(Object raw) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(RED, GREEN, BLUE, ALPHA))) {
            throw new IllegalArgumentException("Color must be an object with red, green, blue, and alpha");
        }
        return new Color(number(map.get(RED)), number(map.get(GREEN)), number(map.get(BLUE)), number(map.get(ALPHA)));
    }

    static Map<String, Object> color(Color color) {
        return Map.of(
                RED, color.red(),
                GREEN, color.green(),
                BLUE, color.blue(),
                ALPHA, color.alpha());
    }

    static List<Float> keys(Object raw) {
        if (!(raw instanceof List<?> values) || values.size() < COMPONENTS || values.size() > MAX_KEYS)
            throw new IllegalArgumentException(INVALID);
        return values.stream().map(McpBlendShapeValues::number).toList();
    }

    static Geometry geometry(Object raw, Geometry base, boolean delta) {
        if (!(raw instanceof Map<?, ?> map)) throw new IllegalArgumentException(INVALID);
        if (base.rotation() != null) {
            if (!map.keySet().equals(Set.of(ROTATION))
                    || !(map.get(ROTATION) instanceof Map<?, ?> rotation)
                    || !rotation.keySet().equals(Set.of(ANGLE, X, Y, SCALE)))
                throw new IllegalArgumentException(INVALID);
            var r = base.rotation();
            return new Geometry(
                    List.of(),
                    new RotationDeformerForm(
                            number(rotation.get(ANGLE)) + (delta ? r.angle() : ZERO_OFFSET),
                            number(rotation.get(X)) + (delta ? r.originX() : ZERO_OFFSET),
                            number(rotation.get(Y)) + (delta ? r.originY() : ZERO_OFFSET),
                            number(rotation.get(SCALE)) + (delta ? r.scale() : ZERO_OFFSET),
                            r.reflectedX(),
                            r.reflectedY()));
        }
        if (!map.keySet().equals(Set.of(POSITIONS))
                || !(map.get(POSITIONS) instanceof List<?> positions)
                || positions.isEmpty()
                || positions.size() > MAX_POINTS
                || positions.size() != base.positions().size()) throw new IllegalArgumentException(INVALID);
        var output = new ArrayList<Point2>();
        for (int index = FIRST; index < positions.size(); index++) {
            if (!(positions.get(index) instanceof List<?> point) || point.size() != COMPONENTS)
                throw new IllegalArgumentException(INVALID);
            var origin = base.positions().get(index);
            output.add(new Point2(
                    number(point.get(FIRST)) + (delta ? origin.x() : ZERO_OFFSET),
                    number(point.get(SECOND)) + (delta ? origin.y() : ZERO_OFFSET)));
        }
        return new Geometry(output, null);
    }

    static List<WeightLimit> limits(Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_KEYS) throw new IllegalArgumentException(INVALID);
        var output = new ArrayList<WeightLimit>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(PARAMETER, KEY, WEIGHT)))
                throw new IllegalArgumentException(INVALID);
            output.add(new WeightLimit(
                    new ParameterId(McpDomainSupport.text(map.get(PARAMETER), IDENTIFIER_LIMIT)),
                    number(map.get(KEY)),
                    number(map.get(WEIGHT))));
        }
        return List.copyOf(output);
    }

    static Map<String, Object> geometry(Geometry geometry) {
        if (geometry.rotation() != null) {
            var r = geometry.rotation();
            return Map.of(ROTATION, Map.of(ANGLE, r.angle(), X, r.originX(), Y, r.originY(), SCALE, r.scale()));
        }
        return Map.of(
                POSITIONS,
                geometry.positions().stream().map(p -> List.of(p.x(), p.y())).toList());
    }

    static Map<String, Object> form(Form form) {
        return Map.of(FORM_GUID, form.formGuid(), GEOMETRY, geometry(form.geometry()));
    }

    static List<Map<String, Object>> limits(List<WeightLimit> limits) {
        return limits.stream()
                .map(limit -> Map.<String, Object>of(
                        PARAMETER, limit.parameterId().value(), KEY, limit.key(), WEIGHT, limit.weight()))
                .toList();
    }

    static Map<ParameterId, Float> editBaseParameters(Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > McpBlendShapeDomain.MAX_PARAMETERS) {
            throw new IllegalArgumentException(INVALID);
        }
        var output = new LinkedHashMap<ParameterId, Float>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(PARAMETER, VALUE))) {
                throw new IllegalArgumentException("Each editBaseParameters entry must have parameterId and value");
            }
            ParameterId id = new ParameterId(McpDomainSupport.text(map.get(PARAMETER), IDENTIFIER_LIMIT));
            float value = number(map.get(VALUE));
            if (output.put(id, value) != null) {
                throw new IllegalArgumentException("Duplicate parameterId in editBaseParameters: " + id.value());
            }
        }
        return Collections.unmodifiableMap(output);
    }

    static List<Map<String, Object>> editBaseParameters(Map<ParameterId, Float> baseParameters) {
        return baseParameters.entrySet().stream()
                .map(entry -> Map.<String, Object>of(PARAMETER, entry.getKey().value(), VALUE, entry.getValue()))
                .toList();
    }
}
