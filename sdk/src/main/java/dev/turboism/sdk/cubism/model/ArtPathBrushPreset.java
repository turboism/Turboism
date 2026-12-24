package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable metadata for one verified Cubism 5.1+ ArtPath brush preset in the model's brush
 * catalog ({@code CArtPathBrush}).
 *
 * @param guid non-blank native {@code CArtPathBrushGuid} string suitable for {@link ArtPath#setBrushGuid(Optional)}
 * @param name non-blank Editor display name of the brush preset
 * @param id optional native {@code CArtPathBrushId} string
 * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
 * @param widthCoefficient non-negative stroke width coefficient
 */
@CubismEditor(from = "5.1.00")
public record ArtPathBrushPreset(
        String guid, String name, Optional<String> id, Optional<String> drawingCurveType, float widthCoefficient) {

    /**
     * Validates and normalizes the ArtPath brush preset metadata.
     *
     * @param guid non-blank native {@code CArtPathBrushGuid} string
     * @param name non-blank Editor display name
     * @param id optional native {@code CArtPathBrushId} string
     * @param drawingCurveType optional native {@code CArtPathDrawingCurveType} enum name
     * @param widthCoefficient non-negative stroke width coefficient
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
