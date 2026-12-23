package dev.turboism.automesh;

import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads one texture raster once per authored resource for the targets of one dispatch.
 *
 * <p>Every ArtMesh reports its own texture-input observation, but two targets bound to the same
 * model image or the same atlas region resolve to the same cached image, hence the same raster and
 * the same uv affine. Reading it per target copies the whole image per target, so a selection of
 * meshes cut from one PSD layer pays one full-image copy for every mesh. This batch keys the read
 * by the resource identity — kind plus image or atlas id — and answers every later target of that
 * resource from the first read.</p>
 *
 * <p>An observation the host could not read keys nothing: that target performs its own read, so an
 * unreadable observation costs only the sharing and never a wrong raster. The batch belongs to one
 * dispatch and is dropped with it; the requests keep the raster they were handed, so nothing here
 * outlives the run and no later run can read a cached raster the Editor has since replaced.</p>
 */
final class AutoMeshTextureBatch {

    private final Map<Resource, Optional<TexturePixels>> rasters = new HashMap<>();

    /**
     * Returns the raster of one target's texture input, reading it once per resource.
     *
     * @param textureInput the observed texture input of the target, or empty when unreadable
     * @param read the host read that copies the whole raster
     * @return the raster the target's request carries
     */
    Optional<TexturePixels> pixelsOf(
            final Optional<ArtMeshTextureInput> textureInput, final Supplier<Optional<TexturePixels>> read) {
        Objects.requireNonNull(textureInput, "textureInput");
        Objects.requireNonNull(read, "read");
        if (textureInput.isEmpty()) {
            return read.get();
        }
        final Resource resource = Resource.of(textureInput.orElseThrow());
        if (rasters.containsKey(resource)) {
            return rasters.get(resource);
        }
        final Optional<TexturePixels> pixels = read.get();
        rasters.put(resource, pixels);
        return pixels;
    }

    /**
     * Authored resource one observation names: everything except the ArtMesh that reports it.
     *
     * <p>The model and its generation are not part of the key because a batch never crosses a
     * dispatch, and a dispatch builds its requests synchronously on the Editor UI thread: no
     * document switch can interleave two observations of one batch.</p>
     */
    private record Resource(
            ArtMeshTextureInput.Kind kind,
            Optional<ModelImageId> modelImageId,
            Optional<TextureAtlasId> textureAtlasId) {

        private static Resource of(final ArtMeshTextureInput input) {
            return new Resource(input.kind(), input.modelImageId(), input.textureAtlasId());
        }
    }
}
