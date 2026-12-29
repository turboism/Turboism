package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** One Warp Deformer exposed through Editor authoring semantics. */
@CubismEditor
public interface WarpDeformer extends Deformer {

    /** Cubism shares this handle editing preference across documents. */
    enum BezierEditType {
        /** Smooth 1 option. */
        SMOOTH_1,
        /** Smooth 2 option. */
        SMOOTH_2,
        /** Smooth 3 option. */
        SMOOTH_3,
        /** Smooth all option. */
        SMOOTH_ALL,
        /** Type cubism 2 1 option. */
        TYPE_CUBISM_2_1,
        /** Keep relation option. */
        KEEP_RELATION
    }

    /**
     * Returns the application preference, not a stored model property.
     *
     * @return the global bezier edit type
     */
    default BezierEditType globalBezierEditType() {
        throw new UnsupportedOperationException();
    }

    /**
     * Changes the application preference outside document Undo history.
     *
     * @param type the type
     */
    default void setGlobalBezierEditType(BezierEditType type) {
        throw new UnsupportedOperationException();
    }

    /**
     * Identifies the Bezier handle lattice independently of conversion divisions.
     *
     * @param level the level
     * @param columns the columns
     * @param rows the rows
     */
    record BezierGrid(int level, int columns, int rows) {
        /** Constant for primary. */
        public static final int PRIMARY = 2;
        /** Constant for secondary. */
        public static final int SECONDARY = 3;
        /** Constant for min. */
        public static final int MIN = 1;
        /** Constant for max. */
        public static final int MAX = 64;

        private static final String INVALID = "Invalid Bezier edit level or divisions";

        /**
         * Creates a new {@code BezierGrid} instance.
         *
         * @param level the level
         * @param columns the columns
         * @param rows the rows
         */
        public BezierGrid {
            if ((level != PRIMARY && level != SECONDARY)
                    || columns < MIN
                    || columns > MAX
                    || rows < MIN
                    || rows > MAX) {
                throw new IllegalArgumentException(INVALID);
            }
        }
    }

    /**
     * Returns the handle lattice when the host exposes this edit level.
     *
     * @param level the level
     * @return an optional bezier grid
     */
    default java.util.Optional<BezierGrid> bezierGrid(int level) {
        return java.util.Optional.empty();
    }

    /**
     * Changes an existing edit level without changing the conversion grid.
     *
     * @param grid the grid
     */
    default void replaceBezierGrid(BezierGrid grid) {
        throw new UnsupportedOperationException();
    }

    /**
     * Returns the deformer's current warp grid dimensions.
     *
     * @return the grid
     */
    WarpGrid grid();

    /**
     * Replaces the deformer's warp grid through the Editor authoring path.
     *
     * @param grid the grid
     */
    void replaceGrid(WarpGrid grid);

    /**
     * Detached stored ordinary forms. Does not read a calculated/current form.
     *
     * @return the authoring snapshot
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default WarpAuthoringSnapshot authoringSnapshot() {
        throw new UnsupportedOperationException("stored Warp authoring reads are unavailable");
    }

    /**
     * Detached evaluated control points in canvas and direct-parent local space at the current pose.
     *
     * @return the evaluation snapshot
     */
    @CubismEditor(from = "5.0.00")
    default WarpEvaluationSnapshot evaluationSnapshot() {
        throw new UnsupportedOperationException("evaluated Warp reads are unavailable");
    }

    /**
     * Writes canvas-space control points into the current active stored keyform in one authoring operation.
     * Inverse-maps canvas coordinates into direct-parent local space through live ancestor transforms.
     *
     * @param expected the expected
     * @param canvasControlPoints the canvas control points
     */
    @CubismEditor(from = "5.0.00")
    default void setCurrentKeyformCanvasPositions(
            WarpEvaluationSnapshot expected, java.util.List<Point2> canvasControlPoints) {
        throw new UnsupportedOperationException("canvas-space Warp control writes are unavailable");
    }

