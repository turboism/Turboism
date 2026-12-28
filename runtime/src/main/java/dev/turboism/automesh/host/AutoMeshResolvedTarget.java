package dev.turboism.automesh.host;

import dev.turboism.automesh.AutoMeshTarget;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.Drawable;
import java.util.Objects;
import java.util.Optional;

/**
 * One confirmed ArtMesh together with the host handles its funnel delivered.
 *
 * <p>The editable mesh is the object the Editor's own generator replaces, so the write must reach
 * the very instance the funnel was given instead of resolving it again from the current selection.
 * The source, the editable mesh and the pack stay opaque here: the adapter that implements the
 * write owns their meaning, and a null editable mesh states that the host exposed none.</p>
 *
 * <p>The texture input is the authored resource the target's raster comes from. The dispatch keys
 * its one-per-resource raster read on it, so a selection of meshes cut from one texture copies that
 * texture once; empty states that the host exposed no observation, which costs the sharing only.</p>
 *
 * @param funnel the funnel that delivered this target
 * @param drawable the SDK view of the target ArtMesh
 * @param source the host ArtMesh source of the target
 * @param editableMesh the host editable mesh of the target, or {@code null} when the host exposed none
 * @param completePack the host pack of the funnel call, or {@code null} when the call carried none
 * @param textureInput the authored texture input of the target, or empty when the host exposed none
 */
public record AutoMeshResolvedTarget(
        AutoMeshFunnel funnel,
        Drawable drawable,
        Object source,
        Object editableMesh,
        Object completePack,
        Optional<ArtMeshTextureInput> textureInput)
        implements AutoMeshTarget {

    /**
     * Creates a new {@code AutoMeshResolvedTarget} instance.
     *
     * @param funnel the funnel
     * @param drawable the drawable
     * @param source the source
     * @param editableMesh the editable mesh
     * @param completePack the complete pack
     * @param textureInput the texture input
     */
    public AutoMeshResolvedTarget {
        funnel = Objects.requireNonNull(funnel, "funnel");
        drawable = Objects.requireNonNull(drawable, "drawable");
        source = Objects.requireNonNull(source, "source");
        textureInput = Objects.requireNonNull(textureInput, "textureInput");
    }
}
