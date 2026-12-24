package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Session-bound bridge invoking native Cubism Deform Path ({@code CControllerExtension}) inspect,
 * create, keyform curve update/deformation, and remove operations through
 * {@link EditorAuthoringWriter} and {@link EditorAuthoringTransactionCoordinator}.
 */
public final class NativeDeformPathBridge implements DeformPathService {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String CONTROLLABLE_SOURCE = "com.live2d.cubism.doc.model.ACParameterControllableSource";
    private static final String ART_MESH_SOURCE_INTERNAL =
            "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    private static final String WARP_DEFORMER_SOURCE = "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource";
    private static final String EXTENSION_BASE = "com.live2d.cubism.doc.model.extension.ACExtension";
    private static final String CONTROLLER_EXT =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension";
    private static final String CONTROLLER_CURVE = "com.live2d.cubism.doc.model.extension.controller.CControllerCurve";
    private static final String CONTROLLER_POINT = "com.live2d.cubism.doc.model.extension.controller.CControllerPoint";
    private static final String CONTROLLER_EFFECT =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension$Effect";
    private static final String BIND_METHOD =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension$BindMethod";
    private static final String POINT_CURVE = "com.live2d.graphics.curve.CPointCurve";
    private static final String POINT_CURVE_PT = "com.live2d.graphics.curve.CPointCurve$CCurvePt";
    private static final String POINT_REF = "com.live2d.doc.selection.IPointRef";
    private static final String POINT_REF_EX = "com.live2d.doc.selection.IPointRefEx";
    private static final String KEYFORM_GRID_ACCESS_KEY =
            "com.live2d.cubism.doc.model.interpolator.KeyformGridAccessKey";
    private static final String FORM_GUID = "com.live2d.type.CFormGuid";
    private static final String VECTOR2 = "com.live2d.graphics3d.type.GVector2";
    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String UNDOABLE_BASE = "com.live2d.undo.ACUndoable";
    private static final String SIMPLE_UNDO = "com.live2d.undo.SimpleUndo";
    private static final String COPYABLE = "com.live2d.core.ICopyable";
    private static final String COMPANION = "Companion";
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String POINT_REF_INIT_METHOD = hostSymbol("nativeDeformPathBridge.pointRefInitMethod");
    private static final String POINT_REF_CLEAR_METHOD = hostSymbol("nativeDeformPathBridge.pointRefClearMethod");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String GET_HANDLER = "getHandler";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String ALL_DEFORMERS = "getAllDeformers";
    private static final String GET_UUID_STRING = "getUuidString";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String IS_EDITING = "isEditing";
    private static final String ADD_EDIT = "addEdit";
    private static final String ADD_UNDO_REDO_LISTENER = "addUndoRedoListener";
    private static final String CREATE_UNDO_KEYFORM = "createUndo_forKeyformEdit";
    private static final String IS_LOCKED = "isLockedInHierarchy";
    private static final String GET_EXTENSIONS = "getExtensions";
    private static final String ADD_EXTENSION = "addExtension";
    private static final String REMOVE_EXTENSION = "removeExtension";
    private static final String GET_CONTROL_POINTS = "getControlPoints";
    private static final String GET_CONTROL_CURVES = "getControlCurves";
    private static final String GET_TARGET_POINTS = "getTargetPoints";
    private static final String GET_POINT = "getPoint";
    private static final String GET_EFFECTS = "getEffects";
    private static final String GET_WEIGHT = "getWeight";
    private static final String GET_DST_TARGET_PT_POS = "getDstTargetPtPosOnCanvas";
    private static final String GET_COMPATIBLE_POINT_REF_EX = "getCompatiblePointRefEx";
    private static final String GET_POINT_REF_EX = "getPointRefEx";
    private static final String GET_POINT_IN_TRIANGLE = "getPointInTriangle";
    private static final String GET_POSITIONS = "getPositions";
    private static final String GET_DEFAULT_KEYFORM = "getDefaultKeyForm";
    private static final String GET_KEYFORM = "getKeyForm";
    private static final String GET_KEYFORM_GRID_SOURCE = "getKeyformGridSource";
    private static final String GET_KEYFORM_BINDINGS = "getKeyformBindings";
    private static final String GET_KEYFORMS_ON_GRID = "getKeyformsOnGrid";
    private static final String GET_PARAMETER_GUID = "getParameterGuid";
    private static final String GET_PARAMETER_ID = "getParameterId";
    private static final String GET_PARAMETER = "getParameter";
    private static final String GET_DEFAULT_VALUE = "getDefaultValue";
    private static final String GET_VALUE = "getValue";
    private static final String SET_UPDATED = "setUpdated";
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
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String REPAINT = "repaintCanvas";
    private static final String CREATE_OPERATION_ID = "cubism.deform-path.create";
    private static final String UPDATE_OPERATION_ID = "cubism.deform-path.update";
    private static final String REMOVE_OPERATION_ID = "cubism.deform-path.remove";
    private static final String CREATE_REFUSAL_LABEL = "DeformPath.create";
    private static final String UPDATE_REFUSAL_LABEL = "DeformPath.update";
    private static final String REMOVE_REFUSAL_LABEL = "DeformPath.remove";
    private static final String UNDO_LABEL = "Turboism Deform Path";
    private static final String DEFAULT_BIND_METHOD_NAME = "LINE_AND_DIRECTION";
    private static final String UNAVAILABLE = "Native Deform Path service is unavailable";
    private static final String WARP_BINDING_UNSUPPORTED =
            "Native Deform Path binding on WarpDeformer is unsupported on this Cubism host";
    private static final String KEYFORM_CURVE_UNSUPPORTED =
            "Native Deform Path keyform curve deformation API is unavailable on this Cubism host";
    private static final String WRONG_THREAD = "Deform Path operations require the Editor UI thread";
    private static final String MISSING_TARGET = "The target Deform Path object identity is absent or ambiguous";
    private static final String MISSING_CURVE = "The target Deform Path curveId was not found";
    private static final String LOCKED_TARGET = "Deform Path edits require an unlocked target";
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
    private static final float COORD_EPSILON = 1e-4f;
    private static final float POINT_EPSILON = 1e-3f;

    private static final Set<EditorRefreshRequirement> DEFORM_PATH_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private static final Map<ClassLoader, Boolean> WARP_BINDING_SUPPORT_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private final ClassLoader hostLoader;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;

    /**
     * Creates a session-bound Deform Path bridge backed by the verified host classloader and the
     * session's authoring writer and transaction coordinator.
     *
     * @param hostLoader verified host classloader
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     */
    public NativeDeformPathBridge(
            final ClassLoader hostLoader,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
    }

