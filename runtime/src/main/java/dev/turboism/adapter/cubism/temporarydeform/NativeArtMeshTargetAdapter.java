package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
    private final ClassLoader hostLoader;

    private Object actionContext;
    private List<Point2> strokeVertexBaseline;

    NativeArtMeshTargetAdapter(
            final Object artMesh, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this.artMesh = Objects.requireNonNull(artMesh, "artMesh");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.source = artMesh.getClass().getMethod("getSource").invoke(artMesh);
        final Object rawId = this.source.getClass().getMethod("getId").invoke(this.source);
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
            final Class<?> vecClass = Class.forName(GVECTOR2_CLASS, false, hostLoader);
            final Constructor<?> vecCtor = vecClass.getConstructor(float.class, float.class);
            Method moveCanvasMethod = null;
            for (final Map.Entry<Integer, Point2> entry : deltaByVertexIndex.entrySet()) {
                final int index = entry.getKey();
                if (index < 0 || index >= refs.size()) {
                    continue;
                }
                final Point2 base = baseline.get(index);
                final Point2 delta = entry.getValue();
                final Object ref = refs.get(index);
                if (moveCanvasMethod == null) {
                    moveCanvasMethod = ref.getClass().getMethod(HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
                }
                final Object targetVec = vecCtor.newInstance(base.x() + delta.x(), base.y() + delta.y());
                moveCanvasMethod.invoke(ref, targetVec, FULL_WEIGHT);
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
        Method canvasPosMethod = null;
        for (final Object ref : refs) {
            if (canvasPosMethod == null) {
                canvasPosMethod = ref.getClass().getMethod(HOST_CANVAS_POS_METHOD);
            }
            final Object vec = canvasPosMethod.invoke(ref);
            result.add(new Point2(readVecX(vec), readVecY(vec)));
        }
        return result;
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        if (actionContext != null) {
            try {
                final Object guid = source.getClass().getMethod("getGuid").invoke(source);
                if (guid != null) {
                    final Class<?> guidClass = Class.forName(GUID_CLASS, false, hostLoader);
                    final Object editableForm = actionContext
                            .getClass()
                            .getMethod(HOST_EDITABLE_FORM, guidClass, boolean.class)
                            .invoke(actionContext, guid, false);
                    if (editableForm != null) {
                        final Method getAllPointRefEx = resolveGetAllPointRefEx(editableForm.getClass());
                        final List<?> editableRefs = (List<?>) getAllPointRefEx.invoke(editableForm, model);
                        if (editableRefs != null) {
                            return editableRefs;
                        }
                    }
                }
            } catch (NoSuchMethodException | ClassNotFoundException ignored) {
                // Fall back to ArtMesh point refs when test stubs omit host keyform helpers.
            }
        }
        return (List<?>) artMesh.getClass().getMethod("getAllPointRefEx").invoke(artMesh);
    }

    private Method resolveGetAllPointRefEx(final Class<?> formClass) throws NoSuchMethodException {
        try {
            final Class<?> transformInterface = Class.forName(TRANSFORM_INTERFACE, false, hostLoader);
            return formClass.getMethod("getAllPointRefEx", transformInterface);
        } catch (ClassNotFoundException | NoSuchMethodException fallback) {
            return formClass.getMethod("getAllPointRefEx", model.getClass());
        }
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        try {
            model.getClass().getMethod("update").invoke(model);
        } catch (NoSuchMethodException ignored) {
            // Live Cubism updates calculated forms via CECompletePack.updateParameter(false).
        }
    }

    private void notifySourceUpdated() {
        try {
            source.getClass().getMethod(SET_UPDATED_FLAG_METHOD).invoke(source);
        } catch (ReflectiveOperationException ignored) {
            // Not all host stubs declare setUpdatedFlag on CArtMeshSource.
        }
    }

    private static float readVecX(final Object vec) throws ReflectiveOperationException {
        return ((Number) vec.getClass().getMethod("getX").invoke(vec)).floatValue();
    }

    private static float readVecY(final Object vec) throws ReflectiveOperationException {
        return ((Number) vec.getClass().getMethod("getY").invoke(vec)).floatValue();
    }
}
