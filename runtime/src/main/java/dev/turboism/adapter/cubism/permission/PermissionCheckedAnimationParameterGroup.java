package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationParameterGroup} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationParameterGroup implements AnimationParameterGroup {

    private final PermissionCheckedFacadeSupport facade;
    private final AnimationParameterGroup delegate;

    PermissionCheckedAnimationParameterGroup(
            final PermissionCheckedFacadeSupport facade, final AnimationParameterGroup delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String id() {
        facade.requireModelRead("model.animationParameterGroup.id");
        return delegate.id();
    }

    @Override
    public Optional<String> guid() {
        facade.requireModelRead("model.animationParameterGroup.guid");
        return delegate.guid();
    }

    @Override
    public boolean shyMode() {
        facade.requireModelRead("model.animationParameterGroup.shyMode");
        return delegate.shyMode();
    }

    @Override
    public void setShyMode(final boolean shyMode) {
        facade.requireModelWrite("model.animationParameterGroup.setShyMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.id(), () -> delegate.setShyMode(shyMode));
    }

    @Override
    public boolean freezeMode() {
        facade.requireModelRead("model.animationParameterGroup.freezeMode");
        return delegate.freezeMode();
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        facade.requireModelWrite("model.animationParameterGroup.setFreezeMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                () -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public Optional<Boolean> expanded() {
        facade.requireModelRead("model.animationParameterGroup.expanded");
        return delegate.expanded();
    }

    @Override
    public boolean isExpanded() {
        facade.requireModelRead("model.animationParameterGroup.isExpanded");
        return delegate.isExpanded();
    }

    @Override
    public void setExpanded(final boolean expanded) {
        setExpanded(Boolean.valueOf(expanded));
    }

    @Override
    public void setExpanded(final Boolean expanded) {
        facade.requireModelWrite("model.animationParameterGroup.setExpanded");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.id(), () -> delegate.setExpanded(expanded));
    }

    @Override
    public Optional<AnimationAttribute> frameStepAttribute() {
        facade.requireModelRead("model.animationParameterGroup.frameStepAttribute");
        return delegate.frameStepAttribute().map(attr -> new PermissionCheckedAnimationAttribute(facade, attr));
    }

    @Override
    public AnimationAttribute getOrCreateFrameStepAttribute() {
        facade.requireModelWrite("model.animationParameterGroup.getOrCreateFrameStepAttribute");
        final AnimationAttribute attr = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                delegate::getOrCreateFrameStepAttribute);
        return new PermissionCheckedAnimationAttribute(facade, attr);
    }

    @Override
    public void setFrameStepAttribute(final AnimationAttribute attribute) {
        facade.requireModelWrite("model.animationParameterGroup.setFrameStepAttribute");
        final AnimationAttribute unwrapped = unwrapAttribute(facade, attribute);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                () -> delegate.setFrameStepAttribute(unwrapped));
    }

    @Override
    public boolean deleteFrameStepAttribute() {
        facade.requireModelWrite("model.animationParameterGroup.deleteFrameStepAttribute");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.id(),
                delegate::deleteFrameStepAttribute,
                Boolean::booleanValue);
    }

    static AnimationAttribute unwrapAttribute(
            final PermissionCheckedFacadeSupport facade, final AnimationAttribute attribute) {
        if (attribute instanceof PermissionCheckedAnimationAttribute checked) {
            if (checked.owner != facade.animationGraphOwner()) {
                throw new IllegalArgumentException(
                        "Animation attribute belongs to a different CubismModel permission facade.");
            }
            return checked.delegate;
        }
        return attribute;
    }
}
