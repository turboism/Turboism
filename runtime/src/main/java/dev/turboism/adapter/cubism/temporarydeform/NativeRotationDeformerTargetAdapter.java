package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Optional;

/**
 * Native-backed {@link TemporaryDeformContext.RotationDeformerTarget} wrapping one selected
 * {@code CRotationDeformer} for origin/angle/scale transform edits.
 */
final class NativeRotationDeformerTargetAdapter
        implements TemporaryDeformContext.RotationDeformerTarget, NativeTemporaryDeformTarget {

    private static final String HOST_EDITABLE_FORM = hostSymbol("editableForm");
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String SET_UPDATED_FLAG_METHOD = hostSymbol("aCDeformerSource.setUpdatedFlag");
    private static final String LOG_COMPONENT = "temporary-deform";

    private final Object deformer;
    private final Object source;
    private final Object model;
    private final DeformerId deformerId;
    private final int editLevel;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;

    private Object actionContext;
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
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.source = bindings.invoke0("rotationDeformer", "rotationDeformerGetSource", deformer, "getSource");
        final Object rawId = bindings.invoke0("deformerSource", "deformerSourceGetId", this.source, "getId");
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
            return bindings.invokeFloat0(
                    "rotationDeformerForm", "rotationFormGetAngle", resolveEditableForm(), "getAngle");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer angle", failure);
        }
    }

    @Override
    public float scale() {
        try {
            return bindings.invokeFloat0(
                    "rotationDeformerForm", "rotationFormGetScale", resolveEditableForm(), "getScale");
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
            bindings.invokeVoidFloat(
                    "rotationDeformerForm",
                    "rotationFormSetAngle",
                    form,
                    "setAngle",
                    base.angleDegrees() + angleDeltaDegrees);
            bindings.invokeVoidFloat(
                    "rotationDeformerForm", "rotationFormSetScale", form, "setScale", base.scale() * scaleMultiplier);
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply RotationDeformer transform delta", failure);
        }
    }

    private TransformBaseline readBaseline() throws ReflectiveOperationException {
        final Object form = resolveEditableForm();
        return new TransformBaseline(
                readOrigin(form),
                bindings.invokeFloat0("rotationDeformerForm", "rotationFormGetAngle", form, "getAngle"),
                bindings.invokeFloat0("rotationDeformerForm", "rotationFormGetScale", form, "getScale"));
    }

    private Object resolveEditableForm() throws ReflectiveOperationException {
        if (actionContext != null) {
            final Object guid = readSourceGuid();
            if (guid != null) {
                final Object editableForm = resolveEditableFormByGuid(guid);
                if (editableForm != null) {
                    return editableForm;
                }
            }
        }
        if (TemporaryDeformHostBindings.isCubismHostClass(deformer.getClass())
                || bindings.isHostInstance("rotationDeformer", deformer)) {
            for (final String bindingId :
                    new String[] {"rotationDeformerGetCurrentKeyform", "rotationDeformerGetInterpolatedForm"}) {
                final MethodHandle mh = bindings.resolveVirtualFor(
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
            final Method getter = HostHandleBinder.optionalPublicMethod(deformer.getClass(), methodName);
            if (getter != null) {
                final Object form = TemporaryDeformHostBindings.invokeMethod(getter, deformer);
                if (form != null) {
                    return form;
                }
            }
        }
        throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
    }

    private Object readSourceGuid() throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                source, "controllableSource", "controllableSourceGetGuid", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
        if (mh != null) {
            return TemporaryDeformHostBindings.invokeHandle(mh, source);
        }
        final Method getGuid =
                HostHandleBinder.optionalPublicMethod(source.getClass(), hostSymbol("controllableSource.getGuid"));
        return getGuid != null ? TemporaryDeformHostBindings.invokeMethod(getGuid, source) : null;
    }

    private Object resolveEditableFormByGuid(final Object guid) throws ReflectiveOperationException {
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

    private Point2 readOrigin(final Object form) throws ReflectiveOperationException {
        if (bindings.isHostInstance("rotationDeformerForm", form)) {
            final float x = bindings.invokeFloat0("rotationDeformerForm", "rotationFormGetOriginX", form, "getOriginX");
            final float y = bindings.invokeFloat0("rotationDeformerForm", "rotationFormGetOriginY", form, "getOriginY");
            return new Point2(x, y);
        }
        final Class<?> formClass = form.getClass();
        final Method getOriginX =
                HostHandleBinder.optionalPublicMethod(formClass, hostSymbol("rotationDeformerForm.getOriginX"));
        final Method getOriginY =
                HostHandleBinder.optionalPublicMethod(formClass, hostSymbol("rotationDeformerForm.getOriginY"));
        if (getOriginX != null && getOriginY != null) {
            final float x = ((Number) TemporaryDeformHostBindings.invokeMethod(getOriginX, form)).floatValue();
            final float y = ((Number) TemporaryDeformHostBindings.invokeMethod(getOriginY, form)).floatValue();
            return new Point2(x, y);
        }
        final Object origin = TemporaryDeformHostBindings.invokePublic(form, "getOrigin", new Class<?>[0]);
        return new Point2(bindings.readVecX(origin), bindings.readVecY(origin));
    }

    private void writeOrigin(final Object form, final float x, final float y) throws ReflectiveOperationException {
        if (bindings.isHostInstance("rotationDeformerForm", form)) {
            bindings.invokeVoidFloat("rotationDeformerForm", "rotationFormSetOriginX", form, "setOriginX", x);
            bindings.invokeVoidFloat("rotationDeformerForm", "rotationFormSetOriginY", form, "setOriginY", y);
            return;
        }
        final Class<?> formClass = form.getClass();
        final Method setOriginX = HostHandleBinder.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.setOriginX"), float.class);
        final Method setOriginY = HostHandleBinder.optionalPublicMethod(
                formClass, hostSymbol("rotationDeformerForm.setOriginY"), float.class);
        if (setOriginX != null && setOriginY != null) {
            TemporaryDeformHostBindings.invokeMethod(setOriginX, form, x);
            TemporaryDeformHostBindings.invokeMethod(setOriginY, form, y);
            return;
        }
        final Object origin = TemporaryDeformHostBindings.invokePublic(form, "getOrigin", new Class<?>[0]);
        bindings.invokeVoidFloat("vec2", "vec2SetX", origin, "setX", x);
        bindings.invokeVoidFloat("vec2", "vec2SetY", origin, "setY", y);
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Method update =
                HostHandleBinder.optionalPublicMethod(model.getClass(), hostSymbol("cImageResource.update"));
        if (update != null) {
            TemporaryDeformHostBindings.invokeMethod(update, model);
        }
    }

    private void notifySourceUpdated() {
        try {
            if (bindings.isHostInstance("deformerSource", source)) {
                bindings.invokeVoid0("deformerSource", "deformerSourceSetUpdatedFlag", source, SET_UPDATED_FLAG_METHOD);
                return;
            }
            final Method setUpdated = HostHandleBinder.optionalPublicMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
            if (setUpdated != null) {
                TemporaryDeformHostBindings.invokeMethod(setUpdated, source);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private record TransformBaseline(Point2 origin, float angleDegrees, float scale) {}
}
