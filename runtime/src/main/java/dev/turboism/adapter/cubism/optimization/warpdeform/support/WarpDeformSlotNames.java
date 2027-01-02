package dev.turboism.adapter.cubism.optimization.warpdeform.support;

/**
 * Shared {@code System.getProperties()} slot names published by warp-deformer edit bridges and read by ASM weavers.
 */
public final class WarpDeformSlotNames {

    /** Startup toggle property gating edit-mode warp and deform-brush acceleration. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpDeformEditAcceleration";

    /** System property publishing the live {@link java.util.concurrent.atomic.AtomicBoolean} active gate. */
    public static final String ACTIVE_PROPERTY = "turboism.warp-deform-edit.active";

    /** System property publishing diagnostic counters. */
    public static final String STATS_PROPERTY = "turboism.warp-deform-edit.stats";

    /** Sub-toggle property gating edit-mode subtree incremental update acceleration. */
    public static final String SUBTREE_ENABLE_PROPERTY = "turboism.optimization.warpDeformEditSubtree";

    /** System property publishing {@code MethodHandle} for {@code updateCore} head intercept. */
    public static final String EDIT_SUBTREE_UPDATE_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-update-model";

    /** System property publishing {@code MethodHandle} for {@code updateCore} tail recording. */
    public static final String EDIT_SUBTREE_END_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-end-model";

    /** System property publishing {@code MethodHandle} for {@code updateArtMeshAppearance} skip gate. */
    public static final String EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY =
            "turboism.warp-deform-edit.subtree-skip-mesh-appearance";

    /** System property publishing {@code MethodHandle} for {@code CWarpDeformerForm.reinit} array reuse. */
    public static final String WARP_REINIT_POS_PROPERTY = "turboism.warp-deform-edit.warp-reinit-pos";

