package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;

/** Semantic relationship role for a directed edge in the model reference graph. */
@CubismEditor(from = "5.0.00")
public enum ModelReferenceRole {
    /** Child object references its parent Part or parent Deformer. */
    HIERARCHY_PARENT,
    /** Masked ArtMesh, Part, ArtPath, or Alias references a clipping-mask ArtMesh. */
    CLIP_MASK,
    /** Glue seam references one of its paired ArtMeshes. */
    GLUE_TARGET,
    /** Model object references a bound Parameter. */
    PARAMETER_BINDING,
    /** Physics group reads from an input Parameter. */
    PHYSICS_INPUT,
    /** Physics group drives an output Parameter. */
    PHYSICS_OUTPUT,
    /** Model Alias references its target model object. */
    ALIAS_TARGET
}
