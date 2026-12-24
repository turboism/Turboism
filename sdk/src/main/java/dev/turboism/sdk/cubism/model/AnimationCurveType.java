package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Interpolation curve type recorded for one keyframe's outgoing segment.
 *
 * <p>Mirrors the Cubism curve-type roster; names are compared verbatim.</p>
 */
@CubismEditor
public enum AnimationCurveType {
    /** Linear option. */
    LINEAR,
    /** Bezier option. */
    BEZIER,
    /** Smooth option. */
    SMOOTH,
    /** Step option. */
    STEP,
    /** Inverse step option. */
    INVERSE_STEP
}
