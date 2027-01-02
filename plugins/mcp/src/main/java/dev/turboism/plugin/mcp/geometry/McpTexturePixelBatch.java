package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads one texture raster once per authored resource within a single synchronous EDT snapshot.
 *
 * <p>Every {@link Drawable} reports its own texture-input observation, but multiple ArtMeshes bound
 * to the same model image or texture atlas resolve to the same underlying raster. Reading
 * {@link Drawable#texturePixels()} per mesh copies the full atlas raster for every mesh. This batch
 * keys each read by the authored resource identity ({@code kind}, {@code modelImageId},
 * {@code textureAtlasId}) and reuses the immutable {@link TexturePixels} instance for subsequent
 * meshes sharing that resource within the same EDT dispatch.</p>
 *
 * <p>When {@link ModelTextures#textureInput(dev.turboism.sdk.cubism.id.ArtMeshId)} is unavailable,
 * returns empty, or throws a {@link RuntimeException}, the mesh is not keyed into the shared map
 * and falls back to an independent read so it can never reuse the wrong raster. The batch is
 * scoped strictly to one synchronous EDT snapshot and is discarded immediately afterward.</p>
 */
public final class McpTexturePixelBatch {

    private final ModelTextures textures;
    private final Map<ArtMeshId, Optional<ArtMeshTextureInput>> prefetchedInputs = new HashMap<>();
    private final Map<Resource, Optional<TexturePixels>> rasters = new HashMap<>();

    /** Creates a new {@code McpTexturePixelBatch} instance. */
    public McpTexturePixelBatch() {
        this.textures = null;
    }

    /**
     * Creates a new {@code McpTexturePixelBatch} instance.
     *
     * @param model the model
     */
    public McpTexturePixelBatch(final CubismModel model) {
        this.textures = resolveTextures(model);
    }

    /**
     * Creates a new {@code McpTexturePixelBatch} instance and prefetches texture-input
     * observations for {@code drawables} in a single batch call.
     *
     * @param model the model
     * @param drawables drawables whose texture inputs should be observed up front
     */
    public McpTexturePixelBatch(final CubismModel model, final Collection<Drawable> drawables) {
        this(model);
        prefetch(drawables);
    }

    /**
     * Pre-observes texture inputs for all {@code drawables} in a single batch call so subsequent
     * {@link #sampleOf(Drawable)} and {@link #pixelsOf(Drawable)} lookups avoid per-mesh scans.
     *
     * <p>If batch observation is unavailable or fails, this method leaves uncached entries empty
     * so subsequent lookups fall back to per-drawable observation safely.</p>
     *
     * @param drawables drawables to pre-observe
     */
    public void prefetch(final Collection<Drawable> drawables) {
        if (textures == null || drawables == null || drawables.isEmpty()) {
            return;
        }
        final List<ArtMeshId> pending = new ArrayList<>(drawables.size());
        for (final Drawable drawable : drawables) {
            if (drawable == null) {
                continue;
            }
            final ArtMeshId id = drawable.id();
            if (id != null && !prefetchedInputs.containsKey(id)) {
                pending.add(id);
            }
        }
        prefetchIds(pending);
    }

    /**
     * Pre-observes texture inputs for the supplied ArtMesh identifiers in a single batch call.
     *
     * @param meshIds ArtMesh identifiers to pre-observe
     */
    public void prefetchIds(final Collection<ArtMeshId> meshIds) {
        if (textures == null || meshIds == null || meshIds.isEmpty()) {
            return;
        }
        final List<ArtMeshId> pending = new ArrayList<>(meshIds.size());
        for (final ArtMeshId id : meshIds) {
            if (id != null && !prefetchedInputs.containsKey(id)) {
                pending.add(id);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        try {
            final Map<ArtMeshId, Optional<ArtMeshTextureInput>> observed = textures.textureInputs(pending);
            if (observed != null) {
                for (final Map.Entry<ArtMeshId, Optional<ArtMeshTextureInput>> entry : observed.entrySet()) {
                    if (entry.getKey() != null) {
                        final Optional<ArtMeshTextureInput> value = entry.getValue();
                        prefetchedInputs.put(entry.getKey(), value != null ? value : Optional.empty());
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to per-drawable observation in observeTextureInput when batch observation fails.
        }
    }

    /**
     * Paired texture-input observation and deduplicated raster read for one Drawable.
     *
     * @param textureInput observed texture input of the drawable
     * @param pixels deduplicated texture pixels, or empty when unavailable
     */
    public record TextureSample(Optional<ArtMeshTextureInput> textureInput, Optional<TexturePixels> pixels) {}

    /**
     * Observes the texture input and returns the deduplicated texture raster for {@code drawable}.
     *
     * @param drawable target drawable on the active model
     * @return paired texture input observation and optional texture pixels
     */
    public TextureSample sampleOf(final Drawable drawable) {
        Objects.requireNonNull(drawable, "drawable");
        final Optional<ArtMeshTextureInput> textureInput = observeTextureInput(drawable);
        final Optional<TexturePixels> pixels = pixelsOf(textureInput, drawable::texturePixels);
        return new TextureSample(textureInput, pixels);
    }

    /**
     * Returns the texture raster for {@code drawable}, reading {@link Drawable#texturePixels()} at
     * most once per shared authored resource within this batch.
     *
     * @param drawable target drawable on the active model
     * @return the texture pixels, or empty when unavailable
     */
    public Optional<TexturePixels> pixelsOf(final Drawable drawable) {
        Objects.requireNonNull(drawable, "drawable");
        return pixelsOf(drawable, drawable::texturePixels);
    }

    /**
     * Returns the texture raster for {@code drawable} using the supplied reader, reading at most
     * once per shared authored resource within this batch.
     *
     * @param drawable target drawable on the active model
     * @param read host pixel reader invoked on first miss or fallback
     * @return the texture pixels, or empty when unavailable
     */
    public Optional<TexturePixels> pixelsOf(final Drawable drawable, final Supplier<Optional<TexturePixels>> read) {
        Objects.requireNonNull(drawable, "drawable");
        Objects.requireNonNull(read, "read");
        return pixelsOf(observeTextureInput(drawable), read);
    }

    /**
     * Returns the texture raster for one observed texture input, reading it once per resource.
     *
     * @param textureInput observed texture input of the mesh, or empty when unreadable
     * @param read host pixel reader invoked on first miss or fallback
     * @return the texture pixels, or empty when unavailable
     */
    public Optional<TexturePixels> pixelsOf(
            final Optional<ArtMeshTextureInput> textureInput, final Supplier<Optional<TexturePixels>> read) {
        Objects.requireNonNull(textureInput, "textureInput");
        Objects.requireNonNull(read, "read");
        if (textureInput.isEmpty()) {
            return normalize(read.get());
        }
        final Resource resource = Resource.of(textureInput.orElseThrow());
        if (rasters.containsKey(resource)) {
            return rasters.get(resource);
        }
        final Optional<TexturePixels> pixels = normalize(read.get());
        rasters.put(resource, pixels);
        return pixels;
    }

    private Optional<ArtMeshTextureInput> observeTextureInput(final Drawable drawable) {
        if (textures == null) {
            return Optional.empty();
        }
        final ArtMeshId id = drawable.id();
        if (prefetchedInputs.containsKey(id)) {
            return prefetchedInputs.get(id);
        }
        try {
            final Optional<ArtMeshTextureInput> observed = textures.textureInput(id);
            return observed != null ? observed : Optional.empty();
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static ModelTextures resolveTextures(final CubismModel model) {
        if (model == null) {
            return null;
        }
        try {
            return model.textures();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Optional<TexturePixels> normalize(final Optional<TexturePixels> pixels) {
        return pixels != null ? pixels : Optional.empty();
    }

    private record Resource(
            ArtMeshTextureInput.Kind kind,
            Optional<ModelImageId> modelImageId,
            Optional<TextureAtlasId> textureAtlasId) {

        private static Resource of(final ArtMeshTextureInput input) {
            return new Resource(input.kind(), input.modelImageId(), input.textureAtlasId());
        }
    }
}
