package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.NoSuchElementException;

/** Warp Deformers in one Cubism model. */
@CubismEditor
public interface WarpDeformers {

    /**
     * Returns every Warp Deformer in the model, in host order.
     *
     * @return the all
     */
    List<WarpDeformer> all();

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    WarpDeformer find(DeformerId id);
}
