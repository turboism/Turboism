package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.modeling.DeformerShapeLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Internal runtime bridge factory for constructing permission-checked Cubism handle wrappers from
 * {@code adapter.cubism}. Not part of the public SDK contract.
 */
public final class PermissionCheckedWrappers {

    private PermissionCheckedWrappers() {}

    /**
     * Wraps a {@link CubismModel} in a facade-scoped permission-checked view.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying model implementation
     * @return permission-checked model view
     */
    public static CubismModel wrapModel(final PermissionCheckedFacadeSupport facade, final CubismModel delegate) {
        return new PermissionCheckedModel(facade, delegate);
    }

    /**
     * Wraps an {@link OwnedMoc} in a declarative {@link ServiceGateInstaller}-backed permission view
     * that also gates instantiated {@link OwnedModel} handles while leaving {@code close()}
     * unguarded so plugin teardown can always release owned native allocations.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying owned MOC implementation
     * @return permission-checked owned MOC view
     */
    public static OwnedMoc wrapOwnedMoc(final PermissionCheckedFacadeSupport facade, final OwnedMoc delegate) {
        Objects.requireNonNull(facade, "facade");
        Objects.requireNonNull(delegate, "delegate");
        final PermissionChecker modelReadChecker = ownedHandleModelReadChecker(facade);
        final OwnedMoc adaptingDelegate = new OwnedMoc() {
            @Override
            public MocVersion version() {
                return delegate.version();
            }

            @Override
            public MocConsistency consistency() {
                return delegate.consistency();
            }

            @Override
            public long nativeHandle() {
                return delegate.nativeHandle();
            }

            @Override
            public OwnedModel instantiateModel() {
                return ServiceGateInstaller.install(
                        OwnedModel.class,
                        delegate.instantiateModel(),
                        modelReadChecker,
                        null,
                        null,
                        ServiceGateInstaller.rowsFor(OwnedModel.class));
            }

            @Override
            public void close() {
                delegate.close();
            }
        };
        return ServiceGateInstaller.install(
                OwnedMoc.class,
                adaptingDelegate,
                modelReadChecker,
                null,
                null,
                ServiceGateInstaller.rowsFor(OwnedMoc.class));
    }

    /**
     * Wraps an {@link AnimationDocument} in a facade-scoped permission-checked view.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying animation document implementation
     * @return permission-checked animation document view
     */
    public static AnimationDocument wrapAnimationDocument(
            final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate) {
        return new PermissionCheckedAnimationDocument(facade, delegate);
    }

