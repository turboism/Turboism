package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.SwingUtilities;

/** Bridges native Cubism Deform Path ({@code CControllerExtension}) inspect, create, and remove calls. */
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
    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String COMPANION = "Companion";
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String IS_EDITING = "isEditing";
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
    private static final String SET_ASSIGNED_CURVE = "setAssignedCurve";
    private static final String IS_CORNER = "isCorner";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";
    private static final String REFRESH = "updateModelInstances";
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String REPAINT = "repaintCanvas";
    private static final String UNAVAILABLE = "Native Deform Path service is unavailable";
    private static final String WRONG_THREAD = "Deform Path operations require the Editor UI thread";
    private static final String MISSING_TARGET = "The target ArtMesh identity is absent or ambiguous";
    private static final String MISSING_CURVE = "The target Deform Path curveId was not found";
    private static final String LOCKED_TARGET = "Deform Path edits require an unlocked ArtMesh";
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

    /** Inspects native Deform Path extensions on one ArtMesh or across the active model. */
    public static DeformPathService.Inspection inspect(final Optional<String> artMeshId) {
        requireUi();
        try {
            final Context context = context();
            final List<?> meshes = list(context.source(), ALL_MESHES);
            final List<?> targets = artMeshId.isPresent() ? List.of(find(meshes, artMeshId.get())) : meshes;
            final List<DeformPathService.PathSet> pathSets = new ArrayList<>();
            for (Object meshSource : targets) {
                final Object extension = findControllerExtension(meshSource, context.extType());
                if (extension == null) continue;
                pathSets.add(readPathSet(id(meshSource), extension));
            }
            return new DeformPathService.Inspection(true, pathSets);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return DeformPathService.unavailable().inspect(artMeshId);
        }
    }

    /** Creates a native Deform Path curve and binds it to the target ArtMesh. */
    public static DeformPathService.CreatedCurve create(final DeformPathService.CreateRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        if (request.artMeshId().isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        if (request.points().size() < MIN_CURVE_POINTS || request.points().size() > MAX_CURVE_POINTS) {
            throw new IllegalArgumentException(
                    "points must contain between " + MIN_CURVE_POINTS + " and " + MAX_CURVE_POINTS + " entries");
        }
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
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))) throw new IllegalArgumentException(LOCKED_TARGET);

            Object extension = findControllerExtension(meshSource, context.extType());
            if (extension == null) {
                extension = context.extType()
                        .getConstructor(type(context.loader(), CONTROLLABLE_SOURCE))
                        .newInstance(meshSource);
                invoke(
                        meshSource
                                .getClass()
                                .getMethod(ADD_EXTENSION, type(context.loader(), EXTENSION_BASE), int.class),
                        meshSource,
                        extension,
                        0);
            }

            invoke(context.extType().getMethod(SET_EDIT_LEVEL, int.class), extension, request.editLevel());
            final Object bindEnum = resolveBindMethod(context.loader(), request.bindMethod());
            invoke(context.extType().getMethod(SET_BIND_METHOD, bindEnum.getClass()), extension, bindEnum);

            final Class<?> curveType = type(context.loader(), CONTROLLER_CURVE);
            final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
            final Class<?> vecType = type(context.loader(), VECTOR2);
            final Object curve = curveType.getConstructor().newInstance();
            invoke(curveType.getMethod(SET_OPEN, boolean.class), curve, request.open());
            invoke(curveType.getMethod(SET_LINE_WIDTH, float.class), curve, request.lineWidth());
            invoke(curveType.getMethod(SET_LINE_HARDNESS, float.class), curve, request.lineHardnessPercent());

            @SuppressWarnings("unchecked")
            final List<Object> allPoints = (List<Object>) call(extension, GET_CONTROL_POINTS);
            @SuppressWarnings("unchecked")
            final List<Object> allCurves = (List<Object>) call(extension, GET_CONTROL_CURVES);
            final Method addPointAt = curveType.getMethod(ADD_CURVE_POINT_AT, pointType, int.class);
            final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);
            final Method setAssignedCurve = pointType.getMethod(SET_ASSIGNED_CURVE, curveType);

            int index = 0;
            for (Point2 pt : request.points()) {
                final Object ctrlPt =
                        pointType.getConstructor(context.extType()).newInstance(extension);
                final Object vec =
                        vecType.getConstructor(float.class, float.class).newInstance(pt.x(), pt.y());
                invoke(setPosDefault, ctrlPt, vec);
                invoke(setAssignedCurve, ctrlPt, curve);
                allPoints.add(ctrlPt);
                invoke(addPointAt, curve, ctrlPt, index++);
            }
            allCurves.add(curve);
            rebind(context, extension);
            refresh(context);

            final DeformPathService.Curve snapshot = readCurve(curve);
            return new DeformPathService.CreatedCurve(request.artMeshId(), snapshot.id(), snapshot.points());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Removes one Deform Path curve or the entire Deform Path extension from an ArtMesh. */
    public static DeformPathService.RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
        requireUi();
        if (artMeshId == null || artMeshId.isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object meshSource = find(list(context.source(), ALL_MESHES), artMeshId);
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))) throw new IllegalArgumentException(LOCKED_TARGET);

            final Object extension = findControllerExtension(meshSource, context.extType());
            if (extension == null) {
                if (curveId.isPresent()) throw new IllegalArgumentException(MISSING_CURVE);
                return new DeformPathService.RemoveResult(artMeshId, 0, false);
            }
            final List<?> curves = list(extension, GET_CONTROL_CURVES);
            if (curveId.isEmpty()) {
                final int removed = curves.size();
                invoke(
                        meshSource.getClass().getMethod(REMOVE_EXTENSION, type(context.loader(), EXTENSION_BASE)),
                        meshSource,
                        extension);
                refresh(context);
                return new DeformPathService.RemoveResult(artMeshId, removed, true);
            }
            final String targetCurveId = curveId.get();
            Object matched = null;
            for (Object curve : curves) {
                if (targetCurveId.equals(guidString(call(curve, GET_CURVE_GUID)))) {
                    matched = curve;
                    break;
                }
            }
            if (matched == null) throw new IllegalArgumentException(MISSING_CURVE);
            invoke(context.extType().getMethod(DELETE_CURVE, matched.getClass()), extension, matched);
            final boolean extensionRemoved;
            if (list(extension, GET_CONTROL_CURVES).isEmpty()) {
                invoke(
                        meshSource.getClass().getMethod(REMOVE_EXTENSION, type(context.loader(), EXTENSION_BASE)),
                        meshSource,
                        extension);
                extensionRemoved = true;
            } else {
                rebind(context, extension);
                extensionRemoved = false;
            }
            refresh(context);
            return new DeformPathService.RemoveResult(artMeshId, 1, extensionRemoved);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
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

    private static Object findControllerExtension(final Object meshSource, final Class<?> extType)
            throws ReflectiveOperationException {
        for (Object ext : list(meshSource, GET_EXTENSIONS)) {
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
        for (Object curve : list(extension, GET_CONTROL_CURVES)) {
            curves.add(readCurve(curve));
        }
        return new DeformPathService.PathSet(
                artMeshId,
                editLevel,
                maxBindCount,
                bindMethod == null ? "LINE_AND_DIRECTION" : bindMethod.toString(),
                curves);
    }

    private static DeformPathService.Curve readCurve(final Object curve) throws ReflectiveOperationException {
        final String curveId = guidString(call(curve, GET_CURVE_GUID));
        final boolean open = Boolean.TRUE.equals(call(curve, IS_OPEN));
        final float lineWidth = ((Number) call(curve, GET_LINE_WIDTH)).floatValue();
        final float hardness = ((Number) call(curve, GET_LINE_HARDNESS)).floatValue();
        final List<DeformPathService.ControlPoint> points = new ArrayList<>();
        for (Object pt : list(curve, GET_CURVE_POINTS)) {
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
        return guid == null ? "" : guid.toString();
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
        final Object model = call(call(app, CURRENT_VIEW), GET_MODEL);
        return new Context(loader, app, mode, model, call(model, GET_SOURCE), type(loader, CONTROLLER_EXT));
    }

    private static void refresh(final Context context) throws ReflectiveOperationException {
        call(context.source(), REFRESH);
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

    private record Context(
            ClassLoader loader, Object app, Object mode, Object model, Object source, Class<?> extType) {}
}
