package dev.turboism.automesh;

import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import java.util.Map;
import java.util.Objects;

/**
 * Reads one ArtMesh into the immutable request an auto-mesh algorithm receives.
 *
 * <p>Reads run on the Editor UI thread, because every {@link Drawable} accessor is host-affine. The
 * builder reads the stored authoring snapshot, so the request carries the ArtMesh source base
 * positions the write later replaces. A host that cannot expose the stored snapshot raises {@link
 * BaseGeometryUnreadableException} instead of reading the current keyform, because that fallback
 * would place the mesh in the wrong position space. The returned request owns detached snapshots
 * only, so the compute may run after the user changes the selection without touching a stale host
 * handle.</p>
 *
 * <p>The texture raster is the one read the whole selection can share: every target of a dispatch
 * consults the same {@link AutoMeshTextureBatch}, which copies a texture once per authored resource
 * instead of once per ArtMesh. A target whose texture input the host could not observe keeps its
 * own read, so a missing observation never shares a raster with a neighbour.</p>
 */
public final class AutoMeshRequestBuilder {

    /** Keyform count of a target that carries its default form only. */
    private static final int SINGLE_KEYFORM_COUNT = 1;

    private static final String MESSAGE_BASE_GEOMETRY_UNAVAILABLE = "ArtMesh source base geometry is unavailable.";

    /**
     * Builds the request for one target of a dispatch.
     *
     * @param target the selected ArtMesh; must be read on the UI thread
     * @param parameterValues the complete canonical value set the run resolved
     * @param textures the raster batch of this dispatch
     * @return an immutable snapshot of the target
     * @throws UnsupportedOperationException when the host cannot read the source base geometry
     */
    CheckedRequest buildChecked(
            final AutoMeshTarget target,
            final Map<String, String> parameterValues,
            final AutoMeshTextureBatch textures) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(parameterValues, "parameterValues");
        Objects.requireNonNull(textures, "textures");
        final Drawable drawable = target.drawable();
        final ArtMeshAuthoringSnapshot snapshot = readAuthoringSnapshot(drawable);
        final ArtMeshGeometry geometry = snapshot.sourceGeometry();
        final int keyformCount = Math.max(snapshot.forms().size(), SINGLE_KEYFORM_COUNT);
        final AutoMeshRequest request = new AutoMeshRequest(
                drawable.id().value(),
                geometry,
                textures.pixelsOf(target.textureInput(), drawable::texturePixels),
                keyformCount,
                parameterValues);
        return new CheckedRequest(request);
    }

    /** Request built from one readable stored authoring snapshot. */
    record CheckedRequest(AutoMeshRequest request) {}

    /** Reports that the host cannot expose the source base geometry of one target. */
    static final class BaseGeometryUnreadableException extends UnsupportedOperationException {

        private final String targetId;

        private BaseGeometryUnreadableException(final String targetId, final Throwable cause) {
            super(MESSAGE_BASE_GEOMETRY_UNAVAILABLE, cause);
            this.targetId = Objects.requireNonNull(targetId, "targetId");
        }

        /** @return the ArtMesh id whose source base geometry is unreadable */
        String targetId() {
            return targetId;
        }
    }

    private static ArtMeshAuthoringSnapshot readAuthoringSnapshot(final Drawable target) {
        try {
            return target.authoringSnapshot();
        } catch (UnsupportedOperationException unavailable) {
            throw new BaseGeometryUnreadableException(target.id().value(), unavailable);
        }
    }
}
