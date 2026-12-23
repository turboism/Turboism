package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Keyform update scope used by Cubism's Apply 3D Rotation Expression ({@code KeyformFilterKind}).
 */
@CubismEditor(from = "5.1.00")
public enum Rotate3DKeyformScope {
    /** Updates all nine XY keyforms. */
    ALL_KEYFORMS,
    /** Updates only X-direction keyforms. */
    X_DIRECTION,
    /** Updates only Y-direction keyforms. */
    Y_DIRECTION,
    /** Updates only the four diagonal corner keyforms. */
    CORNERS
}
