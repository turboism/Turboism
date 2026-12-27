package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.TextureAtlasId;

/** Read-only projection of one texture atlas document. */
@CubismEditor
public interface AtlasTexture {

    /**
     * Returns this atlas document's stable identity.
     *
     * @return the ID
     */
    TextureAtlasId id();

    /**
     * Returns the atlas display name.
     *
     * @return the name
     */
    String name();

    /**
     * Returns the atlas texture width in pixels.
     *
     * @return the width
     */
    int width();

    /**
     * Returns the atlas texture height in pixels.
     *
     * @return the height
     */
    int height();

    /**
     * Returns the atlas file format version.
     *
     * @return the atlas version
     */
    int atlasVersion();

    /**
     * Returns the number of model images placed on this atlas.
     *
     * @return the model image count
     */
    int modelImageCount();

    /**
     * Returns whether this atlas holds a locked, non-null cached atlas image eligible for
     * raw-image restoration.
     *
     * @return {@code true} if the cached atlas image is locked and present
     */
    @CubismEditor(from = "5.0.00")
    default boolean lockedCachedAtlas() {
        return false;
    }
}
