package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;

/**
 * Native deformation brush tip shape introduced in Cubism Editor {@code 5.3.00}
 * ({@code BrushShapeType}).
 */
@CubismEditor(from = "5.3.00")
public enum DeformBrushShape {

    /** Circular brush tip ({@code BrushShapeType.CIRCLE}). */
    CIRCLE,

    /** Square brush tip ({@code BrushShapeType.SQUARE}). */
    SQUARE,

    /** Linear brush tip ({@code BrushShapeType.LINE}). */
    LINE
}
