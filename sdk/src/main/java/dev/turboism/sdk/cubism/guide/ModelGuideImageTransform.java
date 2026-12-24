package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable 2D canvas transform for a Model Guide Image.
 *
 * @param translateX horizontal position offset in canvas units
 * @param translateY vertical position offset in canvas units
 * @param scaleX horizontal scale factor (must be finite and positive)
 * @param scaleY vertical scale factor (must be finite and positive)
 * @param rotationDegrees counter-clockwise rotation in degrees
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public record ModelGuideImageTransform(
        float translateX, float translateY, float scaleX, float scaleY, float rotationDegrees) {

    /**
     * Validates finite transform components and strictly positive scales.
     *
     * @param translateX horizontal position offset in canvas units
     * @param translateY vertical position offset in canvas units
     * @param scaleX horizontal scale factor
     * @param scaleY vertical scale factor
     * @param rotationDegrees counter-clockwise rotation in degrees
     */
    public ModelGuideImageTransform {
        if (!Float.isFinite(translateX)) {
            throw new IllegalArgumentException("translateX must be finite: " + translateX);
        }
        if (!Float.isFinite(translateY)) {
            throw new IllegalArgumentException("translateY must be finite: " + translateY);
        }
        if (!Float.isFinite(scaleX) || scaleX <= 0.0f) {
            throw new IllegalArgumentException("scaleX must be finite and > 0: " + scaleX);
        }
        if (!Float.isFinite(scaleY) || scaleY <= 0.0f) {
            throw new IllegalArgumentException("scaleY must be finite and > 0: " + scaleY);
        }
        if (!Float.isFinite(rotationDegrees)) {
            throw new IllegalArgumentException("rotationDegrees must be finite: " + rotationDegrees);
        }
    }

    /**
     * Returns the identity transform at the canvas origin with unit scale and zero rotation.
     *
     * @return identity transform
     */
    public static ModelGuideImageTransform identity() {
        return new ModelGuideImageTransform(0.0f, 0.0f, 1.0f, 1.0f, 0.0f);
    }
}
