package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Kind of Cubism 5.2+ Animation Parameter Controller handle.
 */
@CubismEditor(from = "5.2.00")
public enum ParameterControllerKind {
    /** Single-point Controller ({@code SinglePointParamCtrlMarkerSource}). */
    SINGLE_POINT,
    /** Direction Controller with start and end points ({@code LineParamCtrlMarkerSource}). */
    DIRECTION
}
