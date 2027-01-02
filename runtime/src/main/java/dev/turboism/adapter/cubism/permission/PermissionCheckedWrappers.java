package dev.turboism.adapter.cubism.permission;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.List;
import java.util.Objects;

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

    private static PermissionChecker ownedHandleModelReadChecker(final CubismDomainPermissionSupport support) {
        return (permissionId, operation) -> {
            if (!PermissionIds.TURBOISM_CUBISM_MODEL_READ.equals(permissionId)) {
                throw new IllegalStateException("Unexpected permission ID for owned handle: " + permissionId);
            }
            support.requireModelRead(operation);
        };
    }
}
