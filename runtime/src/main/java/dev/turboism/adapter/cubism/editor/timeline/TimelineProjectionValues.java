package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/** Value records and Bezier handle projection helpers shared across timeline projections. */
final class TimelineProjectionValues {

    private TimelineProjectionValues() {}

    static HandleData handleData(final EditorTimelineAccessCore core, final Object controlPoint) {
        if (controlPoint == null) {
            return null;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-ctrl-point.class",
                controlPoint,
                "Editor animation bezier control point is invalid.");
        return new HandleData(
                core.floatValue(
                        core.handles().trackCurve().bezierCtrlPointPos().invoke(controlPoint),
                        "Editor animation bezier handle frame"),
                core.doubleValue(
                        core.handles().trackCurve().bezierCtrlPointValue().invoke(controlPoint),
                        "Editor animation bezier handle value"),
                core.flag(
                        core.handles().trackCurve().bezierCtrlPointCorner().invoke(controlPoint),
                        "Editor animation bezier handle corner flag"));
    }

    static Optional<AnimationBezierHandle> bezierHandle(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        final HandleData handle = handleData(core, controlPoint);
        return handle == null
                ? Optional.empty()
                : Optional.of(new AnimationBezierHandle(handle.frame(), handle.value(), handle.corner()));
    }

    interface KeyframeRemap {
        KeyData apply(KeyData key, int newFrame);
    }

    /** Live keyframe snapshot used by move/copy transforms. */
    record KeyData(
            int frame,
            double value,
            float pointX,
            float pointY,
            AnimationCurveType curveType,
            HandleData inHandle,
            HandleData outHandle,
            Boolean forceFixSmoothHandle,
            Boolean pointCorner) {
        boolean hasHandles() {
            return inHandle != null || outHandle != null;
        }

        boolean hasBezierState() {
            return hasHandles() || forceFixSmoothHandle != null;
        }

        boolean hasPointCorner() {
            return pointCorner != null;
        }

        /** Translates the key and its handles by the same frame delta. */
        KeyData shiftedTo(final int newFrame) {
            final double delta = newFrame - (double) frame;
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.shifted(delta),
                    outHandle == null ? null : outHandle.shifted(delta),
                    forceFixSmoothHandle,
                    pointCorner);
        }

        /** Scales the key position and its handle times around the origin. */
        KeyData scaledTo(final int newFrame, final int originFrame, final double factor) {
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.scaled(originFrame, factor),
                    outHandle == null ? null : outHandle.scaled(originFrame, factor),
                    forceFixSmoothHandle,
                    pointCorner);
        }
    }

    /** Stored bezier handle pair, smooth-handle lock, and point corner flag used by template capture/decode. */
    record TemplateBezierState(
            HandleData inHandle, HandleData outHandle, Boolean forceFixSmoothHandle, Boolean pointCorner) {}

    /** Buffered sample captured during phase 1 of {@code bakeEvaluatedOnEdt}. */
    record BakedSample(int frame, double value) {}

    /** Projected immutable {@link AnimationKeyframe} view returned by timeline read access. */
    record ProjectedKeyframe(
            int frame,
            OptionalDouble value,
            Optional<Point2> pointValue,
            Optional<AnimationCurveType> curveType,
            Optional<AnimationBezierHandle> inHandle,
            Optional<AnimationBezierHandle> outHandle,
            Optional<Boolean> forceFixSmoothHandle,
            Optional<Boolean> pointCorner)
            implements AnimationKeyframe {}

    /** Stored bezier control point values used to rebuild handles. */
    record HandleData(float frame, double value, boolean corner) {
        HandleData shifted(final double delta) {
            return new HandleData((float) (frame + delta), value, corner);
        }

        HandleData scaled(final int originFrame, final double factor) {
            return new HandleData((float) (originFrame + ((double) frame - originFrame) * factor), value, corner);
        }
    }

    static Point2 point2Value(
            final GeneratedEditorTimelineCallSites handles, final Object rawVector, final String label) {
        if (!handles.sceneMovie().vector2Class().isInstance(rawVector)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        final float x = floatValue(handles.sceneMovie().vector2X().invoke(rawVector), label + " X");
        final float y = floatValue(handles.sceneMovie().vector2Y().invoke(rawVector), label + " Y");
        return new Point2(x, y);
    }

    static float[] pointValueOf(
            final GeneratedEditorTimelineCallSites handles, final Object attribute, final int frame) {
        final Object rawValue = handles.trackCurve().attrValue().invoke(attribute, frame);
        if (handles.sceneMovie().vector2Class().isInstance(rawValue)) {
            return new float[] {
                floatValue(handles.sceneMovie().vector2X().invoke(rawValue), "Editor point X"),
                floatValue(handles.sceneMovie().vector2Y().invoke(rawValue), "Editor point Y")
            };
        }
        throw new IllegalStateException("Editor animation keyframe point value is invalid.");
    }

    static AnimationCurveType curveType(final GeneratedEditorTimelineCallSites handles, final Object rawType) {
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
            final GeneratedEditorTimelineCallSites handles, final Object rawVersion) {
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

    static AnimationFrameIndexType frameIndexType(
            final GeneratedEditorTimelineCallSites handles, final Object rawType) {
        if (sameInstance(handles, rawType, "cubism.editor-model.frame-index-type.zero-index")) {
            return AnimationFrameIndexType.ZERO_INDEX;
        }
        if (sameInstance(handles, rawType, "cubism.editor-model.frame-index-type.one-index")) {
            return AnimationFrameIndexType.ONE_INDEX;
        }
        throw new IllegalStateException("Editor animation frame index type is invalid.");
    }

    static Color colorValue(final GeneratedEditorTimelineCallSites handles, final Object rawColor, final String label) {
        if (!handles.sceneMovie().colorClass().isInstance(rawColor)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        final float red = floatValue(handles.sceneMovie().colorRed().invoke(rawColor), label + " red");
        final float green = floatValue(handles.sceneMovie().colorGreen().invoke(rawColor), label + " green");
        final float blue = floatValue(handles.sceneMovie().colorBlue().invoke(rawColor), label + " blue");
        final float alpha = floatValue(handles.sceneMovie().colorAlpha().invoke(rawColor), label + " alpha");
        return new Color(red, green, blue, alpha);
    }

    static Object hostColor(final GeneratedEditorTimelineCallSites handles, final Color color) {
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

    static boolean sameInstance(
            final GeneratedEditorTimelineCallSites handles, final Object value, final String fieldAlias) {
        return value != null
                && value
                        == TimelineCallSiteRouting.staticFieldHandle(handles, fieldAlias)
                                .readStatic();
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
