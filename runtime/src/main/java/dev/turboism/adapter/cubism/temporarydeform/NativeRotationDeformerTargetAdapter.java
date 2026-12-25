package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.lang.invoke.MethodHandle;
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
    private static final String SET_UPDATED_FLAG_METHOD = "setUpdatedFlag";
    private static final String LOG_COMPONENT = "temporary-deform";

    private final Object deformer;
    private final Object source;
    private final Object model;
    private final DeformerId deformerId;
    private final int editLevel;
    private final HostClassCache classes;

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
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.source = ReflectHandles.invoke1(ReflectHandles.method(deformer.getClass(), "getSource"), deformer);
        final Object rawId =
                ReflectHandles.invoke1(ReflectHandles.method(this.source.getClass(), "getId"), this.source);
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
            return readFloat(resolveEditableForm(), "getAngle");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer angle", failure);
        }
    }

    @Override
    public float scale() {
        try {
            return readFloat(resolveEditableForm(), "getScale");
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
            writeFloat(form, "setAngle", base.angleDegrees() + angleDeltaDegrees);
            writeFloat(form, "setScale", base.scale() * scaleMultiplier);
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply RotationDeformer transform delta", failure);
        }
    }

    private TransformBaseline readBaseline() throws ReflectiveOperationException {
        final Object form = resolveEditableForm();
        return new TransformBaseline(readOrigin(form), readFloat(form, "getAngle"), readFloat(form, "getScale"));
    }

    private Object resolveEditableForm() throws ReflectiveOperationException {
        if (actionContext != null) {
            final Optional<MethodHandle> getGuid = ReflectHandles.optionalMethod(source.getClass(), "getGuid");
            final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS, false);
            if (getGuid.isPresent() && guidClass.isPresent()) {
                final Object guid = ReflectHandles.invoke1(getGuid.get(), source);
                if (guid != null) {
                    final Optional<MethodHandle> editableFormMethod = ReflectHandles.optionalMethod(
                            actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
                    if (editableFormMethod.isPresent()) {
                        final Object editableForm =
                                ReflectHandles.invoke(editableFormMethod.get(), actionContext, guid, false);
                        if (editableForm != null) {
                            return editableForm;
                        }
                    }
                }
            }
        }
        final Class<?> deformerClass = deformer.getClass();
        final Optional<MethodHandle> currentKeyform = ReflectHandles.optionalMethod(deformerClass, "getCurrentKeyform");
        if (currentKeyform.isPresent()) {
            final Object form = ReflectHandles.invoke1(currentKeyform.get(), deformer);
            if (form != null) {
                return form;
            }
        }
        final Optional<MethodHandle> interpolatedForm =
                ReflectHandles.optionalMethod(deformerClass, "getInterpolatedForm");
        if (interpolatedForm.isPresent()) {
            final Object form = ReflectHandles.invoke1(interpolatedForm.get(), deformer);
            if (form != null) {
                return form;
            }
        }
        throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
    }

    private static Point2 readOrigin(final Object form) throws ReflectiveOperationException {
        final Class<?> formClass = form.getClass();
        final Optional<MethodHandle> getOriginX = ReflectHandles.optionalMethod(formClass, "getOriginX");
        final Optional<MethodHandle> getOriginY = ReflectHandles.optionalMethod(formClass, "getOriginY");
        if (getOriginX.isPresent() && getOriginY.isPresent()) {
            final float x = ((Number) ReflectHandles.invoke1(getOriginX.get(), form)).floatValue();
            final float y = ((Number) ReflectHandles.invoke1(getOriginY.get(), form)).floatValue();
            return new Point2(x, y);
        }
        final Object origin = ReflectHandles.invoke1(ReflectHandles.method(formClass, "getOrigin"), form);
        final Class<?> originClass = origin.getClass();
        final float x =
                ((Number) ReflectHandles.invoke1(ReflectHandles.method(originClass, "getX"), origin)).floatValue();
        final float y =
                ((Number) ReflectHandles.invoke1(ReflectHandles.method(originClass, "getY"), origin)).floatValue();
        return new Point2(x, y);
    }

    private static void writeOrigin(final Object form, final float x, final float y)
            throws ReflectiveOperationException {
        final Class<?> formClass = form.getClass();
        final Optional<MethodHandle> setOriginX = ReflectHandles.optionalMethod(formClass, "setOriginX", float.class);
        final Optional<MethodHandle> setOriginY = ReflectHandles.optionalMethod(formClass, "setOriginY", float.class);
        if (setOriginX.isPresent() && setOriginY.isPresent()) {
            ReflectHandles.invokeVoidFloat(setOriginX.get(), form, x);
            ReflectHandles.invokeVoidFloat(setOriginY.get(), form, y);
            return;
        }
        final Object origin = ReflectHandles.invoke1(ReflectHandles.method(formClass, "getOrigin"), form);
        final Class<?> originClass = origin.getClass();
        ReflectHandles.invokeVoidFloat(ReflectHandles.method(originClass, "setX", float.class), origin, x);
        ReflectHandles.invokeVoidFloat(ReflectHandles.method(originClass, "setY", float.class), origin, y);
    }

    private static float readFloat(final Object form, final String methodName) throws ReflectiveOperationException {
        return ((Number) ReflectHandles.invoke1(ReflectHandles.method(form.getClass(), methodName), form)).floatValue();
    }

    private static void writeFloat(final Object form, final String methodName, final float value)
            throws ReflectiveOperationException {
        ReflectHandles.invokeVoidFloat(ReflectHandles.method(form.getClass(), methodName, float.class), form, value);
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        final Optional<MethodHandle> update = ReflectHandles.optionalMethod(model.getClass(), "update");
        if (update.isPresent()) {
            ReflectHandles.invoke1(update.get(), model);
        }
    }

    private void notifySourceUpdated() {
        final Optional<MethodHandle> setUpdatedFlag =
                ReflectHandles.optionalMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
        if (setUpdatedFlag.isEmpty()) {
            return;
        }
        try {
            ReflectHandles.invoke1(setUpdatedFlag.get(), source);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private record TransformBaseline(Point2 origin, float angleDegrees, float scale) {}
}
