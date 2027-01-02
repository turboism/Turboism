package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link Alias} view for one model generation. */
final class PermissionCheckedAlias implements Alias {
    private final PermissionCheckedFacadeSupport facade;
    private final Object wrapperOwner;
    final Alias delegate;

    PermissionCheckedAlias(
            final PermissionCheckedFacadeSupport facade, final Object wrapperOwner, final Alias delegate) {
        this.facade = facade;
        this.wrapperOwner = wrapperOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public AliasId id() {
        facade.requireModelRead("alias.id");
        return delegate.id();
    }

    @Override
    public String guid() {
        facade.requireModelRead("alias.guid");
        return delegate.guid();
    }

    @Override
    public int index() {
        facade.requireModelRead("alias.index");
        return delegate.index();
    }

    @Override
    public String name() {
        facade.requireModelRead("alias.name");
        return delegate.name();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("alias.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ALIAS_PROPERTIES, delegate.id().value(), () -> delegate.setName(name));
    }

    @Override
    public void setId(final AliasId id) {
        facade.requireModelWrite("alias.setId");
        final AliasId targetId = Objects.requireNonNull(id, "id");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setId(targetId));
    }

    @Override
    public Optional<PartId> parentPartId() {
        facade.requireModelRead("alias.parentPartId");
        return delegate.parentPartId();
    }

    @Override
    public void setParent(final Part parent, final int index) {
        facade.requireModelWrite("alias.setParent");
        final Part unwrapped = PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public Optional<String> referenceObjectGuid() {
        facade.requireModelRead("alias.referenceObjectGuid");
        return delegate.referenceObjectGuid();
    }

    @Override
    public Optional<ModelObjectReference> referenceObject() {
        facade.requireModelRead("alias.referenceObject");
        return delegate.referenceObject();
    }

    @Override
    public void setReferenceObject(final ModelObjectReference target) {
        facade.requireModelWrite("alias.setReferenceObject");
        final ModelObjectReference checked = Objects.requireNonNull(target, "target");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setReferenceObject(checked));
    }

    @Override
    public boolean circulated() {
        facade.requireModelRead("alias.circulated");
        return delegate.circulated();
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("alias.visible");
        return delegate.visible();
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("alias.setVisible");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setVisible(visible));
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("alias.locked");
        return delegate.locked();
    }

    @Override
    public void setLocked(final boolean locked) {
        facade.requireModelWrite("alias.setLocked");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setLocked(locked));
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("alias.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("alias.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("alias.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("alias.setOpacity");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                delegate::getOpacity,
                () -> delegate.setOpacity(opacity));
    }

    @Override
    public int drawOrder() {
        facade.requireModelRead("alias.drawOrder");
        return delegate.drawOrder();
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        facade.requireModelWrite("alias.setDrawOrder");
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                delegate::drawOrder,
                () -> delegate.setDrawOrder(drawOrder));
    }

    @Override
    public boolean useOffscreen() {
        facade.requireModelRead("alias.useOffscreen");
        return delegate.useOffscreen();
    }

    @Override
    public void setUseOffscreen(final boolean value) {
        facade.requireModelWrite("alias.setUseOffscreen");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setUseOffscreen(value));
    }

    @Override
    public boolean invertClippingMask() {
        facade.requireModelRead("alias.invertClippingMask");
        return delegate.invertClippingMask();
    }

    @Override
    public void setInvertClippingMask(final boolean value) {
        facade.requireModelWrite("alias.setInvertClippingMask");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setInvertClippingMask(value));
    }

    @Override
    public List<ArtMeshId> maskIds() {
        facade.requireModelRead("alias.maskIds");
        return delegate.maskIds();
    }

    @Override
    public void setMaskIds(final List<ArtMeshId> ids) {
        facade.requireModelWrite("alias.setMaskIds");
        final List<ArtMeshId> copy = List.copyOf(Objects.requireNonNull(ids, "ids"));
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setMaskIds(copy));
    }

    @Override
    public BlendMode blendMode() {
        facade.requireModelRead("alias.blendMode");
        return delegate.blendMode();
    }

    @Override
    public ColorComposition colorComposition() {
        facade.requireModelRead("alias.colorComposition");
        return delegate.colorComposition();
    }

    @Override
    public void setColorComposition(final ColorComposition composition) {
        facade.requireModelWrite("alias.setColorComposition");
        final ColorComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setColorComposition(checked));
    }

    @Override
    public AlphaComposition alphaComposition() {
        facade.requireModelRead("alias.alphaComposition");
        return delegate.alphaComposition();
    }

    @Override
    public void setAlphaComposition(final AlphaComposition composition) {
        facade.requireModelWrite("alias.setAlphaComposition");
        final AlphaComposition checked = Objects.requireNonNull(composition, "composition");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setAlphaComposition(checked));
    }

    @Override
    public Color multiplyColor() {
        facade.requireModelRead("alias.multiplyColor");
        return delegate.multiplyColor();
    }

    @Override
    public void setMultiplyColor(final Color color) {
        facade.requireModelWrite("alias.setMultiplyColor");
        final Color checked = Objects.requireNonNull(color, "color");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setMultiplyColor(checked));
    }

    @Override
    public Color screenColor() {
        facade.requireModelRead("alias.screenColor");
        return delegate.screenColor();
    }

    @Override
    public void setScreenColor(final Color color) {
        facade.requireModelWrite("alias.setScreenColor");
        final Color checked = Objects.requireNonNull(color, "color");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setScreenColor(checked));
    }

    @Override
    public List<ParameterBinding> getParameterBindings() {
        facade.requireModelRead("alias.getParameterBindings");
        return delegate.getParameterBindings();
    }

    @Override
    public OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        facade.requireModelRead("alias.ordinaryKeyformWriteSupport");
        return delegate.ordinaryKeyformWriteSupport();
    }

    @Override
    public AliasAuthoringSnapshot authoringSnapshot() {
        facade.requireModelRead("alias.authoringSnapshot");
        return delegate.authoringSnapshot();
    }

    @Override
    public AliasKeyform ordinaryKeyform(final List<AliasAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("alias.ordinaryKeyform");
        final AliasKeyform target = delegate.ordinaryKeyform(coordinates);
        return new AliasKeyform() {
            @Override
            public List<AliasAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("alias.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public AliasAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("alias.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("alias.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("alias.ordinaryKeyform.setOpacity");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setOpacity(opacity));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("alias.ordinaryKeyform.setDrawOrder");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                facade.requireModelWrite("alias.ordinaryKeyform.setMultiplyColor");
                final Color checked = Objects.requireNonNull(color, "color");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setMultiplyColor(checked));
            }

            @Override
            public void setScreenColor(final Color color) {
                facade.requireModelWrite("alias.ordinaryKeyform.setScreenColor");
                final Color checked = Objects.requireNonNull(color, "color");
                facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setScreenColor(checked));
            }
        };
    }

    @Override
    public void setOrdinaryKeyformValues(final AliasAuthoringSnapshot expected, final List<AliasKeyformValues> edits) {
        facade.requireModelWrite("alias.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }
}
