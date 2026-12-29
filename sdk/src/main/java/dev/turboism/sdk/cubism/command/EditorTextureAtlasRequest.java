package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Updates or creates a texture atlas configuration (name and pixel dimensions) of the active model
 * without opening the texture atlas dialog.
 *
 * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
 * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
 * @param atlasName non-blank new texture atlas name
 * @param targetAtlasName optional existing atlas name to locate the target page (mutually exclusive with {@code targetAtlasIndex})
 * @param targetAtlasIndex optional 0-based atlas index to locate the target page (mutually exclusive with {@code targetAtlasName}; defaults to {@code 0} when both are {@code null})
 */
@CubismEditor
public record EditorTextureAtlasRequest(
        int width, int height, String atlasName, String targetAtlasName, Integer targetAtlasIndex)
        implements EditorParameterizedRequest {

    /**
     * Legacy minimum dimension constant preserved for Java/Python SDK compile-time compatibility.
     * The constructor accepts power-of-two dimensions starting at {@code 32} pixels.
     */
    public static final int MIN_DIMENSION = 128;

    /** Maximum allowed texture atlas dimension in pixels. */
    public static final int MAX_DIMENSION = 16_384;

    private static final int MIN_POWER_OF_TWO_DIMENSION = 32;

    /**
     * Creates a validated texture atlas configuration request.
     *
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName non-blank new texture atlas name
     * @param targetAtlasName optional existing atlas name to locate the target page
     * @param targetAtlasIndex optional 0-based atlas index to locate the target page
     */
    public EditorTextureAtlasRequest {
        validateDimension("width", width);
        validateDimension("height", height);
        Objects.requireNonNull(atlasName, "atlasName");
        if (atlasName.isBlank()) {
            throw new IllegalArgumentException("atlasName must not be blank");
        }
        if (targetAtlasName != null && targetAtlasIndex != null) {
            throw new IllegalArgumentException("specify at most one of targetAtlasName or targetAtlasIndex");
        }
        if (targetAtlasName != null) {
            targetAtlasName = targetAtlasName.trim();
            if (targetAtlasName.isEmpty()) {
                throw new IllegalArgumentException("targetAtlasName must not be blank when provided");
            }
        }
        if (targetAtlasIndex != null && targetAtlasIndex < 0) {
            throw new IllegalArgumentException("targetAtlasIndex must be >= 0: " + targetAtlasIndex);
        }
    }

    private static void validateDimension(final String name, final int value) {
        if (value < MIN_POWER_OF_TWO_DIMENSION || value > MAX_DIMENSION || (value & (value - 1)) != 0) {
            throw new IllegalArgumentException(name + " must be a power of two in [" + MIN_POWER_OF_TWO_DIMENSION + ", "
                    + MAX_DIMENSION + "]: " + value);
        }
    }

    /**
     * Creates a backward-compatible request targeting the primary (index 0) texture atlas.
     *
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName non-blank texture atlas name
     */
    public EditorTextureAtlasRequest(final int width, final int height, final String atlasName) {
        this(width, height, atlasName, null, null);
    }

    /**
     * Creates a request targeting an existing texture atlas by its current name.
     *
     * @param targetAtlasName current name of the texture atlas to update
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName new non-blank texture atlas name
     * @return validated texture atlas request
     */
    public static EditorTextureAtlasRequest byName(
            final String targetAtlasName, final int width, final int height, final String atlasName) {
        Objects.requireNonNull(targetAtlasName, "targetAtlasName");
        return new EditorTextureAtlasRequest(width, height, atlasName, targetAtlasName, null);
    }

    /**
     * Creates a request targeting an existing texture atlas by its 0-based index.
     *
     * @param targetAtlasIndex 0-based index of the texture atlas to update
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName new non-blank texture atlas name
     * @return validated texture atlas request
     */
    public static EditorTextureAtlasRequest byIndex(
            final int targetAtlasIndex, final int width, final int height, final String atlasName) {
        return new EditorTextureAtlasRequest(width, height, atlasName, null, Integer.valueOf(targetAtlasIndex));
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.TEXTURE_ATLAS;
    }
}
