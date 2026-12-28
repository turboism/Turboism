package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Local bone transform channel driven by a Cubism parameter.
 */
public enum ParameterBoneChannel {
    /** Local X translation delta. */
    X,
    /** Local Y translation delta. */
    Y,
    /** Local rotation delta in degrees. */
    ROTATION,
    /** Local X scale delta. */
    SCALE_X,
    /** Local Y scale delta. */
    SCALE_Y,
    /** Local X shear delta in degrees. */
    SHEAR_X,
    /** Local Y shear delta in degrees. */
    SHEAR_Y
}
