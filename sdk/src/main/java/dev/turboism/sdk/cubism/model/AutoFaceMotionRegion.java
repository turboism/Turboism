package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Seven facial motion intensity regions exposed by Cubism's Auto Generation of Facial Motion
 * ({@code autoface}) XY slider controls on Cubism 5.0.00+.
 */
@CubismEditor(from = "5.0.00")
public enum AutoFaceMotionRegion {
    /** Face base region (drives face and ear deformers). */
    FACE,
    /** Eye region (drives left and right eye deformers). */
    EYE,
    /** Eyebrow region (drives left and right brow deformers). */
    BROW,
    /** Ear region (drives left and right ear deformers). */
    EAR,
    /** Mouth region (drives mouth deformer). */
    MOUTH,
    /** Negative-direction nose region (drives nose deformer). */
    NOSE_MINUS,
    /** Positive-direction nose region (drives nose deformer). */
    NOSE_PLUS
}
