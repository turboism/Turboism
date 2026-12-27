package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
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
    private static final String BEZIER_CACHE_KEY_CLASS_SYMBOL = "bezierCacheKeyClass";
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
    private final String editorVersion;

    private Object actionContext;
    private List<Point2> strokeConversionBaseline;
    private Object cachedBezierGrid;
    private int bezierCols;
    private int bezierRows;
    private List<BezierPtBaseline> strokeBezierBaseline;

    NativeWarpDeformerTargetAdapter(
            final Object deformer, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, new HostClassCache(hostLoader), null);
    }

    NativeWarpDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, classes, null);
    }

    NativeWarpDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final String editorVersion)
            throws ReflectiveOperationException {
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.editorVersion = editorVersion;
        this.source = ReflectHandles.invoke1(ReflectHandles.method(deformer.getClass(), "getSource"), deformer);
        final Object rawId =
                ReflectHandles.invoke1(ReflectHandles.method(this.source.getClass(), "getId"), this.source);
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
            final int colSubdiv = ((Number)
                            ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getCol"), source))
                    .intValue();
            final int rowSubdiv = ((Number)
                            ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getRow"), source))
                    .intValue();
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
                    (Object[][]) ReflectHandles.invoke1(ReflectHandles.method(grid.getClass(), "getBezierPtRef"), grid);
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
                        getAnchor = ReflectHandles.method(pt.getClass(), "getAnchor");
                    }
                    final Object anchor = ReflectHandles.invoke1(getAnchor, pt);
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
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
            final MethodHandle vecCtor = ReflectHandles.constructor(vecClass, float.class, float.class);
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
                    moveCanvasMethod =
                            ReflectHandles.method(ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                }
                final Object targetVec =
                        ReflectHandles.invokeFloat2(vecCtor, base.x() + delta.x(), base.y() + delta.y());
                ReflectHandles.invoke(moveCanvasMethod, ref, targetVec, FULL_WEIGHT);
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
                    (Object[][]) ReflectHandles.invoke1(ReflectHandles.method(gridClass, "getBezierPtRef"), grid);
            if (refs == null || refs.length != bezierCols || refs[0].length != bezierRows) {
                return;
            }
            final int total = bezierCols * bezierRows;
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
            final MethodHandle vecCtor = ReflectHandles.constructor(vecClass, float.class, float.class);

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

                setPointField(pt, "setAnchor", vecClass, vecCtor, base.ax + dx, base.ay + dy);
                if (base.hasCn) {
                    setPointField(pt, "setCn", vecClass, vecCtor, base.cnx + dx, base.cny + dy);
                }
                if (base.hasCs) {
                    setPointField(pt, "setCs", vecClass, vecCtor, base.csx + dx, base.csy + dy);
                }
                if (base.hasCw) {
                    setPointField(pt, "setCw", vecClass, vecCtor, base.cwx + dx, base.cwy + dy);
                }
                if (base.hasCe) {
                    setPointField(pt, "setCe", vecClass, vecCtor, base.cex + dx, base.cey + dy);
                }
                anyApplied = true;
            }
            if (!anyApplied) {
                return;
            }
            ReflectHandles.invoke1(ReflectHandles.method(gridClass, "setDirty"), grid);
            ReflectHandles.invoke1(ReflectHandles.method(gridClass, "update"), grid);

            final int convCols =
                    ((Number) ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getCol"), source))
                                    .intValue()
                            + 1;
            final int convRows =
                    ((Number) ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getRow"), source))
                                    .intValue()
                            + 1;
            final float[] projectedCanvas = (float[]) ReflectHandles.invoke(
                    ReflectHandles.method(gridClass, "createPointsOnBezier", int.class, int.class),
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
                                ReflectHandles.method(ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                    }
                    final Object canvasVec = ReflectHandles.invokeFloat2(
                            vecCtor, projectedCanvas[i * STRIDE_2D], projectedCanvas[i * STRIDE_2D + 1]);
                    ReflectHandles.invoke(moveCanvasMethod, ref, canvasVec, FULL_WEIGHT);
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
                canvasPosMethod = ReflectHandles.method(ref.getClass(), HOST_CANVAS_POS_METHOD);
            }
            final Object vec = ReflectHandles.invoke1(canvasPosMethod, ref);
            result.add(new Point2(readVecX(vec), readVecY(vec)));
        }
        return result;
    }

    private void captureBezierBaseline(final Object grid) throws ReflectiveOperationException {
        final Object[][] refs =
                (Object[][]) ReflectHandles.invoke1(ReflectHandles.method(grid.getClass(), "getBezierPtRef"), grid);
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
                    getAnchor = ReflectHandles.method(ptClass, "getAnchor");
                    getCn = ReflectHandles.method(ptClass, "getCn");
                    getCs = ReflectHandles.method(ptClass, "getCs");
                    getCw = ReflectHandles.method(ptClass, "getCw");
                    getCe = ReflectHandles.method(ptClass, "getCe");
                }
                final Object anchor = ReflectHandles.invoke1(getAnchor, pt);
                final Object cn = ReflectHandles.invoke1(getCn, pt);
                final Object cs = ReflectHandles.invoke1(getCs, pt);
                final Object cw = ReflectHandles.invoke1(getCw, pt);
                final Object ce = ReflectHandles.invoke1(getCe, pt);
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
        final Optional<MethodHandle> getter =
                ReflectHandles.declaredZeroArgByReturnTypeName(cache.getClass(), BEZIER_GRID_CLASS);
        return getter.isPresent() ? ReflectHandles.invoke1(getter.get(), cache) : null;
    }

    private Object ensureBezierControllerCache() throws ReflectiveOperationException {
        final Class<?> deformerClass = deformer.getClass();
        final Optional<MethodHandle> indexedGetter =
                ReflectHandles.optionalMethod(deformerClass, "getBezierControllerCache", int.class);
        if (indexedGetter.isPresent()) {
            final Object indexed = ReflectHandles.invoke(indexedGetter.get(), deformer, editLevel);
            if (indexed != null) {
                return indexed;
            }
        }
        final List<?> caches = (List<?>) ReflectHandles.invoke1(
                ReflectHandles.method(deformerClass, "getBezierControllerCache_forEditor"), deformer);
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
        final Optional<MethodHandle> setup3 =
                ReflectHandles.publicMethodByNameAndArity(extension.getClass(), "setupBezier", 3);
        if (setup3.isPresent()) {
            final Object cacheKey = buildBezierCacheKey(extension);
            final Object created = ReflectHandles.invoke(setup3.get(), extension, deformer, null, cacheKey);
            if (created != null) {
                final Optional<MethodHandle> cacheSetter = ReflectHandles.optionalMethod(
                        deformerClass, "setBezierControllerCache", int.class, created.getClass());
                if (cacheSetter.isPresent()) {
                    ReflectHandles.invoke(cacheSetter.get(), deformer, editLevel, created);
                }
            }
            return created;
        }
        final Optional<MethodHandle> setup2 =
                ReflectHandles.publicMethodByNameAndArity(extension.getClass(), "setupBezier", 2);
        if (setup2.isPresent()) {
            return ReflectHandles.invoke(setup2.get(), extension, deformer, null);
        }
        return null;
    }

    private Object buildBezierCacheKey(final Object extension) throws ReflectiveOperationException {
        final Class<?> extClass = extension.getClass();
        final Class<?> sourceClass = source.getClass();
        final int bCol = ((Number) ReflectHandles.invoke1(ReflectHandles.method(extClass, "getBezierCol"), extension))
                .intValue();
        final int bRow = ((Number) ReflectHandles.invoke1(ReflectHandles.method(extClass, "getBezierRow"), extension))
                .intValue();
        final int col =
                ((Number) ReflectHandles.invoke1(ReflectHandles.method(sourceClass, "getCol"), source)).intValue();
        final int row =
                ((Number) ReflectHandles.invoke1(ReflectHandles.method(sourceClass, "getRow"), source)).intValue();
        final int version = ((Number)
                        ReflectHandles.invoke1(ReflectHandles.method(sourceClass, "getUpdateVersion"), source))
                .intValue();
        final String keyClassName = resolveBezierCacheKeyClass(editorVersion);
        if (keyClassName == null) {
            throw new ClassNotFoundException("bezierCacheKeyClass symbol is unavailable for host version");
        }
        final Class<?> keyClass = classes.load(keyClassName);
        final MethodHandle keyCtor =
                ReflectHandles.constructor(keyClass, int.class, int.class, int.class, int.class, int.class, int.class);
        return ReflectHandles.invoke(keyCtor, bCol, bRow, col, row, DEFAULT_FORM_HASH, version);
    }

    private static String resolveBezierCacheKeyClass(final String editorVersion) {
        if (editorVersion != null && !editorVersion.isBlank()) {
            final Optional<String> resolved =
                    ReviewedResourceTable.optionalHostSymbol(editorVersion, BEZIER_CACHE_KEY_CLASS_SYMBOL);
            if (resolved.isPresent()) {
                return resolved.get();
            }
        }
        String latest = null;
        for (final String candidate : ReviewedResourceTable.hostSymbolValues(BEZIER_CACHE_KEY_CLASS_SYMBOL)) {
            latest = candidate;
        }
        return latest;
    }

    private Object findBezierExtension() throws ReflectiveOperationException {
        final List<?> extensions =
                (List<?>) ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getExtensions"), source);
        if (extensions == null) {
            return null;
        }
        Object fallback = null;
        for (final Object ext : extensions) {
            if (ext != null && WARP_BEZIER_EXTENSION_CLASS.equals(ext.getClass().getName())) {
                if (fallback == null) {
                    fallback = ext;
                }
                final Optional<MethodHandle> getEditLevel =
                        ReflectHandles.optionalMethod(ext.getClass(), "getEditLevel");
                if (getEditLevel.isEmpty()) {
                    return ext;
                }
                final int extLevel = ((Number) ReflectHandles.invoke1(getEditLevel.get(), ext)).intValue();
                if (extLevel == editLevel) {
                    return ext;
                }
            }
        }
        return fallback;
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        if (actionContext != null) {
            final Optional<MethodHandle> getGuid = ReflectHandles.optionalMethod(source.getClass(), "getGuid");
            final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS, false);
            if (getGuid.isPresent() && guidClass.isPresent()) {
                final Object guid = ReflectHandles.invoke1(getGuid.get(), source);
                if (guid != null) {
                    final Optional<MethodHandle> editableFormMethod = ReflectHandles.optionalMethod(
                            actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
                    if (editableFormMethod.isPresent()) {
                        final Object editableForm =
                                ReflectHandles.invoke(editableFormMethod.get(), actionContext, guid, false);
                        if (editableForm != null) {
                            final Optional<MethodHandle> allPointRefEx = ReflectHandles.optionalMethod(
                                    editableForm.getClass(), "getAllPointRefEx", model.getClass());
                            if (allPointRefEx.isPresent()) {
                                final List<?> editableRefs =
                                        (List<?>) ReflectHandles.invoke2(allPointRefEx.get(), editableForm, model);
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
                ReflectHandles.invoke1(ReflectHandles.method(deformer.getClass(), "getAllPointRefEx"), deformer);
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Optional<MethodHandle> update = ReflectHandles.optionalMethod(model.getClass(), "update");
        if (update.isPresent()) {
            ReflectHandles.invoke1(update.get(), model);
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
            ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), SET_UPDATED_FLAG_METHOD), source);
        } catch (ReflectiveOperationException failure) {
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Warp source update flag failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private static void setPointField(
            final Object bezierPt,
            final String setterName,
            final Class<?> vecClass,
            final MethodHandle vecCtor,
            final float x,
            final float y)
            throws ReflectiveOperationException {
        final Object vec = ReflectHandles.invokeFloat2(vecCtor, x, y);
        ReflectHandles.invoke2(ReflectHandles.method(bezierPt.getClass(), setterName, vecClass), bezierPt, vec);
    }

    private static float readVecX(final Object vec) throws ReflectiveOperationException {
        return ((Number) ReflectHandles.invoke1(ReflectHandles.method(vec.getClass(), "getX"), vec)).floatValue();
    }

    private static float readVecY(final Object vec) throws ReflectiveOperationException {
        return ((Number) ReflectHandles.invoke1(ReflectHandles.method(vec.getClass(), "getY"), vec)).floatValue();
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