    /** System property publishing {@code MethodHandle} for {@code CRotationDeformerForm.transform_exe} scratch. */
    public static final String ROT_SCRATCH_PROPERTY = "turboism.warp-deform-edit.rot-scratch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} mesh-keyform mutation epoch. */
    public static final String MESH_KEYFORM_EPOCH_PROPERTY = "turboism.warp-deform-edit.mesh-keyform-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} grid mutation epoch. */
    public static final String GRID_MUTATION_EPOCH_PROPERTY = "turboism.warp-deform-edit.grid-mutation-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} local-mesh mutation epoch. */
    public static final String LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-mesh-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} direct local-mesh epoch. */
    public static final String DIRECT_LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.direct-local-mesh-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} topology/visibility epoch. */
    public static final String TOPOLOGY_MUTATION_EPOCH_PROPERTY = "turboism.warp-deform-edit.topology-mutation-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} local-deformer epoch. */
    public static final String LOCAL_DEFORMER_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-deformer-epoch";

    /** System property publishing {@link java.util.concurrent.atomic.AtomicLong} local-glue epoch. */
    public static final String LOCAL_GLUE_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-glue-epoch";

    /** System property publishing {@link ThreadLocal} flagging fast mesh transform worker threads. */
    public static final String FAST_MESH_TRANSFORM_THREAD_PROPERTY =
            "turboism.warp-deform-edit.fast-mesh-transform-thread";

    /** System property publishing {@code MethodHandle} for deformer source mutation tracking. */
    public static final String DEFORMER_MUTATION_PROPERTY = "turboism.warp-deform-edit.deformer-mutation";

    /** System property publishing {@code MethodHandle} for {@code KeyformBindingSource.getKeyIndicesInRange}. */
    public static final String KEYFORM_INDICES_IN_RANGE_PROPERTY = "turboism.warp-deform-edit.key-indices-in-range";

    /** System property publishing {@code MethodHandle} for {@code KeyformGridSource.findKeyform}. */
    public static final String KEYFORM_FIND_PROPERTY = "turboism.warp-deform-edit.find-keyform";

    /** System property publishing the sentinel returned when fast keyform lookup delegates to host code. */
    public static final String KEYFORM_UNHANDLED_PROPERTY = "turboism.warp-deform-edit.keyform-unhandled";

    /** Sub-toggle property gating edit-mode overlay elision and draw acceleration. */
    public static final String OVERLAY_ENABLE_PROPERTY = "turboism.optimization.warpDeformEditOverlay";

    /** System property publishing {@code MethodHandle} for corner triangle overlay draw acceleration. */
    public static final String DRAW_CORNER_TRIANGLE_PROPERTY = "turboism.warp-deform-edit.draw-corner-triangle";

    /** System property publishing {@code MethodHandle} for major grid line overlay draw acceleration. */
    public static final String DRAW_MAJOR_LINES_PROPERTY = "turboism.warp-deform-edit.draw-major-lines";

    /** System property publishing {@code MethodHandle} for detail grid line overlay draw acceleration. */
    public static final String DRAW_DETAIL_LINES_PROPERTY = "turboism.warp-deform-edit.draw-detail-lines";

    /** System property publishing {@code MethodHandle} for selected point buffer upload gating. */
    public static final String DRAW_SELECTED_POINT_UPLOAD_PROPERTY = "turboism.warp-deform-edit.draw-selected-upload";

    /** System property publishing {@code MethodHandle} for soft-selection weight map overlay draw acceleration. */
    public static final String DRAW_SOFT_SELECTION_PROPERTY = "turboism.warp-deform-edit.draw-soft-selection";

    /** System property publishing {@code MethodHandle} for 5.1+ deformer overlay elision gate. */
    public static final String EDIT_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.overlay-elide";

    /** System property publishing {@code MethodHandle} for 5.1+ deformer overlay record tail. */
    public static final String EDIT_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.overlay-record";

    /** System property publishing {@code MethodHandle} for 5.0.x legacy overlay loop elision gate. */
    public static final String EDIT_LEGACY_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-elide";

    /** System property publishing {@code MethodHandle} for 5.0.x legacy overlay loop record tail. */
    public static final String EDIT_LEGACY_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-record";

    /** System property publishing {@code MethodHandle} for selection draw pass elision gate. */
    public static final String EDIT_SELECTION_DRAW_ELIDE_PROPERTY = "turboism.warp-deform-edit.selection-draw-elide";

    /** System property publishing {@code MethodHandle} for selection draw pass record tail. */
    public static final String EDIT_SELECTION_DRAW_RECORD_PROPERTY = "turboism.warp-deform-edit.selection-draw-record";

    /** System property publishing {@code MethodHandle} for ArtMesh selection update elision. */
    public static final String EDIT_SELECTION_MESH_ELIDE_PROPERTY = "turboism.warp-deform-edit.selection-mesh-elide";

    /** System property publishing {@code MethodHandle} for ArtMesh selection create elision. */
    public static final String EDIT_SELECTION_MESH_CREATE_ELIDE_PROPERTY =
            "turboism.warp-deform-edit.selection-mesh-create-elide";

    /** System property publishing {@code MethodHandle} for ArtMesh setVolatile elision. */
    public static final String EDIT_SELECTION_SET_VOLATILE_ELIDE_PROPERTY =
            "turboism.warp-deform-edit.selection-set-volatile-elide";

    /** Sub-toggle property gating Bezier grid and warp inverse-transform acceleration. */
    public static final String BEZIER_ENABLE_PROPERTY = "turboism.optimization.warpDeformBezierGrid";

    /** System property publishing {@code MethodHandle} for {@code CWarpDeformerForm.isInside}. */
    public static final String FORM_IS_INSIDE_PROPERTY = "turboism.warp-deform-edit.form-is-inside";

    /** System property publishing {@code MethodHandle} for {@code CWarpDeformer.transformCanvasToLocal}. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_PROPERTY = "turboism.warp-deform-edit.canvas-to-local";

    /** System property publishing {@code MethodHandle} for {@code CSimpleGrid.get01_ex_quad}. */
    public static final String GET01_EX_QUAD_PROPERTY = "turboism.warp-deform-edit.get01-ex-quad";

    /** System property publishing {@code MethodHandle} for {@code CGridTransform.inverseTransform_3_3_quad}. */
    public static final String INVERSE_QUAD_PROPERTY = "turboism.warp-deform-edit.inverse-quad";

    /** System property publishing {@code MethodHandle} for {@code CGridTransform.isInside}. */
    public static final String GRID_TRANSFORM_IS_INSIDE_PROPERTY = "turboism.warp-deform-edit.grid-is-inside";

    /** System property publishing {@code MethodHandle} for {@code CBezierGrid.createPointsOnBezier}. */
    public static final String CREATE_POINTS_ON_BEZIER_PROPERTY = "turboism.warp-deform-edit.bezier-points";

    /** System property publishing {@code MethodHandle} for 5.3+ extension Bezier drag batch evaluation. */
    public static final String EXTENSION_BEZIER_DRAG_PROPERTY = "turboism.warp-deform-edit.ext-bezier-drag";

    /** System property publishing {@code MethodHandle} for 5.3+ extension Coons patch evaluation. */
    public static final String EXTENSION_COONS_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-coons-eval";

    /** System property publishing {@code MethodHandle} for 5.3+ extension Coons patch inversion. */
    public static final String EXTENSION_COONS_INVERT_PROPERTY = "turboism.warp-deform-edit.ext-coons-invert";

    /** System property publishing {@code MethodHandle} for 5.3+ extension bicubic grid evaluation. */
    public static final String EXTENSION_BICUBIC_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-bicubic-eval";

    private WarpDeformSlotNames() {}
}
