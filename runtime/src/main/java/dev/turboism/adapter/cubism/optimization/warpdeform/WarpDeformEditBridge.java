package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge backing edit-mode warp deformation, overlay dirty-gating, and Bezier grid fast paths.
 *
 * <p>All hot-path callbacks are published into {@link System#getProperties()} as exact-typed JDK
 * {@link MethodHandle} slots so woven host bytecode invokes them without boxing or host-type leakage.</p>
 */
public final class WarpDeformEditBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived startup preference. */
    public static final String ENABLE_PROPERTY = WarpDeformEditTarget.ENABLE_PROPERTY;

    /** Shared {@link AtomicBoolean} slot gating inline bytecode loops when the weave is active. */
    public static final String ACTIVE_PROPERTY = "turboism.warp-deform-edit.active";

    /** {@code MethodHandle} slot: {@code (Object form, Object pt) -> int} ({@code -1} fallback, {@code 0/1} result). */
    public static final String FORM_IS_INSIDE_PROPERTY = "turboism.warp-deform-edit.form-is-inside";

    /** {@code MethodHandle} slot: {@code (Object deformer, float[] src, float[] dst, int numPoint) -> boolean}. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_PROPERTY = "turboism.warp-deform-edit.canvas-to-local";

    /** {@code MethodHandle} slot: {@code (Object simpleGrid, float x, float y, Object target, float[] dst) -> Object}. */
    public static final String GET01_EX_QUAD_PROPERTY = "turboism.warp-deform-edit.get01-ex-quad";

    /** {@code MethodHandle} slot: {@code (Object transform, Object src, Object dst) -> Object}. */
    public static final String INVERSE_QUAD_PROPERTY = "turboism.warp-deform-edit.inverse-quad";

    /** {@code MethodHandle} slot: {@code (Object transform, Object pt, boolean isDst) -> int}. */
    public static final String GRID_TRANSFORM_IS_INSIDE_PROPERTY = "turboism.warp-deform-edit.grid-is-inside";

    /** {@code MethodHandle} slot: {@code (Object bezierGrid, int col, int row) -> float[]}. */
    public static final String CREATE_POINTS_ON_BEZIER_PROPERTY = "turboism.warp-deform-edit.bezier-points";

    /** {@code MethodHandle} slot: {@code (Object draw, float[] pos, int col, int row, float opacity, float size, Object color) -> boolean}. */
    public static final String DRAW_CORNER_TRIANGLE_PROPERTY = "turboism.warp-deform-edit.draw-corner-triangle";

    /** {@code MethodHandle} slot: {@code (Object draw, float[] pos, int col, int row, Object color, boolean hide) -> boolean}. */
    public static final String DRAW_MAJOR_LINES_PROPERTY = "turboism.warp-deform-edit.draw-major-lines";

    /** {@code MethodHandle} slot: {@code (Object draw, float[] pos, int col, int row, Object color, boolean show) -> boolean}. */
    public static final String DRAW_DETAIL_LINES_PROPERTY = "turboism.warp-deform-edit.draw-detail-lines";

    /** {@code MethodHandle} slot: {@code (Object bufferWrapper, Object pointRenderer, boolean isPositions) -> boolean}. */
    public static final String DRAW_SELECTED_POINT_UPLOAD_PROPERTY = "turboism.warp-deform-edit.draw-selected-upload";

    /** {@code MethodHandle} slot: {@code (Object draw, Object selection, Object baseColor, float[] pos, int col, int row) -> boolean}. */
    public static final String DRAW_SOFT_SELECTION_PROPERTY = "turboism.warp-deform-edit.draw-soft-selection";

    /** {@code MethodHandle} slot: {@code (updater, model, visibleMeshes, updCtx, viewCtx, ctx5) -> boolean}. */
    public static final String EDIT_SUBTREE_UPDATE_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-update-model";

    /** {@code MethodHandle} slot: {@code (updater, model, visibleMeshes, updCtx, viewCtx, ctx5) -> void}. */
    public static final String EDIT_SUBTREE_END_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-end-model";

    /** {@code MethodHandle} slot: {@code (artMesh, model) -> boolean}. */
    public static final String EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY =
            "turboism.warp-deform-edit.subtree-skip-mesh-appearance";

    /** {@code MethodHandle} slot: {@code (deformer, sceneGraph, hideSelected, visible, rotMode, actionPack) -> boolean}. */
    public static final String EDIT_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.overlay-elide";

    /** {@code MethodHandle} slot: {@code (deformer, hideSelected, visible, rotMode, actionPack) -> void}. */
    public static final String EDIT_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.overlay-record";

    /** {@code MethodHandle} slot: {@code (jView) -> boolean}. */
    public static final String EDIT_LEGACY_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-elide";

    /** {@code MethodHandle} slot: {@code (jView) -> void}. */
    public static final String EDIT_LEGACY_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-record";

    /** {@code MethodHandle} slot: {@code (defaultPositions, warpDeformer, len) -> float[]} (reused or null). */
    public static final String WARP_REINIT_POS_PROPERTY = "turboism.warp-deform-edit.warp-reinit-pos";

    /** {@code MethodHandle} slot: {@code (slotIndex) -> float[2]} scratch buffer (or null on fallback). */
    public static final String ROT_SCRATCH_PROPERTY = "turboism.warp-deform-edit.rot-scratch";

    /** {@code MethodHandle} slot: {@code (viewHolder) -> boolean} for {@code updateSelectionDraw} elision. */
    public static final String EDIT_SELECTION_DRAW_ELIDE_PROPERTY = "turboism.warp-deform-edit.selection-draw-elide";

    /** {@code MethodHandle} slot: {@code (viewHolder) -> void} recording volatile draw entities. */
    public static final String EDIT_SELECTION_DRAW_RECORD_PROPERTY = "turboism.warp-deform-edit.selection-draw-record";

    /** {@code MethodHandle} slot: {@code (drawEntity, actionPack, selected, glued) -> boolean} mesh update elision. */
    public static final String EDIT_SELECTION_MESH_ELIDE_PROPERTY = "turboism.warp-deform-edit.selection-mesh-elide";

    /** {@code MethodHandle} slot: {@code (artMesh, actionPack, selected, glued) -> boolean} lazy mesh create gate. */
    public static final String EDIT_SELECTION_MESH_CREATE_ELIDE_PROPERTY =
            "turboism.warp-deform-edit.selection-mesh-create-elide";

    /** {@code MethodHandle} slot: {@code (drawEntity, actionPack, selected, glued) -> boolean} volatile elision. */
    public static final String EDIT_SELECTION_SET_VOLATILE_ELIDE_PROPERTY =
            "turboism.warp-deform-edit.selection-set-volatile-elide";

    /** {@code AtomicLong} epoch slot incremented on {@code CArtMeshForm} keyform updates. */
    public static final String MESH_KEYFORM_EPOCH_PROPERTY = "turboism.warp-deform-edit.mesh-keyform-epoch";

    /** {@code AtomicLong} epoch slot incremented on {@code KeyformGridSource} and binding mutations. */
    public static final String GRID_MUTATION_EPOCH_PROPERTY = "turboism.warp-deform-edit.grid-mutation-epoch";

    /** {@code AtomicLong} epoch slot incremented on local ArtMesh, visibility, or GPU-mesh mutations. */
    public static final String LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-mesh-epoch";

    /** {@code AtomicLong} epoch slot incremented on direct unversioned ArtMesh position or draw-order writes. */
    public static final String DIRECT_LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.direct-local-mesh-epoch";

    /** {@code ThreadLocal<Boolean>} flag suppressing {@code localMeshEpoch} during incremental fast transforms. */
    public static final String FAST_MESH_TRANSFORM_THREAD_PROPERTY =
            "turboism.warp-deform-edit.fast-mesh-transform-thread";

    /** {@code MethodHandle} slot: {@code (Object source) -> void} recording mutated deformer sources. */
    public static final String DEFORMER_MUTATION_PROPERTY = "turboism.warp-deform-edit.deformer-mutation";

    /** {@code MethodHandle} slot: {@code (binding) -> List<Integer>} fast range key indices. */
    public static final String KEYFORM_INDICES_IN_RANGE_PROPERTY = "turboism.warp-deform-edit.key-indices-in-range";

    /** {@code MethodHandle} slot: {@code (gridSource, paramSet, searchTypeOrdinal) -> KeyformOnGrid}. */
    public static final String KEYFORM_FIND_PROPERTY = "turboism.warp-deform-edit.find-keyform";

    /** Sentinel object returned by {@link #KEYFORM_FIND_PROPERTY} to fall through to host code. */
    public static final String KEYFORM_UNHANDLED_PROPERTY = "turboism.warp-deform-edit.keyform-unhandled";

    /** {@code MethodHandle} slot: {@code (oldGrid, newGrid, prevParams, curParams, col, row, pts) -> List}. */
    public static final String EXTENSION_BEZIER_DRAG_PROPERTY = "turboism.warp-deform-edit.ext-bezier-drag";

    /** {@code MethodHandle} slot: {@code (nw, ne, sw, se, u, v) -> GVector2}. */
    public static final String EXTENSION_COONS_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-coons-eval";

    /** {@code MethodHandle} slot: {@code (nw, ne, sw, se, target, u0, v0) -> extension.a.j}. */
    public static final String EXTENSION_COONS_INVERT_PROPERTY = "turboism.warp-deform-edit.ext-coons-invert";

    /** {@code MethodHandle} slot: {@code (points, col, row, u, v) -> GVector2}. */
    public static final String EXTENSION_BICUBIC_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-bicubic-eval";

    /** Diagnostic counter snapshot slot ({@code Supplier<Map<String, Long>>}). */
    public static final String STATS_PROPERTY = "turboism.warp-deform-edit.stats";

    private static final String IC_GRID_OWNER = "com/live2d/cubism/doc/model/deformer/warp/grid/ICGrid";
    private static final String POINT_REF_BASE_NAME = "baseColor";
    private static final String GET_POSITIONS_METHOD = "getPositions";
    private static final String SET_POSITIONS_METHOD = "setPositions";
    private static final String GET_INDICES_METHOD = "getIndices";
    private static final String SET_INDICES_METHOD = "setIndices";
    private static final String GET_COLORS_METHOD = "getColors";
    private static final String SET_COLORS_METHOD = "setColors";
    private static final String GET_STEP_METHOD = "getStep";
    private static final String SET_STEP_METHOD = "setStep";
    private static final String UPDATE_MESH_DATA_METHOD = "updateMeshData";
    private static final String BUFFER_UPLOAD_METHOD = "l";
    private static final String SET_COLOR_METHOD = "setColor";
    private static final String TO_PREMULTIPLIED_METHOD = "toPremultiplied";
    private static final String FLOAT_ARRAY_DESCRIPTOR = "[F";
    private static final String INT_ARRAY_DESCRIPTOR = "[I";
    private static final String VOID_DESCRIPTOR = "()V";
    private static final String BOOLEAN_DESCRIPTOR = "()Z";
    private static final String INT_DESCRIPTOR = "()I";
    private static final String FLOAT_DESCRIPTOR = "()F";
    private static final String SET_FLOAT_ARRAY_DESCRIPTOR = "([F)V";
    private static final String SET_INT_ARRAY_DESCRIPTOR = "([I)V";
    private static final String SET_INT_DESCRIPTOR = "(I)V";
    private static final String SET_BOOLEAN_DESCRIPTOR = "(Z)V";
    private static final String SET_COLOR_TWO_ARG_DESCRIPTOR =
            "(Ljava/lang/String;L" + WarpDeformEditTarget.CCOLOR_OWNER + ";)V";
    private static final String SET_COLOR_THREE_ARG_DESCRIPTOR =
            "(Ljava/lang/String;L" + WarpDeformEditTarget.CCOLOR_OWNER + ";Ljava/lang/Integer;)V";
    private static final String FIELD_WHITE_CORNER = "eTriangleOnCornerWhite";
    private static final String FIELD_BLACK_CORNER = "eTriangleOnCornerBlack";
    private static final String FIELD_LINE_NORMAL = "eWarpGridLineNormal";
    private static final String FIELD_LINE_SELECTED = "eWarpGridLineSelected";
    private static final String FIELD_WEIGHT_MAP = "eWarpDeformerWeightMap";
    private static final String FIELD_OFF_SET = "OFF_SET";
    private static final String FIELD_MIN_DIV = "MIN_DIV";
    private static final String FIELD_MAX_DIV = "MAX_DIV";
    private static final String FIELD_COMPANION = "Companion";
    private static final String FIELD_SORTING_LAYER_A = "a";

    private static final int CORNER_POSITION_FLOATS = 24;
    private static final int CORNER_INDEX_COUNT = 12;
    private static final float CORNER_SIZE_MULTIPLIER = 3.0f;
    private static final float WHITE_CORNER_Z = 0.2f;
    private static final float BLACK_CORNER_Z = 0.1f;
    private static final float WHITE_CORNER_SCALE = 0.6f;
    private static final float BLACK_CORNER_SCALE = 1.0f;
    private static final int STEP_2D = 2;
    private static final int COLOR_STRIDE = 4;
    private static final float WEIGHT_NEIGHBOR_DIVISOR = 4.0f;
    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final float WEIGHT_UNSET = Float.NaN;
    private static final String STAT_ACTIVE = "active";
    private static final String STAT_FORM_IS_INSIDE = "formIsInsideCalls";
    private static final String STAT_CANVAS_TO_LOCAL = "canvasToLocalCalls";
    private static final String STAT_GET01_EX_QUAD = "get01ExQuadCalls";
    private static final String STAT_INVERSE_QUAD = "inverseQuadCalls";
    private static final String STAT_GRID_IS_INSIDE = "gridIsInsideCalls";
    private static final String STAT_BEZIER_POINTS = "bezierPointsCalls";
    private static final String STAT_CORNER_TRIANGLE = "cornerTriangleCalls";
    private static final String STAT_MAJOR_LINES = "majorLinesCalls";
    private static final String STAT_DETAIL_LINES = "detailLinesCalls";
    private static final String STAT_SELECTED_UPLOAD_ELIDED = "selectedUploadElided";
    private static final String STAT_SOFT_SELECTION = "softSelectionCalls";
    private static final String STAT_OVERLAY_UPLOADS_ELIDED = "overlayUploadsElided";
    private static final String STAT_FAST_MODEL_UPDATES = "fastModelUpdates";
    private static final String STAT_FALLBACK_MODEL_UPDATES = "fallbackModelUpdates";
    private static final String STAT_DIRTY_DEFORMERS = "dirtyDeformersProcessed";
    private static final String STAT_SKIPPED_DEFORMERS = "skippedDeformers";
    private static final String STAT_DIRTY_MESHES = "dirtyMeshesProcessed";
    private static final String STAT_SKIPPED_MESHES = "skippedMeshes";
    private static final String STAT_APPEARANCE_SKIPPED = "appearanceSkipped";
    private static final String STAT_FULL_ARRAY_HASHES = "fullArrayHashes";
    private static final String STAT_PARALLEL_DEFORMER_LEVELS = "parallelDeformerLevels";
    private static final String STAT_PARALLEL_MESH_BATCHES = "parallelMeshBatches";
    private static final String STAT_OVERLAY_ELISIONS = "overlayElisions";
    private static final String STAT_OVERLAY_UPDATES = "overlayUpdates";
    private static final String STAT_WARP_REINIT_REUSED = "warpReinitPosReused";
    private static final String STAT_ROT_SCRATCH_USED = "rotScratchReused";
    private static final String STAT_SELECTION_DRAW_ELISIONS = "selectionDrawElisions";
    private static final String STAT_SELECTION_DRAW_UPDATES = "selectionDrawUpdates";
    private static final String STAT_SELECTION_MESH_ELISIONS = "selectionMeshElisions";
    private static final String STAT_SELECTION_MESH_CREATE_ELISIONS = "selectionMeshCreateElisions";
    private static final String STAT_SELECTION_SET_VOLATILE_ELISIONS = "selectionSetVolatileElisions";
    private static final String STAT_KEY_INDICES_FAST_CALLS = "keyIndicesInRangeFastCalls";
    private static final String STAT_FIND_KEYFORM_FAST_CALLS = "findKeyformFastCalls";
    private static final String STAT_EXT_BEZIER_DRAG_CALLS = "extBezierDragCalls";
    private static final String STAT_EXT_COONS_EVAL_CALLS = "extCoonsEvalCalls";
    private static final String STAT_EXT_COONS_INVERT_CALLS = "extCoonsInvertCalls";
    private static final String STAT_EXT_BICUBIC_EVAL_CALLS = "extBicubicEvalCalls";
    private static final String STAT_FAILURES = "failures";
    private static final int ROT_SCRATCH_SLOTS = 8;
    private static final int SEARCH_EXACT_ORDINAL = -1;
    private static final int SEARCH_EQUAL_ORDINAL = 0;
    private static final int SEARCH_LESS_OR_EQUAL_ORDINAL = 1;
    private static final int SEARCH_NEAREST_ORDINAL = 2;
    private static final int REPEAT_SCRATCH_INIT_CAP = 32;
    private static final int REPEAT_CANDIDATE_EXTRA = 2;
    private static final int MAX_REPEAT_WALK_FACTOR = 4;
    private static final int MAX_REPEAT_WALK_SLACK = 16;
    private static final Object KEYFORM_UNHANDLED = new Object();
    private static final ThreadLocal<KeyformScratch> KEYFORM_SCRATCH = ThreadLocal.withInitial(KeyformScratch::new);

    private static final ThreadLocal<double[]> DOUBLE2_SCRATCH = ThreadLocal.withInitial(() -> new double[2]);
    private static final ThreadLocal<float[]> FLOAT2_SCRATCH = ThreadLocal.withInitial(() -> new float[2]);
    private static final ThreadLocal<float[]> CORNER_SCRATCH =
            ThreadLocal.withInitial(() -> new float[CORNER_POSITION_FLOATS]);
    private static final ThreadLocal<float[]> WEIGHT_SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<float[][]> ROT_SCRATCH =
            ThreadLocal.withInitial(() -> new float[ROT_SCRATCH_SLOTS][2]);

    private static final AtomicLong PREF_EPOCH = new AtomicLong();
    private static final CopyOnWriteArraySet<WarpDeformEditBridge> LIVE_BRIDGES = new CopyOnWriteArraySet<>();
    private static volatile boolean configuredDefault = true;

    private final Class<?> warpFormClass;
    private final Class<?> warpDeformerClass;
    private final Class<?> simpleGridClass;
    private final Class<?> rectangleGridClass;
    private final Class<?> gmesh2Class;
    private final Class<?> warpPointRefClass;
    private final Object sortingLayerNormal;
    private final Object opaqueWhiteColor;
    private final int bezierOffsetPow;
    private final int bezierMinDiv;
    private final int bezierMaxDiv;

    private final MethodHandle formGetGridTestImpl;
    private final MethodHandle formGetPositions;
    private final MethodHandle legacySimpleGridGet01;
    private final MethodHandle debugFlagGetter;
    private final MethodHandle warpDeformerGetSource;
    private final MethodHandle warpDeformerGetCalculatedForm;
    private final MethodHandle warpSourceIsQuadTransform;
    private final MethodHandle warpSourceGetCol;
    private final MethodHandle warpSourceGetRow;
    private final MethodHandle simpleGridGetCol;
    private final MethodHandle simpleGridGetRow;
    private final MethodHandle simpleGridGetPoints;
    private final MethodHandle simpleGridGetBoundsRect;
    private final MethodHandle gridTransformGetSrcGrid;
    private final MethodHandle gridTransformGetDstGrid;
    private final MethodHandle icGridGet01;
    private final MethodHandle rectangleGridGetRect;
    private final MethodHandle grectfGetX;
    private final MethodHandle grectfGetY;
    private final MethodHandle grectfGetWidth;
    private final MethodHandle grectfGetHeight;
    private final MethodHandle grectfContains;
    private final MethodHandle vec2CtorNoArgs;
    private final MethodHandle vec2GetX;
    private final MethodHandle vec2GetY;
    private final MethodHandle vec2SetX;
    private final MethodHandle vec2SetY;
    private final MethodHandle vec3SetZ;
    private final MethodHandle bezierGridGetBezierCol;
    private final MethodHandle bezierGridGetBezierRow;
    private final MethodHandle bezierGridGetBezierPtRef;
    private final MethodHandle bezierPtGetAnchor;
    private final MethodHandle bezierPtGetCn;
    private final MethodHandle bezierPtGetCs;
    private final MethodHandle bezierPtGetCw;
    private final MethodHandle bezierPtGetCe;
    private final MethodHandle entitySetEnabled;
    private final MethodHandle entityGetTransform;
    private final MethodHandle transformGetPosition;
    private final MethodHandle simpleMeshEntityGetContainer;
    private final MethodHandle simpleMeshEntityGetRenderer;
    private final MethodHandle meshContainerGetMesh;
    private final MethodHandle meshRendererGetMaterial;
    private final MethodHandle simpleLinesEntityGetRenderer;
    private final MethodHandle lineRendererSetSortingLayer;
    private final MethodHandle lineRendererGetStep;
    private final MethodHandle lineRendererSetStep;
    private final MethodHandle lineRendererGetPositions;
    private final MethodHandle lineRendererSetPositions;
    private final MethodHandle lineRendererGetIndices;
    private final MethodHandle lineRendererSetIndices;
    private final MethodHandle lineRendererUpdateMeshData;
    private final MethodHandle lineRendererGetPositionsBuffer;
    private final MethodHandle lineRendererGetMaterial;
    private final MethodHandle pointRendererGetPositions;
    private final MethodHandle pointRendererGetColors;
    private final MethodHandle meshGetPositions;
    private final MethodHandle meshSetPositions;
    private final MethodHandle meshGetIndices;
    private final MethodHandle meshSetIndices;
    private final MethodHandle meshGetColors;
    private final MethodHandle meshSetColors;
    private final MethodHandle meshGetPositionsBuffer;
    private final MethodHandle meshGetIndicesBuffer;
    private final MethodHandle meshGetUvsBuffer;
    private final MethodHandle meshGetColorsBuffer;
    private final MethodHandle floatBufferUpload;
    private final MethodHandle intBufferUpload;
    private final MethodHandle materialSetColor;
    private final MethodHandle colorCtorFloats;
    private final MethodHandle colorToPremultiplied;
    private final MethodHandle colorGetRed;
    private final MethodHandle colorGetGreen;
    private final MethodHandle colorGetBlue;
    private final MethodHandle colorGetAlpha;
    private final MethodHandle selectionGetPointSelector;
    private final MethodHandle pointSelectorGetSelectedPoints;
    private final MethodHandle pointSelectorGetWeightMap;
    private final MethodHandle warpPointRefIndex;

    private final HostHandles.HostField drawWhiteCornerField;
    private final HostHandles.HostField drawBlackCornerField;
    private final HostHandles.HostField drawLineNormalField;
    private final HostHandles.HostField drawLineSelectedField;
    private final HostHandles.HostField drawWeightMapField;

    private final WeakIdentityCache<Object, CornerOverlayState> cornerCache = new WeakIdentityCache<>();
    private final WeakIdentityCache<Object, LineOverlayState> lineCache = new WeakIdentityCache<>();
    private final WeakIdentityCache<Object, FloatArraySnapshot> selectedBufferCache = new WeakIdentityCache<>();
    private final WeakIdentityCache<Object, WeightMapOverlayState> weightMapCache = new WeakIdentityCache<>();
    private final ClassLoader hostLoader;
    private final EditSubtreeHandles subtreeHandles;
    private final EditSubtreeCompiledAccessors.OverlayOps overlayOps;
    private final EditSubtreeCompiledAccessors.KeyformOps keyformOps;
    private final AtomicLong meshKeyformEpoch = new AtomicLong();
    private final AtomicLong gridMutationEpoch = new AtomicLong();
    private final AtomicLong localMeshEpoch = new AtomicLong();
    private final AtomicLong directLocalMeshEpoch = new AtomicLong();
    private final ThreadLocal<Boolean> fastMeshTransformThread = new ThreadLocal<>();
    private final SubtreeParallelExecutor parallelExecutor;
    private final EditSubtreeCoordinator editSubtreeCoordinator;
    private final EditOverlayElisionCoordinator editOverlayCoordinator;
    private final ExtensionBezierSupport extensionBezierSupport;

    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean activeSlot = new AtomicBoolean();
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;

    private final LongAdder formIsInsideCalls = new LongAdder();
    private final LongAdder canvasToLocalCalls = new LongAdder();
    private final LongAdder get01ExQuadCalls = new LongAdder();
    private final LongAdder inverseQuadCalls = new LongAdder();
    private final LongAdder gridIsInsideCalls = new LongAdder();
    private final LongAdder bezierPointsCalls = new LongAdder();
    private final LongAdder keyIndicesInRangeFastCalls = new LongAdder();
    private final LongAdder findKeyformFastCalls = new LongAdder();
    private final LongAdder extBezierDragCalls = new LongAdder();
    private final LongAdder extCoonsEvalCalls = new LongAdder();
    private final LongAdder extCoonsInvertCalls = new LongAdder();
    private final LongAdder extBicubicEvalCalls = new LongAdder();
    private final LongAdder cornerTriangleCalls = new LongAdder();
    private final LongAdder majorLinesCalls = new LongAdder();
    private final LongAdder detailLinesCalls = new LongAdder();
    private final LongAdder selectedUploadElided = new LongAdder();
    private final LongAdder softSelectionCalls = new LongAdder();
    private final LongAdder overlayUploadsElided = new LongAdder();
    private final LongAdder warpReinitPosReused = new LongAdder();
    private final LongAdder rotScratchReused = new LongAdder();
    private final LongAdder failures = new LongAdder();

    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    /** Sets the default enable state used when {@link #ENABLE_PROPERTY} is unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        PREF_EPOCH.incrementAndGet();
        for (final WarpDeformEditBridge bridge : LIVE_BRIDGES) {
            bridge.isOperational();
        }
    }

    /** Returns whether this optimization is enabled by explicit property or configured default. */
    public static boolean enabledByPreference() {
        final String property = System.getProperty(ENABLE_PROPERTY);
        return property == null ? configuredDefault : Boolean.parseBoolean(property);
    }

    /**
     * Resolves all reviewed host members on {@code loader} for fail-closed bridge installation.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this.hostLoader = Objects.requireNonNull(loader, "loader");

        warpFormClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_FORM_OWNER);
        warpDeformerClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DEFORMER_OWNER);
        final Class<?> warpSourceClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_SOURCE_OWNER);
        simpleGridClass = HostHandles.load(loader, WarpDeformEditTarget.SIMPLE_GRID_OWNER);
        final Class<?> gridTransformClass = HostHandles.load(loader, WarpDeformEditTarget.GRID_TRANSFORM_OWNER);
        final Class<?> icGridClass = HostHandles.load(loader, IC_GRID_OWNER);
        rectangleGridClass = HostHandles.load(loader, WarpDeformEditTarget.RECTANGLE_GRID_OWNER);
        final Class<?> bezierGridClass = HostHandles.load(loader, WarpDeformEditTarget.BEZIER_GRID_OWNER);
        final Class<?> bezierPtClass = HostHandles.load(loader, WarpDeformEditTarget.BEZIER_PT_OWNER);
        final Class<?> warpDrawClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DRAW_OWNER);
        final Class<?> warpSelectionClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_SELECTION_OWNER);
        warpPointRefClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_POINT_REF_OWNER);
        final Class<?> pointSelectorClass = HostHandles.load(loader, WarpDeformEditTarget.POINT_SELECTOR_OWNER);
        final Class<?> rectClass = HostHandles.load(loader, WarpDeformEditTarget.GRECTF_OWNER);
        final Class<?> vec2Class = HostHandles.load(loader, WarpDeformEditTarget.GVECTOR2_OWNER);
        final Class<?> vec3Class = HostHandles.load(loader, WarpDeformEditTarget.GVECTOR3_OWNER);
        final Class<?> entityClass = HostHandles.load(loader, WarpDeformEditTarget.GENTITY_OWNER);
        final Class<?> simpleMeshEntityClass = HostHandles.load(loader, WarpDeformEditTarget.SIMPLE_MESH_ENTITY_OWNER);
        final Class<?> simpleLinesEntityClass =
                HostHandles.load(loader, WarpDeformEditTarget.SIMPLE_LINES_ENTITY_OWNER);
        final Class<?> transformClass = HostHandles.load(loader, WarpDeformEditTarget.GTRANSFORM_OWNER);
        final Class<?> meshContainerClass = HostHandles.load(loader, WarpDeformEditTarget.GMESH_CONTAINER_OWNER);
        final Class<?> meshRendererClass = HostHandles.load(loader, WarpDeformEditTarget.GMESH_RENDERER_OWNER);
        final Class<?> lineRendererClass = HostHandles.load(loader, WarpDeformEditTarget.GLINE_RENDERER_OWNER);
        final Class<?> pointRendererClass = HostHandles.load(loader, WarpDeformEditTarget.GPOINT_RENDERER_OWNER);
        final Class<?> sortingLayerValueClass =
                HostHandles.load(loader, WarpDeformEditTarget.SORTING_LAYER_VALUE_OWNER);
        final Class<?> meshBaseClass = HostHandles.load(loader, WarpDeformEditTarget.MESH_BASE_OWNER);
        gmesh2Class = HostHandles.load(loader, WarpDeformEditTarget.GMESH2_OWNER);
        final Class<?> floatBufferClass = HostHandles.load(loader, WarpDeformEditTarget.FLOAT_BUFFER_OWNER);
        final Class<?> intBufferClass = HostHandles.load(loader, WarpDeformEditTarget.INT_BUFFER_OWNER);
        final Class<?> materialClass = HostHandles.load(loader, WarpDeformEditTarget.GMATERIAL_OWNER);
        final Class<?> colorClass = HostHandles.load(loader, WarpDeformEditTarget.CCOLOR_OWNER);
        final Class<?> colorCompanionClass = HostHandles.load(loader, WarpDeformEditTarget.CCOLOR_COMPANION_OWNER);
        final Class<?> legacyGridClass = HostHandles.load(loader, WarpDeformEditTarget.LEGACY_SIMPLE_GRID_OWNER);
        final Class<?> debugFlagClass = HostHandles.load(loader, WarpDeformEditTarget.DEBUG_FLAG_OWNER);

        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);
        final MethodType intArrUnary = MethodType.methodType(int[].class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);

        formGetGridTestImpl = HostHandles.virtual(
                warpFormClass,
                "getGrid_testImpl",
                "()L" + WarpDeformEditTarget.LEGACY_SIMPLE_GRID_OWNER + ";",
                objUnary);
        formGetPositions = HostHandles.virtual(warpFormClass, GET_POSITIONS_METHOD, "()[F", floatArrUnary);
        legacySimpleGridGet01 = HostHandles.virtual(
                legacyGridClass,
                "get01",
                "(DD[D)[D",
                MethodType.methodType(Object.class, Object.class, double.class, double.class, double[].class));
        debugFlagGetter =
                HostHandles.staticCall(debugFlagClass, "b", BOOLEAN_DESCRIPTOR, MethodType.methodType(boolean.class));

        warpDeformerGetSource = HostHandles.virtual(
                warpDeformerClass, "getSource", "()L" + WarpDeformEditTarget.WARP_SOURCE_OWNER + ";", objUnary);
        warpDeformerGetCalculatedForm = HostHandles.virtual(
                warpDeformerClass, "getCalculatedForm", "()L" + WarpDeformEditTarget.WARP_FORM_OWNER + ";", objUnary);
        warpSourceIsQuadTransform =
                HostHandles.virtual(warpSourceClass, "isQuadTransform", BOOLEAN_DESCRIPTOR, boolUnary);
        warpSourceGetCol = HostHandles.virtual(warpSourceClass, "getCol", INT_DESCRIPTOR, intUnary);
        warpSourceGetRow = HostHandles.virtual(warpSourceClass, "getRow", INT_DESCRIPTOR, intUnary);

        simpleGridGetCol = HostHandles.virtual(simpleGridClass, "getCol", INT_DESCRIPTOR, intUnary);
        simpleGridGetRow = HostHandles.virtual(simpleGridClass, "getRow", INT_DESCRIPTOR, intUnary);
        simpleGridGetPoints = HostHandles.virtual(simpleGridClass, "getPoints", "()[F", floatArrUnary);
        simpleGridGetBoundsRect = HostHandles.virtual(
                simpleGridClass, "getBoundsRect", "()L" + WarpDeformEditTarget.GRECTF_OWNER + ";", objUnary);

        gridTransformGetSrcGrid =
                HostHandles.virtual(gridTransformClass, "getSrcGrid", "()L" + IC_GRID_OWNER + ";", objUnary);
        gridTransformGetDstGrid =
                HostHandles.virtual(gridTransformClass, "getDstGrid", "()L" + IC_GRID_OWNER + ";", objUnary);
        icGridGet01 = HostHandles.virtual(
                icGridClass,
                "get01",
                "(FF[F)[F",
                MethodType.methodType(float[].class, Object.class, float.class, float.class, float[].class));
        rectangleGridGetRect = HostHandles.virtual(
                rectangleGridClass, "getRect$cubism", "()L" + WarpDeformEditTarget.GRECTF_OWNER + ";", objUnary);

        grectfGetX = HostHandles.virtual(rectClass, "getX", FLOAT_DESCRIPTOR, floatUnary);
        grectfGetY = HostHandles.virtual(rectClass, "getY", FLOAT_DESCRIPTOR, floatUnary);
        grectfGetWidth = HostHandles.virtual(rectClass, "getWidth", FLOAT_DESCRIPTOR, floatUnary);
        grectfGetHeight = HostHandles.virtual(rectClass, "getHeight", FLOAT_DESCRIPTOR, floatUnary);
        grectfContains = HostHandles.virtual(
                rectClass,
                "contains",
                "(FF)Z",
                MethodType.methodType(boolean.class, Object.class, float.class, float.class));

        vec2CtorNoArgs = HostHandles.construct(vec2Class, VOID_DESCRIPTOR, MethodType.methodType(Object.class));
        vec2GetX = HostHandles.virtual(vec2Class, "getX", FLOAT_DESCRIPTOR, floatUnary);
        vec2GetY = HostHandles.virtual(vec2Class, "getY", FLOAT_DESCRIPTOR, floatUnary);
        vec2SetX = HostHandles.virtual(
                vec2Class, "setX", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        vec2SetY = HostHandles.virtual(
                vec2Class, "setY", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        vec3SetZ = HostHandles.virtual(
                vec3Class, "setZ", "(F)V", MethodType.methodType(void.class, Object.class, float.class));

        bezierGridGetBezierCol = HostHandles.virtual(bezierGridClass, "getBezierCol", INT_DESCRIPTOR, intUnary);
        bezierGridGetBezierRow = HostHandles.virtual(bezierGridClass, "getBezierRow", INT_DESCRIPTOR, intUnary);
        bezierGridGetBezierPtRef = HostHandles.virtual(
                bezierGridClass,
                "getBezierPtRef",
                "()[[L" + WarpDeformEditTarget.BEZIER_PT_OWNER + ";",
                MethodType.methodType(Object[][].class, Object.class));
        bezierPtGetAnchor = HostHandles.virtual(
                bezierPtClass, "getAnchor", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        bezierPtGetCn = HostHandles.virtual(
                bezierPtClass, "getCn", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        bezierPtGetCs = HostHandles.virtual(
                bezierPtClass, "getCs", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        bezierPtGetCw = HostHandles.virtual(
                bezierPtClass, "getCw", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        bezierPtGetCe = HostHandles.virtual(
                bezierPtClass, "getCe", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);

        entitySetEnabled = HostHandles.virtual(
                entityClass,
                "setEnabled",
                SET_BOOLEAN_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, boolean.class));
        entityGetTransform = HostHandles.virtual(
                entityClass, "getTransform", "()L" + WarpDeformEditTarget.GTRANSFORM_OWNER + ";", objUnary);
        transformGetPosition = HostHandles.virtual(
                transformClass, "getPosition", "()L" + WarpDeformEditTarget.GVECTOR3_OWNER + ";", objUnary);

        simpleMeshEntityGetContainer = HostHandles.virtual(
                simpleMeshEntityClass,
                "getMeshContainer",
                "()L" + WarpDeformEditTarget.GMESH_CONTAINER_OWNER + ";",
                objUnary);
        simpleMeshEntityGetRenderer = HostHandles.virtual(
                simpleMeshEntityClass,
                "getMeshRenderer",
                "()L" + WarpDeformEditTarget.GMESH_RENDERER_OWNER + ";",
                objUnary);
        meshContainerGetMesh = HostHandles.virtual(
                meshContainerClass, "getMesh", "()L" + WarpDeformEditTarget.MESH_BASE_OWNER + ";", objUnary);
        meshRendererGetMaterial = HostHandles.virtual(
                meshRendererClass, "getMaterial", "()L" + WarpDeformEditTarget.GMATERIAL_OWNER + ";", objUnary);
        simpleLinesEntityGetRenderer = HostHandles.virtual(
                simpleLinesEntityClass,
                "getLineRenderer",
                "()L" + WarpDeformEditTarget.GLINE_RENDERER_OWNER + ";",
                objUnary);

        lineRendererSetSortingLayer = HostHandles.virtual(
                lineRendererClass,
                "setSortingLayer",
                "(Lcom/live2d/graphics3d/component/a/c;)V",
                MethodType.methodType(void.class, Object.class, Object.class));
        lineRendererGetStep = HostHandles.virtual(lineRendererClass, GET_STEP_METHOD, INT_DESCRIPTOR, intUnary);
        lineRendererSetStep = HostHandles.virtual(
                lineRendererClass,
                SET_STEP_METHOD,
                SET_INT_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int.class));
        lineRendererGetPositions = HostHandles.virtual(
                lineRendererClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        lineRendererSetPositions = HostHandles.virtual(
                lineRendererClass,
                SET_POSITIONS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        lineRendererGetIndices =
                HostHandles.virtual(lineRendererClass, GET_INDICES_METHOD, "()" + INT_ARRAY_DESCRIPTOR, intArrUnary);
        lineRendererSetIndices = HostHandles.virtual(
                lineRendererClass,
                SET_INDICES_METHOD,
                SET_INT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int[].class));
        lineRendererUpdateMeshData =
                HostHandles.virtual(lineRendererClass, UPDATE_MESH_DATA_METHOD, VOID_DESCRIPTOR, voidUnary);
        lineRendererGetPositionsBuffer = HostHandles.virtual(
                lineRendererClass,
                "getPositionsBuffer",
                "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";",
                objUnary);
        lineRendererGetMaterial = HostHandles.virtual(
                lineRendererClass, "getMaterial", "()L" + WarpDeformEditTarget.GMATERIAL_OWNER + ";", objUnary);
        pointRendererGetPositions = HostHandles.virtual(
                pointRendererClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        pointRendererGetColors = HostHandles.virtual(
                pointRendererClass, GET_COLORS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);

        meshGetPositions =
                HostHandles.virtual(meshBaseClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        meshSetPositions = HostHandles.virtual(
                meshBaseClass,
                SET_POSITIONS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        meshGetIndices =
                HostHandles.virtual(meshBaseClass, GET_INDICES_METHOD, "()" + INT_ARRAY_DESCRIPTOR, intArrUnary);
        meshSetIndices = HostHandles.virtual(
                meshBaseClass,
                SET_INDICES_METHOD,
                SET_INT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int[].class));
        meshGetColors =
                HostHandles.virtual(meshBaseClass, GET_COLORS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        meshSetColors = HostHandles.virtual(
                meshBaseClass,
                SET_COLORS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        meshGetPositionsBuffer = HostHandles.virtual(
                meshBaseClass, "getPositionsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        meshGetIndicesBuffer = HostHandles.virtual(
                meshBaseClass, "getIndicesBuffer", "()L" + WarpDeformEditTarget.INT_BUFFER_OWNER + ";", objUnary);
        meshGetUvsBuffer = HostHandles.virtual(
                meshBaseClass, "getUvsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        meshGetColorsBuffer = HostHandles.virtual(
                meshBaseClass, "getColorsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        floatBufferUpload = HostHandles.virtual(floatBufferClass, BUFFER_UPLOAD_METHOD, VOID_DESCRIPTOR, voidUnary);
        intBufferUpload = HostHandles.virtual(intBufferClass, BUFFER_UPLOAD_METHOD, VOID_DESCRIPTOR, voidUnary);

        materialSetColor = resolveMaterialSetColor(materialClass);
        colorCtorFloats = HostHandles.construct(
                colorClass,
                "(FFFF)V",
                MethodType.methodType(Object.class, float.class, float.class, float.class, float.class));
        colorToPremultiplied = HostHandles.virtual(
                colorClass,
                TO_PREMULTIPLIED_METHOD,
                "(FFFF)L" + WarpDeformEditTarget.CCOLOR_OWNER + ";",
                MethodType.methodType(Object.class, Object.class, float.class, float.class, float.class, float.class));
        colorGetRed = HostHandles.virtual(colorClass, "getRed", FLOAT_DESCRIPTOR, floatUnary);
        colorGetGreen = HostHandles.virtual(colorClass, "getGreen", FLOAT_DESCRIPTOR, floatUnary);
        colorGetBlue = HostHandles.virtual(colorClass, "getBlue", FLOAT_DESCRIPTOR, floatUnary);
        colorGetAlpha = HostHandles.virtual(colorClass, "getAlpha", FLOAT_DESCRIPTOR, floatUnary);

        selectionGetPointSelector = HostHandles.virtual(
                warpSelectionClass,
                "getPointSelector",
                "()L" + WarpDeformEditTarget.POINT_SELECTOR_OWNER + ";",
                objUnary);
        pointSelectorGetSelectedPoints =
                HostHandles.virtual(pointSelectorClass, "getSelectedPoints", "()Ljava/util/List;", objUnary);
        pointSelectorGetWeightMap =
                HostHandles.virtual(pointSelectorClass, "getWeightMap", "()Ljava/util/HashMap;", objUnary);
        warpPointRefIndex = HostHandles.virtual(warpPointRefClass, "a", INT_DESCRIPTOR, intUnary);

        drawWhiteCornerField = HostHandles.field(warpDrawClass, FIELD_WHITE_CORNER);
        drawBlackCornerField = HostHandles.field(warpDrawClass, FIELD_BLACK_CORNER);
        drawLineNormalField = HostHandles.field(warpDrawClass, FIELD_LINE_NORMAL);
        drawLineSelectedField = HostHandles.field(warpDrawClass, FIELD_LINE_SELECTED);
        drawWeightMapField = HostHandles.field(warpDrawClass, FIELD_WEIGHT_MAP);

        final MethodHandle companionWhiteHandle = HostHandles.virtual(
                colorCompanionClass, "a", "()L" + WarpDeformEditTarget.CCOLOR_OWNER + ";", objUnary);
        try {
            bezierOffsetPow =
                    (int) HostHandles.field(bezierGridClass, FIELD_OFF_SET).get(null);
            bezierMinDiv =
                    (int) HostHandles.field(bezierGridClass, FIELD_MIN_DIV).get(null);
            bezierMaxDiv =
                    (int) HostHandles.field(bezierGridClass, FIELD_MAX_DIV).get(null);
            sortingLayerNormal = Objects.requireNonNull(
                    HostHandles.field(sortingLayerValueClass, FIELD_SORTING_LAYER_A)
                            .get(null),
                    "sortingLayerNormal");
            final Object companion = Objects.requireNonNull(
                    HostHandles.field(colorClass, FIELD_COMPANION).get(null), "CColor.Companion");
            opaqueWhiteColor = Objects.requireNonNull(companionWhiteHandle.invokeExact(companion), "opaqueWhiteColor");
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed reading host static constants", failure);
        }

        final SubtreeParallelExecutor executor = new SubtreeParallelExecutor();
        try {
            subtreeHandles = EditSubtreeHandles.resolve(loader);
            final EditSubtreeCompiledAccessors.OverlayOps compiledOverlay =
                    EditSubtreeCompiledAccessors.tryCompileOverlay(loader);
            overlayOps = compiledOverlay != null ? compiledOverlay : new FallbackOverlayOps();
            final EditSubtreeCompiledAccessors.KeyformOps compiledKeyform =
                    EditSubtreeCompiledAccessors.tryCompileKeyform(loader);
            keyformOps = compiledKeyform != null ? compiledKeyform : tryCreateFallbackKeyformOps(loader);
            parallelExecutor = executor;
            editSubtreeCoordinator = new EditSubtreeCoordinator(
                    subtreeHandles,
                    executor,
                    meshKeyformEpoch,
                    gridMutationEpoch,
                    localMeshEpoch,
                    directLocalMeshEpoch,
                    fastMeshTransformThread);
            editOverlayCoordinator = new EditOverlayElisionCoordinator(subtreeHandles, editSubtreeCoordinator);
            extensionBezierSupport = ExtensionBezierSupport.tryCreate(loader, vec2Class, vec2GetX, vec2GetY);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            executor.close();
            if (failure instanceof ReflectiveOperationException reflective) {
                throw reflective;
            }
            throw new ReflectiveOperationException("Failed resolving edit subtree handles", failure);
        }

        refreshPreferenceEnabled();
        publishedSlots = buildSlotMap();
    }

    private void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = PREF_EPOCH.get();
        preferenceEnabled = enabledByPreference();
    }

    /** Atomically publishes bridge callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException("warp deform edit bridge already installed");
        }
        final Properties properties = System.getProperties();
        synchronized (properties) {
            for (final String key : publishedSlots.keySet()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException("warp deform edit slot occupied: " + key);
                }
            }
            try {
                properties.putAll(publishedSlots);
                installedProperties = properties;
                refreshPreferenceEnabled();
                activeSlot.set(preferenceEnabled);
                active.set(true);
                LIVE_BRIDGES.add(this);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                LIVE_BRIDGES.remove(this);
                for (final Map.Entry<String, Object> entry : publishedSlots.entrySet()) {
                    properties.remove(entry.getKey(), entry.getValue());
                }
                throw failure;
            }
        }
    }

    @Override
    public synchronized void close() {
        LIVE_BRIDGES.remove(this);
        activeSlot.set(false);
        if (!active.compareAndSet(true, false)) {
            clearCaches();
            parallelExecutor.close();
            return;
        }
        final Properties properties = installedProperties;
        if (properties != null) {
            synchronized (properties) {
                for (final Map.Entry<String, Object> entry : publishedSlots.entrySet()) {
                    properties.remove(entry.getKey(), entry.getValue());
                }
            }
        }
        installedProperties = null;
        clearCaches();
        parallelExecutor.close();
    }

    /** Returns immutable telemetry counters for bridge invocations and elided uploads. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        counters.put(STAT_FORM_IS_INSIDE, formIsInsideCalls.sum());
        counters.put(STAT_CANVAS_TO_LOCAL, canvasToLocalCalls.sum());
        counters.put(STAT_GET01_EX_QUAD, get01ExQuadCalls.sum());
        counters.put(STAT_INVERSE_QUAD, inverseQuadCalls.sum());
        counters.put(STAT_GRID_IS_INSIDE, gridIsInsideCalls.sum());
        counters.put(STAT_BEZIER_POINTS, bezierPointsCalls.sum());
        counters.put(STAT_CORNER_TRIANGLE, cornerTriangleCalls.sum());
        counters.put(STAT_MAJOR_LINES, majorLinesCalls.sum());
        counters.put(STAT_DETAIL_LINES, detailLinesCalls.sum());
        counters.put(STAT_SELECTED_UPLOAD_ELIDED, selectedUploadElided.sum());
        counters.put(STAT_SOFT_SELECTION, softSelectionCalls.sum());
        counters.put(STAT_OVERLAY_UPLOADS_ELIDED, overlayUploadsElided.sum());
        counters.put(STAT_FAST_MODEL_UPDATES, editSubtreeCoordinator.fastModelUpdates.sum());
        counters.put(STAT_FALLBACK_MODEL_UPDATES, editSubtreeCoordinator.fallbackModelUpdates.sum());
        counters.put(STAT_DIRTY_DEFORMERS, editSubtreeCoordinator.dirtyDeformersProcessed.sum());
        counters.put(STAT_SKIPPED_DEFORMERS, editSubtreeCoordinator.skippedDeformers.sum());
        counters.put(STAT_DIRTY_MESHES, editSubtreeCoordinator.dirtyMeshesProcessed.sum());
        counters.put(STAT_SKIPPED_MESHES, editSubtreeCoordinator.skippedMeshes.sum());
        counters.put(STAT_APPEARANCE_SKIPPED, editSubtreeCoordinator.appearanceSkipped.sum());
        counters.put(STAT_FULL_ARRAY_HASHES, editSubtreeCoordinator.fullArrayHashes.sum());
        counters.put(STAT_PARALLEL_DEFORMER_LEVELS, editSubtreeCoordinator.parallelDeformerLevels.sum());
        counters.put(STAT_PARALLEL_MESH_BATCHES, editSubtreeCoordinator.parallelMeshBatches.sum());
        counters.put(STAT_OVERLAY_ELISIONS, editOverlayCoordinator.overlayElisions.sum());
        counters.put(STAT_OVERLAY_UPDATES, editOverlayCoordinator.overlayUpdates.sum());
        counters.put(STAT_WARP_REINIT_REUSED, warpReinitPosReused.sum());
        counters.put(STAT_ROT_SCRATCH_USED, rotScratchReused.sum());
        counters.put(STAT_SELECTION_DRAW_ELISIONS, editOverlayCoordinator.selectionDrawElisions.sum());
        counters.put(STAT_SELECTION_DRAW_UPDATES, editOverlayCoordinator.selectionDrawUpdates.sum());
        counters.put(STAT_SELECTION_MESH_ELISIONS, editOverlayCoordinator.selectionMeshElisions.sum());
        counters.put(STAT_SELECTION_MESH_CREATE_ELISIONS, editOverlayCoordinator.selectionMeshCreateElisions.sum());
        counters.put(STAT_SELECTION_SET_VOLATILE_ELISIONS, editOverlayCoordinator.selectionSetVolatileElisions.sum());
        counters.put(STAT_KEY_INDICES_FAST_CALLS, keyIndicesInRangeFastCalls.sum());
        counters.put(STAT_FIND_KEYFORM_FAST_CALLS, findKeyformFastCalls.sum());
        counters.put(STAT_EXT_BEZIER_DRAG_CALLS, extBezierDragCalls.sum());
        counters.put(STAT_EXT_COONS_EVAL_CALLS, extCoonsEvalCalls.sum());
        counters.put(STAT_EXT_COONS_INVERT_CALLS, extCoonsInvertCalls.sum());
        counters.put(STAT_EXT_BICUBIC_EVAL_CALLS, extBicubicEvalCalls.sum());
        counters.put(STAT_FAILURES, failures.sum());
        return Map.copyOf(counters);
    }

    private Map<String, Object> buildSlotMap() throws ReflectiveOperationException {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(ACTIVE_PROPERTY, activeSlot);
        slots.put(
                FORM_IS_INSIDE_PROPERTY,
                lookup.bind(this, "formIsInside", MethodType.methodType(int.class, Object.class, Object.class)));
        slots.put(
                TRANSFORM_CANVAS_TO_LOCAL_PROPERTY,
                lookup.bind(
                        this,
                        "transformCanvasToLocalQuad",
                        MethodType.methodType(boolean.class, Object.class, float[].class, float[].class, int.class)));
        slots.put(
                GET01_EX_QUAD_PROPERTY,
                lookup.bind(
                        this,
                        "gridGet01ExQuad",
                        MethodType.methodType(
                                Object.class, Object.class, float.class, float.class, Object.class, float[].class)));
        slots.put(
                INVERSE_QUAD_PROPERTY,
                lookup.bind(
                        this,
                        "gridTransformInverseQuad",
                        MethodType.methodType(Object.class, Object.class, Object.class, Object.class)));
        slots.put(
                GRID_TRANSFORM_IS_INSIDE_PROPERTY,
                lookup.bind(
                        this,
                        "gridTransformIsInside",
                        MethodType.methodType(int.class, Object.class, Object.class, boolean.class)));
        slots.put(
                CREATE_POINTS_ON_BEZIER_PROPERTY,
                lookup.bind(
                        this,
                        "createPointsOnBezier",
                        MethodType.methodType(float[].class, Object.class, int.class, int.class)));
        slots.put(
                DRAW_CORNER_TRIANGLE_PROPERTY,
                lookup.bind(
                        this,
                        "drawCornerTriangle",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                float[].class,
                                int.class,
                                int.class,
                                float.class,
                                float.class,
                                Object.class)));
        slots.put(
                DRAW_MAJOR_LINES_PROPERTY,
                lookup.bind(
                        this,
                        "drawMajorLines",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                float[].class,
                                int.class,
                                int.class,
                                Object.class,
                                boolean.class)));
        slots.put(
                DRAW_DETAIL_LINES_PROPERTY,
                lookup.bind(
                        this,
                        "drawDetailLines",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                float[].class,
                                int.class,
                                int.class,
                                Object.class,
                                boolean.class)));
        slots.put(
                DRAW_SELECTED_POINT_UPLOAD_PROPERTY,
                lookup.bind(
                        this,
                        "shouldUploadSelectedPointBuffer",
                        MethodType.methodType(boolean.class, Object.class, Object.class, boolean.class)));
        slots.put(
                DRAW_SOFT_SELECTION_PROPERTY,
                lookup.bind(
                        this,
                        "drawSoftSelectionBody",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                float[].class,
                                int.class,
                                int.class)));
        slots.put(
                EDIT_SUBTREE_UPDATE_MODEL_PROPERTY,
                lookup.bind(
                        this,
                        "tryFastCoreUpdate",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class)));
        slots.put(
                EDIT_SUBTREE_END_MODEL_PROPERTY,
                lookup.bind(
                        this,
                        "afterCoreUpdate",
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class)));
        slots.put(
                EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY,
                lookup.bind(
                        this,
                        "shouldSkipCleanArtMeshAppearance",
                        MethodType.methodType(boolean.class, Object.class, Object.class)));
        slots.put(
                EDIT_OVERLAY_ELIDE_PROPERTY,
                lookup.bind(
                        this,
                        "tryElideDeformerOverlay",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                Object.class,
                                boolean.class,
                                boolean.class,
                                Object.class,
                                Object.class)));
        slots.put(
                EDIT_OVERLAY_RECORD_PROPERTY,
                lookup.bind(
                        this,
                        "recordDeformerOverlay",
                        MethodType.methodType(
                                void.class, Object.class, boolean.class, boolean.class, Object.class, Object.class)));
        slots.put(
                EDIT_LEGACY_OVERLAY_ELIDE_PROPERTY,
                lookup.bind(this, "tryElideLegacyDeformerOverlay", MethodType.methodType(boolean.class, Object.class)));
        slots.put(
                EDIT_LEGACY_OVERLAY_RECORD_PROPERTY,
                lookup.bind(this, "recordLegacyDeformerOverlay", MethodType.methodType(void.class, Object.class)));
        slots.put(
                WARP_REINIT_POS_PROPERTY,
                lookup.bind(
                        this,
                        "reinitWarpPositions",
                        MethodType.methodType(float[].class, Object.class, Object.class, int.class)));
        slots.put(
                ROT_SCRATCH_PROPERTY,
                lookup.bind(this, "rotationScratch", MethodType.methodType(float[].class, int.class)));
        slots.put(
                EDIT_SELECTION_DRAW_ELIDE_PROPERTY,
                lookup.bind(this, "tryElideSelectionDraw", MethodType.methodType(boolean.class, Object.class)));
        slots.put(
                EDIT_SELECTION_DRAW_RECORD_PROPERTY,
                lookup.bind(this, "recordSelectionDraw", MethodType.methodType(void.class, Object.class)));
        slots.put(
                EDIT_SELECTION_MESH_ELIDE_PROPERTY,
                lookup.bind(
                        this,
                        "tryElideArtMeshSelectionUpdate",
                        MethodType.methodType(
                                boolean.class, Object.class, Object.class, boolean.class, boolean.class)));
        slots.put(
                EDIT_SELECTION_MESH_CREATE_ELIDE_PROPERTY,
                lookup.bind(
                        this,
                        "canElideArtMeshSelectionCreate",
                        MethodType.methodType(
                                boolean.class, Object.class, Object.class, boolean.class, boolean.class)));
        slots.put(
                EDIT_SELECTION_SET_VOLATILE_ELIDE_PROPERTY,
                lookup.bind(
                        this,
                        "shouldElideArtMeshSetVolatile",
                        MethodType.methodType(
                                boolean.class, Object.class, Object.class, boolean.class, boolean.class)));
        slots.put(MESH_KEYFORM_EPOCH_PROPERTY, meshKeyformEpoch);
        slots.put(GRID_MUTATION_EPOCH_PROPERTY, gridMutationEpoch);
        slots.put(LOCAL_MESH_EPOCH_PROPERTY, localMeshEpoch);
        slots.put(DIRECT_LOCAL_MESH_EPOCH_PROPERTY, directLocalMeshEpoch);
        slots.put(FAST_MESH_TRANSFORM_THREAD_PROPERTY, fastMeshTransformThread);
        slots.put(
                DEFORMER_MUTATION_PROPERTY,
                lookup.bind(this, "recordDeformerMutated", MethodType.methodType(void.class, Object.class)));
        if (extensionBezierSupport != null) {
            slots.put(
                    EXTENSION_BEZIER_DRAG_PROPERTY,
                    lookup.bind(
                            this,
                            "extensionBezierDragEval",
                            MethodType.methodType(
                                    List.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    int.class,
                                    int.class,
                                    float[].class)));
            slots.put(
                    EXTENSION_COONS_EVAL_PROPERTY,
                    lookup.bind(
                            this,
                            "extensionEvalCoons",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    float.class,
                                    float.class)));
            slots.put(
                    EXTENSION_COONS_INVERT_PROPERTY,
                    lookup.bind(
                            this,
                            "extensionInvertCoons",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    Object.class,
                                    float.class,
                                    float.class)));
            slots.put(
                    EXTENSION_BICUBIC_EVAL_PROPERTY,
                    lookup.bind(
                            this,
                            "extensionEvalBicubicGrid",
                            MethodType.methodType(
                                    Object.class, float[].class, int.class, int.class, float.class, float.class)));
        }
        slots.put(KEYFORM_UNHANDLED_PROPERTY, KEYFORM_UNHANDLED);
        slots.put(
                KEYFORM_INDICES_IN_RANGE_PROPERTY,
                lookup.bind(this, "fastKeyIndicesInRange", MethodType.methodType(List.class, Object.class)));
        slots.put(
                KEYFORM_FIND_PROPERTY,
                lookup.bind(
                        this,
                        "findKeyformFast",
                        MethodType.methodType(Object.class, Object.class, Object.class, int.class)));
        slots.put(STATS_PROPERTY, statistics);
        return Map.copyOf(slots);
    }

    private boolean tryFastCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshes,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        refreshPreferenceEnabled();
        if (!isOperational()) {
            return false;
        }
        return editSubtreeCoordinator.tryFastCoreUpdate(updater, model, visibleMeshes, updCtx, viewCtx, ctx5);
    }

    private void afterCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshes,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        if (!isOperational()) {
            return;
        }
        editSubtreeCoordinator.afterNativeCoreUpdate(updater, model, visibleMeshes, updCtx, viewCtx, ctx5);
    }

    private boolean shouldSkipCleanArtMeshAppearance(final Object artMesh, final Object model) {
        if (!isOperational()) {
            return false;
        }
        return editSubtreeCoordinator.shouldSkipCleanArtMeshAppearance(artMesh, model);
    }

    private boolean tryElideDeformerOverlay(
            final Object deformer,
            final Object sceneGraph,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.tryElideOverlay(
                deformer, sceneGraph, hideSelected, isDeformerVisible, rotMode, actionPack);
    }

    private void recordDeformerOverlay(
            final Object deformer,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        if (!isOperational()) {
            return;
        }
        editOverlayCoordinator.recordUpdatedOverlay(deformer, hideSelected, isDeformerVisible, rotMode, actionPack);
    }

    private boolean tryElideLegacyDeformerOverlay(final Object viewOverlay) {
        refreshPreferenceEnabled();
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.tryElideLegacyOverlayLoop(viewOverlay);
    }

    private void recordLegacyDeformerOverlay(final Object viewOverlay) {
        if (!isOperational()) {
            return;
        }
        editOverlayCoordinator.recordLegacyOverlayLoop(viewOverlay);
    }

    private float[] reinitWarpPositions(final Object defaultPositionsObj, final Object deformerObj, final int length) {
        if (!isOperational()
                || !(defaultPositionsObj instanceof float[] srcPos)
                || length != srcPos.length
                || !warpDeformerClass.isInstance(deformerObj)) {
            return null;
        }
        try {
            final Object interpForm = subtreeHandles.acc.deformerGetInterpolatedForm(deformerObj);
            if (interpForm == null) {
                return null;
            }
            final float[] existing = subtreeHandles.acc.warpFormGetPositions(interpForm);
            if (existing != null && existing != srcPos && existing.length == length) {
                System.arraycopy(srcPos, 0, existing, 0, length);
                warpReinitPosReused.increment();
                return existing;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
        return null;
    }

    private float[] rotationScratch(final int slotIndex) {
        if (!isOperational() || slotIndex < 0 || slotIndex >= ROT_SCRATCH_SLOTS) {
            return null;
        }
        rotScratchReused.increment();
        return ROT_SCRATCH.get()[slotIndex];
    }

    private boolean tryElideSelectionDraw(final Object viewHolder) {
        refreshPreferenceEnabled();
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.tryElideSelectionDraw(viewHolder);
    }

    private void recordSelectionDraw(final Object viewHolder) {
        if (!isOperational()) {
            return;
        }
        editOverlayCoordinator.recordSelectionDraw(viewHolder);
    }

    private boolean canElideArtMeshSelectionCreate(
            final Object artMesh, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.canElideArtMeshSelectionCreate(artMesh, actionPack, isSelected, isGlued);
    }

    private boolean tryElideArtMeshSelectionUpdate(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.tryElideArtMeshSelectionUpdate(drawEntity, actionPack, isSelected, isGlued);
    }

    private List<Integer> fastKeyIndicesInRange(final Object binding) {
        if (!isOperational() || binding == null || keyformOps == null) {
            return null;
        }
        try {
            final List<?> keys = keyformOps.bindingGetKeys(binding);
            final Object paramSrc = keyformOps.bindingGetParameter(binding);
            if (keys == null || paramSrc == null) {
                return null;
            }
            keyIndicesInRangeFastCalls.increment();
            final int n = keys.size();
            final ArrayList<Integer> out = new ArrayList<>(n);
            final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
            if (!repeat) {
                for (int i = 0; i < n; i++) {
                    if (!(keys.get(i) instanceof Number)) {
                        return null;
                    }
                    out.add(Integer.valueOf(i));
                }
                return out;
            }
            final float min = keyformOps.paramSourceGetRangeMin(paramSrc);
            final float max = keyformOps.paramSourceGetRangeMax(paramSrc);
            for (int i = 0; i < n; i++) {
                if (!(keys.get(i) instanceof Number num)) {
                    return null;
                }
                final float v = num.floatValue();
                if (min <= v && v <= max) {
                    out.add(Integer.valueOf(i));
                }
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    private Object findKeyformFast(final Object gridSource, final Object paramSet, final int searchTypeOrdinal) {
        if (!isOperational()
                || gridSource == null
                || paramSet == null
                || keyformOps == null
                || searchTypeOrdinal < SEARCH_EXACT_ORDINAL
                || searchTypeOrdinal > SEARCH_NEAREST_ORDINAL) {
            return KEYFORM_UNHANDLED;
        }
        try {
            final List<?> bindings = keyformOps.gridGetKeyformBindings(gridSource);
            final List<?> keyforms = keyformOps.gridGetKeyformsOnGrid(gridSource);
            if (bindings == null || keyforms == null) {
                return KEYFORM_UNHANDLED;
            }
            findKeyformFastCalls.increment();
            final int nBindings = bindings.size();
            int stride = 1;
            int flatIndex = 0;
            final KeyformScratch scratch = KEYFORM_SCRATCH.get();
            for (int j = 0; j < nBindings; j++) {
                final Object binding = bindings.get(j);
                if (binding == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object guid = keyformOps.bindingGetParameterGuid(binding);
                if (guid == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object param = keyformOps.paramSetGet(paramSet, guid);
                if (param == null) {
                    return null;
                }
                final List<?> keys = keyformOps.bindingGetKeys(binding);
                if (keys == null) {
                    return KEYFORM_UNHANDLED;
                }
                final float paramVal = keyformOps.paramGetValue(param);
                final int keyIdx = resolveKeyIndex(binding, keys, paramVal, searchTypeOrdinal, scratch);
                if (keyIdx == -2) {
                    return KEYFORM_UNHANDLED;
                }
                if (keyIdx < 0) {
                    return null;
                }
                flatIndex += keyIdx * stride;
                stride *= keys.size();
            }
            if (flatIndex < 0 || flatIndex >= keyforms.size()) {
                return null;
            }
            return keyforms.get(flatIndex);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return KEYFORM_UNHANDLED;
        }
    }

    // Returns matched key index, -1 for miss (return null), or -2 to delegate to host code.
    private int resolveKeyIndex(
            final Object binding,
            final List<?> keys,
            final float paramVal,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        final int nKeys = keys.size();
        if (searchTypeOrdinal == SEARCH_EXACT_ORDINAL) {
            final int targetBits = Float.floatToIntBits(paramVal);
            for (int i = 0; i < nKeys; i++) {
                if (keys.get(i) instanceof Number num && Float.floatToIntBits(num.floatValue()) == targetBits) {
                    return i;
                }
            }
            return -1;
        }
        final Object paramSrc = keyformOps.bindingGetParameter(binding);
        if (paramSrc == null) {
            return -2;
        }
        if (nKeys == 0) {
            // Host returns null on empty LESS_OR_EQUAL but throws IllegalStateException on EQUAL/NEAREST.
            return searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL ? -1 : -2;
        }
        final float snapEps = keyformOps.paramSourceGetSnapEpsilon(paramSrc);
        if (Float.isNaN(paramVal) || Float.isNaN(snapEps)) {
            return -2;
        }
        final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
        if (!repeat) {
            return resolveKeyIndexNonRepeat(keys, nKeys, paramVal, snapEps, searchTypeOrdinal);
        }
        final float rangeMin = keyformOps.paramSourceGetRangeMin(paramSrc);
        final float rangeMax = keyformOps.paramSourceGetRangeMax(paramSrc);
        final float rangeLen = rangeMax - rangeMin;
        if (Float.isNaN(rangeMin) || Float.isNaN(rangeMax) || !(rangeLen > ZERO_F)) {
            return -2;
        }
        return resolveKeyIndexRepeat(
                keys, nKeys, paramVal, rangeMin, rangeMax, rangeLen, snapEps, searchTypeOrdinal, scratch);
    }

    private static int resolveKeyIndexNonRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            final float limit = paramVal + snapEps;
            for (int i = nKeys - 1; i >= 0; i--) {
                if (!(keys.get(i) instanceof Number num)) {
                    return -2;
                }
                final float kVal = num.floatValue();
                if (Float.isNaN(kVal)) {
                    return -2;
                }
                if (kVal < limit) {
                    return i;
                }
            }
            return -1;
        }
        int bestIdx = -1;
        float bestDist = Float.POSITIVE_INFINITY;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return -2;
            }
            final float kVal = num.floatValue();
            if (Float.isNaN(kVal)) {
                return -2;
            }
            final float dist = Math.abs(kVal - paramVal);
            if (bestIdx < 0 || Float.compare(bestDist, dist) > 0) {
                bestDist = dist;
                bestIdx = i;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return -1;
        }
        return bestIdx;
    }

    private static int resolveKeyIndexRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float rangeMin,
            final float rangeMax,
            final float rangeLen,
            final float snapEps,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        scratch.ensureCapacity(nKeys);
        final float[] keyVals = scratch.keyVals;
        final int[] inRange = scratch.inRange;
        int rangeCount = 0;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return -2;
            }
            final float v = num.floatValue();
            if (Float.isNaN(v)) {
                return -2;
            }
            keyVals[i] = v;
            if (rangeMin <= v && v <= rangeMax) {
                inRange[rangeCount++] = i;
            }
        }
        if (rangeCount == 0) {
            return -1;
        }
        final float ratio = (paramVal - rangeMin) / rangeLen;
        final int loopCount = ratio == ONE_F ? 0 : (int) (float) Math.floor((double) ratio);
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            return findRepeatLessOrEqualIndex(keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps);
        }
        return findRepeatNearestIndex(
                scratch, keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps, searchTypeOrdinal);
    }

    private static int findRepeatLessOrEqualIndex(
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps) {
        final int vStart = inRange[rangeCount - 1] + loopCount * rangeCount;
        final float valStart = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart);
        final float valStep = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart + 1);
        int curV = valStep != valStart ? vStart + 1 : vStart;
        final float limit = paramVal + snapEps;
        final int maxSteps = rangeCount * MAX_REPEAT_WALK_FACTOR + MAX_REPEAT_WALK_SLACK;
        for (int step = 0; step < maxSteps; step++) {
            final float curVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, curV);
            if (curVal < limit) {
                return repeatActualIdx(inRange, rangeCount, curV);
            }
            curV--;
        }
        return -2;
    }

    private static int findRepeatNearestIndex(
            final KeyformScratch scratch,
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        final int[] candV = scratch.candV;
        final float[] candVals = scratch.candVals;
        for (int i = 0; i < rangeCount; i++) {
            final int v = inRange[i] + loopCount * rangeCount;
            candV[i] = v;
            candVals[i] = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, v);
        }
        int candCount = rangeCount;
        final int prevV = candV[0] - 1;
        final float prevVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, prevV);
        if (!containsFloat(candVals, candCount, prevVal)) {
            candV[candCount] = prevV;
            candVals[candCount++] = prevVal;
        }
        final int nextV = candV[rangeCount - 1] + 1;
        final float nextVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, nextV);
        if (!containsFloat(candVals, candCount, nextVal)) {
            candV[candCount] = nextV;
            candVals[candCount++] = nextVal;
        }
        int bestV = candV[0];
        float bestDist = Math.abs(candVals[0] - paramVal);
        final boolean ascending = loopCount >= 0;
        for (int k = 1; k < candCount; k++) {
            final int cv = candV[k];
            final float dist = Math.abs(candVals[k] - paramVal);
            final int cmp = Float.compare(dist, bestDist);
            if (cmp < 0 || (cmp == 0 && (ascending ? cv < bestV : cv > bestV))) {
                bestDist = dist;
                bestV = cv;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return -1;
        }
        return repeatActualIdx(inRange, rangeCount, bestV);
    }

    private static float repeatVirtualVal(
            final float[] keyVals, final int[] inRange, final int rangeCount, final float rangeLen, final int v) {
        final int actualIdx = repeatActualIdx(inRange, rangeCount, v);
        final int wrapLoop = (int) (float) Math.floor((double) ((float) v / (float) rangeCount));
        return keyVals[actualIdx] + (float) wrapLoop * rangeLen;
    }

    private static int repeatActualIdx(final int[] inRange, final int rangeCount, final int virtualIdx) {
        int mod = virtualIdx % rangeCount;
        if (mod < 0) {
            mod += rangeCount;
        }
        return inRange[mod];
    }

    private static boolean containsFloat(final float[] values, final int count, final float target) {
        for (int i = 0; i < count; i++) {
            if (values[i] == target) {
                return true;
            }
        }
        return false;
    }

    private boolean shouldElideArtMeshSetVolatile(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational()) {
            return false;
        }
        return editOverlayCoordinator.shouldElideArtMeshSetVolatile(drawEntity, actionPack, isSelected, isGlued);
    }

    private void recordDeformerMutated(final Object source) {
        editSubtreeCoordinator.recordDeformerSourceMutated(source);
    }

    private List<?> extensionBezierDragEval(
            final Object oldGrid,
            final Object newGrid,
            final Object prevParams,
            final Object curParams,
            final int col,
            final int row,
            final float[] deformedPoints) {
        if (!isOperational() || extensionBezierSupport == null) {
            return null;
        }
        return extensionBezierSupport.evaluateDragBatch(
                oldGrid, newGrid, prevParams, curParams, col, row, deformedPoints, extBezierDragCalls, failures);
    }

    private Object extensionEvalCoons(
            final Object nw, final Object ne, final Object sw, final Object se, final float u, final float v) {
        if (!isOperational() || extensionBezierSupport == null) {
            return null;
        }
        return extensionBezierSupport.evaluateCoonsPatch(nw, ne, sw, se, u, v, extCoonsEvalCalls, failures);
    }

    private Object extensionInvertCoons(
            final Object nw,
            final Object ne,
            final Object sw,
            final Object se,
            final Object targetVec,
            final float u0,
            final float v0) {
        if (!isOperational() || extensionBezierSupport == null) {
            return null;
        }
        return extensionBezierSupport.invertCoonsPatch(
                nw, ne, sw, se, targetVec, u0, v0, extCoonsInvertCalls, failures);
    }

    private Object extensionEvalBicubicGrid(
            final float[] points, final int col, final int row, final float u, final float v) {
        if (!isOperational() || extensionBezierSupport == null) {
            return null;
        }
        return extensionBezierSupport.evaluateBicubicGrid(points, col, row, u, v, extBicubicEvalCalls, failures);
    }

    boolean hasKeyformOps() {
        return keyformOps != null;
    }

    private boolean isOperational() {
        if (lastObservedPrefEpoch != PREF_EPOCH.get()) {
            refreshPreferenceEnabled();
        }
        final boolean enabled = active.get() && preferenceEnabled;
        if (activeSlot.get() != enabled) {
            activeSlot.set(enabled);
        }
        return enabled;
    }

    private void clearCaches() {
        cornerCache.clear();
        lineCache.clear();
        selectedBufferCache.clear();
        weightMapCache.clear();
        DOUBLE2_SCRATCH.remove();
        FLOAT2_SCRATCH.remove();
        CORNER_SCRATCH.remove();
        WEIGHT_SCRATCH.remove();
        ROT_SCRATCH.remove();
        editSubtreeCoordinator.clearCaches();
        editOverlayCoordinator.clearCaches();
        if (extensionBezierSupport != null) {
            extensionBezierSupport.clearCaches();
        }
    }

    private int formIsInside(final Object form, final Object pt) {
        if (!isOperational() || form == null || pt == null || !warpFormClass.isInstance(form)) {
            return -1;
        }
        formIsInsideCalls.increment();
        try {
            final Object grid = (Object) formGetGridTestImpl.invokeExact(form);
            if (grid == null) {
                return -1;
            }
            final float x = (float) vec2GetX.invokeExact(pt);
            final float y = (float) vec2GetY.invokeExact(pt);
            final double[] scratch = DOUBLE2_SCRATCH.get();
            final Object res = (Object) legacySimpleGridGet01.invokeExact(grid, (double) x, (double) y, scratch);
            return res != null ? 1 : 0;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return -1;
        }
    }

    private boolean transformCanvasToLocalQuad(
            final Object deformer, final float[] src, final float[] dst, final int numPoint) {
        if (!isOperational()
                || deformer == null
                || src == null
                || dst == null
                || !warpDeformerClass.isInstance(deformer)) {
            return false;
        }
        if (numPoint < 0 || src.length < numPoint * 2 || dst.length < numPoint * 2) {
            return false;
        }
        canvasToLocalCalls.increment();
        try {
            if ((boolean) debugFlagGetter.invokeExact()) {
                return false;
            }
            final Object source = (Object) warpDeformerGetSource.invokeExact(deformer);
            if (source == null || !(boolean) warpSourceIsQuadTransform.invokeExact(source)) {
                return false;
            }
            final int col = (int) warpSourceGetCol.invokeExact(source);
            final int row = (int) warpSourceGetRow.invokeExact(source);
            if (col <= 0 || row <= 0) {
                return false;
            }
            final Object form = (Object) warpDeformerGetCalculatedForm.invokeExact(deformer);
            if (form == null) {
                return false;
            }
            final float[] points = (float[]) formGetPositions.invokeExact(form);
            final int required = (col + 1) * (row + 1) * 2;
            if (points == null || points.length < required || numPoint == 0) {
                return numPoint == 0;
            }
            // Match CSimpleGrid.getBoundsRect + GRectF.contains before running cell inversion.
            float minX = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < required; i += 2) {
                final float px = points[i];
                final float py = points[i + 1];
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (py < minY) minY = py;
                if (py > maxY) maxY = py;
            }
            final float[] uv = FLOAT2_SCRATCH.get();
            final int coordCount = numPoint * 2;
            // Stage results separately when src aliases dst so out-of-bounds fallback reads uncorrupted inputs.
            final float[] out = src == dst ? new float[coordCount] : dst;
            for (int i = 0; i < numPoint; i++) {
                final float x = src[i * 2];
                final float y = src[i * 2 + 1];
                if (x < minX || x >= maxX || y < minY || y >= maxY) {
                    return false;
                }
                if (WarpDeformMath.get01ExQuad(points, col, row, x, y, ZERO_F, ZERO_F, false, uv) == null) {
                    return false;
                }
                out[i * 2] = uv[0];
                out[i * 2 + 1] = uv[1];
            }
            if (out != dst) {
                System.arraycopy(out, 0, dst, 0, coordCount);
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private Object gridGet01ExQuad(
            final Object simpleGrid, final float x, final float y, final Object targetVec, final float[] dst) {
        if (!isOperational()
                || simpleGrid == null
                || dst == null
                || dst.length < 2
                || !simpleGridClass.isInstance(simpleGrid)) {
            return Boolean.FALSE;
        }
        get01ExQuadCalls.increment();
        try {
            final Object bounds = (Object) simpleGridGetBoundsRect.invokeExact(simpleGrid);
            if (bounds == null) {
                return Boolean.FALSE;
            }
            if (!(boolean) grectfContains.invokeExact(bounds, x, y)) {
                return null;
            }
            final int col = (int) simpleGridGetCol.invokeExact(simpleGrid);
            final int row = (int) simpleGridGetRow.invokeExact(simpleGrid);
            final float[] points = (float[]) simpleGridGetPoints.invokeExact(simpleGrid);
            if (points == null) {
                return Boolean.FALSE;
            }
            final boolean hasTarget = targetVec != null;
            final float tx = hasTarget ? (float) vec2GetX.invokeExact(targetVec) : ZERO_F;
            final float ty = hasTarget ? (float) vec2GetY.invokeExact(targetVec) : ZERO_F;
            return WarpDeformMath.get01ExQuad(points, col, row, x, y, tx, ty, hasTarget, dst);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return Boolean.FALSE;
        }
    }

    private Object gridTransformInverseQuad(final Object transform, final Object srcVec, final Object dstVec) {
        if (!isOperational() || transform == null || srcVec == null) {
            return null;
        }
        inverseQuadCalls.increment();
        try {
            if ((boolean) debugFlagGetter.invokeExact()) {
                return null;
            }
            final Object srcGrid = (Object) gridTransformGetSrcGrid.invokeExact(transform);
            final Object dstGrid = (Object) gridTransformGetDstGrid.invokeExact(transform);
            if (!rectangleGridClass.isInstance(srcGrid) || !simpleGridClass.isInstance(dstGrid)) {
                return null;
            }
            final float x = (float) vec2GetX.invokeExact(srcVec);
            final float y = (float) vec2GetY.invokeExact(srcVec);
            final Object bounds = (Object) simpleGridGetBoundsRect.invokeExact(dstGrid);
            if (bounds == null || !(boolean) grectfContains.invokeExact(bounds, x, y)) {
                return null;
            }
            final int col = (int) simpleGridGetCol.invokeExact(dstGrid);
            final int row = (int) simpleGridGetRow.invokeExact(dstGrid);
            final float[] points = (float[]) simpleGridGetPoints.invokeExact(dstGrid);
            final float[] uv = FLOAT2_SCRATCH.get();
            if (WarpDeformMath.get01ExQuad(points, col, row, x, y, ZERO_F, ZERO_F, false, uv) == null) {
                return null;
            }
            final Object rect = (Object) rectangleGridGetRect.invokeExact(srcGrid);
            if (rect == null) {
                return null;
            }
            final float outX = (float) grectfGetX.invokeExact(rect) + (float) grectfGetWidth.invokeExact(rect) * uv[0];
            final float outY = (float) grectfGetY.invokeExact(rect) + (float) grectfGetHeight.invokeExact(rect) * uv[1];
            final Object result = dstVec != null ? dstVec : (Object) vec2CtorNoArgs.invokeExact();
            vec2SetX.invokeExact(result, outX);
            vec2SetY.invokeExact(result, outY);
            return result;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    private int gridTransformIsInside(final Object transform, final Object ptVec, final boolean isDst) {
        if (!isOperational() || transform == null || ptVec == null) {
            return -1;
        }
        gridIsInsideCalls.increment();
        try {
            final Object grid = isDst
                    ? (Object) gridTransformGetDstGrid.invokeExact(transform)
                    : (Object) gridTransformGetSrcGrid.invokeExact(transform);
            if (grid == null) {
                return -1;
            }
            final float x = (float) vec2GetX.invokeExact(ptVec);
            final float y = (float) vec2GetY.invokeExact(ptVec);
            final float[] scratch = FLOAT2_SCRATCH.get();
            return (float[]) icGridGet01.invokeExact(grid, x, y, scratch) != null ? 1 : 0;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return -1;
        }
    }

    private float[] createPointsOnBezier(final Object bezierGrid, final int col, final int row) {
        if (!isOperational() || bezierGrid == null || col <= 1 || row <= 1) {
            return null;
        }
        bezierPointsCalls.increment();
        try {
            final int bCol = (int) bezierGridGetBezierCol.invokeExact(bezierGrid);
            final int bRow = (int) bezierGridGetBezierRow.invokeExact(bezierGrid);
            if (bCol <= 0 || bRow <= 0) {
                return null;
            }
            final Object[][] ptRef = (Object[][]) bezierGridGetBezierPtRef.invokeExact(bezierGrid);
            if (ptRef == null || ptRef.length <= bCol) {
                return null;
            }
            for (int px = 0; px <= bCol; px++) {
                if (ptRef[px] == null || ptRef[px].length <= bRow) {
                    return null;
                }
            }
            final float[] out = new float[2 * row * col];
            for (int py = 0; py < bRow; py++) {
                for (int px = 0; px < bCol; px++) {
                    if (!fillBezierPatchPoints(ptRef, bCol, bRow, px, py, col, row, out)) {
                        return null;
                    }
                }
            }
            return out;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    private boolean fillBezierPatchPoints(
            final Object[][] ptRef,
            final int bCol,
            final int bRow,
            final int px,
            final int py,
            final int col,
            final int row,
            final float[] out)
            throws Throwable {
        final Object nw = ptRef[px][py];
        final Object ne = ptRef[px + 1][py];
        final Object sw = ptRef[px][py + 1];
        final Object se = ptRef[px + 1][py + 1];
        if (nw == null || ne == null || sw == null || se == null) {
            return false;
        }
        final Object nwA = (Object) bezierPtGetAnchor.invokeExact(nw);
        final Object nwCe = (Object) bezierPtGetCe.invokeExact(nw);
        final Object nwCs = (Object) bezierPtGetCs.invokeExact(nw);
        final Object neA = (Object) bezierPtGetAnchor.invokeExact(ne);
        final Object neCw = (Object) bezierPtGetCw.invokeExact(ne);
        final Object neCs = (Object) bezierPtGetCs.invokeExact(ne);
        final Object swA = (Object) bezierPtGetAnchor.invokeExact(sw);
        final Object swCe = (Object) bezierPtGetCe.invokeExact(sw);
        final Object swCn = (Object) bezierPtGetCn.invokeExact(sw);
        final Object seA = (Object) bezierPtGetAnchor.invokeExact(se);
        final Object seCw = (Object) bezierPtGetCw.invokeExact(se);
        final Object seCn = (Object) bezierPtGetCn.invokeExact(se);
        if (nwA == null
                || nwCe == null
                || nwCs == null
                || neA == null
                || neCw == null
                || neCs == null
                || swA == null
                || swCe == null
                || swCn == null
                || seA == null
                || seCw == null
                || seCn == null) {
            return false;
        }

        final float nwX = (float) vec2GetX.invokeExact(nwA), nwY = (float) vec2GetY.invokeExact(nwA);
        final float nwCeX = (float) vec2GetX.invokeExact(nwCe), nwCeY = (float) vec2GetY.invokeExact(nwCe);
        final float nwCsX = (float) vec2GetX.invokeExact(nwCs), nwCsY = (float) vec2GetY.invokeExact(nwCs);
        final float neX = (float) vec2GetX.invokeExact(neA), neY = (float) vec2GetY.invokeExact(neA);
        final float neCwX = (float) vec2GetX.invokeExact(neCw), neCwY = (float) vec2GetY.invokeExact(neCw);
        final float neCsX = (float) vec2GetX.invokeExact(neCs), neCsY = (float) vec2GetY.invokeExact(neCs);
        final float swX = (float) vec2GetX.invokeExact(swA), swY = (float) vec2GetY.invokeExact(swA);
        final float swCeX = (float) vec2GetX.invokeExact(swCe), swCeY = (float) vec2GetY.invokeExact(swCe);
        final float swCnX = (float) vec2GetX.invokeExact(swCn), swCnY = (float) vec2GetY.invokeExact(swCn);
        final float seX = (float) vec2GetX.invokeExact(seA), seY = (float) vec2GetY.invokeExact(seA);
        final float seCwX = (float) vec2GetX.invokeExact(seCw), seCwY = (float) vec2GetY.invokeExact(seCw);
        final float seCnX = (float) vec2GetX.invokeExact(seCn), seCnY = (float) vec2GetY.invokeExact(seCn);

        final int packedDiv = WarpDeformMath.computeCellDivisions(
                nwX,
                nwY,
                nwCeX,
                nwCeY,
                nwCsX,
                nwCsY,
                neX,
                neY,
                neCwX,
                neCwY,
                neCsX,
                neCsY,
                swX,
                swY,
                swCeX,
                swCeY,
                swCnX,
                swCnY,
                seX,
                seY,
                seCwX,
                seCwY,
                seCnX,
                seCnY,
                bezierOffsetPow,
                bezierMinDiv,
                bezierMaxDiv);
        final int divX = packedDiv >>> 16;
        final int divY = packedDiv & 0xFFFF;
        final float[] lattice = WarpDeformMath.buildPatchCornerLattice(
                nwX, nwY, nwCeX, nwCeY, nwCsX, nwCsY, neX, neY, neCwX, neCwY, neCsX, neCsY, swX, swY, swCeX, swCeY,
                swCnX, swCnY, seX, seY, seCwX, seCwY, seCnX, seCnY, divX, divY);

        final float rowDenom = row - 1;
        final float colDenom = col - 1;
        for (int iy = 0; iy < row; iy++) {
            final float v = (float) iy / rowDenom;
            int cellY = (int) (v * bRow);
            if (cellY < 0) cellY = 0;
            else if (cellY >= bRow) cellY = bRow - 1;
            if (cellY != py) {
                continue;
            }
            float lv = v * bRow - py;
            if (lv < ZERO_F) lv = ZERO_F;
            else if (lv > ONE_F) lv = ONE_F;

            for (int ix = 0; ix < col; ix++) {
                final float u = (float) ix / colDenom;
                int cellX = (int) (u * bCol);
                if (cellX < 0) cellX = 0;
                else if (cellX >= bCol) cellX = bCol - 1;
                if (cellX != px) {
                    continue;
                }
                float lu = u * bCol - px;
                if (lu < ZERO_F) lu = ZERO_F;
                else if (lu > ONE_F) lu = ONE_F;
                WarpDeformMath.evaluatePatchLatticePoint(lattice, divX, divY, lu, lv, out, (iy * col + ix) * 2);
            }
        }
        return true;
    }

    private boolean drawCornerTriangle(
            final Object draw,
            final float[] pos,
            final int col,
            final int row,
            final float opacity,
            final float size,
            final Object color) {
        if (!isOperational() || draw == null || pos == null || color == null || col < 1 || row < 1) {
            return false;
        }
        final int needed = (col + 1) * (row + 1) * 2;
        if (pos.length < needed) {
            return false;
        }
        cornerTriangleCalls.increment();
        try {
            final Object whiteEntity = drawWhiteCornerField.get(draw);
            final Object blackEntity = drawBlackCornerField.get(draw);
            if (whiteEntity == null || blackEntity == null) {
                return false;
            }
            final float sx = size * CORNER_SIZE_MULTIPLIER;
            final float sy = size * CORNER_SIZE_MULTIPLIER;
            final float cr = overlayOps.colorGetRed(color);
            final float cg = overlayOps.colorGetGreen(color);
            final float cb = overlayOps.colorGetBlue(color);

            final boolean whiteOk = updateCornerEntity(
                    whiteEntity,
                    WHITE_CORNER_Z,
                    WHITE_CORNER_SCALE,
                    pos,
                    col,
                    sx,
                    sy,
                    row,
                    ONE_F,
                    ONE_F,
                    ONE_F,
                    opacity);
            final boolean blackOk = updateCornerEntity(
                    blackEntity, BLACK_CORNER_Z, BLACK_CORNER_SCALE, pos, col, sx, sy, row, cr, cg, cb, opacity);
            return whiteOk && blackOk;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private boolean updateCornerEntity(
            final Object entity,
            final float z,
            final float scale,
            final float[] pos,
            final int col,
            final float sizeX,
            final float sizeY,
            final int row,
            final float red,
            final float green,
            final float blue,
            final float opacity)
            throws Throwable {
        final Object transform = overlayOps.entityGetTransform(entity);
        overlayOps.vec3SetZ(overlayOps.transformGetPosition(transform), z);
        final Object container = overlayOps.simpleMeshEntityGetContainer(entity);
        final Object mesh = overlayOps.meshContainerGetMesh(container);
        if (mesh == null || !gmesh2Class.isInstance(mesh)) {
            return false;
        }
        final float[] meshPositions = overlayOps.meshGetPositions(mesh);
        final int[] meshIndices = overlayOps.meshGetIndices(mesh);
        if (meshPositions == null
                || meshPositions.length != CORNER_POSITION_FLOATS
                || meshIndices == null
                || meshIndices.length != CORNER_INDEX_COUNT) {
            return false;
        }

        final float[] scratch = CORNER_SCRATCH.get();
        fillCornerPositions(scratch, pos, col, row, sizeX * scale, sizeY * scale);
        final CornerOverlayState cache = cornerCache.getOrCompute(entity, CornerOverlayState::new);
        final boolean geomDirty = !cache.matchesGeometry(meshPositions, meshIndices, scratch);
        if (geomDirty) {
            System.arraycopy(scratch, 0, meshPositions, 0, CORNER_POSITION_FLOATS);
            for (int i = 0; i < CORNER_INDEX_COUNT; i++) {
                meshIndices[i] = i;
            }
            overlayOps.floatBufferUpload(overlayOps.meshGetPositionsBuffer(mesh));
            overlayOps.intBufferUpload(overlayOps.meshGetIndicesBuffer(mesh));
            cache.recordGeometry(meshPositions, meshIndices, scratch);
        } else {
            overlayUploadsElided.increment();
        }

        if (!cache.matchesColor(red, green, blue, opacity)) {
            final Object renderer = overlayOps.simpleMeshEntityGetRenderer(entity);
            final Object material = overlayOps.rendererGetMaterial(renderer);
            if (material == null) {
                return false;
            }
            final Object rawColor = (Object) colorCtorFloats.invokeExact(red, green, blue, opacity);
            final Object premul = (Object) colorToPremultiplied.invokeExact(rawColor, ONE_F, ONE_F, ONE_F, ONE_F);
            materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, premul);
            cache.recordColor(red, green, blue, opacity);
        }
        return true;
    }

    private static void fillCornerPositions(
            final float[] out, final float[] pos, final int col, final int row, final float fx, final float fy) {
        final int stride = col + 1;
        final int nwIdx = 0;
        final int nwS = stride * 2;
        final int nwE = 2;
        final int neIdx = col * 2;
        final int neS = (stride + col) * 2;
        final int neW = (col - 1) * 2;
        final int swIdx = (row * stride) * 2;
        final int swN = ((row - 1) * stride) * 2;
        final int swE = (row * stride + 1) * 2;
        final int seIdx = (row * stride + col) * 2;
        final int seN = ((row - 1) * stride + col) * 2;
        final int seW = (row * stride + col - 1) * 2;

        // Triangle 0: NW
        out[0] = pos[nwIdx];
        out[1] = pos[nwIdx + 1];
        out[2] = lerp(pos[nwIdx], pos[nwE], fx);
        out[3] = lerp(pos[nwIdx + 1], pos[nwE + 1], fy);
        out[4] = lerp(pos[nwIdx], pos[nwS], fx);
        out[5] = lerp(pos[nwIdx + 1], pos[nwS + 1], fy);
        // Triangle 1: NE
        out[6] = pos[neIdx];
        out[7] = pos[neIdx + 1];
        out[8] = lerp(pos[neIdx], pos[neS], fx);
        out[9] = lerp(pos[neIdx + 1], pos[neS + 1], fy);
        out[10] = lerp(pos[neIdx], pos[neW], fx);
        out[11] = lerp(pos[neIdx + 1], pos[neW + 1], fy);
        // Triangle 2: SW
        out[12] = pos[swIdx];
        out[13] = pos[swIdx + 1];
        out[14] = lerp(pos[swIdx], pos[swN], fx);
        out[15] = lerp(pos[swIdx + 1], pos[swN + 1], fy);
        out[16] = lerp(pos[swIdx], pos[swE], fx);
        out[17] = lerp(pos[swIdx + 1], pos[swE + 1], fy);
        // Triangle 3: SE
        out[18] = pos[seIdx];
        out[19] = pos[seIdx + 1];
        out[20] = lerp(pos[seIdx], pos[seW], fx);
        out[21] = lerp(pos[seIdx + 1], pos[seW + 1], fy);
        out[22] = lerp(pos[seIdx], pos[seN], fx);
        out[23] = lerp(pos[seIdx + 1], pos[seN + 1], fy);
    }

    private static float lerp(final float a, final float b, final float t) {
        return a + (b - a) * t;
    }

    private boolean drawMajorLines(
            final Object draw,
            final float[] pos,
            final int col,
            final int row,
            final Object color,
            final boolean hide) {
        if (!isOperational() || draw == null || pos == null || color == null) {
            return false;
        }
        majorLinesCalls.increment();
        try {
            final Object entity = drawLineNormalField.get(draw);
            if (entity == null) {
                return false;
            }
            if (hide) {
                entitySetEnabled.invokeExact(entity, false);
                return true;
            }
            entitySetEnabled.invokeExact(entity, true);
            return updateLineEntity(entity, pos, col, row, color, true);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private boolean drawDetailLines(
            final Object draw,
            final float[] pos,
            final int col,
            final int row,
            final Object color,
            final boolean show) {
        if (!isOperational() || draw == null || pos == null || color == null) {
            return false;
        }
        detailLinesCalls.increment();
        try {
            final Object entity = drawLineSelectedField.get(draw);
            if (entity == null) {
                return false;
            }
            if (!show) {
                entitySetEnabled.invokeExact(entity, false);
                return true;
            }
            entitySetEnabled.invokeExact(entity, true);
            return updateLineEntity(entity, pos, col, row, color, false);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private boolean updateLineEntity(
            final Object entity,
            final float[] pos,
            final int col,
            final int row,
            final Object color,
            final boolean majorOnly)
            throws Throwable {
        final Object renderer = overlayOps.simpleLinesEntityGetRenderer(entity);
        overlayOps.rendererSetSortingLayer(renderer, sortingLayerNormal);

        final int expectedIndices = majorOnly ? 4 * row + 4 * col : 2 * (col + 1) * row + 2 * col * (row + 1);
        final int step = overlayOps.lineRendererGetStep(renderer);
        final float[] existingPos = overlayOps.lineRendererGetPositions(renderer);
        final int[] existingIdx = overlayOps.lineRendererGetIndices(renderer);

        boolean uploadedViaUpdateMeshData = false;
        if (step != STEP_2D
                || existingPos == null
                || existingPos.length != pos.length
                || existingIdx == null
                || existingIdx.length != expectedIndices) {
            overlayOps.lineRendererSetPositions(renderer, pos);
            overlayOps.lineRendererSetStep(renderer, STEP_2D);
            final int[] indices = majorOnly
                    ? buildMajorLineIndices(col, row, expectedIndices)
                    : buildDetailLineIndices(col, row, expectedIndices);
            overlayOps.lineRendererSetIndices(renderer, indices);
            overlayOps.lineRendererUpdateMeshData(renderer);
            uploadedViaUpdateMeshData = true;
        } else if (existingPos != pos) {
            overlayOps.lineRendererSetPositions(renderer, pos);
            overlayOps.lineRendererUpdateMeshData(renderer);
            uploadedViaUpdateMeshData = true;
        }

        final LineOverlayState cache = lineCache.getOrCompute(entity, LineOverlayState::new);
        if (uploadedViaUpdateMeshData || !cache.matchesPositions(pos, col, row)) {
            if (!uploadedViaUpdateMeshData) {
                overlayOps.floatBufferUpload(overlayOps.lineRendererGetPositionsBuffer(renderer));
            }
            cache.recordPositions(pos, col, row);
        } else {
            overlayUploadsElided.increment();
        }

        final float r = overlayOps.colorGetRed(color);
        final float g = overlayOps.colorGetGreen(color);
        final float b = overlayOps.colorGetBlue(color);
        final float a = overlayOps.colorGetAlpha(color);
        if (!cache.matchesColor(r, g, b, a)) {
            final Object material = overlayOps.rendererGetMaterial(renderer);
            if (material == null) {
                return false;
            }
            final Object premul = (Object) colorToPremultiplied.invokeExact(color, ONE_F, ONE_F, ONE_F, ONE_F);
            materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, premul);
            cache.recordColor(r, g, b, a);
        }
        return true;
    }

    private static int[] buildMajorLineIndices(final int col, final int row, final int len) {
        final int[] indices = new int[len];
        final int stride = col + 1;
        int idx = 0;
        for (int c = 0; c <= col; c += Math.max(col, 1)) {
            for (int r = 0; r < row; r++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + (r + 1) * stride;
            }
            if (col == 0) {
                break;
            }
        }
        for (int r = 0; r <= row; r += Math.max(row, 1)) {
            for (int c = 0; c < col; c++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + 1 + r * stride;
            }
            if (row == 0) {
                break;
            }
        }
        return indices;
    }

    private static int[] buildDetailLineIndices(final int col, final int row, final int len) {
        final int[] indices = new int[len];
        final int stride = col + 1;
        int idx = 0;
        for (int c = 0; c <= col; c++) {
            for (int r = 0; r < row; r++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + (r + 1) * stride;
            }
        }
        for (int r = 0; r <= row; r++) {
            for (int c = 0; c < col; c++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + 1 + r * stride;
            }
        }
        return indices;
    }

    private boolean shouldUploadSelectedPointBuffer(
            final Object bufferWrapper, final Object pointRenderer, final boolean isPositions) {
        if (!isOperational() || bufferWrapper == null || pointRenderer == null) {
            return true;
        }
        try {
            final float[] current = isPositions
                    ? (float[]) pointRendererGetPositions.invokeExact(pointRenderer)
                    : (float[]) pointRendererGetColors.invokeExact(pointRenderer);
            if (current == null) {
                return true;
            }
            final FloatArraySnapshot snapshot =
                    selectedBufferCache.getOrCompute(bufferWrapper, FloatArraySnapshot::new);
            if (snapshot.matchesAndUpdate(current)) {
                selectedUploadElided.increment();
                return false;
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return true;
        }
    }

    private boolean drawSoftSelectionBody(
            final Object draw,
            final Object selection,
            final Object baseColor,
            final float[] pos,
            final int col,
            final int row) {
        if (!isOperational()
                || draw == null
                || selection == null
                || baseColor == null
                || pos == null
                || col < 1
                || row < 1) {
            return false;
        }
        softSelectionCalls.increment();
        try {
            final Object entity = drawWeightMapField.get(draw);
            if (entity == null) {
                return false;
            }
            final Object transform = (Object) entityGetTransform.invokeExact(entity);
            vec3SetZ.invokeExact((Object) transformGetPosition.invokeExact(transform), ZERO_F);
            final Object renderer = (Object) simpleMeshEntityGetRenderer.invokeExact(entity);
            lineRendererSetSortingLayer_meshRendererSafe(renderer);

            final int meshPosLen = pos.length + col * row * 2;
            final int meshIdxLen = col * row * 12;
            final int colorsLen = meshPosLen * 2;
            final Object container = (Object) simpleMeshEntityGetContainer.invokeExact(entity);
            final Object mesh = (Object) meshContainerGetMesh.invokeExact(container);
            if (mesh == null) {
                return false;
            }

            final WeightMapOverlayState cache = weightMapCache.getOrCompute(entity, WeightMapOverlayState::new);
            float[] meshPositions = (float[]) meshGetPositions.invokeExact(mesh);
            int[] meshIndices = (int[]) meshGetIndices.invokeExact(mesh);
            float[] meshColors = (float[]) meshGetColors.invokeExact(mesh);
            final boolean resizedPositions = meshPositions == null || meshPositions.length != meshPosLen;
            final boolean resizedIndices = meshIndices == null || meshIndices.length != meshIdxLen;
            final boolean resizedColors = meshColors == null || meshColors.length != colorsLen;
            if (resizedPositions) {
                meshPositions = new float[meshPosLen];
                meshSetPositions.invokeExact(mesh, meshPositions);
            }
            if (resizedIndices) {
                meshIndices = new int[meshIdxLen];
                meshSetIndices.invokeExact(mesh, meshIndices);
            }
            if (resizedColors) {
                meshColors = new float[colorsLen];
                meshSetColors.invokeExact(mesh, meshColors);
            }

            if (resizedPositions
                    || resizedIndices
                    || !cache.matchesGeometry(meshPositions, meshIndices, pos, col, row)) {
                fillWeightMapGeometry(pos, col, row, meshPositions, meshIndices);
                floatBufferUpload.invokeExact((Object) meshGetPositionsBuffer.invokeExact(mesh));
                if (resizedIndices || !cache.matchesDimensions(meshIndices, col, row)) {
                    intBufferUpload.invokeExact((Object) meshGetIndicesBuffer.invokeExact(mesh));
                }
                floatBufferUpload.invokeExact((Object) meshGetUvsBuffer.invokeExact(mesh));
                cache.recordGeometry(meshPositions, meshIndices, pos, col, row);
            } else {
                overlayUploadsElided.increment();
            }

            final float baseAlpha = (float) colorGetAlpha.invokeExact(baseColor);
            final float baseRed = (float) colorGetRed.invokeExact(baseColor);
            final float baseGreen = (float) colorGetGreen.invokeExact(baseColor);
            final float baseBlue = (float) colorGetBlue.invokeExact(baseColor);
            final int gridPointCount = pos.length / 2;
            final float[] weights = collectGridPointWeights(selection, gridPointCount);

            if (resizedColors
                    || !cache.matchesColors(
                            meshColors, weights, gridPointCount, baseRed, baseGreen, baseBlue, baseAlpha)) {
                fillWeightMapColors(
                        weights,
                        gridPointCount,
                        meshPosLen / 2,
                        col,
                        baseRed,
                        baseGreen,
                        baseBlue,
                        baseAlpha,
                        meshColors);
                floatBufferUpload.invokeExact((Object) meshGetColorsBuffer.invokeExact(mesh));
                cache.recordColors(meshColors, weights, gridPointCount, baseRed, baseGreen, baseBlue, baseAlpha);
            } else {
                overlayUploadsElided.increment();
            }

            if (!cache.materialInitialized) {
                final Object material = (Object) meshRendererGetMaterial.invokeExact(renderer);
                if (material == null) {
                    return false;
                }
                materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, opaqueWhiteColor);
                cache.materialInitialized = true;
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private void lineRendererSetSortingLayer_meshRendererSafe(final Object renderer) throws Throwable {
        // MeshRenderer and LineRenderer share AGRenderer sorting-layer and order methods, bound dynamically below.
        meshRendererSetSortingLayerHandle().invokeExact(renderer, sortingLayerNormal);
        meshRendererSetOrderInLayerHandle().invokeExact(renderer, 1);
    }

    private volatile MethodHandle meshRendererSetSortingLayer;
    private volatile MethodHandle meshRendererSetOrderInLayer;

    private MethodHandle meshRendererSetSortingLayerHandle() throws ReflectiveOperationException {
        MethodHandle handle = meshRendererSetSortingLayer;
        if (handle == null) {
            final Class<?> rendererClass = HostHandles.load(hostLoader, WarpDeformEditTarget.GMESH_RENDERER_OWNER);
            handle = HostHandles.virtual(
                    rendererClass,
                    "setSortingLayer",
                    "(Lcom/live2d/graphics3d/component/a/c;)V",
                    MethodType.methodType(void.class, Object.class, Object.class));
            meshRendererSetSortingLayer = handle;
        }
        return handle;
    }

    private MethodHandle meshRendererSetOrderInLayerHandle() throws ReflectiveOperationException {
        MethodHandle handle = meshRendererSetOrderInLayer;
        if (handle == null) {
            final Class<?> rendererClass = HostHandles.load(hostLoader, WarpDeformEditTarget.GMESH_RENDERER_OWNER);
            handle = HostHandles.virtual(
                    rendererClass,
                    "setOrderInLayer",
                    SET_INT_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, int.class));
            meshRendererSetOrderInLayer = handle;
        }
        return handle;
    }

    private float[] collectGridPointWeights(final Object selection, final int gridPointCount) throws Throwable {
        float[] weights = WEIGHT_SCRATCH.get();
        if (weights == null || weights.length < gridPointCount) {
            weights = new float[gridPointCount];
            WEIGHT_SCRATCH.set(weights);
        }
        Arrays.fill(weights, 0, gridPointCount, WEIGHT_UNSET);

        final Object selector = (Object) selectionGetPointSelector.invokeExact(selection);
        final List<?> selected = (List<?>) (Object) pointSelectorGetSelectedPoints.invokeExact(selector);
        final Map<?, ?> weightMap = (Map<?, ?>) (Object) pointSelectorGetWeightMap.invokeExact(selector);
        for (int i = 0, size = selected.size(); i < size; i++) {
            final Object ref = selected.get(i);
            if (!warpPointRefClass.isInstance(ref)) {
                continue;
            }
            final int pointIndex = (int) warpPointRefIndex.invokeExact(ref);
            if (pointIndex < 0 || pointIndex >= gridPointCount || !Float.isNaN(weights[pointIndex])) {
                continue;
            }
            final Object rawWeight = weightMap.get(ref);
            weights[pointIndex] = rawWeight instanceof Float f ? f.floatValue() : ZERO_F;
        }
        return weights;
    }

    private static void fillWeightMapGeometry(
            final float[] pos, final int col, final int row, final float[] meshPositions, final int[] meshIndices) {
        final int colPlus1 = col + 1;
        int posWrite = 0;
        int idxWrite = 0;
        for (int r = 0; r < row; r++) {
            final int rowGridOffset = r * colPlus1;
            final int centersStart = posWrite + colPlus1 * 2;
            for (int c = 0; c < col; c++) {
                final int tl = rowGridOffset + c;
                final int tr = tl + 1;
                final int bl = tl + colPlus1;
                final int br = bl + 1;

                meshPositions[posWrite++] = pos[tl * 2];
                meshPositions[posWrite++] = pos[tl * 2 + 1];

                final int centerOut = centersStart + c * 2;
                meshPositions[centerOut] =
                        (pos[tl * 2] + pos[tr * 2] + pos[bl * 2] + pos[br * 2]) / WEIGHT_NEIGHBOR_DIVISOR;
                meshPositions[centerOut + 1] = (pos[tl * 2 + 1] + pos[tr * 2 + 1] + pos[bl * 2 + 1] + pos[br * 2 + 1])
                        / WEIGHT_NEIGHBOR_DIVISOR;

                final int tlMesh = r * (colPlus1 + col) + c;
                final int trMesh = tlMesh + 1;
                final int centerMesh = tlMesh + colPlus1;
                final int blMesh = centerMesh + col;
                final int brMesh = blMesh + 1;

                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = tlMesh;
                meshIndices[idxWrite++] = trMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = trMesh;
                meshIndices[idxWrite++] = brMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = brMesh;
                meshIndices[idxWrite++] = blMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = blMesh;
                meshIndices[idxWrite++] = tlMesh;
            }
            final int rightEnd = (rowGridOffset + col) * 2;
            meshPositions[posWrite++] = pos[rightEnd];
            meshPositions[posWrite++] = pos[rightEnd + 1];
            posWrite += col * 2;
        }
        final int bottomRowOffset = row * colPlus1 * 2;
        System.arraycopy(pos, bottomRowOffset, meshPositions, posWrite, colPlus1 * 2);
    }

    private static void fillWeightMapColors(
            final float[] weights,
            final int gridPointCount,
            final int meshVertexCount,
            final int col,
            final float red,
            final float green,
            final float blue,
            final float baseAlpha,
            final float[] colors) {
        Arrays.fill(colors, ZERO_F);
        final int colPlus1 = col + 1;
        for (int v = 0; v < gridPointCount; v++) {
            final float raw = weights[v];
            final float alpha = (Float.isNaN(raw) || raw == ZERO_F) ? ZERO_F : raw * baseAlpha;
            final int rowIdx = v / colPlus1;
            final int colIdx = v % colPlus1;
            final int meshIdx = v + rowIdx * col;
            final int colorOff = meshIdx * COLOR_STRIDE;
            colors[colorOff] = red * alpha;
            colors[colorOff + 1] = green * alpha;
            colors[colorOff + 2] = blue * alpha;
            colors[colorOff + 3] = alpha;
            if (alpha == ZERO_F) {
                continue;
            }
            final float delta = alpha / WEIGHT_NEIGHBOR_DIVISOR;
            final int tlCenter = meshIdx - col - 1;
            final int trCenter = meshIdx - col;
            final int blCenter = meshIdx + col;
            final int brCenter = meshIdx + col + 1;
            if (colIdx == 0) {
                accumulateCenterColor(colors, trCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, brCenter, meshVertexCount, delta, red, green, blue);
            } else if (colIdx == col) {
                accumulateCenterColor(colors, tlCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, blCenter, meshVertexCount, delta, red, green, blue);
            } else {
                accumulateCenterColor(colors, tlCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, trCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, blCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, brCenter, meshVertexCount, delta, red, green, blue);
            }
        }
    }

    private static void accumulateCenterColor(
            final float[] colors,
            final int vertexIndex,
            final int meshVertexCount,
            final float delta,
            final float red,
            final float green,
            final float blue) {
        if (vertexIndex < 0 || vertexIndex >= meshVertexCount) {
            return;
        }
        final int base = vertexIndex * COLOR_STRIDE;
        final float nextAlpha = colors[base + 3] + delta;
        colors[base] = red * nextAlpha;
        colors[base + 1] = green * nextAlpha;
        colors[base + 2] = blue * nextAlpha;
        colors[base + 3] = nextAlpha;
    }

    private static MethodHandle resolveMaterialSetColor(final Class<?> materialClass)
            throws HostHandles.HostMemberRefused {
        try {
            final MethodHandle threeArg = HostHandles.virtual(
                    materialClass,
                    SET_COLOR_METHOD,
                    SET_COLOR_THREE_ARG_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, String.class, Object.class, Object.class));
            return MethodHandles.insertArguments(threeArg, 3, new Object[] {null});
        } catch (HostHandles.HostMemberRefused missingThreeArg) {
            return HostHandles.virtual(
                    materialClass,
                    SET_COLOR_METHOD,
                    SET_COLOR_TWO_ARG_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, String.class, Object.class));
        }
    }

    private static final class CornerOverlayState {

        private final float[] lastPositions = new float[CORNER_POSITION_FLOATS];
        private float[] lastHostPositions;
        private int[] lastHostIndices;
        private boolean hasColor;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;

        private boolean matchesGeometry(final float[] hostPos, final int[] hostIdx, final float[] candidate) {
            return lastHostPositions == hostPos
                    && lastHostIndices == hostIdx
                    && Arrays.equals(lastPositions, candidate);
        }

        private void recordGeometry(final float[] hostPos, final int[] hostIdx, final float[] candidate) {
            lastHostPositions = hostPos;
            lastHostIndices = hostIdx;
            System.arraycopy(candidate, 0, lastPositions, 0, CORNER_POSITION_FLOATS);
        }

        private boolean matchesColor(final float r, final float g, final float b, final float a) {
            return hasColor
                    && Float.floatToIntBits(lastR) == Float.floatToIntBits(r)
                    && Float.floatToIntBits(lastG) == Float.floatToIntBits(g)
                    && Float.floatToIntBits(lastB) == Float.floatToIntBits(b)
                    && Float.floatToIntBits(lastA) == Float.floatToIntBits(a);
        }

        private void recordColor(final float r, final float g, final float b, final float a) {
            hasColor = true;
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }

    private static final class LineOverlayState {

        private float[] lastPositions;
        private int lastCol = -1;
        private int lastRow = -1;
        private boolean hasColor;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;

        private boolean matchesPositions(final float[] pos, final int col, final int row) {
            return lastCol == col && lastRow == row && lastPositions != null && Arrays.equals(lastPositions, pos);
        }

        private void recordPositions(final float[] pos, final int col, final int row) {
            lastCol = col;
            lastRow = row;
            if (lastPositions == null || lastPositions.length != pos.length) {
                lastPositions = new float[pos.length];
            }
            System.arraycopy(pos, 0, lastPositions, 0, pos.length);
        }

        private boolean matchesColor(final float r, final float g, final float b, final float a) {
            return hasColor
                    && Float.floatToIntBits(lastR) == Float.floatToIntBits(r)
                    && Float.floatToIntBits(lastG) == Float.floatToIntBits(g)
                    && Float.floatToIntBits(lastB) == Float.floatToIntBits(b)
                    && Float.floatToIntBits(lastA) == Float.floatToIntBits(a);
        }

        private void recordColor(final float r, final float g, final float b, final float a) {
            hasColor = true;
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }

    private static final class FloatArraySnapshot {

        private float[] snapshot;

        private boolean matchesAndUpdate(final float[] current) {
            if (snapshot != null && Arrays.equals(snapshot, current)) {
                return true;
            }
            if (snapshot == null || snapshot.length != current.length) {
                snapshot = new float[current.length];
            }
            System.arraycopy(current, 0, snapshot, 0, current.length);
            return false;
        }
    }

    private static final class WeightMapOverlayState {

        private float[] lastHostMeshPositions;
        private int[] lastHostMeshIndices;
        private float[] lastHostMeshColors;
        private float[] lastPositions;
        private int lastCol = -1;
        private int lastRow = -1;
        private float[] lastWeights;
        private int lastWeightCount = -1;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;
        private boolean materialInitialized;

        private boolean matchesDimensions(final int[] hostIndices, final int col, final int row) {
            return lastHostMeshIndices == hostIndices && lastCol == col && lastRow == row;
        }

        private boolean matchesGeometry(
                final float[] hostPositions, final int[] hostIndices, final float[] pos, final int col, final int row) {
            return lastHostMeshPositions == hostPositions
                    && lastHostMeshIndices == hostIndices
                    && lastCol == col
                    && lastRow == row
                    && lastPositions != null
                    && Arrays.equals(lastPositions, pos);
        }

        private void recordGeometry(
                final float[] hostPositions, final int[] hostIndices, final float[] pos, final int col, final int row) {
            lastHostMeshPositions = hostPositions;
            lastHostMeshIndices = hostIndices;
            lastCol = col;
            lastRow = row;
            if (lastPositions == null || lastPositions.length != pos.length) {
                lastPositions = new float[pos.length];
            }
            System.arraycopy(pos, 0, lastPositions, 0, pos.length);
        }

        private boolean matchesColors(
                final float[] hostColors,
                final float[] weights,
                final int weightCount,
                final float r,
                final float g,
                final float b,
                final float a) {
            if (lastHostMeshColors != hostColors
                    || lastWeights == null
                    || lastWeightCount != weightCount
                    || Float.floatToIntBits(lastR) != Float.floatToIntBits(r)
                    || Float.floatToIntBits(lastG) != Float.floatToIntBits(g)
                    || Float.floatToIntBits(lastB) != Float.floatToIntBits(b)
                    || Float.floatToIntBits(lastA) != Float.floatToIntBits(a)) {
                return false;
            }
            return Arrays.equals(lastWeights, 0, weightCount, weights, 0, weightCount);
        }

        private void recordColors(
                final float[] hostColors,
                final float[] weights,
                final int weightCount,
                final float r,
                final float g,
                final float b,
                final float a) {
            lastHostMeshColors = hostColors;
            lastWeightCount = weightCount;
            if (lastWeights == null || lastWeights.length < weightCount) {
                lastWeights = new float[weightCount];
            }
            System.arraycopy(weights, 0, lastWeights, 0, weightCount);
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }

    private final class FallbackOverlayOps implements EditSubtreeCompiledAccessors.OverlayOps {
        @Override
        public Object entityGetTransform(final Object entity) {
            return invokeObj(entityGetTransform, entity);
        }

        @Override
        public Object transformGetPosition(final Object transform) {
            return invokeObj(transformGetPosition, transform);
        }

        @Override
        public void vec3SetZ(final Object vec3, final float z) {
            try {
                vec3SetZ.invokeExact(vec3, z);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object simpleMeshEntityGetContainer(final Object entity) {
            return invokeObj(simpleMeshEntityGetContainer, entity);
        }

        @Override
        public Object simpleMeshEntityGetRenderer(final Object entity) {
            return invokeObj(simpleMeshEntityGetRenderer, entity);
        }

        @Override
        public Object meshContainerGetMesh(final Object container) {
            return invokeObj(meshContainerGetMesh, container);
        }

        @Override
        public Object rendererGetMaterial(final Object renderer) {
            return invokeObj(meshRendererGetMaterial, renderer);
        }

        @Override
        public Object simpleLinesEntityGetRenderer(final Object entity) {
            return invokeObj(simpleLinesEntityGetRenderer, entity);
        }

        @Override
        public void rendererSetSortingLayer(final Object renderer, final Object layer) {
            try {
                lineRendererSetSortingLayer.invokeExact(renderer, layer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int lineRendererGetStep(final Object renderer) {
            try {
                return (int) lineRendererGetStep.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetStep(final Object renderer, final int step) {
            try {
                lineRendererSetStep.invokeExact(renderer, step);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public float[] lineRendererGetPositions(final Object renderer) {
            try {
                return (float[]) lineRendererGetPositions.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetPositions(final Object renderer, final float[] positions) {
            try {
                lineRendererSetPositions.invokeExact(renderer, positions);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int[] lineRendererGetIndices(final Object renderer) {
            try {
                return (int[]) lineRendererGetIndices.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetIndices(final Object renderer, final int[] indices) {
            try {
                lineRendererSetIndices.invokeExact(renderer, indices);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererUpdateMeshData(final Object renderer) {
            try {
                lineRendererUpdateMeshData.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object lineRendererGetPositionsBuffer(final Object renderer) {
            return invokeObj(lineRendererGetPositionsBuffer, renderer);
        }

        @Override
        public float[] meshGetPositions(final Object mesh) {
            try {
                return (float[]) meshGetPositions.invokeExact(mesh);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int[] meshGetIndices(final Object mesh) {
            try {
                return (int[]) meshGetIndices.invokeExact(mesh);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object meshGetPositionsBuffer(final Object mesh) {
            return invokeObj(meshGetPositionsBuffer, mesh);
        }

        @Override
        public Object meshGetIndicesBuffer(final Object mesh) {
            return invokeObj(meshGetIndicesBuffer, mesh);
        }

        @Override
        public void floatBufferUpload(final Object buffer) {
            try {
                floatBufferUpload.invokeExact(buffer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void intBufferUpload(final Object buffer) {
            try {
                intBufferUpload.invokeExact(buffer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public float colorGetRed(final Object color) {
            return invokeFloat(colorGetRed, color);
        }

        @Override
        public float colorGetGreen(final Object color) {
            return invokeFloat(colorGetGreen, color);
        }

        @Override
        public float colorGetBlue(final Object color) {
            return invokeFloat(colorGetBlue, color);
        }

        @Override
        public float colorGetAlpha(final Object color) {
            return invokeFloat(colorGetAlpha, color);
        }

        private Object invokeObj(final MethodHandle mh, final Object arg) {
            try {
                return (Object) mh.invokeExact(arg);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        private float invokeFloat(final MethodHandle mh, final Object arg) {
            try {
                return (float) mh.invokeExact(arg);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        private RuntimeException propagate(final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                return runtime;
            }
            return new IllegalStateException("overlay fallback invocation failed", failure);
        }
    }

    private static final class KeyformScratch {
        private float[] keyVals = new float[REPEAT_SCRATCH_INIT_CAP];
        private int[] inRange = new int[REPEAT_SCRATCH_INIT_CAP];
        private int[] candV = new int[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];
        private float[] candVals = new float[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];

        private void ensureCapacity(final int needed) {
            if (keyVals.length < needed) {
                keyVals = new float[needed];
                inRange = new int[needed];
                candV = new int[needed + REPEAT_CANDIDATE_EXTRA];
                candVals = new float[needed + REPEAT_CANDIDATE_EXTRA];
            }
        }
    }

    private static EditSubtreeCompiledAccessors.KeyformOps tryCreateFallbackKeyformOps(final ClassLoader loader) {
        try {
            final Class<?> gridClass =
                    Class.forName(WarpDeformEditTarget.KEYFORM_GRID_SOURCE_OWNER.replace('/', '.'), false, loader);
            final Class<?> bindingClass =
                    Class.forName(WarpDeformEditTarget.KEYFORM_BINDING_SOURCE_OWNER.replace('/', '.'), false, loader);
            final Class<?> paramSrcClass =
                    Class.forName("com.live2d.cubism.doc.model.param.CParameterSource", false, loader);
            final Class<?> paramSetClass =
                    Class.forName("com.live2d.cubism.doc.model.param.CParameterSet", false, loader);
            final Class<?> paramClass = Class.forName("com.live2d.cubism.doc.model.param.CParameter", false, loader);
            final Class<?> paramGuidClass = Class.forName("com.live2d.type.CParameterGuid", false, loader);
            final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
            final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
            final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
            final MethodType objBinary = MethodType.methodType(Object.class, Object.class, Object.class);
            final MethodHandle gridBindings =
                    HostHandles.virtual(gridClass, "getKeyformBindings", "()Ljava/util/List;", objUnary);
            final MethodHandle gridKeyforms =
                    HostHandles.virtual(gridClass, "getKeyformsOnGrid", "()Ljava/util/List;", objUnary);
            final MethodHandle bindGuid = HostHandles.virtual(
                    bindingClass,
                    "getParameterGuid",
                    "()L" + paramGuidClass.getName().replace('.', '/') + ";",
                    objUnary);
            final MethodHandle bindParam = HostHandles.virtual(
                    bindingClass,
                    "getParameter",
                    "()L" + paramSrcClass.getName().replace('.', '/') + ";",
                    objUnary);
            final MethodHandle bindKeys = HostHandles.virtual(bindingClass, "getKeys", "()Ljava/util/List;", objUnary);
            final MethodHandle srcRepeat = HostHandles.virtual(paramSrcClass, "isRepeat", "()Z", boolUnary);
            final MethodHandle srcMin = HostHandles.virtual(paramSrcClass, "getRangeMin", "()F", floatUnary);
            final MethodHandle srcMax = HostHandles.virtual(paramSrcClass, "getRangeMax", "()F", floatUnary);
            final MethodHandle srcSnap = HostHandles.virtual(paramSrcClass, "getSnapEpsilon", "()F", floatUnary);
            final MethodHandle setGet = HostHandles.virtual(
                    paramSetClass,
                    "get",
                    "(L" + paramGuidClass.getName().replace('.', '/') + ";)L"
                            + paramClass.getName().replace('.', '/') + ";",
                    objBinary);
            final MethodHandle paramVal = HostHandles.virtual(paramClass, "getValue", "()F", floatUnary);
            return new FallbackKeyformOps(
                    gridBindings,
                    gridKeyforms,
                    bindGuid,
                    bindParam,
                    bindKeys,
                    srcRepeat,
                    srcMin,
                    srcMax,
                    srcSnap,
                    setGet,
                    paramVal);
        } catch (final Throwable unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            return null;
        }
    }

    private static final class FallbackKeyformOps implements EditSubtreeCompiledAccessors.KeyformOps {
        private final MethodHandle gridBindings;
        private final MethodHandle gridKeyforms;
        private final MethodHandle bindGuid;
        private final MethodHandle bindParam;
        private final MethodHandle bindKeys;
        private final MethodHandle srcRepeat;
        private final MethodHandle srcMin;
        private final MethodHandle srcMax;
        private final MethodHandle srcSnap;
        private final MethodHandle setGet;
        private final MethodHandle paramVal;

        private FallbackKeyformOps(
                final MethodHandle gridBindings,
                final MethodHandle gridKeyforms,
                final MethodHandle bindGuid,
                final MethodHandle bindParam,
                final MethodHandle bindKeys,
                final MethodHandle srcRepeat,
                final MethodHandle srcMin,
                final MethodHandle srcMax,
                final MethodHandle srcSnap,
                final MethodHandle setGet,
                final MethodHandle paramVal) {
            this.gridBindings = gridBindings;
            this.gridKeyforms = gridKeyforms;
            this.bindGuid = bindGuid;
            this.bindParam = bindParam;
            this.bindKeys = bindKeys;
            this.srcRepeat = srcRepeat;
            this.srcMin = srcMin;
            this.srcMax = srcMax;
            this.srcSnap = srcSnap;
            this.setGet = setGet;
            this.paramVal = paramVal;
        }

        @Override
        public List<?> gridGetKeyformBindings(final Object grid) {
            try {
                return (List<?>) (Object) gridBindings.invokeExact(grid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public List<?> gridGetKeyformsOnGrid(final Object grid) {
            try {
                return (List<?>) (Object) gridKeyforms.invokeExact(grid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object bindingGetParameterGuid(final Object binding) {
            try {
                return (Object) bindGuid.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object bindingGetParameter(final Object binding) {
            try {
                return (Object) bindParam.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public List<?> bindingGetKeys(final Object binding) {
            try {
                return (List<?>) (Object) bindKeys.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public boolean paramSourceIsRepeat(final Object paramSource) {
            try {
                return (boolean) srcRepeat.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetRangeMin(final Object paramSource) {
            try {
                return (float) srcMin.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetRangeMax(final Object paramSource) {
            try {
                return (float) srcMax.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetSnapEpsilon(final Object paramSource) {
            try {
                return (float) srcSnap.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object paramSetGet(final Object paramSet, final Object paramGuid) {
            try {
                return (Object) setGet.invokeExact(paramSet, paramGuid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramGetValue(final Object param) {
            try {
                return (float) paramVal.invokeExact(param);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        private static RuntimeException fail(final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                return runtime;
            }
            return new IllegalStateException("keyform fallback invocation failed", failure);
        }
    }
}
