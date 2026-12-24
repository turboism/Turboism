package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Host implementation kind of a Cubism 5.2+ Animation Parameter Controller control point.
 */
@CubismEditor(from = "5.2.00")
public enum ParameterControllerPointKind {
    /** ArtMesh triangle-bound control point ({@code ArtMeshParamCtrlPoint}); eligible for effectors. */
    ART_MESH,
    /** Canvas-coordinate drag control point ({@code InstantDragEditPoint}). */
    INSTANT_DRAG,
    /** Unrecognized or future host control-point subtype observed during read. */
    OTHER
}
