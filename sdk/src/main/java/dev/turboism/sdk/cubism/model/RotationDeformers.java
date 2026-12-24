package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.NoSuchElementException;

/** Rotation Deformers in one Cubism model. */
@CubismEditor
public interface RotationDeformers {

    /**
     * Returns every Rotation Deformer in the model, in host order.
     *
     * @return the all
     */
    List<RotationDeformer> all();

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    RotationDeformer find(DeformerId id);
}
