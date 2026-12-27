package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.sdk.cubism.model.MorphTargets;

/** Decoupled lookup for morph targets attached to a native editor object source. */
@FunctionalInterface
public interface MorphTargetOwnerLookup {
    /**
     * Performs morph targets on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param objectSource object source
     * @return morph targets result
     */
    MorphTargets morphTargets(String identity, Object source, Object model, Object objectSource);
}
