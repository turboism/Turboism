package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Per-parameter mapping rule between the left (A) and right (B) objects of a Mirror Relation.
 *
 * @param sourceParameterId parameter ID on the left (A) object
 * @param targetParameterId parameter ID on the right (B) object (or desired ID when creating)
 * @param mode binding synchronization strategy
 * @param invertValues whether key values mirror across the parameter's range ({@code min + max - v})
 * @param newParameterName display name used when {@code mode} is {@link MirrorParameterMode#CREATE_COUNTERPART}
 * @param newMinValue minimum value for a newly created counterpart parameter
 * @param newDefaultValue default value for a newly created counterpart parameter
 * @param newMaxValue maximum value for a newly created counterpart parameter
 * @param blendShape whether this parameter represents a BlendShape parameter
 */
@CubismEditor
public record MirrorParameterRule(
        String sourceParameterId,
        String targetParameterId,
        MirrorParameterMode mode,
        boolean invertValues,
        String newParameterName,
        float newMinValue,
        float newDefaultValue,
        float newMaxValue,
        boolean blendShape) {
    /**
     * Validates identifiers and parameter bounds.
     *
     * @param sourceParameterId the source parameter ID
     * @param targetParameterId the target parameter ID
     * @param mode the mode
     * @param invertValues the invert values
     * @param newParameterName the new parameter name
     * @param newMinValue the new min value
     * @param newDefaultValue the new default value
     * @param newMaxValue the new max value
     * @param blendShape the blend shape
     */
    public MirrorParameterRule {
        sourceParameterId = MirrorContracts.requireText(sourceParameterId, "sourceParameterId");
        mode = Objects.requireNonNull(mode, "mode");
        targetParameterId = targetParameterId == null ? "" : targetParameterId.trim();
        newParameterName = newParameterName == null ? "" : newParameterName.trim();
        if (mode == MirrorParameterMode.SAME_PARAMETER) {
            targetParameterId = sourceParameterId;
        } else if ((mode == MirrorParameterMode.EXISTING_COUNTERPART || mode == MirrorParameterMode.CREATE_COUNTERPART)
                && targetParameterId.isEmpty()) {
            throw new IllegalArgumentException("targetParameterId is required for mode " + mode);
        }
        if (!Float.isFinite(newMinValue) || !Float.isFinite(newDefaultValue) || !Float.isFinite(newMaxValue)) {
            throw new IllegalArgumentException("Parameter range bounds must be finite.");
        }
    }

    /**
     * Creates a rule binding both objects to the same parameter.
     *
     * @param parameterId the parameter ID
     * @param invertValues the invert values
     * @param blendShape the blend shape
     * @return the same parameter
     */
    public static MirrorParameterRule sameParameter(
            final String parameterId, final boolean invertValues, final boolean blendShape) {
        return new MirrorParameterRule(
                parameterId,
                parameterId,
                MirrorParameterMode.SAME_PARAMETER,
                invertValues,
                "",
                0.0f,
                0.0f,
                1.0f,
                blendShape);
    }

    /**
     * Creates a rule mapping between two distinct existing parameters.
     *
     * @param sourceParameterId the source parameter ID
     * @param targetParameterId the target parameter ID
     * @param invertValues the invert values
     * @param blendShape the blend shape
     * @return the existing counterpart
     */
    public static MirrorParameterRule existingCounterpart(
            final String sourceParameterId,
            final String targetParameterId,
            final boolean invertValues,
            final boolean blendShape) {
        return new MirrorParameterRule(
                sourceParameterId,
                targetParameterId,
                MirrorParameterMode.EXISTING_COUNTERPART,
                invertValues,
                "",
                0.0f,
                0.0f,
                1.0f,
                blendShape);
    }
}
