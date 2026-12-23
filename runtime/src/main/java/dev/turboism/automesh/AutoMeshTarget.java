package dev.turboism.automesh;

import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.Drawable;
import java.util.Optional;

/**
 * One ArtMesh the dispatch places a plugin layout on.
 *
 * <p>The dispatch reads only the SDK drawable. The host side supplies the implementation and keeps
 * the Editor objects its writer needs, so this package never depends on the host package.</p>
 */
public interface AutoMeshTarget {

    /**
     * Returns the SDK view of the target ArtMesh.
     *
     * @return the drawable the algorithm request is built from; never {@code null}
     */
    Drawable drawable();

    /**
     * Returns the authored texture input this target's raster comes from.
     *
     * <p>Two targets reporting the same input read one raster for the whole dispatch, because the
     * Editor resolves both to the same cached image. An empty result disables that sharing for this
     * target only, so a host that cannot observe the input still places the mesh.</p>
     *
     * @return the observed texture input, or empty when the host could not read one
     */
    default Optional<ArtMeshTextureInput> textureInput() {
        return Optional.empty();
    }
}
