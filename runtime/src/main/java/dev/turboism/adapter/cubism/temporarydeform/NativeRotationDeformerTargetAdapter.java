package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostBindings.*;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.util.Objects;

/**
 * Native-backed {@link TemporaryDeformContext.RotationDeformerTarget} wrapping one selected
 * {@code CRotationDeformer} for origin/angle/scale transform edits.
 */
final class NativeRotationDeformerTargetAdapter
        implements TemporaryDeformContext.RotationDeformerTarget, NativeTemporaryDeformTarget {

    private static final String LOG_COMPONENT = "temporary-deform";

    private final Object deformer;
    private final Object source;
    private final Object model;
    private final DeformerId deformerId;
    private final int editLevel;
    private final TemporaryDeformHostBindings bindings;

    private Object actionContext;
    private TransformBaseline strokeBaseline;

    NativeRotationDeformerTargetAdapter(
            final Object deformer, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, TemporaryDeformHostBindings.forLoader(hostLoader));
    }

    NativeRotationDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes)
            throws ReflectiveOperationException {
        this(deformer, model, editLevel, hostLoader, TemporaryDeformHostBindings.forLoader(hostLoader));
        Objects.requireNonNull(classes, "classes");
    }

    NativeRotationDeformerTargetAdapter(
            final Object deformer,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final TemporaryDeformHostBindings bindings)
            throws ReflectiveOperationException {
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.source =
                invoke1(bindings.virtual(deformer.getClass(), "rotationDeformerGetSource", MT_OBJ_TO_OBJ), deformer);
        final Object rawId = invoke1(
                bindings.virtual(this.source.getClass(), "controllableSourceGetId", MT_OBJ_TO_OBJ), this.source);
        this.deformerId = new DeformerId(String.valueOf(rawId));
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
    public DeformerId id() {
        return deformerId;
    }

    @Override
    public int editLevel() {
        return editLevel;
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
            return readFloat(resolveEditableForm(), "rotationFormGetAngle");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer angle", failure);
        }
    }

    @Override
    public float scale() {
        try {
            return readFloat(resolveEditableForm(), "rotationFormGetScale");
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
            final TransformBaseline base = strokeBaseline != null ? strokeBaseline : readBaseline();
            final Object form = resolveEditableForm();
            writeOrigin(form, base.origin().x() + originDelta.x(), base.origin().y() + originDelta.y());
            writeFloat(form, "rotationFormSetAngle", base.angleDegrees() + angleDeltaDegrees);
            writeFloat(form, "rotationFormSetScale", base.scale() * scaleMultiplier);
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply RotationDeformer transform delta", failure);
        }
    }

    private TransformBaseline readBaseline() throws ReflectiveOperationException {
        final Object form = resolveEditableForm();
        return new TransformBaseline(
                readOrigin(form), readFloat(form, "rotationFormGetAngle"), readFloat(form, "rotationFormGetScale"));
    }

    private Object resolveEditableForm() throws ReflectiveOperationException {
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
                            return editableForm;
                        }
                    }
                }
            }
        }
        for (final String bindingId :
                new String[] {"rotationDeformerGetCurrentKeyform", "rotationDeformerGetInterpolatedForm"}) {
            final MethodHandle getter = bindings.optionalVirtual(deformer.getClass(), bindingId, MT_OBJ_TO_OBJ);
            if (getter != null) {
                final Object form = invoke1(getter, deformer);
                if (form != null) {
                    return form;
                }
            }
        }
        throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
    }

    private Point2 readOrigin(final Object form) throws ReflectiveOperationException {
        final Class<?> formClass = form.getClass();
        final MethodHandle getOriginX = bindings.optionalVirtual(formClass, "rotationFormGetOriginX", MT_OBJ_TO_FLOAT);
        final MethodHandle getOriginY = bindings.optionalVirtual(formClass, "rotationFormGetOriginY", MT_OBJ_TO_FLOAT);
        if (getOriginX != null && getOriginY != null) {
            return new Point2(invokeFloat1(getOriginX, form), invokeFloat1(getOriginY, form));
        }
        final Object origin = invoke1(bindings.virtual(formClass, "rotationFormGetOrigin", MT_OBJ_TO_OBJ), form);
        final float x = invokeFloat1(bindings.virtual(origin.getClass(), "vec2GetX", MT_OBJ_TO_FLOAT), origin);
        final float y = invokeFloat1(bindings.virtual(origin.getClass(), "vec2GetY", MT_OBJ_TO_FLOAT), origin);
        return new Point2(x, y);
    }

    private void writeOrigin(final Object form, final float x, final float y) throws ReflectiveOperationException {
        final Class<?> formClass = form.getClass();
        final MethodHandle setOriginX =
                bindings.optionalVirtual(formClass, "rotationFormSetOriginX", MT_OBJ_FLOAT_TO_VOID);
        final MethodHandle setOriginY =
                bindings.optionalVirtual(formClass, "rotationFormSetOriginY", MT_OBJ_FLOAT_TO_VOID);
        if (setOriginX != null && setOriginY != null) {
            invokeObjFloat(setOriginX, form, x);
            invokeObjFloat(setOriginY, form, y);
            return;
        }
        final Object origin = invoke1(bindings.virtual(formClass, "rotationFormGetOrigin", MT_OBJ_TO_OBJ), form);
        invokeObjFloat(bindings.virtual(origin.getClass(), "vec2SetX", MT_OBJ_FLOAT_TO_VOID), origin, x);
        invokeObjFloat(bindings.virtual(origin.getClass(), "vec2SetY", MT_OBJ_FLOAT_TO_VOID), origin, y);
    }

    private float readFloat(final Object form, final String bindingId) throws ReflectiveOperationException {
        return invokeFloat1(bindings.virtual(form.getClass(), bindingId, MT_OBJ_TO_FLOAT), form);
    }

    private void writeFloat(final Object form, final String bindingId, final float value)
            throws ReflectiveOperationException {
        invokeObjFloat(bindings.virtual(form.getClass(), bindingId, MT_OBJ_FLOAT_TO_VOID), form, value);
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
            }
        }
    }

    private record TransformBaseline(Point2 origin, float angleDegrees, float scale) {}
}
