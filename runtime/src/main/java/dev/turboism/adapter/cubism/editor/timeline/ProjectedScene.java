package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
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
                    && core.resolver.isInstance("cubism.editor-model.param-ctrl-track-provider.class", sceneSource)) {
                final Object rawTracks =
                        core.resolver.invoke("cubism.editor-model.param-ctrl-track-provider.all-tracks", sceneSource);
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
                core.modelGuard(),
                core.physicsAuthoringRuntime(),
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
                core.modelGuard(),
                core.authoringCoordinator(),
                core.physicsAuthoringRuntime(),
                core.identity(),
                sceneSource,
                core.model());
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
                () -> core.resolver.invoke("cubism.editor-model.scene-source.set-scene-name", sceneSource, newName),
                () -> newName.equals(core.resolver.invoke("cubism.editor-model.scene-source.scene-name", sceneSource)));
    }

    @Override
    public int playheadFrame() {
        core.requirePlaybackAuthorization();
        core.requireCurrent();
        final Object time = currentTime(firstSceneInstance());
        return core.intValue(
                core.resolver.invoke("cubism.editor-model.scene-time.frame", time), "Editor animation scene time");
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
            core.resolver.invoke("cubism.editor-model.scene-time.set-frame", currentTime(instance), frame);
        }
        repaint(core.sceneDocument(fileContent, sceneSource));
    }

    @Override
    public boolean current() {
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        final Object currentDoc =
                core.resolver.invoke("cubism.editor-model.animation-file-content.current-scene-doc", fileContent);
        return currentDoc != null
                && core.resolver.invoke("cubism.editor-model.scene-document.scene-source", currentDoc) == sceneSource;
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
        core.resolver.invoke(
                "cubism.editor-model.animation-file-content.set-current-scene-doc", fileContent, sceneDocument);
        final Object animation = core.resolver.invoke("cubism.editor-model.scene-document.animation", sceneDocument);
        core.resolver.invoke("cubism.editor-model.animation.set-current-scene", animation, sceneSource);
        repaint(sceneDocument);
    }

    @Override
    public AnimationCurveType defaultCurveType() {
        core.requireSceneEditAuthorization();
        core.requireCurrent();
        return core.curveType(core.resolver.invoke("cubism.editor-model.scene-source.default-curve-type", sceneSource));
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
                () -> core.resolver.invoke(
                        "cubism.editor-model.scene-source.set-default-curve-type", sceneSource, curveConstant),
                () -> core.resolver.invoke("cubism.editor-model.scene-source.default-curve-type", sceneSource)
                        == curveConstant);
    }

    @Override
    public AnimationCurveType defaultPartCurveType() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.curveType(
                    core.resolver.invoke("cubism.editor-model.scene-source.default-part-curve-type", sceneSource));
        });
    }

    @Override
    public void setDefaultPartCurveType(final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        editSceneBasicData(
                "Turboism: Set Default Part Curve Type",
                () -> core.resolver.invoke(
                        "cubism.editor-model.scene-source.set-default-part-curve-type",
                        sceneSource,
                        core.curveTypeConstant(curveType)),
                () -> core.resolver.invoke("cubism.editor-model.scene-source.default-part-curve-type", sceneSource)
                        == core.curveTypeConstant(curveType));
    }

    @Override
    public boolean lockMarker() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.resolver.invoke("cubism.editor-model.scene-source.lock-marker", sceneSource),
                    "Editor animation scene marker lock");
        });
    }

    @Override
    public void setLockMarker(final boolean lockMarker) {
        editSceneBasicData(
                "Turboism: Set Scene Marker Lock",
                () -> core.resolver.invoke("cubism.editor-model.scene-source.set-lock-marker", sceneSource, lockMarker),
                () -> core.flag(
                                core.resolver.invoke("cubism.editor-model.scene-source.lock-marker", sceneSource),
                                "Editor animation scene marker lock")
                        == lockMarker);
    }

    @Override
    public boolean freezeMode() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-mode", sceneSource),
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
                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-mode", sceneSource),
                    "Editor animation scene freeze mode");
            core.writeWithLambdaUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Freeze Mode",
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-mode", sceneSource, previous),
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-mode", sceneSource, freezeMode),
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-mode", sceneSource, freezeMode),
                    () -> core.flag(
                                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-mode", sceneSource),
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
                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-pos", sceneSource),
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
                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-pos", sceneSource),
                    "Editor animation scene freeze position");
            core.writeWithLambdaUndo(
                    sceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Freeze Position",
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-pos", sceneSource, previous),
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-pos", sceneSource, freezePos),
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-freeze-pos", sceneSource, freezePos),
                    () -> core.intValue(
                                    core.resolver.invoke("cubism.editor-model.scene-source.freeze-pos", sceneSource),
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
                    core.resolver.invoke("cubism.editor-model.scene-source.fix-aspect", sceneSource),
                    "Editor animation scene fix aspect");
        });
    }

    @Override
    public void setFixAspect(final boolean fixAspect) {
        editSceneBasicData(
                "Turboism: Set Scene Fix Aspect",
                () -> core.resolver.invoke("cubism.editor-model.scene-source.set-fix-aspect", sceneSource, fixAspect),
                () -> core.flag(
                                core.resolver.invoke("cubism.editor-model.scene-source.fix-aspect", sceneSource),
                                "Editor animation scene fix aspect")
                        == fixAspect);
    }

    @Override
    public boolean exportMotionFile() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.resolver.invoke("cubism.editor-model.scene-source.export-motion-file", sceneSource),
                    "Editor animation scene export motion file");
        });
    }

    @Override
    public void setExportMotionFile(final boolean exportMotionFile) {
        editSceneBasicData(
                "Turboism: Set Scene Export Motion File",
                () -> core.resolver.invoke(
                        "cubism.editor-model.scene-source.set-export-motion-file", sceneSource, exportMotionFile),
                () -> core.flag(
                                core.resolver.invoke(
                                        "cubism.editor-model.scene-source.export-motion-file", sceneSource),
                                "Editor animation scene export motion file")
                        == exportMotionFile);
    }

    @Override
    public boolean loopMotionEditAssist() {
        return EditorHostThread.dispatch("Cubism animation scene read", () -> {
            core.requireLoopMotionEditAssistAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.resolver.invoke("cubism.editor-model.scene-source.loop-motion-edit-assist", sceneSource),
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
                    () -> core.resolver.invoke(
                            "cubism.editor-model.scene-source.set-loop-motion-edit-assist",
                            sceneSource,
                            loopMotionEditAssist),
                    () -> core.flag(
                                    core.resolver.invoke(
                                            "cubism.editor-model.scene-source.loop-motion-edit-assist", sceneSource),
                                    "Editor animation scene loop motion edit assist")
                            == loopMotionEditAssist);
            return null;
        });
    }

    @Override
    public void setStartFrame(final int newStartFrame) {
        editSceneBasicData(
                "Turboism: Set Scene Start Frame",
                () -> core.resolver.invoke(
                        "cubism.editor-model.movie-info.set-start-frame", movieInfo(), newStartFrame),
                () -> core.intValue(
                                core.resolver.invoke("cubism.editor-model.movie-info.start-frame", movieInfo()),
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
                () -> core.resolver.invoke(
                        "cubism.editor-model.movie-info.set-duration", movieInfo(), newDurationFrames),
                () -> core.intValue(
                                core.resolver.invoke("cubism.editor-model.movie-info.duration", movieInfo()),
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
                () -> core.resolver.invoke("cubism.editor-model.movie-info.set-fps", movieInfo(), newFps),
                () -> Double.compare(
                                core.doubleValue(
                                        core.resolver.invoke("cubism.editor-model.movie-info.fps", movieInfo()),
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
                () -> core.resolver.invoke("cubism.editor-model.movie-info.set-width", movieInfo(), newWidth),
                () -> core.intValue(
                                core.resolver.invoke("cubism.editor-model.movie-info.width", movieInfo()),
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
                () -> core.resolver.invoke("cubism.editor-model.movie-info.set-height", movieInfo(), newHeight),
                () -> core.intValue(
                                core.resolver.invoke("cubism.editor-model.movie-info.height", movieInfo()),
                                "Editor animation scene height")
                        == newHeight);
    }

    @Override
    public void setLoopMotion(final boolean newLoopMotion) {
        editSceneBasicData(
                "Turboism: Set Scene Loop Motion",
                () -> core.resolver.invoke(
                        "cubism.editor-model.movie-info.set-loop-motion", movieInfo(), newLoopMotion),
                () -> core.flag(
                                core.resolver.invoke("cubism.editor-model.movie-info.loop-motion", movieInfo()),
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
                    core.resolver.invoke("cubism.editor-model.movie-info.set-workspace-start", info, newStartFrame);
                    core.resolver.invoke("cubism.editor-model.movie-info.set-workspace-end", info, newEndFrame);
                },
                () -> {
                    final Object info = movieInfo();
                    return core.intValue(
                                            core.resolver.invoke(
                                                    "cubism.editor-model.movie-info.workspace-start", info),
                                            "Editor animation scene workspace start")
                                    == newStartFrame
                            && core.intValue(
                                            core.resolver.invoke("cubism.editor-model.movie-info.workspace-end", info),
                                            "Editor animation scene workspace end")
                                    == newEndFrame;
                });
    }

    @Override
    public void setTag(final String newTag) {
        final String normalized = (newTag == null || newTag.isBlank()) ? "" : newTag;
        editSceneBasicData(
                "Turboism: Set Scene Tag",
                () -> core.resolver.invoke("cubism.editor-model.scene-source.set-tag", sceneSource, normalized),
                () -> Objects.equals(
                        normalized,
                        Objects.toString(
                                core.resolver.invoke("cubism.editor-model.scene-source.tag", sceneSource), "")));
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
                    core.resolver.invoke("cubism.editor-model.scene-source.set-marker", sceneSource, updated);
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
                    core.resolver.invoke("cubism.editor-model.scene-source.set-marker", sceneSource, updated);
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
                            core.resolver.invoke("cubism.editor-model.track-group.children", rootTrack),
                            "Editor animation root track children")
                    .size();
            core.write(
                    sceneDocument,
                    rootTrack,
                    kind == AnimationTrackKind.GROUP ? "Turboism: Add Group Track" : "Turboism: Add Animation Track",
                    () -> core.resolver.invoke(
                            "cubism.editor-model.track-group.add-child", rootTrack, created, insertIndex, Boolean.TRUE),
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
                            core.resolver.invoke("cubism.editor-model.track-group.children", rootTrack),
                            "Editor animation root track children")
                    .size();
            core.write(
                    sceneDocument,
                    rootTrack,
                    "Turboism: Add Bound Animation Track",
                    () -> {
                        applyTrackAssetBinding(core, sceneSource, created, kind, binding, resolvedFile, true);
                        core.resolver.invoke(
                                "cubism.editor-model.track-group.add-child",
                                rootTrack,
                                created,
                                insertIndex,
                                Boolean.TRUE);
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
            final Object parent = core.resolver.invoke("cubism.editor-model.track-source.parent", target);
            final Object ownerGroup = parent != null ? parent : rootTrack;
            core.requireInstance(
                    "cubism.editor-model.track-group.class", ownerGroup, "Editor animation parent track is invalid.");
            core.write(
                    sceneDocument,
                    ownerGroup,
                    "Turboism: Remove Track",
                    () -> core.resolver.invoke(
                            "cubism.editor-model.track-group.remove-child", ownerGroup, target, Boolean.TRUE),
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
        final Object info = core.resolver.invoke("cubism.editor-model.scene-source.movie-info", sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    Object rootTrack() {
        final Object root = core.resolver.invoke("cubism.editor-model.scene-source.root-track", sceneSource);
        core.requireInstance("cubism.editor-model.track-group.class", root, "Editor animation root track is invalid.");
        return root;
    }

    private HashMap<Integer, String> copyMarkers() {
        final Object raw = core.resolver.invoke("cubism.editor-model.scene-source.marker", sceneSource);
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
                core.resolver.invoke("cubism.editor-model.scene-source.scene-instances", sceneSource),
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
        final Object time = core.resolver.invoke("cubism.editor-model.scene-instance.current-time", instance);
        if (time == null) {
            throw core.unavailable("Editor animation scene time is invalid.");
        }
        return time;
    }

    /** Repaints the canvas through the document's complete pack. */
    void repaint(final Object sceneDocument) {
        core.resolver.invoke(
                "cubism.editor-model.complete-pack.repaint-canvas",
                core.resolver.invoke("cubism.editor-model.scene-document.complete-pack", sceneDocument),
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
}
