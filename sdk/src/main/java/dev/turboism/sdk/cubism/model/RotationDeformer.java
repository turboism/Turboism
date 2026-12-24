package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** One Rotation Deformer exposed through Editor authoring semantics. */
@CubismEditor
public interface RotationDeformer extends Deformer {

    /**
     * Returns the deformer pivot's base angle, in degrees.
     *
     * @return the base angle
     */
    float baseAngle();

    /**
     * Writes the deformer pivot's base angle, in degrees, through the Editor authoring path.
     *
     * @param angle the new base angle in degrees
     */
    void setBaseAngle(float angle);

    /**
     * Returns the deformer's current pivot form (position and radii).
     *
     * @return the form
     */
    RotationDeformerForm form();

    /**
     * Replaces the deformer's pivot form through the Editor authoring path.
     *
     * @param form the form
     */
    void replaceForm(RotationDeformerForm form);
    /**
     * Returns independently stored ordinary forms and exact grid coordinates on verified hosts.
     *
     * @return the authoring snapshot
     */
    default RotationAuthoringSnapshot authoringSnapshot() {
        throw new UnsupportedOperationException("Stored Rotation authoring is unavailable.");
    }

    /**
     * Compare-and-set existing ordinary forms, preserving grid and source identities.
     *
     * @param expected the expected
     * @param edits the edits
     */
    default void setOrdinaryKeyformForms(
            RotationAuthoringSnapshot expected, java.util.List<RotationKeyformForm> edits) {
        throw new UnsupportedOperationException("Stored Rotation form editing is unavailable.");
    }

    /**
     * Compare-and-set sparse rotation values and/or opacity in existing ordinary forms, preserving grid and source identities.
     *
     * @param expected the expected
     * @param edits the edits
     */
    default void setOrdinaryKeyformValues(
            RotationAuthoringSnapshot expected, java.util.List<RotationKeyformValues> edits) {
        throw new UnsupportedOperationException("Stored Rotation value editing is unavailable.");
    }

    /**
     * Detached evaluated Rotation Deformer transforms at the current pose.
     *
     * @return the evaluation snapshot
     */
    @CubismEditor(from = "5.0.00")
    default RotationEvaluationSnapshot evaluationSnapshot() {
        throw new UnsupportedOperationException("evaluated Rotation reads are unavailable");
    }

    /**
     * Detached Rotation Deformer geometry and opacity blend shapes.
     *
     * @return the morph snapshot
     */
    @CubismEditor(from = "5.0.00")
    default RotationMorphSnapshot morphSnapshot() {
        throw new UnsupportedOperationException("Rotation morph reads are unavailable");
    }

    /**
     * Creates one absolute opacity key for a BlendShape parameter on this Rotation Deformer.
     * The operation participates in the active authoring transaction and its Undo group.
     *
     * @param parameterId the parameter ID
     * @param keyValue the key value
     * @param absoluteOpacity the absolute opacity
     */
    @CubismEditor(from = "5.0.00")
    default void createOpacityMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, float absoluteOpacity) {
        throw new UnsupportedOperationException("Rotation opacity morph creation is unavailable");
    }

    /**
     * Creates an absolute Rotation Deformer transform blend key for a BlendShape parameter.
     * The operation participates in the active authoring transaction and its Undo group.
     *
     * @param parameterId the parameter ID
     * @param keyValue the key value
     * @param absoluteForm the absolute form
     */
    @CubismEditor(from = "5.0.00")
    default void createMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, RotationDeformerForm absoluteForm) {
        throw new UnsupportedOperationException("Rotation morph creation is unavailable");
    }

    /**
     * Creates and binds a new rotation parameter for this Rotation Deformer with three keyforms
     * ({@code -maxAngle}, {@code 0}, {@code +maxAngle}) inside one native Undo entry without
     * mutating editor selection state.
     *
     * @param parameterName the display name for the new parameter
     * @param parameterId the parameter ID to create
     * @param maxAngle the positive symmetric rotation range in degrees
     * @return the created parameter ID
     * @throws IllegalArgumentException when {@code parameterName} is blank, {@code parameterId} is null,
     *         or {@code maxAngle} is not positive and finite
     */
    @CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.id.ParameterId addRotationParameter(
            String parameterName, dev.turboism.sdk.cubism.id.ParameterId parameterId, float maxAngle) {
        throw new UnsupportedOperationException("Rotation Deformer parameter addition is unavailable");
    }
}
