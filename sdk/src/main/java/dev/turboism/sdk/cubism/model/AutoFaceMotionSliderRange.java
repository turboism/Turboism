package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Inclusive integer value range for Cubism's Auto Facial Motion strength sliders (typically
 * {@code 0..25}).
 *
 * @param min inclusive minimum slider value
 * @param max inclusive maximum slider value
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceMotionSliderRange(int min, int max) {

    /**
     * Validates that {@code min} does not exceed {@code max}.
     *
     * @param min inclusive minimum slider value
     * @param max inclusive maximum slider value
     */
    public AutoFaceMotionSliderRange {
        if (min > max) {
            throw new IllegalArgumentException("min (" + min + ") must not exceed max (" + max + ")");
        }
    }
}
