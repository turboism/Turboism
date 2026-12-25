package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Immutable summary returned after reflecting a deformer's deformation and parameter keys onto its
 * children and deleting the deformer.
 *
 * @param deletedDeformerId identifier of the deleted deformer
 * @param affectedChildren direct child objects that received the reflected deformation and were
 *     reparented
 * @param reflectedParameters distinct parameter identifiers bound to the deleted deformer whose
 *     keyforms were reflected to children
 */
@CubismEditor(from = "5.0.00")
public record DeformerDeleteAndReflectResult(
        DeformerId deletedDeformerId,
        List<ModelObjectReference> affectedChildren,
        List<ParameterId> reflectedParameters) {

    /**
     * Creates a new {@code DeformerDeleteAndReflectResult} instance.
     *
     * @param deletedDeformerId identifier of the deleted deformer
     * @param affectedChildren direct child objects that received the reflected deformation and
     *     were reparented
     * @param reflectedParameters distinct parameter identifiers bound to the deleted deformer whose
     *     keyforms were reflected to children
     */
    public DeformerDeleteAndReflectResult {
        Objects.requireNonNull(deletedDeformerId, "deletedDeformerId");
        Objects.requireNonNull(affectedChildren, "affectedChildren");
        Objects.requireNonNull(reflectedParameters, "reflectedParameters");
        affectedChildren = List.copyOf(affectedChildren);
        reflectedParameters = List.copyOf(reflectedParameters);
    }
}