    static dev.turboism.sdk.cubism.model.ArtMeshKeyform wrapArtMeshKeyform(
            final PermissionCheckedFacadeSupport facade,
            final dev.turboism.sdk.cubism.model.Drawable delegate,
            final List<dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate> coordinates,
            final dev.turboism.sdk.cubism.model.ArtMeshKeyform target) {
        return new dev.turboism.sdk.cubism.model.ArtMeshKeyform() {
            @Override
            public List<dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("artMesh.keyform.coordinates");
                return target.coordinates();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("artMesh.keyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("artMesh.keyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setPositions(final List<dev.turboism.sdk.cubism.model.Point2> positions) {
                facade.requireModelWrite("artMesh.keyform.setPositions");
                final var input = List.copyOf(positions);
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemantic(
                        events,
                        dev.turboism.sdk.cubism.event.CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS,
                        entityId + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> events.runVoidLifecycle(
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                                dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents
                                        .summarizeCoordinates(coordinates),
                                1,
                                target::snapshot,
                                () -> target.setPositions(input)));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("artMesh.keyform.setDrawOrder");
                if (drawOrder < 0 || drawOrder > 1000) {
                    throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
                }
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemantic(
                        events,
                        dev.turboism.sdk.cubism.event.CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER,
                        entityId + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> events.runVoidLifecycle(
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                                dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents
                                        .summarizeCoordinates(coordinates),
                                1,
                                target::snapshot,
                                () -> target.setDrawOrder(drawOrder)));
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("artMesh.keyform.setOpacity");
                if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
                    throw new IllegalArgumentException("ordinary opacity outside 0..1");
                }
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemantic(
                        events,
                        dev.turboism.sdk.cubism.event.CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> events.runVoidLifecycle(
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.Operation.SET_OPACITY,
                                dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents
                                        .summarizeCoordinates(coordinates),
                                1,
                                target::snapshot,
                                () -> target.setOpacity(opacity)));
            }

            @Override
            public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("artMesh.keyform.setMultiplyColor");
                Objects.requireNonNull(color, "color");
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemantic(
                        events,
                        dev.turboism.sdk.cubism.event.CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> events.runVoidLifecycle(
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                                dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents
                                        .summarizeCoordinates(coordinates),
                                1,
                                target::snapshot,
                                () -> target.setMultiplyColor(color)));
            }

            @Override
            public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("artMesh.keyform.setScreenColor");
                Objects.requireNonNull(color, "color");
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemantic(
                        events,
                        dev.turboism.sdk.cubism.event.CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> events.runVoidLifecycle(
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent.Operation.SET_SCREEN_COLOR,
                                dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents
                                        .summarizeCoordinates(coordinates),
                                1,
                                target::snapshot,
                                () -> target.setScreenColor(color)));
            }
        };
    }

    static PartKeyform wrapPartKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Part delegate,
            final List<PartAuthoringSnapshot.Coordinate> coordinates,
            final PartKeyform target) {
        return new PartKeyform() {
            @Override
            public List<PartAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("part.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public PartAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("part.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("part.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("part.ordinaryKeyform.setOpacity");
                final var events = facade.partLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.UPDATE_PART_COMPOSITING,
                        entityId,
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.PART,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_OPACITY,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setOpacity(opacity)));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("part.ordinaryKeyform.setDrawOrder");
                final var events = facade.partLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.UPDATE_PART_COMPOSITING,
                        entityId,
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.PART,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setDrawOrder(drawOrder)));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                facade.requireModelWrite("part.ordinaryKeyform.setMultiplyColor");
                final Color checked = Objects.requireNonNull(color, "color");
                final var events = facade.partLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.UPDATE_PART_COMPOSITING,
                        entityId,
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.PART,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setMultiplyColor(checked)));
            }

            @Override
            public void setScreenColor(final Color color) {
                facade.requireModelWrite("part.ordinaryKeyform.setScreenColor");
                final Color checked = Objects.requireNonNull(color, "color");
                final var events = facade.partLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.UPDATE_PART_COMPOSITING,
                        entityId,
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.PART,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_SCREEN_COLOR,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setScreenColor(checked)));
            }
        };
    }

    static void setOriginalShapeAutoRefresh(
            final PermissionCheckedFacadeSupport facade, final Deformer delegate, final boolean autoRefreshAvailable) {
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

    static void lockOriginalShapeAutoRefresh(final PermissionCheckedFacadeSupport facade, final Deformer delegate) {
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

    static void restoreOriginalShape(final PermissionCheckedFacadeSupport facade, final Deformer delegate) {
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

    static void updateOriginalShape(final PermissionCheckedFacadeSupport facade, final Deformer delegate) {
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

    static void deleteOriginalShape(final PermissionCheckedFacadeSupport facade, final Deformer delegate) {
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

    static void replaceBezierGrid(
            final PermissionCheckedFacadeSupport facade, final WarpDeformer warp, final WarpDeformer.BezierGrid grid) {
        facade.requireModelWrite("warpDeformer.replaceBezierGrid");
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

    static void smartExpand(final PermissionCheckedFacadeSupport facade, final WarpDeformer warp) {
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

    static void reshape(final PermissionCheckedFacadeSupport facade, final WarpDeformer warp, final int editLevel) {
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

    static ParameterId addRotationParameter(
            final PermissionCheckedFacadeSupport facade,
            final RotationDeformer rotation,
            final String parameterName,
            final ParameterId parameterId,
            final float maxAngle) {
        facade.requireModelWrite("rotationDeformer.addRotationParameter");
        final var events = facade.editorObjectLifecycle().rotationParameterEvents();
        final String deformerId = rotation.id().value();
        final List<ParameterId> ids = parameterId == null ? List.of() : List.of(parameterId);
        return facade.runVetoGuardedSemantic(
                events,
                CubismOperation.MANAGE_DEFORMERS,
                deformerId,
                () -> events.runAddRotationParameter(
                        deformerId,
                        ids,
                        Optional.ofNullable(parameterName),
                        () -> rotation.addRotationParameter(parameterName, parameterId, maxAngle)));
    }

    private static PermissionChecker ownedHandleModelReadChecker(final CubismDomainPermissionSupport support) {
        return (permissionId, operation) -> {
            if (!PermissionIds.TURBOISM_CUBISM_MODEL_READ.equals(permissionId)) {
                throw new IllegalStateException("Unexpected permission ID for owned handle: " + permissionId);
            }
            support.requireModelRead(operation);
        };
    }
}
