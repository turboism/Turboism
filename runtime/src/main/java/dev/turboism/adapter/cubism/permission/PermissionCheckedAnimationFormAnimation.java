package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationFormAnimation} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationFormAnimation implements AnimationFormAnimation {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    private final AnimationFormAnimation delegate;

    PermissionCheckedAnimationFormAnimation(
            final PermissionCheckedFacadeSupport facade, final AnimationFormAnimation delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public List<AnimationFormObjectTrack> tracks() {
        facade.requireModelRead("model.animationForm.tracks");
        return delegate.tracks();
    }

    @Override
    public List<AnimationFormObjectTrack> tracks(final AnimationFormScope scope) {
        facade.requireModelRead("model.animationForm.tracks");
        return delegate.tracks(scope);
    }

    @Override
    public Optional<AnimationFormObjectTrack> track(final String objectGuid, final AnimationFormScope scope) {
        facade.requireModelRead("model.animationForm.track");
        return delegate.track(objectGuid, scope);
    }

    @Override
    public AnimationFormKeyframe createKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final boolean copyPreviousForm) {
        facade.requireModelWrite("model.animationForm.createKeyframe");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                objectGuid,
                () -> delegate.createKeyframe(objectGuid, scope, frame, copyPreviousForm));
    }

    @Override
    public void updateKeyframePoints(
            final String objectGuid,
            final AnimationFormScope scope,
            final int frame,
            final List<AnimationFormPoint> points) {
        facade.requireModelWrite("model.animationForm.updateKeyframePoints");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                objectGuid,
                () -> delegate.updateKeyframePoints(objectGuid, scope, frame, points));
    }

    @Override
    public void updateKeyframe(
            final String objectGuid, final AnimationFormScope scope, final int frame, final AnimationFormPatch patch) {
        facade.requireModelWrite("model.animationForm.updateKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                objectGuid,
                () -> delegate.updateKeyframe(objectGuid, scope, frame, patch));
    }

    @Override
    public void removeKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        facade.requireModelWrite("model.animationForm.removeKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                objectGuid,
                () -> delegate.removeKeyframe(objectGuid, scope, frame));
    }

    @Override
    public void resetKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
        facade.requireModelWrite("model.animationForm.resetKeyframe");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                objectGuid,
                () -> delegate.resetKeyframe(objectGuid, scope, frame));
    }

    @Override
    public Optional<AnimationAttribute> timeRemappingAttribute(
            final String objectGuid, final AnimationFormScope scope) {
        facade.requireModelRead("model.animationForm.timeRemappingAttribute");
        return delegate.timeRemappingAttribute(objectGuid, scope)
                .map(attribute -> new PermissionCheckedAnimationAttribute(facade, attribute));
    }

    @Override
    public Optional<Boolean> isSameTopology(final String objectGuid, final AnimationFormScope scope) {
        facade.requireModelRead("model.animationForm.isSameTopology");
        return delegate.isSameTopology(objectGuid, scope);
    }

    @Override
    public Optional<List<AnimationFormPoint>> interpolatedForm(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        facade.requireModelRead("model.animationForm.interpolatedForm");
        return delegate.interpolatedForm(objectGuid, scope, frame);
    }

    @Override
    public Optional<AnimationFormState> interpolatedFormState(
            final String objectGuid, final AnimationFormScope scope, final int frame) {
        facade.requireModelRead("model.animationForm.interpolatedFormState");
        return delegate.interpolatedFormState(objectGuid, scope, frame);
    }

    @Override
    public List<AnimationFormObjectSnapshot> readObjectSnapshots(
            final Optional<AnimationFormScope> scope,
            final Optional<String> objectGuid,
            final Optional<Integer> sampleFrame) {
        facade.requireModelRead("model.animationForm.readObjectSnapshots");
        return delegate.readObjectSnapshots(scope, objectGuid, sampleFrame).stream()
                .map(snapshot -> new AnimationFormObjectSnapshot(
                        snapshot.track(),
                        snapshot.timeRemappingAttribute()
                                .map(attribute -> new PermissionCheckedAnimationAttribute(facade, attribute)),
                        snapshot.interpolatedFormState()))
                .toList();
    }
}
