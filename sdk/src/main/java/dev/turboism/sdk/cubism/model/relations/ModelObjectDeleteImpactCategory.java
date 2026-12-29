package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;

/** Impact bucket classifying each affected node in a read-only deletion preview. */
@CubismEditor(from = "5.0.00")
public enum ModelObjectDeleteImpactCategory {
    /** Target object and any descendant objects removed by structural deletion. */
    REMOVED,
    /** External objects whose clipping mask list references a removed ArtMesh. */
    CLIP_MASK,
    /** Glue seams (or paired ArtMeshes) whose pairing is broken by the deletion. */
    GLUE,
    /** Physics groups whose input or output parameters are bound to removed objects. */
    PHYSICS,
    /** Parameters bound to removed objects whose keyform bindings will be lost. */
    PARAMETER_BINDING
}
