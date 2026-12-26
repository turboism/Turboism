package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Loader-neutral bridge owning warp/grid inverse-transform and Bezier geometry evaluation slots.
 *
 * <p>Publishes 6 core geometry {@link MethodHandle} slots plus 4 optional Cubism 5.3+ extension
 * Bezier slots into {@link System#getProperties()} behind its own {@link #ENABLE_PROPERTY} kill switch.</p>
 */
public final class BezierGridBridge implements AutoCloseable {

    /** Explicit system-property kill switch gating Bezier and grid geometry fast paths. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpDeformBezierGrid";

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

    /** {@code MethodHandle} slot: {@code (oldGrid, newGrid, prevParams, curParams, col, row, pts) -> List}. */
    public static final String EXTENSION_BEZIER_DRAG_PROPERTY = "turboism.warp-deform-edit.ext-bezier-drag";

    /** {@code MethodHandle} slot: {@code (nw, ne, sw, se, u, v) -> GVector2}. */
    public static final String EXTENSION_COONS_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-coons-eval";

    /** {@code MethodHandle} slot: {@code (nw, ne, sw, se, target, u0, v0) -> extension.a.j}. */
    public static final String EXTENSION_COONS_INVERT_PROPERTY = "turboism.warp-deform-edit.ext-coons-invert";

    /** {@code MethodHandle} slot: {@code (points, col, row, u, v) -> GVector2}. */
    public static final String EXTENSION_BICUBIC_EVAL_PROPERTY = "turboism.warp-deform-edit.ext-bicubic-eval";

    private static final String SLOT_PREFIX = "bezier grid";
    private static final String ALREADY_INSTALLED_MESSAGE = "bezier grid bridge already installed";
    private static final String IC_GRID_OWNER = "com/live2d/cubism/doc/model/deformer/warp/grid/ICGrid";
    private static final String GET_POSITIONS_METHOD = "getPositions";
    private static final String VOID_DESCRIPTOR = "()V";
    private static final String BOOLEAN_DESCRIPTOR = "()Z";
    private static final String INT_DESCRIPTOR = "()I";
    private static final String FLOAT_DESCRIPTOR = "()F";
    private static final String FIELD_OFF_SET = "OFF_SET";
    private static final String FIELD_MIN_DIV = "MIN_DIV";
    private static final String FIELD_MAX_DIV = "MAX_DIV";
    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final int COORD_STRIDE = 2;
    private static final int FALLBACK_INT_RESULT = -1;
    private static final int DIV_X_SHIFT = 16;
    private static final int DIV_Y_MASK = 0xFFFF;

    private static final String STAT_ACTIVE = "active";
    private static final String STAT_FORM_IS_INSIDE = "formIsInsideCalls";
    private static final String STAT_CANVAS_TO_LOCAL = "canvasToLocalCalls";
    private static final String STAT_GET01_EX_QUAD = "get01ExQuadCalls";
    private static final String STAT_INVERSE_QUAD = "inverseQuadCalls";
    private static final String STAT_GRID_IS_INSIDE = "gridIsInsideCalls";
    private static final String STAT_BEZIER_POINTS = "bezierPointsCalls";
    private static final String STAT_EXT_BEZIER_DRAG_CALLS = "extBezierDragCalls";
    private static final String STAT_EXT_COONS_EVAL_CALLS = "extCoonsEvalCalls";
    private static final String STAT_EXT_COONS_INVERT_CALLS = "extCoonsInvertCalls";
    private static final String STAT_EXT_BICUBIC_EVAL_CALLS = "extBicubicEvalCalls";
    private static final String STAT_FAILURES = "failures";

    private static final ThreadLocal<double[]> DOUBLE2_SCRATCH =
            ThreadLocal.withInitial(() -> new double[COORD_STRIDE]);
    private static final ThreadLocal<float[]> FLOAT2_SCRATCH = ThreadLocal.withInitial(() -> new float[COORD_STRIDE]);

    private static final AtomicLong PREF_EPOCH = new AtomicLong();
    private static final CopyOnWriteArraySet<BezierGridBridge> LIVE_BRIDGES = new CopyOnWriteArraySet<>();
    private static volatile boolean configuredDefault = true;

    private final Handles h;
    private final ExtensionBezierSupport extensionBezierSupport;

    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;

    private final LongAdder formIsInsideCalls = new LongAdder();
    private final LongAdder canvasToLocalCalls = new LongAdder();
    private final LongAdder get01ExQuadCalls = new LongAdder();
    private final LongAdder inverseQuadCalls = new LongAdder();
    private final LongAdder gridIsInsideCalls = new LongAdder();
    private final LongAdder bezierPointsCalls = new LongAdder();
    private final LongAdder extBezierDragCalls = new LongAdder();
    private final LongAdder extCoonsEvalCalls = new LongAdder();
    private final LongAdder extCoonsInvertCalls = new LongAdder();
    private final LongAdder extBicubicEvalCalls = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /** Updates the default enable state used when explicit system properties are unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        PREF_EPOCH.incrementAndGet();
        for (final BezierGridBridge bridge : LIVE_BRIDGES) {
            bridge.isOperational();
        }
    }

    /** Returns whether Bezier and grid acceleration is enabled by explicit property or configured default. */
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
     * Resolves reviewed host geometry members on {@code loader} for fail-closed bridge installation.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public BezierGridBridge(final ClassLoader loader) throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final Class<?> warpFormClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_FORM_OWNER);
        final Class<?> warpDeformerClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DEFORMER_OWNER);
        final Class<?> warpSourceClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_SOURCE_OWNER);
        final Class<?> simpleGridClass = HostHandles.load(loader, WarpDeformEditTarget.SIMPLE_GRID_OWNER);
        final Class<?> gridTransformClass = HostHandles.load(loader, WarpDeformEditTarget.GRID_TRANSFORM_OWNER);
        final Class<?> icGridClass = HostHandles.load(loader, IC_GRID_OWNER);
        final Class<?> rectangleGridClass = HostHandles.load(loader, WarpDeformEditTarget.RECTANGLE_GRID_OWNER);
        final Class<?> bezierGridClass = HostHandles.load(loader, WarpDeformEditTarget.BEZIER_GRID_OWNER);
        final Class<?> bezierPtClass = HostHandles.load(loader, WarpDeformEditTarget.BEZIER_PT_OWNER);
        final Class<?> rectClass = HostHandles.load(loader, WarpDeformEditTarget.GRECTF_OWNER);
        final Class<?> vec2Class = HostHandles.load(loader, WarpDeformEditTarget.GVECTOR2_OWNER);
        final Class<?> legacyGridClass = HostHandles.load(loader, WarpDeformEditTarget.LEGACY_SIMPLE_GRID_OWNER);
        final Class<?> debugFlagClass = HostHandles.load(loader, WarpDeformEditTarget.DEBUG_FLAG_OWNER);

        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);

        final MethodHandle formGetGridTestImpl = HostHandles.virtual(
                warpFormClass,
                "getGrid_testImpl",
                "()L" + WarpDeformEditTarget.LEGACY_SIMPLE_GRID_OWNER + ";",
                objUnary);
        final MethodHandle formGetPositions =
                HostHandles.virtual(warpFormClass, GET_POSITIONS_METHOD, "()[F", floatArrUnary);
        final MethodHandle legacySimpleGridGet01 = HostHandles.virtual(
                legacyGridClass,
                "get01",
                "(DD[D)[D",
                MethodType.methodType(Object.class, Object.class, double.class, double.class, double[].class));
        final MethodHandle debugFlagGetter = HostHandles.staticCall(
                debugFlagClass,
                OptimizationDeformHostNames.DEBUG_FLAG_GETTER,
                BOOLEAN_DESCRIPTOR,
                MethodType.methodType(boolean.class));
        final MethodHandle warpDeformerGetSource = HostHandles.virtual(
                warpDeformerClass, "getSource", "()L" + WarpDeformEditTarget.WARP_SOURCE_OWNER + ";", objUnary);
        final MethodHandle warpDeformerGetCalculatedForm = HostHandles.virtual(
                warpDeformerClass, "getCalculatedForm", "()L" + WarpDeformEditTarget.WARP_FORM_OWNER + ";", objUnary);
        final MethodHandle warpSourceIsQuadTransform =
                HostHandles.virtual(warpSourceClass, "isQuadTransform", BOOLEAN_DESCRIPTOR, boolUnary);
        final MethodHandle warpSourceGetCol = HostHandles.virtual(warpSourceClass, "getCol", INT_DESCRIPTOR, intUnary);
        final MethodHandle warpSourceGetRow = HostHandles.virtual(warpSourceClass, "getRow", INT_DESCRIPTOR, intUnary);
        final MethodHandle simpleGridGetCol = HostHandles.virtual(simpleGridClass, "getCol", INT_DESCRIPTOR, intUnary);
        final MethodHandle simpleGridGetRow = HostHandles.virtual(simpleGridClass, "getRow", INT_DESCRIPTOR, intUnary);
        final MethodHandle simpleGridGetPoints =
                HostHandles.virtual(simpleGridClass, "getPoints", "()[F", floatArrUnary);
        final MethodHandle simpleGridGetBoundsRect = HostHandles.virtual(
                simpleGridClass, "getBoundsRect", "()L" + WarpDeformEditTarget.GRECTF_OWNER + ";", objUnary);
        final MethodHandle gridTransformGetSrcGrid =
                HostHandles.virtual(gridTransformClass, "getSrcGrid", "()L" + IC_GRID_OWNER + ";", objUnary);
        final MethodHandle gridTransformGetDstGrid =
                HostHandles.virtual(gridTransformClass, "getDstGrid", "()L" + IC_GRID_OWNER + ";", objUnary);
        final MethodHandle icGridGet01 = HostHandles.virtual(
                icGridClass,
                "get01",
                "(FF[F)[F",
                MethodType.methodType(float[].class, Object.class, float.class, float.class, float[].class));
        final MethodHandle rectangleGridGetRect = HostHandles.virtual(
                rectangleGridClass, "getRect$cubism", "()L" + WarpDeformEditTarget.GRECTF_OWNER + ";", objUnary);
        final MethodHandle grectfGetX = HostHandles.virtual(rectClass, "getX", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle grectfGetY = HostHandles.virtual(rectClass, "getY", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle grectfGetWidth = HostHandles.virtual(rectClass, "getWidth", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle grectfGetHeight = HostHandles.virtual(rectClass, "getHeight", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle grectfContains = HostHandles.virtual(
                rectClass,
                "contains",
                "(FF)Z",
                MethodType.methodType(boolean.class, Object.class, float.class, float.class));
        final MethodHandle vec2CtorNoArgs =
                HostHandles.construct(vec2Class, VOID_DESCRIPTOR, MethodType.methodType(Object.class));
        final MethodHandle vec2GetX = HostHandles.virtual(vec2Class, "getX", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle vec2GetY = HostHandles.virtual(vec2Class, "getY", FLOAT_DESCRIPTOR, floatUnary);
        final MethodHandle vec2SetX = HostHandles.virtual(
                vec2Class, "setX", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        final MethodHandle vec2SetY = HostHandles.virtual(
                vec2Class, "setY", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        final MethodHandle bezierGridGetBezierCol =
                HostHandles.virtual(bezierGridClass, "getBezierCol", INT_DESCRIPTOR, intUnary);
        final MethodHandle bezierGridGetBezierRow =
                HostHandles.virtual(bezierGridClass, "getBezierRow", INT_DESCRIPTOR, intUnary);
        final MethodHandle bezierGridGetBezierPtRef = HostHandles.virtual(
                bezierGridClass,
                "getBezierPtRef",
                "()[[L" + WarpDeformEditTarget.BEZIER_PT_OWNER + ";",
                MethodType.methodType(Object[][].class, Object.class));
        final MethodHandle bezierPtGetAnchor = HostHandles.virtual(
                bezierPtClass, "getAnchor", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        final MethodHandle bezierPtGetCn = HostHandles.virtual(
                bezierPtClass, "getCn", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        final MethodHandle bezierPtGetCs = HostHandles.virtual(
                bezierPtClass, "getCs", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        final MethodHandle bezierPtGetCw = HostHandles.virtual(
                bezierPtClass, "getCw", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);
        final MethodHandle bezierPtGetCe = HostHandles.virtual(
                bezierPtClass, "getCe", "()L" + WarpDeformEditTarget.GVECTOR2_OWNER + ";", objUnary);

        final int bezierOffsetPow;
        final int bezierMinDiv;
        final int bezierMaxDiv;
        try {
            bezierOffsetPow =
                    (int) HostHandles.field(bezierGridClass, FIELD_OFF_SET).get(null);
            bezierMinDiv =
                    (int) HostHandles.field(bezierGridClass, FIELD_MIN_DIV).get(null);
            bezierMaxDiv =
                    (int) HostHandles.field(bezierGridClass, FIELD_MAX_DIV).get(null);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed reading Bezier grid static constants", failure);
        }

        this.h = new Handles(
                warpFormClass,
                warpDeformerClass,
                simpleGridClass,
                rectangleGridClass,
                bezierOffsetPow,
                bezierMinDiv,
                bezierMaxDiv,
                formGetGridTestImpl,
                formGetPositions,
                legacySimpleGridGet01,
                debugFlagGetter,
                warpDeformerGetSource,
                warpDeformerGetCalculatedForm,
                warpSourceIsQuadTransform,
                warpSourceGetCol,
                warpSourceGetRow,
                simpleGridGetCol,
                simpleGridGetRow,
                simpleGridGetPoints,
                simpleGridGetBoundsRect,
                gridTransformGetSrcGrid,
                gridTransformGetDstGrid,
                icGridGet01,
                rectangleGridGetRect,
                grectfGetX,
                grectfGetY,
                grectfGetWidth,
                grectfGetHeight,
                grectfContains,
                vec2CtorNoArgs,
                vec2GetX,
                vec2GetY,
                vec2SetX,
                vec2SetY,
                bezierGridGetBezierCol,
                bezierGridGetBezierRow,
                bezierGridGetBezierPtRef,
                bezierPtGetAnchor,
                bezierPtGetCn,
                bezierPtGetCs,
                bezierPtGetCw,
                bezierPtGetCe);
        this.extensionBezierSupport = ExtensionBezierSupport.tryCreate(loader, vec2Class, vec2GetX, vec2GetY);
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    BezierGridBridge(final Handles handles, final ExtensionBezierSupport extensionBezierSupport)
            throws ReflectiveOperationException {
        this.h = Objects.requireNonNull(handles, "handles");
        this.extensionBezierSupport = extensionBezierSupport;
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    /** Atomically publishes Bezier and grid callback slots into {@link System#getProperties()}. */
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

    /** Returns immutable telemetry counters for Bezier and grid fast paths. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        appendCoreSnapshot(counters);
        appendExtensionSnapshot(counters);
        counters.put(STAT_FAILURES, failures.sum());
        return Map.copyOf(counters);
    }

    void appendCoreSnapshot(final Map<String, Long> counters) {
        counters.put(STAT_FORM_IS_INSIDE, formIsInsideCalls.sum());
        counters.put(STAT_CANVAS_TO_LOCAL, canvasToLocalCalls.sum());
        counters.put(STAT_GET01_EX_QUAD, get01ExQuadCalls.sum());
        counters.put(STAT_INVERSE_QUAD, inverseQuadCalls.sum());
        counters.put(STAT_GRID_IS_INSIDE, gridIsInsideCalls.sum());
        counters.put(STAT_BEZIER_POINTS, bezierPointsCalls.sum());
    }

    void appendExtensionSnapshot(final Map<String, Long> counters) {
        counters.put(STAT_EXT_BEZIER_DRAG_CALLS, extBezierDragCalls.sum());
        counters.put(STAT_EXT_COONS_EVAL_CALLS, extCoonsEvalCalls.sum());
        counters.put(STAT_EXT_COONS_INVERT_CALLS, extCoonsInvertCalls.sum());
        counters.put(STAT_EXT_BICUBIC_EVAL_CALLS, extBicubicEvalCalls.sum());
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
        DOUBLE2_SCRATCH.remove();
        FLOAT2_SCRATCH.remove();
        if (extensionBezierSupport != null) {
            extensionBezierSupport.clearCaches();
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
        return Map.copyOf(slots);
    }

    private int formIsInside(final Object form, final Object pt) {
        if (!isOperational() || form == null || pt == null || !h.warpFormClass.isInstance(form)) {
            return FALLBACK_INT_RESULT;
        }
        formIsInsideCalls.increment();
        try {
            final Object grid = (Object) h.formGetGridTestImpl.invokeExact(form);
            if (grid == null) {
                return FALLBACK_INT_RESULT;
            }
            final float x = (float) h.vec2GetX.invokeExact(pt);
            final float y = (float) h.vec2GetY.invokeExact(pt);
            final double[] scratch = DOUBLE2_SCRATCH.get();
            final Object res = (Object) h.legacySimpleGridGet01.invokeExact(grid, (double) x, (double) y, scratch);
            return res != null ? 1 : 0;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return FALLBACK_INT_RESULT;
        }
    }

    private boolean transformCanvasToLocalQuad(
            final Object deformer, final float[] src, final float[] dst, final int numPoint) {
        if (!isOperational()
                || deformer == null
                || src == null
                || dst == null
                || !h.warpDeformerClass.isInstance(deformer)) {
            return false;
        }
        if (numPoint < 0 || src.length < numPoint * COORD_STRIDE || dst.length < numPoint * COORD_STRIDE) {
            return false;
        }
        canvasToLocalCalls.increment();
        try {
            if ((boolean) h.debugFlagGetter.invokeExact()) {
                return false;
            }
            final Object source = (Object) h.warpDeformerGetSource.invokeExact(deformer);
            if (source == null || !(boolean) h.warpSourceIsQuadTransform.invokeExact(source)) {
                return false;
            }
            final int col = (int) h.warpSourceGetCol.invokeExact(source);
            final int row = (int) h.warpSourceGetRow.invokeExact(source);
            if (col <= 0 || row <= 0) {
                return false;
            }
            final Object form = (Object) h.warpDeformerGetCalculatedForm.invokeExact(deformer);
            if (form == null) {
                return false;
            }
            final float[] points = (float[]) h.formGetPositions.invokeExact(form);
            final int required = (col + 1) * (row + 1) * COORD_STRIDE;
            if (points == null || points.length < required || numPoint == 0) {
                return numPoint == 0;
            }
            // Match CSimpleGrid.getBoundsRect + GRectF.contains before running cell inversion.
            float minX = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < required; i += COORD_STRIDE) {
                final float px = points[i];
                final float py = points[i + 1];
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (py < minY) minY = py;
                if (py > maxY) maxY = py;
            }
            final float[] uv = FLOAT2_SCRATCH.get();
            final int coordCount = numPoint * COORD_STRIDE;
            // Stage results separately when src aliases dst so out-of-bounds fallback reads uncorrupted inputs.
            final float[] out = src == dst ? new float[coordCount] : dst;
            for (int i = 0; i < numPoint; i++) {
                final float x = src[i * COORD_STRIDE];
                final float y = src[i * COORD_STRIDE + 1];
                if (x < minX || x >= maxX || y < minY || y >= maxY) {
                    return false;
                }
                if (WarpDeformMath.get01ExQuad(points, col, row, x, y, ZERO_F, ZERO_F, false, uv) == null) {
                    return false;
                }
                out[i * COORD_STRIDE] = uv[0];
                out[i * COORD_STRIDE + 1] = uv[1];
            }
            if (out != dst) {
                System.arraycopy(out, 0, dst, 0, coordCount);
            }
            return true;
        } catch (final Throwable failure) {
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
                || dst.length < COORD_STRIDE
                || !h.simpleGridClass.isInstance(simpleGrid)) {
            return Boolean.FALSE;
        }
        get01ExQuadCalls.increment();
        try {
            final Object bounds = (Object) h.simpleGridGetBoundsRect.invokeExact(simpleGrid);
            if (bounds == null) {
                return Boolean.FALSE;
            }
            if (!(boolean) h.grectfContains.invokeExact(bounds, x, y)) {
                return null;
            }
            final int col = (int) h.simpleGridGetCol.invokeExact(simpleGrid);
            final int row = (int) h.simpleGridGetRow.invokeExact(simpleGrid);
            final float[] points = (float[]) h.simpleGridGetPoints.invokeExact(simpleGrid);
            if (points == null) {
                return Boolean.FALSE;
            }
            final boolean hasTarget = targetVec != null;
            final float tx = hasTarget ? (float) h.vec2GetX.invokeExact(targetVec) : ZERO_F;
            final float ty = hasTarget ? (float) h.vec2GetY.invokeExact(targetVec) : ZERO_F;
            return WarpDeformMath.get01ExQuad(points, col, row, x, y, tx, ty, hasTarget, dst);
        } catch (final Throwable failure) {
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
            if ((boolean) h.debugFlagGetter.invokeExact()) {
                return null;
            }
            final Object srcGrid = (Object) h.gridTransformGetSrcGrid.invokeExact(transform);
            final Object dstGrid = (Object) h.gridTransformGetDstGrid.invokeExact(transform);
            if (!h.rectangleGridClass.isInstance(srcGrid) || !h.simpleGridClass.isInstance(dstGrid)) {
                return null;
            }
            final float x = (float) h.vec2GetX.invokeExact(srcVec);
            final float y = (float) h.vec2GetY.invokeExact(srcVec);
            final Object bounds = (Object) h.simpleGridGetBoundsRect.invokeExact(dstGrid);
            if (bounds == null || !(boolean) h.grectfContains.invokeExact(bounds, x, y)) {
                return null;
            }
            final int col = (int) h.simpleGridGetCol.invokeExact(dstGrid);
            final int row = (int) h.simpleGridGetRow.invokeExact(dstGrid);
            final float[] points = (float[]) h.simpleGridGetPoints.invokeExact(dstGrid);
            final float[] uv = FLOAT2_SCRATCH.get();
            if (WarpDeformMath.get01ExQuad(points, col, row, x, y, ZERO_F, ZERO_F, false, uv) == null) {
                return null;
            }
            final Object rect = (Object) h.rectangleGridGetRect.invokeExact(srcGrid);
            if (rect == null) {
                return null;
            }
            final float outX =
                    (float) h.grectfGetX.invokeExact(rect) + (float) h.grectfGetWidth.invokeExact(rect) * uv[0];
            final float outY =
                    (float) h.grectfGetY.invokeExact(rect) + (float) h.grectfGetHeight.invokeExact(rect) * uv[1];
            final Object result = dstVec != null ? dstVec : (Object) h.vec2CtorNoArgs.invokeExact();
            h.vec2SetX.invokeExact(result, outX);
            h.vec2SetY.invokeExact(result, outY);
            return result;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    private int gridTransformIsInside(final Object transform, final Object ptVec, final boolean isDst) {
        if (!isOperational() || transform == null || ptVec == null) {
            return FALLBACK_INT_RESULT;
        }
        gridIsInsideCalls.increment();
        try {
            final Object grid = isDst
                    ? (Object) h.gridTransformGetDstGrid.invokeExact(transform)
                    : (Object) h.gridTransformGetSrcGrid.invokeExact(transform);
            if (grid == null) {
                return FALLBACK_INT_RESULT;
            }
            final float x = (float) h.vec2GetX.invokeExact(ptVec);
            final float y = (float) h.vec2GetY.invokeExact(ptVec);
            final float[] scratch = FLOAT2_SCRATCH.get();
            return (float[]) h.icGridGet01.invokeExact(grid, x, y, scratch) != null ? 1 : 0;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return FALLBACK_INT_RESULT;
        }
    }

    private float[] createPointsOnBezier(final Object bezierGrid, final int col, final int row) {
        if (!isOperational() || bezierGrid == null || col <= 1 || row <= 1) {
            return null;
        }
        bezierPointsCalls.increment();
        try {
            final int bCol = (int) h.bezierGridGetBezierCol.invokeExact(bezierGrid);
            final int bRow = (int) h.bezierGridGetBezierRow.invokeExact(bezierGrid);
            if (bCol <= 0 || bRow <= 0) {
                return null;
            }
            final Object[][] ptRef = (Object[][]) h.bezierGridGetBezierPtRef.invokeExact(bezierGrid);
            if (ptRef == null || ptRef.length <= bCol) {
                return null;
            }
            for (int px = 0; px <= bCol; px++) {
                if (ptRef[px] == null || ptRef[px].length <= bRow) {
                    return null;
                }
            }
            final float[] out = new float[COORD_STRIDE * row * col];
            for (int py = 0; py < bRow; py++) {
                for (int px = 0; px < bCol; px++) {
                    if (!fillBezierPatchPoints(ptRef, bCol, bRow, px, py, col, row, out)) {
                        return null;
                    }
                }
            }
            return out;
        } catch (final Throwable failure) {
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
        final Object nwA = (Object) h.bezierPtGetAnchor.invokeExact(nw);
        final Object nwCe = (Object) h.bezierPtGetCe.invokeExact(nw);
        final Object nwCs = (Object) h.bezierPtGetCs.invokeExact(nw);
        final Object neA = (Object) h.bezierPtGetAnchor.invokeExact(ne);
        final Object neCw = (Object) h.bezierPtGetCw.invokeExact(ne);
        final Object neCs = (Object) h.bezierPtGetCs.invokeExact(ne);
        final Object swA = (Object) h.bezierPtGetAnchor.invokeExact(sw);
        final Object swCe = (Object) h.bezierPtGetCe.invokeExact(sw);
        final Object swCn = (Object) h.bezierPtGetCn.invokeExact(sw);
        final Object seA = (Object) h.bezierPtGetAnchor.invokeExact(se);
        final Object seCw = (Object) h.bezierPtGetCw.invokeExact(se);
        final Object seCn = (Object) h.bezierPtGetCn.invokeExact(se);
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

        final float nwX = (float) h.vec2GetX.invokeExact(nwA), nwY = (float) h.vec2GetY.invokeExact(nwA);
        final float nwCeX = (float) h.vec2GetX.invokeExact(nwCe), nwCeY = (float) h.vec2GetY.invokeExact(nwCe);
        final float nwCsX = (float) h.vec2GetX.invokeExact(nwCs), nwCsY = (float) h.vec2GetY.invokeExact(nwCs);
        final float neX = (float) h.vec2GetX.invokeExact(neA), neY = (float) h.vec2GetY.invokeExact(neA);
        final float neCwX = (float) h.vec2GetX.invokeExact(neCw), neCwY = (float) h.vec2GetY.invokeExact(neCw);
        final float neCsX = (float) h.vec2GetX.invokeExact(neCs), neCsY = (float) h.vec2GetY.invokeExact(neCs);
        final float swX = (float) h.vec2GetX.invokeExact(swA), swY = (float) h.vec2GetY.invokeExact(swA);
        final float swCeX = (float) h.vec2GetX.invokeExact(swCe), swCeY = (float) h.vec2GetY.invokeExact(swCe);
        final float swCnX = (float) h.vec2GetX.invokeExact(swCn), swCnY = (float) h.vec2GetY.invokeExact(swCn);
        final float seX = (float) h.vec2GetX.invokeExact(seA), seY = (float) h.vec2GetY.invokeExact(seA);
        final float seCwX = (float) h.vec2GetX.invokeExact(seCw), seCwY = (float) h.vec2GetY.invokeExact(seCw);
        final float seCnX = (float) h.vec2GetX.invokeExact(seCn), seCnY = (float) h.vec2GetY.invokeExact(seCn);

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
                h.bezierOffsetPow,
                h.bezierMinDiv,
                h.bezierMaxDiv);
        final int divX = packedDiv >>> DIV_X_SHIFT;
        final int divY = packedDiv & DIV_Y_MASK;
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
                WarpDeformMath.evaluatePatchLatticePoint(
                        lattice, divX, divY, lu, lv, out, (iy * col + ix) * COORD_STRIDE);
            }
        }
        return true;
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

    record Handles(
            Class<?> warpFormClass,
            Class<?> warpDeformerClass,
            Class<?> simpleGridClass,
            Class<?> rectangleGridClass,
            int bezierOffsetPow,
            int bezierMinDiv,
            int bezierMaxDiv,
            MethodHandle formGetGridTestImpl,
            MethodHandle formGetPositions,
            MethodHandle legacySimpleGridGet01,
            MethodHandle debugFlagGetter,
            MethodHandle warpDeformerGetSource,
            MethodHandle warpDeformerGetCalculatedForm,
            MethodHandle warpSourceIsQuadTransform,
            MethodHandle warpSourceGetCol,
            MethodHandle warpSourceGetRow,
            MethodHandle simpleGridGetCol,
            MethodHandle simpleGridGetRow,
            MethodHandle simpleGridGetPoints,
            MethodHandle simpleGridGetBoundsRect,
            MethodHandle gridTransformGetSrcGrid,
            MethodHandle gridTransformGetDstGrid,
            MethodHandle icGridGet01,
            MethodHandle rectangleGridGetRect,
            MethodHandle grectfGetX,
            MethodHandle grectfGetY,
            MethodHandle grectfGetWidth,
            MethodHandle grectfGetHeight,
            MethodHandle grectfContains,
            MethodHandle vec2CtorNoArgs,
            MethodHandle vec2GetX,
            MethodHandle vec2GetY,
            MethodHandle vec2SetX,
            MethodHandle vec2SetY,
            MethodHandle bezierGridGetBezierCol,
            MethodHandle bezierGridGetBezierRow,
            MethodHandle bezierGridGetBezierPtRef,
            MethodHandle bezierPtGetAnchor,
            MethodHandle bezierPtGetCn,
            MethodHandle bezierPtGetCs,
            MethodHandle bezierPtGetCw,
            MethodHandle bezierPtGetCe) {}
}
