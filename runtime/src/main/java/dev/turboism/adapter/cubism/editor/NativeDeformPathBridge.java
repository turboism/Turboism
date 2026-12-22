package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.SwingUtilities;

/**
 * Bridges native Cubism Deform Path ({@code CControllerExtension}) inspect, create, keyform point
 * update, and remove calls on ArtMeshes and Warp Deformers with native Undo ownership.
 */
public final class NativeDeformPathBridge {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String CONTROLLABLE_SOURCE = "com.live2d.cubism.doc.model.ACParameterControllableSource";
    private static final String WARP_SOURCE = "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource";
    private static final String EXTENSION_BASE = "com.live2d.cubism.doc.model.extension.ACExtension";
    private static final String CONTROLLER_EXT =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension";
    private static final String CONTROLLER_CURVE = "com.live2d.cubism.doc.model.extension.controller.CControllerCurve";
    private static final String CONTROLLER_POINT = "com.live2d.cubism.doc.model.extension.controller.CControllerPoint";
    private static final String BIND_METHOD =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension$BindMethod";
    private static final String VECTOR2 = "com.live2d.graphics3d.type.GVector2";
    private static final String FUNCTION = "kotlin.jvm.functions.Function1";
    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String COMPANION = "Companion";
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String CURRENT_DOC = "getCurrentDoc";
    private static final String GET_DOC = "getDoc";
    private static final String GET_DOCUMENT = "getDocument";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String ALL_DEFORMERS = "getAllDeformers";
    private static final String GET_KEYFORMS = "getKeyforms";
    private static final String GET_GUID = "getGuid";
    private static final String GET_UUID_STRING = "getUuidString";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String IS_EDITING = "isEditing";
    private static final String BEGIN_EDIT = "beginEdit";
    private static final String END_EDIT = "endEdit";
    private static final String UNDO = "undo";
    private static final String IS_LOCKED = "isLockedInHierarchy";
    private static final String GET_EXTENSIONS = "getExtensions";
    private static final String ADD_EXTENSION = "addExtension";
    private static final String REMOVE_EXTENSION = "removeExtension";
    private static final String GET_CONTROL_POINTS = "getControlPoints";
    private static final String GET_CONTROL_CURVES = "getControlCurves";
    private static final String GET_EDIT_LEVEL = "getEditLevel";
    private static final String SET_EDIT_LEVEL = "setEditLevel";
    private static final String GET_MAX_BIND_COUNT = "getMaxBindCount";
    private static final String GET_BIND_METHOD = "getBindMethod";
    private static final String SET_BIND_METHOD = "setBindMethod";
    private static final String RESET_TARGET_POINTS = "resetTargetPoints";
    private static final String BIND = "bind";
    private static final String DELETE_CURVE = "deleteCurve";
    private static final String GET_CURVE_GUID = "getCurveGuid";
    private static final String GET_CURVE_POINTS = "getCurvePoints";
    private static final String ADD_CURVE_POINT_AT = "addCurvePointAt";
    private static final String IS_OPEN = "isOpen";
    private static final String SET_OPEN = "setOpen";
    private static final String GET_LINE_WIDTH = "getLineWidth";
    private static final String SET_LINE_WIDTH = "setLineWidth";
    private static final String GET_LINE_HARDNESS = "getLineHardnessPercent";
    private static final String SET_LINE_HARDNESS = "setLineHardnessPercent";
    private static final String GET_CTRL_PT_ID = "getCtrlPtId";
    private static final String GET_POS_DEFAULT = "getPosOnLocalOfDefaultKeyform";
    private static final String SET_POS_DEFAULT = "setPosOnLocalOfDefaultKeyform";
    private static final String GET_POS_LOCAL = "getPosOnLocal";
    private static final String SET_POS_LOCAL = "setPosOnLocal";
    private static final String GET_POS_KEYFORM = "getPosOnLocalOfKeyform";
    private static final String SET_POS_KEYFORM = "setPosOnLocalOfKeyform";
    private static final String SET_ASSIGNED_CURVE = "setAssignedCurve";
    private static final String IS_CORNER = "isCorner";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";
    private static final String REFRESH = "updateModelInstances";
    private static final String MARK_DIRTY = "updateLastModifiedTime";
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String REPAINT = "repaintCanvas";
    private static final String UNDO_LABEL = "Turboism Deform Path";
    private static final String UNAVAILABLE = "Native Deform Path service is unavailable";
    private static final String WRONG_THREAD = "Deform Path operations require the Editor UI thread";
    private static final String MISSING_TARGET = "The target ArtMesh or Warp Deformer identity is absent or ambiguous";
    private static final String MISSING_CURVE = "The target Deform Path curveId was not found";
    private static final String MISSING_KEYFORM = "The target keyform was not found";
    private static final String LOCKED_TARGET = "Deform Path edits require an unlocked target";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String HOST_FAILURE = "Native Deform Path invocation failed";
    private static final int MIN_CURVE_POINTS = 2;
    private static final int MAX_CURVE_POINTS = 64;
    private static final int MIN_EDIT_LEVEL = 0;
    private static final int MAX_EDIT_LEVEL = 5;
    private static final float MIN_LINE_WIDTH = 0.0f;
    private static final float MAX_LINE_WIDTH = 10000.0f;
    private static final float MIN_HARDNESS = 0.0f;
    private static final float MAX_HARDNESS = 100.0f;
    private static volatile WeakReference<ClassLoader> hostLoader = new WeakReference<>(null);

