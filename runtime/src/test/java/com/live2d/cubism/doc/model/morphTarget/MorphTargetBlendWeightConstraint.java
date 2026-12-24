package com.live2d.cubism.doc.model.morphTarget;

/** Test stub matching the host MorphTargetBlendWeightConstraint class name and getters. */
public final class MorphTargetBlendWeightConstraint {
    private final Object morphTargetParameterGuid;
    private final Object constraintParameterGuid;
    private final float constraintParameterValue;
    private final float blendWeight;

    public MorphTargetBlendWeightConstraint(
            final Object morphTargetParameterGuid,
            final Object constraintParameterGuid,
            final float constraintParameterValue,
            final float blendWeight) {
        this.morphTargetParameterGuid = morphTargetParameterGuid;
        this.constraintParameterGuid = constraintParameterGuid;
        this.constraintParameterValue = constraintParameterValue;
        this.blendWeight = blendWeight;
    }

    public Object getMorphTargetParameterGuid() {
        return morphTargetParameterGuid;
    }

    public Object getConstraintParameterGuid() {
        return constraintParameterGuid;
    }

    public float getConstraintParameterValue() {
        return constraintParameterValue;
    }

    public float getBlendWeight() {
        return blendWeight;
    }
}
