package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectHandles;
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
import java.util.Optional;

/**
 * Native-backed {@link TemporaryDeformContext.ArtMeshTarget} wrapping one selected
 * {@code CArtMesh} for vertex displacement edits.
 */
final class NativeArtMeshTargetAdapter implements TemporaryDeformContext.ArtMeshTarget, NativeTemporaryDeformTarget {

    private static final String HOST_CANVAS_POS_METHOD = hostSymbol("canvasPosMethod");
    private static final String HOST_EDITABLE_FORM = hostSymbol("editableForm");
    private static final String HOST_MOVE_CANVAS_METHOD = hostSymbol("moveCanvasMethod");
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String TRANSFORM_INTERFACE = "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas";
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String SET_UPDATED_FLAG_METHOD = "setUpdatedFlag";
    private static final String LOG_COMPONENT = "temporary-deform";
    private static final float FULL_WEIGHT = 1.0F;

    private final Object artMesh;
    private final Object source;
    private final Object model;
    private final ArtMeshId artMeshId;
    private final int editLevel;
    private final HostClassCache classes;

    private Object actionContext;
    private List<Point2> strokeVertexBaseline;

    NativeArtMeshTargetAdapter(
            final Object artMesh, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this(artMesh, model, editLevel, hostLoader, new HostClassCache(hostLoader));
    }

    NativeArtMeshTargetAdapter(
            final Object artMesh,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes)
            throws ReflectiveOperationException {
        this.artMesh = Objects.requireNonNull(artMesh, "artMesh");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.source = ReflectHandles.invoke1(ReflectHandles.method(artMesh.getClass(), "getSource"), artMesh);
        final Object rawId =
                ReflectHandles.invoke1(ReflectHandles.method(this.source.getClass(), "getId"), this.source);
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
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
            final MethodHandle vecCtor = ReflectHandles.constructor(vecClass, float.class, float.class);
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
                    moveCanvasMethod =
                            ReflectHandles.method(ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                }
                final Object targetVec =
                        ReflectHandles.invokeFloat2(vecCtor, base.x() + delta.x(), base.y() + delta.y());
                ReflectHandles.invokeObjObjFloat(moveCanvasMethod, ref, targetVec, FULL_WEIGHT);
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
                canvasPosMethod = ReflectHandles.method(ref.getClass(), HOST_CANVAS_POS_METHOD);
            }
            final Object vec = ReflectHandles.invoke1(canvasPosMethod, ref);
            if (getX == null) {
                getX = ReflectHandles.method(vec.getClass(), "getX");
                getY = ReflectHandles.method(vec.getClass(), "getY");
            }
            result.add(new Point2(readVecCoord(getX, vec), readVecCoord(getY, vec)));
        }
        return result;
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        if (actionContext != null) {
            final Optional<MethodHandle> getGuid = ReflectHandles.optionalMethod(source.getClass(), "getGuid");
            if (getGuid.isPresent()) {
                final Object guid = ReflectHandles.invoke1(getGuid.get(), source);
                if (guid != null) {
                    final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS);
                    if (guidClass.isPresent()) {
                        final Optional<MethodHandle> editableFormMethod = ReflectHandles.optionalMethod(
                                actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
                        if (editableFormMethod.isPresent()) {
                            final Object editableForm = ReflectHandles.invokeObjObjBool(
                                    editableFormMethod.get(), actionContext, guid, false);
                            if (editableForm != null) {
                                final Optional<MethodHandle> getAllPointRefEx =
                                        resolveGetAllPointRefEx(editableForm.getClass());
                                if (getAllPointRefEx.isPresent()) {
                                    final List<?> editableRefs = (List<?>)
                                            ReflectHandles.invoke2(getAllPointRefEx.get(), editableForm, model);
                                    if (editableRefs != null) {
                                        return editableRefs;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return (List<?>) ReflectHandles.invoke1(ReflectHandles.method(artMesh.getClass(), "getAllPointRefEx"), artMesh);
    }

    private Optional<MethodHandle> resolveGetAllPointRefEx(final Class<?> formClass) {
        final Optional<Class<?>> transformInterface = classes.optionalLoad(TRANSFORM_INTERFACE);
        if (transformInterface.isPresent()) {
            final Optional<MethodHandle> byInterface =
                    ReflectHandles.optionalMethod(formClass, "getAllPointRefEx", transformInterface.get());
            if (byInterface.isPresent()) {
                return byInterface;
            }
        }
        return ReflectHandles.optionalMethod(formClass, "getAllPointRefEx", model.getClass());
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Optional<MethodHandle> update = ReflectHandles.optionalMethod(model.getClass(), "update");
        if (update.isPresent()) {
            ReflectHandles.invoke1(update.get(), model);
        }
    }

    private void notifySourceUpdated() {
        final Optional<MethodHandle> setUpdated =
                ReflectHandles.optionalMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
        if (setUpdated.isPresent()) {
            try {
                ReflectHandles.invoke1(setUpdated.get(), source);
            } catch (ReflectiveOperationException ignored) {
                // Not all host stubs declare setUpdatedFlag on CArtMeshSource.
            }
        }
    }

    private static float readVecCoord(final MethodHandle getter, final Object vec) throws ReflectiveOperationException {
        return ((Number) ReflectHandles.invoke1(getter, vec)).floatValue();
    }
}
