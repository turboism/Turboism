package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
 * Loader-neutral bridge owning edit-mode overlay dirty-gating, selection elision, and draw upload caching slots.
 *
 * <p>Publishes 14 exact-typed {@link MethodHandle} slots into {@link System#getProperties()}
 * behind its own {@link #ENABLE_PROPERTY} kill switch.</p>
 */
public final class EditOverlayBridge implements AutoCloseable {

    /** Explicit system-property kill switch gating overlay elision and draw upload caching. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpDeformEditOverlay";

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

    /** {@code MethodHandle} slot: {@code (deformer, sceneGraph, hideSelected, visible, rotMode, actionPack) -> boolean}. */
    public static final String EDIT_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.overlay-elide";

    /** {@code MethodHandle} slot: {@code (deformer, hideSelected, visible, rotMode, actionPack) -> void}. */
    public static final String EDIT_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.overlay-record";

    /** {@code MethodHandle} slot: {@code (jView) -> boolean}. */
    public static final String EDIT_LEGACY_OVERLAY_ELIDE_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-elide";

    /** {@code MethodHandle} slot: {@code (jView) -> void}. */
    public static final String EDIT_LEGACY_OVERLAY_RECORD_PROPERTY = "turboism.warp-deform-edit.legacy-overlay-record";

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

    private static final String SLOT_PREFIX = "edit overlay";
    private static final String ALREADY_INSTALLED_MESSAGE = "edit overlay bridge already installed";
    private static final String FALLBACK_FAILURE_MESSAGE = "overlay fallback invocation failed";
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
    private static final String BUFFER_UPLOAD_METHOD = OptimizationDeformHostNames.BUFFER_UPLOAD_METHOD;
    private static final String SET_COLOR_METHOD = "setColor";
    private static final String TO_PREMULTIPLIED_METHOD = "toPremultiplied";
    private static final String FLOAT_ARRAY_DESCRIPTOR = "[F";
    private static final String INT_ARRAY_DESCRIPTOR = "[I";
    private static final String VOID_DESCRIPTOR = "()V";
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
    private static final String FIELD_COMPANION = "Companion";
    private static final String FIELD_SORTING_LAYER_A = OptimizationDeformHostNames.FIELD_SORTING_LAYER_A;

    private static final int CORNER_POSITION_FLOATS = 24;
    private static final int CORNER_INDEX_COUNT = 12;
    private static final float CORNER_SIZE_MULTIPLIER = 3.0f;
    private static final float WHITE_CORNER_Z = 0.2f;
    private static final float BLACK_CORNER_Z = 0.1f;
    private static final float WHITE_CORNER_SCALE = 0.6f;
    private static final float BLACK_CORNER_SCALE = 1.0f;
    private static final int STEP_2D = 2;
    private static final int COORD_STRIDE = 2;
    private static final int COLOR_STRIDE = 4;
    private static final int WEIGHT_MAP_INDICES_PER_CELL = 12;
    private static final int MAJOR_LINE_INDEX_FACTOR = 4;
    private static final float WEIGHT_NEIGHBOR_DIVISOR = 4.0f;
    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final float WEIGHT_UNSET = Float.NaN;

    private static final String STAT_ACTIVE = "active";
    private static final String STAT_CORNER_TRIANGLE = "cornerTriangleCalls";
    private static final String STAT_MAJOR_LINES = "majorLinesCalls";
    private static final String STAT_DETAIL_LINES = "detailLinesCalls";
    private static final String STAT_SELECTED_UPLOAD_ELIDED = "selectedUploadElided";
    private static final String STAT_SOFT_SELECTION = "softSelectionCalls";
    private static final String STAT_OVERLAY_UPLOADS_ELIDED = "overlayUploadsElided";
    private static final String STAT_OVERLAY_ELISIONS = "overlayElisions";
    private static final String STAT_OVERLAY_UPDATES = "overlayUpdates";
    private static final String STAT_SELECTION_DRAW_ELISIONS = "selectionDrawElisions";
    private static final String STAT_SELECTION_DRAW_UPDATES = "selectionDrawUpdates";
    private static final String STAT_SELECTION_MESH_ELISIONS = "selectionMeshElisions";
    private static final String STAT_SELECTION_MESH_CREATE_ELISIONS = "selectionMeshCreateElisions";
    private static final String STAT_SELECTION_SET_VOLATILE_ELISIONS = "selectionSetVolatileElisions";
    private static final String STAT_FAILURES = "failures";

    private static final ThreadLocal<float[]> CORNER_SCRATCH =
            ThreadLocal.withInitial(() -> new float[CORNER_POSITION_FLOATS]);
    private static final ThreadLocal<float[]> WEIGHT_SCRATCH = new ThreadLocal<>();

    private static final AtomicLong PREF_EPOCH = new AtomicLong();
    private static final CopyOnWriteArraySet<EditOverlayBridge> LIVE_BRIDGES = new CopyOnWriteArraySet<>();
    private static volatile boolean configuredDefault = true;

    private final ClassLoader hostLoader;
    private final DrawHandles dh;
    private final EditSubtreeCompiledAccessors.OverlayOps overlayOps;
    private final EditOverlayElisionCoordinator editOverlayCoordinator;

    private final WeakIdentityMap<Object, CornerOverlayState> cornerCache = new WeakIdentityMap<>();
    private final WeakIdentityMap<Object, LineOverlayState> lineCache = new WeakIdentityMap<>();
    private final WeakIdentityMap<Object, FloatArraySnapshot> selectedBufferCache = new WeakIdentityMap<>();
    private final WeakIdentityMap<Object, WeightMapOverlayState> weightMapCache = new WeakIdentityMap<>();

    private volatile MethodHandle meshRendererSetSortingLayer;
    private volatile MethodHandle meshRendererSetOrderInLayer;

    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;

    private final LongAdder cornerTriangleCalls = new LongAdder();
    private final LongAdder majorLinesCalls = new LongAdder();
    private final LongAdder detailLinesCalls = new LongAdder();
    private final LongAdder selectedUploadElided = new LongAdder();
    private final LongAdder softSelectionCalls = new LongAdder();
    private final LongAdder overlayUploadsElided = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /** Updates the default enable state used when explicit system properties are unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        PREF_EPOCH.incrementAndGet();
        for (final EditOverlayBridge bridge : LIVE_BRIDGES) {
            bridge.isOperational();
        }
    }

    /** Returns whether overlay elision is enabled by explicit property or configured default. */
    public static boolean enabledByPreference() {
        final String own = System.getProperty(ENABLE_PROPERTY);
        if (own != null) {
            return Boolean.parseBoolean(own);
        }
        final String umbrella = System.getProperty(WarpDeformEditTarget.ENABLE_PROPERTY);
        if (umbrella != null) {
            return Boolean.parseBoolean(umbrella);
        }
        return configuredDefault;
    }

    /**
     * Resolves reviewed host overlay members on {@code loader} for standalone installation.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public EditOverlayBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(Objects.requireNonNull(loader, "loader"), EditSubtreeHandles.resolve(loader), () -> null, () -> {});
    }

    EditOverlayBridge(
            final ClassLoader loader,
            final EditSubtreeHandles sharedHandles,
            final Supplier<EditModelTopologyCache> latestCacheSupplier,
            final Runnable fullArrayHashRecorder)
            throws ReflectiveOperationException {
        this.hostLoader = Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(sharedHandles, "sharedHandles");
        this.dh = resolveDrawHandles(loader);
        final EditSubtreeCompiledAccessors.OverlayOps compiledOverlay =
                EditSubtreeCompiledAccessors.tryCompileOverlay(loader);
        this.overlayOps = compiledOverlay != null ? compiledOverlay : new FallbackOverlayOps(dh);
        this.editOverlayCoordinator =
                new EditOverlayElisionCoordinator(sharedHandles, latestCacheSupplier, fullArrayHashRecorder);
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    EditOverlayBridge(
            final DrawHandles drawHandles,
            final EditSubtreeCompiledAccessors.OverlayOps overlayOps,
            final EditOverlayElisionCoordinator overlayCoordinator)
            throws ReflectiveOperationException {
        this.hostLoader = null;
        this.dh = Objects.requireNonNull(drawHandles, "drawHandles");
        this.overlayOps = Objects.requireNonNull(overlayOps, "overlayOps");
        this.editOverlayCoordinator = overlayCoordinator;
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    EditOverlayBridge(final EditOverlayElisionCoordinator overlayCoordinator) throws ReflectiveOperationException {
        this.hostLoader = null;
        this.dh = null;
        this.overlayOps = null;
        this.editOverlayCoordinator = overlayCoordinator;
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    /** Atomically publishes overlay callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        installedProperties = WarpDeformSlotPublication.publish(publishedSlots, SLOT_PREFIX);
        activate();
    }

    @Override
    public synchronized void close() {
        deactivate();
        WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
        installedProperties = null;
        clearCaches();
    }

    /** Returns immutable telemetry counters for overlay elision and draw upload caching. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        appendDrawSnapshot(counters);
        appendOverlayElisionSnapshot(counters);
        appendSelectionElisionSnapshot(counters);
        counters.put(STAT_FAILURES, failures.sum());
        return Map.copyOf(counters);
    }

    void appendDrawSnapshot(final Map<String, Long> counters) {
        counters.put(STAT_CORNER_TRIANGLE, cornerTriangleCalls.sum());
        counters.put(STAT_MAJOR_LINES, majorLinesCalls.sum());
        counters.put(STAT_DETAIL_LINES, detailLinesCalls.sum());
        counters.put(STAT_SELECTED_UPLOAD_ELIDED, selectedUploadElided.sum());
        counters.put(STAT_SOFT_SELECTION, softSelectionCalls.sum());
        counters.put(STAT_OVERLAY_UPLOADS_ELIDED, overlayUploadsElided.sum());
    }

    void appendOverlayElisionSnapshot(final Map<String, Long> counters) {
        counters.put(
                STAT_OVERLAY_ELISIONS,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.overlayElisions.sum());
        counters.put(
                STAT_OVERLAY_UPDATES,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.overlayUpdates.sum());
    }

    void appendSelectionElisionSnapshot(final Map<String, Long> counters) {
        counters.put(
                STAT_SELECTION_DRAW_ELISIONS,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.selectionDrawElisions.sum());
        counters.put(
                STAT_SELECTION_DRAW_UPDATES,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.selectionDrawUpdates.sum());
        counters.put(
                STAT_SELECTION_MESH_ELISIONS,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.selectionMeshElisions.sum());
        counters.put(
                STAT_SELECTION_MESH_CREATE_ELISIONS,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.selectionMeshCreateElisions.sum());
        counters.put(
                STAT_SELECTION_SET_VOLATILE_ELISIONS,
                editOverlayCoordinator == null ? 0L : editOverlayCoordinator.selectionSetVolatileElisions.sum());
    }

    long failureCount() {
        return failures.sum();
    }

    Map<String, Object> slots() {
        return publishedSlots;
    }

    void activate() {
        refreshPreferenceEnabled();
        active.set(true);
        LIVE_BRIDGES.add(this);
    }

    void deactivate() {
        LIVE_BRIDGES.remove(this);
        active.set(false);
    }

    void clearCaches() {
        cornerCache.clear();
        lineCache.clear();
        selectedBufferCache.clear();
        weightMapCache.clear();
        CORNER_SCRATCH.remove();
        WEIGHT_SCRATCH.remove();
        if (editOverlayCoordinator != null) {
            editOverlayCoordinator.clearCaches();
        }
    }

    boolean isOperational() {
        if (lastObservedPrefEpoch != PREF_EPOCH.get()) {
            refreshPreferenceEnabled();
        }
        return active.get() && preferenceEnabled;
    }

    private void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = PREF_EPOCH.get();
        preferenceEnabled = enabledByPreference();
    }

    private Map<String, Object> buildSlotMap() throws ReflectiveOperationException {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Map<String, Object> slots = new LinkedHashMap<>();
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
        return Map.copyOf(slots);
    }

    private boolean tryElideDeformerOverlay(
            final Object deformer,
            final Object sceneGraph,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        if (!isOperational() || editOverlayCoordinator == null) {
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
        if (!isOperational() || editOverlayCoordinator == null) {
            return;
        }
        editOverlayCoordinator.recordUpdatedOverlay(deformer, hideSelected, isDeformerVisible, rotMode, actionPack);
    }

    private boolean tryElideLegacyDeformerOverlay(final Object viewOverlay) {
        refreshPreferenceEnabled();
        if (!isOperational() || editOverlayCoordinator == null) {
            return false;
        }
        return editOverlayCoordinator.tryElideLegacyOverlayLoop(viewOverlay);
    }

    private void recordLegacyDeformerOverlay(final Object viewOverlay) {
        if (!isOperational() || editOverlayCoordinator == null) {
            return;
        }
        editOverlayCoordinator.recordLegacyOverlayLoop(viewOverlay);
    }

    private boolean tryElideSelectionDraw(final Object viewHolder) {
        refreshPreferenceEnabled();
        if (!isOperational() || editOverlayCoordinator == null) {
            return false;
        }
        return editOverlayCoordinator.tryElideSelectionDraw(viewHolder);
    }

    private void recordSelectionDraw(final Object viewHolder) {
        if (!isOperational() || editOverlayCoordinator == null) {
            return;
        }
        editOverlayCoordinator.recordSelectionDraw(viewHolder);
    }

    private boolean canElideArtMeshSelectionCreate(
            final Object artMesh, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational() || editOverlayCoordinator == null) {
            return false;
        }
        return editOverlayCoordinator.canElideArtMeshSelectionCreate(artMesh, actionPack, isSelected, isGlued);
    }

    private boolean tryElideArtMeshSelectionUpdate(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational() || editOverlayCoordinator == null) {
            return false;
        }
        return editOverlayCoordinator.tryElideArtMeshSelectionUpdate(drawEntity, actionPack, isSelected, isGlued);
    }

    private boolean shouldElideArtMeshSetVolatile(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (!isOperational() || editOverlayCoordinator == null) {
            return false;
        }
        return editOverlayCoordinator.shouldElideArtMeshSetVolatile(drawEntity, actionPack, isSelected, isGlued);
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
        final int needed = (col + 1) * (row + 1) * COORD_STRIDE;
        if (pos.length < needed) {
            return false;
        }
        cornerTriangleCalls.increment();
        try {
            final Object whiteEntity = dh.drawWhiteCornerField.get(draw);
            final Object blackEntity = dh.drawBlackCornerField.get(draw);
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
        } catch (final Throwable failure) {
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
        if (mesh == null || !dh.gmesh2Class.isInstance(mesh)) {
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
            final Object rawColor = (Object) dh.colorCtorFloats.invokeExact(red, green, blue, opacity);
            final Object premul = (Object) dh.colorToPremultiplied.invokeExact(rawColor, ONE_F, ONE_F, ONE_F, ONE_F);
            dh.materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, premul);
            cache.recordColor(red, green, blue, opacity);
        }
        return true;
    }

    private static void fillCornerPositions(
            final float[] out, final float[] pos, final int col, final int row, final float fx, final float fy) {
        final int stride = col + 1;
        final int nwIdx = 0;
        final int nwS = stride * COORD_STRIDE;
        final int nwE = COORD_STRIDE;
        final int neIdx = col * COORD_STRIDE;
        final int neS = (stride + col) * COORD_STRIDE;
        final int neW = (col - 1) * COORD_STRIDE;
        final int swIdx = (row * stride) * COORD_STRIDE;
        final int swN = ((row - 1) * stride) * COORD_STRIDE;
        final int swE = (row * stride + 1) * COORD_STRIDE;
        final int seIdx = (row * stride + col) * COORD_STRIDE;
        final int seN = ((row - 1) * stride + col) * COORD_STRIDE;
        final int seW = (row * stride + col - 1) * COORD_STRIDE;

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
            final Object entity = dh.drawLineNormalField.get(draw);
            if (entity == null) {
                return false;
            }
            if (hide) {
                dh.entitySetEnabled.invokeExact(entity, false);
                return true;
            }
            dh.entitySetEnabled.invokeExact(entity, true);
            return updateLineEntity(entity, pos, col, row, color, true);
        } catch (final Throwable failure) {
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
            final Object entity = dh.drawLineSelectedField.get(draw);
            if (entity == null) {
                return false;
            }
            if (!show) {
                dh.entitySetEnabled.invokeExact(entity, false);
                return true;
            }
            dh.entitySetEnabled.invokeExact(entity, true);
            return updateLineEntity(entity, pos, col, row, color, false);
        } catch (final Throwable failure) {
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
        overlayOps.rendererSetSortingLayer(renderer, dh.sortingLayerNormal);

        final int expectedIndices = majorOnly
                ? MAJOR_LINE_INDEX_FACTOR * row + MAJOR_LINE_INDEX_FACTOR * col
                : COORD_STRIDE * (col + 1) * row + COORD_STRIDE * col * (row + 1);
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
            final Object premul = (Object) dh.colorToPremultiplied.invokeExact(color, ONE_F, ONE_F, ONE_F, ONE_F);
            dh.materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, premul);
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
                    ? (float[]) dh.pointRendererGetPositions.invokeExact(pointRenderer)
                    : (float[]) dh.pointRendererGetColors.invokeExact(pointRenderer);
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
        } catch (final Throwable failure) {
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
            final Object entity = dh.drawWeightMapField.get(draw);
            if (entity == null) {
                return false;
            }
            final Object transform = (Object) dh.entityGetTransform.invokeExact(entity);
            dh.vec3SetZ.invokeExact((Object) dh.transformGetPosition.invokeExact(transform), ZERO_F);
            final Object renderer = (Object) dh.simpleMeshEntityGetRenderer.invokeExact(entity);
            setMeshRendererSortingLayer(renderer);

            final int meshPosLen = pos.length + col * row * COORD_STRIDE;
            final int meshIdxLen = col * row * WEIGHT_MAP_INDICES_PER_CELL;
            final int colorsLen = meshPosLen * COORD_STRIDE;
            final Object container = (Object) dh.simpleMeshEntityGetContainer.invokeExact(entity);
            final Object mesh = (Object) dh.meshContainerGetMesh.invokeExact(container);
            if (mesh == null) {
                return false;
            }

            final WeightMapOverlayState cache = weightMapCache.getOrCompute(entity, WeightMapOverlayState::new);
            float[] meshPositions = (float[]) dh.meshGetPositions.invokeExact(mesh);
            int[] meshIndices = (int[]) dh.meshGetIndices.invokeExact(mesh);
            float[] meshColors = (float[]) dh.meshGetColors.invokeExact(mesh);
            final boolean resizedPositions = meshPositions == null || meshPositions.length != meshPosLen;
            final boolean resizedIndices = meshIndices == null || meshIndices.length != meshIdxLen;
            final boolean resizedColors = meshColors == null || meshColors.length != colorsLen;
            if (resizedPositions) {
                meshPositions = new float[meshPosLen];
                dh.meshSetPositions.invokeExact(mesh, meshPositions);
            }
            if (resizedIndices) {
                meshIndices = new int[meshIdxLen];
                dh.meshSetIndices.invokeExact(mesh, meshIndices);
            }
            if (resizedColors) {
                meshColors = new float[colorsLen];
                dh.meshSetColors.invokeExact(mesh, meshColors);
            }

            if (resizedPositions
                    || resizedIndices
                    || !cache.matchesGeometry(meshPositions, meshIndices, pos, col, row)) {
                fillWeightMapGeometry(pos, col, row, meshPositions, meshIndices);
                dh.floatBufferUpload.invokeExact((Object) dh.meshGetPositionsBuffer.invokeExact(mesh));
                if (resizedIndices || !cache.matchesDimensions(meshIndices, col, row)) {
                    dh.intBufferUpload.invokeExact((Object) dh.meshGetIndicesBuffer.invokeExact(mesh));
                }
                dh.floatBufferUpload.invokeExact((Object) dh.meshGetUvsBuffer.invokeExact(mesh));
                cache.recordGeometry(meshPositions, meshIndices, pos, col, row);
            } else {
                overlayUploadsElided.increment();
            }

            final float baseAlpha = (float) dh.colorGetAlpha.invokeExact(baseColor);
            final float baseRed = (float) dh.colorGetRed.invokeExact(baseColor);
            final float baseGreen = (float) dh.colorGetGreen.invokeExact(baseColor);
            final float baseBlue = (float) dh.colorGetBlue.invokeExact(baseColor);
            final int gridPointCount = pos.length / COORD_STRIDE;
            final float[] weights = collectGridPointWeights(selection, gridPointCount);

            if (resizedColors
                    || !cache.matchesColors(
                            meshColors, weights, gridPointCount, baseRed, baseGreen, baseBlue, baseAlpha)) {
                fillWeightMapColors(
                        weights,
                        gridPointCount,
                        meshPosLen / COORD_STRIDE,
                        col,
                        baseRed,
                        baseGreen,
                        baseBlue,
                        baseAlpha,
                        meshColors);
                dh.floatBufferUpload.invokeExact((Object) dh.meshGetColorsBuffer.invokeExact(mesh));
                cache.recordColors(meshColors, weights, gridPointCount, baseRed, baseGreen, baseBlue, baseAlpha);
            } else {
                overlayUploadsElided.increment();
            }

            if (!cache.materialInitialized) {
                final Object material = (Object) dh.meshRendererGetMaterial.invokeExact(renderer);
                if (material == null) {
                    return false;
                }
                dh.materialSetColor.invokeExact(material, POINT_REF_BASE_NAME, dh.opaqueWhiteColor);
                cache.materialInitialized = true;
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private void setMeshRendererSortingLayer(final Object renderer) throws Throwable {
        // MeshRenderer and LineRenderer share AGRenderer sorting-layer and order methods, bound lazily below.
        meshRendererSetSortingLayerHandle().invokeExact(renderer, dh.sortingLayerNormal);
        meshRendererSetOrderInLayerHandle().invokeExact(renderer, 1);
    }

    private MethodHandle meshRendererSetSortingLayerHandle() throws ReflectiveOperationException {
        MethodHandle handle = meshRendererSetSortingLayer;
        if (handle == null) {
            final Class<?> rendererClass = HostHandles.load(hostLoader, WarpDeformEditTarget.GMESH_RENDERER_OWNER);
            handle = HostHandles.virtual(
                    rendererClass,
                    "setSortingLayer",
                    OptimizationDeformHostNames.HANDLE,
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

        final Object selector = (Object) dh.selectionGetPointSelector.invokeExact(selection);
        final List<?> selected = (List<?>) (Object) dh.pointSelectorGetSelectedPoints.invokeExact(selector);
        final Map<?, ?> weightMap = (Map<?, ?>) (Object) dh.pointSelectorGetWeightMap.invokeExact(selector);
        for (int i = 0, size = selected.size(); i < size; i++) {
            final Object ref = selected.get(i);
            if (!dh.warpPointRefClass.isInstance(ref)) {
                continue;
            }
            final int pointIndex = (int) dh.warpPointRefIndex.invokeExact(ref);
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
            final int centersStart = posWrite + colPlus1 * COORD_STRIDE;
            for (int c = 0; c < col; c++) {
                final int tl = rowGridOffset + c;
                final int tr = tl + 1;
                final int bl = tl + colPlus1;
                final int br = bl + 1;

                meshPositions[posWrite++] = pos[tl * COORD_STRIDE];
                meshPositions[posWrite++] = pos[tl * COORD_STRIDE + 1];

                final int centerOut = centersStart + c * COORD_STRIDE;
                meshPositions[centerOut] = (pos[tl * COORD_STRIDE]
                                + pos[tr * COORD_STRIDE]
                                + pos[bl * COORD_STRIDE]
                                + pos[br * COORD_STRIDE])
                        / WEIGHT_NEIGHBOR_DIVISOR;
                meshPositions[centerOut + 1] = (pos[tl * COORD_STRIDE + 1]
                                + pos[tr * COORD_STRIDE + 1]
                                + pos[bl * COORD_STRIDE + 1]
                                + pos[br * COORD_STRIDE + 1])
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
            final int rightEnd = (rowGridOffset + col) * COORD_STRIDE;
            meshPositions[posWrite++] = pos[rightEnd];
            meshPositions[posWrite++] = pos[rightEnd + 1];
            posWrite += col * COORD_STRIDE;
        }
        final int bottomRowOffset = row * colPlus1 * COORD_STRIDE;
        System.arraycopy(pos, bottomRowOffset, meshPositions, posWrite, colPlus1 * COORD_STRIDE);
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

    private static DrawHandles resolveDrawHandles(final ClassLoader loader) throws ReflectiveOperationException {
        final Class<?> warpDrawClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DRAW_OWNER);
        final Class<?> warpSelectionClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_SELECTION_OWNER);
        final Class<?> warpPointRefClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_POINT_REF_OWNER);
        final Class<?> pointSelectorClass = HostHandles.load(loader, WarpDeformEditTarget.POINT_SELECTOR_OWNER);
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
        final Class<?> gmesh2Class = HostHandles.load(loader, WarpDeformEditTarget.GMESH2_OWNER);
        final Class<?> floatBufferClass = HostHandles.load(loader, WarpDeformEditTarget.FLOAT_BUFFER_OWNER);
        final Class<?> intBufferClass = HostHandles.load(loader, WarpDeformEditTarget.INT_BUFFER_OWNER);
        final Class<?> materialClass = HostHandles.load(loader, WarpDeformEditTarget.GMATERIAL_OWNER);
        final Class<?> colorClass = HostHandles.load(loader, WarpDeformEditTarget.CCOLOR_OWNER);
        final Class<?> colorCompanionClass = HostHandles.load(loader, WarpDeformEditTarget.CCOLOR_COMPANION_OWNER);

        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);
        final MethodType intArrUnary = MethodType.methodType(int[].class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);

        final MethodHandle vec3SetZ = HostHandles.virtual(
                vec3Class, "setZ", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        final MethodHandle entitySetEnabled = HostHandles.virtual(
                entityClass,
                "setEnabled",
                SET_BOOLEAN_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, boolean.class));
        final MethodHandle entityGetTransform = HostHandles.virtual(
                entityClass, "getTransform", "()L" + WarpDeformEditTarget.GTRANSFORM_OWNER + ";", objUnary);
        final MethodHandle transformGetPosition = HostHandles.virtual(
                transformClass, "getPosition", "()L" + WarpDeformEditTarget.GVECTOR3_OWNER + ";", objUnary);
        final MethodHandle simpleMeshEntityGetContainer = HostHandles.virtual(
                simpleMeshEntityClass,
                "getMeshContainer",
                "()L" + WarpDeformEditTarget.GMESH_CONTAINER_OWNER + ";",
                objUnary);
        final MethodHandle simpleMeshEntityGetRenderer = HostHandles.virtual(
                simpleMeshEntityClass,
                "getMeshRenderer",
                "()L" + WarpDeformEditTarget.GMESH_RENDERER_OWNER + ";",
                objUnary);
        final MethodHandle meshContainerGetMesh = HostHandles.virtual(
                meshContainerClass, "getMesh", "()L" + WarpDeformEditTarget.MESH_BASE_OWNER + ";", objUnary);
        final MethodHandle meshRendererGetMaterial = HostHandles.virtual(
                meshRendererClass, "getMaterial", "()L" + WarpDeformEditTarget.GMATERIAL_OWNER + ";", objUnary);
        final MethodHandle simpleLinesEntityGetRenderer = HostHandles.virtual(
                simpleLinesEntityClass,
                "getLineRenderer",
                "()L" + WarpDeformEditTarget.GLINE_RENDERER_OWNER + ";",
                objUnary);
        final MethodHandle lineRendererSetSortingLayer = HostHandles.virtual(
                lineRendererClass,
                "setSortingLayer",
                OptimizationDeformHostNames.LINE_RENDERER_SET_SORTING_LAYER,
                MethodType.methodType(void.class, Object.class, Object.class));
        final MethodHandle lineRendererGetStep =
                HostHandles.virtual(lineRendererClass, GET_STEP_METHOD, INT_DESCRIPTOR, intUnary);
        final MethodHandle lineRendererSetStep = HostHandles.virtual(
                lineRendererClass,
                SET_STEP_METHOD,
                SET_INT_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int.class));
        final MethodHandle lineRendererGetPositions = HostHandles.virtual(
                lineRendererClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        final MethodHandle lineRendererSetPositions = HostHandles.virtual(
                lineRendererClass,
                SET_POSITIONS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle lineRendererGetIndices =
                HostHandles.virtual(lineRendererClass, GET_INDICES_METHOD, "()" + INT_ARRAY_DESCRIPTOR, intArrUnary);
        final MethodHandle lineRendererSetIndices = HostHandles.virtual(
                lineRendererClass,
                SET_INDICES_METHOD,
                SET_INT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int[].class));
        final MethodHandle lineRendererUpdateMeshData =
                HostHandles.virtual(lineRendererClass, UPDATE_MESH_DATA_METHOD, VOID_DESCRIPTOR, voidUnary);
        final MethodHandle lineRendererGetPositionsBuffer = HostHandles.virtual(
                lineRendererClass,
                "getPositionsBuffer",
                "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";",
                objUnary);
        final MethodHandle pointRendererGetPositions = HostHandles.virtual(
                pointRendererClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        final MethodHandle pointRendererGetColors = HostHandles.virtual(
                pointRendererClass, GET_COLORS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        final MethodHandle meshGetPositions =
                HostHandles.virtual(meshBaseClass, GET_POSITIONS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        final MethodHandle meshSetPositions = HostHandles.virtual(
                meshBaseClass,
                SET_POSITIONS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle meshGetIndices =
                HostHandles.virtual(meshBaseClass, GET_INDICES_METHOD, "()" + INT_ARRAY_DESCRIPTOR, intArrUnary);
        final MethodHandle meshSetIndices = HostHandles.virtual(
                meshBaseClass,
                SET_INDICES_METHOD,
                SET_INT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, int[].class));
        final MethodHandle meshGetColors =
                HostHandles.virtual(meshBaseClass, GET_COLORS_METHOD, "()" + FLOAT_ARRAY_DESCRIPTOR, floatArrUnary);
        final MethodHandle meshSetColors = HostHandles.virtual(
                meshBaseClass,
                SET_COLORS_METHOD,
                SET_FLOAT_ARRAY_DESCRIPTOR,
                MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle meshGetPositionsBuffer = HostHandles.virtual(
                meshBaseClass, "getPositionsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        final MethodHandle meshGetIndicesBuffer = HostHandles.virtual(
                meshBaseClass, "getIndicesBuffer", "()L" + WarpDeformEditTarget.INT_BUFFER_OWNER + ";", objUnary);
        final MethodHandle meshGetUvsBuffer = HostHandles.virtual(
                meshBaseClass, "getUvsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        final MethodHandle meshGetColorsBuffer = HostHandles.virtual(
                meshBaseClass, "getColorsBuffer", "()L" + WarpDeformEditTarget.FLOAT_BUFFER_OWNER + ";", objUnary);
        final MethodHandle floatBufferUpload =
                HostHandles.virtual(floatBufferClass, BUFFER_UPLOAD_METHOD, VOID_DESCRIPTOR, voidUnary);
        final MethodHandle intBufferUpload =
                HostHandles.virtual(intBufferClass, BUFFER_UPLOAD_METHOD, VOID_DESCRIPTOR, voidUnary);
        final MethodHandle materialSetColor = resolveMaterialSetColor(materialClass);
        final MethodHandle colorCtorFloats = HostHandles.construct(
                colorClass,
                "(FFFF)V",
                MethodType.methodType(Object.class, float.class, float.class, float.class, float.class));
        final MethodHandle colorToPremultiplied = HostHandles.virtual(
                colorClass,
                TO_PREMULTIPLIED_METHOD,
                "(FFFF)L" + WarpDeformEditTarget.CCOLOR_OWNER + ";",
                MethodType.methodType(Object.class, Object.class, float.class, float.class, float.class, float.class));
        final MethodHandle colorGetRed = HostHandles.virtual(colorClass, "getRed", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle colorGetGreen = HostHandles.virtual(colorClass, "getGreen", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle colorGetBlue = HostHandles.virtual(colorClass, "getBlue", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle colorGetAlpha = HostHandles.virtual(colorClass, "getAlpha", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle selectionGetPointSelector = HostHandles.virtual(
                warpSelectionClass,
                "getPointSelector",
                "()L" + WarpDeformEditTarget.POINT_SELECTOR_OWNER + ";",
                objUnary);
        final MethodHandle pointSelectorGetSelectedPoints =
                HostHandles.virtual(pointSelectorClass, "getSelectedPoints", "()Ljava/util/List;", objUnary);
        final MethodHandle pointSelectorGetWeightMap =
                HostHandles.virtual(pointSelectorClass, "getWeightMap", "()Ljava/util/HashMap;", objUnary);
        final MethodHandle warpPointRefIndex = HostHandles.virtual(
                warpPointRefClass, OptimizationDeformHostNames.WARP_POINT_REF_INDEX, INT_DESCRIPTOR, intUnary);

        final HostHandles.HostField drawWhiteCornerField = HostHandles.field(warpDrawClass, FIELD_WHITE_CORNER);
        final HostHandles.HostField drawBlackCornerField = HostHandles.field(warpDrawClass, FIELD_BLACK_CORNER);
        final HostHandles.HostField drawLineNormalField = HostHandles.field(warpDrawClass, FIELD_LINE_NORMAL);
        final HostHandles.HostField drawLineSelectedField = HostHandles.field(warpDrawClass, FIELD_LINE_SELECTED);
        final HostHandles.HostField drawWeightMapField = HostHandles.field(warpDrawClass, FIELD_WEIGHT_MAP);

        final MethodHandle companionWhiteHandle = HostHandles.virtual(
                colorCompanionClass,
                OptimizationDeformHostNames.COMPANION_WHITE_HANDLE,
                "()L" + WarpDeformEditTarget.CCOLOR_OWNER + ";",
                objUnary);
        final Object sortingLayerNormal;
        final Object opaqueWhiteColor;
        try {
            sortingLayerNormal = Objects.requireNonNull(
                    HostHandles.field(sortingLayerValueClass, FIELD_SORTING_LAYER_A)
                            .get(null),
                    "sortingLayerNormal");
            final Object companion = Objects.requireNonNull(
                    HostHandles.field(colorClass, FIELD_COMPANION).get(null), "CColor.Companion");
            opaqueWhiteColor = Objects.requireNonNull(companionWhiteHandle.invokeExact(companion), "opaqueWhiteColor");
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed reading overlay static constants", failure);
        }

        return new DrawHandles(
                gmesh2Class,
                warpPointRefClass,
                sortingLayerNormal,
                opaqueWhiteColor,
                vec3SetZ,
                entitySetEnabled,
                entityGetTransform,
                transformGetPosition,
                simpleMeshEntityGetContainer,
                simpleMeshEntityGetRenderer,
                meshContainerGetMesh,
                meshRendererGetMaterial,
                simpleLinesEntityGetRenderer,
                lineRendererSetSortingLayer,
                lineRendererGetStep,
                lineRendererSetStep,
                lineRendererGetPositions,
                lineRendererSetPositions,
                lineRendererGetIndices,
                lineRendererSetIndices,
                lineRendererUpdateMeshData,
                lineRendererGetPositionsBuffer,
                pointRendererGetPositions,
                pointRendererGetColors,
                meshGetPositions,
                meshSetPositions,
                meshGetIndices,
                meshSetIndices,
                meshGetColors,
                meshSetColors,
                meshGetPositionsBuffer,
                meshGetIndicesBuffer,
                meshGetUvsBuffer,
                meshGetColorsBuffer,
                floatBufferUpload,
                intBufferUpload,
                materialSetColor,
                colorCtorFloats,
                colorToPremultiplied,
                colorGetRed,
                colorGetGreen,
                colorGetBlue,
                colorGetAlpha,
                selectionGetPointSelector,
                pointSelectorGetSelectedPoints,
                pointSelectorGetWeightMap,
                warpPointRefIndex,
                drawWhiteCornerField,
                drawBlackCornerField,
                drawLineNormalField,
                drawLineSelectedField,
                drawWeightMapField);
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
        } catch (final HostHandles.HostMemberRefused missingThreeArg) {
            return HostHandles.virtual(
                    materialClass,
                    SET_COLOR_METHOD,
                    SET_COLOR_TWO_ARG_DESCRIPTOR,
                    MethodType.methodType(void.class, Object.class, String.class, Object.class));
        }
    }

    record DrawHandles(
            Class<?> gmesh2Class,
            Class<?> warpPointRefClass,
            Object sortingLayerNormal,
            Object opaqueWhiteColor,
            MethodHandle vec3SetZ,
            MethodHandle entitySetEnabled,
            MethodHandle entityGetTransform,
            MethodHandle transformGetPosition,
            MethodHandle simpleMeshEntityGetContainer,
            MethodHandle simpleMeshEntityGetRenderer,
            MethodHandle meshContainerGetMesh,
            MethodHandle meshRendererGetMaterial,
            MethodHandle simpleLinesEntityGetRenderer,
            MethodHandle lineRendererSetSortingLayer,
            MethodHandle lineRendererGetStep,
            MethodHandle lineRendererSetStep,
            MethodHandle lineRendererGetPositions,
            MethodHandle lineRendererSetPositions,
            MethodHandle lineRendererGetIndices,
            MethodHandle lineRendererSetIndices,
            MethodHandle lineRendererUpdateMeshData,
            MethodHandle lineRendererGetPositionsBuffer,
            MethodHandle pointRendererGetPositions,
            MethodHandle pointRendererGetColors,
            MethodHandle meshGetPositions,
            MethodHandle meshSetPositions,
            MethodHandle meshGetIndices,
            MethodHandle meshSetIndices,
            MethodHandle meshGetColors,
            MethodHandle meshSetColors,
            MethodHandle meshGetPositionsBuffer,
            MethodHandle meshGetIndicesBuffer,
            MethodHandle meshGetUvsBuffer,
            MethodHandle meshGetColorsBuffer,
            MethodHandle floatBufferUpload,
            MethodHandle intBufferUpload,
            MethodHandle materialSetColor,
            MethodHandle colorCtorFloats,
            MethodHandle colorToPremultiplied,
            MethodHandle colorGetRed,
            MethodHandle colorGetGreen,
            MethodHandle colorGetBlue,
            MethodHandle colorGetAlpha,
            MethodHandle selectionGetPointSelector,
            MethodHandle pointSelectorGetSelectedPoints,
            MethodHandle pointSelectorGetWeightMap,
            MethodHandle warpPointRefIndex,
            HostHandles.HostField drawWhiteCornerField,
            HostHandles.HostField drawBlackCornerField,
            HostHandles.HostField drawLineNormalField,
            HostHandles.HostField drawLineSelectedField,
            HostHandles.HostField drawWeightMapField) {}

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

    private static final class FallbackOverlayOps implements EditSubtreeCompiledAccessors.OverlayOps {

        private final DrawHandles dh;

        private FallbackOverlayOps(final DrawHandles dh) {
            this.dh = dh;
        }

        @Override
        public Object entityGetTransform(final Object entity) {
            return invokeObj(dh.entityGetTransform, entity);
        }

        @Override
        public Object transformGetPosition(final Object transform) {
            return invokeObj(dh.transformGetPosition, transform);
        }

        @Override
        public void vec3SetZ(final Object vec3, final float z) {
            try {
                dh.vec3SetZ.invokeExact(vec3, z);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object simpleMeshEntityGetContainer(final Object entity) {
            return invokeObj(dh.simpleMeshEntityGetContainer, entity);
        }

        @Override
        public Object simpleMeshEntityGetRenderer(final Object entity) {
            return invokeObj(dh.simpleMeshEntityGetRenderer, entity);
        }

        @Override
        public Object meshContainerGetMesh(final Object container) {
            return invokeObj(dh.meshContainerGetMesh, container);
        }

        @Override
        public Object rendererGetMaterial(final Object renderer) {
            return invokeObj(dh.meshRendererGetMaterial, renderer);
        }

        @Override
        public Object simpleLinesEntityGetRenderer(final Object entity) {
            return invokeObj(dh.simpleLinesEntityGetRenderer, entity);
        }

        @Override
        public void rendererSetSortingLayer(final Object renderer, final Object layer) {
            try {
                dh.lineRendererSetSortingLayer.invokeExact(renderer, layer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int lineRendererGetStep(final Object renderer) {
            try {
                return (int) dh.lineRendererGetStep.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetStep(final Object renderer, final int step) {
            try {
                dh.lineRendererSetStep.invokeExact(renderer, step);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public float[] lineRendererGetPositions(final Object renderer) {
            try {
                return (float[]) dh.lineRendererGetPositions.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetPositions(final Object renderer, final float[] positions) {
            try {
                dh.lineRendererSetPositions.invokeExact(renderer, positions);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int[] lineRendererGetIndices(final Object renderer) {
            try {
                return (int[]) dh.lineRendererGetIndices.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererSetIndices(final Object renderer, final int[] indices) {
            try {
                dh.lineRendererSetIndices.invokeExact(renderer, indices);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void lineRendererUpdateMeshData(final Object renderer) {
            try {
                dh.lineRendererUpdateMeshData.invokeExact(renderer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object lineRendererGetPositionsBuffer(final Object renderer) {
            return invokeObj(dh.lineRendererGetPositionsBuffer, renderer);
        }

        @Override
        public float[] meshGetPositions(final Object mesh) {
            try {
                return (float[]) dh.meshGetPositions.invokeExact(mesh);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public int[] meshGetIndices(final Object mesh) {
            try {
                return (int[]) dh.meshGetIndices.invokeExact(mesh);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public Object meshGetPositionsBuffer(final Object mesh) {
            return invokeObj(dh.meshGetPositionsBuffer, mesh);
        }

        @Override
        public Object meshGetIndicesBuffer(final Object mesh) {
            return invokeObj(dh.meshGetIndicesBuffer, mesh);
        }

        @Override
        public void floatBufferUpload(final Object buffer) {
            try {
                dh.floatBufferUpload.invokeExact(buffer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public void intBufferUpload(final Object buffer) {
            try {
                dh.intBufferUpload.invokeExact(buffer);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagate(failure);
            }
        }

        @Override
        public float colorGetRed(final Object color) {
            return invokeFloat(dh.colorGetRed, color);
        }

        @Override
        public float colorGetGreen(final Object color) {
            return invokeFloat(dh.colorGetGreen, color);
        }

        @Override
        public float colorGetBlue(final Object color) {
            return invokeFloat(dh.colorGetBlue, color);
        }

        @Override
        public float colorGetAlpha(final Object color) {
            return invokeFloat(dh.colorGetAlpha, color);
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

        private static RuntimeException propagate(final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                return runtime;
            }
            return new IllegalStateException(FALLBACK_FAILURE_MESSAGE, failure);
        }
    }
}
