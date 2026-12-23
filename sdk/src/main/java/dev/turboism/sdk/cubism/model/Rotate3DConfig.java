package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Configuration of a Cubism Apply 3D Rotation Expression ({@code CRotate3DExtension}).
 */
@CubismEditor(from = "5.1.00")
public interface Rotate3DConfig {

    /**
     * Returns the perspective strength (0 produces an orthographic projection).
     *
     * @return the perspective value
     */
    float perspective();

    /**
     * Returns the virtual camera X position in canvas space.
     *
     * @return the cameraX value
     */
    float cameraX();

    /**
     * Returns the virtual camera Y position in canvas space.
     *
     * @return the cameraY value
     */
    float cameraY();

    /**
     * Returns the rotation center X coordinate in canvas space.
     *
     * @return the centerX value
     */
    float centerX();

    /**
     * Returns the rotation center Y coordinate in canvas space.
     *
     * @return the centerY value
     */
    float centerY();

    /**
     * Returns the Z-direction offset relative to the rotation pivot.
     *
     * @return the zOffset value
     */
    float zOffset();

    /**
     * Returns the maximum 3D deflection angle along X.
     *
     * @return the rotationRangeX value
     */
    float rotationRangeX();

    /**
     * Returns the maximum 3D deflection angle along Y.
     *
     * @return the rotationRangeY value
     */
    float rotationRangeY();

    /**
     * Returns the 3D rotation Euler order.
     *
     * @return the rotationMethod value
     */
    Rotate3DMethod rotationMethod();

    /**
     * Returns {@code true} for Depth Estimation mode, or {@code false} for Flatten mode.
     *
     * @return the depthEstimationEnabled value
     */
    boolean depthEstimationEnabled();

    /**
     * Returns whether Z depth is mirrored left-right across X.
     *
     * @return the symmetryX value
     */
    boolean symmetryX();

    /**
     * Returns whether Z depth is mirrored top-bottom across Y.
     *
     * @return the symmetryY value
     */
    boolean symmetryY();

    /**
     * Returns which keyforms are updated when applying the 3D rotation expression.
     *
     * @return the keyformScope value
     */
    Rotate3DKeyformScope keyformScope();

    /**
     * Immutable authoring specification for a {@link Rotate3DConfig}.
     *
     * @param perspective perspective strength
     * @param cameraX virtual camera X coordinate
     * @param cameraY virtual camera Y coordinate
     * @param centerX rotation center X coordinate
     * @param centerY rotation center Y coordinate
     * @param zOffset Z-direction offset
     * @param rotationRangeX X angle range
     * @param rotationRangeY Y angle range
     * @param rotationMethod Euler rotation method
     * @param depthEstimationEnabled {@code true} for Depth Estimation, {@code false} for Flatten
     * @param symmetryX left-right Z symmetry flag
     * @param symmetryY top-bottom Z symmetry flag
     * @param keyformScope keyform update scope
     */
    @CubismEditor(from = "5.1.00")
    record Spec(
            float perspective,
            float cameraX,
            float cameraY,
            float centerX,
            float centerY,
            float zOffset,
            float rotationRangeX,
            float rotationRangeY,
            Rotate3DMethod rotationMethod,
            boolean depthEstimationEnabled,
            boolean symmetryX,
            boolean symmetryY,
            Rotate3DKeyformScope keyformScope)
            implements Rotate3DConfig {

        /**
         * Validates that all numeric fields are finite and enum fields are non-null.
         *
         * @param perspective the perspective value
         * @param cameraX the cameraX value
         * @param cameraY the cameraY value
         * @param centerX the centerX value
         * @param centerY the centerY value
         * @param zOffset the zOffset value
         * @param rotationRangeX the rotationRangeX value
         * @param rotationRangeY the rotationRangeY value
         * @param rotationMethod the rotationMethod value
         * @param depthEstimationEnabled the depthEstimationEnabled value
         * @param symmetryX the symmetryX value
         * @param symmetryY the symmetryY value
         * @param keyformScope the keyformScope value
         */
        public Spec {
            requireFinite(perspective, "perspective");
            requireFinite(cameraX, "cameraX");
            requireFinite(cameraY, "cameraY");
            requireFinite(centerX, "centerX");
            requireFinite(centerY, "centerY");
            requireFinite(zOffset, "zOffset");
            requireFinite(rotationRangeX, "rotationRangeX");
            requireFinite(rotationRangeY, "rotationRangeY");
            Objects.requireNonNull(rotationMethod, "rotationMethod");
            Objects.requireNonNull(keyformScope, "keyformScope");
        }

        private static void requireFinite(final float value, final String name) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException(name + " must be finite");
            }
        }
    }
}