    /** Inspects native Deform Path extensions on one ArtMesh or across all ArtMeshes. */
    @Override
    public DeformPathService.Inspection inspect(final Optional<String> artMeshId) {
        final Optional<Target> target = artMeshId == null ? Optional.empty() : artMeshId.map(Target::artMesh);
        final TargetInspection inspected = inspectTarget(new InspectRequest(target, List.of()));
        if (!inspected.available()) {
            return new Inspection(false, List.of());
        }
        final List<PathSet> pathSets = inspected.pathSets().stream()
                .filter(set -> set.target().type() == TargetType.ART_MESH)
                .map(set -> new PathSet(
                        set.target().id(), set.editLevel(), set.maxBindCount(), set.bindMethod(), set.curves()))
                .toList();
        return new Inspection(true, pathSets);
    }

    /** Inspects native Deform Path extensions on one or all supported targets at optional keyform coordinates. */
    @Override
    public DeformPathService.TargetInspection inspectTarget(final DeformPathService.InspectRequest request) {
        requireUi();
        final InspectRequest checked = request == null ? InspectRequest.all() : request;
        validateCoordinates(checked.coordinates());
        try {
            final Context context = context();
            final List<ResolvedTarget> targets = checked.target().isPresent()
                    ? List.of(resolveTarget(context, checked.target().get()))
                    : allTargets(context);
            final List<TargetPathSet> pathSets = new ArrayList<>();
            for (final ResolvedTarget resolved : targets) {
                final Object extension = findControllerExtension(resolved.source(), context.extType());
                if (extension == null) {
                    continue;
                }
                final Object form = checked.coordinates().isEmpty()
                        ? null
                        : resolveKeyform(context, resolved.source(), checked.coordinates())
                                .form();
                pathSets.add(readTargetPathSet(context, resolved.target(), extension, form));
            }
            return new TargetInspection(true, pathSets);
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (UnsupportedOperationException unsupported) {
            if (!checked.coordinates().isEmpty()) {
                throw unsupported;
            }
            return DeformPathService.unavailable().inspectTarget(checked);
        } catch (ReflectiveOperationException | LinkageError failure) {
            return DeformPathService.unavailable().inspectTarget(checked);
        }
    }

    /** Creates a native Deform Path curve and binds it to the target ArtMesh through the authoring writer. */
    @Override
    public DeformPathService.CreatedCurve create(final DeformPathService.CreateRequest request) {
        Objects.requireNonNull(request, "request");
        final TargetCreatedCurve created = createTarget(new TargetCreateRequest(
                Target.artMesh(request.artMeshId()),
                request.points(),
                request.open(),
                request.lineWidth(),
                request.lineHardnessPercent(),
                request.editLevel(),
                request.bindMethod()));
        return new CreatedCurve(created.target().id(), created.curveId(), created.points());
    }

    /** Creates a native Deform Path curve and binds it to the target ArtMesh or Warp Deformer. */
    @Override
    public DeformPathService.TargetCreatedCurve createTarget(final DeformPathService.TargetCreateRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateTarget(request.target());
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
            requireNotBusy(context);
            final ResolvedTarget resolved = resolveTarget(context, request.target());
            requireUnlocked(resolved.source());
            if (request.target().type() == TargetType.WARP_DEFORMER) {
                requireWarpDeformerBindingSupported(context.loader());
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
            final Method setOpen = curveType.getMethod(SET_OPEN, boolean.class);
            final Method setLineWidth = curveType.getMethod(SET_LINE_WIDTH, float.class);
            final Method setLineHardness = curveType.getMethod(SET_LINE_HARDNESS, float.class);
            final Constructor<?> extCtor = context.extType().getConstructor(controllableType);
            final Constructor<?> curveCtor = curveType.getConstructor();
            final Constructor<?> pointCtor = pointType.getConstructor(context.extType());
            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);

            final Object existing = findControllerExtension(resolved.source(), context.extType());
            final boolean createdExtension = existing == null;
            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<TargetCreatedCurve> createdRef = new AtomicReference<>();

            authoringWriter.apply(EditorAuthoringWrite.of(CREATE_OPERATION_ID, UNDO_LABEL)
                    .subject(subjectId(request.target()))
                    .refusalLabel(CREATE_REFUSAL_LABEL)
                    .admit((edit, transactionLabel) -> {
                        if (edit == null) {
                            throw new IllegalStateException(UNDO_REJECTED);
                        }
                        editRef.set(edit);
                        if (!createdExtension) {
                            try {
                                admitExtensionSnapshotUndo(context, edit, existing, transactionLabel);
                            } catch (ReflectiveOperationException | LinkageError failure) {
                                throw new IllegalStateException(HOST_FAILURE, failure);
                            }
                        }
                    })
                    .mutate(() -> {
                        try {
                            final Object extension =
                                    createdExtension ? extCtor.newInstance(resolved.source()) : existing;
                            invoke(setEditLevel, extension, request.editLevel());
                            invoke(setBindMethod, extension, bindEnum);

                            final Object curve = curveCtor.newInstance();
                            invoke(setOpen, curve, request.open());
                            invoke(setLineWidth, curve, request.lineWidth());
                            invoke(setLineHardness, curve, request.lineHardnessPercent());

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
                                final Object handler = call(resolved.source(), GET_HANDLER);
                                final Method addExtension =
                                        handler.getClass().getMethod(ADD_EXTENSION, extensionBaseType, int.class);
                                final Object addUndo = invoke(addExtension, handler, extension, 0);
                                attachUndoRefreshListener(context, addUndo, extension);
                                admitUndoEntry(context.loader(), editRef.get(), addUndo);
                            }

                            rebind(context, extension);

                            final Curve snapshot = readCurve(context, curve, null);
                            createdRef.set(new TargetCreatedCurve(request.target(), snapshot.id(), snapshot.points()));
                        } catch (ReflectiveOperationException | LinkageError failure) {
                            throw new IllegalStateException(HOST_FAILURE, failure);
                        }
                    })
                    .verifyApplied(() -> {
                        final TargetCreatedCurve created = createdRef.get();
                        return created != null && curveExists(context, resolved.source(), created.curveId());
                    })
                    .restored(() -> {
                        final TargetCreatedCurve created = createdRef.get();
                        final boolean stateRestored = created == null
                                ? !createdExtension || findExtensionSafe(resolved.source(), context.extType()) == null
                                : !curveExists(context, resolved.source(), created.curveId());
                        return stateRestored && authoringCoordinator.ambientGroupUndoApplied();
                    })
                    .refresh(DEFORM_PATH_REFRESH)
                    .build());

            return Objects.requireNonNull(createdRef.get(), "createdCurve");
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /** Updates default-keyform control-point positions for one Deform Path curve on an ArtMesh. */
    @Override
    public DeformPathService.UpdatedCurve updatePoints(final DeformPathService.UpdatePointsRequest request) {
        Objects.requireNonNull(request, "request");
        final TargetUpdatedCurve updated = updateTargetPoints(new TargetUpdatePointsRequest(
                Target.artMesh(request.artMeshId()), request.curveId(), request.points(), List.of(), false));
        return new UpdatedCurve(updated.target().id(), updated.curveId(), updated.points());
    }

    /**
     * Updates control-point positions for one Deform Path curve on a target at default or
     * non-default keyform coordinates, optionally propagating native curve deformation.
     */
    @Override
    public DeformPathService.TargetUpdatedCurve updateTargetPoints(
            final DeformPathService.TargetUpdatePointsRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateTarget(request.target());
        validatePoints(request.points());
        validateCoordinates(request.coordinates());
        try {
            final Context context = context();
            requireNotBusy(context);
            final ResolvedTarget resolved = resolveTarget(context, request.target());
            requireUnlocked(resolved.source());

            final Object extension = findControllerExtension(resolved.source(), context.extType());
            if (extension == null) {
                throw new IllegalArgumentException(MISSING_CURVE);
            }
            final Object curve = selectCurve(list(extension, GET_CONTROL_CURVES), request.curveId());
            final List<?> curvePoints = list(curve, GET_CURVE_POINTS);
            if (curvePoints.size() != request.points().size()) {
                throw new IllegalArgumentException("points count must match curve control point count "
                        + curvePoints.size() + " (got " + request.points().size() + ")");
            }

            final boolean hasCoords = !request.coordinates().isEmpty();
            final boolean propagate = request.propagateDeformation() || hasCoords;
            if (request.target().type() == TargetType.WARP_DEFORMER) {
                requireWarpDeformerBindingSupported(context.loader());
            }

            if (!propagate) {
                return updateDefaultControlPointsOnly(
                        context, request, resolved.source(), extension, curve, curvePoints);
            }
            return updateAndPropagateCurve(context, request, resolved.source(), extension, curve, curvePoints);
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    private TargetUpdatedCurve updateDefaultControlPointsOnly(
            final Context context,
            final TargetUpdatePointsRequest request,
            final Object targetSource,
            final Object extension,
            final Object curve,
            final List<?> curvePoints)
            throws ReflectiveOperationException {
        final Class<?> pointType = type(context.loader(), CONTROLLER_POINT);
        final Class<?> vecType = type(context.loader(), VECTOR2);
        final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);
        final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);

        final Curve beforeCurve = readCurve(context, curve, null);
        final List<Point2> beforePoints = toPoint2List(beforeCurve.points());
        final String curveId = beforeCurve.id();
        final AtomicReference<TargetUpdatedCurve> updatedRef = new AtomicReference<>();

        authoringWriter.apply(EditorAuthoringWrite.of(UPDATE_OPERATION_ID, UNDO_LABEL)
                .subject(subjectId(request.target()))
                .refusalLabel(UPDATE_REFUSAL_LABEL)
                .admit((edit, transactionLabel) -> {
                    if (edit == null) {
                        throw new IllegalStateException(UNDO_REJECTED);
                    }
                    try {
                        admitExtensionSnapshotUndo(context, edit, extension, transactionLabel);
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .mutate(() -> {
                    try {
                        for (int i = 0; i < curvePoints.size(); i++) {
                            final Point2 pt = request.points().get(i);
                            invoke(setPosDefault, curvePoints.get(i), vecCtor.newInstance(pt.x(), pt.y()));
                        }
                        rebind(context, extension);

                        final Curve snapshot = readCurve(context, curve, null);
                        updatedRef.set(new TargetUpdatedCurve(request.target(), snapshot.id(), snapshot.points(), 0));
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .verifyApplied(() -> {
                    final TargetUpdatedCurve updated = updatedRef.get();
                    return updated != null && pointsMatch(toPoint2List(updated.points()), request.points());
                })
                .restored(() -> {
                    final List<Point2> current = readCurvePointsSafe(context, targetSource, curveId, null);
                    return current != null
                            && pointsMatch(current, beforePoints)
                            && authoringCoordinator.ambientGroupUndoApplied();
                })
                .refresh(DEFORM_PATH_REFRESH)
                .build());

        return Objects.requireNonNull(updatedRef.get(), "updatedCurve");
    }

    private TargetUpdatedCurve updateAndPropagateCurve(
            final Context context,
            final TargetUpdatePointsRequest request,
            final Object targetSource,
            final Object extension,
            final Object curve,
            final List<?> curvePoints)
            throws ReflectiveOperationException {
        final ResolvedKeyform resolvedKeyform = resolveKeyform(context, targetSource, request.coordinates());
        final Object targetForm = resolvedKeyform.form();
        final CurveDeformationHandles handles =
                resolveCurveDeformationHandles(context.loader(), targetSource, targetForm);

        final Curve beforeCurve = readCurve(context, curve, resolvedKeyform.isDefault() ? null : targetForm);
        final List<Point2> srcCtrlPoints = toPoint2List(beforeCurve.points());
        final String curveId = beforeCurve.id();
        final AtomicReference<TargetUpdatedCurve> updatedRef = new AtomicReference<>();
        final AtomicInteger affectedCount = new AtomicInteger(0);

        authoringWriter.apply(EditorAuthoringWrite.of(UPDATE_OPERATION_ID, UNDO_LABEL)
                .subject(subjectId(request.target()))
                .refusalLabel(UPDATE_REFUSAL_LABEL)
                .admit((edit, transactionLabel) -> {
                    if (edit == null) {
                        throw new IllegalStateException(UNDO_REJECTED);
                    }
                    try {
                        final Object handler = call(targetSource, GET_HANDLER);
                        final Object keyformUndo =
                                invoke(handles.createUndoForKeyformEdit(), handler, transactionLabel);
                        admitUndoEntry(context.loader(), edit, keyformUndo);
                        admitExtensionSnapshotUndo(context, edit, extension, transactionLabel);
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .mutate(() -> {
                    try {
                        if (list(extension, GET_TARGET_POINTS).isEmpty()) {
                            rebind(context, extension);
                        }
                        final boolean isOpen = Boolean.TRUE.equals(call(curve, IS_OPEN));
                        final Object srcPointCurve = buildPointCurve(handles, curvePoints, srcCtrlPoints, isOpen);
                        final Object dstPointCurve = buildPointCurve(handles, curvePoints, request.points(), isOpen);

                        final List<Object> preparedRefs =
                                prepareControllerPointRefs(context.model(), handles, curvePoints, request.points());
                        try {
                            final int moved = applyNativeCurveEffects(
                                    context,
                                    handles,
                                    extension,
                                    targetForm,
                                    srcPointCurve,
                                    dstPointCurve,
                                    curvePoints,
                                    curve);
                            affectedCount.set(moved);
                        } finally {
                            cleanupControllerPointRefs(handles, preparedRefs);
                        }

                        if (handles.setUpdated() != null) {
                            invoke(handles.setUpdated(), targetForm);
                        }
                        if (resolvedKeyform.isDefault()) {
                            for (int i = 0; i < curvePoints.size(); i++) {
                                final Point2 pt = request.points().get(i);
                                invoke(
                                        handles.setPosDefault(),
                                        curvePoints.get(i),
                                        handles.vecCtor().newInstance(pt.x(), pt.y()));
                            }
                            rebind(context, extension);
                        }

                        final Curve snapshot =
                                readCurve(context, curve, resolvedKeyform.isDefault() ? null : targetForm);
                        updatedRef.set(new TargetUpdatedCurve(
                                request.target(), snapshot.id(), snapshot.points(), affectedCount.get()));
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(HOST_FAILURE, failure);
                    }
                })
                .verifyApplied(() -> updatedRef.get() != null
                        && (affectedCount.get() > 0 || pointsMatch(srcCtrlPoints, request.points())))
                .restored(() -> {
                    final List<Point2> current = readCurvePointsSafe(
                            context, targetSource, curveId, resolvedKeyform.isDefault() ? null : targetForm);
                    return current != null
                            && pointsMatch(current, srcCtrlPoints)
                            && authoringCoordinator.ambientGroupUndoApplied();
                })
                .refresh(DEFORM_PATH_REFRESH)
                .build());

        return Objects.requireNonNull(updatedRef.get(), "updatedCurve");
    }

    /** Removes one Deform Path curve or the entire Deform Path extension from an ArtMesh. */
    @Override
    public DeformPathService.RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
        if (artMeshId == null || artMeshId.isBlank()) {
            throw new IllegalArgumentException("artMeshId is required");
        }
        final TargetRemoveResult removed = removeTarget(Target.artMesh(artMeshId), curveId);
        return new RemoveResult(removed.target().id(), removed.removedCurves(), removed.extensionRemoved());
    }

    /** Removes one Deform Path curve or the entire Deform Path extension from a supported target. */
    @Override
    public DeformPathService.TargetRemoveResult removeTarget(
            final DeformPathService.Target target, final Optional<String> curveId) {
        requireUi();
        validateTarget(target);
        final Optional<String> requestedCurve = curveId == null ? Optional.empty() : curveId;
        try {
            final Context context = context();
            requireNotBusy(context);
            final ResolvedTarget resolved = resolveTarget(context, target);
            requireUnlocked(resolved.source());

            final Object extension = findControllerExtension(resolved.source(), context.extType());
            if (extension == null) {
                if (requestedCurve.isPresent()) {
                    throw new IllegalArgumentException(MISSING_CURVE);
                }
                return new TargetRemoveResult(target, 0, false);
            }
            final List<?> curves = list(extension, GET_CONTROL_CURVES);
            final Class<?> extensionBaseType = type(context.loader(), EXTENSION_BASE);

            final boolean removingExtension;
            final Object matchedCurve;
            final int removedCount;
            if (requestedCurve.isEmpty()) {
                removingExtension = true;
                matchedCurve = null;
                removedCount = curves.size();
            } else {
                matchedCurve = selectCurve(curves, requestedCurve);
                removingExtension = curves.size() == 1;
                removedCount = 1;
            }

            if (!removingExtension && target.type() == TargetType.WARP_DEFORMER) {
                requireWarpDeformerBindingSupported(context.loader());
            }

            final Method deleteCurve =
                    removingExtension ? null : context.extType().getMethod(DELETE_CURVE, matchedCurve.getClass());
            final int beforeCurveCount = curves.size();
            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<TargetRemoveResult> resultRef = new AtomicReference<>();

            authoringWriter.apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, UNDO_LABEL)
                    .subject(subjectId(target))
                    .refusalLabel(REMOVE_REFUSAL_LABEL)
                    .admit((edit, transactionLabel) -> {
                        if (edit == null) {
                            throw new IllegalStateException(UNDO_REJECTED);
                        }
                        editRef.set(edit);
                        if (!removingExtension) {
                            try {
                                admitExtensionSnapshotUndo(context, edit, extension, transactionLabel);
                            } catch (ReflectiveOperationException | LinkageError failure) {
                                throw new IllegalStateException(HOST_FAILURE, failure);
                            }
                        }
                    })
                    .mutate(() -> {
                        try {
                            if (removingExtension) {
                                final Object handler = call(resolved.source(), GET_HANDLER);
                                final Method removeExtension =
                                        handler.getClass().getMethod(REMOVE_EXTENSION, extensionBaseType);
                                final Object removeUndo = invoke(removeExtension, handler, extension);
                                attachUndoRefreshListener(context, removeUndo, extension);
                                admitUndoEntry(context.loader(), editRef.get(), removeUndo);
                                resultRef.set(new TargetRemoveResult(target, removedCount, true));
                            } else {
                                invoke(deleteCurve, extension, matchedCurve);
                                rebind(context, extension);
                                resultRef.set(new TargetRemoveResult(target, removedCount, false));
                            }
                        } catch (ReflectiveOperationException | LinkageError failure) {
                            throw new IllegalStateException(HOST_FAILURE, failure);
                        }
                    })
                    .verifyApplied(() -> {
                        final Object currentExt = findExtensionSafe(resolved.source(), context.extType());
                        if (removingExtension) {
                            return currentExt == null;
                        }
                        return currentExt != null && curveCountSafe(currentExt) == beforeCurveCount - 1;
                    })
                    .restored(() -> {
                        final Object currentExt = findExtensionSafe(resolved.source(), context.extType());
                        return currentExt != null
                                && curveCountSafe(currentExt) == beforeCurveCount
                                && authoringCoordinator.ambientGroupUndoApplied();
                    })
                    .refresh(DEFORM_PATH_REFRESH)
                    .build());

            return Objects.requireNonNull(resultRef.get(), "removeResult");
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            throw failure;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException(HOST_FAILURE, failure);
        }
    }

    /**
     * Checks whether the host's {@code CControllerExtension.resetTargetPoints(CModel)} avoids
     * casting {@code owner} to {@code CArtMeshSource}. Fails closed when bytecode cannot be read
     * or contains a {@code CHECKCAST CArtMeshSource} instruction.
     */
    static boolean isWarpDeformerBindingSupported(final ClassLoader loader) {
        return WARP_BINDING_SUPPORT_CACHE.computeIfAbsent(loader, NativeDeformPathBridge::inspectResetTargetPointsSafe);
    }

    private static void requireWarpDeformerBindingSupported(final ClassLoader loader) {
        if (!isWarpDeformerBindingSupported(loader)) {
            throw new UnsupportedOperationException(WARP_BINDING_UNSUPPORTED);
        }
    }

    private static boolean inspectResetTargetPointsSafe(final ClassLoader loader) {
        final String resource = CONTROLLER_EXT.replace('.', '/') + ".class";
        try (InputStream stream = loader.getResourceAsStream(resource)) {
            if (stream == null) {
                return false;
            }
            final byte[] bytes = stream.readAllBytes();
            final boolean[] foundMethod = {false};
            final boolean[] castsToArtMesh = {false};
            final ClassReader reader = AdapterBytecode.newClassReader(bytes);
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            if (!RESET_TARGET_POINTS.equals(name)) {
                                return null;
                            }
                            foundMethod[0] = true;
                            return new MethodVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitTypeInsn(final int opcode, final String type) {
                                    if (opcode == Opcodes.CHECKCAST && ART_MESH_SOURCE_INTERNAL.equals(type)) {
                                        castsToArtMesh[0] = true;
                                    }
                                }
                            };
                        }
                    },
                    ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return foundMethod[0] && !castsToArtMesh[0];
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private void requireNotBusy(final Context context) throws ReflectiveOperationException {
        if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) {
            throw new IllegalStateException(BUSY);
        }
    }

    private static void requireUnlocked(final Object targetSource) throws ReflectiveOperationException {
        if (Boolean.TRUE.equals(call(targetSource, IS_LOCKED))) {
            throw new IllegalArgumentException(LOCKED_TARGET);
        }
    }

    private List<ResolvedTarget> allTargets(final Context context) throws ReflectiveOperationException {
        final List<ResolvedTarget> out = new ArrayList<>();
        for (final Object mesh : list(context.source(), ALL_MESHES)) {
            out.add(new ResolvedTarget(Target.artMesh(id(mesh)), mesh));
        }
        final Class<?> warpType = optionalType(context.loader(), WARP_DEFORMER_SOURCE);
        if (warpType != null) {
            for (final Object deformer : optionalList(context.source(), ALL_DEFORMERS)) {
                if (warpType.isInstance(deformer)) {
                    out.add(new ResolvedTarget(Target.warpDeformer(id(deformer)), deformer));
                }
            }
        }
        return out;
    }

    private ResolvedTarget resolveTarget(final Context context, final Target target)
            throws ReflectiveOperationException {
        if (target.type() == TargetType.ART_MESH) {
            return new ResolvedTarget(target, find(list(context.source(), ALL_MESHES), target.id()));
        }
        final Class<?> warpType = optionalType(context.loader(), WARP_DEFORMER_SOURCE);
        if (warpType == null) {
            throw new UnsupportedOperationException(WARP_BINDING_UNSUPPORTED);
        }
        final List<?> warpDeformers = optionalList(context.source(), ALL_DEFORMERS).stream()
                .filter(warpType::isInstance)
                .toList();
        return new ResolvedTarget(target, find(warpDeformers, target.id()));
    }

    private ResolvedKeyform resolveKeyform(
            final Context context, final Object targetSource, final List<KeyformCoordinate> coordinates)
            throws ReflectiveOperationException {
        final Method getDefault = ReflectAccess.findMethod(targetSource.getClass(), GET_DEFAULT_KEYFORM);
        if (getDefault == null) {
            throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
        }
        final Object defaultForm = invoke(getDefault, targetSource);
        if (coordinates.isEmpty()) {
            if (defaultForm == null) {
                throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
            }
            return new ResolvedKeyform(defaultForm, true);
        }

        final Method getGrid = ReflectAccess.findMethod(targetSource.getClass(), GET_KEYFORM_GRID_SOURCE);
        final Class<?> formGuidType = optionalType(context.loader(), FORM_GUID);
        final Method getKeyForm = formGuidType == null
                ? null
                : ReflectAccess.findMethod(targetSource.getClass(), GET_KEYFORM, formGuidType);
        if (getGrid == null || getKeyForm == null) {
            throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
        }
        final Object grid = invoke(getGrid, targetSource);
        if (grid == null) {
            throw new IllegalArgumentException("Target has no keyform grid for coordinate lookup");
        }

        final List<?> bindings = list(grid, GET_KEYFORM_BINDINGS);
        final Map<String, Float> defaultsByGuid = new LinkedHashMap<>();
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        for (final Object binding : bindings) {
            final String paramGuid = guidString(call(binding, GET_PARAMETER_GUID));
            final Object paramIdObj = callOptional(binding, GET_PARAMETER_ID);
            final String paramId = paramIdObj == null ? "" : String.valueOf(call(paramIdObj, ID_STRING));
            final Object paramSrc = callOptional(binding, GET_PARAMETER);
            final Object defaultValObj = paramSrc == null ? null : callOptional(paramSrc, GET_DEFAULT_VALUE);
            final float defaultVal = defaultValObj instanceof Number n ? n.floatValue() : 0.0f;
            defaultsByGuid.put(paramGuid, defaultVal);
            idToGuid.put(paramGuid, paramGuid);
            if (!paramId.isBlank()) {
                idToGuid.put(paramId, paramGuid);
            }
        }

        final Map<String, Float> requestedByGuid = new LinkedHashMap<>();
        for (final KeyformCoordinate coord : coordinates) {
            final String guid = idToGuid.get(coord.parameterIdOrGuid());
            if (guid == null) {
                throw new IllegalArgumentException("Parameter is not bound to target: " + coord.parameterIdOrGuid());
            }
            requestedByGuid.put(guid, coord.value());
        }

        final Class<?> accessKeyType = optionalType(context.loader(), KEYFORM_GRID_ACCESS_KEY);
        if (accessKeyType == null) {
            throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
        }
        final Method accessKeyKeysMethod = findUniqueZeroArgMethodReturning(accessKeyType, List.class);
        if (accessKeyKeysMethod == null) {
            throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
        }

        final List<?> cells = list(grid, GET_KEYFORMS_ON_GRID);
        for (final Object cell : cells) {
            final Method getAccessKey = findUniqueZeroArgMethodReturning(cell.getClass(), accessKeyType);
            final Method getFormGuid = findUniqueZeroArgMethodReturning(cell.getClass(), formGuidType);
            if (getAccessKey == null || getFormGuid == null) {
                throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
            }
            final Object accessKey = invoke(getAccessKey, cell);
            final Object rawKeys = invoke(accessKeyKeysMethod, accessKey);
            if (!(rawKeys instanceof List<?> keyList)) {
                continue;
            }
            if (matchesCell(keyList, requestedByGuid, defaultsByGuid)) {
                final Object formGuid = invoke(getFormGuid, cell);
                final Object form = invoke(getKeyForm, targetSource, formGuid);
                if (form == null) {
                    throw new IllegalArgumentException("Keyform not found for coordinates: " + coordinates);
                }
                final boolean isDefault = form == defaultForm;
                return new ResolvedKeyform(form, isDefault);
            }
        }
        throw new IllegalArgumentException("No keyform matches coordinates: " + coordinates);
    }

    private static boolean matchesCell(
            final List<?> keyList, final Map<String, Float> requestedByGuid, final Map<String, Float> defaultsByGuid)
            throws ReflectiveOperationException {
        for (final Object keyOnParam : keyList) {
            final String guid = guidString(call(keyOnParam, GET_PARAMETER_GUID));
            final float actual = ((Number) call(keyOnParam, GET_VALUE)).floatValue();
            final float expected = requestedByGuid.getOrDefault(guid, defaultsByGuid.getOrDefault(guid, 0.0f));
            if (Math.abs(actual - expected) > COORD_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static CurveDeformationHandles resolveCurveDeformationHandles(
            final ClassLoader loader, final Object targetSource, final Object targetForm) {
        try {
            final Class<?> modelType = type(loader, MODEL);
            final Class<?> vecType = type(loader, VECTOR2);
            final Class<?> pointType = type(loader, CONTROLLER_POINT);
            final Class<?> effectType = type(loader, CONTROLLER_EFFECT);
            final Class<?> pointCurveType = type(loader, POINT_CURVE);
            final Class<?> curvePtType = type(loader, POINT_CURVE_PT);
            final Class<?> pointRefType = type(loader, POINT_REF);
            final Class<?> pointRefExType = type(loader, POINT_REF_EX);

            final Constructor<?> vecCtor = vecType.getConstructor(float.class, float.class);
            final Constructor<?> curveCtor = pointCurveType.getConstructor(List.class, boolean.class);
            final Constructor<?> curvePtCtor = curvePtType.getConstructor(float.class, float.class, boolean.class);
            final Method getDstPos = effectType.getMethod(
                    GET_DST_TARGET_PT_POS, modelType, vecType, List.class, List.class, List.class, List.class);
            final Method getWeight = effectType.getMethod(GET_WEIGHT);
            final Method getCompatibleRefEx =
                    targetForm.getClass().getMethod(GET_COMPATIBLE_POINT_REF_EX, pointRefType, modelType);
            final Method readPointRefPos = findUniqueZeroArgMethodReturning(pointRefExType, vecType);
            final Method movePointRef = findUniqueMethodWithParams(pointRefExType, vecType, float.class);
            final Method setPosDefault = pointType.getMethod(SET_POS_DEFAULT, vecType);
            final Object handler = call(targetSource, GET_HANDLER);
            final Method createUndoForKeyformEdit = handler.getClass().getMethod(CREATE_UNDO_KEYFORM, String.class);
            final Method setUpdated = ReflectAccess.findMethod(targetForm.getClass(), SET_UPDATED);
            final Method getPointRefEx = ReflectAccess.findMethod(pointType, GET_POINT_REF_EX, modelType);

            if (readPointRefPos == null || movePointRef == null) {
                throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
            }
            return new CurveDeformationHandles(
                    vecCtor,
                    curveCtor,
                    curvePtCtor,
                    getDstPos,
                    getWeight,
                    getCompatibleRefEx,
                    readPointRefPos,
                    movePointRef,
                    setPosDefault,
                    createUndoForKeyformEdit,
                    setUpdated,
                    getPointRefEx);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED, failure);
        }
    }

    private static Object buildPointCurve(
            final CurveDeformationHandles handles,
            final List<?> curvePoints,
            final List<Point2> positions,
            final boolean isOpen)
            throws ReflectiveOperationException {
        final List<Object> pts = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            final Point2 pos = positions.get(i);
            final boolean corner = Boolean.TRUE.equals(call(curvePoints.get(i), IS_CORNER));
            pts.add(handles.curvePtCtor().newInstance(pos.x(), pos.y(), corner));
        }
        return handles.curveCtor().newInstance(pts, isOpen);
    }

    private static List<Object> prepareControllerPointRefs(
            final Object model,
            final CurveDeformationHandles handles,
            final List<?> curvePoints,
            final List<Point2> targetPositions)
            throws ReflectiveOperationException {
        if (handles.getPointRefEx() == null) {
            return List.of();
        }
        final List<Object> prepared = new ArrayList<>(curvePoints.size());
        for (int i = 0; i < curvePoints.size(); i++) {
            final Object refEx = invoke(handles.getPointRefEx(), curvePoints.get(i), model);
            if (refEx == null) {
                continue;
            }
            final Method initMethod = ReflectAccess.findMethod(refEx.getClass(), POINT_REF_INIT_METHOD);
            if (initMethod != null && initMethod.getParameterCount() == 0) {
                invoke(initMethod, refEx);
            }
            final Point2 target = targetPositions.get(i);
            invoke(handles.movePointRef(), refEx, handles.vecCtor().newInstance(target.x(), target.y()), 1.0f);
            prepared.add(refEx);
        }
        return prepared;
    }

    private static void cleanupControllerPointRefs(
            final CurveDeformationHandles handles, final List<Object> preparedRefs) {
        for (final Object refEx : preparedRefs) {
            try {
                final Method clearMethod = ReflectAccess.findMethod(refEx.getClass(), POINT_REF_CLEAR_METHOD);
                if (clearMethod != null && clearMethod.getParameterCount() == 0) {
                    invoke(clearMethod, refEx);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Best-effort cleanup of temporary drag references.
            }
        }
    }

    private static int applyNativeCurveEffects(
            final Context context,
            final CurveDeformationHandles handles,
            final Object extension,
            final Object targetForm,
            final Object srcPointCurve,
            final Object dstPointCurve,
            final List<?> curvePoints,
            final Object curve)
            throws ReflectiveOperationException {
        final List<?> targetPoints = list(extension, GET_TARGET_POINTS);
        final List<Object> srcCurves = List.of(srcPointCurve);
        final List<Object> dstCurves = List.of(dstPointCurve);
        final List<Object> movedCurves = List.of(curve);
        final Set<Object> affectedTargets = Collections.newSetFromMap(new IdentityHashMap<>());

        for (final Object targetPt : targetPoints) {
            final Object pointRef = call(targetPt, GET_POINT);
            if (pointRef == null) {
                continue;
            }
            final Object pointRefEx = invoke(handles.getCompatibleRefEx(), targetForm, pointRef, context.model());
            if (pointRefEx == null) {
                continue;
            }
            final Object srcPos = invoke(handles.readPointRefPos(), pointRefEx);
            if (srcPos == null) {
                continue;
            }
            for (final Object effect : list(targetPt, GET_EFFECTS)) {
                final Object dstPos = invoke(
                        handles.getDstPos(),
                        effect,
                        context.model(),
                        srcPos,
                        srcCurves,
                        dstCurves,
                        curvePoints,
                        movedCurves);
                if (dstPos == null) {
                    continue;
                }
                final float weight = ((Number) invoke(handles.getWeight(), effect)).floatValue();
                invoke(handles.movePointRef(), pointRefEx, dstPos, weight);
                affectedTargets.add(targetPt);
            }
        }
        return affectedTargets.size();
    }

    private static void admitExtensionSnapshotUndo(
            final Context context, final Object groupUndo, final Object extension, final String label)
            throws ReflectiveOperationException {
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
        final Object simpleUndo = matched.newInstance(label == null ? UNDO_LABEL : label, extension, null);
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
        EditorAuthoringWrite.requireUndoAccepted(accepted, "Deform Path");
    }

    private static void attachUndoRefreshListener(
            final Context context, final Object undoable, final Object extension) {
        if (undoable == null) {
            return;
        }
        for (final Method method : undoable.getClass().getMethods()) {
            if (!ADD_UNDO_REDO_LISTENER.equals(method.getName()) || method.getParameterCount() != 1) {
                continue;
            }
            final Class<?> listenerType = method.getParameterTypes()[0];
            if (!listenerType.isInterface()) {
                continue;
            }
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
                                refreshCanvasOnly(context);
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

    private static void refreshCanvasOnly(final Context context) throws ReflectiveOperationException {
        call(context.source(), REFRESH);
        final Object pack = call(context.app(), COMPLETE_PACK);
        invoke(pack.getClass().getMethod(REPAINT, boolean.class), pack, false);
    }

    private static void validateTarget(final Target target) {
        Objects.requireNonNull(target, "target");
        if (target.id().isBlank()) {
            throw new IllegalArgumentException("target id is required");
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

    private static void validateCoordinates(final List<KeyformCoordinate> coordinates) {
        for (final KeyformCoordinate coord : coordinates) {
            if (coord == null || coord.parameterIdOrGuid().isBlank() || !Float.isFinite(coord.value())) {
                throw new IllegalArgumentException(
                        "Keyform coordinates must have non-blank parameter and finite value");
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
        if (constants == null) {
            throw new IllegalStateException(HOST_FAILURE);
        }
        for (final Object constant : constants) {
            if (constant.toString().equals(name)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("Unsupported bindMethod: " + name);
    }

    private static Object findControllerExtension(final Object targetSource, final Class<?> extType)
            throws ReflectiveOperationException {
        for (final Object ext : list(targetSource, GET_EXTENSIONS)) {
            if (extType.isInstance(ext)) {
                return ext;
            }
        }
        return null;
    }

    private static Object findExtensionSafe(final Object targetSource, final Class<?> extType) {
        try {
            return findControllerExtension(targetSource, extType);
        } catch (ReflectiveOperationException | LinkageError failure) {
            return null;
        }
    }

    private static int curveCountSafe(final Object extension) {
        try {
            return list(extension, GET_CONTROL_CURVES).size();
        } catch (ReflectiveOperationException | LinkageError failure) {
            return -1;
        }
    }

    private static boolean curveExists(final Context context, final Object targetSource, final String curveId) {
        try {
            final Object extension = findControllerExtension(targetSource, context.extType());
            if (extension == null) {
                return false;
            }
            for (final Object curve : list(extension, GET_CONTROL_CURVES)) {
                if (curveId.equals(guidString(call(curve, GET_CURVE_GUID)))) {
                    return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private static List<Point2> readCurvePointsSafe(
            final Context context, final Object targetSource, final String curveId, final Object targetForm) {
        try {
            final Object extension = findControllerExtension(targetSource, context.extType());
            if (extension == null) {
                return null;
            }
            final Object curve = selectCurve(list(extension, GET_CONTROL_CURVES), Optional.of(curveId));
            return toPoint2List(readCurve(context, curve, targetForm).points());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static TargetPathSet readTargetPathSet(
            final Context context, final Target target, final Object extension, final Object targetForm)
            throws ReflectiveOperationException {
        final int editLevel = ((Number) call(extension, GET_EDIT_LEVEL)).intValue();
        final int maxBindCount = ((Number) call(extension, GET_MAX_BIND_COUNT)).intValue();
        final Object bindMethod = call(extension, GET_BIND_METHOD);
        final List<Curve> curves = new ArrayList<>();
        for (final Object curve : list(extension, GET_CONTROL_CURVES)) {
            curves.add(readCurve(context, curve, targetForm));
        }
        return new TargetPathSet(
                target,
                editLevel,
                maxBindCount,
                bindMethod == null ? DEFAULT_BIND_METHOD_NAME : bindMethod.toString(),
                curves);
    }

    private static Curve readCurve(final Context context, final Object curve, final Object targetForm)
            throws ReflectiveOperationException {
        final String curveId = guidString(call(curve, GET_CURVE_GUID));
        final boolean open = Boolean.TRUE.equals(call(curve, IS_OPEN));
        final float lineWidth = ((Number) call(curve, GET_LINE_WIDTH)).floatValue();
        final float hardness = ((Number) call(curve, GET_LINE_HARDNESS)).floatValue();
        final List<ControlPoint> points = new ArrayList<>();
        for (final Object pt : list(curve, GET_CURVE_POINTS)) {
            final String ptId = guidString(call(pt, GET_CTRL_PT_ID));
            final Object pos = readControlPointPosition(context, pt, targetForm);
            final float x = pos == null ? 0.0f : ((Number) call(pos, GET_X)).floatValue();
            final float y = pos == null ? 0.0f : ((Number) call(pos, GET_Y)).floatValue();
            final boolean corner = Boolean.TRUE.equals(call(pt, IS_CORNER));
            points.add(new ControlPoint(ptId, x, y, corner));
        }
        return new Curve(curveId, points, open, lineWidth, hardness);
    }

    private static Object readControlPointPosition(final Context context, final Object ctrlPt, final Object targetForm)
            throws ReflectiveOperationException {
        if (targetForm != null) {
            final Object pointInTriangle = callOptional(ctrlPt, GET_POINT_IN_TRIANGLE);
            if (pointInTriangle != null) {
                final Object evaluated = evaluatePointInTriangle(context.loader(), pointInTriangle, targetForm);
                if (evaluated != null) {
                    return evaluated;
                }
            }
        }
        return call(ctrlPt, GET_POS_DEFAULT);
    }

    private static Object evaluatePointInTriangle(
            final ClassLoader loader, final Object pointInTriangle, final Object targetForm)
            throws ReflectiveOperationException {
        final Class<?> vecType = optionalType(loader, VECTOR2);
        if (vecType == null) {
            return null;
        }
        final Object rawPositions = callOptional(targetForm, GET_POSITIONS);
        if (rawPositions instanceof float[] positions) {
            final Method evalArray = findUniqueMethodWithParams(pointInTriangle.getClass(), float[].class, vecType);
            if (evalArray != null) {
                return invoke(evalArray, pointInTriangle, positions, null);
            }
        }
        final Method evalForm = findUniqueMethodWithParams(pointInTriangle.getClass(), targetForm.getClass(), vecType);
        if (evalForm != null) {
            return invoke(evalForm, pointInTriangle, targetForm, null);
        }
        return null;
    }

    private static List<Point2> toPoint2List(final List<ControlPoint> points) {
        return points.stream().map(pt -> new Point2(pt.x(), pt.y())).toList();
    }

    private static boolean pointsMatch(final List<Point2> actual, final List<Point2> expected) {
        if (actual.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < actual.size(); i++) {
            final Point2 a = actual.get(i);
            final Point2 b = expected.get(i);
            if (Math.abs(a.x() - b.x()) > POINT_EPSILON || Math.abs(a.y() - b.y()) > POINT_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static String subjectId(final Target target) {
        return (target.type() == TargetType.ART_MESH ? "art-mesh:" : "warp-deformer:") + target.id();
    }

    private static String guidString(final Object guid) {
        if (guid == null) {
            return "";
        }
        final Method uuidMethod = ReflectAccess.findMethod(guid.getClass(), GET_UUID_STRING);
        if (uuidMethod != null) {
            try {
                final Object uuid = invoke(uuidMethod, guid);
                if (uuid instanceof String text) {
                    return text;
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall back to toString().
            }
        }
        return guid.toString();
    }

    private Context context() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
        final Class<?> appType = type(loader, APP);
        final Object companion = appType.getField(COMPANION).get(null);
        final Object app = call(companion, INSTANCE);
        if (app == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object mode = call(app, CURRENT_MODE);
        if (!type(loader, MAIN_MODE).isInstance(mode)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object view = call(app, CURRENT_VIEW);
        final Object model = call(view, GET_MODEL);
        final Object source = call(model, GET_SOURCE);
        return new Context(loader, app, mode, model, source, type(loader, CONTROLLER_EXT));
    }

    private static Method findUniqueZeroArgMethodReturning(final Class<?> owner, final Class<?> returnType) {
        Method matched = null;
        for (final Method method : owner.getMethods()) {
            if (method.getParameterCount() == 0 && returnType.isAssignableFrom(method.getReturnType())) {
                if (matched != null) {
                    return null;
                }
                matched = method;
            }
        }
        return matched;
    }

    private static Method findUniqueMethodWithParams(final Class<?> owner, final Class<?>... paramTypes) {
        Method matched = null;
        for (final Method method : owner.getMethods()) {
            if (method.getParameterCount() != paramTypes.length) {
                continue;
            }
            final Class<?>[] actual = method.getParameterTypes();
            boolean matches = true;
            for (int i = 0; i < paramTypes.length; i++) {
                if (!actual[i].equals(paramTypes[i])) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                if (matched != null) {
                    return null;
                }
                matched = method;
            }
        }
        return matched;
    }

    private static Object callOptional(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) {
            return null;
        }
        final Method method = ReflectAccess.findMethod(receiver.getClass(), name);
        return method == null ? null : invoke(method, receiver);
    }

    private static List<?> optionalList(final Object receiver, final String getter)
            throws ReflectiveOperationException {
        final Object value = callOptional(receiver, getter);
        return value instanceof List<?> items ? items : List.of();
    }

    private static Object find(final List<?> candidates, final String targetId) throws ReflectiveOperationException {
        Object found = null;
        for (final Object candidate : candidates) {
            if (!targetId.equals(id(candidate))) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException(MISSING_TARGET);
            }
            found = candidate;
        }
        if (found == null) {
            throw new IllegalArgumentException(MISSING_TARGET);
        }
        return found;
    }

    private static String id(final Object source) throws ReflectiveOperationException {
        final Object id = call(source, GET_ID);
        return id == null ? "" : String.valueOf(call(id, ID_STRING));
    }

    private static List<?> list(final Object receiver, final String getter) throws ReflectiveOperationException {
        final Object value = call(receiver, getter);
        return value instanceof List<?> items ? items : List.of();
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Class<?> optionalType(final ClassLoader loader, final String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException missing) {
            return null;
        }
    }

    private static Object call(final Object receiver, final String methodName) throws ReflectiveOperationException {
        final Method method = ReflectAccess.findMethod(receiver.getClass(), methodName);
        if (method == null) {
            throw new NoSuchMethodException(methodName);
        }
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... args)
            throws ReflectiveOperationException {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw wrapped;
        }
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException(WRONG_THREAD);
        }
    }

    private record Context(
            ClassLoader loader, Object app, Object mode, Object model, Object source, Class<?> extType) {}

    private record ResolvedTarget(Target target, Object source) {}

    private record ResolvedKeyform(Object form, boolean isDefault) {}

    private record CurveDeformationHandles(
            Constructor<?> vecCtor,
            Constructor<?> curveCtor,
            Constructor<?> curvePtCtor,
            Method getDstPos,
            Method getWeight,
            Method getCompatibleRefEx,
            Method readPointRefPos,
            Method movePointRef,
            Method setPosDefault,
            Method createUndoForKeyformEdit,
            Method setUpdated,
            Method getPointRefEx) {}
}
