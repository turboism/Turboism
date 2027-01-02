package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.edit.KeyformEditLifecycleEvents;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link dev.turboism.sdk.cubism.model.Part} view for one model generation. */
final class PermissionCheckedPart implements dev.turboism.sdk.cubism.model.Part {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    final dev.turboism.sdk.cubism.model.Part delegate;

    PermissionCheckedPart(
            final PermissionCheckedFacadeSupport facade,
            final Object owner,
            final dev.turboism.sdk.cubism.model.Part delegate) {
        this.facade = facade;
        this.owner = Objects.requireNonNull(owner, "owner");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public dev.turboism.sdk.ui.appearance.model.PartAppearance ui() {
        facade.requireModelRead("part.ui");
        return delegate.ui();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartId id() {
        facade.requireModelRead("part.id");
        return delegate.id();
    }

    @Override
    public String guid() {
        facade.requireModelRead("part.guid");
        return delegate.guid();
    }

    @Override
    public int index() {
        facade.requireModelRead("part.index");
        return delegate.index();
    }

    @Override
    public Optional<String> shortName() {
        facade.requireModelRead("part.shortName");
        return delegate.shortName();
    }

    @Override
    public void setShortName(final Optional<String> value) {
        facade.requireModelWrite("part.setShortName");
        final Optional<String> checked = Objects.requireNonNull(value, "value");
        if (checked.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("short name must not be blank");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setShortName(checked));
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.PartId> parentId() {
        facade.requireModelRead("part.parentId");
        return delegate.parentId();
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.PartId> childIds() {
        facade.requireModelRead("part.childIds");
        return delegate.childIds();
    }

    @Override
    public List<String> paletteChildIds() {
        facade.requireModelRead("part.paletteChildIds");
        return delegate.paletteChildIds();
    }

    @Override
    public dev.turboism.sdk.cubism.model.MorphTargets morphTargets() {
        facade.requireModelRead("part.morphTargets");
        return delegate.morphTargets();
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("part.visible");
        return delegate.visible();
    }

    @Override
    public void setVisible(final boolean value) {
        facade.requireModelWrite("part.setVisible");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setVisible(value));
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("part.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("part.locked");
        return delegate.locked();
    }

    @Override
    public void setLocked(final boolean value) {
        facade.requireModelWrite("part.setLocked");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setLocked(value));
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("part.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.model.Color> editColor() {
        facade.requireModelRead("part.editColor");
        return delegate.editColor();
    }

    @Override
    public void setEditColor(final Optional<dev.turboism.sdk.cubism.model.Color> value) {
        facade.requireModelWrite("part.setEditColor");
        final Optional<dev.turboism.sdk.cubism.model.Color> checked = Objects.requireNonNull(value, "value");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setEditColor(checked));
    }

    @Override
    public boolean sketch() {
        facade.requireModelRead("part.sketch");
        return delegate.sketch();
    }

    @Override
    public void setSketch(final boolean value) {
        facade.requireModelWrite("part.setSketch");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setSketch(value));
    }

    @Override
    public int defaultOrder() {
        facade.requireModelRead("part.defaultOrder");
        return delegate.defaultOrder();
    }

    @Override
    public void setDefaultOrder(final int value) {
        facade.requireModelWrite("part.setDefaultOrder");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setDefaultOrder(value));
    }

    @Override
    public String name() {
        facade.requireModelRead("part.name");
        return delegate.name();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("part.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_PART_NAME,
                id().value(),
                () -> facade.partLifecycle().setName(this, name, delegate::setName));
    }

    @Override
    public dev.turboism.sdk.cubism.model.AlphaComposition alphaComposition() {
        facade.requireModelRead("part.alphaComposition");
        return delegate.alphaComposition();
    }

    @Override
    public List<dev.turboism.sdk.cubism.id.ArtMeshId> maskIds() {
        facade.requireModelRead("part.maskIds");
        return delegate.maskIds();
    }

    @Override
    public void setId(final dev.turboism.sdk.cubism.model.PartId id) {
        facade.requireModelWrite("part.setId");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_PART_PROPERTIES, delegate.id().value(), () -> delegate.setId(id));
    }

