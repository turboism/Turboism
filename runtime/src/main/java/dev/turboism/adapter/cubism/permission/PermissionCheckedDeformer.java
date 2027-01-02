package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.DeformerShapeLifecycleEvent;
import dev.turboism.sdk.cubism.event.KeyformEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked Deformer views for one model generation. */
class PermissionCheckedDeformer implements dev.turboism.sdk.cubism.model.Deformer {
    protected final PermissionCheckedFacadeSupport facade;
    private final Object wrapperOwner;
    protected final dev.turboism.sdk.cubism.model.Deformer delegate;

    PermissionCheckedDeformer(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final dev.turboism.sdk.cubism.model.Deformer delegate) {
        this.facade = facade;
        this.wrapperOwner = Objects.requireNonNull(wrapperOwner, "wrapperOwner");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    final boolean ownedBy(final Object owner) {
        return wrapperOwner == owner;
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return facade.probeOrdinaryKeyformWriteSupport(
                "deformer.ordinaryKeyformWriteSupport", delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public dev.turboism.sdk.ui.appearance.model.DeformerAppearance ui() {
        facade.requireModelRead("deformer.ui");
        return delegate.ui();
    }

    @Override
    public dev.turboism.sdk.cubism.id.DeformerId id() {
        facade.requireModelRead("deformer.id");
        return delegate.id();
    }

    @Override
    public int index() {
        facade.requireModelRead("deformer.index");
        return delegate.index();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.PartId> parentPartId() {
        facade.requireModelRead("deformer.parentPartId");
        return delegate.parentPartId();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.id.DeformerId> parentDeformerId() {
        facade.requireModelRead("deformer.parentDeformerId");
        return delegate.parentDeformerId();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        facade.requireModelRead("deformer.parameterIds");
        return delegate.parameterIds();
    }

    @Override
    public String name() {
        facade.requireModelRead("deformer.name");
        return delegate.name();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("deformer.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setName(name));
    }

    @Override
    public void setParent(final dev.turboism.sdk.cubism.model.Part parent, final int index) {
        facade.requireModelWrite("deformer.setParentPart");
        final dev.turboism.sdk.cubism.model.Part unwrapped =
                PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public void setParent(final dev.turboism.sdk.cubism.model.Deformer parent, final int index) {
        facade.requireModelWrite("deformer.setParentDeformer");
        final dev.turboism.sdk.cubism.model.Deformer unwrapped =
                PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("deformer.visible");
        return delegate.visible();
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("deformer.setVisible");
        facade.runSemantic(
                CubismOperation.SET_DEFORMER_VISIBLE,
                id().value(),
                delegate::visible,
                () -> facade.editorObjectLifecycle().deformer().setVisible(this, visible, delegate::setVisible));
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("deformer.locked");
        return delegate.locked();
    }

    @Override
    public void setLocked(final boolean locked) {
        facade.requireModelWrite("deformer.setLocked");
        facade.runSemantic(
                CubismOperation.SET_DEFORMER_LOCKED,
                id().value(),
                delegate::locked,
                () -> facade.editorObjectLifecycle().deformer().setLocked(this, locked, delegate::setLocked));
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("deformer.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("deformer.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("deformer.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("deformer.setOpacity");
        facade.runSemantic(
                CubismOperation.SET_DEFORMER_OPACITY,
                id().value(),
                delegate::getOpacity,
                () -> facade.editorObjectLifecycle().deformer().setOpacity(this, opacity, delegate::setOpacity));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color multiplyColor() {
        facade.requireModelRead("deformer.multiplyColor");
        return delegate.multiplyColor();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color screenColor() {
        facade.requireModelRead("deformer.screenColor");
        return delegate.screenColor();
    }

    @Override
    public int parentPartIndex() {
        facade.requireModelRead("deformer.parentPartIndex");
        return delegate.parentPartIndex();
    }

    @Override
    public int parentDeformerIndex() {
        facade.requireModelRead("deformer.parentDeformerIndex");
        return delegate.parentDeformerIndex();
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        facade.requireModelRead("deformer.parameters");
        return delegate.parameters();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        facade.requireModelRead("deformer.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
        facade.requireModelRead("deformer.getNormalParameterBindings");
        return delegate.getNormalParameterBindings();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
        facade.requireModelRead("deformer.getCombinedParameterBindings");
        return delegate.getCombinedParameterBindings();
    }

    @Override
    public void setId(final dev.turboism.sdk.cubism.id.DeformerId id) {
        facade.requireModelWrite("deformer.setId");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DEFORMER_PROPERTIES, delegate.id().value(), () -> delegate.setId(id));
    }

    @Override
    public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("deformer.setMultiplyColor");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setMultiplyColor(color));
    }

    @Override
    public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("deformer.setScreenColor");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setScreenColor(color));
    }

    @Override
    public void setTargetDeformer(final Optional<dev.turboism.sdk.cubism.id.DeformerId> targetDeformer) {
        facade.requireModelWrite("deformer.setTargetDeformer");
        facade.runSemanticConfirmed(
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setTargetDeformer(targetDeformer));
    }

    @Override
    public boolean hasOriginalShape() {
        facade.requireModelRead("deformer.hasOriginalShape");
        return delegate.hasOriginalShape();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.Deformer.OriginalShape> originalShape() {
        facade.requireModelRead("deformer.originalShape");
        return delegate.originalShape();
    }

    @Override
    public void setOriginalShapeAutoRefresh(final boolean autoRefreshAvailable) {
        facade.requireModelWrite("deformer.setOriginalShapeAutoRefresh");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = delegate.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.SET_ORIGINAL_SHAPE_AUTO_REFRESH,
                        Optional.empty(),
                        Optional.of(autoRefreshAvailable),
                        () -> delegate.setOriginalShapeAutoRefresh(autoRefreshAvailable)));
    }

    @Override
    public void lockOriginalShapeAutoRefresh() {
        facade.requireModelWrite("deformer.lockOriginalShapeAutoRefresh");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = delegate.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.LOCK_ORIGINAL_SHAPE_AUTO_REFRESH,
                        Optional.empty(),
                        Optional.empty(),
                        delegate::lockOriginalShapeAutoRefresh));
    }

    @Override
    public void restoreOriginalShape() {
        facade.requireModelWrite("deformer.restoreOriginalShape");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = delegate.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.RESTORE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        delegate::restoreOriginalShape));
    }

    @Override
    public void updateOriginalShape() {
        facade.requireModelWrite("deformer.updateOriginalShape");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = delegate.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.UPDATE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        delegate::updateOriginalShape));
    }

