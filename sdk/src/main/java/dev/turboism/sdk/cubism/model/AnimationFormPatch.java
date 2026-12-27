package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Sparse update payload for mutating one Form Animation keyframe inside a single native Undo step.
 *
 * <p>Only channels present in this patch are modified; omitted channels keep their current values.
 * At least one channel must be present.</p>
 *
 * @param points optional non-empty ordered replacement 2D control-point positions
 * @param drawOrder optional replacement drawable draw order in {@code 0..1000}
 * @param opacity optional replacement form opacity in {@code [0, 1]}
 * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
 * @param rotation optional replacement rotation deformer transform attributes
 * @param artPathPoints optional non-empty ordered replacement ArtPath control points matching
 *     existing control-point count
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
     * Validates channel bounds, rejects empty patches, and defensively copies collections.
     *
     * @param points optional non-empty ordered replacement 2D control-point positions
     * @param drawOrder optional replacement drawable draw order in {@code 0..1000}
     * @param opacity optional replacement form opacity in {@code [0, 1]}
     * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
     * @param rotation optional replacement rotation deformer transform attributes
     * @param artPathPoints optional non-empty ordered replacement ArtPath control points
     */
    public AnimationFormPatch {
        points = Objects.requireNonNull(points, "points").map(entries -> {
            final List<AnimationFormPoint> copy = List.copyOf(entries);
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("points must not be empty");
            }
            return copy;
        });
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        drawOrder.ifPresent(AnimationFormState::requireDrawOrder);
        opacity = Objects.requireNonNull(opacity, "opacity");
        opacity.ifPresent(AnimationFormState::requireOpacity);
        multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
        multiplyColor.ifPresent(color -> AnimationFormState.requireUnitColor(color, "multiplyColor"));
        screenColor = Objects.requireNonNull(screenColor, "screenColor");
        screenColor.ifPresent(color -> AnimationFormState.requireUnitColor(color, "screenColor"));
        rotation = Objects.requireNonNull(rotation, "rotation");
        artPathPoints = Objects.requireNonNull(artPathPoints, "artPathPoints").map(entries -> {
            final List<ArtPathPoint> copy = List.copyOf(entries);
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("artPathPoints must not be empty");
            }
            for (final ArtPathPoint entry : copy) {
                AnimationFormState.requireUnitColor(entry.color(), "artPathPoints.color");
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
            throw new IllegalArgumentException("at least one form channel must be present");
        }
    }

    /**
     * Creates a sparse patch that updates only 2D control-point positions.
     *
     * @param points non-empty ordered replacement 2D control-point positions
     * @return points-only patch
     */
    public static AnimationFormPatch ofPoints(final List<AnimationFormPoint> points) {
        Objects.requireNonNull(points, "points");
        return new AnimationFormPatch(
                Optional.of(points),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns a new mutable builder for constructing a sparse {@link AnimationFormPatch}.
     *
     * @return new patch builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link AnimationFormPatch}.
     */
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
         * Sets replacement drawable draw order in {@code 0..1000}.
         *
         * @param drawOrder draw order value
         * @return this builder
         */
        public Builder drawOrder(final int drawOrder) {
            this.drawOrder = Optional.of(drawOrder);
            return this;
        }

        /**
         * Sets replacement form opacity in {@code [0, 1]}.
         *
         * @param opacity opacity value
         * @return this builder
         */
        public Builder opacity(final float opacity) {
            this.opacity = Optional.of(opacity);
            return this;
        }

        /**
         * Sets replacement multiply color with channels in {@code [0, 1]}.
         *
         * @param multiplyColor multiply color
         * @return this builder
         */
        public Builder multiplyColor(final Color multiplyColor) {
            this.multiplyColor = Optional.of(Objects.requireNonNull(multiplyColor, "multiplyColor"));
            return this;
        }

        /**
         * Sets replacement screen color with channels in {@code [0, 1]}.
         *
         * @param screenColor screen color
         * @return this builder
         */
        public Builder screenColor(final Color screenColor) {
            this.screenColor = Optional.of(Objects.requireNonNull(screenColor, "screenColor"));
            return this;
        }

        /**
         * Sets replacement rotation deformer transform attributes.
         *
         * @param rotation rotation deformer form values
         * @return this builder
         */
        public Builder rotation(final RotationDeformerForm rotation) {
            this.rotation = Optional.of(Objects.requireNonNull(rotation, "rotation"));
            return this;
        }

        /**
         * Sets replacement ArtPath control points with stroke attributes.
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
