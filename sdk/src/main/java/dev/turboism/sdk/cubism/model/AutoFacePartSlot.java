package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Facial region slots used by Cubism's Auto Generation of Facial Motion ({@code autoface}).
 */
@CubismEditor(from = "5.0.00")
public enum AutoFacePartSlot {
    /** Face base region. */
    FACE,
    /** Left eye region. */
    LEFT_EYE,
    /** Right eye region. */
    RIGHT_EYE,
    /** Left eyeball region (deformer generation stage only). */
    LEFT_EYE_BALL,
    /** Right eyeball region (deformer generation stage only). */
    RIGHT_EYE_BALL,
    /** Left eyebrow region. */
    LEFT_BROW,
    /** Right eyebrow region. */
    RIGHT_BROW,
    /** Left ear region. */
    LEFT_EAR,
    /** Right ear region. */
    RIGHT_EAR,
    /** Mouth region. */
    MOUTH,
    /** Nose region. */
    NOSE
}
