package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.util.Objects;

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
    private final ClassLoader hostLoader;

    private Object actionContext;
    private TransformBaseline strokeBaseline;

    NativeRotationDeformerTargetAdapter(
            final Object deformer, final Object model, final int editLevel, final ClassLoader hostLoader)
            throws ReflectiveOperationException {
        this.deformer = Objects.requireNonNull(deformer, "deformer");
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.source = deformer.getClass().getMethod("getSource").invoke(deformer);
        final Object rawId = this.source.getClass().getMethod("getId").invoke(this.source);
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
            return readFloat(resolveEditableForm(), "getAngle", "getAngles");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to read RotationDeformer angle", failure);
        }
    }

    @Override
    public float scale() {
        try {
            return readFloat(resolveEditableForm(), "getScale", null);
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
            writeFloat(form, "setAngle", "setAngles", base.angleDegrees() + angleDeltaDegrees);
            writeFloat(form, "setScale", null, base.scale() * scaleMultiplier);
            propagateModelChanges();
            notifySourceUpdated();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to apply RotationDeformer transform delta", failure);
        }
    }

    private TransformBaseline readBaseline() throws ReflectiveOperationException {
        final Object form = resolveEditableForm();
        return new TransformBaseline(
                readOrigin(form), readFloat(form, "getAngle", "getAngles"), readFloat(form, "getScale", null));
    }

    private Object resolveEditableForm() throws ReflectiveOperationException {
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
                        return editableForm;
                    }
                }
            } catch (NoSuchMethodException | ClassNotFoundException ignored) {
                // Fall back to deformer current/interpolated keyform.
            }
        }
        for (final String methodName : new String[] {"getCurrentKeyform", "getInterpolatedForm"}) {
            try {
                final Object form = deformer.getClass().getMethod(methodName).invoke(deformer);
                if (form != null) {
                    return form;
                }
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new IllegalStateException("RotationDeformer editable keyform is unavailable");
    }

    private static Point2 readOrigin(final Object form) throws ReflectiveOperationException {
        try {
            final float x = ((Number) form.getClass().getMethod("getOriginX").invoke(form)).floatValue();
            final float y = ((Number) form.getClass().getMethod("getOriginY").invoke(form)).floatValue();
            return new Point2(x, y);
        } catch (NoSuchMethodException fallback) {
            final Object origin = form.getClass().getMethod("getOrigin").invoke(form);
            final float x = ((Number) origin.getClass().getMethod("getX").invoke(origin)).floatValue();
            final float y = ((Number) origin.getClass().getMethod("getY").invoke(origin)).floatValue();
            return new Point2(x, y);
        }
    }

    private static void writeOrigin(final Object form, final float x, final float y)
            throws ReflectiveOperationException {
        try {
            form.getClass().getMethod("setOriginX", float.class).invoke(form, x);
            form.getClass().getMethod("setOriginY", float.class).invoke(form, y);
        } catch (NoSuchMethodException fallback) {
            final Object origin = form.getClass().getMethod("getOrigin").invoke(form);
            origin.getClass().getMethod("setX", float.class).invoke(origin, x);
            origin.getClass().getMethod("setY", float.class).invoke(origin, y);
        }
    }

    private static float readFloat(final Object form, final String primary, final String secondary)
            throws ReflectiveOperationException {
        try {
            return ((Number) form.getClass().getMethod(primary).invoke(form)).floatValue();
        } catch (NoSuchMethodException fallback) {
            if (secondary == null) {
                throw fallback;
            }
            return ((Number) form.getClass().getMethod(secondary).invoke(form)).floatValue();
        }
    }

    private static void writeFloat(final Object form, final String primary, final String secondary, final float value)
            throws ReflectiveOperationException {
        try {
            form.getClass().getMethod(primary, float.class).invoke(form, value);
        } catch (NoSuchMethodException fallback) {
            if (secondary == null) {
                throw fallback;
            }
            form.getClass().getMethod(secondary, float.class).invoke(form, value);
        }
    }

    private void propagateModelChanges() throws ReflectiveOperationException {
        try {
            model.getClass().getMethod("update").invoke(model);
        } catch (NoSuchMethodException ignored) {
            // Live Cubism updates calculated deformer forms via CECompletePack.updateParameter(false).
        }
    }

    private void notifySourceUpdated() {
        try {
            source.getClass().getMethod(SET_UPDATED_FLAG_METHOD).invoke(source);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private record TransformBaseline(Point2 origin, float angleDegrees, float scale) {}
}
