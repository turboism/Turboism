package dev.turboism.sdk.cubism.mesh;

import dev.turboism.sdk.CubismEditor;

/** Host-neutral identity of a native mesh-edit subtool. */
@CubismEditor
public enum MeshEditTool {
    /** Arrow option. */
    ARROW,
    /** Point add option. */
    POINT_ADD,
    /** Point remove option. */
    POINT_REMOVE,
    /** Eraser option. */
    ERASER,
    /** Subdivide mesh option. */
    SUBDIVIDE_MESH,
    /** Stroke mesh option. */
    STROKE_MESH,
    /** Rect option. */
    RECT,
    /** Lasso option. */
    LASSO,
    /** Edge connect option. */
    EDGE_CONNECT,
    /** Edge delete option. */
    EDGE_DELETE,
    /** Edge loop add option. */
    EDGE_LOOP_ADD,
    /** Edge loop move option. */
    EDGE_LOOP_MOVE,
    /** Edge loop delete option. */
    EDGE_LOOP_DELETE,
    /** Unknown option. */
    UNKNOWN
}
