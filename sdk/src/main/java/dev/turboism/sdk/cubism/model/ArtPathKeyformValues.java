package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing independent, non-default ordinary stored ArtPath form.
 *
 * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
 * @param formGuid native stored form GUID
 * @param controlPoints optional replacement control-point list with full point attributes
 * @param drawOrder optional replacement draw order in {@code 0..1000}
 * @param opacity optional replacement absolute ordinary opacity in {@code [0, 1]}
 * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record ArtPathKeyformValues(
        List<ArtPathAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<List<ArtPathPoint>> controlPoints,
        Optional<Integer> drawOrder,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor) {

    /**
     * Compatibility constructor without stored multiply/screen colors.
     *
     * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
     * @param formGuid native stored form GUID
     * @param controlPoints optional replacement control-point list with full point attributes
     * @param drawOrder optional replacement draw order in {@code 0..1000}
     * @param opacity optional replacement absolute ordinary opacity in {@code [0, 1]}
     */
    public ArtPathKeyformValues(
            final List<ArtPathAuthoringSnapshot.Coordinate> coordinates,
            final String formGuid,
            final Optional<List<ArtPathPoint>> controlPoints,
            final Optional<Integer> drawOrder,
            final Optional<Float> opacity) {
        this(coordinates, formGuid, controlPoints, drawOrder, opacity, Optional.empty(), Optional.empty());
    }

    /**
     * Validates and defensively copies the sparse ArtPath keyform edit payload.
     *
     * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
     * @param formGuid native stored form GUID
     * @param controlPoints optional replacement control-point list with full point attributes
     * @param drawOrder optional replacement draw order in {@code 0..1000}
     * @param opacity optional replacement absolute ordinary opacity in {@code [0, 1]}
     * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
     */
    public ArtPathKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank()) {
            throw new IllegalArgumentException("blank form GUID");
        }
        controlPoints = Objects.requireNonNull(controlPoints, "controlPoints").map(points -> {
            final List<ArtPathPoint> copy = List.copyOf(points);
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("controlPoints must not be empty");
            }
            return copy;
        });
        Objects.requireNonNull(drawOrder, "drawOrder").ifPresent(value -> {
            if (value < 0 || value > 1000) {
                throw new IllegalArgumentException("draw order outside 0..1000");
            }
        });
        Objects.requireNonNull(opacity, "opacity").ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("ordinary opacity outside 0..1");
            }
        });
        Objects.requireNonNull(multiplyColor, "multiplyColor")
                .ifPresent(value -> requireUnitColor(value, "multiplyColor"));
        Objects.requireNonNull(screenColor, "screenColor").ifPresent(value -> requireUnitColor(value, "screenColor"));
        if (controlPoints.isEmpty()
                && drawOrder.isEmpty()
                && opacity.isEmpty()
                && multiplyColor.isEmpty()
                && screenColor.isEmpty()) {
            throw new IllegalArgumentException("at least one stored value is required");
        }
    }

    private static void requireUnitColor(final Color color, final String name) {
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException(name + " channels outside 0..1");
        }
    }
}
