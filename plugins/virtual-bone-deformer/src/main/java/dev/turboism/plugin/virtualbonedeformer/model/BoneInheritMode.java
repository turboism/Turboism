package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Spine 2D-compatible bone transform inheritance modes controlling how a child bone inherits
 * rotation, reflection, and scale from its parent.
 */
public enum BoneInheritMode {
    /** Inherit parent translation, rotation, reflection, and scale. */
    NORMAL,
    /** Inherit only parent translation; ignore parent rotation, reflection, and scale. */
    ONLY_TRANSLATION,
    /** Inherit parent translation and scale, but ignore parent rotation and reflection. */
    NO_ROTATION_OR_REFLECTION,
    /** Inherit parent translation and rotation, but ignore parent scale (preserving reflection). */
    NO_SCALE,
    /** Inherit parent translation and rotation, ignoring parent scale and reflection. */
    NO_SCALE_OR_REFLECTION
}
