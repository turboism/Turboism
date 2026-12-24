package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Semantic anatomical slots recognized by Cubism Editor's Automatic Deformer Generation
 * ({@code autoDeformerCreate}, Cubism 5.1.00+).
 */
@CubismEditor(from = "5.1.00")
public enum AutoDeformerSlot {
    /** Lower body deformer slot. */
    LOWER_BODY,
    /** Upper body Z-rotation deformer slot. */
    UPPER_BODY_Z,
    /** Upper body Y-tilt deformer slot. */
    UPPER_BODY_Y,
    /** Breathing deformer slot. */
    BREATH,
    /** Right arm rotation deformer slot. */
    RIGHT_ARM_ROT,
    /** Left arm rotation deformer slot. */
    LEFT_ARM_ROT,
    /** Neck position deformer slot. */
    NECK_POS,
    /** Neck deformer slot. */
    NECK,
    /** Face rotation deformer slot. */
    FACE_ROT,
    /** Face warp deformer slot. */
    FACE,
    /** Nose deformer slot. */
    NOSE,
    /** Mouth deformer slot. */
    MOUTH,
    /** Right ear deformer slot. */
    RIGHT_EAR,
    /** Left ear deformer slot. */
    LEFT_EAR,
    /** Right eyebrow warp deformer slot. */
    RIGHT_EYE_BROWS,
    /** Right eyebrow position deformer slot. */
    RIGHT_EYE_BROWS_POS,
    /** Right eyebrow rotation deformer slot. */
    RIGHT_EYE_BROWS_ROT,
    /** Left eyebrow warp deformer slot. */
    LEFT_EYE_BROWS,
    /** Left eyebrow position deformer slot. */
    LEFT_EYE_BROWS_POS,
    /** Left eyebrow rotation deformer slot. */
    LEFT_EYE_BROWS_ROT,
    /** Right eye deformer slot. */
    RIGHT_EYE,
    /** Right eyeball deformer slot. */
    RIGHT_EYE_BALL,
    /** Left eye deformer slot. */
    LEFT_EYE,
    /** Left eyeball deformer slot. */
    LEFT_EYE_BALL,
    /** Unassigned slot (ignored by automatic deformer creation). */
    NOTHING
}