    /** Compare-and-set controls in existing ordinary forms, in one authoring operation.
     * Complete GUID coordinates and matching stored form identities are required.
     *
     * @param expected the expected
     * @param edits the edits
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformPositions(
            WarpAuthoringSnapshot expected, java.util.List<WarpKeyformPositions> edits) {
        throw new UnsupportedOperationException("stored Warp keyform editing is unavailable");
    }

    /**
     * Compare-and-set canvas-space control points in existing ordinary forms, in one authoring operation.
     * Inverse-maps canvas coordinates into direct-parent local space through live ancestor transforms
     * with round-trip verification before committing the stored keyform batch.
     * Complete GUID coordinates and matching stored form identities are required.
     *
     * @param expected the expected
     * @param edits the edits containing canvas-space control points
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformCanvasPositions(
            WarpAuthoringSnapshot expected, java.util.List<WarpKeyformPositions> edits) {
        throw new UnsupportedOperationException("batch canvas-space Warp keyform editing is unavailable");
    }

    /** Compare-and-set sparse control points and/or opacity in existing ordinary forms, in one authoring operation.
     * Complete GUID coordinates and matching stored form identities are required.
     *
     * @param expected the expected
     * @param edits the edits
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformValues(WarpAuthoringSnapshot expected, java.util.List<WarpKeyformValues> edits) {
        throw new UnsupportedOperationException("stored Warp keyform value editing is unavailable");
    }
    /**
     * Detached neutral Warp geometry and opacity blend shapes. Ordinary axes and extended interpolation are excluded.
     *
     * @return the morph snapshot
     */
    @CubismEditor(from = "5.0.00")
    default WarpMorphSnapshot morphSnapshot() {
        throw new UnsupportedOperationException("Warp morph reads are unavailable");
    }

    /** Creates one absolute opacity key for a blend parameter with default zero.
     * Requires a neutral Warp with one ordinary base form and no constraints or extended interpolation.
     * The key must be nonzero and within the parameter range. Duplicate keys within the host snap tolerance are rejected.
     * Parent deformers are allowed. Controls, base opacity and parameter values are preserved.
     *
     * @param parameterId the parameter ID
     * @param keyValue the key value
     * @param absoluteOpacity the absolute opacity
     */
    @CubismEditor(from = "5.0.00")
    default void createOpacityMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, float absoluteOpacity) {
        throw new UnsupportedOperationException("Warp opacity morph creation is unavailable");
    }
    /** Creates an absolute control-point blend key on a neutral Warp with no ordinary axes.
     * The blend parameter default must be zero. Parent deformers are allowed.
     *
     * @param parameterId the parameter ID
     * @param keyValue the key value
     * @param absoluteControlPoints the absolute control points
     */
    @CubismEditor(from = "5.0.00")
    default void createMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId,
            float keyValue,
            java.util.List<Point2> absoluteControlPoints) {
        throw new UnsupportedOperationException("Warp control morph creation is unavailable");
    }

    /**
     * Smart-expands this Warp Deformer frame to encompass its child elements while preserving
     * child visual positions inside one native Undo entry without mutating editor selection
     * state (Cubism 5.3.00+).
     */
    @CubismEditor(from = "5.3.00")
    default void smartExpand() {
        throw new UnsupportedOperationException("Smart Warp Deformer expansion is unavailable");
    }

    /**
     * Reshapes this Warp Deformer's current active keyform from its Bezier edit lattice
     * inside one native Undo entry without mutating editor selection state.
     *
     * @param editLevel the Bezier edit level ({@link BezierGrid#PRIMARY} or {@link BezierGrid#SECONDARY})
     * @throws IllegalArgumentException when {@code editLevel} is neither {@link BezierGrid#PRIMARY}
     *         nor {@link BezierGrid#SECONDARY}
     */
    @CubismEditor(from = "5.0.00")
    default void reshape(int editLevel) {
        throw new UnsupportedOperationException("Warp Deformer reshaping is unavailable");
    }

    /**
     * Evaluates whether direct child ArtMeshes and child Deformers stay inside this Warp
     * Deformer's evaluated canvas-space frame at the current pose.
     *
     * @return the read-only containment report for this Warp Deformer
     */
    @CubismEditor(from = "5.0.00")
    default DeformerContainmentReport validateContainment() {
        throw new UnsupportedOperationException("Warp Deformer containment validation is unavailable");
    }
}
