package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationDocument} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationDocument implements AnimationDocument {
    private final CubismFacadeImpl facade;
    final Object owner;
    private final AnimationDocument delegate;

    PermissionCheckedAnimationDocument(final CubismFacadeImpl facade, final AnimationDocument delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String animationName() {
        facade.requireModelRead("model.animationDocument.name");
        return delegate.animationName();
    }

    @Override
    public int sceneCount() {
        facade.requireModelRead("model.animationDocument.sceneCount");
        return delegate.sceneCount();
    }

    @Override
    public Optional<String> currentSceneName() {
        facade.requireModelRead("model.animationDocument.currentSceneName");
        return delegate.currentSceneName();
    }

    @Override
    public List<String> sceneNames() {
        facade.requireModelRead("model.animationDocument.sceneNames");
        return delegate.sceneNames();
    }

    @Override
    public List<AnimationScene> scenes() {
        facade.requireModelRead("model.animationDocument.scenes");
        return delegate.scenes().stream()
                .map(scene -> (AnimationScene) new PermissionCheckedAnimationScene(facade, scene))
                .toList();
    }

    @Override
    public AnimationScene createScene(final String name) {
        facade.requireModelWrite("model.animationDocument.createScene");
        return new PermissionCheckedAnimationScene(facade, delegate.createScene(name));
    }

    @Override
    public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
        facade.requireModelWrite("model.animationDocument.duplicateScene");
        return new PermissionCheckedAnimationScene(facade, delegate.duplicateScene(sceneGuid, newName));
    }

    @Override
    public void reorderScene(final String sceneGuid, final int targetIndex) {
        facade.requireModelWrite("model.animationDocument.reorderScene");
        delegate.reorderScene(sceneGuid, targetIndex);
    }

    @Override
    public void deleteScene(final String sceneGuid) {
        facade.requireModelWrite("model.animationDocument.deleteScene");
        delegate.deleteScene(sceneGuid);
    }
}
