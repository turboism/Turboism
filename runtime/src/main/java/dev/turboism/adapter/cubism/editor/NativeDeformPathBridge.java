package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.SwingUtilities;

/**
 * Bridges native Cubism Deform Path ({@code CControllerExtension}) inspect, create, point update,
 * and remove operations on ArtMeshes with native Cubism Undo admission.
 */
public final class NativeDeformPathBridge {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String CONTROLLABLE_SOURCE = "com.live2d.cubism.doc.model.ACParameterControllableSource";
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
    private static final String UNDOABLE_BASE = "com.live2d.undo.ACUndoable";
    private static final String SIMPLE_UNDO = "com.live2d.undo.SimpleUndo";
    private static final String COPYABLE = "com.live2d.core.ICopyable";
    private static final String COMPANION = "Companion";
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String CURRENT_DOC = "getCurrentDoc";
    private static final String GET_DOC = "getDoc";
    private static final String GET_DOCUMENT = "getDocument";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String GET_HANDLER = "getHandler";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String GET_UUID_STRING = "getUuidString";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String IS_EDITING = "isEditing";
    private static final String BEGIN_EDIT = "beginEdit";
    private static final String END_EDIT = "endEdit";
    private static final String ADD_EDIT = "addEdit";
    private static final String ADD_UNDO_REDO_LISTENER = "addUndoRedoListener";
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
    private static final String SET_NEED_BIND = "setNeedBind";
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
    private static final String SET_ASSIGNED_CURVE = "setAssignedCurve";
    private static final String IS_CORNER = "isCorner";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";
    private static final String REFRESH = "updateModelInstances";
    private static final String MARK_DIRTY = "updateLastModifiedTime";
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String REPAINT = "repaintCanvas";
    private static final String UNDO_LABEL = "Turboism Deform Path";
    private static final String DEFAULT_BIND_METHOD_NAME = "LINE_AND_DIRECTION";
    private static final String UNAVAILABLE = "Native Deform Path service is unavailable";
    private static final String WRONG_THREAD = "Deform Path operations require the Editor UI thread";
    private static final String MISSING_TARGET = "The target ArtMesh identity is absent or ambiguous";
    private static final String MISSING_CURVE = "The target Deform Path curveId was not found";
    private static final String LOCKED_TARGET = "Deform Path edits require an unlocked ArtMesh";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String UNDO_REJECTED = "Cubism rejected the Deform Path Undo entry";
    private static final String HOST_FAILURE = "Native Deform Path invocation failed";
    private static final int MIN_CURVE_POINTS = 2;
    private static final int MAX_CURVE_POINTS = 64;
    private static final int MIN_EDIT_LEVEL = 0;
    private static final int MAX_EDIT_LEVEL = 5;
    private static final int SIMPLE_UNDO_ARITY = 3;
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

    /** Inspects native Deform Path extensions on one ArtMesh or across the active model. */
    public static DeformPathService.Inspection inspect(final Optional<String> artMeshId) {
        requireUi();
        final Optional<String> targetId = artMeshId == null ? Optional.empty() : artMeshId;
        try {
            final Context context = context();
            final List<?> meshes = list(context.source(), ALL_MESHES);
            final List<?> targets = targetId.isPresent() ? List.of(find(meshes, targetId.get())) : meshes;
            final List<DeformPathService.PathSet> pathSets = new ArrayList<>();
            for (final Object meshSource : targets) {
                final Object extension = findControllerExtension(meshSource, context.extType());
                if (extension == null) continue;
                pathSets.add(readPathSet(id(meshSource), extension));
            }
            return new DeformPathService.Inspection(true, pathSets);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return DeformPathService.unavailable().inspect(targetId);
        }
    }

