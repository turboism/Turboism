package dev.turboism.adapter.host.animation;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionStage;

/**
 * Generation-guarded live-session wrapper for {@link AnimationTrack}.
 */
public final class SessionAnimationTrack
        implements AnimationTrack, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final SessionAnimationLease lease;
    private final AnimationTrack delegate;

    /**
     * Creates a generation-guarded wrapper around {@code delegate}.
     *
     * @param lease active session lease
     * @param delegate underlying animation track delegate
     */
    public SessionAnimationTrack(final SessionAnimationLease lease, final AnimationTrack delegate) {
        this.lease = Objects.requireNonNull(lease, "lease");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public String guid() {
        return lease.guarded(delegate::guid);
    }

    @Override
    public String name() {
        return lease.guarded(delegate::name);
    }

    @Override
    public AnimationTrackKind kind() {
        return lease.guarded(delegate::kind);
    }

    @Override
    public int startFrame() {
        return lease.guarded(delegate::startFrame);
    }

    @Override
    public int durationFrames() {
        return lease.guarded(delegate::durationFrames);
    }

    @Override
    public List<Integer> keyframeFrames() {
        return lease.guarded(delegate::keyframeFrames);
    }

    @Override
    public boolean visible() {
        return lease.guarded(delegate::visible);
    }

    @Override
    public boolean editable() {
        return lease.guarded(delegate::editable);
    }

    @Override
    public boolean muted() {
        return lease.guarded(delegate::muted);
    }

    @Override
    public boolean repeat() {
        return lease.guarded(delegate::repeat);
    }

    @Override
    public List<AnimationTrack> children() {
        return lease.guarded(delegate::children).stream()
                .map(child -> (AnimationTrack) new SessionAnimationTrack(lease, child))
                .toList();
    }

    @Override
    public List<AnimationAttribute> attributes() {
        return lease.guarded(delegate::attributes).stream()
                .map(attribute -> (AnimationAttribute) new SessionAnimationAttribute(lease, attribute))
                .toList();
    }

    @Override
    public Optional<String> linkedModelGuid() {
        return lease.guarded(delegate::linkedModelGuid);
    }

    @Override
    public Optional<String> linkedSceneGuid() {
        return lease.guarded(delegate::linkedSceneGuid);
    }

    @Override
    public Map<Integer, String> userDataEvents() {
        return lease.guarded(delegate::userDataEvents);
    }

    @Override
    public void setUserDataEvent(final int frame, final String value) {
        lease.guardedVoid(() -> delegate.setUserDataEvent(frame, value));
    }

    @Override
    public void removeUserDataEvent(final int frame) {
        lease.guardedVoid(() -> delegate.removeUserDataEvent(frame));
    }

    @Override
    public void setName(final String name) {
        lease.guardedVoid(() -> delegate.setName(name));
    }

    @Override
    public void setStartFrame(final int startFrame) {
        lease.guardedVoid(() -> delegate.setStartFrame(startFrame));
    }

    @Override
    public void shiftBy(final int deltaFrames) {
        lease.guardedVoid(() -> delegate.shiftBy(deltaFrames));
    }

    @Override
    public void shiftBy(final int deltaFrames, final boolean includeChildren) {
        lease.guardedVoid(() -> delegate.shiftBy(deltaFrames, includeChildren));
    }

    @Override
    public void shiftStartFrame(final int newStartFrame) {
        lease.guardedVoid(() -> delegate.shiftStartFrame(newStartFrame));
    }

    @Override
    public void shiftStartFrame(final int newStartFrame, final boolean includeChildren) {
        lease.guardedVoid(() -> delegate.shiftStartFrame(newStartFrame, includeChildren));
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        lease.guardedVoid(() -> delegate.setDurationFrames(durationFrames));
    }

    @Override
    public void setVisible(final boolean visible) {
        lease.guardedVoid(() -> delegate.setVisible(visible));
    }

    @Override
    public void setEditable(final boolean editable) {
        lease.guardedVoid(() -> delegate.setEditable(editable));
    }

    @Override
    public void setMuted(final boolean muted) {
        lease.guardedVoid(() -> delegate.setMuted(muted));
    }

    @Override
    public void setRepeat(final boolean repeat) {
        lease.guardedVoid(() -> delegate.setRepeat(repeat));
    }

    @Override
    public boolean guide() {
        return lease.guarded(delegate::guide);
    }

    @Override
    public void setGuide(final boolean guide) {
        lease.guardedVoid(() -> delegate.setGuide(guide));
    }

    @Override
    public boolean soloSwitch() {
        return lease.guarded(delegate::soloSwitch);
    }

    @Override
    public void setSoloSwitch(final boolean soloSwitch) {
        lease.guardedVoid(() -> delegate.setSoloSwitch(soloSwitch));
    }

    @Override
    public boolean soloOrVisible() {
        return lease.guarded(delegate::soloOrVisible);
    }

    @Override
    public int internalOffset() {
        return lease.guarded(delegate::internalOffset);
    }

    @Override
    public void setInternalOffset(final int internalOffset) {
        lease.guardedVoid(() -> delegate.setInternalOffset(internalOffset));
    }

    @Override
    public Point2 originPoint() {
        return lease.guarded(delegate::originPoint);
    }

    @Override
    public void setOriginPoint(final Point2 originPoint) {
        lease.guardedVoid(() -> delegate.setOriginPoint(originPoint));
    }

    @Override
    public AnimationTrack addChildGroup(final String name) {
        return new SessionAnimationTrack(lease, lease.guarded(() -> delegate.addChildGroup(name)));
    }

    @Override
    public AnimationTrack addChildTrack(final AnimationTrackKind kind, final String name) {
        return new SessionAnimationTrack(lease, lease.guarded(() -> delegate.addChildTrack(kind, name)));
    }

    @Override
    public AnimationTrack addChildTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        return new SessionAnimationTrack(lease, lease.guarded(() -> delegate.addChildTrack(kind, name, assetBinding)));
    }

    @Override
    public void moveChild(final String childTrackGuid, final int targetIndex) {
        lease.guardedVoid(() -> delegate.moveChild(childTrackGuid, targetIndex));
    }

    @Override
    public void removeChild(final String childTrackGuid) {
        lease.guardedVoid(() -> delegate.removeChild(childTrackGuid));
    }

    @Override
    public Optional<AnimationFormAnimation> formAnimation() {
        return lease.guarded(delegate::formAnimation);
    }

    @Override
    public Optional<String> textContent() {
        return lease.guarded(delegate::textContent);
    }

    @Override
    public Optional<AnimationTextStyle> textStyle() {
        return lease.guarded(delegate::textStyle);
    }

    @Override
    public void setTextStyle(final AnimationTextStyle style) {
        lease.guardedVoid(() -> delegate.setTextStyle(style));
    }

    @Override
    public void bindAsset(final AnimationTrackAssetBinding assetBinding) {
        lease.guardedVoid(() -> delegate.bindAsset(assetBinding));
    }

    @Override
    public int setParameterKeyframes(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
        return lease.guarded(() -> delegate.setParameterKeyframes(parameterKeyframes, durationFrames));
    }

    @Override
    public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        return lease.guarded(delegate::eyeBlinkEffect);
    }

    @Override
    public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        lease.guardedVoid(() -> delegate.setEyeBlinkEffect(effect));
    }

    @Override
    public Optional<AnimationLipSyncEffect> lipSyncEffect() {
        return lease.guarded(delegate::lipSyncEffect);
    }

    @Override
    public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        lease.guardedVoid(() -> delegate.setLipSyncEffect(effect));
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        return lease.guarded(() ->
                delegate.bakeLipSyncKeyframes(soundTrackGuid, volumeType, startFrame, endFrame, frameStep, fitCurve));
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep) {
        return lease.guarded(
                () -> delegate.bakeLipSyncKeyframes(soundTrackGuid, volumeType, startFrame, endFrame, frameStep));
    }

    @Override
    public int bakeLipSyncKeyframes(final String soundTrackGuid) {
        return lease.guarded(() -> delegate.bakeLipSyncKeyframes(soundTrackGuid));
    }

    @Override
    public EffectParameterBakeResult bakeLipSyncToParameters(final boolean clearSourceEffect) {
        return lease.guarded(() -> delegate.bakeLipSyncToParameters(clearSourceEffect));
    }

    @Override
    public EffectParameterBakeResult bakeLipSyncToParameters() {
        return lease.guarded(delegate::bakeLipSyncToParameters);
    }

    @Override
    public EffectParameterBakeResult bakeEyeBlinkToParameters(final boolean clearSourceEffect) {
        return lease.guarded(() -> delegate.bakeEyeBlinkToParameters(clearSourceEffect));
    }

    @Override
    public EffectParameterBakeResult bakeEyeBlinkToParameters() {
        return lease.guarded(delegate::bakeEyeBlinkToParameters);
    }

    @Override
    public Optional<AnimationFormEditEffect> formEditEffect() {
        return lease.guarded(delegate::formEditEffect);
    }

    @Override
    public void setFormEditEffect(final AnimationFormEditEffect effect) {
        lease.guardedVoid(() -> delegate.setFormEditEffect(effect));
    }

    @Override
    public Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        return lease.guarded(delegate::sceneTrackSettings);
    }

    @Override
    public void setWorkAreaReferenced(final boolean referenced) {
        lease.guardedVoid(() -> delegate.setWorkAreaReferenced(referenced));
    }

    @Override
    public void setTimeRemapped(final boolean enabled) {
        lease.guardedVoid(() -> delegate.setTimeRemapped(enabled));
    }

    @Override
    public Optional<AnimationTrackMotionSyncState> motionSyncState() {
        return lease.guarded(delegate::motionSyncState);
    }

    @Override
    public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final List<MotionSyncSettings.Setting> settings) {
        return lease.guarded(() -> delegate.loadTemporaryMotionSyncSettings(settings));
    }

    @Override
    public Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
        return lease.guarded(() -> delegate.resetTemporaryMotionSyncTarget(settingId));
    }

    @Override
    public void clearTemporaryMotionSyncSettings() {
        lease.guardedVoid(delegate::clearTemporaryMotionSyncSettings);
    }

    @Override
    public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.TrackBakeRequest request) {
        return lease.guarded(() -> delegate.bakeMotionSyncAsync(request));
    }

    @Override
    public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.UserFileTrackBakeRequest request) {
        return lease.guarded(() -> delegate.bakeMotionSyncAsync(request));
    }

    @Override
    public Optional<ParameterControllers> parameterControllers() {
        return lease.guarded(delegate::parameterControllers).map(lease::wrapParameterControllers);
    }

    @Override
    public Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
        return lease.guarded(delegate::paramCtrlGroupsEffect).map(effect -> {
            final List<AnimationParamCtrlGroupsEffect.Group> wrappedGroups = effect.groups().stream()
                    .map(group -> new AnimationParamCtrlGroupsEffect.Group(
                            group.headControllerGuid(),
                            group.controllerGuids(),
                            group.expanded(),
                            group.blendAttribute().map(attr -> new SessionAnimationAttribute(lease, attr))))
                    .toList();
            final List<AnimationAttribute> wrappedAttrs = effect.markerAttributes().stream()
                    .map(attr -> (AnimationAttribute) new SessionAnimationAttribute(lease, attr))
                    .toList();
            return new AnimationParamCtrlGroupsEffect(effect.active(), effect.name(), wrappedGroups, wrappedAttrs);
        });
    }

    @Override
    public List<AnimationParameterGroup> parameterGroups() {
        return lease.guarded(delegate::parameterGroups).stream()
                .map(group -> (AnimationParameterGroup) new SessionAnimationParameterGroup(lease, group))
                .toList();
    }

    @Override
    public Optional<AnimationAttribute> visualFrameStepAttribute() {
        return lease.guarded(delegate::visualFrameStepAttribute)
                .map(attr -> new SessionAnimationAttribute(lease, attr));
    }

    @Override
    public void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
        final AnimationAttribute unwrapped =
                attribute == null ? null : SessionAnimationAttribute.unwrap(lease, attribute);
        lease.guardedVoid(() -> delegate.setVisualFrameStepAttribute(unwrapped));
    }
}
