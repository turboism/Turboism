package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Permission-checked {@link ParameterControllers} view bound to a model or animation track scope. */
final class PermissionCheckedParameterControllers implements ParameterControllers {
    private final PermissionCheckedFacadeSupport facade;
    private final String subject;
    private final ParameterControllers delegate;

    PermissionCheckedParameterControllers(
            final PermissionCheckedFacadeSupport facade, final String subject, final ParameterControllers delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<ParameterControllerMarker> controllers() {
        facade.requireModelRead("model.parameterControllers.controllers");
        return delegate.controllers();
    }

    @Override
    public List<ParameterControllerPoint> points() {
        facade.requireModelRead("model.parameterControllers.points");
        return delegate.points();
    }

    @Override
    public String upsertPoint(final PointSpec spec) {
        facade.requireModelWrite("model.parameterControllers.upsertPoint");
        final PointSpec checked = Objects.requireNonNull(spec, "spec");
        final String eventSubject = checked.pointGuid() != null
                ? checked.pointGuid()
                : checked.kind().name();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                eventSubject,
                () -> delegate.upsertPoint(checked));
    }

    @Override
    public void movePoint(final String pointGuid, final PointPosition position) {
        facade.requireModelWrite("model.parameterControllers.movePoint");
        final String checkedGuid = Objects.requireNonNull(pointGuid, "pointGuid");
        final PointPosition checkedPos = Objects.requireNonNull(position, "position");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checkedGuid,
                () -> delegate.movePoint(checkedGuid, checkedPos));
    }

    @Override
    public void removePoint(final String pointGuid) {
        facade.requireModelWrite("model.parameterControllers.removePoint");
        final String checkedGuid = Objects.requireNonNull(pointGuid, "pointGuid");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checkedGuid,
                () -> delegate.removePoint(checkedGuid));
    }

    @Override
    public void upsertController(final ControllerSpec spec) {
        facade.requireModelWrite("model.parameterControllers.upsertController");
        final ControllerSpec checked = Objects.requireNonNull(spec, "spec");
        final String eventSubject = checked.controllerGuid() != null ? checked.controllerGuid() : checked.name();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                eventSubject,
                () -> delegate.upsertController(checked));
    }

    @Override
    public void removeController(final String controllerGuid) {
        facade.requireModelWrite("model.parameterControllers.removeController");
        final String checkedGuid = Objects.requireNonNull(controllerGuid, "controllerGuid");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checkedGuid,
                () -> delegate.removeController(checkedGuid));
    }

    @Override
    public String exportJson() {
        facade.requireModelRead("model.parameterControllers.exportJson");
        return delegate.exportJson();
    }

    @Override
    public void importJson(final String json) {
        facade.requireModelWrite("model.parameterControllers.importJson");
        final String checkedJson = Objects.requireNonNull(json, "json");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                subject,
                () -> delegate.importJson(checkedJson));
    }

    @Override
    public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.convertToLineController");
        final String start = Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        final String end = Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                start + "->" + end,
                () -> delegate.convertToLineController(start, end));
    }

    @Override
    public List<String> splitLineController(final String lineControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.splitLineController");
        final String checked = Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checked,
                () -> delegate.splitLineController(checked));
    }

    @Override
    public String reverseLineControllerDirection(final String lineControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.reverseLineControllerDirection");
        final String checked = Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checked,
                () -> delegate.reverseLineControllerDirection(checked));
    }

    @Override
    public List<CalculationOrderEntry> calculationOrder() {
        facade.requireModelRead("model.parameterControllers.calculationOrder");
        return delegate.calculationOrder();
    }

    @Override
    public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
        facade.requireModelWrite("model.parameterControllers.setCalculationOrder");
        final List<CalculationOrderUpdate> checked = Objects.requireNonNull(order, "order");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                subject,
                () -> delegate.setCalculationOrder(checked));
    }

    @Override
    public PreviewBakeResult bake() {
        facade.requireModelWrite("model.parameterControllers.bake");
        return facade.runSemanticWithOutcome(CubismOperation.BAKE_PARAMETER_CONTROLLERS, subject, delegate::bake);
    }

    @Override
    public PreviewBakeResult bake(final Collection<String> headControllerGuids) {
        facade.requireModelWrite("model.parameterControllers.bake");
        final Collection<String> checked = Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS, subject, () -> delegate.bake(checked));
    }

    @Override
    @Deprecated
    public PreviewBakeResult previewBake() {
        facade.requireModelWrite("model.parameterControllers.previewBake");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS, subject, delegate::previewBake);
    }

    @Override
    public boolean hasPreviewCacheForFrame(final int frame) {
        facade.requireModelRead("model.parameterControllers.hasPreviewCacheForFrame");
        return delegate.hasPreviewCacheForFrame(frame);
    }

    @Override
    public int countPreviewCachedFrames(final int startFrame, final int endFrame) {
        facade.requireModelRead("model.parameterControllers.countPreviewCachedFrames");
        return delegate.countPreviewCachedFrames(startFrame, endFrame);
    }

    @Override
    public boolean refreshPreviewCache() {
        facade.requireModelWrite("model.parameterControllers.refreshPreviewCache");
        return facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, subject, delegate::refreshPreviewCache);
    }

    @Override
    public void clearPreviewCache() {
        facade.requireModelWrite("model.parameterControllers.clearPreviewCache");
        facade.runSemanticConfirmed(CubismOperation.MANAGE_PARAMETER_CONTROLLERS, subject, delegate::clearPreviewCache);
    }
}
