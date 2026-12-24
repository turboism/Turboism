package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing independent, non-default ordinary stored Alias form.
 *
 * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
 * @param formGuid native stored form GUID
 * @param opacity optional replacement absolute ordinary opacity in {@code [0, 1]}
 * @param drawOrder optional replacement draw order in {@code 0..1000}
 * @param multiplyColor optional replacement multiply color
 * @param screenColor optional replacement screen color
 */
@CubismEditor(from = "5.3.00")
public record AliasKeyformValues(
        List<AliasAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<Float> opacity,
        Optional<Integer> drawOrder,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor) {

    /**
     * Validates and defensively copies the sparse Alias keyform edit payload.
     *
     * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
     * @param formGuid native stored form GUID
     * @param opacity optional replacement absolute ordinary opacity in {@code [0, 1]}
     * @param drawOrder optional replacement draw order in {@code 0..1000}
     * @param multiplyColor optional replacement multiply color
     * @param screenColor optional replacement screen color
     */
    public AliasKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank()) {
            throw new IllegalArgumentException("blank form GUID");
        }
        Objects.requireNonNull(opacity, "opacity").ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("ordinary opacity outside 0..1");
            }
        });
        Objects.requireNonNull(drawOrder, "drawOrder").ifPresent(value -> {
            if (value < 0 || value > 1000) {
                throw new IllegalArgumentException("draw order outside 0..1000");
            }
        });
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        if (opacity.isEmpty() && drawOrder.isEmpty() && multiplyColor.isEmpty() && screenColor.isEmpty()) {
            throw new IllegalArgumentException("at least one stored value is required");
        }
    }
}
