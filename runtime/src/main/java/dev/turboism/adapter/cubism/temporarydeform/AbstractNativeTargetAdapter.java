package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared package-private base class for native-backed temporary-deform target adapters.
 */
abstract class AbstractNativeTargetAdapter implements NativeTemporaryDeformTarget {

    static final String LOG_COMPONENT = "temporary-deform";

    private final Object source;
    private final Object model;
    private final int editLevel;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;

    private Object actionContext;
    private TemporaryDeformFrameBatch frameBatch;
    private List<?> strokePointRefs;

    @FunctionalInterface
    interface TargetWriteAction {
        void run() throws ReflectiveOperationException;
    }

    @FunctionalInterface
    interface PointRefResolver {
        List<?> resolve() throws ReflectiveOperationException;
    }

    AbstractNativeTargetAdapter(
            final Object target,
            final String targetParamName,
            final String targetOwnerAlias,
            final String targetGetSourceBindingId,
            final Object model,
            final int editLevel,
            final ClassLoader hostLoader,
            final HostClassCache classes,
            final TemporaryDeformHostBindings bindings)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, targetParamName);
        this.model = Objects.requireNonNull(model, "model");
        this.editLevel = editLevel;
        Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = Objects.requireNonNull(classes, "classes");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.source = bindings.invoke0(targetOwnerAlias, targetGetSourceBindingId, target, "getSource");
    }

    @Override
    public final Object source() {
        return source;
    }

    final Object model() {
        return model;
    }

    final HostClassCache classes() {
        return classes;
    }

    final TemporaryDeformHostBindings bindings() {
        return bindings;
    }

    final Object actionContext() {
        return actionContext;
    }

    final List<?> strokePointRefs() {
        return strokePointRefs;
    }

    final void setStrokePointRefs(final List<?> refs) {
        this.strokePointRefs = refs;
    }

    final void clearStrokePointRefs() {
        this.strokePointRefs = null;
    }

    @Override
    public final void setActionContext(final Object actionContext) {
        if (this.actionContext != actionContext) {
            this.actionContext = actionContext;
            onActionContextChanged(actionContext);
        }
    }

    /** Hook invoked when {@link #setActionContext(Object)} receives a different context instance. */
    protected void onActionContextChanged(final Object newActionContext) {}

    @Override
    public final void setFrameBatch(final TemporaryDeformFrameBatch batch) {
        this.frameBatch = batch;
    }

    @Override
    public final TemporaryDeformContext.DeformTarget asSdkTarget() {
        return (TemporaryDeformContext.DeformTarget) this;
    }

    public final int editLevel() {
        return editLevel;
    }

    final void runTargetWrite(final TargetWriteAction writeAction) throws ReflectiveOperationException {
        final TemporaryDeformFrameBatch batch = frameBatch;
        if (batch != null) {
            batch.beforeTargetWrite(this);
        }
        writeAction.run();
        if (batch != null) {
            batch.markDirty(this, model);
        } else {
            NativeTargetHostSupport.propagateModelChanges(model);
        }
        NativeTargetHostSupport.notifySourceUpdated(bindings, source);
    }

    final List<Point2> capturePointRefCanvasPoints(final PointRefResolver pointRefResolver)
            throws ReflectiveOperationException {
        return NativeTargetHostSupport.captureCanvasPoints(bindings, pointRefResolver.resolve());
    }

    final List<?> resolveStrokePointRefs(final PointRefResolver pointRefResolver, final List<Point2> strokeBaseline)
            throws ReflectiveOperationException {
        List<?> refs = strokePointRefs;
        if (refs == null || (strokeBaseline != null && refs.size() != strokeBaseline.size())) {
            refs = pointRefResolver.resolve();
            if (strokeBaseline != null) {
                strokePointRefs = refs;
            }
        }
        return refs;
    }

    final void applyPointRefDeltas(
            final Map<Integer, Point2> deltaByIndex,
            final String deltaParamName,
            final List<Point2> strokeBaseline,
            final PointRefResolver pointRefResolver,
            final String failureMessage) {
        Objects.requireNonNull(deltaByIndex, deltaParamName);
        if (deltaByIndex.isEmpty()) {
            return;
        }
        try {
            final List<Point2> baseline =
                    strokeBaseline != null ? strokeBaseline : capturePointRefCanvasPoints(pointRefResolver);
            List<?> refs = strokePointRefs;
            if (refs == null || refs.size() != baseline.size()) {
                refs = pointRefResolver.resolve();
                if (strokeBaseline != null) {
                    strokePointRefs = refs;
                }
            }
            if (refs == null || refs.size() != baseline.size()) {
                return;
            }
            final List<?> resolvedRefs = refs;
            runTargetWrite(() -> NativeTargetHostSupport.setPointRefPositions(
                    bindings, classes, resolvedRefs, baseline, deltaByIndex));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failureMessage, failure);
        }
    }
}
