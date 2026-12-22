package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** One Warp Deformer exposed through Editor authoring semantics. */
@CubismEditor
public interface WarpDeformer extends Deformer {

    /** Cubism shares this handle editing preference across documents. */
    enum BezierEditType {
        SMOOTH_1,
        SMOOTH_2,
        SMOOTH_3,
        SMOOTH_ALL,
        TYPE_CUBISM_2_1,
        KEEP_RELATION
    }

    /** Returns the application preference, not a stored model property. */
    default BezierEditType globalBezierEditType() {
        throw new UnsupportedOperationException();
    }

    /** Changes the application preference outside document Undo history. */
    default void setGlobalBezierEditType(BezierEditType type) {
        throw new UnsupportedOperationException();
    }

    /** Identifies the Bezier handle lattice independently of conversion divisions. */
    record BezierGrid(int level, int columns, int rows) {
        public static final int PRIMARY = 2;
        public static final int SECONDARY = 3;
        public static final int MIN = 1;
        public static final int MAX = 64;
        private static final String INVALID = "Invalid Bezier edit level or divisions";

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

    /** Returns the handle lattice when the host exposes this edit level. */
    default java.util.Optional<BezierGrid> bezierGrid(int level) {
        return java.util.Optional.empty();
    }

    /** Changes an existing edit level without changing the conversion grid. */
    default void replaceBezierGrid(BezierGrid grid) {
        throw new UnsupportedOperationException();
    }

    /** Returns the deformer's current warp grid dimensions. */
    WarpGrid grid();

    /** Replaces the deformer's warp grid through the Editor authoring path. */
    void replaceGrid(WarpGrid grid);

    /** Detached stored ordinary forms. Does not read a calculated/current form. */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default WarpAuthoringSnapshot authoringSnapshot() {
        throw new UnsupportedOperationException("stored Warp authoring reads are unavailable");
    }

    /** Detached evaluated control points in canvas and direct-parent local space at the current pose. */
    @CubismEditor(from = "5.0.00")
    default WarpEvaluationSnapshot evaluationSnapshot() {
        throw new UnsupportedOperationException("evaluated Warp reads are unavailable");
    }

    /**
     * Writes canvas-space control points into the current active stored keyform in one authoring operation.
     * Inverse-maps canvas coordinates into direct-parent local space through live ancestor transforms.
     */
    @CubismEditor(from = "5.0.00")
    default void setCurrentKeyformCanvasPositions(
            WarpEvaluationSnapshot expected, java.util.List<Point2> canvasControlPoints) {
        throw new UnsupportedOperationException("canvas-space Warp control writes are unavailable");
    }

    /** Compare-and-set controls in existing ordinary forms, in one authoring operation.
     * Complete GUID coordinates and matching stored form identities are required.
     * Grid dimensions, bindings and other forms are preserved. */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformPositions(
            WarpAuthoringSnapshot expected, java.util.List<WarpKeyformPositions> edits) {
        throw new UnsupportedOperationException("stored Warp keyform editing is unavailable");
    }

    /** Compare-and-set sparse control points and/or opacity in existing ordinary forms, in one authoring operation.
     * Complete GUID coordinates and matching stored form identities are required.
     * Grid dimensions, bindings and untouched stored fields are preserved. */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformValues(WarpAuthoringSnapshot expected, java.util.List<WarpKeyformValues> edits) {
        throw new UnsupportedOperationException("stored Warp keyform value editing is unavailable");
    }
    /** Detached neutral Warp geometry and opacity blend shapes. Ordinary axes and extended interpolation are excluded. */
    @CubismEditor(from = "5.0.00")
    default WarpMorphSnapshot morphSnapshot() {
        throw new UnsupportedOperationException("Warp morph reads are unavailable");
    }

    /** Creates one absolute opacity key for a blend parameter with default zero.
     * Requires a neutral Warp with one ordinary base form and no constraints or extended interpolation.
     * The key must be nonzero and within the parameter range. Duplicate keys within the host snap tolerance are rejected.
     * Parent deformers are allowed. Controls, base opacity and parameter values are preserved.
     * The operation participates in the active authoring transaction and its Undo group. */
    @CubismEditor(from = "5.0.00")
    default void createOpacityMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId, float keyValue, float absoluteOpacity) {
        throw new UnsupportedOperationException("Warp opacity morph creation is unavailable");
    }
    /** Creates an absolute control-point blend key on a neutral Warp with no ordinary axes.
     * The blend parameter default must be zero. Parent deformers are allowed.
     * Controls must match the current grid. All other stored forms and parameter values are preserved. */
    @CubismEditor(from = "5.0.00")
    default void createMorphKeyform(
            dev.turboism.sdk.cubism.id.ParameterId parameterId,
            float keyValue,
            java.util.List<Point2> absoluteControlPoints) {
        throw new UnsupportedOperationException("Warp control morph creation is unavailable");
    }
}
