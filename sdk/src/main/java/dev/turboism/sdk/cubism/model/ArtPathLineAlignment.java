package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Stroke alignment relative to the ArtPath spline curve ({@code LineAlignment}). */
@CubismEditor(from = "5.0.00")
public enum ArtPathLineAlignment {
    /** Stroke is centered on the ArtPath curve. */
    CENTER,
    /** Stroke is aligned to the left (counter-clockwise) side of the ArtPath curve. */
    LEFT_CCW,
    /** Stroke is aligned to the right (counter-clockwise) side of the ArtPath curve. */
    RIGHT_CCW
}
