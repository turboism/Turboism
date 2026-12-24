package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Immutable model-level plan for transferring selected object bindings between parameters.
 * When consumed by {@link ParameterBindingBatchOperations#transferClamped(ParameterBindingTransferPlan)},
 * {@code invertAfterTransfer} means reflect each source keyform coordinate across the source
 * parameter range before linearly remapping it into the destination range (clamped), preserving keyform
 * association. Equal source and target parameters are allowed only for inversion, which
 * operates on the existing binding without changing its parameter. {@code transferMorphClamped} consumers move every Morph Target setting unchanged,
 * negating each key value when inversion is requested. Ordinary {@code transfer}
 * consumers retain their existing native reversal semantics.
 *
 * @param sourceParameterId the source parameter ID
 * @param targetParameterId the target parameter ID
 * @param targets the targets
 * @param invertAfterTransfer the invert after transfer
 */
@CubismEditor
public record ParameterBindingTransferPlan(
        ParameterId sourceParameterId,
        ParameterId targetParameterId,
        List<ParameterBindingTarget> targets,
        boolean invertAfterTransfer) {
    /**
     * Creates a new {@code ParameterBindingTransferPlan} instance.
     *
     * @param sourceParameterId the source parameter ID
     * @param targetParameterId the target parameter ID
     * @param targets the targets
     * @param invertAfterTransfer the invert after transfer
     */
    public ParameterBindingTransferPlan {
        sourceParameterId = Objects.requireNonNull(sourceParameterId, "sourceParameterId");
        targetParameterId = Objects.requireNonNull(targetParameterId, "targetParameterId");
        targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        if (sourceParameterId.equals(targetParameterId) && !invertAfterTransfer) {
            throw new IllegalArgumentException("identical source and target parameters require inversion");
        }
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        if (targets.stream().distinct().count() != targets.size()) {
            throw new IllegalArgumentException("targets must not contain duplicates");
        }
    }
}
