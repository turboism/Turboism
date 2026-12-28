package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostBindings.*;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Native-backed {@link TemporaryDeformContext.ArtMeshTarget} wrapping one selected
 * {@code CArtMesh} for vertex displacement edits.
 */
final class NativeArtMeshTargetAdapter implements TemporaryDeformContext.ArtMeshTarget, NativeTemporaryDeformTarget {

    private static final String LOG_COMPONENT = "temporary-deform";
    private static final float FULL_WEIGHT = 1.0F;

    private final Object artMesh;
    private final Object source;
    private final Object model;
    private final ArtMeshId artMeshId;
    private final int editLevel;
    private final TemporaryDeformHostBindings bindings;

    private Object actionContext;
    private List<Point2> strokeVertexBaseline;

    NativeArtMeshTargetAdapter(
            final Object artMesh, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this(artMesh, model, editLevel, hostLoader, TemporaryDeformHostBindings.forLoader(hostLoader));
    }

    NativeArtMeshTargetAdapter(
            final Object artMesh,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes)
            throws ReflectiveOperationException {
        this(artMesh, model, editLevel, hostLoader, TemporaryDeformHostBindings.forLoader(hostLoader));
        Objects.requireNonNull(classes, "classes");
    }

    NativeArtMeshTargetAdapter(
            final Object artMesh,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final TemporaryDeformHostBindings bindings)
            throws ReflectiveOperationException {
        this.artMesh = Objects.requireNonNull(artMesh, "artMesh");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.source = invoke1(bindings.virtual(artMesh.getClass(), "artMeshGetSource", MT_OBJ_TO_OBJ), artMesh);
        final Object rawId = invoke1(
                bindings.virtual(this.source.getClass(), "controllableSourceGetId", MT_OBJ_TO_OBJ), this.source);
        this.artMeshId = new ArtMeshId(String.valueOf(rawId));
    }

    @Override
    public Object source() {
        return source;
    }

    @Override
    public void setActionContext(final Object actionContext) {
        this.actionContext = actionContext;
    }

    @Override
    public TemporaryDeformContext.DeformTarget asSdkTarget() {
        return this;
    }

    @Override
    public ArtMeshId id() {
        return artMeshId;
    }

    @Override
    public int editLevel() {
        return editLevel;
    }

    @Override
    public void snapshotStrokeBaseline() {
        try {
            strokeVertexBaseline = captureVertexCanvasPoints();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed to snapshot ArtMesh baseline: " + failure.getClass().getSimpleName());
        }
    }

    @Override
    public void clearStrokeBaseline() {
        strokeVertexBaseline = null;
    }

    @Override
    public List<Point2> vertices() {
        try {
            return List.copyOf(captureVertexCanvasPoints());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read ArtMesh vertices", failure);
        }
    }

    @Override
    public void applyVertexDeltas(final Map<Integer, Point2> deltaByVertexIndex) {
        Objects.requireNonNull(deltaByVertexIndex, "deltaByVertexIndex");
        if (deltaByVertexIndex.isEmpty()) {
            return;
        }
        try {
            final List<Point2> baseline =
                    strokeVertexBaseline != null ? strokeVertexBaseline : captureVertexCanvasPoints();
            final List<?> refs = resolveEditablePointRefExList();
            if (refs == null || refs.size() != baseline.size()) {
                return;
            }
            final MethodHandle vecCtor = bindings.construct("vec2CtorFloats", MT_FLOAT2_TO_OBJ);
            MethodHandle moveCanvasMethod = null;
            for (final Map.Entry<Integer, Point2> entry : deltaByVertexIndex.entrySet()) {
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
            throw new IllegalStateException("failed to apply ArtMesh vertex deltas", failure);
        }
    }

    private List<Point2> captureVertexCanvasPoints() throws ReflectiveOperationException {
        final List<?> refs = resolveEditablePointRefExList();
        if (refs == null) {
            return List.of();
        }
        final List<Point2> result = new ArrayList<>(refs.size());
        MethodHandle canvasPosMethod = null;
        MethodHandle getX = null;
        MethodHandle getY = null;
        for (final Object ref : refs) {
            if (canvasPosMethod == null) {
                canvasPosMethod = bindings.virtual(ref.getClass(), "pointRefCanvasPos", MT_OBJ_TO_OBJ);
            }
            final Object vec = invoke1(canvasPosMethod, ref);
            if (getX == null) {
                getX = bindings.virtual(vec.getClass(), "vec2GetX", MT_OBJ_TO_FLOAT);
                getY = bindings.virtual(vec.getClass(), "vec2GetY", MT_OBJ_TO_FLOAT);
            }
            result.add(new Point2(invokeFloat1(getX, vec), invokeFloat1(getY, vec)));
        }
        return result;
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
                            final MethodHandle getAllPointRefEx = bindings.optionalVirtual(
                                    editableForm.getClass(), "artMeshFormGetAllPointRefEx", MT_OBJ_OBJ_TO_OBJ);
                            if (getAllPointRefEx != null) {
                                final List<?> editableRefs = (List<?>) invoke2(getAllPointRefEx, editableForm, model);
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
                invoke1(bindings.virtual(artMesh.getClass(), "artMeshGetAllPointRefEx", MT_OBJ_TO_OBJ), artMesh);
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final MethodHandle update = bindings.optionalStubMethod(model.getClass(), "update", MT_OBJ_TO_VOID);
        if (update != null) {
            invokeVoid1(update, model);
        }
    }

    private void notifySourceUpdated() {
        final MethodHandle setUpdated =
                bindings.optionalVirtual(source.getClass(), "deformerSourceSetUpdatedFlag", MT_OBJ_TO_VOID);
        if (setUpdated != null) {
            try {
                invokeVoid1(setUpdated, source);
            } catch (ReflectiveOperationException ignored) {
                // Not all host stubs declare setUpdatedFlag on CArtMeshSource.
            }
        }
    }
}
