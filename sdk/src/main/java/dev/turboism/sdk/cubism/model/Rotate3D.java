package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Evaluated Apply 3D Rotation Expression ({@code CRotate3DExtension}) state and native authoring
 * operations of the active model on Cubism 5.1.00+.
 */
@CubismEditor(from = "5.1.00")
public interface Rotate3D {

    /**
     * Returns every evaluated 3D rotation binding in stable model order.
     *
     * @return the bindings value
     */
    List<Rotate3DBinding> bindings();

    /**
     * Creates or updates one {@code CRotate3DExtension} binding on the target object and updates
     * its keyforms on the Editor thread inside a single native Editor Undo step.
     *
     * @param binding immutable binding specification to apply
     * @throws IllegalArgumentException when the target or linked parameters are invalid
     * @throws UnsupportedOperationException when the host does not admit native 3D rotation writing
     */
    @CubismEditor(from = "5.1.00")
    default void applyBinding(final BindingSpec binding) {
        throw new UnsupportedOperationException("Cubism 3D rotation authoring is unavailable.");
    }

    /**
     * Removes an existing {@code CRotate3DExtension} binding from the target object in a single
     * native Editor Undo step.
     *
     * @param targetId non-blank target object ID
     * @throws IllegalArgumentException when {@code targetId} is blank
     * @throws UnsupportedOperationException when the host does not admit native 3D rotation writing
     */
    @CubismEditor(from = "5.1.00")
    default void removeBinding(final String targetId) {
        throw new UnsupportedOperationException("Cubism 3D rotation authoring is unavailable.");
    }

    /**
     * Immutable authoring request for one Apply 3D Rotation binding.
     *
     * @param targetId non-blank ID of the target deformer, ArtMesh, or ArtPath
     * @param xParameterId optional X-axis parameter ID (may be {@code null} when only Y is linked)
     * @param yParameterId optional Y-axis parameter ID (may be {@code null} when only X is linked)
     * @param config 3D rotation settings to apply
     * @param resetDepthBuffer whether to clear any cached depth estimation buffer before updating
     */
    @CubismEditor(from = "5.1.00")
    record BindingSpec(
            String targetId,
            ParameterId xParameterId,
            ParameterId yParameterId,
            Rotate3DConfig.Spec config,
            boolean resetDepthBuffer) {

        /**
         * Validates that targetId, config, and at least one linked parameter are present.
         *
         * @param targetId the targetId value
         * @param xParameterId the xParameterId value
         * @param yParameterId the yParameterId value
         * @param config the config value
         * @param resetDepthBuffer the resetDepthBuffer value
         */
        public BindingSpec {
            if (targetId == null || targetId.isBlank()) {
                throw new IllegalArgumentException("targetId must be non-blank");
            }
            if (xParameterId == null && yParameterId == null) {
                throw new IllegalArgumentException("At least one of xParameterId or yParameterId must be provided");
            }
            if (xParameterId != null && xParameterId.equals(yParameterId)) {
                throw new IllegalArgumentException("xParameterId and yParameterId must be distinct");
            }
            Objects.requireNonNull(config, "config");
        }
    }
}
