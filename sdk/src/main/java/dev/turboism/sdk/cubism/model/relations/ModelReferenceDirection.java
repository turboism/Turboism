package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;

/** Traversal direction when querying edges in the model reference graph. */
@CubismEditor(from = "5.0.00")
public enum ModelReferenceDirection {
    /** Edges where the queried node is the target (other nodes referencing the subject). */
    INCOMING,
    /** Edges where the queried node is the source (other nodes referenced by the subject). */
    OUTGOING,
    /** Both incoming and outgoing edges incident to the queried node. */
    BOTH
}
