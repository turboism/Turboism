package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;

/**
 * Shared permission-checked {@link ParameterControllers} wrapper used by both
 * {@link PermissionCheckedModel#parameterControllers()} and
 * {@link PermissionCheckedAnimationTrack#parameterControllers()}.
 */
final class PermissionCheckedParameterControllers implements ParameterControllers {

    private final CubismFacadeImpl facade;
    private final String defaultSubject;
    private final ParameterControllers delegate;

    PermissionCheckedParameterControllers(
            final CubismFacadeImpl facade, final String defaultSubject, final ParameterControllers delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.defaultSubject = Objects.requireNonNull(defaultSubject, "defaultSubject");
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
        final String subject = checked.pointGuid() != null
                ? checked.pointGuid()
                : checked.kind().name();
        return facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, subject, () -> delegate.upsertPoint(checked));
    }

    @Override
    public void movePoint(final String pointGuid, final PointPosition position) {
        facade.requireModelWrite("model.parameterControllers.movePoint");
        final String checkedGuid = Objects.requireNonNull(pointGuid, "pointGuid");
        final PointPosition checkedPos = Objects.requireNonNull(position, "position");
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                checkedGuid,
                () -> delegate.movePoint(checkedGuid, checkedPos));
    }

    @Override
    public void removePoint(final String pointGuid) {
        facade.requireModelWrite("model.parameterControllers.removePoint");
        final String checkedGuid = Objects.requireNonNull(pointGuid, "pointGuid");
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, checkedGuid, () -> delegate.removePoint(checkedGuid));
    }

    @Override
    public void upsertController(final ControllerSpec spec) {
        facade.requireModelWrite("model.parameterControllers.upsertController");
        final ControllerSpec checked = Objects.requireNonNull(spec, "spec");
        final String subject = checked.controllerGuid() != null ? checked.controllerGuid() : checked.name();
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, subject, () -> delegate.upsertController(checked));
    }

    @Override
    public void removeController(final String controllerGuid) {
        facade.requireModelWrite("model.parameterControllers.removeController");
        final String checkedGuid = Objects.requireNonNull(controllerGuid, "controllerGuid");
        facade.runSemanticConfirmed(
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
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, defaultSubject, () -> delegate.importJson(checkedJson));
    }

    @Override
    public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.convertToLineController");
        final String start = Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        final String end = Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        return facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                start + "->" + end,
                () -> delegate.convertToLineController(start, end));
    }

    @Override
    public List<String> splitLineController(final String lineControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.splitLineController");
        final String checked = Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS, checked, () -> delegate.splitLineController(checked));
    }

    @Override
    public String reverseLineControllerDirection(final String lineControllerGuid) {
        facade.requireModelWrite("model.parameterControllers.reverseLineControllerDirection");
        final String checked = Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        return facade.runSemanticWithOutcome(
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
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                defaultSubject,
                () -> delegate.setCalculationOrder(checked));
    }

    @Override
    public PreviewBakeResult previewBake() {
        facade.requireModelWrite("model.parameterControllers.previewBake");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS, defaultSubject, delegate::previewBake);
    }
}