    private NativeDeformPathBridge() {}

    /** Uses the verified session loader because plugin loaders cannot resolve host classes. */
    public static void connect(final ClassLoader loader) {
        hostLoader = new WeakReference<>(Objects.requireNonNull(loader));
    }

    /** Inspects native Deform Path extensions on one target or across the active model at the default keyform. */
    public static DeformPathService.Inspection inspect(final Optional<String> artMeshId) {
        return inspect(artMeshId, Optional.empty());
    }

    /** Inspects native Deform Path extensions on one target or across the active model at the requested keyform. */
    public static DeformPathService.Inspection inspect(
            final Optional<String> artMeshId, final Optional<String> formGuid) {
        requireUi();
        final Optional<String> targetId = artMeshId == null ? Optional.empty() : artMeshId;
        final Optional<String> requestedForm = formGuid == null ? Optional.empty() : formGuid;
        if (requestedForm.isPresent() && requestedForm.get().isBlank()) {
            throw new IllegalArgumentException("formGuid must not be blank");
        }
        try {
            final Context context = context();
            final List<Object> allTargets = allTargets(context);
            final List<DeformPathService.PathSet> pathSets = new ArrayList<>();
            if (targetId.isPresent()) {
                final Object target = find(allTargets, targetId.get());
                final KeyformRef keyform = resolveKeyform(target, requestedForm);
                final Object extension = findControllerExtension(target, context.extType());
                if (extension != null) {
                    pathSets.add(readPathSet(id(target), extension, keyform));
                }
            } else if (requestedForm.isEmpty()) {
                for (Object target : allTargets) {
                    final Object extension = findControllerExtension(target, context.extType());
                    if (extension == null) continue;
                    pathSets.add(readPathSet(id(target), extension, KeyformRef.DEFAULT));
                }
            } else {
                boolean matchedKeyform = false;
                for (Object target : allTargets) {
                    final KeyformRef keyform = findKeyform(target, requestedForm.get());
                    if (keyform == null) continue;
                    matchedKeyform = true;
                    final Object extension = findControllerExtension(target, context.extType());
                    if (extension != null) {
                        pathSets.add(readPathSet(id(target), extension, keyform));
                    }
                }
                if (!matchedKeyform) {
                    throw new IllegalArgumentException(MISSING_KEYFORM);
                }
            }
            return new DeformPathService.Inspection(true, pathSets);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return DeformPathService.unavailable().inspect(targetId, requestedForm);
        }
    }

