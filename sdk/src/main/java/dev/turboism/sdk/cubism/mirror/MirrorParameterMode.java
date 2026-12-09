package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Strategy mapping one bound parameter from the source object to its mirrored partner.
 */
@CubismEditor
public enum MirrorParameterMode {
    /** Bind both mirrored objects to the exact same parameter. */
    SAME_PARAMETER,

    /** Map to a distinct existing counterpart parameter on the model. */
    EXISTING_COUNTERPART,

    /** Automatically create a new counterpart parameter during setup or sync. */
    CREATE_COUNTERPART,

    /** Do not synchronize bindings for this parameter. */
    UNMAPPED
}
