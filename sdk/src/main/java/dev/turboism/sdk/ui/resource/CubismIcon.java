package dev.turboism.sdk.ui.resource;

/**
 * Reviewed native object-icon meanings, independent of host resource paths and themes.
 *
 * <p>A key is not a capability claim. Runtime selects and validates the installed host's
 * resource; plugins must retain a localized textual fallback.</p>
 */
public enum CubismIcon {
    /** Art mesh option. */
    ART_MESH,
    /** Warp deformer option. */
    WARP_DEFORMER,
    /** Rotation deformer option. */
    ROTATION_DEFORMER,
    /** Part option. */
    PART,
    /** Lock option. */
    LOCK,
    /** Lock placeholder option. */
    LOCK_PLACEHOLDER,
    /** Parameter option. */
    PARAMETER,
    /** Project option. */
    PROJECT,
    /** Inspector option. */
    INSPECTOR,
    /** Scene option. */
    SCENE,
    /** Timeline option. */
    TIMELINE,
    /** Log option. */
    LOG,
    /** Tree option. */
    TREE,
    /** Parameter inspector option. */
    PARAMETER_INSPECTOR,
    /** Resource option. */
    RESOURCE
}
