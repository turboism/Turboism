package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Native-backed {@link TemporaryDeformContext.WarpDeformerTarget} wrapping one selected
 * {@code CWarpDeformer} for conversion and Bezier grid edits.
 */
final class NativeWarpDeformerTargetAdapter
        implements TemporaryDeformContext.WarpDeformerTarget, NativeTemporaryDeformTarget {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_CANVAS_POS_METHOD = hostSymbol("canvasPosMethod");

    private static final String HOST_EDITABLE_FORM = hostSymbol("editableForm");
    private static final String HOST_MOVE_CANVAS_METHOD = hostSymbol("moveCanvasMethod");
    private static final String WARP_BEZIER_EXTENSION_CLASS =
            "com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension";
    private static final String BEZIER_GRID_CLASS = "com.live2d.cubism.doc.model.deformer.warp.bezier.CBezierGrid";
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    /** Host version counter that invalidates the cached Bezier controller grid after an edit. */
    private static final String SET_UPDATED_FLAG_METHOD = "setUpdatedFlag";

    private static final String LOG_COMPONENT = "temporary-deform";

    private static final int STRIDE_2D = 2;
    private static final float FULL_WEIGHT = 1.0F;
    private static final int DEFAULT_FORM_HASH = 0;

    private final Object deformer;
    private final Object source;
    private final Object model;
    private final DeformerId deformerId;
    private final int editLevel;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;
    private final String bezierCacheKeyClassName;

    private Object actionContext;
    private List<Point2> strokeConversionBaseline;
    private Object cachedBezierGrid;
    private int bezierCols;
    private int bezierRows;
    private List<BezierPtBaseline> strokeBezierBaseline;

    NativeWarpDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final String bezierCacheKeyClassName)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, new HostClassCache(hostLoader), bezierCacheKeyClassName);
    }

    NativeWarpDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final String bezierCacheKeyClassName)
            throws ReflectiveOperationException {
        this(
                deformer,
                model,
                editLevel,
                hostLoader,
                classes,
                TemporaryDeformHostBindings.forLoader(hostLoader),
                bezierCacheKeyClassName);
    }

    NativeWarpDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final TemporaryDeformHostBindings bindings,
            final String bezierCacheKeyClassName)
            throws ReflectiveOperationException {
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.bezierCacheKeyClassName = Objects.requireNonNull(bezierCacheKeyClassName, "bezierCacheKeyClassName");
        this.source = bindings.invoke0("warpDeformer", "warpDeformerGetSource", deformer, "getSource");
        final Object rawId = bindings.invoke0("deformerSource", "deformerSourceGetId", this.source, "getId");
        this.deformerId = new DeformerId(String.valueOf(rawId));
    }

    Object deformer() {
        return deformer;
    }

    @Override
    public Object source() {
        return source;
    }

    /** Binds the active stroke action context used to resolve the editable keyform. */
    @Override
    public void setActionContext(final Object actionContext) {
        this.actionContext = actionContext;
    }

    @Override
    public TemporaryDeformContext.DeformTarget asSdkTarget() {
        return this;
    }

    @Override
    public DeformerId id() {
        return deformerId;
    }

    @Override
    public int editLevel() {
        return editLevel;
    }

    /** Captures canvas and local control-point baselines before a drag stroke begins. */
    @Override
    public void snapshotStrokeBaseline() {
        try {
            strokeConversionBaseline = captureConversionCanvasPoints();
            cachedBezierGrid = resolveBezierGrid();
            if (cachedBezierGrid != null) {
                captureBezierBaseline(cachedBezierGrid);
            } else {
                strokeBezierBaseline = null;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed to snapshot warp baseline: " + failure.getClass().getSimpleName());
        }
    }

    /** Clears transient per-stroke baselines after pointer release. */
    @Override
    public void clearStrokeBaseline() {
        strokeConversionBaseline = null;
        strokeBezierBaseline = null;
    }

    @Override
    public TemporaryDeformContext.GridLayer conversionGrid() {
        try {
            final int colSubdiv =
                    bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetCol", source, "getCol");
            final int rowSubdiv =
                    bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetRow", source, "getRow");
            final int cols = Math.max(1, colSubdiv + 1);
            final int rows = Math.max(1, rowSubdiv + 1);
            final List<Point2> points = captureConversionCanvasPoints();
            if (points.size() != rows * cols) {
                throw new IllegalStateException("conversion point count mismatch");
            }
            return new TemporaryDeformContext.GridLayer(rows, cols, points);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read conversion grid", failure);
        }
    }

    @Override
    public Optional<TemporaryDeformContext.GridLayer> bezierGrid() {
        try {
            final Object grid = cachedBezierGrid != null ? cachedBezierGrid : resolveBezierGrid();
            if (grid == null) {
                return Optional.empty();
            }
            cachedBezierGrid = grid;
            final Object[][] refs =
                    (Object[][]) bindings.invoke0("bezierGrid", "bezierGridGetBezierPtRef", grid, "getBezierPtRef");
            if (refs == null || refs.length == 0 || refs[0] == null || refs[0].length == 0) {
                return Optional.empty();
            }
            final int cols = refs.length;
            final int rows = refs[0].length;
            final List<Point2> points = new ArrayList<>(cols * rows);
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    final Object pt = refs[c][r];
                    final Object anchor = bindings.invoke0("bezierPt", "bezierPtGetAnchor", pt, "getAnchor");
                    points.add(new Point2(bindings.readVecX(anchor), bindings.readVecY(anchor)));
                }
            }
            return Optional.of(new TemporaryDeformContext.GridLayer(rows, cols, points));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Bezier grid lookup failed safely: " + failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void applyConversionDeltas(final Map<Integer, Point2> deltaByPointIndex) {
        Objects.requireNonNull(deltaByPointIndex, "deltaByPointIndex");
        if (deltaByPointIndex.isEmpty()) {
            return;
        }
        try {
            final List<Point2> baseline =
                    strokeConversionBaseline != null ? strokeConversionBaseline : captureConversionCanvasPoints();
            final List<?> refs = resolveEditablePointRefExList();
            if (refs == null || refs.size() != baseline.size()) {
                return;
            }
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
            final MethodHandle boundMove = bindings.optionalVirtual(
                    "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
            Method fallbackMove = null;
            for (final Map.Entry<Integer, Point2> entry : deltaByPointIndex.entrySet()) {
                final int index = entry.getKey();
                if (index < 0 || index >= refs.size()) {
                    continue;
                }
                final Point2 base = baseline.get(index);
                final Point2 delta = entry.getValue();
                final Object ref = refs.get(index);
                final Object targetVec = bindings.newVec2(vecClass, base.x() + delta.x(), base.y() + delta.y());
                if (boundMove != null && bindings.isHostInstance("pointRefEx", ref)) {
                    try {
                        boundMove.invokeExact(ref, targetVec, FULL_WEIGHT);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        throw TemporaryDeformHostBindings.wrapThrowable(failure);
                    }
                } else {
                    if (fallbackMove == null) {
                        fallbackMove = ReflectAccess.publicMethod(
                                ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                    }
                    TemporaryDeformHostBindings.invokeMethod(fallbackMove, ref, targetVec, FULL_WEIGHT);
                }
            }
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply conversion deltas", failure);
        }
    }

    @Override
    public void applyBezierDeltas(final Map<Integer, Point2> deltaByAnchorIndex) {
        Objects.requireNonNull(deltaByAnchorIndex, "deltaByAnchorIndex");
        if (deltaByAnchorIndex.isEmpty()) {
            return;
        }
        try {
            final Object grid = cachedBezierGrid != null ? cachedBezierGrid : resolveBezierGrid();
            if (grid == null) {
                return;
            }
            if (strokeBezierBaseline == null) {
                captureBezierBaseline(grid);
            }
            final Object[][] refs =
                    (Object[][]) bindings.invoke0("bezierGrid", "bezierGridGetBezierPtRef", grid, "getBezierPtRef");
            if (refs == null || refs.length != bezierCols || refs[0].length != bezierRows) {
                return;
            }
            final int total = bezierCols * bezierRows;
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);

            boolean anyApplied = false;
            for (final Map.Entry<Integer, Point2> entry : deltaByAnchorIndex.entrySet()) {
                final int idx = entry.getKey();
                if (idx < 0 || idx >= total) {
                    continue;
                }
                final int r = idx / bezierCols;
                final int c = idx % bezierCols;
                final Object pt = refs[c][r];
                final BezierPtBaseline base = strokeBezierBaseline.get(idx);
                final Point2 delta = entry.getValue();
                final float dx = delta.x();
                final float dy = delta.y();

                setPointField(pt, "bezierPtSetAnchor", "setAnchor", vecClass, base.ax + dx, base.ay + dy);
                if (base.hasCn) {
                    setPointField(pt, "bezierPtSetCn", "setCn", vecClass, base.cnx + dx, base.cny + dy);
                }
                if (base.hasCs) {
                    setPointField(pt, "bezierPtSetCs", "setCs", vecClass, base.csx + dx, base.csy + dy);
                }
                if (base.hasCw) {
                    setPointField(pt, "bezierPtSetCw", "setCw", vecClass, base.cwx + dx, base.cwy + dy);
                }
                if (base.hasCe) {
                    setPointField(pt, "bezierPtSetCe", "setCe", vecClass, base.cex + dx, base.cey + dy);
                }
                anyApplied = true;
            }
            if (!anyApplied) {
                return;
            }
            bindings.invokeVoid0("bezierGrid", "bezierGridSetDirty", grid, "setDirty");
            bindings.invokeVoid0("bezierGrid", "bezierGridUpdate", grid, "update");

            final int convCols =
                    bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetCol", source, "getCol") + 1;
            final int convRows =
                    bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetRow", source, "getRow") + 1;
            final float[] projectedCanvas = createPointsOnBezier(grid, convCols, convRows);
            final List<?> convRefs = resolveEditablePointRefExList();
            if (convRefs != null && projectedCanvas != null && projectedCanvas.length >= convRefs.size() * STRIDE_2D) {
                final MethodHandle boundMove = bindings.optionalVirtual(
                        "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
                Method fallbackMove = null;
                for (int i = 0; i < convRefs.size(); i++) {
                    final Object ref = convRefs.get(i);
                    final Object canvasVec = bindings.newVec2(
                            vecClass, projectedCanvas[i * STRIDE_2D], projectedCanvas[i * STRIDE_2D + 1]);
                    if (boundMove != null && bindings.isHostInstance("pointRefEx", ref)) {
                        try {
                            boundMove.invokeExact(ref, canvasVec, FULL_WEIGHT);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            throw TemporaryDeformHostBindings.wrapThrowable(failure);
                        }
                    } else {
                        if (fallbackMove == null) {
                            fallbackMove = ReflectAccess.publicMethod(
                                    ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                        }
                        TemporaryDeformHostBindings.invokeMethod(fallbackMove, ref, canvasVec, FULL_WEIGHT);
                    }
                }
            }
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply bezier deltas", failure);
        }
    }

    private float[] createPointsOnBezier(final Object grid, final int convCols, final int convRows)
            throws ReflectiveOperationException {
        if (bindings.isHostInstance("bezierGrid", grid)) {
            final MethodHandle mh = bindings.optionalVirtual(
                    "bezierGridCreatePointsOnBezier", TemporaryDeformHostBindings.MT_OBJ_INT_INT_TO_OBJ);
            if (mh != null) {
                try {
                    return (float[]) mh.invokeExact(grid, convCols, convRows);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        return (float[]) TemporaryDeformHostBindings.invokePublic(
                grid, "createPointsOnBezier", new Class<?>[] {int.class, int.class}, convCols, convRows);
    }

    private List<Point2> captureConversionCanvasPoints() throws ReflectiveOperationException {
        final List<?> refs = resolveEditablePointRefExList();
        if (refs == null) {
            return List.of();
        }
        final List<Point2> result = new ArrayList<>(refs.size());
        final MethodHandle boundPos =
                bindings.optionalVirtual("pointRefGetPosition", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
        Method fallbackPos = null;
        for (final Object ref : refs) {
            final Object vec;
            if (boundPos != null && bindings.isHostInstance("pointRefEx", ref)) {
                vec = TemporaryDeformHostBindings.invokeHandle(boundPos, ref);
            } else {
                if (fallbackPos == null) {
                    fallbackPos = ReflectAccess.publicMethod(ref.getClass(), HOST_CANVAS_POS_METHOD);
                }
                vec = TemporaryDeformHostBindings.invokeMethod(fallbackPos, ref);
            }
            result.add(new Point2(bindings.readVecX(vec), bindings.readVecY(vec)));
        }
        return result;
    }

    private void captureBezierBaseline(final Object grid) throws ReflectiveOperationException {
        final Object[][] refs =
                (Object[][]) bindings.invoke0("bezierGrid", "bezierGridGetBezierPtRef", grid, "getBezierPtRef");
        if (refs == null || refs.length == 0 || refs[0] == null || refs[0].length == 0) {
            bezierCols = 0;
            bezierRows = 0;
            strokeBezierBaseline = List.of();
            return;
        }
        bezierCols = refs.length;
        bezierRows = refs[0].length;
        final int total = bezierCols * bezierRows;
        final List<BezierPtBaseline> baselines = new ArrayList<>(total);
        for (int r = 0; r < bezierRows; r++) {
            for (int c = 0; c < bezierCols; c++) {
                final Object pt = refs[c][r];
                final Object anchor = bindings.invoke0("bezierPt", "bezierPtGetAnchor", pt, "getAnchor");
                final Object cn = bindings.invoke0("bezierPt", "bezierPtGetCn", pt, "getCn");
                final Object cs = bindings.invoke0("bezierPt", "bezierPtGetCs", pt, "getCs");
                final Object cw = bindings.invoke0("bezierPt", "bezierPtGetCw", pt, "getCw");
                final Object ce = bindings.invoke0("bezierPt", "bezierPtGetCe", pt, "getCe");
                baselines.add(new BezierPtBaseline(
                        bindings.readVecX(anchor),
                        bindings.readVecY(anchor),
                        cn != null,
                        cn != null ? bindings.readVecX(cn) : 0.0F,
                        cn != null ? bindings.readVecY(cn) : 0.0F,
                        cs != null,
                        cs != null ? bindings.readVecX(cs) : 0.0F,
                        cs != null ? bindings.readVecY(cs) : 0.0F,
                        cw != null,
                        cw != null ? bindings.readVecX(cw) : 0.0F,
                        cw != null ? bindings.readVecY(cw) : 0.0F,
                        ce != null,
                        ce != null ? bindings.readVecX(ce) : 0.0F,
                        ce != null ? bindings.readVecY(ce) : 0.0F));
            }
        }
        strokeBezierBaseline = baselines;
    }

    private Object resolveBezierGrid() throws ReflectiveOperationException {
        final Object cache = ensureBezierControllerCache();
        if (cache == null) {
            return null;
        }
        if (bindings.isHostInstance("bezierCache", cache)) {
            final MethodHandle mh =
                    bindings.optionalVirtual("bezierCacheGetGrid", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
            if (mh != null) {
                return TemporaryDeformHostBindings.invokeHandle(mh, cache);
            }
        }
        final Method getter =
                TemporaryDeformHostBindings.findDeclaredZeroArgByReturnTypeName(cache.getClass(), BEZIER_GRID_CLASS);
        return getter != null ? TemporaryDeformHostBindings.invokeMethod(getter, cache) : null;
    }

    private Object ensureBezierControllerCache() throws ReflectiveOperationException {
        if (bindings.isHostInstance("warpDeformer", deformer)) {
            final MethodHandle indexedGetter = bindings.optionalVirtual(
                    "warpDeformerGetBezierControllerCache", TemporaryDeformHostBindings.MT_OBJ_INT_TO_OBJ);
            if (indexedGetter != null) {
                try {
                    final Object indexed = indexedGetter.invokeExact(deformer, editLevel);
                    if (indexed != null) {
                        return indexed;
                    }
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        } else {
            final Method indexedGetter =
                    ReflectAccess.optionalPublicMethod(deformer.getClass(), "getBezierControllerCache", int.class);
            if (indexedGetter != null) {
                final Object indexed = TemporaryDeformHostBindings.invokeMethod(indexedGetter, deformer, editLevel);
                if (indexed != null) {
                    return indexed;
                }
            }
        }
        final List<?> caches = (List<?>) bindings.invoke0(
                "warpDeformer",
                "warpDeformerGetBezierControllerCacheForEditor",
                deformer,
                "getBezierControllerCache_forEditor");
        if (caches != null) {
            for (final Object cache : caches) {
                if (cache != null) {
                    return cache;
                }
            }
        }
        final Object extension = findBezierExtension();
        if (extension == null) {
            return null;
        }
        if (bindings.isHostInstance("warpBezierExtension", extension)) {
            final MethodHandle setup = bindings.optionalVirtual(
                    "warpBezierExtSetupBezier", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_OBJ);
            if (setup != null) {
                final Object cacheKey = buildBezierCacheKey(extension);
                final Object created =
                        TemporaryDeformHostBindings.invokeHandle(setup, extension, deformer, null, cacheKey);
                if (created != null) {
                    setBezierControllerCache(created);
                }
                return created;
            }
        }
        final Method setup3 =
                TemporaryDeformHostBindings.findPublicMethodByNameAndArity(extension.getClass(), "setupBezier", 3);
        if (setup3 != null) {
            final Object cacheKey = buildBezierCacheKey(extension);
            final Object created =
                    TemporaryDeformHostBindings.invokeMethod(setup3, extension, deformer, null, cacheKey);
            if (created != null) {
                setBezierControllerCache(created);
            }
            return created;
        }
        final Method setup2 =
                TemporaryDeformHostBindings.findPublicMethodByNameAndArity(extension.getClass(), "setupBezier", 2);
        if (setup2 != null) {
            return TemporaryDeformHostBindings.invokeMethod(setup2, extension, deformer, null);
        }
        return null;
    }

    private void setBezierControllerCache(final Object created) throws ReflectiveOperationException {
        if (bindings.isHostInstance("warpDeformer", deformer)) {
            final MethodHandle setter = bindings.optionalVirtual(
                    "warpDeformerSetBezierControllerCache", TemporaryDeformHostBindings.MT_OBJ_INT_OBJ_TO_VOID);
            if (setter != null) {
                try {
                    setter.invokeExact(deformer, editLevel, created);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        final Method cacheSetter = ReflectAccess.optionalPublicMethod(
                deformer.getClass(), "setBezierControllerCache", int.class, created.getClass());
        if (cacheSetter != null) {
            TemporaryDeformHostBindings.invokeMethod(cacheSetter, deformer, editLevel, created);
        }
    }

    private Object buildBezierCacheKey(final Object extension) throws ReflectiveOperationException {
        final int bCol = bindings.invokeInt0("warpBezierExtension", "warpBezierExtGetCol", extension, "getBezierCol");
        final int bRow = bindings.invokeInt0("warpBezierExtension", "warpBezierExtGetRow", extension, "getBezierRow");
        final int col = bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetCol", source, "getCol");
        final int row = bindings.invokeInt0("warpDeformerSource", "warpDeformerSourceGetRow", source, "getRow");
        final int version =
                bindings.invokeInt0("deformerSource", "deformerSourceGetUpdateVersion", source, "getUpdateVersion");
        final MethodHandle keyCtor =
                bindings.optionalConstruct("bezierCacheKeyCtor", TemporaryDeformHostBindings.MT_CTOR_6_INT);
        if (keyCtor != null) {
            try {
                return keyCtor.invokeExact(bCol, bRow, col, row, DEFAULT_FORM_HASH, version);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
        }
        final Class<?> keyClass = classes.load(bezierCacheKeyClassName);
        return TemporaryDeformHostBindings.constructPublic(
                keyClass,
                new Class<?>[] {int.class, int.class, int.class, int.class, int.class, int.class},
                bCol,
                bRow,
                col,
                row,
                DEFAULT_FORM_HASH,
                version);
    }

    private Object findBezierExtension() throws ReflectiveOperationException {
        final List<?> extensions = (List<?>)
                bindings.invoke0("controllableSource", "controllableSourceGetExtensions", source, "getExtensions");
        if (extensions == null) {
            return null;
        }
        Object fallback = null;
        for (final Object ext : extensions) {
            if (ext != null && WARP_BEZIER_EXTENSION_CLASS.equals(ext.getClass().getName())) {
                if (fallback == null) {
                    fallback = ext;
                }
                if (bindings.isHostInstance("warpBezierExtension", ext)) {
                    final MethodHandle mh = bindings.optionalVirtual(
                            "warpBezierExtGetEditLevel", TemporaryDeformHostBindings.MT_OBJ_TO_INT);
                    if (mh != null) {
                        final int extLevel;
                        try {
                            extLevel = (int) mh.invokeExact(ext);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            throw TemporaryDeformHostBindings.wrapThrowable(failure);
                        }
                        if (extLevel == editLevel) {
                            return ext;
                        }
                        continue;
                    }
                }
                final Method getEditLevel = ReflectAccess.optionalPublicMethod(ext.getClass(), "getEditLevel");
                if (getEditLevel == null) {
                    return ext;
                }
                final int extLevel = ((Number) TemporaryDeformHostBindings.invokeMethod(getEditLevel, ext)).intValue();
                if (extLevel == editLevel) {
                    return ext;
                }
            }
        }
        return fallback;
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        if (actionContext != null) {
            final Object guid = readSourceGuid();
            if (guid != null) {
                final Object editableForm = resolveEditableForm(guid);
                if (editableForm != null) {
                    final List<?> editableRefs = readFormPointRefs(editableForm);
                    if (editableRefs != null) {
                        return editableRefs;
                    }
                }
            }
        }
        return (List<?>) bindings.invoke0("warpDeformer", "warpDeformerGetAllPointRefEx", deformer, "getAllPointRefEx");
    }

    private Object readSourceGuid() throws ReflectiveOperationException {
        if (bindings.isHostInstance("controllableSource", source)) {
            final MethodHandle mh =
                    bindings.optionalVirtual("controllableSourceGetGuid", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
            if (mh != null) {
                return TemporaryDeformHostBindings.invokeHandle(mh, source);
            }
        }
        final Method getGuid = ReflectAccess.optionalPublicMethod(source.getClass(), "getGuid");
        return getGuid != null ? TemporaryDeformHostBindings.invokeMethod(getGuid, source) : null;
    }

    private Object resolveEditableForm(final Object guid) throws ReflectiveOperationException {
        if (bindings.isHostInstance("actionManagerBase", actionContext)) {
            final MethodHandle mh = bindings.optionalVirtual(
                    "actionManagerBaseResolveForm", TemporaryDeformHostBindings.MT_OBJ_OBJ_BOOL_TO_OBJ);
            if (mh != null) {
                try {
                    return mh.invokeExact(actionContext, guid, false);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw TemporaryDeformHostBindings.wrapThrowable(failure);
                }
            }
        }
        final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS, false);
        if (guidClass.isEmpty()) {
            return null;
        }
        final Method editableFormMethod = ReflectAccess.optionalPublicMethod(
                actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
        return editableFormMethod != null
                ? TemporaryDeformHostBindings.invokeMethod(editableFormMethod, actionContext, guid, false)
                : null;
    }

    private List<?> readFormPointRefs(final Object editableForm) throws ReflectiveOperationException {
        if (bindings.isHostInstance("warpDeformerForm", editableForm)) {
            final MethodHandle mh = bindings.optionalVirtual(
                    "warpDeformerFormGetAllPointRefEx", TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_OBJ);
            if (mh != null) {
                return (List<?>) TemporaryDeformHostBindings.invokeHandle(mh, editableForm, model);
            }
        }
        final Method allPointRefEx =
                ReflectAccess.optionalPublicMethod(editableForm.getClass(), "getAllPointRefEx", model.getClass());
        return allPointRefEx != null
                ? (List<?>) TemporaryDeformHostBindings.invokeMethod(allPointRefEx, editableForm, model)
                : null;
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Method update = ReflectAccess.optionalPublicMethod(model.getClass(), "update");
        if (update != null) {
            TemporaryDeformHostBindings.invokeMethod(update, model);
        }
    }

    /**
     * Marks the edited Warp source after a stroke write.
     *
     * <p>The modeling view caches the Bezier controller grid per edit level. It rebuilds that
     * grid from the stored positions only when the source update version, the parameter
     * version, or the grid dimensions change. Native edits publish the source version through
     * {@code ACDeformerSource.setUpdatedFlag}; without it the green anchor overlay keeps the
     * pre-stroke lattice while the gray mesh grid already moved.</p>
     */
    private void notifySourceUpdated() {
        try {
            bindings.invokeVoid0("deformerSource", "deformerSourceSetUpdatedFlag", source, SET_UPDATED_FLAG_METHOD);
        } catch (ReflectiveOperationException failure) {
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Warp source update flag failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private void setPointField(
            final Object bezierPt,
            final String bindingId,
            final String setterName,
            final Class<?> vecClass,
            final float x,
            final float y)
            throws ReflectiveOperationException {
        final Object vec = bindings.newVec2(vecClass, x, y);
        bindings.invokeVoidObj("bezierPt", bindingId, bezierPt, setterName, vecClass, vec);
    }

    private record BezierPtBaseline(
            float ax,
            float ay,
            boolean hasCn,
            float cnx,
            float cny,
            boolean hasCs,
            float csx,
            float csy,
            boolean hasCw,
            float cwx,
            float cwy,
            boolean hasCe,
            float cex,
            float cey) {}
}
