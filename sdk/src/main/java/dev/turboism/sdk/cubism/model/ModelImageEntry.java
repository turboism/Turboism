package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelImageId;

/** One model image (texture slot) inside a model image group. */
@CubismEditor
public interface ModelImageEntry {

    /**
     * Returns this image entry's stable identity.
     *
     * @return the ID
     */
    ModelImageId id();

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

    /**
     * Returns the image's memo text, or an empty string when unset.
     *
     * @return the memo text
     */
    @CubismEditor(from = "5.0.00")
    default String memo() {
        return "";
    }
}
