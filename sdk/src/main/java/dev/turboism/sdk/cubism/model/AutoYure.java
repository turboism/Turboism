package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Evaluated auto-Yure (Auto Sway) state and native authoring operations of the active model.
 */
@CubismEditor(from = "5.1.00")
public interface AutoYure {

    /**
     * Returns every evaluated auto-Yure binding in stable model order.
     *
     * @return the bindings
     */
    List<AutoYureBinding> bindings();

    /**
     * Creates or updates one auto-Yure binding for a Warp Deformer and Parameter pair on the
     * Editor thread, regenerating sway keyforms and persisting {@code CAutoYureConfigExtension}
     * in a single native Editor Undo step.
     *
     * @param binding immutable binding specification to apply
     * @throws IllegalArgumentException when the deformer is missing or not a Warp Deformer, the
     *     parameter is missing, or the binding cannot be generated
     * @throws UnsupportedOperationException when the host does not admit native auto-Yure writing
     */
    @CubismEditor(from = "5.1.00")
    default void applyBinding(final BindingSpec binding) {
        throw new UnsupportedOperationException("Cubism auto-Yure authoring is unavailable.");
    }

    /**
     * Removes an existing auto-Yure binding for a Warp Deformer and Parameter pair from
     * {@code CAutoYureConfigExtension} in a single native Editor Undo step.
     *
     * @param deformerId identity of the target Warp Deformer
     * @param parameterId identity of the target Parameter
     * @throws IllegalArgumentException when the deformer is missing or not a Warp Deformer, or the
     *     parameter is missing
     * @throws UnsupportedOperationException when the host does not admit native auto-Yure writing
     */
    @CubismEditor(from = "5.1.00")
    default void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
        throw new UnsupportedOperationException("Cubism auto-Yure authoring is unavailable.");
    }

    /**
     * Immutable authoring request for one Warp Deformer and Parameter auto-Yure binding.
     *
     * @param deformerId identity of the target Warp Deformer
     * @param parameterId identity of the target 3-key Parameter
     * @param config auto-Yure configuration to apply
     */
    @CubismEditor(from = "5.1.00")
    record BindingSpec(DeformerId deformerId, ParameterId parameterId, AutoYureConfig.Spec config) {

        /**
         * Validates that deformer identity, parameter identity, and config are present.
         *
         * @param deformerId identity of the target Warp Deformer
         * @param parameterId identity of the target 3-key Parameter
         * @param config auto-Yure configuration to apply
         */
        public BindingSpec {
            Objects.requireNonNull(deformerId, "deformerId");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(config, "config");
        }
    }
}
