package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.*;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Editable-mesh geometry primitives for the mesh-mirror bridge: point and edge creation, point
 * movement, the undo envelope a direct mutation needs, and the snapshot/readback helpers the
 * bridge revalidates contributions against.
 *
 * <p>Hot-path host operations ({@link #addPoint}, {@link #movePoint}, {@link #addEdge},
 * {@link #collectSnapshot}, {@link #countLiveEdges}, {@link #removeEdgesInto}) bind once per host
 * class through {@link HostTableHandleBinder} ({@code mesh-edit-runtime}) with open-type fallback
 * cached via {@link ReflectCaches#perClass} and invoke via {@link MethodHandle#invokeExact}.</p>
 */
final class NativeMeshMirrorGeometryOps {
    private static final String TABLE = "mesh-edit-runtime";

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_OFF_STEP_ENUM_CONSTANT = hostSymbol("offStepEnumConstant");

    private static final String HOST_REMOVE_EDGES_INTO_REMOVE = hostSymbol("removeEdgesInto.remove");
    private static final boolean CHECK_LAYOUT_EDGE_CROSSINGS = true;
    private static final String HOST_POSITIONS = "getGlPositions";
    private static final String HOST_TRIANGLES = hostSymbol("gEditableMesh2.getGlIndicesDefault");
    private static final int HOST_TRIANGLE_DEFAULTS = 3;
    private static final int HOST_TRIANGLE_PARAMETER_COUNT = 5;
    private static final String LAYOUT_UNDO_UNAVAILABLE = "geometric layout requires a mesh undo group";

    private static final MethodType ADD_POINT_TYPE =
            MethodType.methodType(int.class, Object.class, float.class, float.class, Object.class, long.class);
    private static final MethodType ADD_POINT_OBJ_TYPE =
            MethodType.methodType(Object.class, Object.class, float.class, float.class, Object.class, long.class);
    private static final MethodType ADD_EDGE_TYPE = MethodType.methodType(
            Object.class, Object.class, int.class, int.class, Object.class, boolean.class, boolean.class);
    private static final MethodType MOVE_POINT_TYPE =
            MethodType.methodType(void.class, Object.class, Object.class, float.class);
    private static final MethodType TRIANGLES_TYPE =
            MethodType.methodType(int[].class, Object.class, Object.class, boolean.class, int.class, Object.class);
    private static final MethodType OBJ_TO_VOID = MethodType.methodType(void.class, Object.class);
    private static final MethodType OBJ_LIST_TO_OBJ = MethodType.methodType(Object.class, Object.class, List.class);
    private static final MethodType OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodHandle OBJECT_TO_INT_OR_NEG1 = resolveObjectToIntOrNeg1();

    private static final ReflectCaches.PerClassCache<MeshOps> MESH_OPS =
            ReflectCaches.perClass(NativeMeshMirrorGeometryOps::resolveMeshOps);

    private static final ReflectCaches.PerClassCache<PointMoveOps> POINT_MOVE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorGeometryOps::resolvePointMoveOps);

    private static final ReflectCaches.PerClassCache<HandlerOps> HANDLER_OPS =
            ReflectCaches.perClass(NativeMeshMirrorGeometryOps::resolveHandlerOps);

    private static final ReflectCaches.PerClassCache<UndoGroupOps> UNDO_GROUP_OPS =
            ReflectCaches.perClass(NativeMeshMirrorGeometryOps::resolveUndoGroupOps);

    private record MeshOps(
            MethodHandle addPoint,
            Class<?> pointTypeClass,
            MethodHandle addEdge,
            Class<?> edgeTypeClass,
            MethodHandle getEdges,
            MethodHandle getAllPointRef,
            MethodHandle getHandler,
            MethodHandle setUpdated,
            MethodHandle getGlPositions,
            MethodHandle getLockedEdges,
            MethodHandle getNormalEdges,
            MethodHandle getUserTriangulationEdges,
            MethodHandle getAutoTriangulationEdges,
            MethodHandle getGlIndicesDefault) {}

    private record MoveBinding(MethodHandle move, MethodHandle vectorCtor) {}

    private static final class PointMoveOps {
        final Class<?> pointType;
        final MethodHandle getPos;
        private final ConcurrentHashMap<Class<?>, Optional<MoveBinding>> moveByVectorType = new ConcurrentHashMap<>();

        PointMoveOps(final Class<?> pointType, final MethodHandle getPos) {
            this.pointType = pointType;
            this.getPos = getPos;
        }

        MoveBinding moveBinding(final Class<?> posType) {
            return moveByVectorType
                    .computeIfAbsent(posType, key -> {
                        final Method move = movePointMethod(pointType, key);
                        if (move == null) return Optional.empty();
                        try {
                            final MethodHandle moveHandle =
                                    HostMemberReflector.unreflectMethod(move).asType(MOVE_POINT_TYPE);
                            final MethodHandle vecCtor = vectorConstructorHandle(move.getParameterTypes()[0]);
                            return Optional.of(new MoveBinding(moveHandle, vecCtor));
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    })
                    .orElse(null);
        }
    }

    private record HandlerOps(MethodHandle remove) {}

    private static final class UndoGroupOps {
        final Class<?> groupType;
        final boolean hasPlusAssign;
        private final ConcurrentHashMap<Class<?>, Optional<MethodHandle>> plusAssignByArg = new ConcurrentHashMap<>();

        UndoGroupOps(final Class<?> groupType, final boolean hasPlusAssign) {
            this.groupType = groupType;
            this.hasPlusAssign = hasPlusAssign;
        }

        MethodHandle plusAssign(final Class<?> undoType) {
            return plusAssignByArg
                    .computeIfAbsent(undoType, key -> {
                        final Method method = declaredMethod(groupType, "plusAssign", key);
                        if (method == null) return Optional.empty();
                        try {
                            return Optional.of(
                                    HostMemberReflector.unreflectMethod(method).asType(OBJ_OBJ_TO_VOID));
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    })
                    .orElse(null);
        }
    }

    private static MethodHandle resolveObjectToIntOrNeg1() {
        try {
            return HostMemberReflector.unreflectMethod(HostMemberReflector.declaredMethodUpMember(
                    NativeMeshMirrorGeometryOps.class, "objectToIntOrNeg1", Object.class));
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static int objectToIntOrNeg1(final Object value) {
        return value instanceof Number number ? number.intValue() : -1;
    }

    private static MeshOps resolveMeshOps(final Class<?> meshType) {
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, meshType.getClassLoader());
        final Class<?> hostEditableMesh = binder.optionalClass("editableMesh");
        final boolean isHostMesh = hostEditableMesh != null && hostEditableMesh.isAssignableFrom(meshType);

        MethodHandle addPointHandle = null;
        Class<?> pointTypeClass = null;
        if (isHostMesh) {
            try {
                final MethodHandle declarative = binder.optionalVirtual("editableMeshAddPoint", ADD_POINT_TYPE);
                if (declarative != null) {
                    addPointHandle = declarative;
                    pointTypeClass = HostClassCache.load(
                            meshType.getClassLoader(), "com.live2d.graphics3d.editableMesh.MPoint2$PointType", false);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                addPointHandle = null;
                pointTypeClass = null;
            }
        }
        if (addPointHandle == null) {
            for (Method method : HostMemberReflector.overloads(meshType, hostSymbol("gEditableMesh2.addPoint"), 4)) {
                final Class<?>[] parameters = method.getParameterTypes();
                if (parameters[0] == float.class
                        && parameters[1] == float.class
                        && parameters[3] == long.class
                        && parameters[2].isEnum()) {
                    try {
                        final MethodHandle raw = HostMemberReflector.unreflectMethod(method);
                        addPointHandle = method.getReturnType() == int.class
                                ? raw.asType(ADD_POINT_TYPE)
                                : MethodHandles.filterReturnValue(
                                        raw.asType(ADD_POINT_OBJ_TYPE), OBJECT_TO_INT_OR_NEG1);
                        pointTypeClass = parameters[2];
                        break;
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // Try next overload.
                    }
                }
            }
        }

        MethodHandle addEdgeHandle = null;
        Class<?> edgeTypeClass = null;
        if (isHostMesh) {
            try {
                final MethodHandle declarative = binder.optionalVirtual("editableMeshAddEdge", ADD_EDGE_TYPE);
                if (declarative != null) {
                    addEdgeHandle = declarative;
                    edgeTypeClass = HostClassCache.load(
                            meshType.getClassLoader(), "com.live2d.graphics3d.editableMesh.MEdge$EdgeType", false);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                addEdgeHandle = null;
                edgeTypeClass = null;
            }
        }
        if (addEdgeHandle == null) {
            for (Method method : HostMemberReflector.overloads(meshType, hostSymbol("gEditableMesh2.addEdge"), 5)) {
                final Class<?>[] parameters = method.getParameterTypes();
                if (parameters[0] == int.class
                        && parameters[1] == int.class
                        && parameters[2].isEnum()
                        && parameters[3] == boolean.class
                        && parameters[4] == boolean.class) {
                    try {
                        addEdgeHandle =
                                HostMemberReflector.unreflectMethod(method).asType(ADD_EDGE_TYPE);
                        edgeTypeClass = parameters[2];
                        break;
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // Try next overload.
                    }
                }
            }
        }

        final MethodHandle getEdges = resolveZeroArg(binder, isHostMesh, "editableMeshGetEdges", meshType, "getEdges");
        final MethodHandle getAllPointRef =
                resolveZeroArg(binder, isHostMesh, "editableMeshGetAllPointRef", meshType, "getAllPointRef");
        final MethodHandle getHandler =
                resolveZeroArg(binder, isHostMesh, "editableMeshGetHandler", meshType, "getHandler");
        final MethodHandle setUpdated = resolveZeroArgVoid(null, false, null, meshType, "setUpdated");
        final MethodHandle getGlPositions =
                resolveZeroArg(binder, isHostMesh, "editableMeshGetGlPositions", meshType, HOST_POSITIONS);
        final MethodHandle getLockedEdges =
                resolveZeroArg(binder, isHostMesh, "editableMeshGetLockedEdges", meshType, "getLockedEdges");
        final MethodHandle getNormalEdges =
                resolveZeroArg(binder, isHostMesh, "editableMeshGetNormalEdges", meshType, "getNormalEdges");
        final MethodHandle getUserTriangulationEdges = resolveZeroArg(
                binder, isHostMesh, "editableMeshGetUserTriangulationEdges", meshType, "getUserTriangulationEdges");
        final MethodHandle getAutoTriangulationEdges = resolveZeroArg(
                binder, isHostMesh, "editableMeshGetAutoTriangulationEdges", meshType, "getAutoTriangulationEdges");

        MethodHandle getGlIndicesDefault = null;
        for (Method method : HostMemberReflector.overloads(meshType, HOST_TRIANGLES, HOST_TRIANGLE_PARAMETER_COUNT)) {
            if (Modifier.isStatic(method.getModifiers())) {
                try {
                    getGlIndicesDefault =
                            HostMemberReflector.unreflectMethod(method).asType(TRIANGLES_TYPE);
                    break;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Try next overload.
                }
            }
        }

        return new MeshOps(
                addPointHandle,
                pointTypeClass,
                addEdgeHandle,
                edgeTypeClass,
                getEdges,
                getAllPointRef,
                getHandler,
                setUpdated,
                getGlPositions,
                getLockedEdges,
                getNormalEdges,
                getUserTriangulationEdges,
                getAutoTriangulationEdges,
                getGlIndicesDefault);
    }

    private static MethodHandle resolveZeroArg(
            final HostTableHandleBinder binder,
            final boolean isHostMesh,
            final String bindingName,
            final Class<?> owner,
            final String fallbackName) {
        if (isHostMesh) {
            try {
                final MethodHandle declarative = binder.optionalVirtual(bindingName, OBJ_TO_OBJ);
                if (declarative != null) return declarative;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall through to open-type discovery.
            }
        }
        try {
            final Method method = declaredMethod(owner, fallbackName);
            return method == null
                    ? null
                    : HostMemberReflector.unreflectMethod(method).asType(OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static MethodHandle resolveZeroArgVoid(
            final HostTableHandleBinder binder,
            final boolean isHostMesh,
            final String bindingName,
            final Class<?> owner,
            final String fallbackName) {
        if (isHostMesh) {
            try {
                final MethodHandle declarative = binder.optionalVirtual(bindingName, OBJ_TO_VOID);
                if (declarative != null) return declarative;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall through to open-type discovery.
            }
        }
        try {
            final Method method = declaredMethod(owner, fallbackName);
            return method == null
                    ? null
                    : HostMemberReflector.unreflectMethod(method).asType(OBJ_TO_VOID);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static PointMoveOps resolvePointMoveOps(final Class<?> pointType) {
        MethodHandle getPos = null;
        try {
            final Method method = declaredMethod(pointType, "getPos");
            if (method != null) {
                getPos = HostMemberReflector.unreflectMethod(method).asType(OBJ_TO_OBJ);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            getPos = null;
        }
        return new PointMoveOps(pointType, getPos);
    }

    private static HandlerOps resolveHandlerOps(final Class<?> handlerType) {
        MethodHandle remove = null;
        try {
            final Method method = declaredMethod(handlerType, HOST_REMOVE_EDGES_INTO_REMOVE, List.class);
            if (method != null) {
                remove = HostMemberReflector.unreflectMethod(method).asType(OBJ_LIST_TO_OBJ);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            remove = null;
        }
        return new HandlerOps(remove);
    }

    private static UndoGroupOps resolveUndoGroupOps(final Class<?> groupType) {
        final boolean hasPlusAssign =
                !HostMemberReflector.overloads(groupType, "plusAssign", 1).isEmpty()
                        || !HostMemberReflector.declaredOverloads(groupType, "plusAssign", 1)
                                .isEmpty();
        return new UndoGroupOps(groupType, hasPlusAssign);
    }

    // ------------------------------------------------------------------
    // Point and edge creation.
    // ------------------------------------------------------------------

    static boolean canAddPoint(final Object mesh) {
        return mesh != null && MESH_OPS.get(mesh.getClass()).addPoint() != null;
    }

    static int addPoint(final Object mesh, final float x, final float y) throws ReflectiveOperationException {
        return addPoint(mesh, x, y, "NORMAL");
    }

    /**
     * Adds one point of the requested host point type.
     *
     * <p>The Editor's generator adds generated points as {@code AUTO}, which is what later
     * regeneration replaces; an editing tool that adds user points keeps {@code NORMAL}.</p>
     *
     * @param mesh the editable mesh to extend
     * @param x canvas x
     * @param y canvas y
     * @param pointTypeName the exact host point-type constant name
     * @return the host point index
     * @throws ReflectiveOperationException when the mesh carries no point addition or lacks the type
     */
    static int addPoint(final Object mesh, final float x, final float y, final String pointTypeName)
            throws ReflectiveOperationException {
        if (mesh == null) throw new NoSuchMethodException("mesh point addition");
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        if (ops.addPoint() == null) throw new NoSuchMethodException("mesh point addition");
        final Object type = enumConstant(ops.pointTypeClass(), pointTypeName);
        if (type == null) throw new NoSuchFieldException(pointTypeName + " point type");
        try {
            return (int) ops.addPoint().invokeExact(mesh, x, y, type, -1L);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static List<Integer> addClosedLoopPointsAndEdges(
            final Object editMode,
            final Object editableMesh,
            final Object completePack,
            final String label,
            final float[] pointsXY)
            throws ReflectiveOperationException {
        if (pointsXY == null || pointsXY.length < 6 || (pointsXY.length & 1) != 0) {
            throw new IllegalArgumentException("closed loop requires at least three finite XY point pairs");
        }
        final int count = pointsXY.length / 2;
        final int[] edgePairs = new int[count * 2];
        for (int index = 0; index < count; index++) {
            edgePairs[index * 2] = index;
            edgePairs[index * 2 + 1] = (index + 1) % count;
        }
        return addGeometricPointsAndEdges(editMode, editableMesh, completePack, label, pointsXY, edgePairs);
    }

    static List<Integer> addGeometricPointsAndEdges(
            final Object editMode,
            final Object editableMesh,
            final Object completePack,
            final String label,
            final float[] pointsXY,
            final int[] edgePairs)
            throws ReflectiveOperationException {
        if (editableMesh == null || pointsXY == null || pointsXY.length < 6 || (pointsXY.length & 1) != 0) {
            throw new IllegalArgumentException("geometric layout requires at least three finite XY point pairs");
        }
        if (edgePairs == null || (edgePairs.length & 1) != 0) {
            throw new IllegalArgumentException("geometric layout edge pairs must have even length");
        }
        if (!canAddPoint(editableMesh)) {
            throw new NoSuchMethodException("mesh point addition");
        }
        Object undoOwner = null;
        boolean started = false;
        try {
            Object actionPack = NativeMeshMirrorBridge.activeMeshActionPack();
            if (actionPack == null && completePack != null) {
                actionPack = resolveActionPackFromCompletePack(completePack, editMode);
            }
            if (actionPack != null && NativeMeshMirrorBridge.actionPackOwnsEditMode(actionPack, editMode)) {
                final Object group = NativeMeshMirrorBridge.beginUndoGroup(actionPack, label);
                if (group != null) {
                    undoOwner = actionPack;
                    started = true;
                    NativeMeshMirrorBridge.snapshotMeshesForUndo(actionPack, label, group);
                }
            }
            if (!started && editMode != null) {
                final Object group = NativeMeshMirrorBridge.beginUndoGroup(editMode, label);
                if (group == null) throw new IllegalStateException(LAYOUT_UNDO_UNAVAILABLE);
                undoOwner = editMode;
                started = true;
                snapshotMeshOnEditMode(editMode, editableMesh, label, group);
            }
            final int count = pointsXY.length / 2;
            final List<Integer> addedIds = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                final int id = addPoint(editableMesh, pointsXY[index * 2], pointsXY[index * 2 + 1]);
                if (id < 0) {
                    throw new IllegalStateException("host did not return a valid point index");
                }
                addedIds.add(id);
            }
            for (int index = 0; index + 1 < edgePairs.length; index += 2) {
                final int u = edgePairs[index];
                final int v = edgePairs[index + 1];
                if (u >= 0 && u < count && v >= 0 && v < count && u != v) {
                    final int startId = addedIds.get(u);
                    final int endId = addedIds.get(v);
                    if (startId != endId) {
                        final MeshEdgeRef edge = new MeshEdgeRef(startId, endId, MeshEdgeKind.INNER);
                        if (canAddEdge(editableMesh, edge)) {
                            addEdge(editableMesh, edge, CHECK_LAYOUT_EDGE_CROSSINGS);
                        }
                    }
                }
            }
            refreshTriangulationAndCaches(editMode, editableMesh);
            if (started && undoOwner != null) {
                NativeMeshMirrorBridge.commitUndoGroup(undoOwner);
                started = false;
            }
            disarmNativePointAddPreview(editableMesh.getClass().getClassLoader());
            if (completePack != null) {
                try {
                    invoke(completePack, "repaintCanvas", true);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Best-effort canvas refresh.
                }
            }
            return List.copyOf(addedIds);
        } catch (ReflectiveOperationException | RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (started && undoOwner != null) {
                try {
                    NativeMeshMirrorBridge.cancelUndoGroup(undoOwner);
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
            throw failure;
        }
    }

    private static void snapshotMeshOnEditMode(
            final Object editMode, final Object editableMesh, final String label, final Object group)
            throws ReflectiveOperationException {
        if ("com.live2d.graphics3d.editableMesh.GEditableMesh2"
                .equals(editableMesh.getClass().getName())) {
            PopupMeshUndoContract.snapshotMeshes(
                    editMode.getClass().getClassLoader(), label, group, List.of(editableMesh));
        }
    }

    private static Object resolveActionPackFromCompletePack(final Object completePack, final Object editMode) {
        try {
            final Object viewContext = property(completePack, "currentViewContext");
            if (viewContext == null) return null;
            final Object cached = invoke(viewContext, "getLastActionPack");
            if (NativeMeshMirrorBridge.actionPackOwnsEditMode(cached, editMode)) return cached;
            final Object refreshed = PopupMeshUndoContract.refresh(viewContext, cached);
            return NativeMeshMirrorBridge.actionPackOwnsEditMode(refreshed, editMode) ? refreshed : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static void disarmNativePointAddPreview(final ClassLoader loader) {
        if (loader == null) return;
        try {
            final Class<?> toolModeClass = HostClassCache.load(
                    loader, "com.live2d.cubism.view.palette.tool.toolMode.meshEditor.ToolMode_MeshEdit_Manual", false);
            final String targetFieldName = hostSymbol("toolModeMeshEditManual.currentSubTool");
            HostHandles.HostField subToolField = null;
            HostHandles.HostField firstEnumField = null;
            for (HostHandles.HostField candidate : HostHandles.declaredStaticFields(toolModeClass)) {
                if (targetFieldName.equals(candidate.name())) {
                    subToolField = candidate;
                    break;
                }
                if (firstEnumField == null && candidate.type().isEnum()) {
                    firstEnumField = candidate;
                }
            }
            if (subToolField == null) subToolField = firstEnumField;
            if (subToolField == null) return;
            final Class<?> subToolEnum = subToolField.type();
            Object arrow = enumConstant(subToolEnum, "ARROW");
            if (arrow == null) {
                arrow = enumConstant(subToolEnum, HOST_OFF_STEP_ENUM_CONSTANT);
            }
            if (arrow != null) {
                subToolField.set(null, arrow);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private static int[] meshTriangles(final Object mesh, final MeshOps ops) throws ReflectiveOperationException {
        if (ops.getGlIndicesDefault() == null) return null;
        try {
            return (int[]) ops.getGlIndicesDefault()
                    .invokeExact(mesh, (Object) null, false, HOST_TRIANGLE_DEFAULTS, (Object) null);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static void refreshTriangulationAndCaches(final Object editMode, final Object editableMesh) {
        try {
            final MeshOps ops = MESH_OPS.get(editableMesh.getClass());
            if (ops.setUpdated() != null) ops.setUpdated().invokeExact(editableMesh);
            if (ops.getGlPositions() != null) {
                final Object ignoredPositions = ops.getGlPositions().invokeExact(editableMesh);
            }
            meshTriangles(editableMesh, ops);
            if (ops.getLockedEdges() != null) {
                final Object ignoredLocked = ops.getLockedEdges().invokeExact(editableMesh);
            }
            if (ops.getNormalEdges() != null) {
                final Object ignoredNormal = ops.getNormalEdges().invokeExact(editableMesh);
            }
            if (ops.getUserTriangulationEdges() != null) {
                final Object ignoredUser = ops.getUserTriangulationEdges().invokeExact(editableMesh);
            }
            if (ops.getAutoTriangulationEdges() != null) {
                final Object ignoredAuto = ops.getAutoTriangulationEdges().invokeExact(editableMesh);
            }
            markSelectionBoundingBoxDirty(editMode, null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    static void markSelectionBoundingBoxDirty(final Object editMode, final Object completePack) {
        try {
            if (editMode != null) {
                final Object selector = call(editMode, "getSelector", NO_PARAMS);
                final Object boundingBox = selector == null ? null : call(selector, "getBoundingBox", NO_PARAMS);
                if (boundingBox != null) {
                    call(boundingBox, "setDirty", NO_PARAMS);
                }
            }
            if (completePack != null) {
                invoke(completePack, "repaintCanvas", true);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    // ------------------------------------------------------------------
    // Point movement.
    // ------------------------------------------------------------------

    static boolean canMovePoint(final Object point) throws ReflectiveOperationException {
        if (point == null) return false;
        final PointMoveOps ops = POINT_MOVE_OPS.get(point.getClass());
        if (ops.getPos == null) return false;
        final Object current;
        try {
            current = ops.getPos.invokeExact(point);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (current == null) return false;
        final MoveBinding binding = ops.moveBinding(current.getClass());
        return binding != null && binding.vectorCtor() != null;
    }

    static void movePoint(final Object point, final float x, final float y) throws ReflectiveOperationException {
        if (point == null) throw new NoSuchMethodException("mesh point position");
        final PointMoveOps ops = POINT_MOVE_OPS.get(point.getClass());
        if (ops.getPos == null) throw new NoSuchMethodException("mesh point position");
        final Object current;
        try {
            current = ops.getPos.invokeExact(point);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (current == null) throw new NoSuchMethodException("mesh point position");
        final MoveBinding binding = ops.moveBinding(current.getClass());
        if (binding == null) throw new NoSuchMethodException("mesh point movement");
        if (binding.vectorCtor() == null) throw new NoSuchMethodException("mesh point vector construction");
        try {
            // Native getPos() returns MPoint2, but moveToOnLocal accepts GVector2.
            final Object vector = binding.vectorCtor().invokeExact(x, y);
            binding.move().invokeExact(point, vector, 1.0f);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static boolean canAddEdge(final Object mesh, final MeshEdgeRef edge) {
        if (mesh == null || edge == null || edge.kind() == MeshEdgeKind.UNKNOWN) return false;
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        return ops.addEdge() != null && edgeType(ops.edgeTypeClass(), edge) != null;
    }

    static void addEdge(final Object mesh, final MeshEdgeRef edge) throws ReflectiveOperationException {
        addEdge(mesh, edge, false);
    }

    private static boolean addEdge(final Object mesh, final MeshEdgeRef edge, final boolean checkCrossings)
            throws ReflectiveOperationException {
        if (mesh == null || edge == null || edge.kind() == MeshEdgeKind.UNKNOWN) {
            throw new NoSuchMethodException("mesh edge addition");
        }
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        if (ops.addEdge() == null) throw new NoSuchMethodException("mesh edge addition");
        final Object type = edgeType(ops.edgeTypeClass(), edge);
        if (type == null) throw new NoSuchMethodException("mesh edge addition");
        try {
            final Object edgesObj =
                    ops.getEdges() == null ? null : ops.getEdges().invokeExact(mesh);
            final Collection<?> edgesBefore = edgesObj instanceof Collection<?> c ? c : null;
            final int before = edgesBefore != null ? edgesBefore.size() : -1;
            final Object result = ops.addEdge()
                    .invokeExact(mesh, edge.startPointId(), edge.endPointId(), type, false, checkCrossings);
            int after = edgesBefore != null ? edgesBefore.size() : -1;
            if (after == before && ops.getEdges() != null) {
                final Object edgesAfterObj = ops.getEdges().invokeExact(mesh);
                after = edgesAfterObj instanceof Collection<?> c ? c.size() : -1;
            }
            if (checkCrossings && result == null && after == before) return false;
            if (after != before + 1) throw new IllegalStateException("host added no edge");
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static Object edgeType(final Class<?> edgeTypeClass, final MeshEdgeRef edge) {
        return enumConstant(
                edgeTypeClass,
                switch (edge.kind()) {
                    case BORDER -> "LOCKED";
                    case INNER -> "NORMAL";
                    case UNKNOWN -> "";
                });
    }

    // ------------------------------------------------------------------
    // Snapshot readback, and edge removal that attaches to the caller's own undo group.
    // ------------------------------------------------------------------

    static void collectSnapshot(final Object mesh, final List<MeshPointRef> points, final List<MeshEdgeRef> edges)
            throws ReflectiveOperationException {
        if (mesh == null) return;
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        final Object rawPoints;
        try {
            rawPoints =
                    ops.getAllPointRef() == null ? null : ops.getAllPointRef().invokeExact(mesh);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (rawPoints instanceof Iterable<?> pointIterable) {
            for (Object point : pointIterable) {
                final int id = pointId(point);
                if (id < 0) continue;
                final Object position = NativeMeshMirrorCounterpartOps.pointPos(point);
                if (position == null || !hasVectorCoordinates(position.getClass())) continue;
                points.add(new MeshPointRef(id, vectorX(position), vectorY(position)));
            }
        }
        final Object hostEdges;
        try {
            hostEdges = ops.getEdges() == null ? null : ops.getEdges().invokeExact(mesh);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (!(hostEdges instanceof Iterable<?> iterable)) return;
        for (Object edge : iterable) {
            final Integer start = NativeMeshMirrorCounterpartOps.edgeIndex1(edge);
            final Integer end = NativeMeshMirrorCounterpartOps.edgeIndex2(edge);
            if (start != null && end != null && start.intValue() != end.intValue()) {
                final Object type = NativeMeshMirrorCounterpartOps.edgeType(edge);
                final MeshEdgeKind kind = type instanceof Enum<?> value
                        ? switch (value.name()) {
                            case "LOCKED" -> MeshEdgeKind.BORDER;
                            case "NORMAL" -> MeshEdgeKind.INNER;
                            default -> MeshEdgeKind.UNKNOWN;
                        }
                        : MeshEdgeKind.UNKNOWN;
                edges.add(new MeshEdgeRef(start, end, kind));
            }
        }
    }

    static int countLiveEdges(final Object mesh, final List<MeshEdgeRef> refs) throws ReflectiveOperationException {
        if (mesh == null || refs == null || refs.isEmpty()) return 0;
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        if (ops.getEdges() == null) return 0;
        final Object hostEdges;
        try {
            hostEdges = ops.getEdges().invokeExact(mesh);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (!(hostEdges instanceof Iterable<?> iterable)) return 0;
        final Set<Long> targetKeys = new HashSet<>(refs.size() * 2);
        for (int i = 0; i < refs.size(); i++) {
            final MeshEdgeRef ref = refs.get(i);
            if (ref != null) {
                targetKeys.add(MeshFrameIndex.unorderedEdgeKey(ref.startPointId(), ref.endPointId()));
            }
        }
        if (targetKeys.isEmpty()) return 0;
        int count = 0;
        for (Object candidate : iterable) {
            final long key = NativeMeshMirrorCounterpartOps.edgeKey(candidate);
            if (key != -1L && targetKeys.contains(key)) {
                count++;
            }
        }
        return count;
    }

    /** Removes the referenced edges through the host's undo-aware handler; returns how many. */
    static int removeEdgesInto(final Object mesh, final List<MeshEdgeRef> refs, final Object groupUndo)
            throws ReflectiveOperationException {
        if (mesh == null || refs == null || refs.isEmpty()) return 0;
        final MeshOps ops = MESH_OPS.get(mesh.getClass());
        if (ops.getEdges() == null) return 0;
        final Object hostEdges;
        try {
            hostEdges = ops.getEdges().invokeExact(mesh);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (!(hostEdges instanceof Iterable<?> iterable)) return 0;
        final Set<Long> targetKeys = new HashSet<>(refs.size() * 2);
        for (int i = 0; i < refs.size(); i++) {
            final MeshEdgeRef ref = refs.get(i);
            if (ref != null) {
                targetKeys.add(MeshFrameIndex.unorderedEdgeKey(ref.startPointId(), ref.endPointId()));
            }
        }
        if (targetKeys.isEmpty()) return 0;
        final List<Object> live = new ArrayList<>();
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object candidate : iterable) {
            final long key = NativeMeshMirrorCounterpartOps.edgeKey(candidate);
            if (key != -1L && targetKeys.contains(key) && seen.add(candidate)) {
                live.add(candidate);
            }
        }
        if (live.isEmpty()) return 0;
        final Object handler;
        try {
            handler = ops.getHandler() == null ? null : ops.getHandler().invokeExact(mesh);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (handler == null) return 0;
        final MethodHandle remove = HANDLER_OPS.get(handler.getClass()).remove();
        final UndoGroupOps undoOps = groupUndo == null ? null : UNDO_GROUP_OPS.get(groupUndo.getClass());
        if (remove == null || undoOps == null || !undoOps.hasPlusAssign) return 0;
        final Object undo;
        try {
            undo = remove.invokeExact(handler, live);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (undo == null) return 0;
        final MethodHandle plusAssign = undoOps.plusAssign(undo.getClass());
        if (plusAssign == null) throw new NoSuchMethodException("mesh edge undo attachment");
        try {
            plusAssign.invokeExact(groupUndo, undo);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        return live.size();
    }
}
