package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Updates the active model's primary texture atlas configuration (name and pixel dimensions)
 * without opening the texture atlas dialog.
 *
 * @param width target texture atlas width in pixels ({@code 128..16384})
 * @param height target texture atlas height in pixels ({@code 128..16384})
 * @param atlasName non-blank texture atlas name
 */
@CubismEditor
public record EditorTextureAtlasRequest(int width, int height, String atlasName) implements EditorParameterizedRequest {

    /** Minimum allowed texture atlas dimension in pixels. */
    public static final int MIN_DIMENSION = 128;

    /** Maximum allowed texture atlas dimension in pixels. */
    public static final int MAX_DIMENSION = 16_384;

    /**
     * Creates a validated texture atlas configuration request.
     *
     * @param width target texture atlas width in pixels ({@code 128..16384})
     * @param height target texture atlas height in pixels ({@code 128..16384})
     * @param atlasName non-blank texture atlas name
     */
    public EditorTextureAtlasRequest {
        if (width < MIN_DIMENSION || width > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "width must be in [" + MIN_DIMENSION + ", " + MAX_DIMENSION + "]: " + width);
        }
        if (height < MIN_DIMENSION || height > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "height must be in [" + MIN_DIMENSION + ", " + MAX_DIMENSION + "]: " + height);
        }
        Objects.requireNonNull(atlasName, "atlasName");
        if (atlasName.isBlank()) {
            throw new IllegalArgumentException("atlasName must not be blank");
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.TEXTURE_ATLAS;
    }
}
