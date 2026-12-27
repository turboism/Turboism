package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.sdk.cubism.model.MorphTargets;

/** Decoupled lookup for morph targets attached to a native editor object source. */
@FunctionalInterface
public interface MorphTargetOwnerLookup {
    MorphTargets morphTargets(String identity, Object source, Object model, Object objectSource);
}
