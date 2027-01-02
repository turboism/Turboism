package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Native-backed {@link TemporaryDeformContext.ArtMeshTarget} wrapping one selected
 * {@code CArtMesh} for vertex displacement edits.
 */
final class NativeArtMeshTargetAdapter implements TemporaryDeformContext.ArtMeshTarget, NativeTemporaryDeformTarget {

    private static final String TRANSFORM_INTERFACE = "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas";
    private static final String SET_UPDATED_FLAG_METHOD = hostSymbol("aCDeformerSource.setUpdatedFlag");
    private static final String LOG_COMPONENT = "temporary-deform";

    private final Object artMesh;
    private final Object source;
    private final Object model;
    private final ArtMeshId artMeshId;
    private final int editLevel;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;

    private Object actionContext;
    private TemporaryDeformFrameBatch frameBatch;
    private List<Point2> strokeVertexBaseline;
    private List<?> strokePointRefs;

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
        if (this.actionContext != actionContext) {
            this.actionContext = actionContext;
            this.strokePointRefs = null;
        }
    }

    @Override
    public void setFrameBatch(final TemporaryDeformFrameBatch batch) {
        this.frameBatch = batch;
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
            final List<?> refs = resolveEditablePointRefExList();
            strokePointRefs = refs;
            strokeVertexBaseline = NativeTargetHostSupport.captureCanvasPoints(bindings, refs);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            strokePointRefs = null;
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed to snapshot ArtMesh baseline: " + failure.getClass().getSimpleName());
        }
    }

    @Override
    public void clearStrokeBaseline() {
        strokeVertexBaseline = null;
        strokePointRefs = null;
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
            List<?> refs = strokePointRefs;
            if (refs == null || refs.size() != baseline.size()) {
                refs = resolveEditablePointRefExList();
                if (strokeVertexBaseline != null) {
                    strokePointRefs = refs;
                }
            }
            if (refs == null || refs.size() != baseline.size()) {
                return;
            }
            final TemporaryDeformFrameBatch batch = frameBatch;
            if (batch != null) {
                batch.beforeTargetWrite(this);
            }
            NativeTargetHostSupport.setPointRefPositions(bindings, classes, refs, baseline, deltaByVertexIndex);
            if (batch != null) {
                batch.markDirty(this, model);
            } else {
                NativeTargetHostSupport.propagateModelChanges(model);
            }
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply ArtMesh vertex deltas", failure);
        }
    }

    private List<Point2> captureVertexCanvasPoints() throws ReflectiveOperationException {
        return NativeTargetHostSupport.captureCanvasPoints(bindings, resolveEditablePointRefExList());
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        return NativeTargetHostSupport.resolveEditablePointRefExList(
                bindings,
                classes,
                actionContext,
                source,
                "drawableSource",
                "drawableSourceGetGuid",
                false,
                this::readFormPointRefs,
                artMesh,
                "artMesh",
                "artMeshGetAllPointRefEx");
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

    private void notifySourceUpdated() {
        try {
            if (bindings.isHostInstance("deformerSource", source)) {
                bindings.invokeVoid0("deformerSource", "deformerSourceSetUpdatedFlag", source, SET_UPDATED_FLAG_METHOD);
                return;
            }
            final Optional<MethodHandle> setUpdated =
                    HostHandleBinder.optionalMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
            if (setUpdated.isPresent()) {
                TemporaryDeformHostBindings.invokeHandle(setUpdated.get(), source);
            }
        } catch (ReflectiveOperationException ignored) {
            // Not all host stubs declare setUpdatedFlag on CArtMeshSource.
        }
    }
}
