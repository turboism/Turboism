package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable evaluated Rotation Deformer transforms in calculated and interpolated space.
 * Captures live pose geometry independently of BlendShape bindings.
 */
@CubismEditor(from = "5.0.00")
public record RotationEvaluationSnapshot(
        DeformerId deformerId,
        String sourceGuid,
        float baseAngle,
        RotationDeformerForm calculatedForm,
        RotationDeformerForm interpolatedForm,
        Optional<String> currentKeyformGuid,
        boolean currentKeyformStored,
        boolean currentKeyformIsDefault,
        boolean defaultKeyformLocked,
        boolean hasMorphTargets) {

    public RotationEvaluationSnapshot {
        Objects.requireNonNull(deformerId, "deformerId");
        sourceGuid = ModelContracts.requireText(sourceGuid, "sourceGuid");
        ModelContracts.requireFinite(baseAngle, "baseAngle");
        Objects.requireNonNull(calculatedForm, "calculatedForm");
        Objects.requireNonNull(interpolatedForm, "interpolatedForm");
        currentKeyformGuid = Objects.requireNonNull(currentKeyformGuid, "currentKeyformGuid")
                .map(value -> ModelContracts.requireText(value, "currentKeyformGuid"));
    }
}
