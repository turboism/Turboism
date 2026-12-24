package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Evaluated deformation configuration of one side of an auto-Yure binding.
 *
 * <p>Values mirror the Editor's {@code YureDeformConfig} projection:
 * scale percent X/Y, expand scale, and decay level.</p>
 */
@CubismEditor(from = "5.1.00")
public interface YureDeformConfig {

    /**
     * Returns the horizontal scale percent applied to this side.
     *
     * @return the scale percent x
     */
    float scalePercentX();

    /**
     * Returns the vertical scale percent applied to this side.
     *
     * @return the scale percent y
     */
    float scalePercentY();

    /**
     * Returns the expand scale applied to this side.
     *
     * @return the expand scale
     */
    float expandScale();

    /**
     * Returns the decay level applied to this side.
     *
     * @return the decay level
     */
    double decayLevel();

    /**
     * Immutable deformation configuration specification for one side of an auto-Yure binding.
     *
     * @param scalePercentX horizontal deformation scale percentage (must be finite)
     * @param scalePercentY vertical deformation scale percentage (must be finite)
     * @param expandScale expand scale applied to this side (must be finite)
     * @param decayLevel decay level applied to this side (must be finite)
     */
    @CubismEditor(from = "5.1.00")
    record Spec(float scalePercentX, float scalePercentY, float expandScale, double decayLevel)
            implements YureDeformConfig {

        /**
         * Validates that all deformation configuration values are finite numbers.
         *
         * @param scalePercentX horizontal deformation scale percentage
         * @param scalePercentY vertical deformation scale percentage
         * @param expandScale expand scale applied to this side
         * @param decayLevel decay level applied to this side
         */
        public Spec {
            if (!Float.isFinite(scalePercentX)
                    || !Float.isFinite(scalePercentY)
                    || !Float.isFinite(expandScale)
                    || !Double.isFinite(decayLevel)) {
                throw new IllegalArgumentException("Auto-Yure deformation configuration values must be finite.");
            }
        }
    }
}
