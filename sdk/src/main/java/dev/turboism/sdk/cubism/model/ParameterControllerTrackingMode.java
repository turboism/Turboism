package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Tracked-target mode of a Cubism 5.2+ Animation Parameter Controller.
 *
 * <p>Every mode is available from Cubism 5.2.00; the before-start and after-end contact clamps
 * only exist for {@link #AIM} and {@link #AREA_POSITION}.</p>
 */
@CubismEditor(from = "5.2.00")
public enum ParameterControllerTrackingMode {
    /** Follows the canvas position of a single-point controller. */
    SINGLE_POINT_POSITION,
    /** Follows the start-to-end direction of a direction (line) controller. */
    DIRECTION,
    /** Aims at a single-point controller and clamps contact before tracking starts. */
    AIM,
    /** Follows the area of a direction (line) controller and clamps contact after tracking ends. */
    AREA_POSITION;

    /**
     * Returns whether this mode exposes the before-start and after-end contact clamps.
     *
     * @return {@code true} for {@link #AIM} and {@link #AREA_POSITION}
     */
    public boolean contactClampSupported() {
        return this == AIM || this == AREA_POSITION;
    }
}
