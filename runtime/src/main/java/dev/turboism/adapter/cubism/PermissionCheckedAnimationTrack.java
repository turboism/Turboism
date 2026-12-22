package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationTrack} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationTrack implements AnimationTrack {
    private final CubismFacadeImpl facade;
    final Object owner;
    private final AnimationTrack delegate;

    PermissionCheckedAnimationTrack(final CubismFacadeImpl facade, final AnimationTrack delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String guid() {
        facade.requireModelRead("model.animationTrack.guid");
        return delegate.guid();
    }

    @Override
    public String name() {
        facade.requireModelRead("model.animationTrack.name");
        return delegate.name();
    }

    @Override
    public AnimationTrackKind kind() {
        facade.requireModelRead("model.animationTrack.kind");
        return delegate.kind();
    }

    @Override
    public int startFrame() {
        facade.requireModelRead("model.animationTrack.startFrame");
        return delegate.startFrame();
    }

    @Override
    public int durationFrames() {
        facade.requireModelRead("model.animationTrack.durationFrames");
        return delegate.durationFrames();
    }

    @Override
    public List<Integer> keyframeFrames() {
        facade.requireModelRead("model.animationTrack.keyframeFrames");
        return delegate.keyframeFrames();
    }

    @Override
    public boolean visible() {
        facade.requireModelRead("model.animationTrack.visible");
        return delegate.visible();
    }

    @Override
    public boolean editable() {
        facade.requireModelRead("model.animationTrack.editable");
        return delegate.editable();
    }

    @Override
    public boolean muted() {
        facade.requireModelRead("model.animationTrack.muted");
        return delegate.muted();
    }

    @Override
    public boolean repeat() {
        facade.requireModelRead("model.animationTrack.repeat");
        return delegate.repeat();
    }

    @Override
    public List<AnimationTrack> children() {
        facade.requireModelRead("model.animationTrack.children");
        return delegate.children().stream()
                .map(child -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, child))
                .toList();
    }

    @Override
    public List<AnimationAttribute> attributes() {
        facade.requireModelRead("model.animationTrack.attributes");
        return delegate.attributes().stream()
                .map(attribute -> (AnimationAttribute) new PermissionCheckedAnimationAttribute(facade, attribute))
                .toList();
    }

    @Override
    public Optional<String> linkedModelGuid() {
        facade.requireModelRead("model.animationTrack.linkedModelGuid");
        return delegate.linkedModelGuid();
    }

    @Override
    public Optional<String> linkedSceneGuid() {
        facade.requireModelRead("model.animationTrack.linkedSceneGuid");
        return delegate.linkedSceneGuid();
    }

    @Override
    public void rename(final String name) {
        facade.requireModelWrite("model.animationTrack.rename");
        delegate.rename(name);
    }

    @Override
    public void setStartFrame(final int startFrame) {
        facade.requireModelWrite("model.animationTrack.setStartFrame");
        delegate.setStartFrame(startFrame);
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        facade.requireModelWrite("model.animationTrack.setDurationFrames");
        delegate.setDurationFrames(durationFrames);
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("model.animationTrack.setVisible");
        delegate.setVisible(visible);
    }

    @Override
    public void setMuted(final boolean muted) {
        facade.requireModelWrite("model.animationTrack.setMuted");
        delegate.setMuted(muted);
    }

    @Override
    public void setRepeat(final boolean repeat) {
        facade.requireModelWrite("model.animationTrack.setRepeat");
        delegate.setRepeat(repeat);
    }

    @Override
    public void moveToGroup(final String groupTrackGuid) {
        facade.requireModelWrite("model.animationTrack.moveToGroup");
        delegate.moveToGroup(groupTrackGuid);
    }
}
