package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Target-assessor evaluation mode for a Cubism 5.2+ Animation Parameter Controller
 * ({@code AParamCtrlTargetAssessor}).
 */
@CubismEditor(from = "5.2.00")
public enum ParameterControllerAssessorMode {

    /** Single-point controller tracking a single-point target marker ({@code SinglePointPositionParamCtrlTargetAssessor}). */
    SINGLE_POINT_POSITION,

    /** Direction (line) controller tracking a direction (line) target marker ({@code DirectionParamCtrlTargetAssessor}). */
    DIRECTION,

    /** Direction (line) controller aiming at a single-point target marker ({@code AimParamCtrlTargetAssessor}). */
    AIM,

    /** Single-point controller tracking position along a direction (line) target marker ({@code AreaPositionParamCtrlTargetAssessor}). */
    AREA_POSITION
}
