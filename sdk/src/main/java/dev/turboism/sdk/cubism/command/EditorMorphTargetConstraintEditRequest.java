package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Edits morph-target blend-weight constraints on the active model without opening the constraint
 * edit dialog.
 *
 * @param action constraint mutation action ({@link Action#ADD}, {@link Action#REMOVE}, or {@link Action#CLEAR})
 * @param morphTargetParameterId morph-target parameter identifier (required for {@code ADD} and {@code REMOVE})
 * @param constraintParameterId constraining parameter identifier (required for {@code ADD} and {@code REMOVE})
 * @param constraintParameterValue finite key value on the constraining parameter
 * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
 */
@CubismEditor
public record EditorMorphTargetConstraintEditRequest(
        Action action,
        String morphTargetParameterId,
        String constraintParameterId,
        float constraintParameterValue,
        float blendWeight)
        implements EditorParameterizedRequest {

    /** Supported morph-target blend-weight constraint edit actions. */
    @CubismEditor
    public enum Action {
        /** Add or update a blend-weight constraint entry. */
        ADD,
        /** Remove a blend-weight constraint entry. */
        REMOVE,
        /** Clear all blend-weight constraints in the active set. */
        CLEAR
    }

    /**
     * Creates a validated morph-target constraint edit request.
     *
     * @param action constraint mutation action ({@link Action#ADD}, {@link Action#REMOVE}, or {@link Action#CLEAR})
     * @param morphTargetParameterId morph-target parameter identifier (required for {@code ADD} and {@code REMOVE})
     * @param constraintParameterId constraining parameter identifier (required for {@code ADD} and {@code REMOVE})
     * @param constraintParameterValue finite key value on the constraining parameter
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     */
    public EditorMorphTargetConstraintEditRequest {
        Objects.requireNonNull(action, "action");
        if (!Float.isFinite(constraintParameterValue)) {
            throw new IllegalArgumentException("constraintParameterValue must be finite");
        }
        if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
            throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
        }
        if (action != Action.CLEAR) {
            Objects.requireNonNull(morphTargetParameterId, "morphTargetParameterId");
            Objects.requireNonNull(constraintParameterId, "constraintParameterId");
            if (morphTargetParameterId.isBlank()) {
                throw new IllegalArgumentException("morphTargetParameterId must not be blank");
            }
            if (constraintParameterId.isBlank()) {
                throw new IllegalArgumentException("constraintParameterId must not be blank");
            }
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG;
    }
}
