package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Sparse update payload for one Form Animation keyframe committed inside a single native Undo step.
 *
 * <p>Only present fields are written to the target native {@code ACForm}; omitted fields retain
 * their existing values. At least one channel must be specified.</p>
 *
 * @param points optional non-empty replacement 2D control-point positions matching the form's point count
 * @param drawOrder optional replacement draw order in {@code 0..1000} (drawable forms only)
 * @param opacity optional replacement opacity in {@code [0, 1]} (drawable and deformer forms)
 * @param multiplyColor optional replacement multiply color with RGBA channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with RGBA channels in {@code [0, 1]}
 * @param rotation optional replacement rotation deformer transform (RotationDeformer forms only)
 * @param artPathPoints optional non-empty replacement ArtPath control points matching existing point count
 */
@CubismEditor
public record AnimationFormPatch(
        Optional<List<AnimationFormPoint>> points,
        Optional<Integer> drawOrder,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor,
        Optional<RotationDeformerForm> rotation,
        Optional<List<ArtPathPoint>> artPathPoints) {

    /**
     * Validates finite bounds, range constraints, non-emptiness, and defensively copies collections.
     *
     * @param points optional non-empty replacement 2D control-point positions
     * @param drawOrder optional replacement draw order in {@code 0..1000}
     * @param opacity optional replacement opacity in {@code [0, 1]}
     * @param multiplyColor optional replacement multiply color with RGBA channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with RGBA channels in {@code [0, 1]}
     * @param rotation optional replacement rotation deformer transform
     * @param artPathPoints optional non-empty replacement ArtPath control points
     */
    public AnimationFormPatch {
        points = Objects.requireNonNull(points, "points").map(list -> {
            final List<AnimationFormPoint> copy = List.copyOf(list);
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("points must not be empty");
            }
            for (AnimationFormPoint point : copy) {
                Objects.requireNonNull(point, "points entry");
            }
            return copy;
        });
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        drawOrder.ifPresent(AnimationFormState::requireDrawOrder);
        opacity = Objects.requireNonNull(opacity, "opacity");
        opacity.ifPresent(AnimationFormState::requireOpacity);
        multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
        multiplyColor.ifPresent(value -> AnimationFormState.requireUnitColor(value, "multiplyColor"));
        screenColor = Objects.requireNonNull(screenColor, "screenColor");
        screenColor.ifPresent(value -> AnimationFormState.requireUnitColor(value, "screenColor"));
        rotation = Objects.requireNonNull(rotation, "rotation");
        artPathPoints = Objects.requireNonNull(artPathPoints, "artPathPoints").map(list -> {
            final List<ArtPathPoint> copy = List.copyOf(list);
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("artPathPoints must not be empty");
            }
            for (ArtPathPoint point : copy) {
                Objects.requireNonNull(point, "artPathPoints entry");
                AnimationFormState.requireUnitColor(point.color(), "artPathPoint.color");
            }
            return copy;
        });
        if (points.isEmpty()
                && drawOrder.isEmpty()
                && opacity.isEmpty()
                && multiplyColor.isEmpty()
                && screenColor.isEmpty()
                && rotation.isEmpty()
                && artPathPoints.isEmpty()) {
            throw new IllegalArgumentException("At least one Form Animation channel update is required");
        }
    }

    /**
     * Creates a patch that updates only 2D control-point positions.
     *
     * @param points non-empty ordered list of replacement 2D control-point positions
     * @return sparse patch updating only {@code points}
     */
    public static AnimationFormPatch ofPoints(final List<AnimationFormPoint> points) {
        return new AnimationFormPatch(
                Optional.of(Objects.requireNonNull(points, "points")),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Creates a mutable builder for constructing a sparse {@link AnimationFormPatch}.
     *
     * @return new patch builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /** Mutable builder for {@link AnimationFormPatch}. */
    @CubismEditor
    public static final class Builder {
        private Optional<List<AnimationFormPoint>> points = Optional.empty();
        private Optional<Integer> drawOrder = Optional.empty();
        private Optional<Float> opacity = Optional.empty();
        private Optional<Color> multiplyColor = Optional.empty();
        private Optional<Color> screenColor = Optional.empty();
        private Optional<RotationDeformerForm> rotation = Optional.empty();
        private Optional<List<ArtPathPoint>> artPathPoints = Optional.empty();

        private Builder() {}

        /**
         * Sets replacement 2D control-point positions.
         *
         * @param points non-empty ordered list of control-point positions
         * @return this builder
         */
        public Builder points(final List<AnimationFormPoint> points) {
            this.points = Optional.of(Objects.requireNonNull(points, "points"));
            return this;
        }

        /**
         * Sets replacement draw order in {@code 0..1000}.
         *
         * @param drawOrder replacement draw order
         * @return this builder
         */
        public Builder drawOrder(final int drawOrder) {
            this.drawOrder = Optional.of(drawOrder);
            return this;
        }

        /**
         * Sets replacement opacity in {@code [0, 1]}.
         *
         * @param opacity replacement opacity
         * @return this builder
         */
        public Builder opacity(final float opacity) {
            this.opacity = Optional.of(opacity);
            return this;
        }

        /**
         * Sets replacement multiply color with RGBA channels in {@code [0, 1]}.
         *
         * @param multiplyColor replacement multiply color
         * @return this builder
         */
        public Builder multiplyColor(final Color multiplyColor) {
            this.multiplyColor = Optional.of(Objects.requireNonNull(multiplyColor, "multiplyColor"));
            return this;
        }

        /**
         * Sets replacement screen color with RGBA channels in {@code [0, 1]}.
         *
         * @param screenColor replacement screen color
         * @return this builder
         */
        public Builder screenColor(final Color screenColor) {
            this.screenColor = Optional.of(Objects.requireNonNull(screenColor, "screenColor"));
            return this;
        }

        /**
         * Sets replacement RotationDeformer transform.
         *
         * @param rotation replacement rotation deformer transform
         * @return this builder
         */
        public Builder rotation(final RotationDeformerForm rotation) {
            this.rotation = Optional.of(Objects.requireNonNull(rotation, "rotation"));
            return this;
        }

        /**
         * Sets replacement ArtPath control points.
         *
         * @param artPathPoints non-empty ordered list of ArtPath control points
         * @return this builder
         */
        public Builder artPathPoints(final List<ArtPathPoint> artPathPoints) {
            this.artPathPoints = Optional.of(Objects.requireNonNull(artPathPoints, "artPathPoints"));
            return this;
        }

        /**
         * Builds and validates the immutable {@link AnimationFormPatch}.
         *
         * @return validated sparse patch
         */
        public AnimationFormPatch build() {
            return new AnimationFormPatch(
                    points, drawOrder, opacity, multiplyColor, screenColor, rotation, artPathPoints);
        }
    }
}
