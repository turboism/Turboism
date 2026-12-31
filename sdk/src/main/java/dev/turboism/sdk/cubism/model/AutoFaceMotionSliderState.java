package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Snapshot of Cubism's 7-region XY Auto Facial Motion strength sliders and whether a live
 * post-generation adjustment session is active for the current model.
 *
 * @param sessionActive {@code true} when a live {@code generateMotion} session is active and
 *     accepting slider adjustments without re-running ONNX inference
 * @param range inclusive integer range accepted by the native sliders
 * @param xIntensities current X-axis strength values keyed by facial motion region
 * @param yIntensities current Y-axis strength values keyed by facial motion region
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceMotionSliderState(
        boolean sessionActive,
        AutoFaceMotionSliderRange range,
        Map<AutoFaceMotionRegion, Integer> xIntensities,
        Map<AutoFaceMotionRegion, Integer> yIntensities) {

    /**
     * Validates non-null components and defensively copies intensity maps.
     *
     * @param sessionActive whether an active slider session is bound to the current model
     * @param range inclusive slider range
     * @param xIntensities X-axis intensities per region
     * @param yIntensities Y-axis intensities per region
     */
    public AutoFaceMotionSliderState {
        Objects.requireNonNull(range, "range");
        xIntensities = copyIntensities(xIntensities, "xIntensities");
        yIntensities = copyIntensities(yIntensities, "yIntensities");
    }

    private static Map<AutoFaceMotionRegion, Integer> copyIntensities(
            final Map<AutoFaceMotionRegion, Integer> source, final String name) {
        Objects.requireNonNull(source, name);
        final EnumMap<AutoFaceMotionRegion, Integer> copy = new EnumMap<>(AutoFaceMotionRegion.class);
        for (final Map.Entry<AutoFaceMotionRegion, Integer> entry : source.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), name + ".region"),
                    Objects.requireNonNull(entry.getValue(), name + ".value"));
        }
        return Collections.unmodifiableMap(copy);
    }
}
