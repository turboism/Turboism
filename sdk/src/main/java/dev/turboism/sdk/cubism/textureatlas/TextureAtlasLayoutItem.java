package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One immutable texture input for an atlas layout planner.
 * @param textureId stable image identity
 * @param width full source image width
 * @param height full source image height
 * @param outline optional material-local mesh contour; null means full image bounds
 */
@CubismEditor
public record TextureAtlasLayoutItem(String textureId, int width, int height, TextureAtlasOutline outline) {

    /**
     * Retains rectangle-only inputs for existing SDK clients.
     *
     * @param textureId the texture ID
     * @param width the width
     * @param height the height
     */
    public TextureAtlasLayoutItem(String textureId, int width, int height) {
        this(textureId, width, height, null);
    }

    /**
     * Creates a new {@code TextureAtlasLayoutItem} instance.
     *
     * @param textureId the texture ID
     * @param width the width
     * @param height the height
     * @param outline the outline
     */
    public TextureAtlasLayoutItem {
        textureId = requireId(textureId);
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Texture dimensions must be positive.");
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
