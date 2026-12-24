package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Evaluated auto-Yure configuration of one parameter binding on one Warp Deformer.
 *
 * <p>Mirrors the Editor's {@code AutoYureConfig} projection: left/right
 * deformation configs, sync flag, root direction, and flip flag.</p>
 */
@CubismEditor(from = "5.1.00")
public interface AutoYureConfig {

    /**
     * Returns the left-side deformation configuration.
     *
     * @return the left
     */
    YureDeformConfig left();

    /**
     * Returns the right-side deformation configuration.
     *
     * @return the right
     */
    YureDeformConfig right();

    /**
     * Whether the left and right deformations are kept in sync.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean syncLeftRight();

    /**
     * Returns the direction of the auto-Yure root.
     *
     * @return the root direction
     */
    YureRootDirection rootDirection();

    /**
     * Whether the deformation output is flipped.
     *
     * @return {@code true} if is flip, otherwise {@code false}
     */
    boolean isFlip();

    /**
     * Immutable configuration specification for one auto-Yure parameter binding.
     *
     * @param left left-side deformation configuration
     * @param right right-side deformation configuration
     * @param syncLeftRight whether left and right deformations stay in sync
     * @param rootDirection anchor direction of the auto-Yure root
     * @param isFlip whether the deformation output is flipped
     */
    @CubismEditor(from = "5.1.00")
    record Spec(
            YureDeformConfig.Spec left,
            YureDeformConfig.Spec right,
            boolean syncLeftRight,
            YureRootDirection rootDirection,
            boolean isFlip)
            implements AutoYureConfig {

        /**
         * Validates that required left/right configs and root direction are present.
         *
         * @param left left-side deformation configuration
         * @param right right-side deformation configuration
         * @param syncLeftRight whether left and right deformations stay in sync
         * @param rootDirection anchor direction of the auto-Yure root
         * @param isFlip whether the deformation output is flipped
         */
        public Spec {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(rootDirection, "rootDirection");
        }
    }
}