    @Override
    public void deleteOriginalShape() {
        facade.requireModelWrite("deformer.deleteOriginalShape");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = delegate.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.DELETE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        delegate::deleteOriginalShape));
    }

    @Override
    public dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult deleteAndReflectToChildren() {
        facade.requireModelWrite("deformer.deleteAndReflectToChildren");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_DEFORMERS,
                delegate.id().value(),
                delegate::deleteAndReflectToChildren);
    }

    @Override
    public dev.turboism.sdk.cubism.model.Point2 transformLocalToCanvas(
            final dev.turboism.sdk.cubism.model.Point2 localPoint) {
        facade.requireModelRead("deformer.transformLocalToCanvas");
        return delegate.transformLocalToCanvas(localPoint);
    }

    @Override
    public dev.turboism.sdk.cubism.model.Point2 transformCanvasToLocal(
            final dev.turboism.sdk.cubism.model.Point2 canvasPoint) {
        facade.requireModelRead("deformer.transformCanvasToLocal");
        return delegate.transformCanvasToLocal(canvasPoint);
    }
}

final class PermissionCheckedWarpDeformer extends PermissionCheckedDeformer
        implements dev.turboism.sdk.cubism.model.WarpDeformer {
    final dev.turboism.sdk.cubism.model.WarpDeformer warp;

    PermissionCheckedWarpDeformer(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final dev.turboism.sdk.cubism.model.WarpDeformer delegate) {
        super(facade, wrapperOwner, delegate);
        this.warp = delegate;
    }

    private static final String BEZIER_READ = "warpDeformer.bezierGrid";
    private static final String BEZIER_WRITE = "warpDeformer.replaceBezierGrid";

    @Override
    public java.util.Optional<BezierGrid> bezierGrid(int level) {
        facade.requireModelRead(BEZIER_READ);
        return warp.bezierGrid(level);
    }

    @Override
    public BezierEditType globalBezierEditType() {
        facade.requireModelRead(BEZIER_READ);
        return warp.globalBezierEditType();
    }

    @Override
    public void setGlobalBezierEditType(BezierEditType type) {
        facade.requireModelWrite(BEZIER_WRITE);
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                warp.id().value(),
                () -> warp.setGlobalBezierEditType(type));
    }

    @Override
    public void replaceBezierGrid(BezierGrid grid) {
        facade.requireModelWrite(BEZIER_WRITE);
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = warp.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.REPLACE_BEZIER_GRID,
                        grid == null ? Optional.empty() : Optional.of(grid.level()),
                        Optional.empty(),
                        () -> warp.replaceBezierGrid(grid)));
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpGrid grid() {
        facade.requireModelRead("warpDeformer.grid");
        return warp.grid();
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("warpDeformer.authoringSnapshot");
        return warp.authoringSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot evaluationSnapshot() {
        facade.requireModelRead("warpDeformer.evaluationSnapshot");
        return warp.evaluationSnapshot();
    }

    @Override
    public void setCurrentKeyformCanvasPositions(
            final dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.Point2> canvasControlPoints) {
        facade.requireModelWrite("warpDeformer.setCurrentKeyformCanvasPositions");
        final var input = List.copyOf(canvasControlPoints);
        final var coordinator = facade.editorObjectLifecycle().deformer();
        facade.runVetoGuardedSemanticConfirmed(
                coordinator,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                warp.id().value(),
                () -> coordinator.setCurrentKeyformCanvasPositions(
                        warp, input, effective -> warp.setCurrentKeyformCanvasPositions(expected, effective)));
    }

    @Override
    public void setOrdinaryKeyformPositions(
            final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.WarpKeyformPositions> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformPositions(expected, input)));
    }

    @Override
    public void setOrdinaryKeyformCanvasPositions(
            final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.WarpKeyformPositions> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformCanvasPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_CANVAS_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformCanvasPositions(expected, input)));
    }

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.WarpKeyformValues> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformValues(expected, input)));
    }

    @Override
    public dev.turboism.sdk.cubism.model.WarpMorphSnapshot morphSnapshot() {
        facade.requireModelRead("warpDeformer.morphSnapshot");
        return warp.morphSnapshot();
    }

    @Override
    public void createOpacityMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final float keyValue,
            final float absoluteOpacity) {
        facade.requireModelWrite("warpDeformer.createOpacityMorphKeyform");
        if (java.util.Objects.requireNonNull(parameterId, "parameterId").value().isBlank()
                || !Float.isFinite(keyValue)
                || !Float.isFinite(absoluteOpacity)
                || absoluteOpacity < 0f
                || absoluteOpacity > 1f) throw new IllegalArgumentException("invalid Warp opacity morph key");
        facade.runSemantic(
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                warp.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                warp::morphSnapshot,
                () -> warp.createOpacityMorphKeyform(parameterId, keyValue, absoluteOpacity));
    }

    @Override
    public void createMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final float keyValue,
            final List<dev.turboism.sdk.cubism.model.Point2> controls) {
        facade.requireModelWrite("warpDeformer.createMorphKeyform");
        Objects.requireNonNull(parameterId, "parameterId");
        final var input = List.copyOf(controls);
        if (!Float.isFinite(keyValue) || input.isEmpty())
            throw new IllegalArgumentException("finite morph key and non-empty controls required");
        facade.runSemantic(
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                warp.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                warp::morphSnapshot,
                () -> warp.createMorphKeyform(parameterId, keyValue, input));
    }

    @Override
    public void replaceGrid(final dev.turboism.sdk.cubism.model.WarpGrid grid) {
        facade.requireModelWrite("warpDeformer.replaceGrid");
        facade.runSemantic(
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                id().value(),
                warp::grid,
                () -> facade.editorObjectLifecycle().deformer().replaceGrid(this, grid, warp::replaceGrid));
    }

    @Override
    public void smartExpand() {
        facade.requireModelWrite("warpDeformer.smartExpand");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = warp.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.SMART_EXPAND,
                        Optional.empty(),
                        Optional.empty(),
                        warp::smartExpand));
    }

    @Override
    public void reshape(final int editLevel) {
        facade.requireModelWrite("warpDeformer.reshape");
        final var events = facade.editorObjectLifecycle().deformerShapeEvents();
        final var deformerId = warp.id();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                deformerId.value(),
                () -> events.runVoidLifecycle(
                        deformerId,
                        DeformerShapeLifecycleEvent.Operation.RESHAPE,
                        Optional.of(editLevel),
                        Optional.empty(),
                        () -> warp.reshape(editLevel)));
    }

    @Override
    public dev.turboism.sdk.cubism.model.DeformerContainmentReport validateContainment() {
        facade.requireModelRead("warpDeformer.validateContainment");
        return warp.validateContainment();
    }
}

