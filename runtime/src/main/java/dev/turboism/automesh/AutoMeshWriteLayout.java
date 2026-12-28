package dev.turboism.automesh;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import java.util.Objects;

/**
 * One plugin layout passed to the Editor write.
 *
 * <p>The geometry carries positions in the ArtMesh source base position space, the same space the
 * request used. Its uvs use the source UV space. The write applies both arrays unchanged, so the
 * plugin owns the complete layout it returns.</p>
 *
 * @param geometry the layout the algorithm returned
 */
public record AutoMeshWriteLayout(ArtMeshGeometry geometry) {

    /**
     * Creates a new {@code AutoMeshWriteLayout} instance.
     *
     * @param geometry the geometry
     */
    public AutoMeshWriteLayout {
        geometry = Objects.requireNonNull(geometry, "geometry");
    }

    /**
     * @return a layout carrying {@code geometry}
     *
     * @param geometry the geometry
     */
    public static AutoMeshWriteLayout of(final ArtMeshGeometry geometry) {
        return new AutoMeshWriteLayout(geometry);
    }
}
