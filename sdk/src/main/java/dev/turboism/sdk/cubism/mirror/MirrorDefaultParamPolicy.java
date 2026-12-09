package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Default policy applied when a user binds a brand-new parameter to either mirrored object later.
 */
@CubismEditor
public enum MirrorDefaultParamPolicy {
    /** Bind the mirrored partner to the same parameter. */
    SAME_PARAMETER,

    /** Map to an inferred existing L/R counterpart if present, otherwise use the same parameter. */
    AUTO_PAIR_OR_SAME,

    /** Map to an existing L/R counterpart or create one automatically if absent. */
    AUTO_CREATE_COUNTERPART
}
