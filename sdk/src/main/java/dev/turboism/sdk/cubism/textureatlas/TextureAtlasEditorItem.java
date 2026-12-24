package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Snapshot of one model image placed on a texture page inside the Texture Atlas editor.
 *
 * @param textureId model image GUID
 * @param name display name of the model image
 * @param pageIndex zero-based texture page index
 * @param sourceWidth unscaled model image width in pixels
 * @param sourceHeight unscaled model image height in pixels
 * @param x translation along the page X axis in pixels
 * @param y translation along the page Y axis in pixels
 * @param rotationDegrees clockwise rotation angle in degrees
 * @param scale uniform scale factor applied to the model image
 * @param boundsMinX transformed bounding-box minimum X in page pixels
 * @param boundsMinY transformed bounding-box minimum Y in page pixels
 * @param boundsWidth transformed bounding-box width in page pixels
 * @param boundsHeight transformed bounding-box height in page pixels
 */
@CubismEditor(from = "5.0.00")
public record TextureAtlasEditorItem(
        String textureId,
        String name,
        int pageIndex,
        int sourceWidth,
        int sourceHeight,
        double x,
        double y,
        double rotationDegrees,
        double scale,
        double boundsMinX,
        double boundsMinY,
        double boundsWidth,
        double boundsHeight) {

    /**
     * Creates a new {@code TextureAtlasEditorItem} instance.
     *
     * @param textureId the texture ID
     * @param name the name
     * @param pageIndex the page index
     * @param sourceWidth the source width
     * @param sourceHeight the source height
     * @param x the x
     * @param y the y
     * @param rotationDegrees the rotation degrees
     * @param scale the scale
     * @param boundsMinX the bounds min x
     * @param boundsMinY the bounds min y
     * @param boundsWidth the bounds width
     * @param boundsHeight the bounds height
     */
    public TextureAtlasEditorItem {
        textureId = Objects.requireNonNull(textureId, "textureId");
        name = name == null ? textureId : name;
        if (pageIndex < 0) {
            throw new IllegalArgumentException("pageIndex must not be negative");
        }
        if (sourceWidth < 0 || sourceHeight < 0) {
            throw new IllegalArgumentException("source dimensions must not be negative");
        }
        if (!Double.isFinite(scale) || scale <= 0.0) {
            throw new IllegalArgumentException("scale must be finite and positive");
        }
    }

    /**
     * Returns the unscaled pixel area of this model image.
     *
     * @return the source area
     */
    public long sourceArea() {
        return (long) sourceWidth * (long) sourceHeight;
    }

    /**
     * Returns the scaled pixel area of this model image on its texture page.
     *
     * @return the scaled area
     */
    public double scaledArea() {
        return (double) sourceArea() * scale * scale;
    }
}
