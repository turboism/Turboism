package dev.turboism.adapter.host;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

final class SessionParameterControllers
        implements ParameterControllers, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private final DynamicCubismModelAccess host;
    private final long generation;
    private final ParameterControllers delegate;

    SessionParameterControllers(
            final DynamicCubismModelAccess host, final long generation, final ParameterControllers delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public List<ParameterControllerMarker> controllers() {
        return host.guarded(generation, delegate::controllers);
    }

    @Override
    public List<ParameterControllerPoint> points() {
        return host.guarded(generation, delegate::points);
    }

    @Override
    public String upsertPoint(final PointSpec spec) {
        Objects.requireNonNull(spec, "spec");
        return host.guarded(generation, () -> delegate.upsertPoint(spec));
    }

    @Override
    public void movePoint(final String pointGuid, final PointPosition position) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        Objects.requireNonNull(position, "position");
        host.guardedVoid(generation, () -> delegate.movePoint(pointGuid, position));
    }

    @Override
    public void removePoint(final String pointGuid) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        host.guardedVoid(generation, () -> delegate.removePoint(pointGuid));
    }

    @Override
    public void upsertController(final ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        host.guardedVoid(generation, () -> delegate.upsertController(spec));
    }

    @Override
    public void removeController(final String controllerGuid) {
        Objects.requireNonNull(controllerGuid, "controllerGuid");
        host.guardedVoid(generation, () -> delegate.removeController(controllerGuid));
    }

    @Override
    public String exportJson() {
        return host.guarded(generation, delegate::exportJson);
    }

    @Override
    public void importJson(final String json) {
        Objects.requireNonNull(json, "json");
        host.guardedVoid(generation, () -> delegate.importJson(json));
    }

    @Override
    public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
        Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        return host.guarded(generation, () -> delegate.convertToLineController(startControllerGuid, endControllerGuid));
    }

    @Override
    public List<String> splitLineController(final String lineControllerGuid) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return host.guarded(generation, () -> delegate.splitLineController(lineControllerGuid));
    }

    @Override
    public String reverseLineControllerDirection(final String lineControllerGuid) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return host.guarded(generation, () -> delegate.reverseLineControllerDirection(lineControllerGuid));
    }

    @Override
    public List<CalculationOrderEntry> calculationOrder() {
        return host.guarded(generation, delegate::calculationOrder);
    }

    @Override
    public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
        Objects.requireNonNull(order, "order");
        host.guardedVoid(generation, () -> delegate.setCalculationOrder(order));
    }

    @Override
    public PreviewBakeResult bake() {
        return host.guarded(generation, delegate::bake);
    }

    @Override
    public PreviewBakeResult bake(final Collection<String> headControllerGuids) {
        Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        return host.guarded(generation, () -> delegate.bake(headControllerGuids));
    }

    @Override
    @Deprecated
    public PreviewBakeResult previewBake() {
        return host.guarded(generation, delegate::previewBake);
    }

    @Override
    public boolean hasPreviewCacheForFrame(final int frame) {
        return host.guarded(generation, () -> delegate.hasPreviewCacheForFrame(frame));
    }

    @Override
    public int countPreviewCachedFrames(final int startFrame, final int endFrame) {
        return host.guarded(generation, () -> delegate.countPreviewCachedFrames(startFrame, endFrame));
    }

    @Override
    public boolean refreshPreviewCache() {
        return host.guarded(generation, delegate::refreshPreviewCache);
    }

    @Override
    public void clearPreviewCache() {
        host.guardedVoid(generation, delegate::clearPreviewCache);
    }
}