final class PermissionCheckedRotationDeformer extends PermissionCheckedDeformer
        implements dev.turboism.sdk.cubism.model.RotationDeformer {
    final dev.turboism.sdk.cubism.model.RotationDeformer rotation;

    PermissionCheckedRotationDeformer(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final dev.turboism.sdk.cubism.model.RotationDeformer delegate) {
        super(facade, wrapperOwner, delegate);
        this.rotation = delegate;
    }

    @Override
    public float baseAngle() {
        facade.requireModelRead("rotationDeformer.baseAngle");
        return rotation.baseAngle();
    }

    @Override
    public void setBaseAngle(final float angle) {
        facade.requireModelWrite("rotationDeformer.setBaseAngle");
        facade.runSemantic(
                CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE,
                id().value(),
                rotation::baseAngle,
                () -> facade.editorObjectLifecycle().deformer().setBaseAngle(this, angle, rotation::setBaseAngle));
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("rotationDeformer.authoringSnapshot");
        return rotation.authoringSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot evaluationSnapshot() {
        facade.requireModelRead("rotationDeformer.evaluationSnapshot");
        return rotation.evaluationSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationMorphSnapshot morphSnapshot() {
        facade.requireModelRead("rotationDeformer.morphSnapshot");
        return rotation.morphSnapshot();
    }

    @Override
    public void createOpacityMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final float keyValue,
            final float absoluteOpacity) {
        facade.requireModelWrite("rotationDeformer.createOpacityMorphKeyform");
        if (java.util.Objects.requireNonNull(parameterId, "parameterId").value().isBlank()
                || !Float.isFinite(keyValue)
                || !Float.isFinite(absoluteOpacity)
                || absoluteOpacity < 0f
                || absoluteOpacity > 1f) throw new IllegalArgumentException("invalid Rotation opacity morph key");
        facade.runSemantic(
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                rotation.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                rotation::morphSnapshot,
                () -> rotation.createOpacityMorphKeyform(parameterId, keyValue, absoluteOpacity));
    }

    @Override
    public void createMorphKeyform(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final float keyValue,
            final dev.turboism.sdk.cubism.model.RotationDeformerForm absoluteForm) {
        facade.requireModelWrite("rotationDeformer.createMorphKeyform");
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(absoluteForm, "absoluteForm");
        if (!Float.isFinite(keyValue)) throw new IllegalArgumentException("finite morph key required");
        facade.runSemantic(
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                rotation.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                rotation::morphSnapshot,
                () -> rotation.createMorphKeyform(parameterId, keyValue, absoluteForm));
    }

    @Override
    public void setOrdinaryKeyformForms(
            final dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.RotationKeyformForm> edits) {
        facade.requireModelWrite("rotationDeformer.setOrdinaryKeyformForms");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = rotation.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_FORMS,
                        Optional.empty(),
                        input.size(),
                        () -> rotation.setOrdinaryKeyformForms(expected, input)));
    }

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.RotationKeyformValues> edits) {
        facade.requireModelWrite("rotationDeformer.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = rotation.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> rotation.setOrdinaryKeyformValues(expected, input)));
    }

    @Override
    public dev.turboism.sdk.cubism.model.RotationDeformerForm form() {
        facade.requireModelRead("rotationDeformer.form");
        return rotation.form();
    }

    @Override
    public void replaceForm(final dev.turboism.sdk.cubism.model.RotationDeformerForm form) {
        facade.requireModelWrite("rotationDeformer.replaceForm");
        facade.runSemantic(
                CubismOperation.REPLACE_ROTATION_DEFORMER_FORM,
                id().value(),
                rotation::form,
                () -> facade.editorObjectLifecycle().deformer().replaceForm(this, form, rotation::replaceForm));
    }

    @Override
    public dev.turboism.sdk.cubism.id.ParameterId addRotationParameter(
            final String parameterName,
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final float maxAngle) {
        facade.requireModelWrite("rotationDeformer.addRotationParameter");
        final var events = facade.editorObjectLifecycle().parameterStructureEvents();
        final String deformerId = rotation.id().value();
        final List<dev.turboism.sdk.cubism.id.ParameterId> ids = parameterId == null ? List.of() : List.of(parameterId);
        return facade.runVetoGuardedSemantic(
                events,
                CubismOperation.MANAGE_DEFORMERS,
                deformerId,
                () -> events.runVetoedLifecycle(
                        ParameterStructureLifecycleEvent.Operation.ADD_ROTATION_PARAMETER,
                        deformerId,
                        ids,
                        Optional.empty(),
                        Optional.ofNullable(parameterName),
                        "addRotationParameter",
                        () -> rotation.addRotationParameter(parameterName, parameterId, maxAngle)));
    }
}
