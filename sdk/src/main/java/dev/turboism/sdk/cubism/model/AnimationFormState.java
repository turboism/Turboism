package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of all Form Animation channels projected from a native Cubism {@code ACForm}.
 *
 * <p>Channel availability depends on the target object type:</p>
 * <ul>
 *   <li>All forms expose {@code points}.</li>
 *   <li>Drawable forms ({@code ArtMesh} and {@code ArtPath}) expose {@code drawOrder},
 *       {@code opacity}, {@code multiplyColor}, and {@code screenColor}.</li>
 *   <li>Deformer forms ({@code WarpDeformer} and {@code RotationDeformer}) expose {@code opacity},
 *       {@code multiplyColor}, and {@code screenColor}.</li>
 *   <li>{@code RotationDeformer} forms additionally expose {@code rotation}.</li>
 *   <li>{@code ArtPath} forms additionally expose {@code artPathPoints}.</li>
 * </ul>
 *
 * @param points immutable ordered list of 2D control-point positions
 * @param drawOrder optional draw order in {@code 0..1000} (drawable forms only)
 * @param opacity optional opacity in {@code [0, 1]} (drawable and deformer forms)
 * @param multiplyColor optional multiply color with RGBA channels in {@code [0, 1]}
 * @param screenColor optional screen color with RGBA channels in {@code [0, 1]}
 * @param rotation optional rotation deformer transform (RotationDeformer forms only)
 * @param artPathPoints optional immutable list of ArtPath control points (ArtPath forms only)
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

    /** Minimum valid draw order value. */
    public static final int MIN_DRAW_ORDER = 0;

    /** Maximum valid draw order value. */
    public static final int MAX_DRAW_ORDER = 1000;

    /**
     * Validates finite bounds, range constraints, and defensively copies collections.
     *
     * @param points ordered list of 2D control-point positions
     * @param drawOrder optional draw order in {@code 0..1000}
     * @param opacity optional opacity in {@code [0, 1]}
     * @param multiplyColor optional multiply color with RGBA channels in {@code [0, 1]}
     * @param screenColor optional screen color with RGBA channels in {@code [0, 1]}
     * @param rotation optional rotation deformer transform
     * @param artPathPoints optional list of ArtPath control points
     */
    public AnimationFormState {
        Objects.requireNonNull(points, "points");
        points = List.copyOf(points);
        for (AnimationFormPoint point : points) {
            Objects.requireNonNull(point, "points entry");
        }
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        drawOrder.ifPresent(AnimationFormState::requireDrawOrder);
        opacity = Objects.requireNonNull(opacity, "opacity");
        opacity.ifPresent(AnimationFormState::requireOpacity);
        multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
        multiplyColor.ifPresent(value -> requireUnitColor(value, "multiplyColor"));
        screenColor = Objects.requireNonNull(screenColor, "screenColor");
        screenColor.ifPresent(value -> requireUnitColor(value, "screenColor"));
        rotation = Objects.requireNonNull(rotation, "rotation");
        artPathPoints = Objects.requireNonNull(artPathPoints, "artPathPoints").map(list -> {
            final List<ArtPathPoint> copy = List.copyOf(list);
            for (ArtPathPoint point : copy) {
                Objects.requireNonNull(point, "artPathPoints entry");
                requireUnitColor(point.color(), "artPathPoint.color");
            }
            return copy;
        });
    }

    /**
     * Creates a minimal state snapshot containing only 2D control-point coordinates.
     *
     * @param points ordered list of 2D control-point positions
     * @return immutable state snapshot with only {@code points} populated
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

    static void requireDrawOrder(final int value) {
        if (value < MIN_DRAW_ORDER || value > MAX_DRAW_ORDER) {
            throw new IllegalArgumentException(
                    "drawOrder must be within " + MIN_DRAW_ORDER + ".." + MAX_DRAW_ORDER + ": " + value);
        }
    }

    static void requireOpacity(final float value) {
        if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
            throw new IllegalArgumentException("opacity must be finite and within [0, 1]: " + value);
        }
    }

    static void requireUnitColor(final Color color, final String name) {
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
