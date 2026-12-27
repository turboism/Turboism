package com.live2d.cubism.doc.model.morphTarget;

import dev.turboism.adapter.cubism.editor.warp.EditorArtMeshMorphFixture.Guid;
import java.util.ArrayList;
import java.util.List;

/** Test stub matching the host MorphTargetBlendWeightConstraintSet class name and methods. */
public final class MorphTargetBlendWeightConstraintSet {
    private final List<MorphTargetBlendWeightConstraint> entries = new ArrayList<>();

    public List<MorphTargetBlendWeightConstraint> entries() {
        return entries;
    }

    public void removeByMorphTargetParameter(final Guid morphTargetParameterGuid) {
        entries.removeIf(entry -> morphTargetParameterGuid.equals(entry.getMorphTargetParameterGuid()));
    }

    public boolean tryAdd(
            final Guid morphTargetParameterGuid,
            final Guid constraintParameterGuid,
            final float constraintParameterValue,
            final float blendWeight) {
        entries.add(new MorphTargetBlendWeightConstraint(
                morphTargetParameterGuid, constraintParameterGuid, constraintParameterValue, blendWeight));
        return true;
    }

    public List<MorphTargetBlendWeightConstraint> copyEntries() {
        return List.copyOf(entries);
    }

    public void restoreEntries(final List<MorphTargetBlendWeightConstraint> snapshot) {
        entries.clear();
        entries.addAll(snapshot);
    }
}
