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
 * @param autoInsertType initial model-image insertion mode for first-time atlas creation (defaults to {@link AutoInsertType#VISIBLE})
 * @param autoLayout native auto-layout configuration for first-time atlas creation (defaults to {@link AutoLayoutConfig#defaults()})
 */
@CubismEditor
public record EditorTextureAtlasRequest(
        int width,
        int height,
        String atlasName,
        String targetAtlasName,
        Integer targetAtlasIndex,
        AutoInsertType autoInsertType,
        AutoLayoutConfig autoLayout)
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
     * Controls which model images are inserted when creating the model's first texture atlas.
     */
    @CubismEditor
    public enum AutoInsertType {
        /** Insert only currently visible model images (Cubism Editor default). */
        VISIBLE,
        /** Insert all model images regardless of visibility. */
        ALL,
        /** Create an empty texture atlas without inserting any model images. */
        NONE
    }

    /**
     * Configuration for native texture atlas auto-layout during first-time atlas creation.
     *
     * <p>Null override fields preserve Cubism Editor's native {@code LayoutSetting} defaults.</p>
     *
     * @param enabled whether to run native auto-layout after inserting model images (defaults to {@code true})
     * @param margin optional non-negative pixel margin between packed items (host default when {@code null})
     * @param allowRotation optional flag allowing 90-degree item rotation during packing (host default when {@code null})
     * @param useModelImageBounds optional flag packing by full model-image bounds instead of mesh bounds (host default when {@code null})
     * @param scale optional finite positive layout scale factor (auto-fit host default when {@code null})
     */
    @CubismEditor
    public record AutoLayoutConfig(
            boolean enabled, Integer margin, Boolean allowRotation, Boolean useModelImageBounds, Double scale) {

        private static final AutoLayoutConfig DEFAULTS = new AutoLayoutConfig(true, null, null, null, null);
        private static final AutoLayoutConfig DISABLED = new AutoLayoutConfig(false, null, null, null, null);

        /**
         * Creates a validated native auto-layout configuration.
         *
         * @param enabled whether native auto-layout is enabled
         * @param margin optional non-negative pixel margin between packed items
         * @param allowRotation optional flag allowing 90-degree item rotation
         * @param useModelImageBounds optional flag packing by full model-image bounds
         * @param scale optional finite positive layout scale factor
         */
        public AutoLayoutConfig {
            if (margin != null && margin < 0) {
                throw new IllegalArgumentException("autoLayout.margin must be >= 0: " + margin);
            }
            if (scale != null && (!Double.isFinite(scale) || scale <= 0.0)) {
                throw new IllegalArgumentException("autoLayout.scale must be finite and > 0: " + scale);
            }
            if (!enabled && (margin != null || allowRotation != null || useModelImageBounds != null || scale != null)) {
                throw new IllegalArgumentException(
                        "autoLayout overrides must not be specified when autoLayout.enabled is false");
            }
        }

        /**
         * Returns the default configuration with native auto-layout enabled and host defaults preserved.
         *
         * @return default auto-layout configuration
         */
        public static AutoLayoutConfig defaults() {
            return DEFAULTS;
        }

        /**
         * Returns a configuration that skips native auto-layout during first-time atlas creation.
         *
         * @return disabled auto-layout configuration
         */
        public static AutoLayoutConfig disabled() {
            return DISABLED;
        }

        /**
         * Returns an enabled auto-layout configuration with optional explicit parameter overrides.
         *
         * @param margin optional non-negative pixel margin
         * @param allowRotation optional rotation flag
         * @param useModelImageBounds optional model-image bounds flag
         * @param scale optional finite positive scale factor
         * @return validated enabled auto-layout configuration
         */
        public static AutoLayoutConfig of(
                final Integer margin,
                final Boolean allowRotation,
                final Boolean useModelImageBounds,
                final Double scale) {
            return new AutoLayoutConfig(true, margin, allowRotation, useModelImageBounds, scale);
        }

        boolean hasOverrides() {
            return margin != null || allowRotation != null || useModelImageBounds != null || scale != null;
        }
    }

    /**
     * Creates a validated texture atlas configuration request.
     *
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName non-blank new texture atlas name
     * @param targetAtlasName optional existing atlas name to locate the target page
     * @param targetAtlasIndex optional 0-based atlas index to locate the target page
     * @param autoInsertType optional initial model-image insertion mode (defaults to {@link AutoInsertType#VISIBLE})
     * @param autoLayout optional native auto-layout configuration (defaults to {@link AutoLayoutConfig#defaults()})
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
        if (autoInsertType == null) {
            autoInsertType = AutoInsertType.VISIBLE;
        }
        if (autoLayout == null) {
            autoLayout = AutoLayoutConfig.defaults();
        }
        final boolean targetsExistingAtlas =
                targetAtlasName != null || (targetAtlasIndex != null && targetAtlasIndex != 0);
        if (targetsExistingAtlas
                && (autoInsertType != AutoInsertType.VISIBLE || !autoLayout.equals(AutoLayoutConfig.defaults()))) {
            throw new IllegalArgumentException(
                    "autoInsertType and autoLayout options are only supported when creating the first texture atlas");
        }
        if (autoInsertType == AutoInsertType.NONE && autoLayout.hasOverrides()) {
            throw new IllegalArgumentException("autoLayout overrides cannot be used when autoInsertType is NONE");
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
        this(width, height, atlasName, null, null, AutoInsertType.VISIBLE, AutoLayoutConfig.defaults());
    }

    /**
     * Creates a backward-compatible texture atlas request with explicit target page selection.
     *
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName non-blank new texture atlas name
     * @param targetAtlasName optional existing atlas name to locate the target page
     * @param targetAtlasIndex optional 0-based atlas index to locate the target page
     */
    public EditorTextureAtlasRequest(
            final int width,
            final int height,
            final String atlasName,
            final String targetAtlasName,
            final Integer targetAtlasIndex) {
        this(
                width,
                height,
                atlasName,
                targetAtlasName,
                targetAtlasIndex,
                AutoInsertType.VISIBLE,
                AutoLayoutConfig.defaults());
    }

    /**
     * Creates a first-time texture atlas creation request with explicit insertion mode and auto-layout configuration.
     *
     * @param width target texture atlas width in pixels (power of two in {@code 32..16384})
     * @param height target texture atlas height in pixels (power of two in {@code 32..16384})
     * @param atlasName non-blank texture atlas name
     * @param autoInsertType optional initial model-image insertion mode (defaults to {@link AutoInsertType#VISIBLE})
     * @param autoLayout optional native auto-layout configuration (defaults to {@link AutoLayoutConfig#defaults()})
     * @return validated texture atlas creation request
     */
    public static EditorTextureAtlasRequest forCreation(
            final int width,
            final int height,
            final String atlasName,
            final AutoInsertType autoInsertType,
            final AutoLayoutConfig autoLayout) {
        return new EditorTextureAtlasRequest(width, height, atlasName, null, null, autoInsertType, autoLayout);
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
