package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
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
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionStage;

/** Permission-checked {@link AnimationTrack} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationTrack implements AnimationTrack {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    private final AnimationTrack delegate;

    PermissionCheckedAnimationTrack(final PermissionCheckedFacadeSupport facade, final AnimationTrack delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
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
    public boolean guide() {
        facade.requireModelRead("model.animationTrack.guide");
        return delegate.guide();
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
    public Map<Integer, String> userDataEvents() {
        facade.requireModelRead("model.animationTrack.userDataEvents");
        return delegate.userDataEvents();
    }

    @Override
    public void setUserDataEvent(final int frame, final String value) {
        facade.requireModelWrite("model.animationTrack.setUserDataEvent");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setUserDataEvent(frame, value));
    }

    @Override
    public void removeUserDataEvent(final int frame) {
        facade.requireModelWrite("model.animationTrack.removeUserDataEvent");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.removeUserDataEvent(frame));
    }

    @Override
    public void setName(final String name) {
        facade.requireModelWrite("model.animationTrack.setName");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setName(name));
    }

    @Override
    public void setStartFrame(final int startFrame) {
        facade.requireModelWrite("model.animationTrack.setStartFrame");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setStartFrame(startFrame));
    }

    @Override
    public void shiftBy(final int deltaFrames) {
        facade.requireModelWrite("model.animationTrack.shiftBy");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.shiftBy(deltaFrames));
    }

    @Override
    public void shiftBy(final int deltaFrames, final boolean includeChildren) {
        facade.requireModelWrite("model.animationTrack.shiftBy");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.shiftBy(deltaFrames, includeChildren));
    }

    @Override
    public void shiftStartFrame(final int newStartFrame) {
        facade.requireModelWrite("model.animationTrack.shiftStartFrame");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.shiftStartFrame(newStartFrame));
    }

    @Override
    public void shiftStartFrame(final int newStartFrame, final boolean includeChildren) {
        facade.requireModelWrite("model.animationTrack.shiftStartFrame");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.shiftStartFrame(newStartFrame, includeChildren));
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        facade.requireModelWrite("model.animationTrack.setDurationFrames");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setDurationFrames(durationFrames));
    }

    @Override
    public void setVisible(final boolean visible) {
        facade.requireModelWrite("model.animationTrack.setVisible");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setVisible(visible));
    }

    @Override
    public void setEditable(final boolean editable) {
        facade.requireModelWrite("model.animationTrack.setEditable");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setEditable(editable));
    }

    @Override
    public void setMuted(final boolean muted) {
        facade.requireModelWrite("model.animationTrack.setMuted");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setMuted(muted));
    }

    @Override
    public void setRepeat(final boolean repeat) {
        facade.requireModelWrite("model.animationTrack.setRepeat");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setRepeat(repeat));
    }

    @Override
    public void setGuide(final boolean guide) {
        facade.requireModelWrite("model.animationTrack.setGuide");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setGuide(guide));
    }

    @Override
    public boolean soloSwitch() {
        facade.requireModelRead("model.animationTrack.soloSwitch");
        return delegate.soloSwitch();
    }

    @Override
    public void setSoloSwitch(final boolean soloSwitch) {
        facade.requireModelWrite("model.animationTrack.setSoloSwitch");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setSoloSwitch(soloSwitch));
    }

    @Override
    public boolean soloOrVisible() {
        facade.requireModelRead("model.animationTrack.soloOrVisible");
        return delegate.soloOrVisible();
    }

    @Override
    public int internalOffset() {
        facade.requireModelRead("model.animationTrack.internalOffset");
        return delegate.internalOffset();
    }

    @Override
    public void setInternalOffset(final int internalOffset) {
        facade.requireModelWrite("model.animationTrack.setInternalOffset");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setInternalOffset(internalOffset));
    }

    @Override
    public Point2 originPoint() {
        facade.requireModelRead("model.animationTrack.originPoint");
        return delegate.originPoint();
    }

    @Override
    public void setOriginPoint(final Point2 originPoint) {
        facade.requireModelWrite("model.animationTrack.setOriginPoint");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setOriginPoint(originPoint));
    }

    @Override
    public AnimationTrack addChildGroup(final String name) {
        facade.requireModelWrite("model.animationTrack.addChildGroup");
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.addChildGroup(name));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public AnimationTrack addChildTrack(final AnimationTrackKind kind, final String name) {
        facade.requireModelWrite("model.animationTrack.addChildTrack");
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.addChildTrack(kind, name));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public Optional<AnimationFormAnimation> formAnimation() {
        facade.requireModelRead("model.animationTrack.formAnimation");
        return delegate.formAnimation().map(form -> new PermissionCheckedAnimationFormAnimation(facade, form));
    }

    @Override
    public Optional<String> textContent() {
        facade.requireModelRead("model.animationTrack.textContent");
        return delegate.textContent();
    }

    @Override
    public Optional<AnimationTextStyle> textStyle() {
        facade.requireModelRead("model.animationTrack.textStyle");
        return delegate.textStyle();
    }

    @Override
    public void setTextStyle(final AnimationTextStyle style) {
        facade.requireModelWrite("model.animationTrack.setTextStyle");
        Objects.requireNonNull(style, "style");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), () -> delegate.setTextStyle(style));
    }

    @Override
    public AnimationTrack addChildTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationTrack.addChildTrack");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationTrack.addChildTrack");
        }
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.addChildTrack(kind, name, assetBinding)));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public void bindAsset(final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationTrack.bindAsset");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationTrack.bindAsset");
        }
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.runWithCallerPlugin(
                        facade.pluginId(), () -> delegate.bindAsset(assetBinding)));
    }

    @Override
    public void moveChild(final String childTrackGuid, final int targetIndex) {
        facade.requireModelWrite("model.animationTrack.moveChild");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.moveChild(childTrackGuid, targetIndex));
    }

    @Override
    public void removeChild(final String childTrackGuid) {
        facade.requireModelWrite("model.animationTrack.removeChild");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.removeChild(childTrackGuid));
    }

    @Override
    public int setParameterKeyframes(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
        facade.requireModelWrite("model.animationTrack.setParameterKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setParameterKeyframes(parameterKeyframes, durationFrames),
                count -> count > 0);
    }

    @Override
    public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        facade.requireModelRead("model.animationTrack.eyeBlinkEffect");
        return delegate.eyeBlinkEffect();
    }

    @Override
    public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        facade.requireModelWrite("model.animationTrack.setEyeBlinkEffect");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setEyeBlinkEffect(effect));
    }

    @Override
    public Optional<AnimationLipSyncEffect> lipSyncEffect() {
        facade.requireModelRead("model.animationTrack.lipSyncEffect");
        return delegate.lipSyncEffect();
    }

    @Override
    public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        facade.requireModelWrite("model.animationTrack.setLipSyncEffect");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setLipSyncEffect(effect));
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        facade.requireModelWrite("model.animationTrack.bakeLipSyncKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.bakeLipSyncKeyframes(
                        soundTrackGuid, volumeType, startFrame, endFrame, frameStep, fitCurve));
    }

    @Override
    public int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep) {
        facade.requireModelWrite("model.animationTrack.bakeLipSyncKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.bakeLipSyncKeyframes(soundTrackGuid, volumeType, startFrame, endFrame, frameStep));
    }

    @Override
    public int bakeLipSyncKeyframes(final String soundTrackGuid) {
        facade.requireModelWrite("model.animationTrack.bakeLipSyncKeyframes");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.bakeLipSyncKeyframes(soundTrackGuid));
    }

    @Override
    public EffectParameterBakeResult bakeLipSyncToParameters(final boolean clearSourceEffect) {
        facade.requireModelWrite("model.animationTrack.bakeLipSyncToParameters");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.bakeLipSyncToParameters(clearSourceEffect));
    }

    @Override
    public EffectParameterBakeResult bakeLipSyncToParameters() {
        facade.requireModelWrite("model.animationTrack.bakeLipSyncToParameters");
        return facade.runVetoGuardedSemantic(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), delegate::bakeLipSyncToParameters);
    }

    @Override
    public EffectParameterBakeResult bakeEyeBlinkToParameters(final boolean clearSourceEffect) {
        facade.requireModelWrite("model.animationTrack.bakeEyeBlinkToParameters");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.bakeEyeBlinkToParameters(clearSourceEffect));
    }

    @Override
    public EffectParameterBakeResult bakeEyeBlinkToParameters() {
        facade.requireModelWrite("model.animationTrack.bakeEyeBlinkToParameters");
        return facade.runVetoGuardedSemantic(
                delegate, CubismOperation.UPDATE_ANIMATION_TRACK, delegate.guid(), delegate::bakeEyeBlinkToParameters);
    }

    @Override
    public Optional<AnimationFormEditEffect> formEditEffect() {
        facade.requireModelRead("model.animationTrack.formEditEffect");
        return delegate.formEditEffect();
    }

    @Override
    public void setFormEditEffect(final AnimationFormEditEffect effect) {
        facade.requireModelWrite("model.animationTrack.setFormEditEffect");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setFormEditEffect(effect));
    }

    @Override
    public Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        facade.requireModelRead("model.animationTrack.sceneTrackSettings");
        return delegate.sceneTrackSettings();
    }

    @Override
    public void setWorkAreaReferenced(final boolean referenced) {
        facade.requireModelWrite("model.animationTrack.setWorkAreaReferenced");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setWorkAreaReferenced(referenced));
    }

    @Override
    public void setTimeRemapped(final boolean enabled) {
        facade.requireModelWrite("model.animationTrack.setTimeRemapped");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setTimeRemapped(enabled));
    }

    @Override
    public Optional<AnimationTrackMotionSyncState> motionSyncState() {
        facade.requireModelRead("model.animationTrack.motionSyncState");
        return delegate.motionSyncState();
    }

    @Override
    public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final List<MotionSyncSettings.Setting> settings) {
        facade.requireModelWrite("model.animationTrack.loadTemporaryMotionSyncSettings");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.loadTemporaryMotionSyncSettings(settings));
    }

    @Override
    public Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
        facade.requireModelWrite("model.animationTrack.resetTemporaryMotionSyncTarget");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.resetTemporaryMotionSyncTarget(settingId));
    }

    @Override
    public void clearTemporaryMotionSyncSettings() {
        facade.requireModelWrite("model.animationTrack.clearTemporaryMotionSyncSettings");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.clearTemporaryMotionSyncSettings());
    }

    @Override
    public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.TrackBakeRequest request) {
        facade.requireModelWrite("model.animationTrack.bakeMotionSyncAsync");
        final MotionSyncSettings.TrackBakeRequest checked = Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemanticAsync(
                delegate,
                CubismOperation.BAKE_MOTION_SYNC,
                delegate.guid(),
                () -> delegate.bakeMotionSyncAsync(checked));
    }

    @Override
    public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.UserFileTrackBakeRequest request) {
        facade.requireModelWrite("model.animationTrack.bakeMotionSyncAsync");
        facade.requireFileRead("model.animationTrack.bakeMotionSyncAsync");
        final MotionSyncSettings.TrackBakeRequest bakeRequest = resolveUserFileTrackBakeRequest(request);
        return facade.runVetoGuardedSemanticAsync(
                delegate,
                CubismOperation.BAKE_MOTION_SYNC,
                delegate.guid(),
                () -> delegate.bakeMotionSyncAsync(bakeRequest));
    }

    private MotionSyncSettings.TrackBakeRequest resolveUserFileTrackBakeRequest(
            final MotionSyncSettings.UserFileTrackBakeRequest request) {
        final MotionSyncSettings.UserFileTrackBakeRequest checked = Objects.requireNonNull(request, "request");
        final Path resolvedAudio = EditorTrackAssetGrantBridge.withCallerPlugin(
                facade.pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(checked.audioFile()));
        if (resolvedAudio == null) {
            throw new IllegalArgumentException(
                    "Audio file grant is invalid, revoked, wrong mode, or not a readable regular file.");
        }
        return new MotionSyncSettings.TrackBakeRequest(
                resolvedAudio,
                checked.framesPerSecond(),
                checked.startFrame(),
                checked.options(),
                checked.commitToTrack());
    }

    @Override
    public Optional<ParameterControllers> parameterControllers() {
        facade.requireModelRead("model.animationTrack.parameterControllers");
        return delegate.parameterControllers()
                .map(controllers -> new PermissionCheckedParameterControllers(facade, delegate.guid(), controllers));
    }

    @Override
    public Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
        facade.requireModelRead("model.animationTrack.paramCtrlGroupsEffect");
        return delegate.paramCtrlGroupsEffect().map(effect -> {
            final List<AnimationParamCtrlGroupsEffect.Group> wrappedGroups = effect.groups().stream()
                    .map(group -> new AnimationParamCtrlGroupsEffect.Group(
                            group.headControllerGuid(),
                            group.controllerGuids(),
                            group.expanded(),
                            group.blendAttribute().map(attr -> new PermissionCheckedAnimationAttribute(facade, attr))))
                    .toList();
            final List<AnimationAttribute> wrappedAttrs = effect.markerAttributes().stream()
                    .map(attr -> (AnimationAttribute) new PermissionCheckedAnimationAttribute(facade, attr))
                    .toList();
            return new AnimationParamCtrlGroupsEffect(effect.active(), effect.name(), wrappedGroups, wrappedAttrs);
        });
    }

    @Override
    public List<AnimationParameterGroup> parameterGroups() {
        facade.requireModelRead("model.animationTrack.parameterGroups");
        return delegate.parameterGroups().stream()
                .map(group -> (AnimationParameterGroup) new PermissionCheckedAnimationParameterGroup(facade, group))
                .toList();
    }

    @Override
    public Optional<AnimationAttribute> visualFrameStepAttribute() {
        facade.requireModelRead("model.animationTrack.visualFrameStepAttribute");
        return delegate.visualFrameStepAttribute().map(attr -> new PermissionCheckedAnimationAttribute(facade, attr));
    }

    @Override
    public void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
        facade.requireModelWrite("model.animationTrack.setVisualFrameStepAttribute");
        final AnimationAttribute unwrapped =
                PermissionCheckedAnimationParameterGroup.unwrapAttribute(facade, attribute);
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_TRACK,
                delegate.guid(),
                () -> delegate.setVisualFrameStepAttribute(unwrapped));
    }
}
