package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** One Rotation Deformer exposed through Editor authoring semantics. */
@CubismEditor
public interface RotationDeformer extends Deformer {

    /** Returns the deformer pivot's base angle, in degrees. */
    float baseAngle();

    /**
     * Writes the deformer pivot's base angle, in degrees, through the Editor authoring path.
     *
     * @param angle the new base angle in degrees
     */
    void setBaseAngle(float angle);

    /** Returns the deformer's current pivot form (position and radii). */
    RotationDeformerForm form();

    /** Replaces the deformer's pivot form through the Editor authoring path. */
    void replaceForm(RotationDeformerForm form);
    /** Returns independently stored ordinary forms and exact grid coordinates on verified hosts. */
    default RotationAuthoringSnapshot authoringSnapshot() {
        throw new UnsupportedOperationException("Stored Rotation authoring is unavailable.");
    }

    /** Compare-and-set existing ordinary forms, preserving grid and source identities. */
    default void setOrdinaryKeyformForms(
            RotationAuthoringSnapshot expected, java.util.List<RotationKeyformForm> edits) {
        throw new UnsupportedOperationException("Stored Rotation form editing is unavailable.");
    }

    /** Compare-and-set sparse rotation values and/or opacity in existing ordinary forms, preserving grid and source identities. */
    default void setOrdinaryKeyformValues(
            RotationAuthoringSnapshot expected, java.util.List<RotationKeyformValues> edits) {
        throw new UnsupportedOperationException("Stored Rotation value editing is unavailable.");
    }

    /** Detached evaluated Rotation Deformer transforms at the current pose. */
    @CubismEditor(from = "5.0.00")
    default RotationEvaluationSnapshot evaluationSnapshot() {
        throw new UnsupportedOperationException("evaluated Rotation reads are unavailable");
    }

    /** Detached Rotation Deformer geometry and opacity blend shapes. */
    @CubismEditor(from = "5.0.00")
    default RotationMorphSnapshot morphSnapshot() {
        throw new UnsupportedOperationException("Rotation morph reads are unavailable");
    }

    /**
     * Creates one absolute opacity key for a BlendShape parameter on this Rotation Deformer.
     * The operation participates in the active authoring transaction and its Undo group.
     */
    @CubismEditor(from = "5.0.00")
    default void createOpacityMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, float absoluteOpacity) {
        throw new UnsupportedOperationException("Rotation opacity morph creation is unavailable");
    }

    /**
     * Creates an absolute Rotation Deformer transform blend key for a BlendShape parameter.
     * The operation participates in the active authoring transaction and its Undo group.
     */
    @CubismEditor(from = "5.0.00")
    default void createMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, RotationDeformerForm absoluteForm) {
        throw new UnsupportedOperationException("Rotation morph creation is unavailable");
    }
}
