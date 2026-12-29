package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Package-private host value decoding helpers for {@link EditorTimelineAccessCore}. */
final class EditorTimelineValueCodec {

    private EditorTimelineValueCodec() {}

    static Point2 point2Value(final EditorTimelineCallSites handles, final Object rawVector, final String label) {
        if (!handles.classCheck("cubism.editor-model.vector2.class").isInstance(rawVector)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        final float x = floatValue(handles.sceneMovie().vector2X().invoke(rawVector), label + " X");
        final float y = floatValue(handles.sceneMovie().vector2Y().invoke(rawVector), label + " Y");
        return new Point2(x, y);
    }

    static float[] pointValueOf(final EditorTimelineCallSites handles, final Object attribute, final int frame) {
        final Object rawValue = handles.trackCurve().attrValue().invoke(attribute, frame);
        if (handles.sceneMovie().vector2Class().isInstance(rawValue)) {
            return new float[] {
                floatValue(handles.sceneMovie().vector2X().invoke(rawValue), "Editor point X"),
                floatValue(handles.sceneMovie().vector2Y().invoke(rawValue), "Editor point Y")
            };
        }
        throw new IllegalStateException("Editor animation keyframe point value is invalid.");
    }

    static AnimationCurveType curveType(final EditorTimelineCallSites handles, final Object rawType) {
        if (sameInstance(handles, rawType, "cubism.editor-model.curve-type.linear")) {
            return AnimationCurveType.LINEAR;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.curve-type.bezier")) {
            return AnimationCurveType.BEZIER;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.curve-type.smooth")) {
            return AnimationCurveType.SMOOTH;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.curve-type.step")) {
            return AnimationCurveType.STEP;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.curve-type.inverse-step")) {
            return AnimationCurveType.INVERSE_STEP;
        }
        throw new IllegalStateException("Editor animation curve type is invalid.");
    }

    static AnimationTargetVersion animationTargetVersion(
            final EditorTimelineCallSites handles, final Object rawVersion) {
        if (sameInstance(handles, rawVersion, "cubism.editor-model.anim-target-version.unselected")) {
            return AnimationTargetVersion.UNSELECTED;
        }
        if (sameInstance(handles, rawVersion, "cubism.editor-model.anim-target-version.for-movie")) {
            return AnimationTargetVersion.FOR_MOVIE;
        }
        if (sameInstance(handles, rawVersion, "cubism.editor-model.anim-target-version.for-unity-sdk")) {
            return AnimationTargetVersion.FOR_UNITY_SDK;
        }
        if (sameInstance(handles, rawVersion, "cubism.editor-model.anim-target-version.for-sdk")) {
            return AnimationTargetVersion.FOR_SDK;
        }
        if (sameInstance(handles, rawVersion, "cubism.editor-model.anim-target-version.for-ae-plugin")) {
            return AnimationTargetVersion.FOR_AE_PLUGIN;
        }
        throw new IllegalStateException("Editor animation target version is invalid.");
    }

    static AnimationFrameIndexType frameIndexType(final EditorTimelineCallSites handles, final Object rawType) {
        if (sameInstance(handles, rawType, "cubism.editor-model.frame-index-type.zero-index")) {
            return AnimationFrameIndexType.ZERO_INDEX;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.frame-index-type.one-index")) {
            return AnimationFrameIndexType.ONE_INDEX;
        }
        throw new IllegalStateException("Editor animation frame index type is invalid.");
    }

    static Color colorValue(final EditorTimelineCallSites handles, final Object rawColor, final String label) {
        if (!handles.sceneMovie().colorClass().isInstance(rawColor)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        final float red = floatValue(handles.sceneMovie().colorRed().invoke(rawColor), label + " red");
        final float green = floatValue(handles.sceneMovie().colorGreen().invoke(rawColor), label + " green");
        final float blue = floatValue(handles.sceneMovie().colorBlue().invoke(rawColor), label + " blue");
        final float alpha = floatValue(handles.sceneMovie().colorAlpha().invoke(rawColor), label + " alpha");
        return new Color(red, green, blue, alpha);
    }

    static Object hostColor(final EditorTimelineCallSites handles, final Color color) {
        validateUnitColor(color);
        return handles.animation().newColorCreate().construct(color.red(), color.green(), color.blue(), color.alpha());
    }

    static void validateUnitColor(final Color color) {
        Objects.requireNonNull(color, "background");
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException("background color channels must be in [0.0, 1.0]");
        }
    }

    static boolean sameColor(final Color actual, final Color expected) {
        final float tolerance = 1.0f / 255.0f + 1.0e-4f;
        return Math.abs(actual.red() - expected.red()) <= tolerance
                && Math.abs(actual.green() - expected.green()) <= tolerance
                && Math.abs(actual.blue() - expected.blue()) <= tolerance
                && Math.abs(actual.alpha() - expected.alpha()) <= tolerance;
    }

    static boolean sameInstance(final EditorTimelineCallSites handles, final Object value, final String fieldAlias) {
        return value != null && value == handles.staticFieldHandle(fieldAlias).readStatic();
    }

    static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return List.copyOf(list);
    }

    static List<Object> objectArray(final Object value, final String label) {
        if (!(value instanceof Object[] array)) {
            throw new IllegalStateException("Editor animation value is unavailable: " + label);
        }
        return List.of(array);
    }

    static List<Integer> intArray(final Object value, final String label) {
        final int[] frames = rawIntArray(value, label);
        final List<Integer> result = new ArrayList<>(frames.length);
        for (int frame : frames) {
            result.add(frame);
        }
        return List.copyOf(result);
    }

    static int[] rawIntArray(final Object value, final String label) {
        if (!(value instanceof int[] array)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return array;
    }

    static String text(final Object value, final String label) {
        if (!(value instanceof String result) || result.isBlank()) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return result;
    }

    static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return result;
    }

    static int intValue(final Object value, final String label) {
        if (!(value instanceof Integer result)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return result;
    }

    static float floatValue(final Object value, final String label) {
        if (!(value instanceof Float result) || !Float.isFinite(result)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return result;
    }

    static double doubleValue(final Object value, final String label) {
        if (!(value instanceof Number result) || !Double.isFinite(result.doubleValue())) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return result.doubleValue();
    }
}
