package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Request to adjust one or more of Cubism's 7-region XY Auto Facial Motion strength sliders
 * inside native Editor Undo ({@code AutoFaceDeformerSliderUndo}) without re-running ONNX
 * inference.
 *
 * @param xIntensities optional X-axis region strength updates ({@code 0..25})
 * @param yIntensities optional Y-axis region strength updates ({@code 0..25})
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceMotionSliderAdjustmentRequest(
        Map<AutoFaceMotionRegion, Integer> xIntensities, Map<AutoFaceMotionRegion, Integer> yIntensities) {

    /** Minimum allowed integer strength value on Cubism's native motion sliders. */
    public static final int MIN_INTENSITY = 0;

    /** Maximum allowed integer strength value on Cubism's native motion sliders. */
    public static final int MAX_INTENSITY = 25;

    /**
     * Validates that at least one region intensity is specified and that all values fall within
     * {@code [0, 25]}.
     *
     * @param xIntensities X-axis region strength updates (may be empty or {@code null})
     * @param yIntensities Y-axis region strength updates (may be empty or {@code null})
     */
    public AutoFaceMotionSliderAdjustmentRequest {
        xIntensities = copyAndValidate(xIntensities, "xIntensities");
        yIntensities = copyAndValidate(yIntensities, "yIntensities");
        if (xIntensities.isEmpty() && yIntensities.isEmpty()) {
            throw new IllegalArgumentException("At least one xIntensities or yIntensities entry must be provided");
        }
    }

    private static Map<AutoFaceMotionRegion, Integer> copyAndValidate(
            final Map<AutoFaceMotionRegion, Integer> source, final String name) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        final EnumMap<AutoFaceMotionRegion, Integer> copy = new EnumMap<>(AutoFaceMotionRegion.class);
        for (final Map.Entry<AutoFaceMotionRegion, Integer> entry : source.entrySet()) {
            final AutoFaceMotionRegion region = Objects.requireNonNull(entry.getKey(), name + ".region");
            final Integer value = Objects.requireNonNull(entry.getValue(), name + "." + region.name());
            if (value < MIN_INTENSITY || value > MAX_INTENSITY) {
                throw new IllegalArgumentException(name + "." + region.name() + " must be between " + MIN_INTENSITY
                        + " and " + MAX_INTENSITY + ", got " + value);
            }
            copy.put(region, value);
        }
        return Collections.unmodifiableMap(copy);
    }
}
