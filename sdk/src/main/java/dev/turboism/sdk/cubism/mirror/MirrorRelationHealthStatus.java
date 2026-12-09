package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Live integrity status of an active Mirror Relation inside the open Cubism model.
 */
@CubismEditor
public enum MirrorRelationHealthStatus {
    /** Both endpoints exist and match the verified topology. */
    HEALTHY,

    /** Live synchronization is paused by the user. */
    PAUSED,

    /** Endpoint A is absent from the active model (for example deleted prior to Undo). */
    MISSING_LEFT,

    /** Endpoint B is absent from the active model (for example deleted prior to Undo). */
    MISSING_RIGHT,

    /** Endpoint geometry topology drifted out of 1:1 correspondence. */
    TOPOLOGY_MISMATCH
}
