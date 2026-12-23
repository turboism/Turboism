package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link ArtPath} view for one model generation. */
final class PermissionCheckedArtPath implements ArtPath {
    private final CubismFacadeImpl facade;
    private final Object wrapperOwner;
    final ArtPath delegate;

    PermissionCheckedArtPath(final CubismFacadeImpl facade, final Object wrapperOwner, final ArtPath delegate) {
        this.facade = facade;
        this.wrapperOwner = wrapperOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public ArtPathId id() {
        facade.requireModelRead("artPath.id");
        return delegate.id();
    }

    @Override
    public String name() {
        facade.requireModelRead("artPath.name");
        return delegate.name();
    }

    @Override
    public int index() {
        facade.requireModelRead("artPath.index");
        return delegate.index();
    }

    @Override
    public Optional<PartId> parentPartId() {
        facade.requireModelRead("artPath.parentPartId");
        return delegate.parentPartId();
    }

    @Override
    public Optional<DeformerId> parentDeformerId() {
        facade.requireModelRead("artPath.parentDeformerId");
        return delegate.parentDeformerId();
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("artPath.visible");
        return delegate.visible();
    }

    @Override
    public boolean locked() {
        facade.requireModelRead("artPath.locked");
        return delegate.locked();
    }

    @Override
    public boolean visibleInHierarchy() {
        facade.requireModelRead("artPath.visibleInHierarchy");
        return delegate.visibleInHierarchy();
    }

    @Override
    public boolean lockedInHierarchy() {
        facade.requireModelRead("artPath.lockedInHierarchy");
        return delegate.lockedInHierarchy();
    }

    @Override
    public float getOpacity() {
        facade.requireModelRead("artPath.getOpacity");
        return delegate.getOpacity();
    }

    @Override
    public int drawOrder() {
        facade.requireModelRead("artPath.drawOrder");
        return delegate.drawOrder();
    }

    @Override
    public Optional<String> brushGuid() {
        facade.requireModelRead("artPath.brushGuid");
        return delegate.brushGuid();
    }

    @Override
    public Optional<String> curveType() {
        facade.requireModelRead("artPath.curveType");
        return delegate.curveType();
    }

    @Override
    public int controlPointCount() {
        facade.requireModelRead("artPath.controlPointCount");
        return delegate.controlPointCount();
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("artPath.setName");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES, delegate.id().value(), () -> delegate.setName(name));
    }

    @Override
    public void setId(final ArtPathId id) {
        facade.requireModelWrite("artPath.setId");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES, delegate.id().value(), () -> delegate.setId(id));
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("artPath.setVisible");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES, delegate.id().value(), () -> delegate.setVisible(visible));
    }

    @Override
    public void setLocked(final boolean locked) {
        facade.requireModelWrite("artPath.setLocked");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES, delegate.id().value(), () -> delegate.setLocked(locked));
    }

    @Override
    public void setOpacity(final float opacity) {
        facade.requireModelWrite("artPath.setOpacity");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES, delegate.id().value(), () -> delegate.setOpacity(opacity));
    }

    @Override
    public void setDrawOrder(final int drawOrder) {
        facade.requireModelWrite("artPath.setDrawOrder");
        facade.runSemanticConfirmed(
                CubismOperation.UPDATE_ART_PATH_PROPERTIES,
                delegate.id().value(),
                () -> delegate.setDrawOrder(drawOrder));
    }

    @Override
    public void setParent(final Part parent, final int index) {
        facade.requireModelWrite("artPath.setParentPart");
        final Part unwrapped = facade.unwrapPart(wrapperOwner, parent);
        facade.runSemanticConfirmed(
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }

    @Override
    public void setParent(final Deformer parent, final int index) {
        facade.requireModelWrite("artPath.setParentDeformer");
        final Deformer unwrapped = facade.unwrapDeformer(wrapperOwner, parent);
        facade.runSemanticConfirmed(
                CubismOperation.SET_HIERARCHY_PARENT,
                delegate.id().value(),
                () -> delegate.setParent(unwrapped, index));
    }
}
