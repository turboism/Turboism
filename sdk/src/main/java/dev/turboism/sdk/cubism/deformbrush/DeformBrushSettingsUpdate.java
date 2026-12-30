package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable partial update request for a native Cubism deformation brush setting model.
 *
 * <p>Every field is optional; omitted ({@link Optional#empty()}) fields leave the corresponding
 * host setting unchanged. Provided numeric fields are validated against Cubism Editor's native
 * {@code IBrushSetting} bounds ({@code size}: {@code 0.1..10000.0}, {@code hardness}:
 * {@code 0.0..1.0}, {@code level}: {@code 0.01..1.0}, {@code rotationDegrees}:
 * {@code -180.0..180.0}).</p>
 *
 * @param size optional replacement brush size ({@code 0.1..10000.0})
 * @param hardness optional replacement brush hardness ({@code 0.0..1.0})
 * @param level optional replacement brush strength/level ({@code 0.01..1.0})
 * @param pressureAdjustsSize optional replacement stylus pressure size flag
 * @param shape optional replacement brush tip shape (requires Cubism {@code 5.3.00+})
 * @param rotationDegrees optional replacement rotation angle in degrees ({@code -180.0..180.0},
 *     requires Cubism {@code 5.3.00+})
 */
@CubismEditor(from = "5.0.00")
public record DeformBrushSettingsUpdate(
        Optional<Float> size,
        Optional<Float> hardness,
        Optional<Float> level,
        Optional<Boolean> pressureAdjustsSize,
        Optional<DeformBrushShape> shape,
        Optional<Float> rotationDegrees) {

    /** Minimum native brush size ({@code IBrushSetting.clampSize}). */
    public static final float MIN_SIZE = 0.1F;

    /** Maximum native brush size ({@code IBrushSetting.clampSize}). */
    public static final float MAX_SIZE = 10_000.0F;

    /** Minimum native brush hardness ({@code IBrushSetting.clampHardness}). */
    public static final float MIN_HARDNESS = 0.0F;

    /** Maximum native brush hardness ({@code IBrushSetting.clampHardness}). */
    public static final float MAX_HARDNESS = 1.0F;

    /** Minimum native brush strength/level ({@code IBrushSetting.clampLevel}). */
    public static final float MIN_LEVEL = 0.01F;

    /** Maximum native brush strength/level ({@code IBrushSetting.clampLevel}). */
    public static final float MAX_LEVEL = 1.0F;

    /** Minimum native brush rotation angle in degrees ({@code IBrushSetting.clampRotate}). */
    public static final float MIN_ROTATION_DEGREES = -180.0F;

    /** Maximum native brush rotation angle in degrees ({@code IBrushSetting.clampRotate}). */
    public static final float MAX_ROTATION_DEGREES = 180.0F;

    /**
     * Validates bounds and normalizes null optionals.
     *
     * @param size optional brush size
     * @param hardness optional brush hardness
     * @param level optional brush level
     * @param pressureAdjustsSize optional pressure flag
     * @param shape optional brush shape
     * @param rotationDegrees optional brush rotation in degrees
     */
    public DeformBrushSettingsUpdate {
        size = size == null ? Optional.empty() : size;
        hardness = hardness == null ? Optional.empty() : hardness;
        level = level == null ? Optional.empty() : level;
        pressureAdjustsSize = pressureAdjustsSize == null ? Optional.empty() : pressureAdjustsSize;
        shape = shape == null ? Optional.empty() : shape;
        rotationDegrees = rotationDegrees == null ? Optional.empty() : rotationDegrees;

        size.ifPresent(v -> validateRange("size", v, MIN_SIZE, MAX_SIZE));
        hardness.ifPresent(v -> validateRange("hardness", v, MIN_HARDNESS, MAX_HARDNESS));
        level.ifPresent(v -> validateRange("level", v, MIN_LEVEL, MAX_LEVEL));
        rotationDegrees.ifPresent(v -> validateRange("rotationDegrees", v, MIN_ROTATION_DEGREES, MAX_ROTATION_DEGREES));
    }

    /**
     * Returns whether no fields are set in this update.
     *
     * @return {@code true} if all fields are empty, {@code false} otherwise
     */
    public boolean isEmpty() {
        return size.isEmpty()
                && hardness.isEmpty()
                && level.isEmpty()
                && pressureAdjustsSize.isEmpty()
                && shape.isEmpty()
                && rotationDegrees.isEmpty();
    }

    /**
     * Returns whether this update specifies Cubism {@code 5.3.00+} shape or rotation fields.
     *
     * @return {@code true} if {@link #shape()} or {@link #rotationDegrees()} is present
     */
    public boolean requiresShapeAndRotation() {
        return shape.isPresent() || rotationDegrees.isPresent();
    }

    /**
     * Creates a new mutable builder for constructing a {@link DeformBrushSettingsUpdate}.
     *
     * @return new builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    private static void validateRange(final String field, final float value, final float min, final float max) {
        if (!Float.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                    field + " must be finite and within [" + min + ", " + max + "], got: " + value);
        }
    }

    /** Fluent builder for {@link DeformBrushSettingsUpdate}. */
    public static final class Builder {
        private Float size;
        private Float hardness;
        private Float level;
        private Boolean pressureAdjustsSize;
        private DeformBrushShape shape;
        private Float rotationDegrees;

        private Builder() {}

        /**
         * Sets the brush size ({@code 0.1..10000.0}).
         *
         * @param size brush size
         * @return this builder
         */
        public Builder size(final float size) {
            this.size = size;
            return this;
        }

        /**
         * Sets the brush hardness ({@code 0.0..1.0}).
         *
         * @param hardness brush hardness
         * @return this builder
         */
        public Builder hardness(final float hardness) {
            this.hardness = hardness;
            return this;
        }

        /**
         * Sets the brush strength/level ({@code 0.01..1.0}).
         *
         * @param level brush strength/level
         * @return this builder
         */
        public Builder level(final float level) {
            this.level = level;
            return this;
        }

        /**
         * Sets whether stylus pressure adjusts brush size.
         *
         * @param pressureAdjustsSize pressure flag
         * @return this builder
         */
        public Builder pressureAdjustsSize(final boolean pressureAdjustsSize) {
            this.pressureAdjustsSize = pressureAdjustsSize;
            return this;
        }

        /**
         * Sets the brush tip shape (Cubism {@code 5.3.00+}).
         *
         * @param shape brush shape
         * @return this builder
         */
        @CubismEditor(from = "5.3.00")
        public Builder shape(final DeformBrushShape shape) {
            this.shape = Objects.requireNonNull(shape, "shape");
            return this;
        }

        /**
         * Sets the brush rotation angle in degrees ({@code -180.0..180.0}, Cubism {@code 5.3.00+}).
         *
         * @param rotationDegrees rotation angle in degrees
         * @return this builder
         */
        @CubismEditor(from = "5.3.00")
        public Builder rotationDegrees(final float rotationDegrees) {
            this.rotationDegrees = rotationDegrees;
            return this;
        }

        /**
         * Builds the validated immutable {@link DeformBrushSettingsUpdate}.
         *
         * @return validated update record
         */
        public DeformBrushSettingsUpdate build() {
            return new DeformBrushSettingsUpdate(
                    Optional.ofNullable(size),
                    Optional.ofNullable(hardness),
                    Optional.ofNullable(level),
                    Optional.ofNullable(pressureAdjustsSize),
                    Optional.ofNullable(shape),
                    Optional.ofNullable(rotationDegrees));
        }
    }
}
