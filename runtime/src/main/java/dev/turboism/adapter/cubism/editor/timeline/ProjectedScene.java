package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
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
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

final class ProjectedScene implements AnimationScene {

    final EditorTimelineAccessCore core;
    final EditorAnimationTimelineAccess projector;
    final Object sceneSource;
    final Object fileContent;
    final String name;
    final String guid;
    final Optional<String> tag;
    final Map<Integer, String> markers;
    final int startFrame;
    final int durationFrames;
    final double framesPerSecond;
    final int width;
    final int height;
    final boolean loopMotion;
    final int workspaceStartFrame;
    final int workspaceEndFrame;
    final List<AnimationTrack> tracks;

    ProjectedScene(
            final EditorTimelineAccessCore core,
            final EditorAnimationTimelineAccess projector,
            final Object sceneSource,
            final Object fileContent,
            final String name,
            final String guid,
            final Optional<String> tag,
            final Map<Integer, String> markers,
            final int startFrame,
            final int durationFrames,
            final double framesPerSecond,
            final int width,
            final int height,
            final boolean loopMotion,
            final int workspaceStartFrame,
            final int workspaceEndFrame,
            final List<AnimationTrack> tracks) {
        this.core = core;
        this.projector = projector;
        this.sceneSource = sceneSource;
        this.fileContent = fileContent;
        this.name = name;
        this.guid = guid;
        this.tag = tag;
        this.markers = markers;
        this.startFrame = startFrame;
        this.durationFrames = durationFrames;
        this.framesPerSecond = framesPerSecond;
        this.width = width;
        this.height = height;
        this.loopMotion = loopMotion;
        this.workspaceStartFrame = workspaceStartFrame;
        this.workspaceEndFrame = workspaceEndFrame;
        this.tracks = tracks;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String guid() {
        return guid;
    }

    @Override
    public Optional<String> tag() {
        return tag;
    }

    @Override
    public Map<Integer, String> markers() {
        return markers;
    }

    @Override
    public int startFrame() {
        return startFrame;
    }

    @Override
    public int durationFrames() {
        return durationFrames;
    }

    @Override
    public double framesPerSecond() {
        return framesPerSecond;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public boolean loopMotion() {
        return loopMotion;
    }

    @Override
    public int workspaceStartFrame() {
        return workspaceStartFrame;
    }

    @Override
    public int workspaceEndFrame() {
        return workspaceEndFrame;
    }

    @Override
    public List<AnimationTrack> tracks() {
        return tracks;
    }

    @Override
    public List<AnimationTrack> parameterControllerTracks() {
        return EditorHostThread.dispatch("Cubism animation scene parameter controller tracks read", () -> {
            core.requireCurrent();
            if (!core.parameterControllerReadAuthorized()) {
                return List.of();
            }
            if (core.parameterControllerTimelineAuthorized()
                    && core.handles()
                            .editLifecycle()
                            .paramCtrlTrackProviderClass()
                            .isInstance(sceneSource)) {
                final Object rawTracks = core.handles()
                        .editLifecycle()
                        .paramCtrlTrackProviderAllTracks()
                        .invoke(sceneSource);
                if (rawTracks instanceof List<?> providedTracks) {
                    final List<AnimationTrack> result = new ArrayList<>(providedTracks.size());
                    for (final Object nativeTrack : providedTracks) {
                        if (nativeTrack == null) {
                            continue;
                        }
                        result.add(projector.track(nativeTrack, sceneSource, fileContent, 1));
                    }
                    return List.copyOf(result);
                }
            }
            final List<AnimationTrack> fallback = new ArrayList<>();
            collectProjectedParamCtrlTracks(core, tracks, fallback);
            return List.copyOf(fallback);
        });
    }

    @Override
    public List<ParameterControllers.CalculationOrderEntry> parameterControllerCalculationOrder() {
        return EditorHostThread.dispatch("Cubism animation scene calculation order read", () -> {
            core.requireCurrent();
            if (!core.parameterControllerReadAuthorized()) {
                return List.of();
            }
            return NativeParameterControllerBridge.calculationOrderForScene(core.resolver, sceneSource);
        });
    }

    @Override
    public void setParameterControllerCalculationOrder(final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(order, "order");
        core.requireParameterControllerWriteAuthorization();
        NativeParameterControllerBridge.setCalculationOrderForScene(
                core.resolver,
                core.sceneDocumentGuard(fileContent, sceneSource),
                core.sceneParameterControllerRuntime(fileContent, sceneSource),
                core.identity(),
                sceneSource,
                core.model(),
                order);
    }

    @Override
    public ParameterControllers.PreviewBakeResult previewBakeParameterControllers() {
        core.requireParameterControllerWriteAuthorization();
        return NativeParameterControllerBridge.previewBakeForScene(
                core.resolver,
                core.sceneDocumentGuard(fileContent, sceneSource),
                core.authoringCoordinator(),
                core.sceneParameterControllerRuntime(fileContent, sceneSource),
                core.identity(),
                sceneSource,
                core.model(),
                () -> core.refreshAndMarkSceneDocumentForSource(fileContent, sceneSource));
    }

    private static void collectProjectedParamCtrlTracks(
            final EditorTimelineAccessCore core,
            final List<AnimationTrack> candidates,
            final List<AnimationTrack> out) {
        for (final AnimationTrack candidate : candidates) {
            if (candidate instanceof ProjectedTrack pt
                    && NativeParameterControllerBridge.isParamCtrlSupportedTrack(core.resolver, pt.trackSource)) {
                out.add(pt);
            }
            collectProjectedParamCtrlTracks(core, candidate.children(), out);
        }
    }

    @Override
    public void rename(final String newName) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            renameOnEdt(newName);
            return null;
        });
    }

    private void renameOnEdt(final String newName) {
        Objects.requireNonNull(newName, "name");
        if (newName.isBlank()) {
            throw new IllegalArgumentException("scene name must be non-blank");
        }
        core.requireWriteAuthorization();
        core.requireCurrent();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.writeWithSceneBasicDataUndo(
                sceneDocument,
                sceneSource,
                "Turboism: Rename Animation Scene",
                () -> core.handles().sceneMovie().sceneSourceSetSceneName().invoke(sceneSource, newName),
                () -> newName.equals(
                        core.handles().sceneMovie().sceneSourceSceneName().invoke(sceneSource)));
    }

    @Override
    public int playheadFrame() {
        core.requirePlaybackAuthorization();
        core.requireCurrent();
        final Object time = currentTime(firstSceneInstance());
        return core.intValue(core.handles().sceneMovie().sceneTimeFrame().invoke(time), "Editor animation scene time");
    }

    @Override
    public void seekTo(final int frame) {
        EditorHostThread.dispatch("Cubism animation playback", () -> {
            seekToOnEdt(frame);
            return null;
        });
    }

    private void seekToOnEdt(final int frame) {
        core.requirePlaybackAuthorization();
        core.requireCurrent();
        final List<?> instances = sceneInstances();
        for (Object instance : instances) {
            core.handles().sceneMovie().sceneTimeSetFrame().invoke(currentTime(instance), frame);
        }
        repaint(core.sceneDocument(fileContent, sceneSource));
    }

    @Override
    public boolean current() {
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        final Object currentDoc = core.handles()
                .sceneMovie()
                .animationFileContentCurrentSceneDoc()
                .invoke(fileContent);
        return currentDoc != null
                && core.handles().sceneMovie().sceneDocumentSceneSource().invoke(currentDoc) == sceneSource;
    }

    @Override
    public void activate() {
        EditorHostThread.dispatch("Cubism animation scene activation", () -> {
            activateOnEdt();
            return null;
        });
    }

    private void activateOnEdt() {
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        core.handles().sceneMovie().animationFileContentSetCurrentSceneDoc().invoke(fileContent, sceneDocument);
        final Object animation =
                core.handles().sceneMovie().sceneDocumentAnimation().invoke(sceneDocument);
        core.handles().sceneMovie().animationSetCurrentScene().invoke(animation, sceneSource);
        repaint(sceneDocument);
    }

    @Override
    public AnimationCurveType defaultCurveType() {
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        return core.curveType(
                core.handles().sceneMovie().sceneSourceDefaultCurveType().invoke(sceneSource));
    }

    @Override
    public void setDefaultCurveType(final AnimationCurveType curveType) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            setDefaultCurveTypeOnEdt(curveType);
            return null;
        });
    }

    private void setDefaultCurveTypeOnEdt(final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object curveConstant = core.curveTypeConstant(curveType);
        core.writeWithSceneBasicDataUndo(
                sceneDocument,
                sceneSource,
                "Turboism: Set Default Curve Type",
                () -> core.handles()
                        .sceneMovie()
                        .sceneSourceSetDefaultCurveType()
                        .invoke(sceneSource, curveConstant),
                () -> core.handles().sceneMovie().sceneSourceDefaultCurveType().invoke(sceneSource) == curveConstant);
    }

    @Override
    public AnimationCurveType defaultPartCurveType() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.curveType(core.handles()
                    .sceneMovie()
                    .sceneSourceDefaultPartCurveType()
                    .invoke(sceneSource));
        });
    }

    @Override
    public void setDefaultPartCurveType(final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        editSceneBasicData(
                "Turboism: Set Default Part Curve Type",
                () -> core.handles()
                        .sceneMovie()
                        .sceneSourceSetDefaultPartCurveType()
                        .invoke(sceneSource, core.curveTypeConstant(curveType)),
                () -> core.handles()
                                .sceneMovie()
                                .sceneSourceDefaultPartCurveType()
                                .invoke(sceneSource)
                        == core.curveTypeConstant(curveType));
    }

    @Override
    public boolean lockMarker() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().sceneSourceLockMarker().invoke(sceneSource),
                    "Editor animation scene marker lock");
        });
    }

    @Override
    public void setLockMarker(final boolean lockMarker) {
        editSceneBasicData(
                "Turboism: Set Scene Marker Lock",
                () -> core.handles().sceneMovie().sceneSourceSetLockMarker().invoke(sceneSource, lockMarker),
                () -> core.flag(
                                core.handles()
                                        .sceneMovie()
                                        .sceneSourceLockMarker()
                                        .invoke(sceneSource),
                                "Editor animation scene marker lock")
                        == lockMarker);
    }

    @Override
    public boolean freezeMode() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().sceneSourceFreezeMode().invoke(sceneSource),
                    "Editor animation scene freeze mode");
        });
    }

    @Override
    public void setFreezeMode(final boolean freezeMode) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final boolean previous = core.flag(
                    core.handles().sceneMovie().sceneSourceFreezeMode().invoke(sceneSource),
                    "Editor animation scene freeze mode");
            core.writeWithLambdaUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Freeze Mode",
                    () -> core.handles().sceneMovie().sceneSourceSetFreezeMode().invoke(sceneSource, previous),
                    () -> core.handles().sceneMovie().sceneSourceSetFreezeMode().invoke(sceneSource, freezeMode),
                    () -> core.handles().sceneMovie().sceneSourceSetFreezeMode().invoke(sceneSource, freezeMode),
                    () -> core.flag(
                                    core.handles()
                                            .sceneMovie()
                                            .sceneSourceFreezeMode()
                                            .invoke(sceneSource),
                                    "Editor animation scene freeze mode")
                            == freezeMode);
            return null;
        });
    }

    @Override
    public int freezePos() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.intValue(
                    core.handles().sceneMovie().sceneSourceFreezePos().invoke(sceneSource),
                    "Editor animation scene freeze position");
        });
    }

    @Override
    public void setFreezePos(final int freezePos) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final int previous = core.intValue(
                    core.handles().sceneMovie().sceneSourceFreezePos().invoke(sceneSource),
                    "Editor animation scene freeze position");
            core.writeWithLambdaUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Freeze Position",
                    () -> core.handles().sceneMovie().sceneSourceSetFreezePos().invoke(sceneSource, previous),
                    () -> core.handles().sceneMovie().sceneSourceSetFreezePos().invoke(sceneSource, freezePos),
                    () -> core.handles().sceneMovie().sceneSourceSetFreezePos().invoke(sceneSource, freezePos),
                    () -> core.intValue(
                                    core.handles()
                                            .sceneMovie()
                                            .sceneSourceFreezePos()
                                            .invoke(sceneSource),
                                    "Editor animation scene freeze position")
                            == freezePos);
            return null;
        });
    }

    @Override
    public boolean fixAspect() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().sceneSourceFixAspect().invoke(sceneSource),
                    "Editor animation scene fix aspect");
        });
    }

    @Override
    public void setFixAspect(final boolean fixAspect) {
        editSceneBasicData(
                "Turboism: Set Scene Fix Aspect",
                () -> core.handles().sceneMovie().sceneSourceSetFixAspect().invoke(sceneSource, fixAspect),
                () -> core.flag(
                                core.handles()
                                        .sceneMovie()
                                        .sceneSourceFixAspect()
                                        .invoke(sceneSource),
                                "Editor animation scene fix aspect")
                        == fixAspect);
    }

    @Override
    public boolean exportMotionFile() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().sceneSourceExportMotionFile().invoke(sceneSource),
                    "Editor animation scene export motion file");
        });
    }

    @Override
    public void setExportMotionFile(final boolean exportMotionFile) {
        editSceneBasicData(
                "Turboism: Set Scene Export Motion File",
                () -> core.handles()
                        .sceneMovie()
                        .sceneSourceSetExportMotionFile()
                        .invoke(sceneSource, exportMotionFile),
                () -> core.flag(
                                core.handles()
                                        .sceneMovie()
                                        .sceneSourceExportMotionFile()
                                        .invoke(sceneSource),
                                "Editor animation scene export motion file")
                        == exportMotionFile);
    }

    @Override
    public boolean loopMotionEditAssist() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireLoopMotionEditAssistAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles()
                            .sceneMovie()
                            .sceneSourceLoopMotionEditAssist()
                            .invoke(sceneSource),
                    "Editor animation scene loop motion edit assist");
        });
    }

    @Override
    public void setLoopMotionEditAssist(final boolean loopMotionEditAssist) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireLoopMotionEditAssistAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.writeWithSceneBasicDataUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Loop Motion Edit Assist",
                    () -> core.handles()
                            .sceneMovie()
                            .sceneSourceSetLoopMotionEditAssist()
                            .invoke(sceneSource, loopMotionEditAssist),
                    () -> core.flag(
                                    core.handles()
                                            .sceneMovie()
                                            .sceneSourceLoopMotionEditAssist()
                                            .invoke(sceneSource),
                                    "Editor animation scene loop motion edit assist")
                            == loopMotionEditAssist);
            return null;
        });
    }

    @Override
    public int fadeInMillis() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.intValue(
                    core.handles().sceneMovie().movieInfoFadeInMsec().invoke(movieInfo()),
                    "Editor animation scene fade-in duration");
        });
    }

    @Override
    public void setFadeInMillis(final int fadeInMillis) {
        if (fadeInMillis < 0) {
            throw new IllegalArgumentException("fadeInMillis must be >= 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene Fade-In Duration",
                () -> core.handles().sceneMovie().movieInfoSetFadeInMsec().invoke(movieInfo(), fadeInMillis),
                () -> core.intValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoFadeInMsec()
                                        .invoke(movieInfo()),
                                "Editor animation scene fade-in duration")
                        == fadeInMillis);
    }

    @Override
    public int fadeOutMillis() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.intValue(
                    core.handles().sceneMovie().movieInfoFadeOutMsec().invoke(movieInfo()),
                    "Editor animation scene fade-out duration");
        });
    }

    @Override
    public void setFadeOutMillis(final int fadeOutMillis) {
        if (fadeOutMillis < 0) {
            throw new IllegalArgumentException("fadeOutMillis must be >= 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene Fade-Out Duration",
                () -> core.handles().sceneMovie().movieInfoSetFadeOutMsec().invoke(movieInfo(), fadeOutMillis),
                () -> core.intValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoFadeOutMsec()
                                        .invoke(movieInfo()),
                                "Editor animation scene fade-out duration")
                        == fadeOutMillis);
    }

    @Override
    public boolean bezierRestricted() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().movieInfoBezierRestricted().invoke(movieInfo()),
                    "Editor animation scene Bezier restriction");
        });
    }

    @Override
    public void setBezierRestricted(final boolean bezierRestricted) {
        editSceneBasicData(
                "Turboism: Set Scene Bezier Restriction",
                () -> core.handles().sceneMovie().movieInfoSetBezierRestricted().invoke(movieInfo(), bezierRestricted),
                () -> core.flag(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoBezierRestricted()
                                        .invoke(movieInfo()),
                                "Editor animation scene Bezier restriction")
                        == bezierRestricted);
    }

    @Override
    public Color background() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.colorValue(
                    core.handles().sceneMovie().movieInfoBackground().invoke(movieInfo()),
                    "Editor animation scene background");
        });
    }

    @Override
    public void setBackground(final Color background) {
        EditorTimelineAccessCore.validateUnitColor(background);
        editSceneBasicData(
                "Turboism: Set Scene Background",
                () -> core.handles()
                        .sceneMovie()
                        .movieInfoSetBackground()
                        .invoke(movieInfo(), core.hostColor(background)),
                () -> EditorTimelineAccessCore.sameColor(
                        core.colorValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoBackground()
                                        .invoke(movieInfo()),
                                "Editor animation scene background"),
                        background));
    }

    @Override
    public AnimationFrameIndexType frameIndexType() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.frameIndexType(
                    core.handles().sceneMovie().movieInfoFrameIndexType().invoke(movieInfo()));
        });
    }

    @Override
    public void setFrameIndexType(final AnimationFrameIndexType frameIndexType) {
        Objects.requireNonNull(frameIndexType, "frameIndexType");
        editSceneBasicData(
                "Turboism: Set Scene Frame Index Type",
                () -> core.handles()
                        .sceneMovie()
                        .movieInfoSetFrameIndexType()
                        .invoke(movieInfo(), core.hostFrameIndexType(frameIndexType)),
                () -> core.frameIndexType(core.handles()
                                .sceneMovie()
                                .movieInfoFrameIndexType()
                                .invoke(movieInfo()))
                        == frameIndexType);
    }

    @Override
    public AnimationTargetVersion targetVersion() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.animationTargetVersion(
                    core.handles().sceneMovie().sceneSourceTargetVersion().invoke(sceneSource));
        });
    }

    @Override
    public void setTargetVersion(final AnimationTargetVersion targetVersion) {
        Objects.requireNonNull(targetVersion, "targetVersion");
        editSceneBasicData(
                "Turboism: Set Scene Target Version",
                () -> core.handles()
                        .sceneMovie()
                        .sceneSourceSetTargetVersion()
                        .invoke(sceneSource, core.hostAnimationTargetVersion(targetVersion)),
                () -> core.animationTargetVersion(core.handles()
                                .sceneMovie()
                                .sceneSourceTargetVersion()
                                .invoke(sceneSource))
                        == targetVersion);
    }

    @Override
    public boolean durationLock() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireDurationLockAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().sceneMovie().movieInfoDurationLock().invoke(movieInfo()),
                    "Editor animation scene duration lock");
        });
    }

    @Override
    public void setDurationLock(final boolean durationLock) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireDurationLockAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.writeWithSceneBasicDataUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Duration Lock",
                    () -> core.handles().sceneMovie().movieInfoSetDurationLock().invoke(movieInfo(), durationLock),
                    () -> core.flag(
                                    core.handles()
                                            .sceneMovie()
                                            .movieInfoDurationLock()
                                            .invoke(movieInfo()),
                                    "Editor animation scene duration lock")
                            == durationLock);
            return null;
        });
    }

    @Override
    public void setStartFrame(final int newStartFrame) {
        editSceneBasicData(
                "Turboism: Set Scene Start Frame",
                () -> core.handles().sceneMovie().movieInfoSetStartFrame().invoke(movieInfo(), newStartFrame),
                () -> core.intValue(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoStartFrame()
                                        .invoke(movieInfo()),
                                "Editor animation scene start frame")
                        == newStartFrame);
    }

    @Override
    public void setDurationFrames(final int newDurationFrames) {
        if (newDurationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene Duration",
                () -> core.handles().sceneMovie().movieInfoSetDuration().invoke(movieInfo(), newDurationFrames),
                () -> core.intValue(
                                core.handles().sceneMovie().movieInfoDuration().invoke(movieInfo()),
                                "Editor animation scene duration")
                        == newDurationFrames);
    }

    @Override
    public void setFramesPerSecond(final double newFps) {
        if (!Double.isFinite(newFps) || newFps <= 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene FPS",
                () -> core.handles().sceneMovie().movieInfoSetFps().invoke(movieInfo(), newFps),
                () -> Double.compare(
                                core.doubleValue(
                                        core.handles()
                                                .sceneMovie()
                                                .movieInfoFps()
                                                .invoke(movieInfo()),
                                        "Editor animation scene fps"),
                                newFps)
                        == 0);
    }

    @Override
    public void setWidth(final int newWidth) {
        if (newWidth <= 0) {
            throw new IllegalArgumentException("width must be > 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene Width",
                () -> core.handles().sceneMovie().movieInfoSetWidth().invoke(movieInfo(), newWidth),
                () -> core.intValue(
                                core.handles().sceneMovie().movieInfoWidth().invoke(movieInfo()),
                                "Editor animation scene width")
                        == newWidth);
    }

    @Override
    public void setHeight(final int newHeight) {
        if (newHeight <= 0) {
            throw new IllegalArgumentException("height must be > 0");
        }
        editSceneBasicData(
                "Turboism: Set Scene Height",
                () -> core.handles().sceneMovie().movieInfoSetHeight().invoke(movieInfo(), newHeight),
                () -> core.intValue(
                                core.handles().sceneMovie().movieInfoHeight().invoke(movieInfo()),
                                "Editor animation scene height")
                        == newHeight);
    }

    @Override
    public void setLoopMotion(final boolean newLoopMotion) {
        editSceneBasicData(
                "Turboism: Set Scene Loop Motion",
                () -> core.handles().sceneMovie().movieInfoSetLoopMotion().invoke(movieInfo(), newLoopMotion),
                () -> core.flag(
                                core.handles()
                                        .sceneMovie()
                                        .movieInfoLoopMotion()
                                        .invoke(movieInfo()),
                                "Editor animation scene loop motion")
                        == newLoopMotion);
    }

    @Override
    public void setWorkspaceRange(final int newStartFrame, final int newEndFrame) {
        if (newStartFrame > newEndFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        editSceneBasicData(
                "Turboism: Set Scene Workspace Range",
                () -> {
                    final Object info = movieInfo();
                    core.handles().sceneMovie().movieInfoSetWorkspaceStart().invoke(info, newStartFrame);
                    core.handles().sceneMovie().movieInfoSetWorkspaceEnd().invoke(info, newEndFrame);
                },
                () -> {
                    final Object info = movieInfo();
                    return core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .movieInfoWorkspaceStart()
                                                    .invoke(info),
                                            "Editor animation scene workspace start")
                                    == newStartFrame
                            && core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .movieInfoWorkspaceEnd()
                                                    .invoke(info),
                                            "Editor animation scene workspace end")
                                    == newEndFrame;
                });
    }

    @Override
    public void setTag(final String newTag) {
        final String normalized = (newTag == null || newTag.isBlank()) ? "" : newTag;
        editSceneBasicData(
                "Turboism: Set Scene Tag",
                () -> core.handles().sceneMovie().sceneSourceSetTag().invoke(sceneSource, normalized),
                () -> Objects.equals(
                        normalized,
                        Objects.toString(
                                core.handles().sceneMovie().sceneSourceTag().invoke(sceneSource), "")));
    }

    @Override
    public void setMarker(final int frame, final String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("marker label must be non-blank");
        }
        editSceneBasicData(
                "Turboism: Set Scene Marker",
                () -> {
                    final HashMap<Integer, String> updated = copyMarkers();
                    updated.put(frame, label);
                    core.handles().sceneMovie().sceneSourceSetMarker().invoke(sceneSource, updated);
                },
                () -> label.equals(copyMarkers().get(frame)));
    }

    @Override
    public void removeMarker(final int frame) {
        editSceneBasicData(
                "Turboism: Remove Scene Marker",
                () -> {
                    final HashMap<Integer, String> updated = copyMarkers();
                    updated.remove(frame);
                    core.handles().sceneMovie().sceneSourceSetMarker().invoke(sceneSource, updated);
                },
                () -> !copyMarkers().containsKey(frame));
    }

    @Override
    public AnimationTrack addGroupTrack(final String trackName) {
        return addTrack(AnimationTrackKind.GROUP, trackName);
    }

    @Override
    public AnimationTrack addTrack(final AnimationTrackKind kind, final String trackName) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (trackName == null || trackName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        return EditorHostThread.dispatch("Cubism animation track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object rootTrack = rootTrack();
            final Object created = createTrack(core, sceneSource, kind, trackName, false);
            final int insertIndex = core.list(
                            core.handles().trackCurve().trackGroupChildren().invoke(rootTrack),
                            "Editor animation root track children")
                    .size();
            core.write(
                    sceneDocument,
                    rootTrack,
                    kind == AnimationTrackKind.GROUP ? "Turboism: Add Group Track" : "Turboism: Add Animation Track",
                    () -> core.handles()
                            .trackCurve()
                            .trackGroupAddChild()
                            .invoke(rootTrack, created, insertIndex, Boolean.TRUE),
                    () -> containsTrack(core, rootTrack, created) && verifyTrackDefaultInvariants(core, created, kind));
            return projector.track(created, sceneSource, fileContent, 1);
        });
    }

    @Override
    public AnimationTrack addTrack(
            final AnimationTrackKind kind, final String trackName, final AnimationTrackAssetBinding binding) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (trackName == null || trackName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        Objects.requireNonNull(binding, "binding");
        validateTrackAssetBinding(kind, binding);
        final File resolvedFile = resolveBindingFile(binding);
        return EditorHostThread.dispatch("Cubism animation track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            requireBindableSceneReference(core, fileContent, sceneSource, kind, binding);
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object rootTrack = rootTrack();
            final Object created = createTrack(core, sceneSource, kind, trackName, true);
            final int insertIndex = core.list(
                            core.handles().trackCurve().trackGroupChildren().invoke(rootTrack),
                            "Editor animation root track children")
                    .size();
            core.write(
                    sceneDocument,
                    rootTrack,
                    "Turboism: Add Bound Animation Track",
                    () -> {
                        applyTrackAssetBinding(core, sceneSource, created, kind, binding, resolvedFile, true);
                        core.handles()
                                .trackCurve()
                                .trackGroupAddChild()
                                .invoke(rootTrack, created, insertIndex, Boolean.TRUE);
                    },
                    () -> containsTrack(core, rootTrack, created)
                            && verifyTrackAssetBinding(core, created, kind, binding));
            return projector.track(created, sceneSource, fileContent, 1);
        });
    }

    @Override
    public void removeTrack(final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        EditorHostThread.dispatch("Cubism animation track removal", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object rootTrack = rootTrack();
            final Object target = findTrackByGuid(core, rootTrack, trackGuid);
            if (target == null) {
                throw new IllegalArgumentException("Animation track not found: " + trackGuid);
            }
            final Object parent =
                    core.handles().trackCurve().trackSourceParent().invoke(target);
            final Object ownerGroup = parent != null ? parent : rootTrack;
            core.requireInstance(
                    "cubism.editor-model.track-group.class", ownerGroup, "Editor animation parent track is invalid.");
            core.write(
                    sceneDocument,
                    ownerGroup,
                    "Turboism: Remove Track",
                    () -> core.handles().trackCurve().trackGroupRemoveChild().invoke(ownerGroup, target, Boolean.TRUE),
                    () -> !containsTrack(core, ownerGroup, target));
            return null;
        });
    }

    @Override
    public void reorderTrack(final String trackGuid, final int targetIndex) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        EditorHostThread.dispatch("Cubism animation track reorder", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object rootTrack = rootTrack();
            reorderChildInGroup(core, sceneDocument, rootTrack, trackGuid, targetIndex, "Turboism: Reorder Track");
            return null;
        });
    }

    private void editSceneBasicData(final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.writeWithSceneBasicDataUndo(sceneDocument, sceneSource, label, mutation, verifyApplied);
            return null;
        });
    }

    private Object movieInfo() {
        final Object info = core.handles().sceneMovie().sceneSourceMovieInfo().invoke(sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    Object rootTrack() {
        final Object root = core.handles().sceneMovie().sceneSourceRootTrack().invoke(sceneSource);
        core.requireInstance("cubism.editor-model.track-group.class", root, "Editor animation root track is invalid.");
        return root;
    }

    private HashMap<Integer, String> copyMarkers() {
        final Object raw = core.handles().sceneMovie().sceneSourceMarker().invoke(sceneSource);
        final HashMap<Integer, String> copy = new HashMap<>();
        if (raw instanceof Map<?, ?> existing) {
            for (Map.Entry<?, ?> entry : existing.entrySet()) {
                if (entry.getKey() instanceof Integer k && entry.getValue() instanceof String v) {
                    copy.put(k, v);
                }
            }
        }
        return copy;
    }

    private List<?> sceneInstances() {
        final List<?> instances = core.list(
                core.handles().sceneMovie().sceneSourceSceneInstances().invoke(sceneSource),
                "Editor animation scene instances");
        if (instances.isEmpty()) {
            throw new IllegalStateException("Editor animation scene has no live instance.");
        }
        for (Object instance : instances) {
            core.requireInstance(
                    "cubism.editor-model.scene-instance.class",
                    instance,
                    "Editor animation scene instance is invalid.");
        }
        return instances;
    }

    private Object firstSceneInstance() {
        return sceneInstances().get(0);
    }

    private Object currentTime(final Object instance) {
        final Object time =
                core.handles().sceneMovie().sceneInstanceCurrentTime().invoke(instance);
        if (time == null) {
            throw core.unavailable("Editor animation scene time is invalid.");
        }
        return time;
    }

    /** Repaints the canvas through the document's complete pack. */
    void repaint(final Object sceneDocument) {
        core.handles()
                .editLifecycle()
                .completePackRepaintCanvas()
                .invoke(
                        core.handles()
                                .editLifecycle()
                                .sceneDocumentCompletePack()
                                .invoke(sceneDocument),
                        Boolean.TRUE);
    }

    @Override
    public AnimationTemplate captureTemplate(final String trackGuid, final int startFrame, final int endFrame) {
        return ProjectedSceneTemplateSupport.captureTemplate(this, trackGuid, startFrame, endFrame);
    }

    @Override
    public AnimationTemplateApplyResult applyTemplate(
            final AnimationTemplate template, final String trackGuid, final int startFrame, final boolean replace) {
        return ProjectedSceneTemplateSupport.applyTemplate(this, template, trackGuid, startFrame, replace);
    }

    @Override
    public AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
        return ProjectedSceneTemplateSupport.applyKeyframeBatch(this, operations);
    }

    @Override
    public AnimationSelectionRetimePlan planSelectionRetime(final AnimationSelectionRetimeRequest request) {
        return ProjectedSceneRetimeSupport.planSelectionRetime(this, request);
    }

    @Override
    public AnimationSelectionRetimeResult retimeSelection(final AnimationSelectionRetimeRequest request) {
        return ProjectedSceneRetimeSupport.retimeSelection(this, request);
    }

    @Override
    public AnimationBezierKeyPastePlan planBezierKeyPaste(final AnimationBezierKeyPasteRequest request) {
        return ProjectedScenePasteSupport.planBezierKeyPaste(this, request);
    }

    @Override
    public AnimationBezierKeyPasteResult pasteKeysWithCurves(final AnimationBezierKeyPasteRequest request) {
        return ProjectedScenePasteSupport.pasteKeysWithCurves(this, request);
    }
}
