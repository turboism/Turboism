package dev.turboism.adapter.host;

import dev.turboism.adapter.host.animation.SessionAnimationLease;
import dev.turboism.adapter.host.animation.SessionAnimationTrack;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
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
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

final class SessionAnimationDocument
        implements AnimationDocument, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final AnimationDocument delegate;

    SessionAnimationDocument(
            final DynamicCubismModelAccess host, final long generation, final AnimationDocument delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public String animationName() {
        return host.guarded(generation, delegate::animationName);
    }

    @Override
    public int sceneCount() {
        return host.guarded(generation, delegate::sceneCount);
    }

    @Override
    public Optional<String> currentSceneName() {
        return host.guarded(generation, delegate::currentSceneName);
    }

    @Override
    public List<String> sceneNames() {
        return host.guarded(generation, delegate::sceneNames);
    }

    @Override
    public List<AnimationScene> scenes() {
        return host.guarded(generation, delegate::scenes).stream()
                .map(scene -> (AnimationScene) new SessionAnimationScene(host, generation, scene))
                .toList();
    }

    @Override
    public AnimationTargetVersion targetVersion() {
        return host.guarded(generation, delegate::targetVersion);
    }

    @Override
    public void setTargetVersion(final AnimationTargetVersion targetVersion) {
        host.guardedVoid(generation, () -> delegate.setTargetVersion(targetVersion));
    }

    @Override
    public boolean smoothCurveLegacyMode() {
        return host.guarded(generation, delegate::smoothCurveLegacyMode);
    }

    @Override
    public void setSmoothCurveLegacyMode(final boolean smoothCurveLegacyMode) {
        host.guardedVoid(generation, () -> delegate.setSmoothCurveLegacyMode(smoothCurveLegacyMode));
    }

    @Override
    public AnimationScene createScene(final String name) {
        return new SessionAnimationScene(host, generation, host.guarded(generation, () -> delegate.createScene(name)));
    }

    @Override
    public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
        return new SessionAnimationScene(
                host, generation, host.guarded(generation, () -> delegate.duplicateScene(sceneGuid, newName)));
    }

    @Override
    public void reorderScene(final String sceneGuid, final int targetIndex) {
        host.guardedVoid(generation, () -> delegate.reorderScene(sceneGuid, targetIndex));
    }

    @Override
    public void deleteScene(final String sceneGuid) {
        host.guardedVoid(generation, () -> delegate.deleteScene(sceneGuid));
    }

    @Override
    public AnimationResourceTree resources() {
        return host.guarded(generation, delegate::resources);
    }

    @Override
    public AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
        return host.guarded(generation, () -> delegate.renameResource(resourceGuid, newName));
    }

    @Override
    public AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
        return host.guarded(generation, () -> delegate.relinkResource(resourceGuid, file));
    }

    @Override
    public AnimationResourceGroup createResourceGroup(
            final String parentGroupGuid, final String name, final int index) {
        return host.guarded(generation, () -> delegate.createResourceGroup(parentGroupGuid, name, index));
    }

    @Override
    public AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
        return host.guarded(generation, () -> delegate.renameResourceGroup(groupGuid, newName));
    }

    @Override
    public void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
        host.guardedVoid(generation, () -> delegate.moveResourceEntry(entryGuid, targetGroupGuid, index));
    }

    @Override
    public void removeResourceGroup(final String groupGuid) {
        host.guardedVoid(generation, () -> delegate.removeResourceGroup(groupGuid));
    }
}

