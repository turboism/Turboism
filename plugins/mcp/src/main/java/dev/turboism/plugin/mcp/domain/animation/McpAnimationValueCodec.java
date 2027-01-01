package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain.*;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;

import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** Value parsing and projection helpers for {@link McpAnimationDomain}. */
final class McpAnimationValueCodec {

    private McpAnimationValueCodec() {}

    static String requireString(final Object raw, final String name) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return text;
    }

    static AnimationBezierHandle optionalHandle(final Object raw) {
        if (raw == null) {
            return null;
        }
        return requireHandle(raw, "handle");
    }

    static AnimationBezierHandle requireHandle(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final float frame = (float) requireDouble(map.get("frame"), name + ".frame");
        final double value = requireDouble(map.get("value"), name + ".value");
        final boolean corner = requireBool(map.get("corner"), name + ".corner");
        return new AnimationBezierHandle(frame, value, corner);
    }

    static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("Expected string value");
        }
        return text;
    }

    static String requireText(final Object raw, final String name) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return text.strip();
    }

    static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number number)
                || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.floor(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        return number.intValue();
    }

    static double requireDouble(final Object raw, final String name) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        return number.doubleValue();
    }

    static boolean requireBool(final Object raw, final String name) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return value;
    }

    static boolean optionalBoolean(final Object raw, final boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Boolean value) {
            return value;
        }
        throw new IllegalArgumentException("Expected boolean value");
    }

    static <E extends Enum<E>> E parseEnum(final Object raw, final Class<E> enumType, final String field) {
        final String text = requireText(raw, field).toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(enumType, text);
        } catch (final IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported " + field + ": " + raw, ex);
        }
    }

    static List<Map<String, Object>> encodeKeyframes(final List<AnimationKeyframe> keyframes) {
        final List<Map<String, Object>> list = new ArrayList<>(keyframes.size());
        for (final AnimationKeyframe kf : keyframes) {
            final Map<String, Object> m = new LinkedHashMap<>();
            m.put("frame", kf.frame());
            if (kf.value().isPresent()) {
                m.put("value", kf.value().getAsDouble());
            }
            if (kf.pointValue().isPresent()) {
                m.put("x", kf.pointValue().get().x());
                m.put("y", kf.pointValue().get().y());
            }
            kf.curveType().ifPresent(ct -> m.put("curveType", ct.name()));
            kf.inHandle().ifPresent(h -> m.put("inHandle", encodeHandle(h)));
            kf.outHandle().ifPresent(h -> m.put("outHandle", encodeHandle(h)));
            list.add(m);
        }
        return list;
    }

    static Map<String, Object> encodeHandle(final AnimationBezierHandle handle) {
        return Map.of("frame", handle.frame(), "value", handle.value(), "corner", handle.corner());
    }

    static List<Map<String, Object>> encodeIssues(final List<AnimationTimelineEditIssue> issues) {
        final List<Map<String, Object>> list = new ArrayList<>(issues.size());
        for (final AnimationTimelineEditIssue issue : issues) {
            final Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", issue.code().name());
            m.put("trackGuid", issue.trackGuid().orElse(null));
            m.put("attributeGuid", issue.attributeGuid().orElse(null));
            m.put(
                    "sourceFrame",
                    issue.sourceFrame().isPresent() ? issue.sourceFrame().getAsInt() : null);
            m.put(
                    "targetFrame",
                    issue.targetFrame().isPresent() ? issue.targetFrame().getAsInt() : null);
            m.put("message", issue.message());
            list.add(m);
        }
        return list;
    }

    static Map<String, Object> preflightError(final List<AnimationTimelineEditIssue> issues) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", "PREFLIGHT_FAILED");
        out.put("issues", encodeIssues(issues));
        return McpWriteResults.envelope(out);
    }

    static Map<String, Object> projectTextStyle(final AnimationTextStyle style) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("fontName", style.fontName());
        out.put("fontStyle", style.fontStyle());
        out.put("fontSize", style.fontSize());
        out.put("fillColor", projectRgbaColor(style.fillColor()));
        out.put("strokeColor", projectRgbaColor(style.strokeColor()));
        out.put("strokeWidth", style.strokeWidth());
        out.put("lineFeed", style.lineFeed());
        out.put("verticalLine", style.verticalLine());
        out.put("textAlign", style.textAlign().name());
        out.put("cap", style.cap());
        out.put("join", style.join());
        out.put("miterLimit", style.miterLimit());
        return out;
    }

    static Map<String, Object> projectRgbaColor(final Color color) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("red", color.red());
        out.put("green", color.green());
        out.put("blue", color.blue());
        out.put("alpha", color.alpha());
        return out;
    }

    static AnimationTextStyle parseTextStyle(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("textStyle must be an object");
        }
        final String fontName = requireText(map.get("fontName"), "textStyle.fontName");
        final int fontStyle = requireInt(map.get("fontStyle"), "textStyle.fontStyle");
        final float fontSize = (float) requireDouble(map.get("fontSize"), "textStyle.fontSize");
        final Color fillColor = parseRgbaColor(map.get("fillColor"), "textStyle.fillColor");
        final Color strokeColor = parseRgbaColor(map.get("strokeColor"), "textStyle.strokeColor");
        final float strokeWidth = (float) requireDouble(map.get("strokeWidth"), "textStyle.strokeWidth");
        final float lineFeed = (float) requireDouble(map.get("lineFeed"), "textStyle.lineFeed");
        final boolean verticalLine = requireBool(map.get("verticalLine"), "textStyle.verticalLine");
        final AnimationTextStyle.TextAlignment textAlign = parseTextAlignment(map.get("textAlign"));
        final int cap = requireInt(map.get("cap"), "textStyle.cap");
        final int join = requireInt(map.get("join"), "textStyle.join");
        final float miterLimit = (float) requireDouble(map.get("miterLimit"), "textStyle.miterLimit");
        return new AnimationTextStyle(
                fontName,
                fontStyle,
                fontSize,
                fillColor,
                strokeColor,
                strokeWidth,
                lineFeed,
                verticalLine,
                textAlign,
                cap,
                join,
                miterLimit);
    }

    static Color parseRgbaColor(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object with red, green, blue, and alpha");
        }
        final float red = (float) requireDouble(map.get("red"), name + ".red");
        final float green = (float) requireDouble(map.get("green"), name + ".green");
        final float blue = (float) requireDouble(map.get("blue"), name + ".blue");
        final float alpha = (float) requireDouble(map.get("alpha"), name + ".alpha");
        return new Color(red, green, blue, alpha);
    }

    static AnimationTextStyle.TextAlignment parseTextAlignment(final Object raw) {
        final String name = requireText(raw, "textStyle.textAlign");
        try {
            return AnimationTextStyle.TextAlignment.valueOf(name);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid textStyle.textAlign: " + name, failure);
        }
    }

    static Point2 parseOriginPoint(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("originPoint must be an object with numeric x and y");
        }
        final float x = (float) requireDouble(map.get("x"), "originPoint.x");
        final float y = (float) requireDouble(map.get("y"), "originPoint.y");
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("originPoint coordinates must be finite floats");
        }
        return new Point2(x, y);
    }

    static List<ParameterId> parseParameterIds(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("targetParameterIds must be an array");
        }
        final List<ParameterId> ids = new ArrayList<>(list.size());
        for (final Object item : list) {
            ids.add(new ParameterId(requireText(item, "targetParameterIds[]")));
        }
        return List.copyOf(ids);
    }

    static OptionalInt optionalNullableInt(final Object raw, final String name) {
        if (raw == null) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(requireInt(raw, name));
    }

    static AnimationFormScope parseFormScope(final Object raw) {
        final String name = requireText(raw, "scope");
        try {
            return AnimationFormScope.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid scope: " + name, failure);
        }
    }

    static List<AnimationFormPoint> parseFormPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("points must be a non-empty array");
        }
        final List<AnimationFormPoint> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("points entry must be an object");
            }
            final float x = (float) requireDouble(map.get("x"), "point.x");
            final float y = (float) requireDouble(map.get("y"), "point.y");
            points.add(new AnimationFormPoint(x, y));
        }
        return points;
    }

    static Map<String, Object> projectFormObjectTrack(
            final AnimationFormObjectSnapshot snapshot,
            final boolean includeSampledInterpolation,
            final boolean includeLegacyPoints) {
        final AnimationFormObjectTrack track = snapshot.track();
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("objectGuid", track.objectGuid());
        out.put("objectName", track.objectName());
        out.put("scope", track.scope().name());
        out.put("parentDeformerGuid", track.parentDeformerGuid().orElse(null));
        out.put("topologyMatched", track.topologyMatched().orElse(null));
        out.put(
                "keyframes",
                track.keyframes().stream()
                        .map(kf -> projectFormKeyframe(kf, includeLegacyPoints))
                        .toList());
        out.put(
                "timeRemapping",
                snapshot.timeRemappingAttribute()
                        .map(attr -> McpAnimationProjection.projectAttribute(attr, true, false))
                        .orElse(null));
        if (includeSampledInterpolation) {
            final Map<String, Object> projectedState = snapshot.interpolatedFormState()
                    .map(McpAnimationValueCodec::projectFormState)
                    .orElse(null);
            if (includeLegacyPoints) {
                out.put("interpolatedForm", projectedState != null ? projectedState.get("points") : null);
            }
            out.put("interpolatedFormState", projectedState);
        }
        return out;
    }

    static Map<String, Object> projectFormKeyframe(
            final AnimationFormKeyframe keyframe, final boolean includeLegacyPoints) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("frame", keyframe.frame());
        final Map<String, Object> targetStateMap = keyframe.targetState()
                .map(McpAnimationValueCodec::projectFormState)
                .orElse(null);
        final Map<String, Object> originalStateMap = keyframe.originalState()
                .map(McpAnimationValueCodec::projectFormState)
                .orElse(null);
        if (includeLegacyPoints) {
            out.put(
                    "points",
                    targetStateMap != null ? targetStateMap.get("points") : projectFormPoints(keyframe.points()));
            out.put(
                    "originalPoints",
                    originalStateMap != null
                            ? originalStateMap.get("points")
                            : projectFormPoints(keyframe.originalPoints()));
        }
        if (targetStateMap != null) {
            out.put("targetState", targetStateMap);
        }
        if (originalStateMap != null) {
            out.put("originalState", originalStateMap);
        }
        return out;
    }

    static Map<String, Object> projectFormState(final AnimationFormState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", projectFormPoints(state.points()));
        state.drawOrder().ifPresent(value -> out.put("drawOrder", value));
        state.opacity().ifPresent(value -> out.put("opacity", value));
        state.multiplyColor().ifPresent(value -> out.put("multiplyColor", projectFormColor(value)));
        state.screenColor().ifPresent(value -> out.put("screenColor", projectFormColor(value)));
        state.rotation().ifPresent(value -> out.put("rotation", projectRotationDeformerForm(value)));
        state.artPathPoints().ifPresent(value -> out.put("artPathPoints", projectArtPathPoints(value)));
        return out;
    }

    static Map<String, Object> projectFormColor(final Color color) {
        return Map.of("red", color.red(), "green", color.green(), "blue", color.blue(), "alpha", color.alpha());
    }

    static Map<String, Object> projectRotationDeformerForm(final RotationDeformerForm rotation) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("angle", rotation.angle());
        out.put("originX", rotation.originX());
        out.put("originY", rotation.originY());
        out.put("scale", rotation.scale());
        out.put("reflectedX", rotation.reflectedX());
        out.put("reflectedY", rotation.reflectedY());
        return out;
    }

    static List<Map<String, Object>> projectArtPathPoints(final List<ArtPathPoint> points) {
        return points.stream()
                .map(pt -> {
                    final Map<String, Object> entry = new LinkedHashMap<>();
                    pt.pointId().ifPresent(id -> entry.put("pointId", id));
                    entry.put("x", pt.position().x());
                    entry.put("y", pt.position().y());
                    entry.put("width", pt.width());
                    entry.put("opacity", pt.opacity());
                    entry.put("color", projectFormColor(pt.color()));
                    entry.put("corner", pt.corner());
                    return entry;
                })
                .toList();
    }

    static boolean hasExtendedFormPatchArgs(final Map<String, Object> args) {
        return args.get("drawOrder") != null
                || args.get("opacity") != null
                || args.get("multiplyColor") != null
                || args.get("screenColor") != null
                || args.get("rotation") != null
                || args.get("artPathPoints") != null;
    }

    static AnimationFormPatch parseFormPatch(final Map<String, Object> args) {
        final AnimationFormPatch.Builder builder = AnimationFormPatch.builder();
        if (args.get("points") != null) {
            builder.points(parseFormPoints(args.get("points")));
        }
        if (args.get("drawOrder") != null) {
            builder.drawOrder(requireInt(args.get("drawOrder"), "drawOrder"));
        }
        if (args.get("opacity") != null) {
            builder.opacity((float) requireDouble(args.get("opacity"), "opacity"));
        }
        if (args.get("multiplyColor") != null) {
            builder.multiplyColor(parseFormColor(args.get("multiplyColor"), "multiplyColor"));
        }
        if (args.get("screenColor") != null) {
            builder.screenColor(parseFormColor(args.get("screenColor"), "screenColor"));
        }
        if (args.get("rotation") != null) {
            builder.rotation(parseRotationDeformerForm(args.get("rotation")));
        }
        if (args.get("artPathPoints") != null) {
            builder.artPathPoints(parseArtPathPoints(args.get("artPathPoints")));
        }
        return builder.build();
    }

    static Color parseFormColor(final Object raw, final String fieldName) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(fieldName + " must be an object");
        }
        final float red = (float) requireDouble(map.get("red"), fieldName + ".red");
        final float green = (float) requireDouble(map.get("green"), fieldName + ".green");
        final float blue = (float) requireDouble(map.get("blue"), fieldName + ".blue");
        final float alpha =
                map.get("alpha") != null ? (float) requireDouble(map.get("alpha"), fieldName + ".alpha") : 1.0f;
        return new Color(red, green, blue, alpha);
    }

    static RotationDeformerForm parseRotationDeformerForm(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("rotation must be an object");
        }
        return new RotationDeformerForm(
                (float) requireDouble(map.get("angle"), "rotation.angle"),
                (float) requireDouble(map.get("originX"), "rotation.originX"),
                (float) requireDouble(map.get("originY"), "rotation.originY"),
                (float) requireDouble(map.get("scale"), "rotation.scale"),
                requireBool(map.get("reflectedX"), "rotation.reflectedX"),
                requireBool(map.get("reflectedY"), "rotation.reflectedY"));
    }

    static List<ArtPathPoint> parseArtPathPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("artPathPoints must be a non-empty array");
        }
        final List<ArtPathPoint> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("artPathPoints entry must be an object");
            }
            final Optional<String> pointId = Optional.ofNullable(optionalText(map.get("pointId")));
            final float x = (float) requireDouble(map.get("x"), "artPathPoint.x");
            final float y = (float) requireDouble(map.get("y"), "artPathPoint.y");
            final float width = (float) requireDouble(map.get("width"), "artPathPoint.width");
            final float opacity = (float) requireDouble(map.get("opacity"), "artPathPoint.opacity");
            final Color color = map.get("color") != null
                    ? parseFormColor(map.get("color"), "artPathPoint.color")
                    : ArtPathPoint.DEFAULT_COLOR;
            final boolean corner = Boolean.TRUE.equals(map.get("corner"));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return result;
    }

    static List<Map<String, Object>> projectFormPoints(final List<AnimationFormPoint> points) {
        return points.stream()
                .map(pt -> Map.<String, Object>of("x", pt.x(), "y", pt.y()))
                .toList();
    }
}
