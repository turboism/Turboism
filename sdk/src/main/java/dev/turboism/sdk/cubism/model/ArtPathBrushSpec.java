package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Specification for creating or updating one custom Cubism 5.0+ ArtPath brush preset in the
 * model's brush catalog ({@code CArtPathBrushSetting}).
 *
 * @param name optional non-blank Editor display name (required for creation)
 * @param id optional native {@code CArtPathBrushId} string
 * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name (for example {@code "SIMPLE"} or {@code "UV_MANAGED"})
 * @param widthCoefficient optional non-negative stroke width coefficient
 * @param textureUvData optional replacement UV slicing settings
 * @param fixWidthData optional replacement fixed-width settings
 * @param textureInput optional texture resource binding to attach and activate
 * @param clearTextureInput {@code true} to clear the active texture input binding (mutually exclusive with {@code textureInput})
 * @param spriteData optional replacement sprite-stamp settings
 */
@CubismEditor(from = "5.0.00")
public record ArtPathBrushSpec(
        Optional<String> name,
        Optional<String> id,
        Optional<String> drawingCurveType,
        Optional<Float> widthCoefficient,
        Optional<ArtPathBrushPreset.TextureUvData> textureUvData,
        Optional<ArtPathBrushPreset.FixWidthData> fixWidthData,
        Optional<ArtPathBrushPreset.TextureInput> textureInput,
        boolean clearTextureInput,
        Optional<ArtPathBrushPreset.SpriteData> spriteData) {

    /**
     * Compatibility constructor without sprite-stamp settings.
     *
     * @param name optional non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient optional non-negative stroke width coefficient
     * @param textureUvData optional replacement UV slicing settings
     * @param fixWidthData optional replacement fixed-width settings
     * @param textureInput optional texture resource binding
     * @param clearTextureInput {@code true} to clear the active texture input binding
     */
    public ArtPathBrushSpec(
            final Optional<String> name,
            final Optional<String> id,
            final Optional<String> drawingCurveType,
            final Optional<Float> widthCoefficient,
            final Optional<ArtPathBrushPreset.TextureUvData> textureUvData,
            final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData,
            final Optional<ArtPathBrushPreset.TextureInput> textureInput,
            final boolean clearTextureInput) {
        this(
                name,
                id,
                drawingCurveType,
                widthCoefficient,
                textureUvData,
                fixWidthData,
                textureInput,
                clearTextureInput,
                Optional.empty());
    }

    /**
     * Convenience constructor without clearing the active texture input or setting sprite data.
     *
     * @param name optional non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient optional non-negative stroke width coefficient
     * @param textureUvData optional replacement UV slicing settings
     * @param fixWidthData optional replacement fixed-width settings
     * @param textureInput optional texture resource binding
     */
    public ArtPathBrushSpec(
            final Optional<String> name,
            final Optional<String> id,
            final Optional<String> drawingCurveType,
            final Optional<Float> widthCoefficient,
            final Optional<ArtPathBrushPreset.TextureUvData> textureUvData,
            final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData,
            final Optional<ArtPathBrushPreset.TextureInput> textureInput) {
        this(
                name,
                id,
                drawingCurveType,
                widthCoefficient,
                textureUvData,
                fixWidthData,
                textureInput,
                false,
                Optional.empty());
    }

    /**
     * Validates and normalizes the custom brush specification.
     *
     * @param name optional non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient optional non-negative stroke width coefficient
     * @param textureUvData optional replacement UV slicing settings
     * @param fixWidthData optional replacement fixed-width settings
     * @param textureInput optional texture resource binding
     * @param clearTextureInput {@code true} to clear the active texture input binding
     * @param spriteData optional replacement sprite-stamp settings
     */
    public ArtPathBrushSpec {
        name = normalizeOptionalNonBlank(name, "name");
        id = normalizeOptionalNonBlank(id, "id");
        drawingCurveType = normalizeOptionalNonBlank(drawingCurveType, "drawingCurveType");
        Objects.requireNonNull(widthCoefficient, "widthCoefficient").ifPresent(value -> {
            ModelContracts.requireFinite(value, "widthCoefficient");
            if (value < 0.0f) {
                throw new IllegalArgumentException("widthCoefficient must be non-negative: " + value);
            }
        });
        Objects.requireNonNull(textureUvData, "textureUvData");
        Objects.requireNonNull(fixWidthData, "fixWidthData");
        Objects.requireNonNull(textureInput, "textureInput");
        Objects.requireNonNull(spriteData, "spriteData");
        if (clearTextureInput && textureInput.isPresent()) {
            throw new IllegalArgumentException("textureInput and clearTextureInput cannot both be set");
        }
    }

    private static Optional<String> normalizeOptionalNonBlank(final Optional<String> value, final String field) {
        final Optional<String> nonNull = Objects.requireNonNull(value, field);
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return Optional.of(trimmed);
    }
}
