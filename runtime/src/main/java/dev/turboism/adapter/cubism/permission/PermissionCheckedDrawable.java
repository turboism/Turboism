package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.KeyformEditLifecycleEvents;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.KeyformEditLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link dev.turboism.sdk.cubism.model.Drawable} view for one model generation. */
final class PermissionCheckedDrawable implements dev.turboism.sdk.cubism.model.Drawable {
    private static final String THUMBNAIL_READ = "artMesh.textureThumbnail";
    private final PermissionCheckedFacadeSupport facade;
    private final Object wrapperOwner;
    final dev.turboism.sdk.cubism.model.Drawable delegate;

    PermissionCheckedDrawable(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final dev.turboism.sdk.cubism.model.Drawable delegate) {
        this.facade = facade;
        this.wrapperOwner = Objects.requireNonNull(wrapperOwner, "wrapperOwner");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return facade.probeOrdinaryKeyformWriteSupport(
                "artMesh.ordinaryKeyformWriteSupport", delegate::ordinaryKeyformWriteSupport);
    }

    @Override
    public dev.turboism.sdk.ui.appearance.model.DrawableAppearance ui() {
        facade.requireModelRead("artMesh.ui");
        return delegate.ui();
    }

    @Override
    public dev.turboism.sdk.cubism.id.ArtMeshId id() {
        facade.requireModelRead("artMesh.id");
        return delegate.id();
    }

    @Override
    public int index() {
        facade.requireModelRead("artMesh.index");
        return delegate.index();
    }

    @Override
    public boolean doubleSided() {
        facade.requireModelRead("artMesh.doubleSided");
        return delegate.doubleSided();
    }

    @Override
    public boolean isHitTest() {
        facade.requireModelRead("artMesh.isHitTest");
        return delegate.isHitTest();
    }

    @Override
    public dev.turboism.sdk.cubism.model.DrawableEvaluationState evaluationState() {
        facade.requireModelRead("artMesh.evaluationState");
        return delegate.evaluationState();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.PartId> parentPartId() {
        facade.requireModelRead("artMesh.parentPartId");
        return delegate.parentPartId();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.id.DeformerId> parentDeformerId() {
        facade.requireModelRead("artMesh.parentDeformerId");
        return delegate.parentDeformerId();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ParameterId> parameterIds() {
        facade.requireModelRead("artMesh.parameterIds");
        return delegate.parameterIds();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ArtMeshId> maskIds() {
        facade.requireModelRead("artMesh.maskIds");
        return delegate.maskIds();
    }

    @Override
    public String name() {
        facade.requireModelRead("artMesh.name");
        return delegate.name();
    }

    @Override
    public String guid() {
        facade.requireModelRead("artMesh.guid");
        return delegate.guid();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("artMesh.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setName(name));
    }

    @Override
    public void setId(final String id) {
        facade.requireModelWrite("artMesh.setId");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES, delegate.id().value(), () -> delegate.setId(id));
    }

    @Override
    public void setTargetDeformer(final Optional<dev.turboism.sdk.cubism.id.DeformerId> targetDeformer) {
        facade.requireModelWrite("artMesh.setTargetDeformer");
        facade.runSemanticConfirmed(
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setTargetDeformer(targetDeformer));
    }

    @Override
    public void setClippingMaskIds(final List<dev.turboism.sdk.cubism.id.ArtMeshId> maskIds) {
        facade.requireModelWrite("artMesh.setClippingMaskIds");
        facade.runSemanticConfirmed(
                CubismOperation.REPLACE_CLIP_MASKS, delegate.id().value(), () -> delegate.setClippingMaskIds(maskIds));
    }

    @Override
    public void setInvertedMask(final boolean inverted) {
        facade.requireModelWrite("artMesh.setInvertedMask");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setInvertedMask(inverted));
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        facade.requireModelWrite("artMesh.setDrawOrder");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setDrawOrder(drawOrder));
    }

    @Override
    public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("artMesh.setMultiplyColor");
        facade.runSemanticConfirmed(
                CubismOperation.SET_DRAWABLE_COLOR, delegate.id().value(), () -> delegate.setMultiplyColor(color));
    }

    @Override
    public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("artMesh.setScreenColor");
        facade.runSemanticConfirmed(
                CubismOperation.SET_DRAWABLE_COLOR, delegate.id().value(), () -> delegate.setScreenColor(color));
    }

    @Override
    public void setColorComposition(final dev.turboism.sdk.cubism.model.ColorComposition composition) {
        facade.requireModelWrite("artMesh.setColorComposition");
        final dev.turboism.sdk.cubism.model.ColorComposition checked =
                Objects.requireNonNull(composition, "composition");
        if (checked == dev.turboism.sdk.cubism.model.ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setColorComposition(checked));
    }

