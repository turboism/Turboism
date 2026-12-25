package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable metadata and configuration for one verified Cubism 5.0+ ArtPath brush preset in the
 * model's brush catalog ({@code CArtPathBrush}).
 *
 * @param guid non-blank native {@code CArtPathBrushGuid} string suitable for {@link ArtPath#setBrushGuid(Optional)}
 * @param name non-blank Editor display name of the brush preset
 * @param id optional native {@code CArtPathBrushId} string
 * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
 * @param widthCoefficient non-negative stroke width coefficient
 * @param textureUvData optional UV slicing settings ({@code TextureUvData})
 * @param fixWidthData optional fixed-width settings ({@code FixWidthData})
 * @param textureInput optional bound texture resource summary ({@code CArtPathBrush_TextureInput})
 * @param spriteData optional sprite-stamp brush settings ({@code SpriteData})
 */
@CubismEditor(from = "5.0.00")
public record ArtPathBrushPreset(
        String guid,
        String name,
        Optional<String> id,
        Optional<String> drawingCurveType,
        float widthCoefficient,
        Optional<TextureUvData> textureUvData,
        Optional<FixWidthData> fixWidthData,
        Optional<TextureInput> textureInput,
        Optional<SpriteData> spriteData) {

    /**
     * Compatibility constructor for callers that omit sprite-stamp brush settings.
     *
     * @param guid non-blank native {@code CArtPathBrushGuid} string
     * @param name non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient non-negative stroke width coefficient
     * @param textureUvData optional UV slicing settings
     * @param fixWidthData optional fixed-width settings
     * @param textureInput optional bound texture input summary
     */
    public ArtPathBrushPreset(
            final String guid,
            final String name,
            final Optional<String> id,
            final Optional<String> drawingCurveType,
            final float widthCoefficient,
            final Optional<TextureUvData> textureUvData,
            final Optional<FixWidthData> fixWidthData,
            final Optional<TextureInput> textureInput) {
        this(
                guid,
                name,
                id,
                drawingCurveType,
                widthCoefficient,
                textureUvData,
                fixWidthData,
                textureInput,
                Optional.empty());
    }

    /**
     * Compatibility constructor for callers that only populate the basic five brush metadata fields.
     *
     * @param guid non-blank native {@code CArtPathBrushGuid} string
     * @param name non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient non-negative stroke width coefficient
     */
    public ArtPathBrushPreset(
            final String guid,
            final String name,
            final Optional<String> id,
            final Optional<String> drawingCurveType,
            final float widthCoefficient) {
        this(
                guid,
                name,
                id,
                drawingCurveType,
                widthCoefficient,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Validates and normalizes the ArtPath brush preset metadata.
     *
     * @param guid non-blank native {@code CArtPathBrushGuid} string
     * @param name non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient non-negative stroke width coefficient
     * @param textureUvData optional UV slicing settings
     * @param fixWidthData optional fixed-width settings
     * @param textureInput optional bound texture input summary
     * @param spriteData optional sprite-stamp brush settings
     */
    public ArtPathBrushPreset {
        guid = requireNonBlank(guid, "guid");
        name = requireNonBlank(name, "name");
        id = normalizeOptional(id, "id");
        drawingCurveType = normalizeOptional(drawingCurveType, "drawingCurveType");
        ModelContracts.requireFinite(widthCoefficient, "widthCoefficient");
        if (widthCoefficient < 0.0f) {
            throw new IllegalArgumentException("widthCoefficient must be non-negative: " + widthCoefficient);
        }
        Objects.requireNonNull(textureUvData, "textureUvData");
        Objects.requireNonNull(fixWidthData, "fixWidthData");
        Objects.requireNonNull(textureInput, "textureInput");
        Objects.requireNonNull(spriteData, "spriteData");
    }

    /**
     * UV slicing coordinates for one ArtPath brush ({@code TextureUvData}).
     *
     * @param up upper UV boundary
     * @param upInter upper interpolation boundary
     * @param center center UV line
     * @param downInter lower interpolation boundary
     * @param down lower UV boundary
     * @param inStart stroke-in start UV position
     * @param repeatStart repeat region start UV position
     * @param repeatEnd repeat region end UV position
     * @param outEnd stroke-out end UV position
     */
    @CubismEditor(from = "5.0.00")
    public record TextureUvData(
            float up,
            float upInter,
            float center,
            float downInter,
            float down,
            float inStart,
            float repeatStart,
            float repeatEnd,
            float outEnd) {

        /**
         * Validates that all UV coordinates are finite.
         *
         * @param up upper UV boundary
         * @param upInter upper interpolation boundary
         * @param center center UV line
         * @param downInter lower interpolation boundary
         * @param down lower UV boundary
         * @param inStart stroke-in start UV position
         * @param repeatStart repeat region start UV position
         * @param repeatEnd repeat region end UV position
         * @param outEnd stroke-out end UV position
         */
        public TextureUvData {
            ModelContracts.requireFinite(up, "up");
            ModelContracts.requireFinite(upInter, "upInter");
            ModelContracts.requireFinite(center, "center");
            ModelContracts.requireFinite(downInter, "downInter");
            ModelContracts.requireFinite(down, "down");
            ModelContracts.requireFinite(inStart, "inStart");
            ModelContracts.requireFinite(repeatStart, "repeatStart");
            ModelContracts.requireFinite(repeatEnd, "repeatEnd");
            ModelContracts.requireFinite(outEnd, "outEnd");
        }
    }

    /**
     * Fixed-width settings for one ArtPath brush ({@code FixWidthData}).
     *
     * @param upFixedWidth upper fixed-width ratio
     * @param downFixedWidth lower fixed-width ratio
     */
    @CubismEditor(from = "5.0.00")
    public record FixWidthData(float upFixedWidth, float downFixedWidth) {

        /**
         * Validates that fixed-width values are finite.
         *
         * @param upFixedWidth upper fixed-width ratio
         * @param downFixedWidth lower fixed-width ratio
         */
        public FixWidthData {
            ModelContracts.requireFinite(upFixedWidth, "upFixedWidth");
            ModelContracts.requireFinite(downFixedWidth, "downFixedWidth");
        }
    }

    /**
     * Bound texture resource summary for one ArtPath brush ({@code CArtPathBrush_TextureInput}).
     *
     * @param kind texture input kind ({@code "MODEL_IMAGE"} or {@code "TEXTURE_ATLAS_REGION"})
     * @param resourceGuid native GUID of the bound {@code CModelImage} or {@code CTextureAtlas}
     */
    @CubismEditor(from = "5.0.00")
    public record TextureInput(String kind, String resourceGuid) {

        /** Kind constant for a {@code CTextureInput_ModelImage} binding. */
        public static final String KIND_MODEL_IMAGE = "MODEL_IMAGE";

        /** Kind constant for a {@code CTextureInput_TextureAtlasRegion} binding. */
        public static final String KIND_TEXTURE_ATLAS_REGION = "TEXTURE_ATLAS_REGION";

        /**
         * Validates and normalizes the texture input binding.
         *
         * @param kind texture input kind ({@code "MODEL_IMAGE"} or {@code "TEXTURE_ATLAS_REGION"})
         * @param resourceGuid native GUID of the bound model image or texture atlas
         */
        public TextureInput {
            kind = requireNonBlank(kind, "kind");
            if (!KIND_MODEL_IMAGE.equals(kind) && !KIND_TEXTURE_ATLAS_REGION.equals(kind)) {
                throw new IllegalArgumentException(
                        "kind must be " + KIND_MODEL_IMAGE + " or " + KIND_TEXTURE_ATLAS_REGION + ": " + kind);
            }
            resourceGuid = requireNonBlank(resourceGuid, "resourceGuid");
        }
    }

    /**
     * Sprite-stamp settings for one ArtPath brush ({@code SpriteData}).
     *
     * @param density finite non-negative stamp density
     * @param atlasSizeInfo immutable integer array representing atlas grid dimensions
     * @param atlasUvInfo immutable float array representing atlas UV regions
     * @param useTextureMagnification finite texture magnification multiplier
     */
    @CubismEditor(from = "5.0.00")
    public record SpriteData(
            float density, List<Integer> atlasSizeInfo, List<Float> atlasUvInfo, float useTextureMagnification) {

        /**
         * Validates and defensively copies sprite brush fields.
         *
         * @param density finite non-negative stamp density
         * @param atlasSizeInfo atlas grid dimensions
         * @param atlasUvInfo atlas UV coordinates
         * @param useTextureMagnification finite texture magnification multiplier
         */
        public SpriteData {
            ModelContracts.requireFinite(density, "density");
            if (density < 0.0f) {
                throw new IllegalArgumentException("density must be non-negative: " + density);
            }
            atlasSizeInfo = List.copyOf(Objects.requireNonNull(atlasSizeInfo, "atlasSizeInfo"));
            atlasSizeInfo.forEach(value -> Objects.requireNonNull(value, "atlasSizeInfo element"));
            atlasUvInfo = List.copyOf(Objects.requireNonNull(atlasUvInfo, "atlasUvInfo"));
            for (int index = 0; index < atlasUvInfo.size(); index++) {
                final Float value = Objects.requireNonNull(atlasUvInfo.get(index), "atlasUvInfo element");
                ModelContracts.requireFinite(value, "atlasUvInfo[" + index + "]");
            }
            ModelContracts.requireFinite(useTextureMagnification, "useTextureMagnification");
            if (useTextureMagnification < 0.0f) {
                throw new IllegalArgumentException(
                        "useTextureMagnification must be non-negative: " + useTextureMagnification);
            }
        }
    }

    private static String requireNonBlank(final String value, final String field) {
        final String trimmed = Objects.requireNonNull(value, field).trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return trimmed;
    }

    private static Optional<String> normalizeOptional(final Optional<String> value, final String field) {
        final Optional<String> nonNull = Objects.requireNonNull(value, field);
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
