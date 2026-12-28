package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostBindings.*;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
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

    private static final String WARP_BEZIER_EXTENSION_CLASS =
            "com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension";
    private static final String LOG_COMPONENT = "temporary-deform";

    private static final MethodType MT_SETUP_BEZIER_3 =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class, Object.class);
    private static final MethodType MT_SETUP_BEZIER_2 =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class);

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
        this(
                deformer,
                model,
                editLevel,
                hostLoader,
                new HostClassCache(hostLoader),
                TemporaryDeformHostBindings.forLoader(hostLoader),
                bezierCacheKeyClassName);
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
        this.source = invoke1(bindings.virtual(deformer.getClass(), "warpDeformerGetSource", MT_OBJ_TO_OBJ), deformer);
        final Object rawId = invoke1(
                bindings.virtual(this.source.getClass(), "controllableSourceGetId", MT_OBJ_TO_OBJ), this.source);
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
                    invokeInt1(bindings.virtual(source.getClass(), "warpSourceGetCol", MT_OBJ_TO_INT), source);
            final int rowSubdiv =
                    invokeInt1(bindings.virtual(source.getClass(), "warpSourceGetRow", MT_OBJ_TO_INT), source);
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
                    (Object[][]) invoke1(bindings.virtual(grid.getClass(), "bezierGridGetPtRef", MT_OBJ_TO_OBJ), grid);
            if (refs == null || refs.length == 0 || refs[0] == null || refs[0].length == 0) {
                return Optional.empty();
            }
            final int cols = refs.length;
            final int rows = refs[0].length;
            final List<Point2> points = new ArrayList<>(cols * rows);
            MethodHandle getAnchor = null;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    final Object pt = refs[c][r];
                    if (getAnchor == null) {
                        getAnchor = bindings.virtual(pt.getClass(), "bezierPtGetAnchor", MT_OBJ_TO_OBJ);
                    }
                    final Object anchor = invoke1(getAnchor, pt);
                    points.add(new Point2(readVecX(anchor), readVecY(anchor)));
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
            final MethodHandle vecCtor = bindings.construct("vec2CtorFloats", MT_FLOAT2_TO_OBJ);
            MethodHandle moveCanvasMethod = null;
            for (final Map.Entry<Integer, Point2> entry : deltaByPointIndex.entrySet()) {
                final int index = entry.getKey();
                if (index < 0 || index >= refs.size()) {
                    continue;
                }
                final Point2 base = baseline.get(index);
                final Point2 delta = entry.getValue();
                final Object ref = refs.get(index);
                if (moveCanvasMethod == null) {
                    moveCanvasMethod = bindings.virtual(ref.getClass(), "pointRefMoveCanvas", MT_OBJ_OBJ_FLOAT_TO_VOID);
                }
                final Object targetVec = invokeFloat2(vecCtor, base.x() + delta.x(), base.y() + delta.y());
                invokeObjObjFloat(moveCanvasMethod, ref, targetVec, FULL_WEIGHT);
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
            final Class<?> gridClass = grid.getClass();
            final Object[][] refs =
                    (Object[][]) invoke1(bindings.virtual(gridClass, "bezierGridGetPtRef", MT_OBJ_TO_OBJ), grid);
            if (refs == null || refs.length != bezierCols || refs[0].length != bezierRows) {
                return;
            }
            final int total = bezierCols * bezierRows;
            final MethodHandle vecCtor = bindings.construct("vec2CtorFloats", MT_FLOAT2_TO_OBJ);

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

                setPointField(pt, "bezierPtSetAnchor", vecCtor, base.ax + dx, base.ay + dy);
                if (base.hasCn) {
                    setPointField(pt, "bezierPtSetCn", vecCtor, base.cnx + dx, base.cny + dy);
                }
                if (base.hasCs) {
                    setPointField(pt, "bezierPtSetCs", vecCtor, base.csx + dx, base.csy + dy);
                }
                if (base.hasCw) {
                    setPointField(pt, "bezierPtSetCw", vecCtor, base.cwx + dx, base.cwy + dy);
                }
                if (base.hasCe) {
                    setPointField(pt, "bezierPtSetCe", vecCtor, base.cex + dx, base.cey + dy);
                }
                anyApplied = true;
            }
            if (!anyApplied) {
                return;
            }
            invokeVoid1(bindings.virtual(gridClass, "bezierGridSetDirty", MT_OBJ_TO_VOID), grid);
            invokeVoid1(bindings.virtual(gridClass, "bezierGridUpdate", MT_OBJ_TO_VOID), grid);

            final int convCols =
                    invokeInt1(bindings.virtual(source.getClass(), "warpSourceGetCol", MT_OBJ_TO_INT), source) + 1;
            final int convRows =
                    invokeInt1(bindings.virtual(source.getClass(), "warpSourceGetRow", MT_OBJ_TO_INT), source) + 1;
            final float[] projectedCanvas = (float[]) invoke(
                    bindings.virtual(gridClass, "bezierGridCreatePoints", MT_OBJ_INT_INT_TO_OBJ),
                    grid,
                    convCols,
                    convRows);
            final List<?> convRefs = resolveEditablePointRefExList();
            if (convRefs != null && projectedCanvas != null && projectedCanvas.length >= convRefs.size() * STRIDE_2D) {
                MethodHandle moveCanvasMethod = null;
                for (int i = 0; i < convRefs.size(); i++) {
                    final Object ref = convRefs.get(i);
                    if (moveCanvasMethod == null) {
                        moveCanvasMethod =
                                bindings.virtual(ref.getClass(), "pointRefMoveCanvas", MT_OBJ_OBJ_FLOAT_TO_VOID);
                    }
                    final Object canvasVec =
                            invokeFloat2(vecCtor, projectedCanvas[i * STRIDE_2D], projectedCanvas[i * STRIDE_2D + 1]);
                    invokeObjObjFloat(moveCanvasMethod, ref, canvasVec, FULL_WEIGHT);
                }
            }
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply bezier deltas", failure);
        }
    }

    private List<Point2> captureConversionCanvasPoints() throws ReflectiveOperationException {
        final List<?> refs = resolveEditablePointRefExList();
        if (refs == null) {
            return List.of();
        }
        final List<Point2> result = new ArrayList<>(refs.size());
        MethodHandle canvasPosMethod = null;
        for (final Object ref : refs) {
            if (canvasPosMethod == null) {
                canvasPosMethod = bindings.virtual(ref.getClass(), "pointRefCanvasPos", MT_OBJ_TO_OBJ);
            }
            final Object vec = invoke1(canvasPosMethod, ref);
            result.add(new Point2(readVecX(vec), readVecY(vec)));
        }
        return result;
    }

    private void captureBezierBaseline(final Object grid) throws ReflectiveOperationException {
        final Object[][] refs =
                (Object[][]) invoke1(bindings.virtual(grid.getClass(), "bezierGridGetPtRef", MT_OBJ_TO_OBJ), grid);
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
        MethodHandle getAnchor = null;
        MethodHandle getCn = null;
        MethodHandle getCs = null;
        MethodHandle getCw = null;
        MethodHandle getCe = null;
        for (int r = 0; r < bezierRows; r++) {
            for (int c = 0; c < bezierCols; c++) {
                final Object pt = refs[c][r];
                if (getAnchor == null) {
                    final Class<?> ptClass = pt.getClass();
                    getAnchor = bindings.virtual(ptClass, "bezierPtGetAnchor", MT_OBJ_TO_OBJ);
                    getCn = bindings.virtual(ptClass, "bezierPtGetCn", MT_OBJ_TO_OBJ);
                    getCs = bindings.virtual(ptClass, "bezierPtGetCs", MT_OBJ_TO_OBJ);
                    getCw = bindings.virtual(ptClass, "bezierPtGetCw", MT_OBJ_TO_OBJ);
                    getCe = bindings.virtual(ptClass, "bezierPtGetCe", MT_OBJ_TO_OBJ);
                }
                final Object anchor = invoke1(getAnchor, pt);
                final Object cn = invoke1(getCn, pt);
                final Object cs = invoke1(getCs, pt);
                final Object cw = invoke1(getCw, pt);
                final Object ce = invoke1(getCe, pt);
                baselines.add(new BezierPtBaseline(
                        readVecX(anchor),
                        readVecY(anchor),
                        cn != null,
                        cn != null ? readVecX(cn) : 0.0F,
                        cn != null ? readVecY(cn) : 0.0F,
                        cs != null,
                        cs != null ? readVecX(cs) : 0.0F,
                        cs != null ? readVecY(cs) : 0.0F,
                        cw != null,
                        cw != null ? readVecX(cw) : 0.0F,
                        cw != null ? readVecY(cw) : 0.0F,
                        ce != null,
                        ce != null ? readVecX(ce) : 0.0F,
                        ce != null ? readVecY(ce) : 0.0F));
            }
        }
        strokeBezierBaseline = baselines;
    }

    private Object resolveBezierGrid() throws ReflectiveOperationException {
        final Object cache = ensureBezierControllerCache();
        if (cache == null) {
            return null;
        }
        final MethodHandle getter = bindings.optionalVirtual(cache.getClass(), "bezierCacheGetGrid", MT_OBJ_TO_OBJ);
        return getter != null ? invoke1(getter, cache) : null;
    }

    private Object ensureBezierControllerCache() throws ReflectiveOperationException {
        final Class<?> deformerClass = deformer.getClass();
        final MethodHandle indexedGetter =
                bindings.optionalVirtual(deformerClass, "warpDeformerGetBezierControllerCache", MT_OBJ_INT_TO_OBJ);
        if (indexedGetter != null) {
            final Object indexed = invokeObjIntRet(indexedGetter, deformer, editLevel);
            if (indexed != null) {
                return indexed;
            }
        }
        final List<?> caches = (List<?>) invoke1(
                bindings.virtual(deformerClass, "warpDeformerGetBezierControllerCacheForEditor", MT_OBJ_TO_OBJ),
                deformer);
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
        final MethodHandle setup3 =
                bindings.optionalVirtual(extension.getClass(), "bezierExtSetupBezier", MT_SETUP_BEZIER_3);
        if (setup3 != null) {
            final Object cacheKey = buildBezierCacheKey(extension);
            final Object created = invoke(setup3, extension, deformer, null, cacheKey);
            if (created != null) {
                final MethodHandle cacheSetter = bindings.optionalVirtual(
                        deformerClass, "warpDeformerSetBezierControllerCache", MT_OBJ_INT_OBJ_TO_VOID);
                if (cacheSetter != null) {
                    invoke(cacheSetter, deformer, editLevel, created);
                }
            }
            return created;
        }
        final MethodHandle setup2 = bindings.optionalStubMethod(extension.getClass(), "setupBezier", MT_SETUP_BEZIER_2);
        if (setup2 != null) {
            return invoke(setup2, extension, deformer, null);
        }
        return null;
    }

    private Object buildBezierCacheKey(final Object extension) throws ReflectiveOperationException {
        final Class<?> extClass = extension.getClass();
        final Class<?> sourceClass = source.getClass();
        final int bCol = invokeInt1(bindings.virtual(extClass, "bezierExtGetBezierCol", MT_OBJ_TO_INT), extension);
        final int bRow = invokeInt1(bindings.virtual(extClass, "bezierExtGetBezierRow", MT_OBJ_TO_INT), extension);
        final int col = invokeInt1(bindings.virtual(sourceClass, "warpSourceGetCol", MT_OBJ_TO_INT), source);
        final int row = invokeInt1(bindings.virtual(sourceClass, "warpSourceGetRow", MT_OBJ_TO_INT), source);
        final int version =
                invokeInt1(bindings.virtual(sourceClass, "deformerSourceGetUpdateVersion", MT_OBJ_TO_INT), source);
        final MethodHandle keyCtor = resolveBezierCacheKeyCtor();
        return invoke(keyCtor, bCol, bRow, col, row, DEFAULT_FORM_HASH, version);
    }

    private MethodHandle resolveBezierCacheKeyCtor() throws ReflectiveOperationException {
        try {
            return bindings.construct("bezierCacheKeyCtor", MT_INT6_TO_OBJ);
        } catch (HostHandles.HostMemberRefused refused) {
            final Class<?> keyClass = classes.load(bezierCacheKeyClassName);
            return bindings.construct(keyClass, "bezierCacheKeyCtor", MT_INT6_TO_OBJ);
        }
    }

    private Object findBezierExtension() throws ReflectiveOperationException {
        final List<?> extensions = (List<?>)
                invoke1(bindings.virtual(source.getClass(), "controllableSourceGetExtensions", MT_OBJ_TO_OBJ), source);
        if (extensions == null) {
            return null;
        }
        Object fallback = null;
        for (final Object ext : extensions) {
            if (ext != null && WARP_BEZIER_EXTENSION_CLASS.equals(ext.getClass().getName())) {
                if (fallback == null) {
                    fallback = ext;
                }
                final MethodHandle getEditLevel =
                        bindings.optionalVirtual(ext.getClass(), "bezierExtGetEditLevel", MT_OBJ_TO_INT);
                if (getEditLevel == null) {
                    return ext;
                }
                final int extLevel = invokeInt1(getEditLevel, ext);
                if (extLevel == editLevel) {
                    return ext;
                }
            }
        }
        return fallback;
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        if (actionContext != null) {
            final MethodHandle getGuid =
                    bindings.optionalVirtual(source.getClass(), "controllableSourceGetGuid", MT_OBJ_TO_OBJ);
            if (getGuid != null) {
                final Object guid = invoke1(getGuid, source);
                if (guid != null) {
                    final MethodHandle editableFormMethod = bindings.optionalVirtual(
                            actionContext.getClass(), "actionContextGetEditableForm", MT_OBJ_OBJ_BOOL_TO_OBJ);
                    if (editableFormMethod != null) {
                        final Object editableForm = invokeObjObjBool(editableFormMethod, actionContext, guid, false);
                        if (editableForm != null) {
                            final MethodHandle allPointRefEx = bindings.optionalVirtual(
                                    editableForm.getClass(), "warpFormGetAllPointRefEx", MT_OBJ_OBJ_TO_OBJ);
                            if (allPointRefEx != null) {
                                final List<?> editableRefs = (List<?>) invoke2(allPointRefEx, editableForm, model);
                                if (editableRefs != null) {
                                    return editableRefs;
                                }
                            }
                        }
                    }
                }
            }
        }
        return (List<?>)
                invoke1(bindings.virtual(deformer.getClass(), "warpDeformerGetAllPointRefEx", MT_OBJ_TO_OBJ), deformer);
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final MethodHandle update = bindings.optionalStubMethod(model.getClass(), "update", MT_OBJ_TO_VOID);
        if (update != null) {
            invokeVoid1(update, model);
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
            invokeVoid1(bindings.virtual(source.getClass(), "deformerSourceSetUpdatedFlag", MT_OBJ_TO_VOID), source);
        } catch (ReflectiveOperationException failure) {
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Warp source update flag failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private void setPointField(
            final Object bezierPt, final String bindingId, final MethodHandle vecCtor, final float x, final float y)
            throws ReflectiveOperationException {
        final Object vec = invokeFloat2(vecCtor, x, y);
        invokeVoid2(bindings.virtual(bezierPt.getClass(), bindingId, MT_OBJ_OBJ_TO_VOID), bezierPt, vec);
    }

    private float readVecX(final Object vec) throws ReflectiveOperationException {
        return invokeFloat1(bindings.virtual(vec.getClass(), "vec2GetX", MT_OBJ_TO_FLOAT), vec);
    }

    private float readVecY(final Object vec) throws ReflectiveOperationException {
        return invokeFloat1(bindings.virtual(vec.getClass(), "vec2GetY", MT_OBJ_TO_FLOAT), vec);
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
