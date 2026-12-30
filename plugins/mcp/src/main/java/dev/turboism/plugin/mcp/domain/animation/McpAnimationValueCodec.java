package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
}
