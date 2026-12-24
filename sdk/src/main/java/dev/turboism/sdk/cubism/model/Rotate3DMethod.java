package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Euler rotation order used by Cubism's Apply 3D Rotation Expression ({@code CRotate3DExtension}).
 */
@CubismEditor(from = "5.1.00")
public enum Rotate3DMethod {
    /** Applies X rotation followed by Y rotation. */
    XY_ORDER,
    /** Applies Y rotation followed by X rotation. */
    YX_ORDER,
    /** Applies simultaneous XY rotation around an arbitrary axis. */
    ARBITRARY_AXIS
}