    @Override
    public void setAlphaComposition(final dev.turboism.sdk.cubism.model.AlphaComposition composition) {
        facade.requireModelWrite("artMesh.setAlphaComposition");
        final dev.turboism.sdk.cubism.model.AlphaComposition checked =
                Objects.requireNonNull(composition, "composition");
        if (checked == dev.turboism.sdk.cubism.model.AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alpha composition must be a concrete mode");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setAlphaComposition(checked));
    }

    @Override
    public void setCulling(final boolean culling) {
        facade.requireModelWrite("artMesh.setCulling");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES, delegate.id().value(), () -> delegate.setCulling(culling));
    }

    @Override
    public void setUserData(final String userData) {
        facade.requireModelWrite("artMesh.setUserData");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setUserData(userData));
    }

    @Override
    public void setParent(final dev.turboism.sdk.cubism.model.Part parent, final int index) {
        facade.requireModelWrite("artMesh.setParentPart");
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
        facade.requireModelWrite("artMesh.setParentDeformer");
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
        facade.requireModelRead("artMesh.visible");
        return delegate.visible();
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("artMesh.setVisible");
        facade.runSemantic(
                CubismOperation.SET_DRAWABLE_VISIBLE,
                id().value(),
                delegate::visible,
                () -> facade.editorObjectLifecycle().drawable().setVisible(this, visible, delegate::setVisible));
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("artMesh.locked");
        return delegate.locked();
    }

    @Override
    public void setLocked(final boolean locked) {
        facade.requireModelWrite("artMesh.setLocked");
        facade.runSemantic(
                CubismOperation.SET_DRAWABLE_LOCKED,
                id().value(),
                delegate::locked,
                () -> facade.editorObjectLifecycle().drawable().setLocked(this, locked, delegate::setLocked));
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("artMesh.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("artMesh.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public byte constantFlag() {
        facade.requireModelRead("artMesh.constantFlag");
        return delegate.constantFlag();
    }

    @Override
    public byte dynamicFlag() {
        facade.requireModelRead("artMesh.dynamicFlag");
        return delegate.dynamicFlag();
    }

    @Override
    public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
        facade.requireModelRead("artMesh.blendMode");
        return delegate.blendMode();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ColorComposition colorComposition() {
        facade.requireModelRead("artMesh.colorComposition");
        return delegate.colorComposition();
    }

    @Override
    public dev.turboism.sdk.cubism.model.AlphaComposition alphaComposition() {
        facade.requireModelRead("artMesh.alphaComposition");
        return delegate.alphaComposition();
    }

    @Override
    public int textureIndex() {
        facade.requireModelRead("artMesh.textureIndex");
        return delegate.textureIndex();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.TexturePixels> texturePixels() {
        facade.requireModelRead("artMesh.texturePixels");
        return delegate.texturePixels();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.TexturePixels> textureThumbnail() {
        facade.requireModelRead(THUMBNAIL_READ);
        return delegate.textureThumbnail();
    }

    @Override
    public int drawOrder() {
        facade.requireModelRead("artMesh.drawOrder");
        return delegate.drawOrder();
    }

    @Override
    public int renderOrder() {
        facade.requireModelRead("artMesh.renderOrder");
        return delegate.renderOrder();
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("artMesh.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("artMesh.setOpacity");
        facade.runSemantic(
                CubismOperation.SET_DRAWABLE_OPACITY,
                id().value(),
                delegate::getOpacity,
                () -> facade.editorObjectLifecycle().drawable().setOpacity(this, opacity, delegate::setOpacity));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry() {
        facade.requireModelRead("artMesh.geometry");
        return delegate.geometry();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("artMesh.authoringSnapshot");
        return delegate.authoringSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot evaluationSnapshot() {
        facade.requireModelRead("artMesh.evaluationSnapshot");
        return delegate.evaluationSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshKeyform ordinaryKeyform(
            final List<dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("artMesh.ordinaryKeyform");
        final var target = delegate.ordinaryKeyform(coordinates);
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
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS,
                        entityId + ":" + target.snapshot().formGuid(),
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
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
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER,
                        entityId + ":" + target.snapshot().formGuid(),
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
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
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_OPACITY,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setOpacity(opacity)));
            }

            @Override
            public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("artMesh.keyform.setMultiplyColor");
                Objects.requireNonNull(color, "color");
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setMultiplyColor(color)));
            }

            @Override
            public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("artMesh.keyform.setScreenColor");
                Objects.requireNonNull(color, "color");
                final var events = facade.editorObjectLifecycle().keyformEditEvents();
                final String entityId = delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        events,
                        CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                        entityId + ":" + target.snapshot().formGuid(),
                        () -> events.runVoidLifecycle(
                                KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                                entityId,
                                KeyformEditLifecycleEvent.Operation.SET_SCREEN_COLOR,
                                KeyformEditLifecycleEvents.summarizeCoordinates(coordinates),
                                1,
                                () -> target.setScreenColor(color)));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformPositions(
            final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        () -> delegate.setOrdinaryKeyformPositions(expected, input)));
    }

    @Override
    public void setOrdinaryKeyformDrawOrders(
            final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformDrawOrders");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                        Optional.empty(),
                        input.size(),
                        () -> delegate.setOrdinaryKeyformDrawOrders(expected, input)));
    }

    @Override
    public void setOrdinaryKeyforms(
            final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions> positions,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder> drawOrders) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyforms");
        final var input = List.copyOf(positions);
        final var orders = List.copyOf(drawOrders);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_KEYFORMS,
                        Optional.empty(),
                        input.size() + orders.size(),
                        () -> delegate.setOrdinaryKeyforms(expected, input, orders)));
    }

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.ArtMeshKeyformValues> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> delegate.setOrdinaryKeyformValues(expected, input)));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform morphKeyform(
            final String parameterGuid, final float keyValue) {
        facade.requireModelRead("artMesh.morphKeyform");
        return permissionCheckedMorphKeyform(delegate.morphKeyform(parameterGuid, keyValue));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform createMorphKeyform(
            final String parameterGuid, final float keyValue) {
        facade.requireModelWrite("artMesh.createMorphKeyform");
        if (Objects.requireNonNull(parameterGuid, "parameterGuid").isBlank()
                || !Float.isFinite(keyValue)
                || keyValue <= 0f
                || keyValue > 1f) {
            throw new IllegalArgumentException("a native parameter GUID and positive morph key are required");
        }
        final var created = new dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform[1];
        facade.runSemantic(
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
                delegate.id().value() + ":" + parameterGuid + ":" + Float.toString(keyValue),
                delegate::authoringSnapshot,
                () -> created[0] = delegate.createMorphKeyform(parameterGuid, keyValue));
        return permissionCheckedMorphKeyform(Objects.requireNonNull(created[0], "created morph keyform"));
    }

    private dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform permissionCheckedMorphKeyform(
            final dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform target) {
        return new dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform() {
            @Override
            public String parameterGuid() {
                facade.requireModelRead("artMesh.morphKeyform.parameterGuid");
                return target.parameterGuid();
            }

            @Override
            public float keyValue() {
                facade.requireModelRead("artMesh.morphKeyform.keyValue");
                return target.keyValue();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("artMesh.morphKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form baseSnapshot() {
                facade.requireModelRead("artMesh.morphKeyform.baseSnapshot");
                return target.baseSnapshot();
            }

            @Override
            public void setPositions(final List<dev.turboism.sdk.cubism.model.Point2> positions) {
                facade.requireModelWrite("artMesh.morphKeyform.setPositions");
                final var input = List.copyOf(positions);
                facade.runSemantic(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_POSITIONS,
                        delegate.id().value() + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> target.setPositions(input));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("artMesh.morphKeyform.setDrawOrder");
                if (drawOrder < 0 || drawOrder > 1000) {
                    throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
                }
                facade.runSemantic(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER,
                        delegate.id().value() + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> target.setDrawOrder(drawOrder));
            }
        };
    }

    @Override
    public void replaceGeometry(final dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry) {
        facade.requireModelWrite("artMesh.replaceGeometry");
        facade.runSemantic(
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                id().value(),
                delegate::geometry,
                () -> facade.editorObjectLifecycle()
                        .drawable()
                        .replaceGeometry(this, geometry, delegate::replaceGeometry));
    }

    @Override
    public boolean autoGenerateMesh(final String preset) {
        facade.requireModelWrite("artMesh.autoGenerateMesh");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH,
                delegate.id().value(),
                () -> delegate.autoGenerateMesh(preset),
                Boolean::booleanValue);
    }

    @Override
    public boolean autoGenerateMesh(final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
        facade.requireModelWrite("artMesh.autoGenerateMesh");
        final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions checked = Objects.requireNonNull(options, "options");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH,
                delegate.id().value(),
                () -> delegate.autoGenerateMesh(checked),
                Boolean::booleanValue);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings smoothing() {
        facade.requireModelRead("artMesh.smoothing");
        return delegate.smoothing();
    }

    @Override
    public void setSmoothing(final dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings settings) {
        facade.requireModelWrite("artMesh.setSmoothing");
        final dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings checked =
                Objects.requireNonNull(settings, "settings");
        facade.runSemantic(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                delegate::smoothing,
                () -> delegate.setSmoothing(checked));
    }

    @Override
    public boolean meshLocked() {
        facade.requireModelRead("artMesh.meshLocked");
        return delegate.meshLocked();
    }

    @Override
    public void setMeshLocked(final boolean locked) {
        facade.requireModelWrite("artMesh.setMeshLocked");
        facade.runSemantic(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                delegate::meshLocked,
                () -> delegate.setMeshLocked(locked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.NativeAutoMeshOptions storedAutoMeshOptions() {
        facade.requireModelRead("artMesh.storedAutoMeshOptions");
        return delegate.storedAutoMeshOptions();
    }

    @Override
    public void setStoredAutoMeshOptions(final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions options) {
        facade.requireModelWrite("artMesh.setStoredAutoMeshOptions");
        final dev.turboism.sdk.cubism.model.NativeAutoMeshOptions checked = Objects.requireNonNull(options, "options");
        facade.runSemantic(
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                delegate.id().value(),
                delegate::storedAutoMeshOptions,
                () -> delegate.setStoredAutoMeshOptions(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.mesh.MeshSnapshot meshSnapshot() {
        facade.requireModelRead("artMesh.meshSnapshot");
        return delegate.meshSnapshot();
    }

    @Override
    public void resizeWithScale(
            final float scaleX, final float scaleY, final dev.turboism.sdk.cubism.model.Point2 anchor) {
        facade.requireModelWrite("artMesh.resizeWithScale");
        final dev.turboism.sdk.cubism.model.Point2 checkedAnchor = Objects.requireNonNull(anchor, "anchor");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                delegate.id().value(),
                () -> delegate.resizeWithScale(scaleX, scaleY, checkedAnchor));
    }

    @Override
    public boolean fitMeshContour() {
        facade.requireModelWrite("artMesh.fitMeshContour");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH,
                delegate.id().value(),
                delegate::fitMeshContour,
                Boolean::booleanValue);
    }

    @Override
    public boolean autoConnectMesh() {
        facade.requireModelWrite("artMesh.autoConnectMesh");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                delegate.id().value(),
                delegate::autoConnectMesh,
                Boolean::booleanValue);
    }

    @Override
    public boolean resetMesh() {
        facade.requireModelWrite("artMesh.resetMesh");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                delegate.id().value(),
                delegate::resetMesh,
                Boolean::booleanValue);
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence masks() {
        facade.requireModelRead("artMesh.masks");
        return delegate.masks();
    }

    @Override
    public boolean invertedMask() {
        facade.requireModelRead("artMesh.invertedMask");
        return delegate.invertedMask();
    }

    @Override
    public boolean culling() {
        facade.requireModelRead("artMesh.culling");
        return delegate.culling();
    }

    @Override
    public String userData() {
        facade.requireModelRead("artMesh.userData");
        return delegate.userData();
    }

    @Override
    public dev.turboism.sdk.cubism.model.FloatSequence vertexPositions() {
        facade.requireModelRead("artMesh.vertexPositions");
        return delegate.vertexPositions();
    }

    @Override
    public dev.turboism.sdk.cubism.model.FloatSequence vertexUvs() {
        facade.requireModelRead("artMesh.vertexUvs");
        return delegate.vertexUvs();
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence indices() {
        facade.requireModelRead("artMesh.indices");
        return delegate.indices();
    }

    @Override
    public dev.turboism.sdk.cubism.model.MorphTargets morphTargets() {
        facade.requireModelRead("artMesh.morphTargets");
        return delegate.morphTargets();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color multiplyColor() {
        facade.requireModelRead("artMesh.multiplyColor");
        return delegate.multiplyColor();
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color screenColor() {
        facade.requireModelRead("artMesh.screenColor");
        return delegate.screenColor();
    }

    @Override
    public int parentPartIndex() {
        facade.requireModelRead("artMesh.parentPartIndex");
        return delegate.parentPartIndex();
    }

    @Override
    public int parentDeformerIndex() {
        facade.requireModelRead("artMesh.parentDeformerIndex");
        return delegate.parentDeformerIndex();
    }

    @Override
    public dev.turboism.sdk.cubism.model.IntSequence parameters() {
        facade.requireModelRead("artMesh.parameters");
        return delegate.parameters();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        facade.requireModelRead("artMesh.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
        facade.requireModelRead("artMesh.getNormalParameterBindings");
        return delegate.getNormalParameterBindings();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
        facade.requireModelRead("artMesh.getCombinedParameterBindings");
        return delegate.getCombinedParameterBindings();
    }
}