final class SessionAnimationScene implements AnimationScene, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    private final long generation;
    private final AnimationScene delegate;

    SessionAnimationScene(final DynamicCubismModelAccess host, final long generation, final AnimationScene delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public String name() {
        return host.guarded(generation, delegate::name);
    }

    @Override
    public String guid() {
        return host.guarded(generation, delegate::guid);
    }

    @Override
    public Optional<String> tag() {
        return host.guarded(generation, delegate::tag);
    }

    @Override
    public Map<Integer, String> markers() {
        return host.guarded(generation, delegate::markers);
    }

    @Override
    public int startFrame() {
        return host.guarded(generation, delegate::startFrame);
    }

    @Override
    public int durationFrames() {
        return host.guarded(generation, delegate::durationFrames);
    }

    @Override
    public double framesPerSecond() {
        return host.guarded(generation, delegate::framesPerSecond);
    }

    @Override
    public int width() {
        return host.guarded(generation, delegate::width);
    }

    @Override
    public int height() {
        return host.guarded(generation, delegate::height);
    }

    @Override
    public boolean loopMotion() {
        return host.guarded(generation, delegate::loopMotion);
    }

    @Override
    public int workspaceStartFrame() {
        return host.guarded(generation, delegate::workspaceStartFrame);
    }

    @Override
    public int workspaceEndFrame() {
        return host.guarded(generation, delegate::workspaceEndFrame);
    }

    @Override
    public List<AnimationTrack> tracks() {
        final SessionAnimationLease lease = lease();
        return host.guarded(generation, delegate::tracks).stream()
                .map(track -> (AnimationTrack) new SessionAnimationTrack(lease, track))
                .toList();
    }

    @Override
    public int playheadFrame() {
        return host.guarded(generation, delegate::playheadFrame);
    }

    @Override
    public void seekTo(final int frame) {
        host.guardedVoid(generation, () -> delegate.seekTo(frame));
    }

    @Override
    public boolean current() {
        return host.guarded(generation, delegate::current);
    }

    @Override
    public void activate() {
        host.guardedVoid(generation, delegate::activate);
    }

    @Override
    public AnimationCurveType defaultCurveType() {
        return host.guarded(generation, delegate::defaultCurveType);
    }

    @Override
    public void setDefaultCurveType(final AnimationCurveType curveType) {
        host.guardedVoid(generation, () -> delegate.setDefaultCurveType(curveType));
    }

    @Override
    public AnimationCurveType defaultPartCurveType() {
        return host.guarded(generation, delegate::defaultPartCurveType);
    }

    @Override
    public void setDefaultPartCurveType(final AnimationCurveType curveType) {
        host.guardedVoid(generation, () -> delegate.setDefaultPartCurveType(curveType));
    }

    @Override
    public boolean lockMarker() {
        return host.guarded(generation, delegate::lockMarker);
    }

    @Override
    public void setLockMarker(final boolean lockMarker) {
        host.guardedVoid(generation, () -> delegate.setLockMarker(lockMarker));
    }

    @Override
    public boolean freezeMode() {
        return host.guarded(generation, delegate::freezeMode);
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        host.guardedVoid(generation, () -> delegate.setFreezeMode(freezeMode));
    }

    @Override
    public int freezePos() {
        return host.guarded(generation, delegate::freezePos);
    }

    @Override
    public void setFreezePos(final int freezePos) {
        host.guardedVoid(generation, () -> delegate.setFreezePos(freezePos));
    }

    @Override
    public boolean fixAspect() {
        return host.guarded(generation, delegate::fixAspect);
    }

    @Override
    public void setFixAspect(final boolean fixAspect) {
        host.guardedVoid(generation, () -> delegate.setFixAspect(fixAspect));
    }

    @Override
    public boolean exportMotionFile() {
        return host.guarded(generation, delegate::exportMotionFile);
    }

    @Override
    public void setExportMotionFile(final boolean exportMotionFile) {
        host.guardedVoid(generation, () -> delegate.setExportMotionFile(exportMotionFile));
    }

    @Override
    public boolean loopMotionEditAssist() {
        return host.guarded(generation, delegate::loopMotionEditAssist);
    }

    @Override
    public void setLoopMotionEditAssist(final boolean loopMotionEditAssist) {
        host.guardedVoid(generation, () -> delegate.setLoopMotionEditAssist(loopMotionEditAssist));
    }

    @Override
    public int fadeInMillis() {
        return host.guarded(generation, delegate::fadeInMillis);
    }

    @Override
    public void setFadeInMillis(final int fadeInMillis) {
        host.guardedVoid(generation, () -> delegate.setFadeInMillis(fadeInMillis));
    }

    @Override
    public int fadeOutMillis() {
        return host.guarded(generation, delegate::fadeOutMillis);
    }

    @Override
    public void setFadeOutMillis(final int fadeOutMillis) {
        host.guardedVoid(generation, () -> delegate.setFadeOutMillis(fadeOutMillis));
    }

    @Override
    public boolean bezierRestricted() {
        return host.guarded(generation, delegate::bezierRestricted);
    }

    @Override
    public void setBezierRestricted(final boolean bezierRestricted) {
        host.guardedVoid(generation, () -> delegate.setBezierRestricted(bezierRestricted));
    }

    @Override
    public Color background() {
        return host.guarded(generation, delegate::background);
    }

    @Override
    public void setBackground(final Color background) {
        host.guardedVoid(generation, () -> delegate.setBackground(background));
    }

    @Override
    public AnimationFrameIndexType frameIndexType() {
        return host.guarded(generation, delegate::frameIndexType);
    }

    @Override
    public void setFrameIndexType(final AnimationFrameIndexType frameIndexType) {
        host.guardedVoid(generation, () -> delegate.setFrameIndexType(frameIndexType));
    }

    @Override
    public AnimationTargetVersion targetVersion() {
        return host.guarded(generation, delegate::targetVersion);
    }

    @Override
    public void setTargetVersion(final AnimationTargetVersion targetVersion) {
        host.guardedVoid(generation, () -> delegate.setTargetVersion(targetVersion));
    }

    @Override
    public boolean durationLock() {
        return host.guarded(generation, delegate::durationLock);
    }

    @Override
    public void setDurationLock(final boolean durationLock) {
        host.guardedVoid(generation, () -> delegate.setDurationLock(durationLock));
    }

    @Override
    public void rename(final String name) {
        host.guardedVoid(generation, () -> delegate.rename(name));
    }

    @Override
    public void setStartFrame(final int startFrame) {
        host.guardedVoid(generation, () -> delegate.setStartFrame(startFrame));
    }

    @Override
    public void setDurationFrames(final int durationFrames) {
        host.guardedVoid(generation, () -> delegate.setDurationFrames(durationFrames));
    }

    @Override
    public void setFramesPerSecond(final double framesPerSecond) {
        host.guardedVoid(generation, () -> delegate.setFramesPerSecond(framesPerSecond));
    }

    @Override
    public void setWidth(final int width) {
        host.guardedVoid(generation, () -> delegate.setWidth(width));
    }

    @Override
    public void setHeight(final int height) {
        host.guardedVoid(generation, () -> delegate.setHeight(height));
    }

    @Override
    public void setLoopMotion(final boolean loopMotion) {
        host.guardedVoid(generation, () -> delegate.setLoopMotion(loopMotion));
    }

    @Override
    public void setWorkspaceRange(final int startFrame, final int endFrame) {
        host.guardedVoid(generation, () -> delegate.setWorkspaceRange(startFrame, endFrame));
    }

    @Override
    public void setTag(final String tag) {
        host.guardedVoid(generation, () -> delegate.setTag(tag));
    }

    @Override
    public void setMarker(final int frame, final String label) {
        host.guardedVoid(generation, () -> delegate.setMarker(frame, label));
    }

    @Override
    public void removeMarker(final int frame) {
        host.guardedVoid(generation, () -> delegate.removeMarker(frame));
    }

    @Override
    public AnimationTrack addGroupTrack(final String name) {
        return new SessionAnimationTrack(lease(), host.guarded(generation, () -> delegate.addGroupTrack(name)));
    }

    @Override
    public AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
        return new SessionAnimationTrack(lease(), host.guarded(generation, () -> delegate.addTrack(kind, name)));
    }

    @Override
    public AnimationTrack addTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        return new SessionAnimationTrack(
                lease(), host.guarded(generation, () -> delegate.addTrack(kind, name, assetBinding)));
    }

    @Override
    public void removeTrack(final String trackGuid) {
        host.guardedVoid(generation, () -> delegate.removeTrack(trackGuid));
    }

    @Override
    public void reorderTrack(final String trackGuid, final int targetIndex) {
        host.guardedVoid(generation, () -> delegate.reorderTrack(trackGuid, targetIndex));
    }

    @Override
    public AnimationTemplate captureTemplate(final String trackGuid, final int startFrame, final int endFrame) {
        return host.guarded(generation, () -> delegate.captureTemplate(trackGuid, startFrame, endFrame));
    }

    @Override
    public AnimationTemplateApplyResult applyTemplate(
            final AnimationTemplate template,
            final String targetTrackGuid,
            final int targetStartFrame,
            final boolean replaceExisting) {
        return host.guarded(
                generation, () -> delegate.applyTemplate(template, targetTrackGuid, targetStartFrame, replaceExisting));
    }

    @Override
    public AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
        return host.guarded(generation, () -> delegate.applyKeyframeBatch(operations));
    }

    @Override
    public AnimationSelectionRetimePlan planSelectionRetime(final AnimationSelectionRetimeRequest request) {
        return host.guarded(generation, () -> delegate.planSelectionRetime(request));
    }

    @Override
    public AnimationSelectionRetimeResult retimeSelection(final AnimationSelectionRetimeRequest request) {
        return host.guarded(generation, () -> delegate.retimeSelection(request));
    }

    @Override
    public AnimationBezierKeyPastePlan planBezierKeyPaste(final AnimationBezierKeyPasteRequest request) {
        return host.guarded(generation, () -> delegate.planBezierKeyPaste(request));
    }

    @Override
    public AnimationBezierKeyPasteResult pasteKeysWithCurves(final AnimationBezierKeyPasteRequest request) {
        return host.guarded(generation, () -> delegate.pasteKeysWithCurves(request));
    }

    @Override
    public AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        return host.guarded(generation, () -> delegate.planCyclicPhaseOffset(request));
    }

    @Override
    public AnimationCyclicPhaseOffsetResult applyCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        return host.guarded(generation, () -> delegate.applyCyclicPhaseOffset(request));
    }

    @Override
    public List<AnimationTrack> parameterControllerTracks() {
        final SessionAnimationLease lease = lease();
        return host.guarded(generation, delegate::parameterControllerTracks).stream()
                .map(track -> (AnimationTrack) new SessionAnimationTrack(lease, track))
                .toList();
    }

    @Override
    public List<ParameterControllers.CalculationOrderEntry> parameterControllerCalculationOrder() {
        return host.guarded(generation, delegate::parameterControllerCalculationOrder);
    }

    @Override
    public void setParameterControllerCalculationOrder(final List<ParameterControllers.CalculationOrderUpdate> order) {
        host.guardedVoid(generation, () -> delegate.setParameterControllerCalculationOrder(order));
    }

    @Override
    public ParameterControllers.PreviewBakeResult bakeParameterControllers() {
        return host.guarded(generation, delegate::bakeParameterControllers);
    }

    @Override
    public ParameterControllers.PreviewBakeResult bakeParameterControllers(
            final java.util.Collection<String> headControllerGuids) {
        Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        return host.guarded(generation, () -> delegate.bakeParameterControllers(headControllerGuids));
    }

    @Override
    @SuppressWarnings("deprecation")
    public ParameterControllers.PreviewBakeResult previewBakeParameterControllers() {
        return host.guarded(generation, delegate::previewBakeParameterControllers);
    }

    @Override
    public boolean hasParameterControllerPreviewCacheForFrame(final int frame) {
        return host.guarded(generation, () -> delegate.hasParameterControllerPreviewCacheForFrame(frame));
    }

    @Override
    public int countParameterControllerPreviewCachedFrames(final int startFrame, final int endFrame) {
        return host.guarded(
                generation, () -> delegate.countParameterControllerPreviewCachedFrames(startFrame, endFrame));
    }

    @Override
    public boolean refreshParameterControllerPreviewCache() {
        return host.guarded(generation, delegate::refreshParameterControllerPreviewCache);
    }

    @Override
    public void clearParameterControllerPreviewCache() {
        host.guardedVoid(generation, delegate::clearParameterControllerPreviewCache);
    }

    private SessionAnimationLease lease() {
        return new HostAnimationLease(host, generation);
    }

    static SessionAnimationLease leaseFor(final DynamicCubismModelAccess host, final long generation) {
        return new HostAnimationLease(host, generation);
    }

    private static final class HostAnimationLease implements SessionAnimationLease {
        private final DynamicCubismModelAccess host;
        private final long generation;

        private HostAnimationLease(final DynamicCubismModelAccess host, final long generation) {
            this.host = Objects.requireNonNull(host, "host");
            this.generation = generation;
        }

        @Override
        public <T> T guarded(final Supplier<T> action) {
            return host.guarded(generation, action);
        }

        @Override
        public void guardedVoid(final Runnable action) {
            host.guardedVoid(generation, action);
        }

        @Override
        public boolean matches(final SessionAnimationLease other) {
            return other instanceof HostAnimationLease that
                    && this.host == that.host
                    && this.generation == that.generation;
        }

        @Override
        public IllegalStateException staleFailure() {
            return DynamicCubismModelAccess.staleFailure();
        }

        @Override
        public ParameterControllers wrapParameterControllers(final ParameterControllers controllers) {
            return new SessionParameterControllers(host, generation, controllers);
        }
    }
}
