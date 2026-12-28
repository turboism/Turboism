package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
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
    private static final String SET_UPDATED_FLAG_METHOD = hostSymbol("aCDeformerSource.setUpdatedFlag");
    private static final String LOG_COMPONENT = "temporary-deform";
    private static final float FULL_WEIGHT = 1.0F;

    private final Object artMesh;
    private final Object source;
    private final Object model;
    private final ArtMeshId artMeshId;
    private final int editLevel;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;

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
        this(artMesh, model, editLevel, hostLoader, classes, TemporaryDeformHostBindings.forLoader(hostLoader));
    }

    NativeArtMeshTargetAdapter(
            final Object artMesh,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final TemporaryDeformHostBindings bindings)
            throws ReflectiveOperationException {
        this.artMesh = Objects.requireNonNull(artMesh, "artMesh");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.source = bindings.invoke0("artMesh", "artMeshGetSource", artMesh, "getSource");
        final Object rawId = bindings.invoke0("drawableSource", "drawableSourceGetId", this.source, "getId");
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
            Method fallbackMove = null;
            for (final Map.Entry<Integer, Point2> entry : deltaByVertexIndex.entrySet()) {
                final int index = entry.getKey();
                if (index < 0 || index >= refs.size()) {
                    continue;
                }
                final Point2 base = baseline.get(index);
                final Point2 delta = entry.getValue();
                final Object ref = refs.get(index);
                final Object targetVec = bindings.newVec2(vecClass, base.x() + delta.x(), base.y() + delta.y());
                final MethodHandle boundMove = bindings.resolveVirtualFor(
                        ref, "pointRefEx", "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
                if (boundMove != null) {
                    try {
                        boundMove.invokeExact(ref, targetVec, FULL_WEIGHT);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        throw TemporaryDeformHostBindings.wrapThrowable(failure);
                    }
                } else {
                    if (fallbackMove == null) {
                        fallbackMove = HostHandleBinder.publicMethod(
                                ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                    }
                    TemporaryDeformHostBindings.invokeMethod(fallbackMove, ref, targetVec, FULL_WEIGHT);
                }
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
        Method fallbackPos = null;
        for (final Object ref : refs) {
            final Object vec;
            final MethodHandle boundPos = bindings.resolveVirtualFor(
                    ref, "pointRefEx", "pointRefGetPosition", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
            if (boundPos != null) {
                vec = TemporaryDeformHostBindings.invokeHandle(boundPos, ref);
            } else {
                if (fallbackPos == null) {
                    fallbackPos = HostHandleBinder.publicMethod(ref.getClass(), HOST_CANVAS_POS_METHOD);
                }
                vec = TemporaryDeformHostBindings.invokeMethod(fallbackPos, ref);
            }
            result.add(new Point2(bindings.readVecX(vec), bindings.readVecY(vec)));
        }
        return result;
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
        return (List<?>) bindings.invoke0("artMesh", "artMeshGetAllPointRefEx", artMesh, "getAllPointRefEx");
    }

    private Object readSourceGuid() throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                source, "drawableSource", "drawableSourceGetGuid", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
        if (mh != null) {
            return TemporaryDeformHostBindings.invokeHandle(mh, source);
        }
        final Method getGuid =
                HostHandleBinder.optionalPublicMethod(source.getClass(), hostSymbol("controllableSource.getGuid"));
        return getGuid != null ? TemporaryDeformHostBindings.invokeMethod(getGuid, source) : null;
    }

    private Object resolveEditableForm(final Object guid) throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                actionContext,
                "actionManagerBase",
                "actionManagerBaseResolveForm",
                TemporaryDeformHostBindings.MT_OBJ_OBJ_BOOL_TO_OBJ);
        if (mh != null) {
            try {
                return mh.invokeExact(actionContext, guid, false);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
        }
        final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS);
        if (guidClass.isEmpty()) {
            return null;
        }
        final Method editableFormMethod = HostHandleBinder.optionalPublicMethod(
                actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
        return editableFormMethod != null
                ? TemporaryDeformHostBindings.invokeMethod(editableFormMethod, actionContext, guid, false)
                : null;
    }

    private List<?> readFormPointRefs(final Object editableForm) throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                editableForm,
                "artMeshForm",
                "artMeshFormGetAllPointRefEx",
                TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_OBJ);
        if (mh != null) {
            return (List<?>) TemporaryDeformHostBindings.invokeHandle(mh, editableForm, model);
        }
        final Method getAllPointRefEx = resolveGetAllPointRefEx(editableForm.getClass());
        return getAllPointRefEx != null
                ? (List<?>) TemporaryDeformHostBindings.invokeMethod(getAllPointRefEx, editableForm, model)
                : null;
    }

    private Method resolveGetAllPointRefEx(final Class<?> formClass) {
        final Optional<Class<?>> transformInterface = classes.optionalLoad(TRANSFORM_INTERFACE);
        if (transformInterface.isPresent()) {
            final Method byInterface = HostHandleBinder.optionalPublicMethod(
                    formClass, hostSymbol("artMeshForm.getAllPointRefEx"), transformInterface.get());
            if (byInterface != null) {
                return byInterface;
            }
        }
        return HostHandleBinder.optionalPublicMethod(
                formClass, hostSymbol("artMeshForm.getAllPointRefEx"), model.getClass());
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Method update =
                HostHandleBinder.optionalPublicMethod(model.getClass(), hostSymbol("cImageResource.update"));
        if (update != null) {
            TemporaryDeformHostBindings.invokeMethod(update, model);
        }
    }

    private void notifySourceUpdated() {
        final Method setUpdated = HostHandleBinder.optionalPublicMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
        if (setUpdated != null) {
            try {
                TemporaryDeformHostBindings.invokeMethod(setUpdated, source);
            } catch (ReflectiveOperationException ignored) {
                // Not all host stubs declare setUpdatedFlag on CArtMeshSource.
            }
        }
    }
}
