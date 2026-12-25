package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of the Editor's ArtPath default brush setting
 * ({@code CArtPathDefaultBrushSetting}).
 *
 * @param width non-negative finite default stroke width
 * @param opacity finite default stroke opacity in {@code [0, 1]}
 * @param color default stroke color
 * @param brushGuid optional native {@code CArtPathBrushGuid} string
 */
@CubismEditor(from = "5.0.00")
public record ArtPathDefaultBrushSetting(float width, float opacity, Color color, Optional<String> brushGuid) {

    /**
     * Validates and normalizes the default brush setting fields.
     *
     * @param width non-negative finite default stroke width
     * @param opacity finite default stroke opacity in {@code [0, 1]}
     * @param color default stroke color
     * @param brushGuid optional native {@code CArtPathBrushGuid} string
     */
    public ArtPathDefaultBrushSetting {
        ModelContracts.requireFinite(width, "width");
        if (width < 0.0f) {
            throw new IllegalArgumentException("width must be non-negative: " + width);
        }
        ModelContracts.requireFinite(opacity, "opacity");
        if (opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("opacity must be in [0, 1]: " + opacity);
        }
        Objects.requireNonNull(color, "color");
        final Optional<String> nonNullGuid = Objects.requireNonNull(brushGuid, "brushGuid");
        if (nonNullGuid.isEmpty()) {
            brushGuid = Optional.empty();
        } else {
            final String trimmed = nonNullGuid.orElseThrow().trim();
            brushGuid = trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
        }
    }
}
