package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Final pixel bounds; rotated means a positive quarter-turn before translating into these bounds.
 *
 * @param textureId the texture ID
 * @param pageIndex the page index
 * @param x the x
 * @param y the y
 * @param width the width
 * @param height the height
 * @param rotated the rotated
 */
@CubismEditor
public record TextureAtlasPlacement(
        String textureId, int pageIndex, int x, int y, int width, int height, boolean rotated) {

    /**
     * Creates a new {@code TextureAtlasPlacement} instance.
     *
     * @param textureId the texture ID
     * @param pageIndex the page index
     * @param x the x
     * @param y the y
     * @param width the width
     * @param height the height
     * @param rotated the rotated
     */
    public TextureAtlasPlacement {
        textureId = requireId(textureId);
        if (pageIndex < 0 || x < 0 || y < 0) {
            throw new IllegalArgumentException("Placement page and coordinates must not be negative.");
        }
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Placement dimensions must be positive.");
        }
    }

    private static String requireId(final String value) {
        Objects.requireNonNull(value, "textureId");
        final String normalized = value.strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Texture ID must not be blank.");
        }
        return normalized;
    }
}
