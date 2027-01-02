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
import java.util.Optional;

/**
 * Native-backed {@link TemporaryDeformContext.ArtMeshTarget} wrapping one selected
 * {@code CArtMesh} for vertex displacement edits.
 */
final class NativeArtMeshTargetAdapter extends AbstractNativeTargetAdapter
        implements TemporaryDeformContext.ArtMeshTarget {

    private static final String TRANSFORM_INTERFACE = "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas";

    private final Object artMesh;
    private final ArtMeshId artMeshId;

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
        super(artMesh, "artMesh", "artMesh", "artMeshGetSource", model, editLevel, hostLoader, classes, bindings);
        this.artMesh = artMesh;
        final Object rawId = bindings.invoke0("drawableSource", "drawableSourceGetId", source(), "getId");
        this.artMeshId = new ArtMeshId(String.valueOf(rawId));
    }

    @Override
    protected void onActionContextChanged(final Object newActionContext) {
        clearStrokePointRefs();
    }

    @Override
    public ArtMeshId id() {
        return artMeshId;
    }

    @Override
    public void snapshotStrokeBaseline() {
        try {
            final List<?> refs = resolveEditablePointRefExList();
            setStrokePointRefs(refs);
            strokeVertexBaseline = NativeTargetHostSupport.captureCanvasPoints(bindings(), refs);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            clearStrokePointRefs();
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed to snapshot ArtMesh baseline: " + failure.getClass().getSimpleName());
        }
    }

    @Override
    public void clearStrokeBaseline() {
        strokeVertexBaseline = null;
        clearStrokePointRefs();
    }

    @Override
    public List<Point2> vertices() {
        try {
            return List.copyOf(capturePointRefCanvasPoints(this::resolveEditablePointRefExList));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read ArtMesh vertices", failure);
        }
    }

    @Override
    public void applyVertexDeltas(final Map<Integer, Point2> deltaByVertexIndex) {
        applyPointRefDeltas(
                deltaByVertexIndex,
                "deltaByVertexIndex",
                strokeVertexBaseline,
                this::resolveEditablePointRefExList,
                "failed to apply ArtMesh vertex deltas");
    }

    private List<?> resolveEditablePointRefExList() throws ReflectiveOperationException {
        return NativeTargetHostSupport.resolveEditablePointRefExList(
                bindings(),
                classes(),
                actionContext(),
                source(),
                "drawableSource",
                "drawableSourceGetGuid",
                false,
                this::readFormPointRefs,
                artMesh,
                "artMesh",
                "artMeshGetAllPointRefEx");
    }

    private List<?> readFormPointRefs(final Object editableForm) throws ReflectiveOperationException {
        final MethodHandle mh = bindings()
                .resolveVirtualFor(
                        editableForm,
                        "artMeshForm",
                        "artMeshFormGetAllPointRefEx",
                        TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_OBJ);
        if (mh != null) {
            return (List<?>) TemporaryDeformHostBindings.invokeHandle(mh, editableForm, model());
        }
        final Method getAllPointRefEx = resolveGetAllPointRefEx(editableForm.getClass());
        return getAllPointRefEx != null
                ? (List<?>) TemporaryDeformHostBindings.invokeMethod(getAllPointRefEx, editableForm, model())
                : null;
    }

    private Method resolveGetAllPointRefEx(final Class<?> formClass) {
        final Optional<Class<?>> transformInterface = classes().optionalLoad(TRANSFORM_INTERFACE);
        if (transformInterface.isPresent()) {
            final Method byInterface = HostHandleBinder.optionalPublicMethod(
                    formClass, hostSymbol("artMeshForm.getAllPointRefEx"), transformInterface.get());
            if (byInterface != null) {
                return byInterface;
            }
        }
        return HostHandleBinder.optionalPublicMethod(
                formClass, hostSymbol("artMeshForm.getAllPointRefEx"), model().getClass());
    }
}