    /** Creates a native Deform Path curve and binds it to the target ArtMesh inside a native Undo group. */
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
            final Object meshSource = find(list(context.source(), ALL_MESHES), request.artMeshId());
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object bindEnum = resolveBindMethod(context.loader(), request.bindMethod());
            final Class<?> extensionBaseType = type(context.loader(), EXTENSION_BASE);
            final Class<?> controllableType = type(context.loader(), CONTROLLABLE_SOURCE);
            final Class<?> curveType = type(context.loader(), CONTROLLER_CURVE);
            final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
            final Class<?> vecType = type(context.loader(), VECTOR2);
            final Method setEditLevel = context.extType().getMethod(SET_EDIT_LEVEL, int.class);
            final Method setBindMethod = context.extType().getMethod(SET_BIND_METHOD, bindEnum.getClass());
            final Method addPointAt = curveType.getMethod(ADD_CURVE_POINT_AT, pointType, int.class);
            final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);
            final Method setAssignedCurve = pointType.getMethod(SET_ASSIGNED_CURVE, curveType);
            final Constructor<?> extCtor = context.extType().getConstructor(controllableType);
            final Constructor<?> curveCtor = curveType.getConstructor();
            final Constructor<?> pointCtor = pointType.getConstructor(context.extType());
            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);

            return runInEdit(context, UNDO_LABEL, groupUndo -> {
                final Object existing = findControllerExtension(meshSource, context.extType());
                final boolean createdExtension = existing == null;
                final Object extension = createdExtension ? extCtor.newInstance(meshSource) : existing;

                if (!createdExtension) {
                    admitExtensionSnapshotUndo(context, groupUndo, extension);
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

                int index = 0;
                for (final Point2 pt : request.points()) {
                    final Object ctrlPt = pointCtor.newInstance(extension);
                    final Object vec = vecCtor.newInstance(pt.x(), pt.y());
                    invoke(setPosDefault, ctrlPt, vec);
                    invoke(setAssignedCurve, ctrlPt, curve);
                    allPoints.add(ctrlPt);
                    invoke(addPointAt, curve, ctrlPt, index++);
                }
                allCurves.add(curve);

                if (createdExtension) {
                    final Object handler = call(meshSource, GET_HANDLER);
                    final Method addExtension =
                            handler.getClass().getMethod(ADD_EXTENSION, extensionBaseType, int.class);
                    final Object addUndo = invoke(addExtension, handler, extension, 0);
                    attachUndoRefreshListener(context, addUndo, extension);
                    admitUndoEntry(context.loader(), groupUndo, addUndo);
                }

                rebind(context, extension);

                final DeformPathService.Curve snapshot = readCurve(curve);
                return new DeformPathService.CreatedCurve(request.artMeshId(), snapshot.id(), snapshot.points());
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Updates default-keyform control-point positions for one Deform Path curve inside a native Undo group. */
    public static DeformPathService.UpdatedCurve updatePoints(final DeformPathService.UpdatePointsRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        if (request.artMeshId().isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        validatePoints(request.points());
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object meshSource = find(list(context.source(), ALL_MESHES), request.artMeshId());
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object extension = findControllerExtension(meshSource, context.extType());
            if (extension == null) {
                throw new IllegalArgumentException(MISSING_CURVE);
            }
            final Object curve = selectCurve(list(extension, GET_CONTROL_CURVES), request.curveId());
            final List<?> curvePoints = list(curve, GET_CURVE_POINTS);
            if (curvePoints.size() != request.points().size()) {
                throw new IllegalArgumentException("points count must match curve control point count "
                        + curvePoints.size() + " (got " + request.points().size() + ")");
            }

            final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
            final Class<?> vecType = type(context.loader(), VECTOR2);
            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);
            final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);

            return runInEdit(context, UNDO_LABEL, groupUndo -> {
                admitExtensionSnapshotUndo(context, groupUndo, extension);
                for (int i = 0; i < curvePoints.size(); i++) {
                    final Point2 pt = request.points().get(i);
                    invoke(setPosDefault, curvePoints.get(i), vecCtor.newInstance(pt.x(), pt.y()));
                }
                rebind(context, extension);

                final DeformPathService.Curve snapshot = readCurve(curve);
                return new DeformPathService.UpdatedCurve(request.artMeshId(), snapshot.id(), snapshot.points());
            });
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Removes one Deform Path curve or the entire Deform Path extension from an ArtMesh inside a native Undo group. */
    public static DeformPathService.RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
        requireUi();
        if (artMeshId == null || artMeshId.isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        final Optional<String> requestedCurve = curveId == null ? Optional.empty() : curveId;
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object meshSource = find(list(context.source(), ALL_MESHES), artMeshId);
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))) {
                throw new IllegalArgumentException(LOCKED_TARGET);
            }

            final Object extension = findControllerExtension(meshSource, context.extType());
            if (extension == null) {
                if (requestedCurve.isPresent()) throw new IllegalArgumentException(MISSING_CURVE);
                return new DeformPathService.RemoveResult(artMeshId, 0, false);
            }
            final List<?> curves = list(extension, GET_CONTROL_CURVES);
            final Class<?> extensionBaseType = type(context.loader(), EXTENSION_BASE);

            if (requestedCurve.isEmpty()) {
                final int removed = curves.size();
                return runInEdit(context, UNDO_LABEL, groupUndo -> {
                    final Object handler = call(meshSource, GET_HANDLER);
                    final Method removeExtension = handler.getClass().getMethod(REMOVE_EXTENSION, extensionBaseType);
                    final Object removeUndo = invoke(removeExtension, handler, extension);
                    attachUndoRefreshListener(context, removeUndo, extension);
                    admitUndoEntry(context.loader(), groupUndo, removeUndo);
                    return new DeformPathService.RemoveResult(artMeshId, removed, true);
                });
            }

            final Object matched = selectCurve(curves, requestedCurve);
            final Method deleteCurve = context.extType().getMethod(DELETE_CURVE, matched.getClass());
            final boolean removingLastCurve = curves.size() == 1;

            return runInEdit(context, UNDO_LABEL, groupUndo -> {
                if (removingLastCurve) {
                    final Object handler = call(meshSource, GET_HANDLER);
                    final Method removeExtension = handler.getClass().getMethod(REMOVE_EXTENSION, extensionBaseType);
                    final Object removeUndo = invoke(removeExtension, handler, extension);
                    attachUndoRefreshListener(context, removeUndo, extension);
                    admitUndoEntry(context.loader(), groupUndo, removeUndo);
                    return new DeformPathService.RemoveResult(artMeshId, 1, true);
                }
                admitExtensionSnapshotUndo(context, groupUndo, extension);
                invoke(deleteCurve, extension, matched);
                rebind(context, extension);
                return new DeformPathService.RemoveResult(artMeshId, 1, false);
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
        final Object groupUndo = invoke(begin, context.mode(), label);
        if (groupUndo == null) {
            throw new IllegalStateException(HOST_FAILURE);
        }
        boolean closed = false;
        try {
            final T result = operation.apply(groupUndo);
            invoke(end, context.mode(), false, null);
            closed = true;
            refresh(context, true);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!closed) {
                try {
                    call(groupUndo, UNDO);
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

    private static void admitExtensionSnapshotUndo(
            final Context context, final Object groupUndo, final Object extension) throws ReflectiveOperationException {
        final Class<?> simpleUndoType = type(context.loader(), SIMPLE_UNDO);
        final Class<?> copyableType = type(context.loader(), COPYABLE);
        if (!copyableType.isInstance(extension)) {
            throw new IllegalStateException(UNDO_REJECTED);
        }
        Constructor<?> matched = null;
        for (final Constructor<?> ctor : simpleUndoType.getConstructors()) {
            final Class<?>[] params = ctor.getParameterTypes();
            if (params.length == SIMPLE_UNDO_ARITY
                    && params[0] == String.class
                    && params[1].isAssignableFrom(copyableType)) {
                matched = ctor;
                break;
            }
        }
        if (matched == null) {
            throw new NoSuchMethodException(SIMPLE_UNDO);
        }
        final Object simpleUndo = matched.newInstance(UNDO_LABEL, extension, null);
        attachUndoRefreshListener(context, simpleUndo, extension);
        admitUndoEntry(context.loader(), groupUndo, simpleUndo);
    }

    private static void admitUndoEntry(final ClassLoader loader, final Object groupUndo, final Object undoable)
            throws ReflectiveOperationException {
        if (undoable == null) {
            throw new IllegalStateException(UNDO_REJECTED);
        }
        final Class<?> undoBase = type(loader, UNDOABLE_BASE);
        final Method addEdit = groupUndo.getClass().getMethod(ADD_EDIT, undoBase, boolean.class);
        final Object accepted = invoke(addEdit, groupUndo, undoable, Boolean.TRUE);
        if (Boolean.FALSE.equals(accepted)) {
            throw new IllegalStateException(UNDO_REJECTED);
        }
    }

    private static void attachUndoRefreshListener(
            final Context context, final Object undoable, final Object extension) {
        if (undoable == null) return;
        for (final Method method : undoable.getClass().getMethods()) {
            if (!ADD_UNDO_REDO_LISTENER.equals(method.getName()) || method.getParameterCount() != 1) {
                continue;
            }
            final Class<?> listenerType = method.getParameterTypes()[0];
            if (!listenerType.isInterface()) continue;
            try {
                final Object proxy = Proxy.newProxyInstance(
                        listenerType.getClassLoader(),
                        new Class<?>[] {listenerType},
                        (ignoredProxy, ignoredMethod, ignoredArgs) -> {
                            try {
                                final Method setNeedBind =
                                        ReflectAccess.findMethod(extension.getClass(), SET_NEED_BIND, boolean.class);
                                if (setNeedBind != null) {
                                    invoke(setNeedBind, extension, Boolean.TRUE);
                                }
                                refresh(context, false);
                            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                                // Best-effort canvas refresh on Undo/Redo replay.
                            }
                            return null;
                        });
                invoke(method, undoable, proxy);
                return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return;
            }
        }
    }

    private static void validatePoints(final List<Point2> points) {
        if (points.size() < MIN_CURVE_POINTS || points.size() > MAX_CURVE_POINTS) {
            throw new IllegalArgumentException(
                    "points must contain between " + MIN_CURVE_POINTS + " and " + MAX_CURVE_POINTS + " entries");
        }
        for (final Point2 pt : points) {
            if (pt == null || !Float.isFinite(pt.x()) || !Float.isFinite(pt.y())) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
        }
    }

    private static Object selectCurve(final List<?> curves, final Optional<String> curveId)
            throws ReflectiveOperationException {
        if (curves.isEmpty()) {
            throw new IllegalArgumentException(MISSING_CURVE);
        }
        if (curveId != null && curveId.isPresent()) {
            final String targetCurveId = curveId.get();
            for (final Object curve : curves) {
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

    private static void rebind(final Context context, final Object extension) throws ReflectiveOperationException {
        final Class<?> modelType = type(context.loader(), MODEL);
        invoke(context.extType().getMethod(RESET_TARGET_POINTS, modelType), extension, context.model());
        invoke(context.extType().getMethod(BIND, modelType), extension, context.model());
    }

    private static Object resolveBindMethod(final ClassLoader loader, final String name)
            throws ReflectiveOperationException {
        final Class<?> enumType = type(loader, BIND_METHOD);
        final Object[] constants = enumType.getEnumConstants();
        if (constants == null) throw new IllegalStateException(HOST_FAILURE);
        for (final Object constant : constants) {
            if (constant.toString().equals(name)) return constant;
        }
        throw new IllegalArgumentException("Unsupported bindMethod: " + name);
    }

    private static Object findControllerExtension(final Object meshSource, final Class<?> extType)
            throws ReflectiveOperationException {
        for (final Object ext : list(meshSource, GET_EXTENSIONS)) {
            if (extType.isInstance(ext)) return ext;
        }
        return null;
    }

    private static DeformPathService.PathSet readPathSet(final String artMeshId, final Object extension)
            throws ReflectiveOperationException {
        final int editLevel = ((Number) call(extension, GET_EDIT_LEVEL)).intValue();
        final int maxBindCount = ((Number) call(extension, GET_MAX_BIND_COUNT)).intValue();
        final Object bindMethod = call(extension, GET_BIND_METHOD);
        final List<DeformPathService.Curve> curves = new ArrayList<>();
        for (final Object curve : list(extension, GET_CONTROL_CURVES)) {
            curves.add(readCurve(curve));
        }
        return new DeformPathService.PathSet(
                artMeshId,
                editLevel,
                maxBindCount,
                bindMethod == null ? DEFAULT_BIND_METHOD_NAME : bindMethod.toString(),
                curves);
    }

    private static DeformPathService.Curve readCurve(final Object curve) throws ReflectiveOperationException {
        final String curveId = guidString(call(curve, GET_CURVE_GUID));
        final boolean open = Boolean.TRUE.equals(call(curve, IS_OPEN));
        final float lineWidth = ((Number) call(curve, GET_LINE_WIDTH)).floatValue();
        final float hardness = ((Number) call(curve, GET_LINE_HARDNESS)).floatValue();
        final List<DeformPathService.ControlPoint> points = new ArrayList<>();
        for (final Object pt : list(curve, GET_CURVE_POINTS)) {
            final String ptId = guidString(call(pt, GET_CTRL_PT_ID));
            final Object pos = call(pt, GET_POS_DEFAULT);
            final float x = pos == null ? 0.0f : ((Number) call(pos, GET_X)).floatValue();
            final float y = pos == null ? 0.0f : ((Number) call(pos, GET_Y)).floatValue();
            final boolean corner = Boolean.TRUE.equals(call(pt, IS_CORNER));
            points.add(new DeformPathService.ControlPoint(ptId, x, y, corner));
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

    private static Object find(final List<?> meshes, final String targetId) throws ReflectiveOperationException {
        Object found = null;
        for (final Object mesh : meshes) {
            if (!targetId.equals(id(mesh))) continue;
            if (found != null) throw new IllegalArgumentException(MISSING_TARGET);
            found = mesh;
        }
        if (found == null) throw new IllegalArgumentException(MISSING_TARGET);
        return found;
    }

    private static String id(final Object meshSource) throws ReflectiveOperationException {
        final Object id = call(meshSource, GET_ID);
        return id == null ? "" : String.valueOf(call(id, ID_STRING));
    }

    private static List<?> list(final Object receiver, final String getter) throws ReflectiveOperationException {
        final Object value = call(receiver, getter);
        return value instanceof List<?> items ? items : List.of();
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Object call(final Object receiver, final String methodName) throws ReflectiveOperationException {
        final Method method = ReflectAccess.findMethod(receiver.getClass(), methodName);
        if (method == null) throw new NoSuchMethodException(methodName);
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... args)
            throws ReflectiveOperationException {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw wrapped;
        }
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException(WRONG_THREAD);
    }

    @FunctionalInterface
    private interface EditOperation<T> {
        T apply(Object groupUndo) throws ReflectiveOperationException;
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
