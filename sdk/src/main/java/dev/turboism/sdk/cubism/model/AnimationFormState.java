package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of all Form Animation channels for one native {@code ACForm} instance,
 * covering 2D control-point positions together with optional non-vertex channels supported by the
 * underlying drawable, deformer, rotation deformer, or ArtPath form.
 *
 * @param points immutable ordered list of 2D control-point positions
 * @param drawOrder optional drawable draw order in {@code 0..1000}
 * @param opacity optional form opacity in {@code [0, 1]}
 * @param multiplyColor optional multiply color with channels in {@code [0, 1]}
 * @param screenColor optional screen color with channels in {@code [0, 1]}
 * @param rotation optional rotation deformer transform attributes
 * @param artPathPoints optional immutable ordered list of ArtPath control points with stroke attributes
 */
@CubismEditor
public record AnimationFormState(
        List<AnimationFormPoint> points,
        Optional<Integer> drawOrder,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor,
        Optional<RotationDeformerForm> rotation,
        Optional<List<ArtPathPoint>> artPathPoints) {

    /**
     * Validates channel bounds and defensively copies mutable collections.
     *
     * @param points ordered list of 2D control-point positions
     * @param drawOrder optional drawable draw order in {@code 0..1000}
     * @param opacity optional form opacity in {@code [0, 1]}
     * @param multiplyColor optional multiply color with channels in {@code [0, 1]}
     * @param screenColor optional screen color with channels in {@code [0, 1]}
     * @param rotation optional rotation deformer transform attributes
     * @param artPathPoints optional ordered list of ArtPath control points
     */
    public AnimationFormState {
        Objects.requireNonNull(points, "points");
        points = List.copyOf(points);
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        drawOrder.ifPresent(AnimationFormState::requireDrawOrder);
        opacity = Objects.requireNonNull(opacity, "opacity");
        opacity.ifPresent(AnimationFormState::requireOpacity);
        multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
        multiplyColor.ifPresent(color -> requireUnitColor(color, "multiplyColor"));
        screenColor = Objects.requireNonNull(screenColor, "screenColor");
        screenColor.ifPresent(color -> requireUnitColor(color, "screenColor"));
        rotation = Objects.requireNonNull(rotation, "rotation");
        artPathPoints = Objects.requireNonNull(artPathPoints, "artPathPoints").map(entries -> {
            final List<ArtPathPoint> copy = List.copyOf(entries);
            for (final ArtPathPoint entry : copy) {
                requireUnitColor(entry.color(), "artPathPoints.color");
            }
            return copy;
        });
    }

    /**
     * Creates a snapshot containing only 2D control-point positions and no non-vertex channels.
     *
     * @param points ordered list of 2D control-point positions
     * @return immutable form state snapshot
     */
    public static AnimationFormState ofPoints(final List<AnimationFormPoint> points) {
        return new AnimationFormState(
                points,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    static void requireDrawOrder(final int drawOrder) {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be within 0..1000: " + drawOrder);
        }
    }

    static void requireOpacity(final float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("opacity must be finite and within [0, 1]: " + opacity);
        }
    }

    static void requireUnitColor(final Color color, final String name) {
        Objects.requireNonNull(color, name);
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException(name + " channels must be within [0, 1]: " + color);
        }
    }
}
