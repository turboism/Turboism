package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.RawImageId;

/** Read-only projection of one raw layered image registered on the model. */
@CubismEditor
public interface RawTexture {

    /**
     * Returns this raw image's stable identity.
     *
     * @return the ID
     */
    RawImageId id();

    /**
     * Returns the image's display name.
     *
     * @return the name
     */
    String name();

    /**
     * Returns the image width in pixels.
     *
     * @return the width
     */
    int width();

    /**
     * Returns the image height in pixels.
     *
     * @return the height
     */
    int height();
}
