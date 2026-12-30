package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable read-only snapshot of a deformer's recorded original shape (Cubism 5.2.00+).
 *
 * <p>Instances are either {@link Warp} for warp deformers or {@link Rotation} for rotation
 * deformers. A snapshot reflects the native {@code ACDeformerOriginalShape} state at read time,
 * including geometry, update metadata, availability, and auto-refresh policy.</p>
 */
@CubismEditor(from = "5.2.00")
public sealed interface DeformerOriginalShape permits DeformerOriginalShape.Warp, DeformerOriginalShape.Rotation {

    /**
     * How the deformer's recorded original shape was created or last initialized.
     */
    @CubismEditor(from = "5.2.00")
    enum CreationMethod {
        /** Original shape has not been initialized yet. */
        NOT_INITIALIZED,
        /** Captured automatically when the deformer was created. */
        DEFORMER_CREATED,
        /** Captured automatically after a keyform was added. */
        AFTER_KEY_ADDED,
        /** Captured explicitly by user or API update action. */
        MANUAL
    }

    /**
     * Returns the immutable sequence of 2D control-point or anchor positions stored in the original
     * shape.
     *
     * @return immutable list of finite 2D positions
     */
    List<Point2> positions();

    /**
     * Returns the timestamp when the original shape was last updated, or {@link Optional#empty()}
     * when uninitialized.
     *
     * @return optional last updated timestamp
     */
    Optional<ZonedDateTime> lastUpdatedTime();

    /**
     * Returns whether Cubism auto-refresh is currently enabled for this original shape.
     *
     * @return {@code true} if auto-refresh is enabled, otherwise {@code false}
     */
    boolean autoRefreshAvailable();

    /**
     * Returns how this original shape record was created.
     *
     * @return the creation method
     */
    CreationMethod creationMethod();

    /**
     * Returns whether Cubism considers this original shape available (matching native
     * {@code ACDeformerOriginalShape.isAvailable()}, i.e. {@link #lastUpdatedTime()} is present).
     *
     * @return {@code true} if the original shape is available, otherwise {@code false}
     */
    boolean available();

    /**
     * Immutable original-shape snapshot for a {@link WarpDeformer}.
     *
     * @param positions immutable control-point positions
     * @param lastUpdatedTime optional timestamp of last update
     * @param autoRefreshAvailable whether auto-refresh is enabled
     * @param creationMethod how the original shape was created
     * @param available whether the original shape is available
     * @param col column count of the recorded warp grid
     * @param row row count of the recorded warp grid
     */
    @CubismEditor(from = "5.2.00")
    record Warp(
            List<Point2> positions,
            Optional<ZonedDateTime> lastUpdatedTime,
            boolean autoRefreshAvailable,
            CreationMethod creationMethod,
            boolean available,
            int col,
            int row)
            implements DeformerOriginalShape {

        /**
         * Creates a new {@code Warp} original-shape snapshot.
         *
         * @param positions immutable control-point positions
         * @param lastUpdatedTime optional timestamp of last update
         * @param autoRefreshAvailable whether auto-refresh is enabled
         * @param creationMethod how the original shape was created
         * @param available whether the original shape is available
         * @param col column count of the recorded warp grid
         * @param row row count of the recorded warp grid
         */
        public Warp {
            positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
            Objects.requireNonNull(lastUpdatedTime, "lastUpdatedTime");
            Objects.requireNonNull(creationMethod, "creationMethod");
            if (col < 0) {
                throw new IllegalArgumentException("col must be non-negative: " + col);
            }
            if (row < 0) {
                throw new IllegalArgumentException("row must be non-negative: " + row);
            }
        }
    }

    /**
     * Immutable original-shape snapshot for a {@link RotationDeformer}.
     *
     * @param positions immutable anchor/control positions
     * @param lastUpdatedTime optional timestamp of last update
     * @param autoRefreshAvailable whether auto-refresh is enabled
     * @param creationMethod how the original shape was created
     * @param available whether the original shape is available
     * @param baseAngle recorded base angle in degrees
     * @param globalAngle recorded global angle in degrees
     * @param globalScale recorded global scale factor
     * @param circleRadiusTimesScale recorded circle radius multiplied by global scale
     * @param handleLength recorded handle length on canvas
     * @param reflectX whether horizontal reflection is enabled
     * @param reflectY whether vertical reflection is enabled
     */
    @CubismEditor(from = "5.2.00")
    record Rotation(
            List<Point2> positions,
            Optional<ZonedDateTime> lastUpdatedTime,
            boolean autoRefreshAvailable,
            CreationMethod creationMethod,
            boolean available,
            float baseAngle,
            float globalAngle,
            float globalScale,
            float circleRadiusTimesScale,
            float handleLength,
            boolean reflectX,
            boolean reflectY)
            implements DeformerOriginalShape {

        /**
         * Creates a new {@code Rotation} original-shape snapshot.
         *
         * @param positions immutable anchor/control positions
         * @param lastUpdatedTime optional timestamp of last update
         * @param autoRefreshAvailable whether auto-refresh is enabled
         * @param creationMethod how the original shape was created
         * @param available whether the original shape is available
         * @param baseAngle recorded base angle in degrees
         * @param globalAngle recorded global angle in degrees
         * @param globalScale recorded global scale factor
         * @param circleRadiusTimesScale recorded circle radius multiplied by global scale
         * @param handleLength recorded handle length on canvas
         * @param reflectX whether horizontal reflection is enabled
         * @param reflectY whether vertical reflection is enabled
         */
        public Rotation {
            positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
            Objects.requireNonNull(lastUpdatedTime, "lastUpdatedTime");
            Objects.requireNonNull(creationMethod, "creationMethod");
            ModelContracts.requireFinite(baseAngle, "baseAngle");
            ModelContracts.requireFinite(globalAngle, "globalAngle");
            ModelContracts.requireFinite(globalScale, "globalScale");
            ModelContracts.requireFinite(circleRadiusTimesScale, "circleRadiusTimesScale");
            ModelContracts.requireFinite(handleLength, "handleLength");
        }
    }
}
