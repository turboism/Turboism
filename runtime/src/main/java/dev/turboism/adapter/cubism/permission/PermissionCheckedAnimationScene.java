package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Permission-checked {@link AnimationScene} view bound to one facade's animation graph. */
final class PermissionCheckedAnimationScene implements AnimationScene {
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    private final AnimationScene delegate;

    PermissionCheckedAnimationScene(final PermissionCheckedFacadeSupport facade, final AnimationScene delegate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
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
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.seekTo(frame));
    }

    @Override
    public boolean current() {
        facade.requireModelRead("model.animationScene.current");
        return delegate.current();
    }

    @Override
    public void activate() {
        facade.requireModelWrite("model.animationScene.activate");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), delegate::activate);
    }

    @Override
    public AnimationCurveType defaultCurveType() {
        facade.requireModelRead("model.animationScene.defaultCurveType");
        return delegate.defaultCurveType();
    }

    @Override
    public void setDefaultCurveType(final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationScene.setDefaultCurveType");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setDefaultCurveType(curveType));
    }

    @Override
    public AnimationCurveType defaultPartCurveType() {
        facade.requireModelRead("model.animationScene.defaultPartCurveType");
        return delegate.defaultPartCurveType();
    }

    @Override
    public void setDefaultPartCurveType(final AnimationCurveType curveType) {
        facade.requireModelWrite("model.animationScene.setDefaultPartCurveType");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setDefaultPartCurveType(curveType));
    }

    @Override
    public boolean lockMarker() {
        facade.requireModelRead("model.animationScene.lockMarker");
        return delegate.lockMarker();
    }

    @Override
    public void setLockMarker(final boolean lockMarker) {
        facade.requireModelWrite("model.animationScene.setLockMarker");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setLockMarker(lockMarker));
    }

    @Override
    public boolean freezeMode() {
        facade.requireModelRead("model.animationScene.freezeMode");
        return delegate.freezeMode();
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        facade.requireModelWrite("model.animationScene.setFreezeMode");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public int freezePos() {
        facade.requireModelRead("model.animationScene.freezePos");
        return delegate.freezePos();
    }

    @Override
    public void setFreezePos(final int freezePos) {
        facade.requireModelWrite("model.animationScene.setFreezePos");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFreezePos(freezePos));
    }

    @Override
    public boolean fixAspect() {
        facade.requireModelRead("model.animationScene.fixAspect");
        return delegate.fixAspect();
    }

    @Override
    public void setFixAspect(final boolean fixAspect) {
        facade.requireModelWrite("model.animationScene.setFixAspect");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFixAspect(fixAspect));
    }

    @Override
    public boolean exportMotionFile() {
        facade.requireModelRead("model.animationScene.exportMotionFile");
        return delegate.exportMotionFile();
    }

    @Override
    public void setExportMotionFile(final boolean exportMotionFile) {
        facade.requireModelWrite("model.animationScene.setExportMotionFile");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setExportMotionFile(exportMotionFile));
    }

    @Override
    public boolean loopMotionEditAssist() {
        facade.requireModelRead("model.animationScene.loopMotionEditAssist");
        return delegate.loopMotionEditAssist();
    }

    @Override
    public void setLoopMotionEditAssist(final boolean loopMotionEditAssist) {
        facade.requireModelWrite("model.animationScene.setLoopMotionEditAssist");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setLoopMotionEditAssist(loopMotionEditAssist));
    }

    @Override
    public int fadeInMillis() {
        facade.requireModelRead("model.animationScene.fadeInMillis");
        return delegate.fadeInMillis();
    }

    @Override
    public void setFadeInMillis(final int fadeInMillis) {
        facade.requireModelWrite("model.animationScene.setFadeInMillis");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFadeInMillis(fadeInMillis));
    }

    @Override
    public int fadeOutMillis() {
        facade.requireModelRead("model.animationScene.fadeOutMillis");
        return delegate.fadeOutMillis();
    }

    @Override
    public void setFadeOutMillis(final int fadeOutMillis) {
        facade.requireModelWrite("model.animationScene.setFadeOutMillis");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFadeOutMillis(fadeOutMillis));
    }

    @Override
    public boolean bezierRestricted() {
        facade.requireModelRead("model.animationScene.bezierRestricted");
        return delegate.bezierRestricted();
    }

    @Override
    public void setBezierRestricted(final boolean bezierRestricted) {
        facade.requireModelWrite("model.animationScene.setBezierRestricted");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setBezierRestricted(bezierRestricted));
    }

    @Override
    public Color background() {
        facade.requireModelRead("model.animationScene.background");
        return delegate.background();
    }

    @Override
    public void setBackground(final Color background) {
        facade.requireModelWrite("model.animationScene.setBackground");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setBackground(background));
    }

    @Override
    public AnimationFrameIndexType frameIndexType() {
        facade.requireModelRead("model.animationScene.frameIndexType");
        return delegate.frameIndexType();
    }

    @Override
    public void setFrameIndexType(final AnimationFrameIndexType frameIndexType) {
        facade.requireModelWrite("model.animationScene.setFrameIndexType");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFrameIndexType(frameIndexType));
    }

    @Override
    public AnimationTargetVersion targetVersion() {
        facade.requireModelRead("model.animationScene.targetVersion");
        return delegate.targetVersion();
    }

    @Override
    public void setTargetVersion(final AnimationTargetVersion targetVersion) {
        facade.requireModelWrite("model.animationScene.setTargetVersion");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setTargetVersion(targetVersion));
    }

    @Override
    public boolean durationLock() {
        facade.requireModelRead("model.animationScene.durationLock");
        return delegate.durationLock();
    }

    @Override
    public void setDurationLock(final boolean durationLock) {
        facade.requireModelWrite("model.animationScene.setDurationLock");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setDurationLock(durationLock));
    }

    @Override
    public void rename(final String name) {
        facade.requireModelWrite("model.animationScene.rename");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.rename(name));
    }

    @Override
    public void setStartFrame(final int startFrame) {
        facade.requireModelWrite("model.animationScene.setStartFrame");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setStartFrame(startFrame));
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        facade.requireModelWrite("model.animationScene.setDurationFrames");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setDurationFrames(durationFrames));
    }

    @Override
    public void setFramesPerSecond(final double framesPerSecond) {
        facade.requireModelWrite("model.animationScene.setFramesPerSecond");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setFramesPerSecond(framesPerSecond));
    }

    @Override
    public void setWidth(final int width) {
        facade.requireModelWrite("model.animationScene.setWidth");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.setWidth(width));
    }

    @Override
    public void setHeight(final int height) {
        facade.requireModelWrite("model.animationScene.setHeight");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.setHeight(height));
    }

    @Override
    public void setLoopMotion(final boolean loopMotion) {
        facade.requireModelWrite("model.animationScene.setLoopMotion");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setLoopMotion(loopMotion));
    }

    @Override
    public void setWorkspaceRange(final int startFrame, final int endFrame) {
        facade.requireModelWrite("model.animationScene.setWorkspaceRange");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setWorkspaceRange(startFrame, endFrame));
    }

    @Override
    public void setTag(final String tag) {
        facade.requireModelWrite("model.animationScene.setTag");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.setTag(tag));
    }

    @Override
    public void setMarker(final int frame, final String label) {
        facade.requireModelWrite("model.animationScene.setMarker");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.setMarker(frame, label));
    }

    @Override
    public void removeMarker(final int frame) {
        facade.requireModelWrite("model.animationScene.removeMarker");
        facade.runVetoGuardedSemanticConfirmed(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.removeMarker(frame));
    }

    @Override
    public AnimationTrack addGroupTrack(final String name) {
        facade.requireModelWrite("model.animationScene.addGroupTrack");
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.addGroupTrack(name));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
        facade.requireModelWrite("model.animationScene.addTrack");
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate, CubismOperation.UPDATE_ANIMATION_SCENE, delegate.guid(), () -> delegate.addTrack(kind, name));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public AnimationTrack addTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        facade.requireModelWrite("model.animationScene.addTrack");
        Objects.requireNonNull(assetBinding, "assetBinding");
        if (assetBinding instanceof AnimationTrackAssetBinding.FileAsset) {
            facade.requireFileRead("model.animationScene.addTrack");
        }
        final AnimationTrack added = facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        facade.pluginId(), () -> delegate.addTrack(kind, name, assetBinding)));
        return new PermissionCheckedAnimationTrack(facade, added);
    }

    @Override
    public void removeTrack(final String trackGuid) {
        facade.requireModelWrite("model.animationScene.removeTrack");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.removeTrack(trackGuid));
    }

    @Override
    public void reorderTrack(final String trackGuid, final int targetIndex) {
        facade.requireModelWrite("model.animationScene.reorderTrack");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.reorderTrack(trackGuid, targetIndex));
    }

    @Override
    public AnimationTemplate captureTemplate(final String trackGuid, final int startFrame, final int endFrame) {
        facade.requireModelRead("model.animationScene.captureTemplate");
        return delegate.captureTemplate(trackGuid, startFrame, endFrame);
    }

    @Override
    public AnimationTemplateApplyResult applyTemplate(
            final AnimationTemplate template,
            final String targetTrackGuid,
            final int targetStartFrame,
            final boolean replaceExisting) {
        facade.requireModelWrite("model.animationScene.applyTemplate");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.applyTemplate(template, targetTrackGuid, targetStartFrame, replaceExisting),
                result -> result.matchedAttributes() > 0);
    }

    @Override
    public AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
        facade.requireModelWrite("model.animationScene.applyKeyframeBatch");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.applyKeyframeBatch(operations),
                result -> result.appliedOperations() > 0);
    }

    @Override
    public AnimationSelectionRetimePlan planSelectionRetime(final AnimationSelectionRetimeRequest request) {
        facade.requireModelRead("model.animationScene.planSelectionRetime");
        final AnimationSelectionRetimeRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planSelectionRetime(checked);
    }

    @Override
    public AnimationSelectionRetimeResult retimeSelection(final AnimationSelectionRetimeRequest request) {
        facade.requireModelWrite("model.animationScene.retimeSelection");
        final AnimationSelectionRetimeRequest checked = Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.retimeSelection(checked),
                result -> result.affectedAttributes() > 0
                        || result.movedKeyframes() > 0
                        || result.movedMarkers() > 0
                        || result.movedUserDataEvents() > 0);
    }

    @Override
    public AnimationBezierKeyPastePlan planBezierKeyPaste(final AnimationBezierKeyPasteRequest request) {
        facade.requireModelRead("model.animationScene.planBezierKeyPaste");
        final AnimationBezierKeyPasteRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planBezierKeyPaste(checked);
    }

    @Override
    public AnimationBezierKeyPasteResult pasteKeysWithCurves(final AnimationBezierKeyPasteRequest request) {
        facade.requireModelWrite("model.animationScene.pasteKeysWithCurves");
        final AnimationBezierKeyPasteRequest checked = Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.pasteKeysWithCurves(checked),
                result -> result.affectedAttributes() > 0
                        || result.writtenKeyframes() > 0
                        || result.createdAttributes() > 0
                        || result.activatedAttributes() > 0);
    }

    @Override
    public AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        facade.requireModelRead("model.animationScene.planCyclicPhaseOffset");
        final AnimationCyclicPhaseOffsetRequest checked = Objects.requireNonNull(request, "request");
        return delegate.planCyclicPhaseOffset(checked);
    }

    @Override
    public AnimationCyclicPhaseOffsetResult applyCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        facade.requireModelWrite("model.animationScene.applyCyclicPhaseOffset");
        final AnimationCyclicPhaseOffsetRequest checked = Objects.requireNonNull(request, "request");
        return facade.runVetoGuardedSemantic(
                delegate,
                CubismOperation.UPDATE_ANIMATION_SCENE,
                delegate.guid(),
                () -> delegate.applyCyclicPhaseOffset(checked),
                result -> result.affectedAttributes() > 0
                        || result.movedKeyframes() > 0
                        || result.boundaryKeyframesInserted() > 0);
    }

    @Override
    public List<AnimationTrack> parameterControllerTracks() {
        facade.requireModelRead("model.animationScene.parameterControllerTracks");
        return delegate.parameterControllerTracks().stream()
                .map(track -> (AnimationTrack) new PermissionCheckedAnimationTrack(facade, track))
                .toList();
    }

    @Override
    public List<ParameterControllers.CalculationOrderEntry> parameterControllerCalculationOrder() {
        facade.requireModelRead("model.animationScene.parameterControllerCalculationOrder");
        return delegate.parameterControllerCalculationOrder();
    }

    @Override
    public void setParameterControllerCalculationOrder(final List<ParameterControllers.CalculationOrderUpdate> order) {
        facade.requireModelWrite("model.animationScene.setParameterControllerCalculationOrder");
        final List<ParameterControllers.CalculationOrderUpdate> checked = Objects.requireNonNull(order, "order");
        facade.runVetoGuardedSemanticConfirmed(
                delegate,
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                delegate.guid(),
                () -> delegate.setParameterControllerCalculationOrder(checked));
    }

    @Override
    public ParameterControllers.PreviewBakeResult bakeParameterControllers() {
        facade.requireModelWrite("model.animationScene.bakeParameterControllers");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS, delegate.guid(), delegate::bakeParameterControllers);
    }

    @Override
    public ParameterControllers.PreviewBakeResult bakeParameterControllers(
            final java.util.Collection<String> headControllerGuids) {
        facade.requireModelWrite("model.animationScene.bakeParameterControllers");
        final java.util.Collection<String> checked = Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS,
                delegate.guid(),
                () -> delegate.bakeParameterControllers(checked));
    }

    @Override
    @Deprecated
    public ParameterControllers.PreviewBakeResult previewBakeParameterControllers() {
        facade.requireModelWrite("model.animationScene.previewBakeParameterControllers");
        return facade.runSemanticWithOutcome(
                CubismOperation.BAKE_PARAMETER_CONTROLLERS, delegate.guid(), delegate::previewBakeParameterControllers);
    }

    @Override
    public boolean hasParameterControllerPreviewCacheForFrame(final int frame) {
        facade.requireModelRead("model.animationScene.hasParameterControllerPreviewCacheForFrame");
        return delegate.hasParameterControllerPreviewCacheForFrame(frame);
    }

    @Override
    public int countParameterControllerPreviewCachedFrames(final int startFrame, final int endFrame) {
        facade.requireModelRead("model.animationScene.countParameterControllerPreviewCachedFrames");
        return delegate.countParameterControllerPreviewCachedFrames(startFrame, endFrame);
    }

    @Override
    public boolean refreshParameterControllerPreviewCache() {
        facade.requireModelWrite("model.animationScene.refreshParameterControllerPreviewCache");
        return facade.runSemanticWithOutcome(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                delegate.guid(),
                delegate::refreshParameterControllerPreviewCache);
    }

    @Override
    public void clearParameterControllerPreviewCache() {
        facade.requireModelWrite("model.animationScene.clearParameterControllerPreviewCache");
        facade.runSemanticConfirmed(
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS,
                delegate.guid(),
                delegate::clearParameterControllerPreviewCache);
    }
}
