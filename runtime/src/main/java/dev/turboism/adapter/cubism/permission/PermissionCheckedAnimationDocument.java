package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationDocument} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationDocument implements AnimationDocument {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    private final AnimationDocument delegate;

    PermissionCheckedAnimationDocument(final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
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
        final AnimationScene created = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_SCENES,
                delegate.animationName(),
                () -> delegate.createScene(name));
        return new PermissionCheckedAnimationScene(facade, created);
    }

    @Override
    public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
        facade.requireModelWrite("model.animationDocument.duplicateScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        final AnimationScene duplicated = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_SCENES,
                subject,
                () -> delegate.duplicateScene(sceneGuid, newName));
        return new PermissionCheckedAnimationScene(facade, duplicated);
    }

    @Override
    public void reorderScene(final String sceneGuid, final int targetIndex) {
        facade.requireModelWrite("model.animationDocument.reorderScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_SCENES,
                subject,
                () -> delegate.reorderScene(sceneGuid, targetIndex));
    }

    @Override
    public void deleteScene(final String sceneGuid) {
        facade.requireModelWrite("model.animationDocument.deleteScene");
        final String subject = sceneGuid != null && !sceneGuid.isBlank() ? sceneGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.MANAGE_ANIMATION_SCENES, subject, () -> delegate.deleteScene(sceneGuid));
    }

    @Override
    public AnimationResourceTree resources() {
        facade.requireModelRead("model.animationDocument.resources");
        return delegate.resources();
    }

    @Override
    public AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
        facade.requireModelWrite("model.animationDocument.renameResource");
        final String subject =
                resourceGuid != null && !resourceGuid.isBlank() ? resourceGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.renameResource(resourceGuid, newName));
    }

    @Override
    public AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
        facade.requireModelWrite("model.animationDocument.relinkResource");
        facade.requireFileRead("model.animationDocument.relinkResource");
        final String subject =
                resourceGuid != null && !resourceGuid.isBlank() ? resourceGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.relinkResource(resourceGuid, file)));
    }

    @Override
    public AnimationResourceGroup createResourceGroup(
            final String parentGroupGuid, final String name, final int index) {
        facade.requireModelWrite("model.animationDocument.createResourceGroup");
        final String subject =
                parentGroupGuid != null && !parentGroupGuid.isBlank() ? parentGroupGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.createResourceGroup(parentGroupGuid, name, index));
    }

    @Override
    public AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
        facade.requireModelWrite("model.animationDocument.renameResourceGroup");
        final String subject = groupGuid != null && !groupGuid.isBlank() ? groupGuid : delegate.animationName();
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.renameResourceGroup(groupGuid, newName));
    }

    @Override
    public void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
        facade.requireModelWrite("model.animationDocument.moveResourceEntry");
        final String subject = entryGuid != null && !entryGuid.isBlank() ? entryGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.moveResourceEntry(entryGuid, targetGroupGuid, index));
    }

    @Override
    public void removeResourceGroup(final String groupGuid) {
        facade.requireModelWrite("model.animationDocument.removeResourceGroup");
        final String subject = groupGuid != null && !groupGuid.isBlank() ? groupGuid : delegate.animationName();
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_RESOURCES,
                subject,
                () -> delegate.removeResourceGroup(groupGuid));
    }

    @Override
    public AnimationTargetVersion targetVersion() {
        facade.requireModelRead("model.animationDocument.targetVersion");
        return delegate.targetVersion();
    }

    @Override
    public void setTargetVersion(final AnimationTargetVersion targetVersion) {
        facade.requireModelWrite("model.animationDocument.setTargetVersion");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_SCENES,
                delegate.animationName(),
                () -> delegate.setTargetVersion(targetVersion));
    }

    @Override
    public boolean smoothCurveLegacyMode() {
        facade.requireModelRead("model.animationDocument.smoothCurveLegacyMode");
        return delegate.smoothCurveLegacyMode();
    }

    @Override
    public void setSmoothCurveLegacyMode(final boolean smoothCurveLegacyMode) {
        facade.requireModelWrite("model.animationDocument.setSmoothCurveLegacyMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_ANIMATION_SCENES,
                delegate.animationName(),
                () -> delegate.setSmoothCurveLegacyMode(smoothCurveLegacyMode));
    }
}