    @Override
    public void setMaskIds(final List<dev.turboism.sdk.cubism.id.ArtMeshId> maskIds) {
        facade.requireModelWrite("part.setMaskIds");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING, delegate.id().value(), () -> delegate.setMaskIds(maskIds));
    }

    @Override
    public void setAlphaComposition(final dev.turboism.sdk.cubism.model.AlphaComposition composition) {
        facade.requireModelWrite("part.setAlphaComposition");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING,
                delegate.id().value(),
                () -> delegate.setAlphaComposition(composition));
    }

    @Override
    public boolean useOffscreen() {
        facade.requireModelRead("part.useOffscreen");
        return delegate.useOffscreen();
    }

    @Override
    public void setUseOffscreen(final boolean value) {
        facade.requireModelWrite("part.setUseOffscreen");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING, delegate.id().value(), () -> delegate.setUseOffscreen(value));
    }

    @Override
    public boolean invertClippingMask() {
        facade.requireModelRead("part.invertClippingMask");
        return delegate.invertClippingMask();
    }

    @Override
    public void setInvertClippingMask(final boolean value) {
        facade.requireModelWrite("part.setInvertClippingMask");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING,
                delegate.id().value(),
                () -> delegate.setInvertClippingMask(value));
    }

    @Override
    public boolean enableDrawOrderGroup() {
        facade.requireModelRead("part.enableDrawOrderGroup");
        return delegate.enableDrawOrderGroup();
    }

    @Override
    public void setEnableDrawOrderGroup(final boolean value) {
        facade.requireModelWrite("part.setEnableDrawOrderGroup");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING,
                delegate.id().value(),
                () -> delegate.setEnableDrawOrderGroup(value));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color multiplyColor() {
        facade.requireModelRead("part.multiplyColor");
        return delegate.multiplyColor();
    }

    @Override
    public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("part.setMultiplyColor");
        final dev.turboism.sdk.cubism.model.Color checked = Objects.requireNonNull(color, "color");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING,
                delegate.id().value(),
                () -> delegate.setMultiplyColor(checked));
    }

    @Override
    public dev.turboism.sdk.cubism.model.Color screenColor() {
        facade.requireModelRead("part.screenColor");
        return delegate.screenColor();
    }

    @Override
    public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
        facade.requireModelWrite("part.setScreenColor");
        final dev.turboism.sdk.cubism.model.Color checked = Objects.requireNonNull(color, "color");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING, delegate.id().value(), () -> delegate.setScreenColor(checked));
    }

    @Override
    public void setParent(final dev.turboism.sdk.cubism.model.Part parent, final int index) {
        facade.requireModelWrite("part.setParent");
        final dev.turboism.sdk.cubism.model.Part unwrapped = PermissionCheckedUnwrappers.unwrapPart(owner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("part.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public int parentIndex() {
        facade.requireModelRead("part.parentIndex");
        return delegate.parentIndex();
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("part.setOpacity");
        facade.runSemantic(
                CubismOperation.SET_PART_OPACITY,
                id().value(),
                delegate::getOpacity,
                () -> facade.partLifecycle().setOpacity(this, opacity, delegate::setOpacity));
    }

    @Override
    public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
        facade.requireModelRead("part.blendMode");
        return delegate.blendMode();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ColorComposition colorComposition() {
        facade.requireModelRead("part.colorComposition");
        return delegate.colorComposition();
    }

    @Override
    public void setColorComposition(final dev.turboism.sdk.cubism.model.ColorComposition composition) {
        facade.requireModelWrite("part.setColorComposition");
        final dev.turboism.sdk.cubism.model.ColorComposition checked =
                Objects.requireNonNull(composition, "composition");
        if (checked == dev.turboism.sdk.cubism.model.ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_PART_COMPOSITING,
                delegate.id().value(),
                () -> delegate.setColorComposition(checked));
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
        facade.requireModelRead("part.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        facade.requireModelRead("part.ordinaryKeyformWriteSupport");
        return delegate.ordinaryKeyformWriteSupport();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("part.authoringSnapshot");
        return delegate.authoringSnapshot();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartKeyform ordinaryKeyform(
            final List<dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("part.ordinaryKeyform");
        final dev.turboism.sdk.cubism.model.PartKeyform target = delegate.ordinaryKeyform(coordinates);
        return new dev.turboism.sdk.cubism.model.PartKeyform() {
            @Override
            public List<dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("part.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form snapshot() {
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
            public void setMultiplyColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("part.ordinaryKeyform.setMultiplyColor");
                final dev.turboism.sdk.cubism.model.Color checked = Objects.requireNonNull(color, "color");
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
            public void setScreenColor(final dev.turboism.sdk.cubism.model.Color color) {
                facade.requireModelWrite("part.ordinaryKeyform.setScreenColor");
                final dev.turboism.sdk.cubism.model.Color checked = Objects.requireNonNull(color, "color");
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

    @Override
    public void setOrdinaryKeyformValues(
            final dev.turboism.sdk.cubism.model.PartAuthoringSnapshot expected,
            final List<dev.turboism.sdk.cubism.model.PartKeyformValues> edits) {
        facade.requireModelWrite("part.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.partLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_PART_COMPOSITING,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> delegate.setOrdinaryKeyformValues(expected, input)));
    }
}
