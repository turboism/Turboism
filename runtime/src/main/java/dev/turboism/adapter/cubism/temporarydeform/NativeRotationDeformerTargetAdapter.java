package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * Native-backed {@link TemporaryDeformContext.RotationDeformerTarget} wrapping one selected
 * {@code CRotationDeformer} for origin/angle/scale transform edits.
 */
final class NativeRotationDeformerTargetAdapter extends AbstractNativeTargetAdapter
        implements TemporaryDeformContext.RotationDeformerTarget {

    private final Object deformer;
    private final DeformerId deformerId;

    private TransformBaseline strokeBaseline;

    NativeRotationDeformerTargetAdapter(
            final Object deformer, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, new HostClassCache(hostLoader));
    }

    NativeRotationDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, classes, TemporaryDeformHostBindings.forLoader(hostLoader));
    }

    NativeRotationDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final TemporaryDeformHostBindings bindings)
            throws ReflectiveOperationException {
        super(
                deformer,
                "deformer",
                "rotationDeformer",
                "rotationDeformerGetSource",
                model,
                editLevel,
                hostLoader,
                classes,
                bindings);
        this.deformer = deformer;
        final Object rawId = bindings.invoke0("deformerSource", "deformerSourceGetId", source(), "getId");
        this.deformerId = new DeformerId(String.valueOf(rawId));
    }

    @Override
    public DeformerId id() {
        return deformerId;
    }

    @Override
    public void snapshotStrokeBaseline() {
        try {
            strokeBaseline = readBaseline();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed to snapshot RotationDeformer baseline: "
                            + failure.getClass().getSimpleName());
        }
    }

    @Override
    public void clearStrokeBaseline() {
        strokeBaseline = null;
    }

    @Override
    public Point2 origin() {
        try {
            return readOrigin(resolveEditableForm());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer origin", failure);
        }
    }

    @Override
    public float angleDegrees() {
        try {
            return bindings()
                    .invokeFloat0("rotationDeformerForm", "rotationFormGetAngle", resolveEditableForm(), "getAngle");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer angle", failure);
        }
    }

    @Override
    public float scale() {
        try {
            return bindings()
                    .invokeFloat0("rotationDeformerForm", "rotationFormGetScale", resolveEditableForm(), "getScale");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer scale", failure);
        }
    }

    @Override
    public void applyTransformDelta(
            final Point2 originDelta, final float angleDeltaDegrees, final float scaleMultiplier) {
        Objects.requireNonNull(originDelta, "originDelta");
        if (!Float.isFinite(originDelta.x()) || !Float.isFinite(originDelta.y())) {
            throw new IllegalArgumentException("originDelta must be finite");
        }
        if (!Float.isFinite(angleDeltaDegrees)) {
            throw new IllegalArgumentException("angleDeltaDegrees must be finite");
        }
        if (!Float.isFinite(scaleMultiplier) || scaleMultiplier <= 0.0F) {
            throw new IllegalArgumentException("scaleMultiplier must be finite and positive");
        }
        try {
            runTargetWrite(() -> {
                final TransformBaseline base = strokeBaseline != null ? strokeBaseline : readBaseline();
                final Object form = resolveEditableForm();
                writeOrigin(
                        form, base.origin().x() + originDelta.x(), base.origin().y() + originDelta.y());
                bindings()
                        .invokeVoidFloat(
                                "rotationDeformerForm",
                                "rotationFormSetAngle",
                                form,
                                "setAngle",
                                base.angleDegrees() + angleDeltaDegrees);
                bindings()
                        .invokeVoidFloat(
                                "rotationDeformerForm",
                                "rotationFormSetScale",
                                form,
                                "setScale",
                                base.scale() * scaleMultiplier);
            });
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply RotationDeformer transform delta", failure);
        }
    }

    private TransformBaseline readBaseline() throws ReflectiveOperationException {
        final Object form = resolveEditableForm();
        return new TransformBaseline(
                readOrigin(form),
                bindings().invokeFloat0("rotationDeformerForm", "rotationFormGetAngle", form, "getAngle"),
                bindings().invokeFloat0("rotationDeformerForm", "rotationFormGetScale", form, "getScale"));
    }

    private Object resolveEditableForm() throws ReflectiveOperationException {
        final Object ctx = actionContext();
        if (ctx != null) {
            final Object guid = NativeTargetHostSupport.readSourceGuid(
                    bindings(), source(), "controllableSource", "controllableSourceGetGuid");
            if (guid != null) {
                final Object editableForm =
                        NativeTargetHostSupport.resolveEditableForm(bindings(), classes(), ctx, guid, false);
                if (editableForm != null) {
                    return editableForm;
                }
            }
        }
        if (TemporaryDeformHostBindings.isCubismHostClass(deformer.getClass())
                || bindings().isHostInstance("rotationDeformer", deformer)) {
            for (final String bindingId :
                    new String[] {"rotationDeformerGetCurrentKeyform", "rotationDeformerGetInterpolatedForm"}) {
                final MethodHandle mh = bindings()
                        .resolveVirtualFor(
                                deformer, "rotationDeformer", bindingId, TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
                if (mh != null) {
                    final Object form = TemporaryDeformHostBindings.invokeHandle(mh, deformer);
                    if (form != null) {
                        return form;
                    }
                }
            }
            if (TemporaryDeformHostBindings.isCubismHostClass(deformer.getClass())) {
                throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
            }
        }
        for (final String methodName : new String[] {"getCurrentKeyform", "getInterpolatedForm"}) {
            final Method getter = TemporaryDeformHostBindings.optionalPublicMethod(deformer.getClass(), methodName);
            if (getter != null) {
                final Object form = TemporaryDeformHostBindings.invokeMethod(getter, deformer);
                if (form != null) {
                    return form;
                }
            }
        }
        throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
    }

    private Point2 readOrigin(final Object form) throws ReflectiveOperationException {
        if (bindings().isHostInstance("rotationDeformerForm", form)) {
            final float x =
                    bindings().invokeFloat0("rotationDeformerForm", "rotationFormGetOriginX", form, "getOriginX");
            final float y =
                    bindings().invokeFloat0("rotationDeformerForm", "rotationFormGetOriginY", form, "getOriginY");
            return new Point2(x, y);
        }
        final Class<?> formClass = form.getClass();
        final Method getOriginX = TemporaryDeformHostBindings.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.getOriginX"));
        final Method getOriginY = TemporaryDeformHostBindings.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.getOriginY"));
        if (getOriginX != null && getOriginY != null) {
            final float x = ((Number) TemporaryDeformHostBindings.invokeMethod(getOriginX, form)).floatValue();
            final float y = ((Number) TemporaryDeformHostBindings.invokeMethod(getOriginY, form)).floatValue();
            return new Point2(x, y);
        }
        final Object origin = TemporaryDeformHostBindings.invokePublic(form, "getOrigin", new Class<?>[0]);
        return new Point2(bindings().readVecX(origin), bindings().readVecY(origin));
    }

    private void writeOrigin(final Object form, final float x, final float y) throws ReflectiveOperationException {
        if (bindings().isHostInstance("rotationDeformerForm", form)) {
            bindings().invokeVoidFloat("rotationDeformerForm", "rotationFormSetOriginX", form, "setOriginX", x);
            bindings().invokeVoidFloat("rotationDeformerForm", "rotationFormSetOriginY", form, "setOriginY", y);
            return;
        }
        final Class<?> formClass = form.getClass();
        final Method setOriginX = TemporaryDeformHostBindings.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.setOriginX"), float.class);
        final Method setOriginY = TemporaryDeformHostBindings.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.setOriginY"), float.class);
        if (setOriginX != null && setOriginY != null) {
            TemporaryDeformHostBindings.invokeMethod(setOriginX, form, x);
            TemporaryDeformHostBindings.invokeMethod(setOriginY, form, y);
            return;
        }
        final Object origin = TemporaryDeformHostBindings.invokePublic(form, "getOrigin", new Class<?>[0]);
        bindings().invokeVoidFloat("vec2", "vec2SetX", origin, "setX", x);
        bindings().invokeVoidFloat("vec2", "vec2SetY", origin, "setY", y);
    }

    private record TransformBaseline(Point2 origin, float angleDegrees, float scale) {}
}
