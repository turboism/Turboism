package dev.turboism.adapter.cubism;

import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationScene} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationScene implements AnimationScene {
    private final CubismFacadeImpl facade;
    final Object owner;
    private final AnimationScene delegate;

    PermissionCheckedAnimationScene(final CubismFacadeImpl facade, final AnimationScene delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String name() {
        facade.requireModelRead("model.animationScene.name");
        return delegate.name();
    }

    @Override
    public String guid() {
        facade.requireModelRead("model.animationScene.guid");
        return delegate.guid();
    }

    @Override
    public Optional<String> tag() {
        facade.requireModelRead("model.animationScene.tag");
        return delegate.tag();
    }

    @Override
    public Map<Integer, String> markers() {
        facade.requireModelRead("model.animationScene.markers");
        return delegate.markers();
    }

    @Override
    public int startFrame() {
        facade.requireModelRead("model.animationScene.startFrame");
        return delegate.startFrame();
    }

    @Override
    public int durationFrames() {
        facade.requireModelRead("model.animationScene.durationFrames");
        return delegate.durationFrames();
    }

    @Override
    public double framesPerSecond() {
        facade.requireModelRead("model.animationScene.framesPerSecond");
        return delegate.framesPerSecond();
    }

    @Override
    public int width() {
        facade.requireModelRead("model.animationScene.width");
        return delegate.width();
    }

    @Override
    public int height() {
        facade.requireModelRead("model.animationScene.height");
        return delegate.height();
    }

    @Override
    public boolean loopMotion() {
        facade.requireModelRead("model.animationScene.loopMotion");
        return delegate.loopMotion();
    }

    @Override
    public int workspaceStartFrame() {
        facade.requireModelRead("model.animationScene.workspaceStartFrame");
        return delegate.workspaceStartFrame();
    }

    @Override
    public int workspaceEndFrame() {
        facade.requireModelRead("model.animationScene.workspaceEndFrame");
        return delegate.workspaceEndFrame();
    }

    @Override
    public List<AnimationTrack> tracks() {
        facade.requireModelRead("model.animationScene.tracks");
        return delegate.tracks().stream()
                .map(track -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, track))
                .toList();
    }

    @Override
    public int playheadFrame() {
        facade.requireModelRead("model.animationScene.playheadFrame");
        return delegate.playheadFrame();
    }

    @Override
    public void seekTo(final int frame) {
        facade.requireModelWrite("model.animationScene.seekTo");
        delegate.seekTo(frame);
    }

    @Override
    public boolean current() {
        facade.requireModelRead("model.animationScene.current");
        return delegate.current();
    }

    @Override
    public void activate() {
        facade.requireModelWrite("model.animationScene.activate");
        delegate.activate();
    }

    @Override
    public AnimationCurveType defaultCurveType() {
        facade.requireModelRead("model.animationScene.defaultCurveType");
        return delegate.defaultCurveType();
    }

    @Override
    public void setDefaultCurveType(final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationScene.setDefaultCurveType");
        delegate.setDefaultCurveType(curveType);
    }

    @Override
    public void rename(final String name) {
        facade.requireModelWrite("model.animationScene.rename");
        delegate.rename(name);
    }

    @Override
    public void setStartFrame(final int startFrame) {
        facade.requireModelWrite("model.animationScene.setStartFrame");
        delegate.setStartFrame(startFrame);
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        facade.requireModelWrite("model.animationScene.setDurationFrames");
        delegate.setDurationFrames(durationFrames);
    }

    @Override
    public void setFramesPerSecond(final double framesPerSecond) {
        facade.requireModelWrite("model.animationScene.setFramesPerSecond");
        delegate.setFramesPerSecond(framesPerSecond);
    }

    @Override
    public void setWidth(final int width) {
        facade.requireModelWrite("model.animationScene.setWidth");
        delegate.setWidth(width);
    }

    @Override
    public void setHeight(final int height) {
        facade.requireModelWrite("model.animationScene.setHeight");
        delegate.setHeight(height);
    }

    @Override
    public void setLoopMotion(final boolean loopMotion) {
        facade.requireModelWrite("model.animationScene.setLoopMotion");
        delegate.setLoopMotion(loopMotion);
    }

    @Override
    public void setWorkspaceRange(final int startFrame, final int endFrame) {
        facade.requireModelWrite("model.animationScene.setWorkspaceRange");
        delegate.setWorkspaceRange(startFrame, endFrame);
    }

    @Override
    public void setTag(final String tag) {
        facade.requireModelWrite("model.animationScene.setTag");
        delegate.setTag(tag);
    }

    @Override
    public void setMarker(final int frame, final String label) {
        facade.requireModelWrite("model.animationScene.setMarker");
        delegate.setMarker(frame, label);
    }

    @Override
    public void removeMarker(final int frame) {
        facade.requireModelWrite("model.animationScene.removeMarker");
        delegate.removeMarker(frame);
    }

    @Override
    public AnimationTrack addGroupTrack(final String name) {
        facade.requireModelWrite("model.animationScene.addGroupTrack");
        return new PermissionCheckedAnimationTrack(facade, delegate.addGroupTrack(name));
    }

    @Override
    public AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
        facade.requireModelWrite("model.animationScene.addTrack");
        return new PermissionCheckedAnimationTrack(facade, delegate.addTrack(kind, name));
    }

    @Override
    public void removeTrack(final String trackGuid) {
        facade.requireModelWrite("model.animationScene.removeTrack");
        delegate.removeTrack(trackGuid);
    }

    @Override
    public void reorderTrack(final String trackGuid, final int targetIndex) {
        facade.requireModelWrite("model.animationScene.reorderTrack");
        delegate.reorderTrack(trackGuid, targetIndex);
    }
}
