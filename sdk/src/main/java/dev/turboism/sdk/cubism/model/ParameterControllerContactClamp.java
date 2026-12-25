package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Before-start and after-end contact clamps of a Cubism 5.2+ Animation Parameter Controller
 * {@link ParameterControllerTrackingMode#AIM} or
 * {@link ParameterControllerTrackingMode#AREA_POSITION} tracking configuration.
 *
 * <p>Both clamps are enabled when a controller update omits them, matching the host default.</p>
 *
 * @param beforeStart whether contact is clamped before tracking starts
 * @param afterEnd whether contact is clamped after tracking ends
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerContactClamp(boolean beforeStart, boolean afterEnd) {

    /** Clamp state the host applies when an update omits it: both clamps enabled. */
    public static final ParameterControllerContactClamp DEFAULT = new ParameterControllerContactClamp(true, true);
}