    /** Creates a native Deform Path curve and binds it to the target ArtMesh or Warp Deformer. */
    public static DeformPathService.CreatedCurve create(final DeformPathService.CreateRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        if (request.artMeshId().isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        validatePoints(request.points());
        if (!Float.isFinite(request.lineWidth())
                || request.lineWidth() < MIN_LINE_WIDTH
                || request.lineWidth() > MAX_LINE_WIDTH) {
            throw new IllegalArgumentException("lineWidth must be in [0, 10000]");
        }
        if (!Float.isFinite(request.lineHardnessPercent())
                || request.lineHardnessPercent() < MIN_HARDNESS
                || request.lineHardnessPercent() > MAX_HARDNESS) {
            throw new IllegalArgumentException("lineHardnessPercent must be in [0, 100]");
        }
        if (request.editLevel() < MIN_EDIT_LEVEL || request.editLevel() > MAX_EDIT_LEVEL) {
            throw new IllegalArgumentException("editLevel must be in [0, 5]");
        }
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object targetSource = find(allTargets(context), request.artMeshId());
            if (Boolean.TRUE.equals(call(targetSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object bindEnum = resolveBindMethod(context.loader(), request.bindMethod());
            final Class<?> extensionBaseType = type(context.loader(), EXTENSION_BASE);
            final Class<?> controllableType = type(context.loader(), CONTROLLABLE_SOURCE);
            final Class<?> curveType = type(context.loader(), CONTROLLER_CURVE);
            final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
            final Class<?> vecType = type(context.loader(), VECTOR2);
            final Method addExtension = targetSource.getClass().getMethod(ADD_EXTENSION, extensionBaseType, int.class);
            final Method removeExtension = targetSource.getClass().getMethod(REMOVE_EXTENSION, extensionBaseType);
            final Method setEditLevel = context.extType().getMethod(SET_EDIT_LEVEL, int.class);
            final Method setBindMethod = context.extType().getMethod(SET_BIND_METHOD, bindEnum.getClass());
            final Method addPointAt = curveType.getMethod(ADD_CURVE_POINT_AT, pointType, int.class);
            final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);
            final Method setAssignedCurve = pointType.getMethod(SET_ASSIGNED_CURVE, curveType);
            final Constructor<?> extCtor = context.extType().getConstructor(controllableType);
            final Constructor<?> curveCtor = curveType.getConstructor();
            final Constructor<?> pointCtor = pointType.getConstructor(context.extType());
            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);

            return runInEdit(context, UNDO_LABEL, rollbacks -> {
                Object existing = findControllerExtension(targetSource, context.extType());
                final boolean createdExtension = existing == null;
                final Object extension;
                if (createdExtension) {
                    extension = extCtor.newInstance(targetSource);
                    invoke(addExtension, targetSource, extension, 0);
                    rollbacks.add(() -> invoke(removeExtension, targetSource, extension));
                } else {
                    extension = existing;
                    final int prevEditLevel = ((Number) call(extension, GET_EDIT_LEVEL)).intValue();
                    final Object prevBindMethod = call(extension, GET_BIND_METHOD);
                    rollbacks.add(() -> {
                        invoke(setEditLevel, extension, prevEditLevel);
                        if (prevBindMethod != null) {
                            invoke(setBindMethod, extension, prevBindMethod);
                        }
                        if (!list(extension, GET_CONTROL_CURVES).isEmpty()) {
                            rebind(context, extension);
                        }
                    });
                }

                invoke(setEditLevel, extension, request.editLevel());
                invoke(setBindMethod, extension, bindEnum);

                final Object curve = curveCtor.newInstance();
                invoke(curveType.getMethod(SET_OPEN, boolean.class), curve, request.open());
                invoke(curveType.getMethod(SET_LINE_WIDTH, float.class), curve, request.lineWidth());
                invoke(curveType.getMethod(SET_LINE_HARDNESS, float.class), curve, request.lineHardnessPercent());

                @SuppressWarnings("unchecked")
                final List<Object> allPoints = (List<Object>) call(extension, GET_CONTROL_POINTS);
                @SuppressWarnings("unchecked")
                final List<Object> allCurves = (List<Object>) call(extension, GET_CONTROL_CURVES);
                final List<Object> addedPoints =
                        new ArrayList<>(request.points().size());

                if (!createdExtension) {
                    rollbacks.add(() -> {
                        allCurves.remove(curve);
                        allPoints.removeAll(addedPoints);
                    });
                }

                int index = 0;
                for (Point2 pt : request.points()) {
                    final Object ctrlPt = pointCtor.newInstance(extension);
                    final Object vec = vecCtor.newInstance(pt.x(), pt.y());
                    invoke(setPosDefault, ctrlPt, vec);
                    invoke(setAssignedCurve, ctrlPt, curve);
                    allPoints.add(ctrlPt);
                    addedPoints.add(ctrlPt);
                    invoke(addPointAt, curve, ctrlPt, index++);
                }
                allCurves.add(curve);
                rebind(context, extension);

                final DeformPathService.Curve snapshot = readCurve(curve, KeyformRef.DEFAULT);
                return new DeformPathService.CreatedCurve(request.artMeshId(), snapshot.id(), snapshot.points());
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Updates control-point positions for one Deform Path curve at the default or specified keyform. */
    public static DeformPathService.UpdatedCurve updatePoints(final DeformPathService.UpdatePointsRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        if (request.targetId().isBlank()) {
            throw new IllegalArgumentException("targetId is required");
        }
        validatePoints(request.points());
        if (request.formGuid().isPresent() && request.formGuid().get().isBlank()) {
            throw new IllegalArgumentException("formGuid must not be blank");
        }
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object targetSource = find(allTargets(context), request.targetId());
            if (Boolean.TRUE.equals(call(targetSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object extension = findControllerExtension(targetSource, context.extType());
            if (extension == null) {
                throw new IllegalArgumentException(MISSING_CURVE);
            }
            final Object curve = selectCurve(list(extension, GET_CONTROL_CURVES), request.curveId());
            final List<?> curvePoints = list(curve, GET_CURVE_POINTS);
            if (curvePoints.size() != request.points().size()) {
                throw new IllegalArgumentException("points count must match curve control point count "
                        + curvePoints.size() + " (got " + request.points().size() + ")");
            }

            final KeyformRef keyform = resolveKeyform(targetSource, request.formGuid());
            final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
            final Class<?> vecType = type(context.loader(), VECTOR2);
            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);
            final PointWriter writer = resolvePointWriter(pointType, keyform, vecType);

            return runInEdit(context, UNDO_LABEL, rollbacks -> {
                final List<Point2> previous = new ArrayList<>(curvePoints.size());
                for (Object ctrlPt : curvePoints) {
                    previous.add(readPointCoords(ctrlPt, keyform));
                }
                rollbacks.add(() -> {
                    for (int i = 0; i < curvePoints.size(); i++) {
                        final Point2 oldPt = previous.get(i);
                        writer.write(curvePoints.get(i), vecCtor.newInstance(oldPt.x(), oldPt.y()));
                    }
                    if (keyform.isDefault()) {
                        rebind(context, extension);
                    }
                });

                for (int i = 0; i < curvePoints.size(); i++) {
                    final Point2 pt = request.points().get(i);
                    writer.write(curvePoints.get(i), vecCtor.newInstance(pt.x(), pt.y()));
                }
                if (keyform.isDefault()) {
                    rebind(context, extension);
                }

                final DeformPathService.Curve snapshot = readCurve(curve, keyform);
                return new DeformPathService.UpdatedCurve(
                        request.targetId(), snapshot.id(), request.formGuid(), snapshot.points());
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Removes one Deform Path curve or the entire Deform Path extension from an ArtMesh or Warp Deformer. */
    public static DeformPathService.RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
        requireUi();
        if (artMeshId == null || artMeshId.isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        final Optional<String> requestedCurve = curveId == null ? Optional.empty() : curveId;
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object targetSource = find(allTargets(context), artMeshId);
            if (Boolean.TRUE.equals(call(targetSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object extension = findControllerExtension(targetSource, context.extType());
            if (extension == null) {
                if (requestedCurve.isPresent()) throw new IllegalArgumentException(MISSING_CURVE);
                return new DeformPathService.RemoveResult(artMeshId, 0, false);
            }
            final List<?> curves = list(extension, GET_CONTROL_CURVES);
            final Class<?> extensionBaseType = type(context.loader(), EXTENSION_BASE);
            final Method addExtension = targetSource.getClass().getMethod(ADD_EXTENSION, extensionBaseType, int.class);
            final Method removeExtension = targetSource.getClass().getMethod(REMOVE_EXTENSION, extensionBaseType);

            if (requestedCurve.isEmpty()) {
                final int removed = curves.size();
                return runInEdit(context, UNDO_LABEL, rollbacks -> {
                    rollbacks.add(() -> invoke(addExtension, targetSource, extension, 0));
                    invoke(removeExtension, targetSource, extension);
                    return new DeformPathService.RemoveResult(artMeshId, removed, true);
                });
            }

            final String targetCurveId = requestedCurve.get();
            Object matchedCurve = null;
            for (Object curve : curves) {
                if (targetCurveId.equals(guidString(call(curve, GET_CURVE_GUID)))) {
                    matchedCurve = curve;
                    break;
                }
            }
            if (matchedCurve == null) throw new IllegalArgumentException(MISSING_CURVE);
            final Object matched = matchedCurve;
            final Method deleteCurve = context.extType().getMethod(DELETE_CURVE, matched.getClass());

            return runInEdit(context, UNDO_LABEL, rollbacks -> {
                @SuppressWarnings("unchecked")
                final List<Object> allCurves = (List<Object>) call(extension, GET_CONTROL_CURVES);
                @SuppressWarnings("unchecked")
                final List<Object> allPoints = (List<Object>) call(extension, GET_CONTROL_POINTS);
                final List<Object> curvePointsSnapshot = new ArrayList<>(list(matched, GET_CURVE_POINTS));
                final int curveIndex = allCurves.indexOf(matched);
                rollbacks.add(() -> {
                    if (findControllerExtension(targetSource, context.extType()) == null) {
                        invoke(addExtension, targetSource, extension, 0);
                    }
                    for (Object pt : curvePointsSnapshot) {
                        if (!allPoints.contains(pt)) {
                            allPoints.add(pt);
                        }
                    }
                    if (!allCurves.contains(matched)) {
                        if (curveIndex >= 0 && curveIndex <= allCurves.size()) {
                            allCurves.add(curveIndex, matched);
                        } else {
                            allCurves.add(matched);
                        }
                    }
                });

                invoke(deleteCurve, extension, matched);
                final boolean extensionRemoved;
                if (list(extension, GET_CONTROL_CURVES).isEmpty()) {
                    invoke(removeExtension, targetSource, extension);
                    extensionRemoved = true;
                } else {
                    rebind(context, extension);
                    extensionRemoved = false;
                }
                return new DeformPathService.RemoveResult(artMeshId, 1, extensionRemoved);
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    private static <T> T runInEdit(final Context context, final String label, final EditOperation<T> operation)
            throws ReflectiveOperationException {
        final Method begin = context.mode().getClass().getMethod(BEGIN_EDIT, String.class);
        final Method end =
                context.mode().getClass().getMethod(END_EDIT, boolean.class, type(context.loader(), FUNCTION));
        final Object undo = invoke(begin, context.mode(), label);
        if (undo == null) {
            throw new IllegalStateException(HOST_FAILURE);
        }
        final List<RollbackStep> rollbacks = new ArrayList<>();
        boolean closed = false;
        try {
            final T result = operation.apply(rollbacks);
            invoke(end, context.mode(), false, null);
            closed = true;
            refresh(context, true);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!closed) {
                for (int i = rollbacks.size() - 1; i >= 0; i--) {
                    try {
                        rollbacks.get(i).rollback();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError recovery) {
                        failure.addSuppressed(recovery);
                    }
                }
                try {
                    call(undo, UNDO);
                    invoke(end, context.mode(), true, null);
                    refresh(context, false);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError recovery) {
                    failure.addSuppressed(recovery);
                }
            }
            if (failure instanceof IllegalArgumentException invalid) throw invalid;
            if (failure instanceof IllegalStateException state) throw state;
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    private static void validatePoints(final List<Point2> points) {
        if (points.size() < MIN_CURVE_POINTS || points.size() > MAX_CURVE_POINTS) {
            throw new IllegalArgumentException(
                    "points must contain between " + MIN_CURVE_POINTS + " and " + MAX_CURVE_POINTS + " entries");
        }
        for (Point2 pt : points) {
            if (pt == null || !Float.isFinite(pt.x()) || !Float.isFinite(pt.y())) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
        }
    }

    private static List<Object> allTargets(final Context context) throws ReflectiveOperationException {
        final List<Object> targets = new ArrayList<>(list(context.source(), ALL_MESHES));
        final Class<?> warpType = type(context.loader(), WARP_SOURCE);
        for (Object deformer : list(context.source(), ALL_DEFORMERS)) {
            if (warpType.isInstance(deformer)) {
                targets.add(deformer);
            }
        }
        return targets;
    }

    private static Object selectCurve(final List<?> curves, final Optional<String> curveId)
            throws ReflectiveOperationException {
        if (curves.isEmpty()) {
            throw new IllegalArgumentException(MISSING_CURVE);
        }
        if (curveId != null && curveId.isPresent()) {
            final String targetCurveId = curveId.get();
            for (Object curve : curves) {
                if (targetCurveId.equals(guidString(call(curve, GET_CURVE_GUID)))) {
                    return curve;
                }
            }
            throw new IllegalArgumentException(MISSING_CURVE);
        }
        if (curves.size() == 1) {
            return curves.get(0);
        }
        throw new IllegalArgumentException("Target has multiple Deform Path curves; specify curveId explicitly");
    }

    private static KeyformRef resolveKeyform(final Object targetSource, final Optional<String> formGuid)
            throws ReflectiveOperationException {
        if (formGuid == null || formGuid.isEmpty()) {
            return KeyformRef.DEFAULT;
        }
        final KeyformRef found = findKeyform(targetSource, formGuid.get());
        if (found == null) {
            throw new IllegalArgumentException(MISSING_KEYFORM);
        }
        return found;
    }

    private static KeyformRef findKeyform(final Object targetSource, final String formGuid)
            throws ReflectiveOperationException {
        KeyformRef found = null;
        for (Object form : list(targetSource, GET_KEYFORMS)) {
            final Object nativeGuid = call(form, GET_GUID);
            if (formGuid.equals(guidString(nativeGuid))) {
                if (found != null) {
                    throw new IllegalArgumentException(MISSING_KEYFORM);
                }
                found = new KeyformRef(form, nativeGuid);
            }
        }
        return found;
    }

    private static PointWriter resolvePointWriter(
            final Class<?> pointType, final KeyformRef keyform, final Class<?> vecType)
            throws ReflectiveOperationException {
        if (keyform.isDefault()) {
            final Method setter = pointType.getMethod(SET_POS_DEFAULT, vecType);
            return (ctrlPt, vec) -> invoke(setter, ctrlPt, vec);
        }
        for (String methodName : List.of(SET_POS_LOCAL, SET_POS_KEYFORM)) {
            final Method byGuid = findTwoArgMethod(pointType, methodName, keyform.guid(), vecType);
            if (byGuid != null) {
                return (ctrlPt, vec) -> invoke(byGuid, ctrlPt, keyform.guid(), vec);
            }
            final Method byForm = findTwoArgMethod(pointType, methodName, keyform.form(), vecType);
            if (byForm != null) {
                return (ctrlPt, vec) -> invoke(byForm, ctrlPt, keyform.form(), vec);
            }
        }
        throw new NoSuchMethodException(SET_POS_LOCAL);
    }

    private static Object readPointPosition(final Object ctrlPt, final KeyformRef keyform)
            throws ReflectiveOperationException {
        if (keyform.isDefault()) {
            return call(ctrlPt, GET_POS_DEFAULT);
        }
        final Class<?> pointType = ctrlPt.getClass();
        for (String methodName : List.of(GET_POS_LOCAL, GET_POS_KEYFORM)) {
            final Method byGuid = findOneArgMethod(pointType, methodName, keyform.guid());
            if (byGuid != null) {
                final Object pos = invoke(byGuid, ctrlPt, keyform.guid());
                return pos != null ? pos : call(ctrlPt, GET_POS_DEFAULT);
            }
            final Method byForm = findOneArgMethod(pointType, methodName, keyform.form());
            if (byForm != null) {
                final Object pos = invoke(byForm, ctrlPt, keyform.form());
                return pos != null ? pos : call(ctrlPt, GET_POS_DEFAULT);
            }
        }
        throw new NoSuchMethodException(GET_POS_LOCAL);
    }

    private static Point2 readPointCoords(final Object ctrlPt, final KeyformRef keyform)
            throws ReflectiveOperationException {
        final Object pos = readPointPosition(ctrlPt, keyform);
        final float x = pos == null ? 0.0f : ((Number) call(pos, GET_X)).floatValue();
        final float y = pos == null ? 0.0f : ((Number) call(pos, GET_Y)).floatValue();
        return new Point2(x, y);
    }

    private static Method findOneArgMethod(final Class<?> owner, final String name, final Object arg) {
        if (arg == null) return null;
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name)
                    && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isInstance(arg)) {
                return method;
            }
        }
        return null;
    }

    private static Method findTwoArgMethod(
            final Class<?> owner, final String name, final Object firstArg, final Class<?> secondType) {
        if (firstArg == null) return null;
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name)
                    && method.getParameterCount() == 2
                    && method.getParameterTypes()[0].isInstance(firstArg)
                    && method.getParameterTypes()[1].isAssignableFrom(secondType)) {
                return method;
            }
        }
        return null;
    }

    private static void rebind(final Context context, final Object extension) throws ReflectiveOperationException {
        final Class<?> modelType = type(context.loader(), MODEL);
        invoke(context.extType().getMethod(RESET_TARGET_POINTS, modelType), extension, context.model());
        invoke(context.extType().getMethod(BIND, modelType), extension, context.model());
    }

    private static Object resolveBindMethod(final ClassLoader loader, final String name)
            throws ReflectiveOperationException {
        final Class<?> enumType = type(loader, BIND_METHOD);
        final Method valueOf = enumType.getMethod("valueOf", String.class);
        try {
            return invoke(valueOf, null, name);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "bindMethod must be DISTANCE_SIMPLE, DISTANCE_AND_DIRECTION, LINE_SIMPLE, or LINE_AND_DIRECTION");
        }
    }

    private static Object findControllerExtension(final Object targetSource, final Class<?> extType)
            throws ReflectiveOperationException {
        for (Object ext : list(targetSource, GET_EXTENSIONS)) {
            if (extType.isInstance(ext)) return ext;
        }
        return null;
    }

    private static DeformPathService.PathSet readPathSet(
            final String targetId, final Object extension, final KeyformRef keyform)
            throws ReflectiveOperationException {
        final int editLevel = ((Number) call(extension, GET_EDIT_LEVEL)).intValue();
        final int maxBindCount = ((Number) call(extension, GET_MAX_BIND_COUNT)).intValue();
        final Object bindMethod = call(extension, GET_BIND_METHOD);
        final List<DeformPathService.Curve> curves = new ArrayList<>();
        for (Object curve : list(extension, GET_CONTROL_CURVES)) {
            curves.add(readCurve(curve, keyform));
        }
        return new DeformPathService.PathSet(
                targetId,
                editLevel,
                maxBindCount,
                bindMethod == null ? "LINE_AND_DIRECTION" : bindMethod.toString(),
                curves);
    }

    private static DeformPathService.Curve readCurve(final Object curve, final KeyformRef keyform)
            throws ReflectiveOperationException {
        final String curveId = guidString(call(curve, GET_CURVE_GUID));
        final boolean open = Boolean.TRUE.equals(call(curve, IS_OPEN));
        final float lineWidth = ((Number) call(curve, GET_LINE_WIDTH)).floatValue();
        final float hardness = ((Number) call(curve, GET_LINE_HARDNESS)).floatValue();
        final List<DeformPathService.ControlPoint> points = new ArrayList<>();
        for (Object pt : list(curve, GET_CURVE_POINTS)) {
            final String ptId = guidString(call(pt, GET_CTRL_PT_ID));
            final Point2 coords = readPointCoords(pt, keyform);
            final boolean corner = Boolean.TRUE.equals(call(pt, IS_CORNER));
            points.add(new DeformPathService.ControlPoint(ptId, coords.x(), coords.y(), corner));
        }
        return new DeformPathService.Curve(curveId, points, open, lineWidth, hardness);
    }

    private static String guidString(final Object guid) {
        if (guid == null) return "";
        final Method uuidMethod = ReflectAccess.findMethod(guid.getClass(), GET_UUID_STRING);
        if (uuidMethod != null) {
            try {
                final Object uuid = invoke(uuidMethod, guid);
                if (uuid instanceof String text) return text;
            } catch (ReflectiveOperationException ignored) {
                // Fall back to toString().
            }
        }
        return guid.toString();
    }

    private static Context context() throws ReflectiveOperationException {
        final ClassLoader loader = hostLoader.get();
        if (loader == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Class<?> appType = type(loader, APP);
        final Object companion = appType.getField(COMPANION).get(null);
        final Object app = call(companion, INSTANCE);
        if (app == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object mode = call(app, CURRENT_MODE);
        if (!type(loader, MAIN_MODE).isInstance(mode)) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object view = call(app, CURRENT_VIEW);
        final Object model = call(view, GET_MODEL);
        final Object source = call(model, GET_SOURCE);
        final Object document = resolveDocument(app, view, source);
        return new Context(loader, app, document, mode, model, source, type(loader, CONTROLLER_EXT));
    }

    private static Object resolveDocument(final Object app, final Object view, final Object source)
            throws ReflectiveOperationException {
        final Object fromApp = callOptional(app, CURRENT_DOC);
        if (fromApp != null) return fromApp;
        final Object fromView = callOptional(view, GET_DOC);
        if (fromView != null) return fromView;
        return callOptional(source, GET_DOCUMENT);
    }

    private static Object callOptional(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) return null;
        final Method method = ReflectAccess.findMethod(receiver.getClass(), name);
        return method == null ? null : invoke(method, receiver);
    }

    private static void refresh(final Context context, final boolean markDirty) throws ReflectiveOperationException {
        call(context.source(), REFRESH);
        if (markDirty && context.document() != null) {
            call(context.document(), MARK_DIRTY);
        }
        final Object pack = call(context.app(), COMPLETE_PACK);
        invoke(pack.getClass().getMethod(REPAINT, boolean.class), pack, false);
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Object call(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Method method = ReflectAccess.findMethod(receiver.getClass(), name);
        if (method == null) throw new NoSuchMethodException(name);
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... arguments)
            throws ReflectiveOperationException {
        try {
            return method.invoke(receiver, arguments);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }

    private static List<?> list(final Object receiver, final String name) throws ReflectiveOperationException {
        return (List<?>) call(receiver, name);
    }

    private static String id(final Object value) throws ReflectiveOperationException {
        return (String) call(call(value, GET_ID), ID_STRING);
    }

    private static Object find(final List<?> values, final String identity) throws ReflectiveOperationException {
        Object found = null;
        for (Object value : values) {
            if (identity.equals(id(value))) {
                if (found != null) throw new IllegalArgumentException(MISSING_TARGET);
                found = value;
            }
        }
        if (found == null) throw new IllegalArgumentException(MISSING_TARGET);
        return found;
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException(WRONG_THREAD);
    }

    @FunctionalInterface
    private interface EditOperation<T> {
        T apply(List<RollbackStep> rollbacks) throws ReflectiveOperationException;
    }

    @FunctionalInterface
    private interface RollbackStep {
        void rollback() throws ReflectiveOperationException;
    }

    @FunctionalInterface
    private interface PointWriter {
        void write(Object ctrlPt, Object vec) throws ReflectiveOperationException;
    }

    private record KeyformRef(Object form, Object guid) {
        static final KeyformRef DEFAULT = new KeyformRef(null, null);

        boolean isDefault() {
            return form == null && guid == null;
        }
    }

    private record Context(
            ClassLoader loader,
            Object app,
            Object document,
            Object mode,
            Object model,
            Object source,
            Class<?> extType) {}
}
