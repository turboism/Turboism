package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.EditorTrackAssetGrantBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierHandlePair;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormEditEffect;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPatch;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationIntervalCapabilities;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTemplate;
import dev.turboism.sdk.cubism.model.AnimationTemplateApplyResult;
import dev.turboism.sdk.cubism.model.AnimationTemplateRow;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.awt.Font;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * Read/write projections over one Editor animation timeline: the scene and track snapshot views
 * plus the keyframe-carrying attribute view the SDK authoring API talks to.
 *
 * <p>Every projection holds the values the verified host returned when the timeline was read, so
 * the SDK can reason about a stable snapshot; each write re-resolves the live instance through
 * {@link EditorTimelineAccessCore} and fails closed when the handle went stale instead of writing
 * into the wrong scene.</p>
 */
final class EditorTimelineProjections {

    private EditorTimelineProjections() {}

    static HandleData handleData(final EditorTimelineAccessCore core, final Object controlPoint) {
        if (controlPoint == null) {
            return null;
        }
        core.requireInstance(
                "cubism.editor-model.bezier-ctrl-point.class",
                controlPoint,
                "Editor animation bezier control point is invalid.");
        return new HandleData(
                core.floatValue(
                        core.handles().bezierCtrlPointPos().invoke(controlPoint),
                        "Editor animation bezier handle frame"),
                core.doubleValue(
                        core.handles().bezierCtrlPointValue().invoke(controlPoint),
                        "Editor animation bezier handle value"),
                core.flag(
                        core.handles().bezierCtrlPointCorner().invoke(controlPoint),
                        "Editor animation bezier handle corner flag"));
    }

    static Optional<AnimationBezierHandle> bezierHandle(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        final HandleData handle = handleData(core, controlPoint);
        return handle == null
                ? Optional.empty()
                : Optional.of(new AnimationBezierHandle(handle.frame(), handle.value(), handle.corner()));
    }

    static final class ProjectedScene implements AnimationScene {

        private final EditorTimelineAccessCore core;
        private final EditorAnimationTimelineAccess projector;
        private final Object sceneSource;
        private final Object fileContent;
        private final String name;
        private final String guid;
        private final Optional<String> tag;
        private final Map<Integer, String> markers;
        private final int startFrame;
        private final int durationFrames;
        private final double framesPerSecond;
        private final int width;
        private final int height;
        private final boolean loopMotion;
        private final int workspaceStartFrame;
        private final int workspaceEndFrame;
        private final List<AnimationTrack> tracks;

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
                final EditorTimelineCallSites handles = core.handles();
                if (core.parameterControllerTimelineAuthorized()
                        && handles.paramCtrlTrackProviderClass().isInstance(sceneSource)) {
                    final Object rawTracks =
                            handles.paramCtrlTrackProviderAllTracks().invoke(sceneSource);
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
        public void setParameterControllerCalculationOrder(
                final List<ParameterControllers.CalculationOrderUpdate> order) {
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
                    () -> core.handles().sceneSourceSetSceneName().invoke(sceneSource, newName),
                    () -> newName.equals(core.handles().sceneSourceSceneName().invoke(sceneSource)));
        }

        @Override
        public int playheadFrame() {
            core.requirePlaybackAuthorization();
            core.requireCurrent();
            final Object time = currentTime(firstSceneInstance());
            return core.intValue(core.handles().sceneTimeFrame().invoke(time), "Editor animation scene time");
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
                core.handles().sceneTimeSetFrame().invoke(currentTime(instance), frame);
            }
            repaint(core.sceneDocument(fileContent, sceneSource));
        }

        @Override
        public boolean current() {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object currentDoc =
                    core.handles().animationFileContentCurrentSceneDoc().invoke(fileContent);
            return currentDoc != null
                    && core.handles().sceneDocumentSceneSource().invoke(currentDoc) == sceneSource;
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
            core.handles().animationFileContentSetCurrentSceneDoc().invoke(fileContent, sceneDocument);
            final Object animation = core.handles().sceneDocumentAnimation().invoke(sceneDocument);
            core.handles().animationSetCurrentScene().invoke(animation, sceneSource);
            repaint(sceneDocument);
        }

        @Override
        public AnimationCurveType defaultCurveType() {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.curveType(core.handles().sceneSourceDefaultCurveType().invoke(sceneSource));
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
                    () -> core.handles().sceneSourceSetDefaultCurveType().invoke(sceneSource, curveConstant),
                    () -> core.handles().sceneSourceDefaultCurveType().invoke(sceneSource) == curveConstant);
        }

        @Override
        public AnimationCurveType defaultPartCurveType() {
            return EditorHostThread.dispatch("Cubism animation scene read", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                return core.curveType(
                        core.handles().sceneSourceDefaultPartCurveType().invoke(sceneSource));
            });
        }

        @Override
        public void setDefaultPartCurveType(final AnimationCurveType curveType) {
            Objects.requireNonNull(curveType, "curveType");
            editSceneBasicData(
                    "Turboism: Set Default Part Curve Type",
                    () -> core.handles()
                            .sceneSourceSetDefaultPartCurveType()
                            .invoke(sceneSource, core.curveTypeConstant(curveType)),
                    () -> core.handles().sceneSourceDefaultPartCurveType().invoke(sceneSource)
                            == core.curveTypeConstant(curveType));
        }

        @Override
        public boolean lockMarker() {
            return EditorHostThread.dispatch("Cubism animation scene read", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                return core.flag(
                        core.handles().sceneSourceLockMarker().invoke(sceneSource),
                        "Editor animation scene marker lock");
            });
        }

        @Override
        public void setLockMarker(final boolean lockMarker) {
            editSceneBasicData(
                    "Turboism: Set Scene Marker Lock",
                    () -> core.handles().sceneSourceSetLockMarker().invoke(sceneSource, lockMarker),
                    () -> core.flag(
                                    core.handles().sceneSourceLockMarker().invoke(sceneSource),
                                    "Editor animation scene marker lock")
                            == lockMarker);
        }

        @Override
        public boolean freezeMode() {
            return EditorHostThread.dispatch("Cubism animation scene read", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                return core.flag(
                        core.handles().sceneSourceFreezeMode().invoke(sceneSource),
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
                        core.handles().sceneSourceFreezeMode().invoke(sceneSource),
                        "Editor animation scene freeze mode");
                core.writeWithLambdaUndo(
                        sceneDocument,
                        sceneSource,
                        "Turboism: Set Scene Freeze Mode",
                        () -> core.handles().sceneSourceSetFreezeMode().invoke(sceneSource, previous),
                        () -> core.handles().sceneSourceSetFreezeMode().invoke(sceneSource, freezeMode),
                        () -> core.handles().sceneSourceSetFreezeMode().invoke(sceneSource, freezeMode),
                        () -> core.flag(
                                        core.handles().sceneSourceFreezeMode().invoke(sceneSource),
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
                        core.handles().sceneSourceFreezePos().invoke(sceneSource),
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
                        core.handles().sceneSourceFreezePos().invoke(sceneSource),
                        "Editor animation scene freeze position");
                core.writeWithLambdaUndo(
                        sceneDocument,
                        sceneSource,
                        "Turboism: Set Scene Freeze Position",
                        () -> core.handles().sceneSourceSetFreezePos().invoke(sceneSource, previous),
                        () -> core.handles().sceneSourceSetFreezePos().invoke(sceneSource, freezePos),
                        () -> core.handles().sceneSourceSetFreezePos().invoke(sceneSource, freezePos),
                        () -> core.intValue(
                                        core.handles().sceneSourceFreezePos().invoke(sceneSource),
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
                        core.handles().sceneSourceFixAspect().invoke(sceneSource), "Editor animation scene fix aspect");
            });
        }

        @Override
        public void setFixAspect(final boolean fixAspect) {
            editSceneBasicData(
                    "Turboism: Set Scene Fix Aspect",
                    () -> core.handles().sceneSourceSetFixAspect().invoke(sceneSource, fixAspect),
                    () -> core.flag(
                                    core.handles().sceneSourceFixAspect().invoke(sceneSource),
                                    "Editor animation scene fix aspect")
                            == fixAspect);
        }

        @Override
        public boolean exportMotionFile() {
            return EditorHostThread.dispatch("Cubism animation scene read", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                return core.flag(
                        core.handles().sceneSourceExportMotionFile().invoke(sceneSource),
                        "Editor animation scene export motion file");
            });
        }

        @Override
        public void setExportMotionFile(final boolean exportMotionFile) {
            editSceneBasicData(
                    "Turboism: Set Scene Export Motion File",
                    () -> core.handles().sceneSourceSetExportMotionFile().invoke(sceneSource, exportMotionFile),
                    () -> core.flag(
                                    core.handles().sceneSourceExportMotionFile().invoke(sceneSource),
                                    "Editor animation scene export motion file")
                            == exportMotionFile);
        }

        @Override
        public boolean loopMotionEditAssist() {
            return EditorHostThread.dispatch("Cubism animation scene read", () -> {
                core.requireLoopMotionEditAssistAuthorization();
                core.requireCurrent();
                return core.flag(
                        core.handles().sceneSourceLoopMotionEditAssist().invoke(sceneSource),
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
                                .sceneSourceSetLoopMotionEditAssist()
                                .invoke(sceneSource, loopMotionEditAssist),
                        () -> core.flag(
                                        core.handles()
                                                .sceneSourceLoopMotionEditAssist()
                                                .invoke(sceneSource),
                                        "Editor animation scene loop motion edit assist")
                                == loopMotionEditAssist);
                return null;
            });
        }

        @Override
        public void setStartFrame(final int newStartFrame) {
            editSceneBasicData(
                    "Turboism: Set Scene Start Frame",
                    () -> core.handles().movieInfoSetStartFrame().invoke(movieInfo(), newStartFrame),
                    () -> core.intValue(
                                    core.handles().movieInfoStartFrame().invoke(movieInfo()),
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
                    () -> core.handles().movieInfoSetDuration().invoke(movieInfo(), newDurationFrames),
                    () -> core.intValue(
                                    core.handles().movieInfoDuration().invoke(movieInfo()),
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
                    () -> core.handles().movieInfoSetFps().invoke(movieInfo(), newFps),
                    () -> Double.compare(
                                    core.doubleValue(
                                            core.handles().movieInfoFps().invoke(movieInfo()),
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
                    () -> core.handles().movieInfoSetWidth().invoke(movieInfo(), newWidth),
                    () -> core.intValue(
                                    core.handles().movieInfoWidth().invoke(movieInfo()), "Editor animation scene width")
                            == newWidth);
        }

        @Override
        public void setHeight(final int newHeight) {
            if (newHeight <= 0) {
                throw new IllegalArgumentException("height must be > 0");
            }
            editSceneBasicData(
                    "Turboism: Set Scene Height",
                    () -> core.handles().movieInfoSetHeight().invoke(movieInfo(), newHeight),
                    () -> core.intValue(
                                    core.handles().movieInfoHeight().invoke(movieInfo()),
                                    "Editor animation scene height")
                            == newHeight);
        }

        @Override
        public void setLoopMotion(final boolean newLoopMotion) {
            editSceneBasicData(
                    "Turboism: Set Scene Loop Motion",
                    () -> core.handles().movieInfoSetLoopMotion().invoke(movieInfo(), newLoopMotion),
                    () -> core.flag(
                                    core.handles().movieInfoLoopMotion().invoke(movieInfo()),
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
                        core.handles().movieInfoSetWorkspaceStart().invoke(info, newStartFrame);
                        core.handles().movieInfoSetWorkspaceEnd().invoke(info, newEndFrame);
                    },
                    () -> {
                        final Object info = movieInfo();
                        return core.intValue(
                                                core.handles()
                                                        .movieInfoWorkspaceStart()
                                                        .invoke(info),
                                                "Editor animation scene workspace start")
                                        == newStartFrame
                                && core.intValue(
                                                core.handles()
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
                    () -> core.handles().sceneSourceSetTag().invoke(sceneSource, normalized),
                    () -> Objects.equals(
                            normalized,
                            Objects.toString(core.handles().sceneSourceTag().invoke(sceneSource), "")));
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
                        core.handles().sceneSourceSetMarker().invoke(sceneSource, updated);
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
                        core.handles().sceneSourceSetMarker().invoke(sceneSource, updated);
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
                                core.handles().trackGroupChildren().invoke(rootTrack),
                                "Editor animation root track children")
                        .size();
                core.write(
                        sceneDocument,
                        rootTrack,
                        kind == AnimationTrackKind.GROUP
                                ? "Turboism: Add Group Track"
                                : "Turboism: Add Animation Track",
                        () -> core.handles().trackGroupAddChild().invoke(rootTrack, created, insertIndex, Boolean.TRUE),
                        () -> containsTrack(core, rootTrack, created)
                                && verifyTrackDefaultInvariants(core, created, kind));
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
                                core.handles().trackGroupChildren().invoke(rootTrack),
                                "Editor animation root track children")
                        .size();
                core.write(
                        sceneDocument,
                        rootTrack,
                        "Turboism: Add Bound Animation Track",
                        () -> {
                            applyTrackAssetBinding(core, sceneSource, created, kind, binding, resolvedFile, true);
                            core.handles().trackGroupAddChild().invoke(rootTrack, created, insertIndex, Boolean.TRUE);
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
                final Object parent = core.handles().trackSourceParent().invoke(target);
                final Object ownerGroup = parent != null ? parent : rootTrack;
                core.requireInstance(
                        "cubism.editor-model.track-group.class",
                        ownerGroup,
                        "Editor animation parent track is invalid.");
                core.write(
                        sceneDocument,
                        ownerGroup,
                        "Turboism: Remove Track",
                        () -> core.handles().trackGroupRemoveChild().invoke(ownerGroup, target, Boolean.TRUE),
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

        private void editSceneBasicData(
                final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
            EditorHostThread.dispatch("Cubism animation scene write", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.writeWithSceneBasicDataUndo(sceneDocument, sceneSource, label, mutation, verifyApplied);
                return null;
            });
        }

        private Object movieInfo() {
            final Object info = core.handles().sceneSourceMovieInfo().invoke(sceneSource);
            core.requireInstance(
                    "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
            return info;
        }

        private Object rootTrack() {
            final Object root = core.handles().sceneSourceRootTrack().invoke(sceneSource);
            core.requireInstance(
                    "cubism.editor-model.track-group.class", root, "Editor animation root track is invalid.");
            return root;
        }

        private HashMap<Integer, String> copyMarkers() {
            final Object raw = core.handles().sceneSourceMarker().invoke(sceneSource);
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
                    core.handles().sceneSourceSceneInstances().invoke(sceneSource), "Editor animation scene instances");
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
            final Object time = core.handles().sceneInstanceCurrentTime().invoke(instance);
            if (time == null) {
                throw core.unavailable("Editor animation scene time is invalid.");
            }
            return time;
        }

        /** Repaints the canvas through the document's complete pack. */
        private void repaint(final Object sceneDocument) {
            core.handles()
                    .completePackRepaintCanvas()
                    .invoke(core.handles().sceneDocumentCompletePack().invoke(sceneDocument), Boolean.TRUE);
        }

        @Override
        public AnimationTemplate captureTemplate(final String trackGuid, final int startFrame, final int endFrame) {
            Objects.requireNonNull(trackGuid, "trackGuid");
            if (trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must not be blank.");
            }
            if (endFrame < startFrame) {
                throw new IllegalArgumentException(
                        "endFrame (" + endFrame + ") must be >= startFrame (" + startFrame + ").");
            }
            return EditorHostThread.dispatch("Cubism animation template capture", () -> {
                core.requireCurrent();
                final ProjectedTrack track = findProjectedTrack(tracks, trackGuid);
                if (track == null) {
                    throw new IllegalArgumentException("Animation track not found in scene: " + trackGuid);
                }
                final List<Object> nativeRows = newNativeList(core, "Editor animation template rows");
                int order = 0;
                for (final AnimationAttribute attr : track.attributes()) {
                    if (!(attr instanceof ProjectedAttribute pa)) {
                        continue;
                    }
                    final List<KeyData> keys = pa.captureKeys().stream()
                            .filter(k -> k.frame() >= startFrame && k.frame() <= endFrame)
                            .toList();
                    if (keys.isEmpty()) {
                        order++;
                        continue;
                    }
                    final Object attrIdObj = core.resolver.construct("cubism.editor-model.attr-id.create", pa.id());
                    final List<Object> kfList = newNativeList(core, "Editor animation template keyframes");
                    final List<Object> valList = newNativeList(core, "Editor animation template values");
                    final List<Object> ptList = newNativeList(core, "Editor animation template points");
                    final List<Object> typeList = newNativeList(core, "Editor animation template curve types");
                    final List<Object> handleList = newNativeList(core, "Editor animation template bezier handles");
                    for (final KeyData key : keys) {
                        kfList.add(key.frame() - startFrame);
                        if (pa.kind() == AnimationAttributeKind.POINT) {
                            valList.add(null);
                            ptList.add(core.resolver.construct(
                                    "cubism.editor-model.vector2.create", key.pointX(), key.pointY()));
                        } else {
                            valList.add(key.value());
                            ptList.add(null);
                        }
                        typeList.add(key.curveType() == null ? null : core.curveTypeConstant(key.curveType()));
                        final HandleData inH =
                                key.inHandle() == null ? null : key.inHandle().shifted(-startFrame);
                        final HandleData outH =
                                key.outHandle() == null ? null : key.outHandle().shifted(-startFrame);
                        handleList.add(new HandleData[] {inH, outH});
                    }
                    final Object rowInfo = core.resolver.construct(
                            "cubism.editor-model.selected-attr-row-info.create",
                            attrIdObj,
                            kfList,
                            valList,
                            ptList,
                            typeList,
                            handleList,
                            null,
                            null,
                            order++);
                    core.requireInstance(
                            "cubism.editor-model.selected-attr-row-info.class",
                            rowInfo,
                            "Editor animation template row is invalid.");
                    nativeRows.add(rowInfo);
                }
                final Object templateData = core.resolver.construct(
                        "cubism.editor-model.animation-template-data.create", nativeRows, startFrame, endFrame);
                core.requireInstance(
                        "cubism.editor-model.animation-template-data.class",
                        templateData,
                        "Editor animation template data is invalid.");
                return decodeTemplateData(templateData);
            });
        }

        private static List<?> nullableList(final Object raw, final String label) {
            if (raw == null) {
                return List.of();
            }
            if (raw instanceof List<?> list) {
                return new ArrayList<>(list);
            }
            throw new IllegalStateException(label + " is not a list.");
        }

        private AnimationTemplate decodeTemplateData(final Object templateData) {
            final int start = core.intValue(
                    core.handles().animationTemplateDataStart().read(templateData),
                    "Editor animation template start frame");
            final int end = core.intValue(
                    core.handles().animationTemplateDataEnd().read(templateData),
                    "Editor animation template end frame");
            final List<?> rawRows = core.list(
                    core.handles().animationTemplateDataRows().read(templateData), "Editor animation template rows");
            final List<AnimationTemplateRow> rows = new ArrayList<>(rawRows.size());
            for (final Object rowInfo : rawRows) {
                core.requireInstance(
                        "cubism.editor-model.selected-attr-row-info.class",
                        rowInfo,
                        "Editor animation template row is invalid.");
                final Object attrIdObj =
                        core.handles().selectedAttrRowInfoAttrId().invoke(rowInfo);
                final String attrId =
                        core.text(core.handles().idValue().invoke(attrIdObj), "Editor animation template attribute id");
                final List<?> kfList = nullableList(
                        core.handles().selectedAttrRowInfoKeyframes().invoke(rowInfo),
                        "Editor animation template keyframes");
                final List<?> valList = nullableList(
                        core.handles().selectedAttrRowInfoValues().invoke(rowInfo), "Editor animation template values");
                final List<?> ptList = nullableList(
                        core.handles().selectedAttrRowInfoPoints().invoke(rowInfo), "Editor animation template points");
                final List<?> typeList = nullableList(
                        core.handles().selectedAttrRowInfoTypes().invoke(rowInfo),
                        "Editor animation template curve types");
                final List<?> handleList = nullableList(
                        core.handles().selectedAttrRowInfoBezierHandles().invoke(rowInfo),
                        "Editor animation template bezier handles");
                final Object rawMin =
                        core.handles().selectedAttrRowInfoRangeMin().invoke(rowInfo);
                final Object rawMax =
                        core.handles().selectedAttrRowInfoRangeMax().invoke(rowInfo);
                final Object rawOrder =
                        core.handles().selectedAttrRowInfoOrderNumber().invoke(rowInfo);
                final OptionalDouble rangeMin =
                        rawMin instanceof Number n ? OptionalDouble.of(n.doubleValue()) : OptionalDouble.empty();
                final OptionalDouble rangeMax =
                        rawMax instanceof Number n ? OptionalDouble.of(n.doubleValue()) : OptionalDouble.empty();
                final OptionalInt orderNumber =
                        rawOrder instanceof Number n ? OptionalInt.of(n.intValue()) : OptionalInt.empty();
                final List<AnimationKeyframe> keyframes = new ArrayList<>(kfList.size());
                for (int i = 0; i < kfList.size(); i++) {
                    final int relFrame = core.intValue(kfList.get(i), "Editor animation template frame");
                    final Object rawPt = i < ptList.size() ? ptList.get(i) : null;
                    if (rawPt != null && core.handles().vector2Class().isInstance(rawPt)) {
                        final float px = core.floatValue(
                                core.handles().vector2X().invoke(rawPt), "Editor animation template point X");
                        final float py = core.floatValue(
                                core.handles().vector2Y().invoke(rawPt), "Editor animation template point Y");
                        keyframes.add(AnimationKeyframe.point(relFrame, px, py));
                    } else {
                        final double val = core.doubleValue(
                                i < valList.size() ? valList.get(i) : null, "Editor animation template value");
                        final Object rawType = i < typeList.size() ? typeList.get(i) : null;
                        final AnimationCurveType ct = rawType == null ? null : core.curveType(rawType);
                        AnimationBezierHandle inHandle = null;
                        AnimationBezierHandle outHandle = null;
                        if (i < handleList.size()
                                && handleList.get(i) instanceof HandleData[] pair
                                && pair.length == 2) {
                            if (pair[0] != null) {
                                inHandle =
                                        new AnimationBezierHandle(pair[0].frame(), pair[0].value(), pair[0].corner());
                            }
                            if (pair[1] != null) {
                                outHandle =
                                        new AnimationBezierHandle(pair[1].frame(), pair[1].value(), pair[1].corner());
                            }
                        }
                        if (ct == null) {
                            keyframes.add(AnimationKeyframe.scalar(relFrame, val));
                        } else {
                            keyframes.add(AnimationKeyframe.scalar(
                                    relFrame, val, ct, Optional.ofNullable(inHandle), Optional.ofNullable(outHandle)));
                        }
                    }
                }
                rows.add(new AnimationTemplateRow(attrId, keyframes, rangeMin, rangeMax, orderNumber));
            }
            return new AnimationTemplate(start, end, rows);
        }

        @Override
        public AnimationTemplateApplyResult applyTemplate(
                final AnimationTemplate template,
                final String targetTrackGuid,
                final int targetStartFrame,
                final boolean replaceExisting) {
            Objects.requireNonNull(template, "template");
            Objects.requireNonNull(targetTrackGuid, "targetTrackGuid");
            if (targetTrackGuid.isBlank()) {
                throw new IllegalArgumentException("targetTrackGuid must not be blank.");
            }
            return EditorHostThread.dispatch("Cubism animation template apply", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final ProjectedTrack track = findProjectedTrack(tracks, targetTrackGuid);
                if (track == null) {
                    throw new IllegalArgumentException("Animation track not found in scene: " + targetTrackGuid);
                }
                final Map<String, ProjectedAttribute> byId = new LinkedHashMap<>();
                for (final AnimationAttribute attr : track.attributes()) {
                    if (attr instanceof ProjectedAttribute pa) {
                        byId.put(pa.id(), pa);
                    }
                }
                final List<Map.Entry<ProjectedAttribute, AnimationTemplateRow>> matched = new ArrayList<>();
                final List<String> unmatched = new ArrayList<>();
                for (final AnimationTemplateRow row : template.rows()) {
                    final ProjectedAttribute pa = byId.get(row.attributeId());
                    if (pa == null) {
                        unmatched.add(row.attributeId());
                    } else {
                        pa.requireWritableAttribute();
                        matched.add(Map.entry(pa, row));
                    }
                }
                if (matched.isEmpty()) {
                    return new AnimationTemplateApplyResult(0, 0, unmatched);
                }
                final List<Object> undoTargets =
                        matched.stream().map(e -> e.getKey().nativeAttribute()).toList();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final int targetEndFrame = targetStartFrame + (template.endFrame() - template.startFrame());
                final int[] written = {0};
                core.writeBatch(
                        sceneDocument,
                        undoTargets,
                        "Turboism: Apply Animation Template",
                        () -> {
                            for (final Map.Entry<ProjectedAttribute, AnimationTemplateRow> entry : matched) {
                                final ProjectedAttribute pa = entry.getKey();
                                final AnimationTemplateRow row = entry.getValue();
                                final Object nativeAttr = pa.nativeAttribute();
                                if (replaceExisting) {
                                    for (final int existingFrame : core.keyframeFrames(nativeAttr)) {
                                        if (existingFrame >= targetStartFrame && existingFrame <= targetEndFrame) {
                                            core.handles().attrRemoveValueAuto().invoke(nativeAttr, existingFrame);
                                        }
                                    }
                                }
                                final List<KeyData> keysWithHandles = new ArrayList<>();
                                for (final AnimationKeyframe kf : row.keyframes()) {
                                    final int destFrame = targetStartFrame + kf.frame();
                                    if (pa.kind() == AnimationAttributeKind.POINT) {
                                        final float px =
                                                kf.pointValue().map(p -> p.x()).orElse(0.0F);
                                        final float py =
                                                kf.pointValue().map(p -> p.y()).orElse(0.0F);
                                        core.handles().attrPtSetValueAuto().invoke(nativeAttr, destFrame, px, py);
                                    } else if (pa.kind() == AnimationAttributeKind.INTEGER) {
                                        final double val = kf.value().orElse(0.0);
                                        core.handles().attrISetValueAuto().invoke(nativeAttr, destFrame, val);
                                    } else {
                                        final double val = kf.value().orElse(0.0);
                                        if (kf.curveType().isPresent()) {
                                            core.setFloatKeyframeWithCurveType(
                                                    nativeAttr,
                                                    destFrame,
                                                    val,
                                                    core.curveTypeConstant(
                                                            kf.curveType().get()));
                                        } else {
                                            core.handles().attrSetValueAuto().invoke(nativeAttr, destFrame, val);
                                        }
                                        if (kf.inHandle().isPresent()
                                                || kf.outHandle().isPresent()) {
                                            final HandleData inH = kf.inHandle()
                                                    .map(h -> new HandleData(
                                                            h.frame() + targetStartFrame, h.value(), h.corner()))
                                                    .orElse(null);
                                            final HandleData outH = kf.outHandle()
                                                    .map(h -> new HandleData(
                                                            h.frame() + targetStartFrame, h.value(), h.corner()))
                                                    .orElse(null);
                                            keysWithHandles.add(new KeyData(
                                                    destFrame,
                                                    val,
                                                    0.0F,
                                                    0.0F,
                                                    kf.curveType().orElse(null),
                                                    inH,
                                                    outH));
                                        }
                                    }
                                    written[0]++;
                                }
                                if (pa.kind() == AnimationAttributeKind.FLOAT) {
                                    final Object sequence = core.mutableSequence(nativeAttr);
                                    if (sequence != null) {
                                        if (!keysWithHandles.isEmpty()) {
                                            pa.restoreHandles(keysWithHandles);
                                        }
                                        core.handles()
                                                .mutableSequenceForceUpdate()
                                                .invoke(sequence);
                                    }
                                }
                            }
                        },
                        () -> {
                            for (final Map.Entry<ProjectedAttribute, AnimationTemplateRow> entry : matched) {
                                final ProjectedAttribute pa = entry.getKey();
                                final AnimationTemplateRow row = entry.getValue();
                                final java.util.HashSet<Integer> writtenFrames = new java.util.HashSet<>();
                                for (final AnimationKeyframe kf : row.keyframes()) {
                                    final int destFrame = targetStartFrame + kf.frame();
                                    writtenFrames.add(destFrame);
                                    if (pa.kind() == AnimationAttributeKind.POINT) {
                                        final float px =
                                                kf.pointValue().map(p -> p.x()).orElse(0.0F);
                                        final float py =
                                                kf.pointValue().map(p -> p.y()).orElse(0.0F);
                                        if (!pa.matchesPointKeyframe(destFrame, px, py)) {
                                            return false;
                                        }
                                    } else {
                                        final double val = kf.value().orElse(0.0);
                                        if (!pa.matchesScalarKeyframe(destFrame, val)) {
                                            return false;
                                        }
                                        if (pa.kind() == AnimationAttributeKind.FLOAT
                                                && kf.curveType().isPresent()
                                                && !pa.matchesCurveType(
                                                        destFrame,
                                                        core.curveTypeConstant(
                                                                kf.curveType().get()))) {
                                            return false;
                                        }
                                    }
                                }
                                if (replaceExisting) {
                                    for (final int actualFrame : core.keyframeFrames(pa.nativeAttribute())) {
                                        if (actualFrame >= targetStartFrame
                                                && actualFrame <= targetEndFrame
                                                && !writtenFrames.contains(actualFrame)) {
                                            return false;
                                        }
                                    }
                                }
                            }
                            return true;
                        });
                return new AnimationTemplateApplyResult(matched.size(), written[0], unmatched);
            });
        }

        @Override
        public AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
            Objects.requireNonNull(operations, "operations");
            if (operations.size() > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                throw new IllegalArgumentException("batch operation count (" + operations.size()
                        + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
            }
            for (final AnimationKeyframeBatchOperation operation : operations) {
                Objects.requireNonNull(operation, "operation");
            }
            if (operations.isEmpty()) {
                return new AnimationKeyframeBatchResult(0, 0, 0);
            }
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe batch write", () -> applyKeyframeBatchOnEdt(operations));
        }

        private AnimationKeyframeBatchResult applyKeyframeBatchOnEdt(
                final List<AnimationKeyframeBatchOperation> operations) {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Map<String, ProjectedAttribute> byGuid = new LinkedHashMap<>();
            collectProjectedAttributes(tracks, byGuid);

            final Map<String, ProjectedAttribute> targetAttrs = new LinkedHashMap<>();
            final Map<String, Object> mutableSequences = new HashMap<>();
            final Map<String, Set<Integer>> simulatedFrames = new HashMap<>();
            int projectedBudget = 0;

            for (final AnimationKeyframeBatchOperation op : operations) {
                final ProjectedAttribute pa = byGuid.get(op.attributeGuid());
                if (pa == null) {
                    throw new NoSuchElementException("Animation attribute not found in scene: " + op.attributeGuid());
                }
                if (!targetAttrs.containsKey(pa.guid())) {
                    pa.requireWritableAttribute();
                    targetAttrs.put(pa.guid(), pa);
                    simulatedFrames.put(pa.guid(), new HashSet<>(core.keyframeFrames(pa.nativeAttribute())));
                }
                final Set<Integer> frames = simulatedFrames.get(pa.guid());
                if (op instanceof AnimationKeyframeBatchOperation.SetScalar setScalar) {
                    if (pa.kind() != AnimationAttributeKind.FLOAT && pa.kind() != AnimationAttributeKind.INTEGER) {
                        throw new IllegalArgumentException(
                                "scalar keyframes only apply to float or integer attributes: " + pa.guid());
                    }
                    if (setScalar.curveType().isPresent()) {
                        requireMutableFloatSequence(pa, mutableSequences);
                    }
                    frames.add(setScalar.frame());
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.SetPoint setPoint) {
                    if (pa.kind() != AnimationAttributeKind.POINT) {
                        throw new IllegalArgumentException(
                                "x/y keyframes only apply to point attributes: " + pa.guid());
                    }
                    frames.add(setPoint.frame());
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.RemoveKeyframe remove) {
                    if (pa.kind() == AnimationAttributeKind.OTHER) {
                        throw new IllegalArgumentException("unsupported attribute kind OTHER: " + pa.guid());
                    }
                    frames.remove(remove.frame());
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.SetCurveType setCurveType) {
                    requireMutableFloatSequence(pa, mutableSequences);
                    if (!frames.contains(setCurveType.frame())) {
                        throw new IllegalArgumentException(
                                "No keyframe exists at frame " + setCurveType.frame() + " on attribute " + pa.guid());
                    }
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.SetBezierHandles setHandles) {
                    requireMutableFloatSequence(pa, mutableSequences);
                    if (!frames.contains(setHandles.frame())) {
                        throw new IllegalArgumentException(
                                "No keyframe exists at frame " + setHandles.frame() + " on attribute " + pa.guid());
                    }
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.ApplyEasingPreset applyEasing) {
                    requireMutableFloatSequence(pa, mutableSequences);
                    requireIntervalEndpoints(pa.guid(), frames, applyEasing.startFrame(), applyEasing.endFrame());
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.TidyHandles tidy) {
                    requireMutableFloatSequence(pa, mutableSequences);
                    requireIntervalEndpoints(pa.guid(), frames, tidy.startFrame(), tidy.endFrame());
                    projectedBudget += 1;
                } else if (op instanceof AnimationKeyframeBatchOperation.ApplyFrameStep frameStep) {
                    requireMutableFloatSequence(pa, mutableSequences);
                    requireIntervalEndpoints(pa.guid(), frames, frameStep.startFrame(), frameStep.endFrame());
                    final int stepCount = AnimationCurveTools.frameStepSampleCount(
                            frameStep.startFrame(), frameStep.endFrame(), frameStep.stepFrames());
                    projectedBudget += stepCount;
                    for (long f = frameStep.startFrame(); f < frameStep.endFrame(); f += frameStep.stepFrames()) {
                        frames.add((int) f);
                    }
                }
                if (projectedBudget > AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS) {
                    throw new IllegalArgumentException("batch materialized operation budget (" + projectedBudget
                            + ") exceeds maximum of " + AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS);
                }
            }

            final List<Object> undoTargets = targetAttrs.values().stream()
                    .map(ProjectedAttribute::nativeAttribute)
                    .toList();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Map<String, BatchAttributeExpectation> expectations = new LinkedHashMap<>();
            final int[] materialized = {0};

            core.writeBatch(
                    sceneDocument,
                    undoTargets,
                    "Turboism: Apply Animation Keyframe Batch",
                    () -> {
                        final Set<Object> sequencesToForceUpdate = new LinkedHashSet<>();
                        final Set<Object> formTracksToInvalidate = new LinkedHashSet<>();
                        for (final AnimationKeyframeBatchOperation op : operations) {
                            final ProjectedAttribute pa = targetAttrs.get(op.attributeGuid());
                            final Object nativeAttr = pa.nativeAttribute();
                            final BatchAttributeExpectation exp = expectations.computeIfAbsent(
                                    pa.guid(), ignored -> new BatchAttributeExpectation(pa));
                            if (pa.invalidatesFormAnimation()) {
                                formTracksToInvalidate.add(pa.trackSource());
                            }
                            if (op instanceof AnimationKeyframeBatchOperation.SetScalar setScalar) {
                                final int frame = setScalar.frame();
                                final double value = setScalar.value();
                                if (pa.kind() == AnimationAttributeKind.INTEGER) {
                                    core.handles().attrISetValueAuto().invoke(nativeAttr, frame, value);
                                } else if (setScalar.curveType().isPresent()) {
                                    core.setFloatKeyframeWithCurveType(
                                            nativeAttr,
                                            frame,
                                            value,
                                            core.curveTypeConstant(
                                                    setScalar.curveType().get()));
                                    sequencesToForceUpdate.add(mutableSequences.get(pa.guid()));
                                } else {
                                    core.handles().attrSetValueAuto().invoke(nativeAttr, frame, value);
                                }
                                exp.recordScalar(
                                        frame, value, setScalar.curveType().orElse(null));
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.SetPoint setPoint) {
                                core.handles()
                                        .attrPtSetValueAuto()
                                        .invoke(nativeAttr, setPoint.frame(), setPoint.x(), setPoint.y());
                                exp.recordPoint(setPoint.frame(), new Point2(setPoint.x(), setPoint.y()));
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.RemoveKeyframe remove) {
                                if (core.keyframeFrames(nativeAttr).contains(remove.frame())) {
                                    core.handles().attrRemoveValueAuto().invoke(nativeAttr, remove.frame());
                                }
                                exp.recordRemoval(remove.frame());
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.SetCurveType setCurveType) {
                                final Object sequence = mutableSequences.get(pa.guid());
                                core.handles()
                                        .mutableSequenceSetCurveType()
                                        .invoke(
                                                sequence,
                                                setCurveType.frame(),
                                                core.curveTypeConstant(setCurveType.curveType()));
                                sequencesToForceUpdate.add(sequence);
                                exp.recordCurveType(setCurveType.frame(), setCurveType.curveType());
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.SetBezierHandles setHandles) {
                                final Object sequence = mutableSequences.get(pa.guid());
                                writeBezierHandlesOnSequence(
                                        pa,
                                        sequence,
                                        setHandles.frame(),
                                        setHandles.inHandle().orElse(null),
                                        setHandles.outHandle().orElse(null));
                                sequencesToForceUpdate.add(sequence);
                                exp.recordHandles(
                                        setHandles.frame(),
                                        setHandles.inHandle().orElse(null),
                                        setHandles.outHandle().orElse(null));
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.ApplyEasingPreset applyEasing) {
                                final Object sequence = mutableSequences.get(pa.guid());
                                final double startVal = core.scalarValue(nativeAttr, applyEasing.startFrame());
                                final double endVal = core.scalarValue(nativeAttr, applyEasing.endFrame());
                                final AnimationBezierHandlePair pair = applyEasing
                                        .preset()
                                        .mapHandles(applyEasing.startFrame(), startVal, applyEasing.endFrame(), endVal);
                                core.handles()
                                        .mutableSequenceSetCurveType()
                                        .invoke(
                                                sequence,
                                                applyEasing.startFrame(),
                                                core.curveTypeConstant(AnimationCurveType.BEZIER));
                                writeBezierHandlesOnSequence(
                                        pa, sequence, applyEasing.startFrame(), null, pair.outHandle());
                                writeBezierHandlesOnSequence(
                                        pa, sequence, applyEasing.endFrame(), pair.inHandle(), null);
                                sequencesToForceUpdate.add(sequence);
                                exp.recordCurveType(applyEasing.startFrame(), AnimationCurveType.BEZIER);
                                exp.recordHandles(applyEasing.startFrame(), null, pair.outHandle());
                                exp.recordHandles(applyEasing.endFrame(), pair.inHandle(), null);
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.TidyHandles tidy) {
                                final Object sequence = mutableSequences.get(pa.guid());
                                final double startVal = core.scalarValue(nativeAttr, tidy.startFrame());
                                final double endVal = core.scalarValue(nativeAttr, tidy.endFrame());
                                final AnimationBezierHandle currentOut =
                                        readHandleOnSequence(sequence, tidy.startFrame(), false);
                                final AnimationBezierHandle currentIn =
                                        readHandleOnSequence(sequence, tidy.endFrame(), true);
                                final AnimationBezierHandlePair tidied = AnimationCurveTools.tidyHandles(
                                        tidy.startFrame(), startVal, tidy.endFrame(), endVal, currentOut, currentIn);
                                writeBezierHandlesOnSequence(pa, sequence, tidy.startFrame(), null, tidied.outHandle());
                                writeBezierHandlesOnSequence(pa, sequence, tidy.endFrame(), tidied.inHandle(), null);
                                sequencesToForceUpdate.add(sequence);
                                exp.recordHandles(tidy.startFrame(), null, tidied.outHandle());
                                exp.recordHandles(tidy.endFrame(), tidied.inHandle(), null);
                                materialized[0]++;
                            } else if (op instanceof AnimationKeyframeBatchOperation.ApplyFrameStep frameStep) {
                                final Object sequence = mutableSequences.get(pa.guid());
                                final double startVal = core.scalarValue(nativeAttr, frameStep.startFrame());
                                final double endVal = core.scalarValue(nativeAttr, frameStep.endFrame());
                                final AnimationCurveType baseCurve = core.curveType(core.handles()
                                        .mutableSequenceCurveType()
                                        .invoke(sequence, frameStep.startFrame()));
                                final AnimationBezierHandle outHandle =
                                        readHandleOnSequence(sequence, frameStep.startFrame(), false);
                                final AnimationBezierHandle inHandle =
                                        readHandleOnSequence(sequence, frameStep.endFrame(), true);
                                final List<AnimationKeyframe> samples = AnimationCurveTools.sampleFrameStep(
                                        frameStep.startFrame(),
                                        startVal,
                                        frameStep.endFrame(),
                                        endVal,
                                        baseCurve,
                                        outHandle,
                                        inHandle,
                                        frameStep.stepFrames());
                                final Object stepConstant = core.curveTypeConstant(AnimationCurveType.STEP);
                                for (final AnimationKeyframe sample : samples) {
                                    final double sampleVal = sample.value().orElseThrow();
                                    core.setFloatKeyframeWithCurveType(
                                            nativeAttr, sample.frame(), sampleVal, stepConstant);
                                    exp.recordScalar(sample.frame(), sampleVal, AnimationCurveType.STEP);
                                    materialized[0]++;
                                }
                                sequencesToForceUpdate.add(sequence);
                            }
                        }
                        for (final Object sequence : sequencesToForceUpdate) {
                            if (sequence != null) {
                                core.handles().mutableSequenceForceUpdate().invoke(sequence);
                            }
                        }
                        for (final Object trackSrc : formTracksToInvalidate) {
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSrc);
                        }
                    },
                    () -> verifyBatchExpectations(expectations, mutableSequences));
            return new AnimationKeyframeBatchResult(operations.size(), targetAttrs.size(), materialized[0]);
        }

        private Object requireMutableFloatSequence(final ProjectedAttribute pa, final Map<String, Object> cache) {
            if (pa.kind() != AnimationAttributeKind.FLOAT) {
                throw new IllegalArgumentException(
                        "curve/handle/easing/frame-step operations only apply to float attributes: " + pa.guid());
            }
            Object sequence = cache.get(pa.guid());
            if (sequence == null) {
                sequence = core.mutableSequence(pa.nativeAttribute());
                if (sequence == null) {
                    throw new IllegalStateException("Editor animation attribute sequence is not mutable: " + pa.guid());
                }
                cache.put(pa.guid(), sequence);
            }
            return sequence;
        }

        private static void requireIntervalEndpoints(
                final String attrGuid, final Set<Integer> frames, final int startFrame, final int endFrame) {
            if (!frames.contains(startFrame)) {
                throw new IllegalArgumentException(
                        "No keyframe exists at startFrame " + startFrame + " on attribute " + attrGuid);
            }
            if (!frames.contains(endFrame)) {
                throw new IllegalArgumentException(
                        "No keyframe exists at endFrame " + endFrame + " on attribute " + attrGuid);
            }
        }

        private void writeBezierHandlesOnSequence(
                final ProjectedAttribute pa,
                final Object sequence,
                final int frame,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle) {
            final Object point = core.handles().mutableSequencePoint().invoke(sequence, frame);
            if (point == null) {
                throw new IllegalStateException("Keyframe disappeared before bezier handle write at frame " + frame);
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
            if (inHandle != null) {
                pa.restoreHandle(
                        core.handles().bezierPointPrev().invoke(point),
                        new HandleData(inHandle.frame(), inHandle.value(), inHandle.corner()));
            }
            if (outHandle != null) {
                pa.restoreHandle(
                        core.handles().bezierPointNext().invoke(point),
                        new HandleData(outHandle.frame(), outHandle.value(), outHandle.corner()));
            }
        }

        private AnimationBezierHandle readHandleOnSequence(
                final Object sequence, final int frame, final boolean incoming) {
            final Object point = core.handles().mutableSequencePoint().invoke(sequence, frame);
            if (point == null) {
                return null;
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
            final HandleData hd = handleData(
                    core,
                    (incoming
                                    ? core.handles().bezierPointPrev()
                                    : core.handles().bezierPointNext())
                            .invoke(point));
            return hd == null ? null : new AnimationBezierHandle(hd.frame(), hd.value(), hd.corner());
        }

        private boolean verifyBatchExpectations(
                final Map<String, BatchAttributeExpectation> expectations, final Map<String, Object> mutableSequences) {
            for (final BatchAttributeExpectation exp : expectations.values()) {
                final ProjectedAttribute pa = exp.attribute;
                final List<Integer> actualFrames = core.keyframeFrames(pa.nativeAttribute());
                for (final int absent : exp.absentFrames) {
                    if (actualFrames.contains(absent)) {
                        return false;
                    }
                }
                for (final Map.Entry<Integer, Double> entry : exp.scalarValues.entrySet()) {
                    if (!pa.matchesScalarKeyframe(entry.getKey(), entry.getValue())) {
                        return false;
                    }
                }
                for (final Map.Entry<Integer, Point2> entry : exp.pointValues.entrySet()) {
                    final Point2 pt = entry.getValue();
                    if (!pa.matchesPointKeyframe(entry.getKey(), pt.x(), pt.y())) {
                        return false;
                    }
                }
                for (final Map.Entry<Integer, AnimationCurveType> entry : exp.curveTypes.entrySet()) {
                    if (!pa.matchesCurveType(entry.getKey(), core.curveTypeConstant(entry.getValue()))) {
                        return false;
                    }
                }
                final Object sequence = mutableSequences.get(pa.guid());
                if (sequence != null) {
                    for (final Map.Entry<Integer, AnimationBezierHandle> entry : exp.inHandles.entrySet()) {
                        if (!pa.matchesBezierHandles(sequence, entry.getKey(), entry.getValue(), null)) {
                            return false;
                        }
                    }
                    for (final Map.Entry<Integer, AnimationBezierHandle> entry : exp.outHandles.entrySet()) {
                        if (!pa.matchesBezierHandles(sequence, entry.getKey(), null, entry.getValue())) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        private static void collectProjectedAttributes(
                final List<AnimationTrack> candidates, final Map<String, ProjectedAttribute> byGuid) {
            for (final AnimationTrack track : candidates) {
                for (final AnimationAttribute attr : track.attributes()) {
                    if (attr instanceof ProjectedAttribute pa) {
                        byGuid.put(pa.guid(), pa);
                    }
                }
                collectProjectedAttributes(track.children(), byGuid);
            }
        }

        private static final class BatchAttributeExpectation {
            final ProjectedAttribute attribute;
            final Set<Integer> absentFrames = new HashSet<>();
            final Map<Integer, Double> scalarValues = new HashMap<>();
            final Map<Integer, Point2> pointValues = new HashMap<>();
            final Map<Integer, AnimationCurveType> curveTypes = new HashMap<>();
            final Map<Integer, AnimationBezierHandle> inHandles = new HashMap<>();
            final Map<Integer, AnimationBezierHandle> outHandles = new HashMap<>();

            BatchAttributeExpectation(final ProjectedAttribute attribute) {
                this.attribute = attribute;
            }

            void recordScalar(final int frame, final double value, final AnimationCurveType curveType) {
                absentFrames.remove(frame);
                scalarValues.put(frame, value);
                if (curveType != null) {
                    curveTypes.put(frame, curveType);
                }
            }

            void recordPoint(final int frame, final Point2 point) {
                absentFrames.remove(frame);
                pointValues.put(frame, point);
            }

            void recordRemoval(final int frame) {
                absentFrames.add(frame);
                scalarValues.remove(frame);
                pointValues.remove(frame);
                curveTypes.remove(frame);
                inHandles.remove(frame);
                outHandles.remove(frame);
            }

            void recordCurveType(final int frame, final AnimationCurveType curveType) {
                absentFrames.remove(frame);
                curveTypes.put(frame, curveType);
            }

            void recordHandles(
                    final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
                absentFrames.remove(frame);
                if (inHandle != null) {
                    inHandles.put(frame, inHandle);
                }
                if (outHandle != null) {
                    outHandles.put(frame, outHandle);
                }
            }
        }

        private static ProjectedTrack findProjectedTrack(
                final List<AnimationTrack> candidates, final String targetGuid) {
            for (final AnimationTrack candidate : candidates) {
                if (candidate instanceof ProjectedTrack pt && targetGuid.equals(pt.guid())) {
                    return pt;
                }
                final ProjectedTrack nested = findProjectedTrack(candidate.children(), targetGuid);
                if (nested != null) {
                    return nested;
                }
            }
            return null;
        }
    }

    static final class ProjectedTrack implements AnimationTrack {

        private final EditorTimelineAccessCore core;
        private final EditorAnimationTimelineAccess projector;
        private final Object trackSource;
        private final Object sceneSource;
        private final Object fileContent;
        private final String guid;
        private final String name;
        private final AnimationTrackKind kind;
        private final int startFrame;
        private final int durationFrames;
        private final List<Integer> keyframeFrames;
        private final boolean visible;
        private final boolean editable;
        private final boolean muted;
        private final boolean repeat;
        private final List<AnimationTrack> children;
        private final List<AnimationAttribute> attributes;
        private final Optional<String> linkedModelGuid;
        private final Optional<String> linkedSceneGuid;
        private final Optional<String> textContent;
        private final Map<Integer, String> userDataEvents;

        ProjectedTrack(
                final EditorTimelineAccessCore core,
                final EditorAnimationTimelineAccess projector,
                final Object trackSource,
                final Object sceneSource,
                final Object fileContent,
                final String guid,
                final String name,
                final AnimationTrackKind kind,
                final int startFrame,
                final int durationFrames,
                final List<Integer> keyframeFrames,
                final boolean visible,
                final boolean editable,
                final boolean muted,
                final boolean repeat,
                final List<AnimationTrack> children,
                final List<AnimationAttribute> attributes,
                final Optional<String> linkedModelGuid,
                final Optional<String> linkedSceneGuid,
                final Optional<String> textContent,
                final Map<Integer, String> userDataEvents) {
            this.core = core;
            this.projector = projector;
            this.trackSource = trackSource;
            this.sceneSource = sceneSource;
            this.fileContent = fileContent;
            this.guid = guid;
            this.name = name;
            this.kind = kind;
            this.startFrame = startFrame;
            this.durationFrames = durationFrames;
            this.keyframeFrames = keyframeFrames;
            this.visible = visible;
            this.editable = editable;
            this.muted = muted;
            this.repeat = repeat;
            this.children = children;
            this.attributes = attributes;
            this.linkedModelGuid = linkedModelGuid;
            this.linkedSceneGuid = linkedSceneGuid;
            this.textContent = textContent;
            this.userDataEvents = userDataEvents;
        }

        @Override
        public String guid() {
            return guid;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public AnimationTrackKind kind() {
            return kind;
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
        public List<Integer> keyframeFrames() {
            return keyframeFrames;
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public boolean editable() {
            return editable;
        }

        @Override
        public boolean muted() {
            return muted;
        }

        @Override
        public boolean repeat() {
            return repeat;
        }

        @Override
        public List<AnimationTrack> children() {
            return children;
        }

        @Override
        public List<AnimationAttribute> attributes() {
            return attributes;
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return linkedModelGuid;
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return linkedSceneGuid;
        }

        @Override
        public Optional<String> textContent() {
            return textContent;
        }

        @Override
        public Optional<AnimationTextStyle> textStyle() {
            if (kind != AnimationTrackKind.TEXT) {
                return Optional.empty();
            }
            return EditorHostThread.dispatch("Cubism animation text style read", () -> {
                core.requireCurrent();
                return projector.textStyle(trackSource);
            });
        }

        @Override
        public void setTextStyle(final AnimationTextStyle style) {
            Objects.requireNonNull(style, "style");
            EditorHostThread.dispatch("Cubism animation text style write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireTextTrack();
                final Object textLayer = core.handles().trackTextTextLayer().invoke(trackSource);
                if (textLayer == null) {
                    throw new IllegalStateException("Text track has no TextLayer: " + guid);
                }
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Set Track Text Style",
                        () -> {
                            applyTextStyleToLayer(core, textLayer, style);
                            core.handles().trackSourceSetDirty().invoke(trackSource);
                        },
                        () -> matchesTextStyle(core, textLayer, style));
                return null;
            });
        }

        @Override
        public Optional<AnimationFormAnimation> formAnimation() {
            if (kind != AnimationTrackKind.LIVE2D_MODEL
                    || !core.handles().trackModelClass().isInstance(trackSource)) {
                return Optional.empty();
            }
            final Object formAnimationSet =
                    core.handles().trackModelFormAnimationSet().invoke(trackSource);
            if (formAnimationSet == null) {
                return Optional.empty();
            }
            return Optional.of(
                    new ProjectedFormAnimation(core, trackSource, formAnimationSet, sceneSource, fileContent));
        }

        private static final String DEFAULT_PARAM_CTRL_GROUP_BLEND_ATTR_PREFIX = "ParamCtrlGroup_Blend_";

        @Override
        public Optional<ParameterControllers> parameterControllers() {
            return EditorHostThread.dispatch("Cubism animation track parameter controllers read", () -> {
                core.requireCurrent();
                if (kind != AnimationTrackKind.LIVE2D_MODEL && kind != AnimationTrackKind.MOC3) {
                    return Optional.empty();
                }
                if (!core.parameterControllerReadAuthorized()) {
                    return Optional.empty();
                }
                if (!NativeParameterControllerBridge.isParamCtrlSupportedTrack(core.resolver, trackSource)) {
                    return Optional.empty();
                }
                return Optional.of(new ScopedParameterControllers(core, sceneSource, trackSource));
            });
        }

        @Override
        public Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
            return EditorHostThread.dispatch("Cubism animation Parameter Controller groups effect read", () -> {
                core.requireCurrent();
                if (kind != AnimationTrackKind.LIVE2D_MODEL && kind != AnimationTrackKind.MOC3) {
                    return Optional.empty();
                }
                if (!core.parameterControllerReadAuthorized() || !core.parameterControllerTimelineAuthorized()) {
                    return Optional.empty();
                }
                if (!NativeParameterControllerBridge.isParamCtrlSupportedTrack(core.resolver, trackSource)) {
                    return Optional.empty();
                }
                final EditorTimelineCallSites handles = core.handles();
                final Object effect = handles.paramCtrlTrackSourceGroupEffect().invoke(trackSource);
                if (effect == null) {
                    return Optional.empty();
                }
                core.requireInstance(
                        "cubism.editor-model.param-ctrl-group-effect.class",
                        effect,
                        "Editor animation Parameter Controller groups effect is invalid.");
                final boolean active = core.flag(
                        handles.effectActive().invoke(effect),
                        "Editor animation Parameter Controller groups active flag");
                final Object rawName = handles.paramCtrlGroupEffectName().invoke(effect);
                final String effectName = rawName instanceof String s ? s : "";
                final Object rawEffectId = handles.effectId().invoke(effect);
                final String effectId = rawEffectId == null
                        ? "ParamCtrlGroups"
                        : core.text(handles.idValue().invoke(rawEffectId), "Editor animation effect id");
                final Object rawBlendPrefix =
                        handles.paramCtrlGroupEffectBlendAttrIdPrefix().readStatic();
                final String blendAttrPrefix = rawBlendPrefix instanceof String s && !s.isEmpty()
                        ? s
                        : DEFAULT_PARAM_CTRL_GROUP_BLEND_ATTR_PREFIX;

                final Map<String, Object> domainGroupsByHeadGuid = new LinkedHashMap<>();
                final Object groupSet = handles.paramCtrlTrackSourceGroupSet().invoke(trackSource);
                if (groupSet != null && handles.paramCtrlGroupSetClass().isInstance(groupSet)) {
                    final Object rawDomainGroups =
                            handles.paramCtrlGroupSetGroups().invoke(groupSet);
                    if (rawDomainGroups instanceof List<?> domainGroups) {
                        for (final Object domainGroup : domainGroups) {
                            if (domainGroup == null) {
                                continue;
                            }
                            final String headGuid = guidOrNull(
                                    handles, handles.paramCtrlGroupHeadGuid().invoke(domainGroup));
                            if (headGuid != null) {
                                domainGroupsByHeadGuid.put(headGuid, domainGroup);
                            }
                        }
                    }
                }

                final boolean canReadBlendAttr = core.parameterControllerGroupBlendAuthorized();
                final List<AnimationParamCtrlGroupsEffect.Group> groups = new ArrayList<>();
                final Object rawMvGroups =
                        handles.paramCtrlGroupEffectGroupList().invoke(effect);
                if (rawMvGroups instanceof List<?> mvGroups) {
                    for (final Object mvGroup : mvGroups) {
                        if (mvGroup == null || !handles.mvParamCtrlGroupClass().isInstance(mvGroup)) {
                            continue;
                        }
                        final String headGuid = guidOrNull(
                                handles, handles.mvParamCtrlGroupHeadGuid().read(mvGroup));
                        if (headGuid == null) {
                            continue;
                        }
                        final boolean expanded = Boolean.TRUE.equals(
                                handles.mvParamCtrlGroupExpanded().read(mvGroup));
                        final Object domainGroup = domainGroupsByHeadGuid.get(headGuid);
                        final List<String> controllerGuids = new ArrayList<>();
                        if (domainGroup != null) {
                            final Object rawMarkers =
                                    handles.paramCtrlGroupMarkers().invoke(domainGroup);
                            if (rawMarkers instanceof List<?> markers) {
                                for (final Object marker : markers) {
                                    if (marker == null) {
                                        continue;
                                    }
                                    final String markerGuid = guidOrNull(
                                            handles,
                                            handles.paramCtrlMarkerGuid().invoke(marker));
                                    if (markerGuid != null) {
                                        controllerGuids.add(markerGuid);
                                    }
                                }
                            }
                        }
                        if (controllerGuids.isEmpty()) {
                            controllerGuids.add(headGuid);
                        }
                        final Optional<AnimationAttribute> blendAttribute;
                        if (canReadBlendAttr && domainGroup != null) {
                            final Object nativeBlendAttr =
                                    handles.paramCtrlGroupEffectFindBlendAttr().invoke(effect, domainGroup);
                            blendAttribute = nativeBlendAttr == null
                                    ? Optional.empty()
                                    : Optional.of(EditorAnimationTimelineAccess.projectAttribute(
                                            core,
                                            nativeBlendAttr,
                                            effectId,
                                            false,
                                            false,
                                            trackSource,
                                            sceneSource,
                                            fileContent,
                                            false));
                        } else {
                            blendAttribute = Optional.empty();
                        }
                        groups.add(new AnimationParamCtrlGroupsEffect.Group(
                                headGuid, controllerGuids, expanded, blendAttribute));
                    }
                }

                final List<AnimationAttribute> markerAttributes = new ArrayList<>();
                final Object rawAttrs = handles.effectAttrs().invoke(effect);
                for (final Object attr : asAttributeList(rawAttrs)) {
                    if (attr == null) {
                        continue;
                    }
                    final String attrId = core.text(
                            handles.idValue().invoke(handles.attrId().invoke(attr)), "Editor animation attribute id");
                    if (attrId.startsWith(blendAttrPrefix)) {
                        continue;
                    }
                    markerAttributes.add(EditorAnimationTimelineAccess.projectAttribute(
                            core, attr, effectId, false, false, trackSource, sceneSource, fileContent, false));
                }
                return Optional.of(new AnimationParamCtrlGroupsEffect(active, effectName, groups, markerAttributes));
            });
        }

        private static String guidOrNull(final EditorTimelineCallSites handles, final Object rawGuid) {
            if (rawGuid == null) {
                return null;
            }
            final Object raw = handles.guidValue().invoke(rawGuid);
            return raw instanceof String s && !s.isBlank() ? s : null;
        }

        private static List<?> asAttributeList(final Object rawAttrs) {
            if (rawAttrs instanceof Object[] array) {
                return Arrays.asList(array);
            }
            if (rawAttrs instanceof List<?> list) {
                return list;
            }
            return List.of();
        }

        private static final class ScopedParameterControllers implements ParameterControllers {
            private final EditorTimelineAccessCore core;
            private final Object sceneSource;
            private final Object trackSource;

            ScopedParameterControllers(
                    final EditorTimelineAccessCore core, final Object sceneSource, final Object trackSource) {
                this.core = core;
                this.sceneSource = sceneSource;
                this.trackSource = trackSource;
            }

            @Override
            public List<ParameterControllerMarker> controllers() {
                return EditorHostThread.dispatch("Cubism animation track parameter controllers read", () -> {
                    core.requireParameterControllerReadAuthorization();
                    core.requireCurrent();
                    return NativeParameterControllerBridge.listControllersForTrack(core.resolver, trackSource);
                });
            }

            @Override
            public List<ParameterControllerPoint> points() {
                return EditorHostThread.dispatch("Cubism animation track parameter controller points read", () -> {
                    core.requireParameterControllerReadAuthorization();
                    core.requireCurrent();
                    return NativeParameterControllerBridge.listPointsForTrack(core.resolver, trackSource);
                });
            }

            @Override
            public String upsertPoint(final PointSpec spec) {
                core.requireParameterControllerWriteAuthorization();
                return NativeParameterControllerBridge.upsertPointForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        trackSource,
                        core.model(),
                        spec);
            }

            @Override
            public void movePoint(final String pointGuid, final PointPosition position) {
                core.requireParameterControllerWriteAuthorization();
                NativeParameterControllerBridge.movePointForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        trackSource,
                        core.model(),
                        pointGuid,
                        position);
            }

            @Override
            public void removePoint(final String pointGuid) {
                core.requireParameterControllerWriteAuthorization();
                NativeParameterControllerBridge.removePointForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        trackSource,
                        core.model(),
                        pointGuid);
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                core.requireParameterControllerWriteAuthorization();
                NativeParameterControllerBridge.upsertControllerForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        sceneSource,
                        trackSource,
                        core.model(),
                        spec);
            }

            @Override
            public void removeController(final String controllerGuid) {
                core.requireParameterControllerWriteAuthorization();
                NativeParameterControllerBridge.removeControllerForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        sceneSource,
                        trackSource,
                        core.model(),
                        controllerGuid);
            }

            @Override
            public String exportJson() {
                return EditorHostThread.dispatch("Cubism animation track parameter controllers export", () -> {
                    core.requireParameterControllerReadAuthorization();
                    core.requireCurrent();
                    return NativeParameterControllerBridge.exportJsonForTrack(core.resolver, trackSource);
                });
            }

            @Override
            public void importJson(final String json) {
                core.requireParameterControllerWriteAuthorization();
                NativeParameterControllerBridge.importJsonForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        trackSource,
                        core.model(),
                        json);
            }

            @Override
            public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
                core.requireParameterControllerWriteAuthorization();
                return NativeParameterControllerBridge.convertToLineControllerForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        sceneSource,
                        trackSource,
                        core.model(),
                        startControllerGuid,
                        endControllerGuid);
            }

            @Override
            public List<String> splitLineController(final String lineControllerGuid) {
                core.requireParameterControllerWriteAuthorization();
                return NativeParameterControllerBridge.splitLineControllerForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        sceneSource,
                        trackSource,
                        core.model(),
                        lineControllerGuid);
            }

            @Override
            public String reverseLineControllerDirection(final String lineControllerGuid) {
                core.requireParameterControllerWriteAuthorization();
                return NativeParameterControllerBridge.reverseLineControllerDirectionForTrack(
                        core.resolver,
                        core.modelGuard(),
                        core.physicsAuthoringRuntime(),
                        core.identity(),
                        sceneSource,
                        trackSource,
                        core.model(),
                        lineControllerGuid);
            }

            @Override
            public List<CalculationOrderEntry> calculationOrder() {
                return EditorHostThread.dispatch("Cubism animation scene calculation order read", () -> {
                    core.requireParameterControllerReadAuthorization();
                    core.requireCurrent();
                    return NativeParameterControllerBridge.calculationOrderForScene(core.resolver, sceneSource);
                });
            }

            @Override
            public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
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
            public PreviewBakeResult previewBake() {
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
        }

        @Override
        public Map<Integer, String> userDataEvents() {
            return userDataEvents;
        }

        @Override
        public void setUserDataEvent(final int frame, final String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("user data event value must be non-blank");
            }
            editTrack(
                    "Turboism: Set Track User Data Event",
                    () -> {
                        final HashMap<Integer, String> updated = copyUserData();
                        updated.put(frame, value);
                        core.handles().trackSourceSetUserData().invoke(trackSource, updated);
                    },
                    () -> value.equals(copyUserData().get(frame)));
        }

        @Override
        public void removeUserDataEvent(final int frame) {
            editTrack(
                    "Turboism: Remove Track User Data Event",
                    () -> {
                        final HashMap<Integer, String> updated = copyUserData();
                        updated.remove(frame);
                        core.handles().trackSourceSetUserData().invoke(trackSource, updated);
                    },
                    () -> !copyUserData().containsKey(frame));
        }

        @Override
        public void setName(final String newName) {
            if (newName == null || newName.isBlank()) {
                throw new IllegalArgumentException("track name must be non-blank");
            }
            editTrack(
                    "Turboism: Rename Track",
                    () -> core.handles().trackSourceSetName().invoke(trackSource, newName),
                    () -> newName.equals(core.handles().trackSourceName().invoke(trackSource)));
        }

        @Override
        public void setStartFrame(final int newStartFrame) {
            editTrack(
                    "Turboism: Set Track Start Frame",
                    () -> core.handles().trackSourceSetStart().invoke(trackSource, newStartFrame),
                    () -> core.intValue(
                                    core.handles().trackSourceStart().invoke(trackSource),
                                    "Editor animation track start frame")
                            == newStartFrame);
        }

        @Override
        public void setDurationFrames(final int newDurationFrames) {
            if (newDurationFrames <= 0) {
                throw new IllegalArgumentException("durationFrames must be > 0");
            }
            editTrack(
                    "Turboism: Set Track Duration",
                    () -> core.handles().trackSourceSetDuration().invoke(trackSource, newDurationFrames),
                    () -> core.intValue(
                                    core.handles().trackSourceDuration().invoke(trackSource),
                                    "Editor animation track duration")
                            == newDurationFrames);
        }

        @Override
        public void setVisible(final boolean newVisible) {
            editTrack(
                    "Turboism: Set Track Visibility",
                    () -> core.handles().trackSourceSetVisible().invoke(trackSource, newVisible),
                    () -> core.flag(
                                    core.handles().trackSourceVisible().invoke(trackSource),
                                    "Editor animation track visibility")
                            == newVisible);
        }

        @Override
        public void setEditable(final boolean newEditable) {
            editTrack(
                    "Turboism: Set Track Editability",
                    () -> core.handles().trackSourceSetEditable().invoke(trackSource, newEditable),
                    () -> core.flag(
                                    core.handles().trackSourceEditable().invoke(trackSource),
                                    "Editor animation track editability")
                            == newEditable);
        }

        @Override
        public void setMuted(final boolean newMuted) {
            editTrack(
                    "Turboism: Set Track Mute",
                    () -> core.handles().trackSourceSetMute().invoke(trackSource, newMuted),
                    () -> core.flag(core.handles().trackSourceMute().invoke(trackSource), "Editor animation track mute")
                            == newMuted);
        }

        @Override
        public void setRepeat(final boolean newRepeat) {
            editTrack(
                    "Turboism: Set Track Repeat",
                    () -> core.handles().trackSourceSetRepeat().invoke(trackSource, newRepeat),
                    () -> core.flag(
                                    core.handles().trackSourceRepeat().invoke(trackSource),
                                    "Editor animation track repeat")
                            == newRepeat);
        }

        @Override
        public boolean soloSwitch() {
            return EditorHostThread.dispatch("Cubism animation track read", () -> {
                core.requireCurrent();
                return core.flag(
                        core.handles().trackSourceSoloSwitch().invoke(trackSource),
                        "Editor animation track solo switch");
            });
        }

        @Override
        public void setSoloSwitch(final boolean soloSwitch) {
            editTrack(
                    "Turboism: Set Track Solo Switch",
                    () -> core.handles().trackSourceSetSoloSwitch().invoke(trackSource, soloSwitch),
                    () -> core.flag(
                                    core.handles().trackSourceSoloSwitch().invoke(trackSource),
                                    "Editor animation track solo switch")
                            == soloSwitch);
        }

        @Override
        public boolean soloOrVisible() {
            return EditorHostThread.dispatch("Cubism animation track read", () -> {
                core.requireCurrent();
                return core.flag(
                        core.handles().trackSourceSoloOrVisible().invoke(trackSource),
                        "Editor animation track solo or visible");
            });
        }

        @Override
        public int internalOffset() {
            return EditorHostThread.dispatch("Cubism animation track read", () -> {
                core.requireCurrent();
                return core.intValue(
                        core.handles().trackSourceInternalOffset().invoke(trackSource),
                        "Editor animation track internal offset");
            });
        }

        @Override
        public void setInternalOffset(final int internalOffset) {
            editTrack(
                    "Turboism: Set Track Internal Offset",
                    () -> core.handles().trackSourceSetInternalOffset().invoke(trackSource, internalOffset),
                    () -> core.intValue(
                                    core.handles().trackSourceInternalOffset().invoke(trackSource),
                                    "Editor animation track internal offset")
                            == internalOffset);
        }

        @Override
        public Point2 originPoint() {
            return EditorHostThread.dispatch("Cubism animation track read", () -> {
                core.requireCurrent();
                return core.point2Value(
                        core.handles().trackSourceOriginPoint().invoke(trackSource),
                        "Editor animation track origin point");
            });
        }

        @Override
        public void setOriginPoint(final Point2 originPoint) {
            Objects.requireNonNull(originPoint, "originPoint");
            EditorHostThread.dispatch("Cubism animation track write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Point2 previous = core.point2Value(
                        core.handles().trackSourceOriginPoint().invoke(trackSource),
                        "Editor animation track origin point");
                core.writeWithLambdaUndo(
                        sceneDocument,
                        trackSource,
                        "Turboism: Set Track Origin Point",
                        () -> core.handles().trackSourceSetOriginPoint().invoke(trackSource, core.vector2(previous)),
                        () -> core.handles().trackSourceSetOriginPoint().invoke(trackSource, core.vector2(originPoint)),
                        () -> core.handles().trackSourceSetOriginPoint().invoke(trackSource, core.vector2(originPoint)),
                        () -> originPoint.equals(core.point2Value(
                                core.handles().trackSourceOriginPoint().invoke(trackSource),
                                "Editor animation track origin point")));
                return null;
            });
        }

        @Override
        public AnimationTrack addChildGroup(final String childName) {
            return addChildTrack(AnimationTrackKind.GROUP, childName);
        }

        @Override
        public AnimationTrack addChildTrack(final AnimationTrackKind childKind, final String childName) {
            if (childKind == null || childKind == AnimationTrackKind.OTHER) {
                throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
            }
            if (childName == null || childName.isBlank()) {
                throw new IllegalArgumentException("track name must be non-blank");
            }
            return EditorHostThread.dispatch("Cubism animation child track creation", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireGroupTrack();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object created = createTrack(core, sceneSource, childKind, childName, false);
                final int insertIndex = core.list(
                                core.handles().trackGroupChildren().invoke(trackSource),
                                "Editor animation group track children")
                        .size();
                core.write(
                        sceneDocument,
                        trackSource,
                        childKind == AnimationTrackKind.GROUP
                                ? "Turboism: Add Child Group Track"
                                : "Turboism: Add Child Animation Track",
                        () -> core.handles()
                                .trackGroupAddChild()
                                .invoke(trackSource, created, insertIndex, Boolean.TRUE),
                        () -> containsTrack(core, trackSource, created)
                                && verifyTrackDefaultInvariants(core, created, childKind));
                return projector.track(created, sceneSource, fileContent, 1);
            });
        }

        @Override
        public AnimationTrack addChildTrack(
                final AnimationTrackKind childKind, final String childName, final AnimationTrackAssetBinding binding) {
            if (childKind == null || childKind == AnimationTrackKind.OTHER) {
                throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
            }
            if (childName == null || childName.isBlank()) {
                throw new IllegalArgumentException("track name must be non-blank");
            }
            Objects.requireNonNull(binding, "binding");
            validateTrackAssetBinding(childKind, binding);
            final File resolvedFile = resolveBindingFile(binding);
            return EditorHostThread.dispatch("Cubism animation child track creation", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireGroupTrack();
                requireBindableSceneReference(core, fileContent, sceneSource, childKind, binding);
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object created = createTrack(core, sceneSource, childKind, childName, true);
                final int insertIndex = core.list(
                                core.handles().trackGroupChildren().invoke(trackSource),
                                "Editor animation group track children")
                        .size();
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Add Bound Child Animation Track",
                        () -> {
                            applyTrackAssetBinding(core, sceneSource, created, childKind, binding, resolvedFile, true);
                            core.handles().trackGroupAddChild().invoke(trackSource, created, insertIndex, Boolean.TRUE);
                        },
                        () -> containsTrack(core, trackSource, created)
                                && verifyTrackAssetBinding(core, created, childKind, binding));
                return projector.track(created, sceneSource, fileContent, 1);
            });
        }

        @Override
        public void bindAsset(final AnimationTrackAssetBinding binding) {
            Objects.requireNonNull(binding, "binding");
            validateTrackAssetBinding(kind, binding);
            final File resolvedFile = resolveBindingFile(binding);
            EditorHostThread.dispatch("Cubism animation track asset binding", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireBindableSceneReference(core, fileContent, sceneSource, kind, binding);
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Bind Track Asset",
                        () -> applyTrackAssetBinding(
                                core, sceneSource, trackSource, kind, binding, resolvedFile, false),
                        () -> verifyTrackAssetBinding(core, trackSource, kind, binding));
                return null;
            });
        }

        @Override
        public void moveChild(final String childTrackGuid, final int targetIndex) {
            if (childTrackGuid == null || childTrackGuid.isBlank()) {
                throw new IllegalArgumentException("childTrackGuid must be non-blank");
            }
            if (targetIndex < 0) {
                throw new IllegalArgumentException("targetIndex must be >= 0");
            }
            EditorHostThread.dispatch("Cubism animation child track reorder", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireGroupTrack();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                reorderChildInGroup(
                        core, sceneDocument, trackSource, childTrackGuid, targetIndex, "Turboism: Move Child Track");
                return null;
            });
        }

        @Override
        public void removeChild(final String childTrackGuid) {
            if (childTrackGuid == null || childTrackGuid.isBlank()) {
                throw new IllegalArgumentException("childTrackGuid must be non-blank");
            }
            EditorHostThread.dispatch("Cubism animation child track removal", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireGroupTrack();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object child = findDirectChildByGuid(core, trackSource, childTrackGuid);
                if (child == null) {
                    throw new IllegalArgumentException("Child animation track not found: " + childTrackGuid);
                }
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Remove Child Track",
                        () -> core.handles().trackGroupRemoveChild().invoke(trackSource, child, Boolean.TRUE),
                        () -> !containsTrack(core, trackSource, child));
                return null;
            });
        }

        @Override
        public int setParameterKeyframes(
                final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
            Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
            Objects.requireNonNull(durationFrames, "durationFrames");
            if (durationFrames.isPresent() && durationFrames.getAsInt() <= 0) {
                throw new IllegalArgumentException("durationFrames must be > 0");
            }
            final Map<ParameterId, Map<Integer, Double>> validated = new LinkedHashMap<>(parameterKeyframes.size());
            for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                final ParameterId paramId = Objects.requireNonNull(entry.getKey(), "parameterId");
                final Map<Integer, Double> frames = Objects.requireNonNull(entry.getValue(), "keyframes");
                final Map<Integer, Double> frameCopy = new LinkedHashMap<>(frames.size());
                for (final Map.Entry<Integer, Double> kf : frames.entrySet()) {
                    final Integer frame = Objects.requireNonNull(kf.getKey(), "frame");
                    final Double value = Objects.requireNonNull(kf.getValue(), "value");
                    if (!Double.isFinite(value)) {
                        throw new IllegalArgumentException("keyframe value must be finite");
                    }
                    frameCopy.put(frame, value);
                }
                validated.put(paramId, frameCopy);
            }
            return EditorHostThread.dispatch(
                    "Cubism animation track batch keyframe write",
                    () -> setParameterKeyframesOnEdt(validated, durationFrames));
        }

        private int setParameterKeyframesOnEdt(
                final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
            core.requireWriteAuthorization();
            core.requireCurrent();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);

            final AnimationBakingBridge.SessionToken token =
                    AnimationBakingBridge.enterBakeSession(trackSource, AnimationBakingBridge.BakeKind.SCENE_BAKE);
            try {
                final Map<ParameterId, ProjectedAttribute> attrsByParam = new LinkedHashMap<>();
                for (final AnimationAttribute attr : attributes) {
                    if (attr instanceof ProjectedAttribute projected) {
                        projected.parameterId().ifPresent(paramId -> attrsByParam.putIfAbsent(paramId, projected));
                    }
                }

                final List<Map.Entry<ProjectedAttribute, Map<Integer, Double>>> matched = new ArrayList<>();
                final List<Object> undoTargets = new ArrayList<>();
                final IdentityHashMap<Object, Boolean> seenTargets = new IdentityHashMap<>();
                if (durationFrames.isPresent()) {
                    undoTargets.add(trackSource);
                    seenTargets.put(trackSource, Boolean.TRUE);
                }
                for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
                    final Map<Integer, Double> frames = entry.getValue();
                    if (frames.isEmpty()) {
                        continue;
                    }
                    final ProjectedAttribute attr = AnimationBakingBridge.resolveParameterTrack(
                            trackSource, entry.getKey(), () -> attrsByParam.get(entry.getKey()));
                    if (attr == null) {
                        continue;
                    }
                    attr.validateScalarWritable();
                    matched.add(Map.entry(attr, frames));
                    final Object nativeAttr =
                            AnimationBakingBridge.resolveCurveBuilder(trackSource, attr, attr::nativeAttribute);
                    if (seenTargets.putIfAbsent(nativeAttr, Boolean.TRUE) == null) {
                        undoTargets.add(nativeAttr);
                    }
                }

                if (undoTargets.isEmpty()) {
                    return 0;
                }

                final int[] written = {0};
                core.writeBatch(
                        sceneDocument,
                        undoTargets,
                        "Turboism: Set Track Parameter Keyframes",
                        () -> {
                            if (durationFrames.isPresent()) {
                                core.handles().trackSourceSetDuration().invoke(trackSource, durationFrames.getAsInt());
                            }
                            for (final Map.Entry<ProjectedAttribute, Map<Integer, Double>> entry : matched) {
                                final Object nativeAttr = AnimationBakingBridge.resolveCurveBuilder(
                                        trackSource, entry.getKey(), entry.getKey()::nativeAttribute);
                                for (final Map.Entry<Integer, Double> kf :
                                        entry.getValue().entrySet()) {
                                    core.handles().attrSetValueAuto().invoke(nativeAttr, kf.getKey(), kf.getValue());
                                    written[0]++;
                                }
                            }
                        },
                        () -> {
                            if (durationFrames.isPresent()
                                    && core.intValue(
                                                    core.handles()
                                                            .trackSourceDuration()
                                                            .invoke(trackSource),
                                                    "Editor animation track duration")
                                            != durationFrames.getAsInt()) {
                                return false;
                            }
                            for (final Map.Entry<ProjectedAttribute, Map<Integer, Double>> entry : matched) {
                                final ProjectedAttribute attr = entry.getKey();
                                for (final Map.Entry<Integer, Double> kf :
                                        entry.getValue().entrySet()) {
                                    if (!attr.matchesScalarKeyframe(kf.getKey(), kf.getValue())) {
                                        return false;
                                    }
                                }
                            }
                            return true;
                        });
                return written[0];
            } finally {
                AnimationBakingBridge.exitBakeSession(token);
            }
        }

        private void editTrack(final String label, final Runnable mutation, final BooleanSupplier verifyApplied) {
            EditorHostThread.dispatch("Cubism animation track write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(sceneDocument, trackSource, label, mutation, verifyApplied);
                return null;
            });
        }

        private HashMap<Integer, String> copyUserData() {
            final Object raw = core.handles().trackSourceUserData().invoke(trackSource);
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

        private void requireGroupTrack() {
            if (kind != AnimationTrackKind.GROUP
                    || !core.handles().trackGroupClass().isInstance(trackSource)) {
                throw new IllegalStateException("Track is not a group track: " + guid);
            }
        }

        @Override
        public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
            return EditorHostThread.dispatch("Cubism animation EyeBlink effect read", () -> {
                core.requireCurrent();
                if (!isMotionExportableTrack()) {
                    return Optional.empty();
                }
                final Object effect = core.handles().trackModelEyeBlink().invoke(trackSource);
                if (effect == null) {
                    return Optional.empty();
                }
                core.requireInstance(
                        "cubism.editor-model.effect-eye-blink.class",
                        effect,
                        "Editor animation EyeBlink effect is invalid.");
                return Optional.of(readEyeBlinkEffectOnEdt(effect));
            });
        }

        private AnimationEyeBlinkEffect readEyeBlinkEffectOnEdt(final Object effect) {
            final boolean active =
                    core.flag(core.handles().effectActive().invoke(effect), "Editor animation EyeBlink active flag");
            final Object rawName = core.handles().effectEyeBlinkName().invoke(effect);
            final String effectName = rawName instanceof String s ? s : "";
            final List<ParameterId> paramIds = decodeEffectParameterIds(
                    core.handles().effectEyeBlinkParamAttrIds().invoke(effect));
            final boolean invert = core.flag(
                    core.handles().effectEyeBlinkInvert().read(effect), "Editor animation EyeBlink invert flag");
            final boolean relative = core.flag(
                    core.handles().effectEyeBlinkRelative().read(effect), "Editor animation EyeBlink relative flag");
            return new AnimationEyeBlinkEffect(active, effectName, paramIds, invert, relative);
        }

        @Override
        public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
            Objects.requireNonNull(effect, "effect");
            EditorHostThread.dispatch("Cubism animation EyeBlink effect write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireMotionExportableTrack();
                final Object nativeEffect = core.handles().trackModelEyeBlink().invoke(trackSource);
                if (nativeEffect == null) {
                    throw new IllegalStateException("Motion-exportable track has no EyeBlink effect: " + guid);
                }
                core.requireInstance(
                        "cubism.editor-model.effect-eye-blink.class",
                        nativeEffect,
                        "Editor animation EyeBlink effect is invalid.");
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
                core.write(
                        sceneDocument,
                        nativeEffect,
                        "Turboism: Set EyeBlink Effect",
                        () -> {
                            core.handles().effectSetActive().invoke(nativeEffect, effect.active());
                            core.handles().effectEyeBlinkSetName().invoke(nativeEffect, effect.name());
                            core.handles().effectEyeBlinkSetParamAttrIds().invoke(nativeEffect, attrIdList);
                            core.handles().effectEyeBlinkInvert().write(nativeEffect, effect.invert());
                            core.handles().effectEyeBlinkRelative().write(nativeEffect, effect.relative());
                        },
                        () -> effect.equals(readEyeBlinkEffectOnEdt(nativeEffect)));
                return null;
            });
        }

        @Override
        public Optional<AnimationLipSyncEffect> lipSyncEffect() {
            return EditorHostThread.dispatch("Cubism animation LipSync effect read", () -> {
                core.requireCurrent();
                if (!isMotionExportableTrack()) {
                    return Optional.empty();
                }
                final Object effect = core.handles().trackModelLipSync().invoke(trackSource);
                if (effect == null) {
                    return Optional.empty();
                }
                core.requireInstance(
                        "cubism.editor-model.effect-lip-sync.class",
                        effect,
                        "Editor animation LipSync effect is invalid.");
                return Optional.of(readLipSyncEffectOnEdt(effect));
            });
        }

        private AnimationLipSyncEffect readLipSyncEffectOnEdt(final Object effect) {
            final boolean active =
                    core.flag(core.handles().effectActive().invoke(effect), "Editor animation LipSync active flag");
            final Object rawName = core.handles().effectLipSyncName().invoke(effect);
            final String effectName = rawName instanceof String s ? s : "";
            final List<ParameterId> paramIds = decodeEffectParameterIds(
                    core.handles().effectLipSyncParamAttrIds().invoke(effect));
            final boolean invert = core.flag(
                    core.handles().effectLipSyncInvert().invoke(effect), "Editor animation LipSync invert flag");
            final boolean relative = core.flag(
                    core.handles().effectLipSyncRelative().invoke(effect), "Editor animation LipSync relative flag");
            final Object rawSyncGuid =
                    core.handles().effectLipSyncSyncTrackGuid().read(effect);
            final Optional<String> syncGuid = rawSyncGuid == null
                    ? Optional.empty()
                    : Optional.of(core.guidValue(rawSyncGuid, "Editor animation LipSync sync track guid"));
            return new AnimationLipSyncEffect(active, effectName, paramIds, syncGuid, invert, relative);
        }

        @Override
        public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
            Objects.requireNonNull(effect, "effect");
            final UUID syncUuid;
            if (effect.syncTrackGuid().isPresent()) {
                try {
                    syncUuid = UUID.fromString(effect.syncTrackGuid().get());
                } catch (final IllegalArgumentException ex) {
                    throw new IllegalArgumentException(
                            "LipSync syncTrackGuid must be a valid UUID: "
                                    + effect.syncTrackGuid().get(),
                            ex);
                }
            } else {
                syncUuid = null;
            }
            EditorHostThread.dispatch("Cubism animation LipSync effect write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireMotionExportableTrack();
                final Object nativeEffect = core.handles().trackModelLipSync().invoke(trackSource);
                if (nativeEffect == null) {
                    throw new IllegalStateException("Motion-exportable track has no LipSync effect: " + guid);
                }
                core.requireInstance(
                        "cubism.editor-model.effect-lip-sync.class",
                        nativeEffect,
                        "Editor animation LipSync effect is invalid.");
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object attrIdList = encodeEffectParameterIds(effect.targetParameterIds());
                final Object nativeSyncGuid = syncUuid == null
                        ? null
                        : core.resolver.construct("cubism.editor-model.track-guid.from-uuid", syncUuid);
                core.write(
                        sceneDocument,
                        nativeEffect,
                        "Turboism: Set LipSync Effect",
                        () -> {
                            core.handles().effectSetActive().invoke(nativeEffect, effect.active());
                            core.handles().effectLipSyncSetName().invoke(nativeEffect, effect.name());
                            core.handles().effectLipSyncSetParamAttrIds().invoke(nativeEffect, attrIdList);
                            core.handles().effectLipSyncSetInvert().invoke(nativeEffect, effect.invert());
                            core.handles().effectLipSyncSetRelative().invoke(nativeEffect, effect.relative());
                            core.handles().effectLipSyncSyncTrackGuid().write(nativeEffect, nativeSyncGuid);
                        },
                        () -> effect.equals(readLipSyncEffectOnEdt(nativeEffect)));
                return null;
            });
        }

        @Override
        public Optional<AnimationFormEditEffect> formEditEffect() {
            return EditorHostThread.dispatch("Cubism animation FormEdit effect read", () -> {
                core.requireCurrent();
                if (!isLive2dModelTrack()) {
                    return Optional.empty();
                }
                final Object effect = core.handles().trackModelFormEdit().invoke(trackSource);
                if (effect == null) {
                    return Optional.empty();
                }
                core.requireInstance(
                        "cubism.editor-model.effect-form-edit.class",
                        effect,
                        "Editor animation FormEdit effect is invalid.");
                return Optional.of(readFormEditEffectOnEdt(effect));
            });
        }

        private AnimationFormEditEffect readFormEditEffectOnEdt(final Object effect) {
            final boolean applyEditResult = core.flag(
                    core.handles().effectFormEditApplyEditResult().invoke(effect),
                    "Editor animation FormEdit applyEditResult flag");
            final boolean localFormAnimation = core.flag(
                    core.handles().effectFormEditLocalFormAnimation().invoke(effect),
                    "Editor animation FormEdit localFormAnimation flag");
            final boolean flattenView = core.flag(
                    core.handles().effectFormEditFlattenView().invoke(effect),
                    "Editor animation FormEdit flattenView flag");
            return new AnimationFormEditEffect(applyEditResult, localFormAnimation, flattenView);
        }

        @Override
        public void setFormEditEffect(final AnimationFormEditEffect effect) {
            Objects.requireNonNull(effect, "effect");
            EditorHostThread.dispatch("Cubism animation FormEdit effect write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireLive2dModelTrack();
                final Object nativeEffect = core.handles().trackModelFormEdit().invoke(trackSource);
                if (nativeEffect == null) {
                    throw new IllegalStateException("Live2D model track has no FormEdit effect: " + guid);
                }
                core.requireInstance(
                        "cubism.editor-model.effect-form-edit.class",
                        nativeEffect,
                        "Editor animation FormEdit effect is invalid.");
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        nativeEffect,
                        "Turboism: Set FormEdit Effect",
                        () -> {
                            core.handles()
                                    .effectFormEditSetApplyEditResult()
                                    .invoke(nativeEffect, effect.applyEditResult());
                            core.handles()
                                    .effectFormEditSetLocalFormAnimation()
                                    .invoke(nativeEffect, effect.localFormAnimation());
                            core.handles().effectFormEditSetFlattenView().invoke(nativeEffect, effect.flattenView());
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                        },
                        () -> effect.equals(readFormEditEffectOnEdt(nativeEffect)));
                return null;
            });
        }

        private boolean isLive2dModelTrack() {
            return kind == AnimationTrackKind.LIVE2D_MODEL
                    && core.handles().trackModelClass().isInstance(trackSource);
        }

        private boolean isMotionExportableTrack() {
            return (kind == AnimationTrackKind.LIVE2D_MODEL || kind == AnimationTrackKind.MOC3)
                    && core.handles().trackMotionExportableClass().isInstance(trackSource);
        }

        @Override
        public Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
            if (kind != AnimationTrackKind.SCENE) {
                return Optional.empty();
            }
            return EditorHostThread.dispatch("Cubism animation scene track settings read", () -> {
                core.requireCurrent();
                return projector.sceneTrackSettings(trackSource);
            });
        }

        @Override
        public void setWorkAreaReferenced(final boolean referenced) {
            EditorHostThread.dispatch("Cubism animation scene track work-area write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireSceneTrack();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Set Scene Track Work Area Reference",
                        () -> core.handles().trackSceneSetWorkAreaReferenced().invoke(trackSource, referenced),
                        () -> core.flag(
                                        core.handles()
                                                .trackSceneWorkAreaReferenced()
                                                .invoke(trackSource),
                                        "Editor animation scene track work-area reference flag")
                                == referenced);
                return null;
            });
        }

        @Override
        public void setTimeRemapped(final boolean enabled) {
            EditorHostThread.dispatch("Cubism animation scene track time remapping write", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                requireSceneTrack();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        trackSource,
                        "Turboism: Set Scene Track Time Remapping",
                        () -> {
                            if (enabled) {
                                core.handles().trackSceneAddTimeRemapEffect().invoke(trackSource, Boolean.FALSE);
                            } else {
                                core.handles().trackSceneRemoveTimeRemapEffect().invoke(trackSource);
                            }
                        },
                        () -> core.flag(
                                        core.handles().trackSceneTimeRemapped().invoke(trackSource),
                                        "Editor animation scene track time remapping flag")
                                == enabled);
                return null;
            });
        }

        @Override
        public Optional<AnimationTrackMotionSyncState> motionSyncState() {
            if (kind != AnimationTrackKind.LIVE2D_MODEL && kind != AnimationTrackKind.MOC3) {
                return Optional.empty();
            }
            core.requireTemporaryMotionSyncReadAuthorization();
            return EditorHostThread.dispatch("Read track MotionSync state", () -> {
                core.requireCurrent();
                return Optional.of(
                        NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, sceneSource, trackGuidObject()));
            });
        }

        @Override
        public AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
                final List<MotionSyncSettings.Setting> settings) {
            Objects.requireNonNull(settings, "settings");
            if (settings.isEmpty()) {
                throw new IllegalArgumentException("settings must be non-empty");
            }
            new MotionSyncSettings.DocumentSpec(settings);
            requireTemporaryMotionSyncTrack();
            return EditorHostThread.dispatch("Load temporary MotionSync settings", () -> {
                core.requireTemporaryMotionSyncWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object trackGuid = trackGuidObject();
                final Object temporaryMap =
                        NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, sceneSource);
                final AnimationTrackMotionSyncState before =
                        NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, sceneSource, trackGuid);
                final Set<String> existingIds = new HashSet<>();
                for (final MotionSyncSettings.Setting existing : before.referredSettings()) {
                    existingIds.add(existing.id());
                }
                final Set<String> expectedUncollidedIds = new HashSet<>();
                for (final MotionSyncSettings.Setting requested : settings) {
                    if (!existingIds.contains(requested.id())) {
                        expectedUncollidedIds.add(requested.id());
                    }
                }
                final int expectedMinTemporaryCount = before.temporarySettings().size() + settings.size();
                final List<Object> nativeSettings = NativeMotionSyncBridge.toNativeSettings(core.resolver, settings);
                final String label = "Turboism: Load Temporary MotionSync Settings";
                core.writeWithUndos(
                        sceneDocument,
                        label,
                        List.of(
                                () -> core.resolver.construct(
                                        "cubism.editor-model.simple-undo.create", label, temporaryMap, null),
                                () -> core.resolver.invoke(
                                        "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo", temporaryMap)),
                        () -> core.resolver.invoke(
                                "cubism.editor-model.temp-motion-sync-map.load-sources",
                                temporaryMap,
                                trackGuid,
                                nativeSettings),
                        () -> {
                            final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                    core.resolver, sceneSource, trackGuid);
                            if (!after.hasTemporarySettings()
                                    || after.temporarySettings().size() < expectedMinTemporaryCount) {
                                return false;
                            }
                            final Set<String> afterTempIds = new HashSet<>();
                            for (final MotionSyncSettings.Setting temp : after.temporarySettings()) {
                                afterTempIds.add(temp.id());
                            }
                            return afterTempIds.containsAll(expectedUncollidedIds);
                        });
                return NativeMotionSyncBridge.readTrackMotionSyncState(core.resolver, sceneSource, trackGuid);
            });
        }

        @Override
        public Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
            if (settingId == null || settingId.isBlank()) {
                throw new IllegalArgumentException("settingId must be non-blank");
            }
            requireTemporaryMotionSyncTrack();
            return EditorHostThread.dispatch("Reset temporary MotionSync target", () -> {
                core.requireTemporaryMotionSyncWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object trackGuid = trackGuidObject();
                final Object temporaryMap =
                        NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, sceneSource);
                final Object nativeSource = NativeMotionSyncBridge.findTemporaryTrackSettingById(
                        core.resolver, temporaryMap, trackGuid, settingId);
                if (nativeSource == null) {
                    throw new IllegalArgumentException("Unknown track MotionSync setting id: " + settingId);
                }
                final boolean wasTemporary = Boolean.TRUE.equals(core.resolver.invoke(
                        "cubism.editor-model.temp-motion-sync-map.is-temporary",
                        temporaryMap,
                        trackGuid,
                        nativeSource));
                final AtomicReference<String> updatedId = new AtomicReference<>();
                final String label = "Turboism: Reset Temporary MotionSync Target";
                core.writeWithUndos(
                        sceneDocument,
                        label,
                        List.of(
                                () -> core.resolver.construct(
                                        "cubism.editor-model.simple-undo.create", label, temporaryMap, null),
                                () -> core.resolver.invoke(
                                        "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo", temporaryMap)),
                        () -> {
                            final Object raw = core.resolver.invoke(
                                    "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id",
                                    temporaryMap,
                                    trackGuid,
                                    nativeSource);
                            updatedId.set(raw instanceof String s && !s.isBlank() ? s : null);
                        },
                        () -> {
                            final String targetId = updatedId.get();
                            if (targetId == null) {
                                return false;
                            }
                            final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                    core.resolver, sceneSource, trackGuid);
                            final boolean targetInReferred =
                                    after.referredSettings().stream().anyMatch(s -> targetId.equals(s.id()));
                            if (!targetInReferred) {
                                return false;
                            }
                            if (!targetId.equals(settingId)) {
                                final boolean targetIsTemporary =
                                        after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                                final boolean originalStillReferred =
                                        after.referredSettings().stream().anyMatch(s -> settingId.equals(s.id()));
                                return targetIsTemporary && originalStillReferred;
                            }
                            return !wasTemporary
                                    || after.temporarySettings().stream().anyMatch(s -> targetId.equals(s.id()));
                        });
                return Optional.ofNullable(updatedId.get());
            });
        }

        @Override
        public void clearTemporaryMotionSyncSettings() {
            requireTemporaryMotionSyncTrack();
            EditorHostThread.dispatch("Clear temporary MotionSync settings", () -> {
                core.requireTemporaryMotionSyncWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object trackGuid = trackGuidObject();
                final Object temporaryMap =
                        NativeMotionSyncBridge.resolveTemporaryMotionSyncMap(core.resolver, sceneSource);
                final String label = "Turboism: Clear Temporary MotionSync Settings";
                core.writeWithUndos(
                        sceneDocument,
                        label,
                        List.of(
                                () -> core.resolver.construct(
                                        "cubism.editor-model.simple-undo.create", label, temporaryMap, null),
                                () -> core.resolver.invoke(
                                        "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo", temporaryMap)),
                        () -> core.resolver.invoke(
                                "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources",
                                temporaryMap,
                                trackGuid),
                        () -> {
                            final AnimationTrackMotionSyncState after = NativeMotionSyncBridge.readTrackMotionSyncState(
                                    core.resolver, sceneSource, trackGuid);
                            return !after.hasTemporarySettings() && !after.accessibleSettingTemporary();
                        });
                return null;
            });
        }

        @Override
        public CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
                final MotionSyncSettings.TrackBakeRequest request) {
            Objects.requireNonNull(request, "request");
            requireTemporaryMotionSyncTrack();
            core.requireTrackMotionSyncBakeAuthorization(request.commitToTrack());
            final Object trackGuid = EditorHostThread.dispatch("Bake MotionSync curves", () -> {
                core.requireCurrent();
                return trackGuidObject();
            });
            return NativeMotionSyncBridge.bakeTrackAsync(
                    core.resolver,
                    core.modelGuard(),
                    core.identity(),
                    core.model(),
                    sceneSource,
                    trackGuid,
                    this,
                    request);
        }

        private void requireTemporaryMotionSyncTrack() {
            if (kind != AnimationTrackKind.LIVE2D_MODEL && kind != AnimationTrackKind.MOC3) {
                throw new IllegalArgumentException(
                        "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                                + kind);
            }
        }

        private Object trackGuidObject() {
            final Object rawGuid = core.resolver.invoke("cubism.editor-model.track-source.guid", trackSource);
            if (rawGuid == null) {
                throw core.unavailable("Editor animation track guid is unavailable.");
            }
            return rawGuid;
        }

        private void requireTextTrack() {
            if (kind != AnimationTrackKind.TEXT
                    || !core.handles().trackTextClass().isInstance(trackSource)) {
                throw new IllegalStateException("Track is not a text track: " + guid);
            }
        }

        private void requireSceneTrack() {
            if (kind != AnimationTrackKind.SCENE
                    || !core.handles().trackSceneClass().isInstance(trackSource)) {
                throw new IllegalStateException("Track is not a nested scene track: " + guid);
            }
        }

        private void requireLive2dModelTrack() {
            if (!isLive2dModelTrack()) {
                throw new IllegalStateException("Track is not a Live2D model track: " + guid);
            }
        }

        private void requireMotionExportableTrack() {
            if (!isMotionExportableTrack()) {
                throw new IllegalStateException("Track is not a motion-exportable model track: " + guid);
            }
        }

        private List<ParameterId> decodeEffectParameterIds(final Object rawList) {
            if (rawList == null) {
                return List.of();
            }
            final List<?> items = core.list(rawList, "Editor animation effect parameter attribute ids");
            final List<ParameterId> result = new ArrayList<>(items.size());
            for (final Object attrId : items) {
                if (attrId == null) {
                    continue;
                }
                final String raw = core.text(
                        core.handles().idValue().invoke(attrId), "Editor animation effect parameter attribute id");
                final String paramId = raw.startsWith("live2dParam_") ? raw.substring("live2dParam_".length()) : raw;
                if (!paramId.isBlank()) {
                    result.add(new ParameterId(paramId));
                }
            }
            return List.copyOf(result);
        }

        private Object encodeEffectParameterIds(final List<ParameterId> parameterIds) {
            final List<Object> list = newNativeList(core, "Editor animation effect parameter attribute ids");
            for (final ParameterId parameterId : parameterIds) {
                final Object attrId = core.resolver.construct(
                        "cubism.editor-model.attr-id.create", "live2dParam_" + parameterId.value());
                list.add(attrId);
            }
            return list;
        }
    }

    private static List<Object> newNativeList(final EditorTimelineAccessCore core, final String label) {
        return EditorAnimationTimelineAccess.rawMutableList(
                core, core.resolver.construct("cubism.editor-model.carray-list.create"), label);
    }

    static final class ProjectedFormAnimation implements AnimationFormAnimation {

        private final EditorTimelineAccessCore core;
        private final Object trackSource;
        private final Object formAnimationSet;
        private final Object sceneSource;
        private final Object fileContent;

        ProjectedFormAnimation(
                final EditorTimelineAccessCore core,
                final Object trackSource,
                final Object formAnimationSet,
                final Object sceneSource,
                final Object fileContent) {
            this.core = core;
            this.trackSource = trackSource;
            this.formAnimationSet = formAnimationSet;
            this.sceneSource = sceneSource;
            this.fileContent = fileContent;
        }

        @Override
        public List<AnimationFormObjectTrack> tracks() {
            core.requireCurrent();
            final List<AnimationFormObjectTrack> result = new ArrayList<>();
            collectScopeTracks(AnimationFormScope.GLOBAL, result);
            collectScopeTracks(AnimationFormScope.LOCAL, result);
            return List.copyOf(result);
        }

        private void collectScopeTracks(final AnimationFormScope scope, final List<AnimationFormObjectTrack> output) {
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object rawMap = core.handles().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
            if (!(rawMap instanceof Map<?, ?> map)) {
                return;
            }
            for (Object keyForms : map.values()) {
                if (keyForms == null) {
                    continue;
                }
                final Object rawObjectGuid = core.handles().formKeyFormsGuid().invoke(keyForms);
                final String objectGuid = core.guidValue(rawObjectGuid, "Form animation object guid");
                final Object rawName = core.handles().formKeyFormsName().invoke(keyForms);
                final String objectName = rawName instanceof String text ? text : "";
                final Optional<String> parentDeformerGuid = readParentDeformerGuid(keyForms);
                final Optional<Boolean> topologyMatched = readTopologyMatched(rawObjectGuid, isLocal);
                final List<?> frameEntries =
                        core.list(core.handles().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes");
                final List<AnimationFormKeyframe> keyframes = new ArrayList<>(frameEntries.size());
                for (Object entry : frameEntries) {
                    if (entry == null) {
                        continue;
                    }
                    final int frame =
                            core.intValue(core.handles().formFramePos().invoke(entry), "Form animation keyframe pos");
                    final Object targetForm =
                            core.handles().formFrameTargetForm().invoke(entry);
                    final Object originalForm =
                            core.handles().formFrameOriginalForm().invoke(entry);
                    keyframes.add(projectKeyframe(frame, targetForm, originalForm));
                }
                keyframes.sort(Comparator.comparingInt(AnimationFormKeyframe::frame));
                output.add(new AnimationFormObjectTrack(
                        objectGuid, objectName, scope, keyframes, parentDeformerGuid, topologyMatched));
            }
        }

        private Optional<String> readParentDeformerGuid(final Object keyForms) {
            final Object rawParentGuid =
                    core.handles().formKeyFormsParentDeformerGuid().invoke(keyForms);
            if (rawParentGuid == null) {
                return Optional.empty();
            }
            final String value = core.guidValue(rawParentGuid, "Form animation parent deformer guid");
            return value.isBlank() ? Optional.empty() : Optional.of(value);
        }

        private Optional<Boolean> readTopologyMatched(final Object paramGuid, final boolean isLocal) {
            if (paramGuid == null) {
                return Optional.empty();
            }
            final Object rawResult =
                    core.handles().formAnimationSetIsSameTopology().invoke(formAnimationSet, paramGuid, isLocal);
            return rawResult instanceof Boolean matched ? Optional.of(matched) : Optional.empty();
        }

        private List<AnimationFormPoint> readFormPoints(final Object targetForm) {
            if (targetForm == null) {
                return List.of();
            }
            final List<?> pointRefs =
                    core.list(core.handles().formAllPointRef().invoke(targetForm), "Form animation point references");
            final List<AnimationFormPoint> points = new ArrayList<>(pointRefs.size());
            for (Object pointRef : pointRefs) {
                final Object pos = core.handles().pointRefPos().invoke(pointRef);
                core.requireInstance(
                        "cubism.editor-model.vector2.class", pos, "Form animation point position is invalid.");
                final float x = core.floatValue(core.handles().vector2X().invoke(pos), "Form animation point X");
                final float y = core.floatValue(core.handles().vector2Y().invoke(pos), "Form animation point Y");
                points.add(new AnimationFormPoint(x, y));
            }
            return List.copyOf(points);
        }

        @Override
        public AnimationFormKeyframe createKeyframe(
                final String objectGuid,
                final AnimationFormScope scope,
                final int frame,
                final boolean copyPreviousForm) {
            final UUID uuid = parseObjectGuid(objectGuid);
            Objects.requireNonNull(scope, "scope");
            return EditorHostThread.dispatch("Cubism form animation keyframe creation", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object paramGuid =
                        core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
                final boolean isLocal = scope == AnimationFormScope.LOCAL;
                final Object[] createdForm = new Object[1];
                core.write(
                        sceneDocument,
                        "Turboism: Create Form Animation Keyframe",
                        () -> core.handles().formAnimationSetPrepareUndo().invoke(formAnimationSet),
                        () -> {
                            final Object form = core.handles()
                                    .formAnimationSetCreateKeyframe()
                                    .invoke(
                                            formAnimationSet,
                                            paramGuid,
                                            frame,
                                            copyPreviousForm,
                                            isLocal,
                                            Boolean.TRUE,
                                            Boolean.FALSE);
                            if (form == null) {
                                throw new IllegalStateException(
                                        "Cubism did not create a Form Animation keyframe for object: " + objectGuid);
                            }
                            createdForm[0] = form;
                            core.handles()
                                    .formAnimationSetUpdateTrackInstance()
                                    .invoke(formAnimationSet, frame, Boolean.TRUE);
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                        },
                        () -> hasFormKeyframe(objectGuid, scope, frame));
                final Object entry = findKeyframeEntry(objectGuid, scope, frame);
                final Object targetForm = core.handles().formFrameTargetForm().invoke(entry);
                final Object originalForm =
                        core.handles().formFrameOriginalForm().invoke(entry);
                return projectKeyframe(frame, targetForm != null ? targetForm : createdForm[0], originalForm);
            });
        }

        @Override
        public void updateKeyframePoints(
                final String objectGuid,
                final AnimationFormScope scope,
                final int frame,
                final List<AnimationFormPoint> points) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(points, "points");
            if (points.isEmpty()) {
                throw new IllegalArgumentException("points must not be empty");
            }
            updateKeyframe(objectGuid, scope, frame, AnimationFormPatch.ofPoints(points));
        }

        @Override
        public void updateKeyframe(
                final String objectGuid,
                final AnimationFormScope scope,
                final int frame,
                final AnimationFormPatch patch) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(patch, "patch");
            EditorHostThread.dispatch("Cubism form animation keyframe update", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object targetForm = findTargetForm(objectGuid, scope, frame);
                final boolean isDrawable = core.handles().drawableFormClass().isInstance(targetForm);
                final boolean isDeformer = core.handles().deformerFormClass().isInstance(targetForm);
                final boolean isRotation = core.handles().rotationFormClass().isInstance(targetForm);
                final boolean isArtPath = core.handles().artPathFormClass().isInstance(targetForm);
                validatePatchCompatibility(patch, isDrawable, isDeformer, isRotation, isArtPath);

                final List<?> pointRefs;
                if (patch.points().isPresent()) {
                    pointRefs = core.list(
                            core.handles().formAllPointRef().invoke(targetForm), "Form animation point references");
                    final List<AnimationFormPoint> expectedPoints =
                            patch.points().orElseThrow();
                    if (pointRefs.size() != expectedPoints.size()) {
                        throw new IllegalArgumentException("Expected " + pointRefs.size()
                                + " points for keyframe at frame " + frame + " but received " + expectedPoints.size());
                    }
                } else {
                    pointRefs = List.of();
                }

                final List<?> nativeArtPathPoints;
                if (patch.artPathPoints().isPresent()) {
                    nativeArtPathPoints = core.list(
                            core.handles().artPathFormPositions().invoke(targetForm),
                            "Form animation ArtPath control points");
                    final List<ArtPathPoint> expectedArtPathPoints =
                            patch.artPathPoints().orElseThrow();
                    if (nativeArtPathPoints.size() != expectedArtPathPoints.size()) {
                        throw new IllegalArgumentException("Expected " + nativeArtPathPoints.size()
                                + " ArtPath control points for keyframe at frame " + frame + " but received "
                                + expectedArtPathPoints.size());
                    }
                } else {
                    nativeArtPathPoints = List.of();
                }

                if (patch.points().isPresent() && patch.artPathPoints().isPresent()) {
                    validatePointsAndArtPathConsistency(
                            patch.points().orElseThrow(), patch.artPathPoints().orElseThrow());
                }

                core.write(
                        sceneDocument,
                        "Turboism: Update Form Animation Keyframe",
                        () -> core.handles().formAnimationSetPrepareUndo().invoke(formAnimationSet),
                        () -> {
                            if (patch.points().isPresent()) {
                                final List<AnimationFormPoint> targetPoints =
                                        patch.points().orElseThrow();
                                for (int i = 0; i < targetPoints.size(); i++) {
                                    final AnimationFormPoint pt = targetPoints.get(i);
                                    final Object vector = core.resolver.construct(
                                            "cubism.editor-model.vector2.create", (float) pt.x(), (float) pt.y());
                                    core.handles().pointRefMoveToLocal().invoke(pointRefs.get(i), vector, 1.0f);
                                }
                            }
                            if (patch.drawOrder().isPresent()) {
                                core.handles()
                                        .drawableFormSetDrawOrder()
                                        .invoke(targetForm, patch.drawOrder().orElseThrow());
                            }
                            if (patch.opacity().isPresent()) {
                                final var opacitySetter = isDrawable
                                        ? core.handles().drawableFormSetOpacity()
                                        : core.handles().deformerFormSetOpacity();
                                opacitySetter.invoke(targetForm, patch.opacity().orElseThrow());
                            }
                            if (patch.multiplyColor().isPresent()) {
                                final var multiplyGetter = isDrawable
                                        ? core.handles().drawableFormMultiplyColor()
                                        : core.handles().deformerFormMultiplyColor();
                                writeFloatColor(
                                        multiplyGetter.invoke(targetForm),
                                        patch.multiplyColor().orElseThrow(),
                                        "multiplyColor");
                            }
                            if (patch.screenColor().isPresent()) {
                                final var screenGetter = isDrawable
                                        ? core.handles().drawableFormScreenColor()
                                        : core.handles().deformerFormScreenColor();
                                writeFloatColor(
                                        screenGetter.invoke(targetForm),
                                        patch.screenColor().orElseThrow(),
                                        "screenColor");
                            }
                            if (patch.rotation().isPresent()) {
                                writeRotationForm(targetForm, patch.rotation().orElseThrow());
                            }
                            if (patch.artPathPoints().isPresent()) {
                                writeArtPathPoints(
                                        nativeArtPathPoints,
                                        patch.artPathPoints().orElseThrow());
                            }
                            core.handles().formSetUpdated().invoke(targetForm);
                            core.handles()
                                    .formAnimationSetUpdateTrackInstance()
                                    .invoke(formAnimationSet, frame, Boolean.TRUE);
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                        },
                        () -> matchesFormPatch(targetForm, patch));
                return null;
            });
        }

        @Override
        public void removeKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
            final UUID uuid = parseObjectGuid(objectGuid);
            Objects.requireNonNull(scope, "scope");
            EditorHostThread.dispatch("Cubism form animation keyframe removal", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object paramGuid =
                        core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
                final boolean isLocal = scope == AnimationFormScope.LOCAL;
                core.write(
                        sceneDocument,
                        "Turboism: Remove Form Animation Keyframe",
                        () -> core.handles().formAnimationSetPrepareUndo().invoke(formAnimationSet),
                        () -> {
                            core.handles()
                                    .formAnimationSetRemoveKeyframe()
                                    .invoke(formAnimationSet, paramGuid, frame, isLocal);
                            core.handles()
                                    .formAnimationSetUpdateTrackInstance()
                                    .invoke(formAnimationSet, frame, Boolean.TRUE);
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                        },
                        () -> !hasFormKeyframe(objectGuid, scope, frame));
                return null;
            });
        }

        @Override
        public void resetKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
            final UUID uuid = parseObjectGuid(objectGuid);
            Objects.requireNonNull(scope, "scope");
            EditorHostThread.dispatch("Cubism form animation keyframe reset", () -> {
                core.requireWriteAuthorization();
                core.requireCurrent();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final Object entry = findKeyframeEntry(objectGuid, scope, frame);
                final Object originalForm =
                        core.handles().formFrameOriginalForm().invoke(entry);
                final Optional<AnimationFormState> expectedOriginal = readFormState(originalForm);
                final Object paramGuid =
                        core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
                final boolean isLocal = scope == AnimationFormScope.LOCAL;
                core.write(
                        sceneDocument,
                        "Turboism: Reset Form Animation Keyframe",
                        () -> core.handles().formAnimationSetPrepareUndo().invoke(formAnimationSet),
                        () -> {
                            core.handles()
                                    .formAnimationSetResetKeyframe()
                                    .invoke(formAnimationSet, paramGuid, frame, isLocal);
                            core.handles()
                                    .formAnimationSetUpdateTrackInstance()
                                    .invoke(formAnimationSet, frame, Boolean.TRUE);
                            AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
                        },
                        () -> {
                            if (!hasFormKeyframe(objectGuid, scope, frame)) {
                                return false;
                            }
                            if (expectedOriginal.isEmpty()) {
                                return true;
                            }
                            return matchesFormState(
                                    findTargetForm(objectGuid, scope, frame), expectedOriginal.orElseThrow());
                        });
                return null;
            });
        }

        @Override
        public Optional<AnimationAttribute> timeRemappingAttribute(
                final String objectGuid, final AnimationFormScope scope) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            Objects.requireNonNull(scope, "scope");
            return EditorHostThread.dispatch("Cubism form animation time remapping read", () -> {
                core.requireCurrent();
                final Object keyForms = findKeyForms(objectGuid, scope);
                if (keyForms == null) {
                    return Optional.empty();
                }
                final Object attr = core.handles().formKeyFormsTimeRemapping().invoke(keyForms);
                if (attr == null) {
                    return Optional.empty();
                }
                return Optional.of(EditorAnimationTimelineAccess.projectAttribute(
                        core, attr, "FormEdit", false, false, trackSource, sceneSource, fileContent, true));
            });
        }

        @Override
        public Optional<Boolean> isSameTopology(final String objectGuid, final AnimationFormScope scope) {
            final UUID uuid = parseObjectGuid(objectGuid);
            Objects.requireNonNull(scope, "scope");
            return EditorHostThread.dispatch("Cubism form animation topology check", () -> {
                core.requireCurrent();
                final Object paramGuid =
                        core.resolver.construct("cubism.editor-model.param-controllable-guid.create", uuid);
                final boolean isLocal = scope == AnimationFormScope.LOCAL;
                return readTopologyMatched(paramGuid, isLocal);
            });
        }

        @Override
        public Optional<List<AnimationFormPoint>> interpolatedForm(
                final String objectGuid, final AnimationFormScope scope, final int frame) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            Objects.requireNonNull(scope, "scope");
            return EditorHostThread.dispatch("Cubism form animation interpolated form read", () -> {
                core.requireCurrent();
                final Object keyForms = findKeyForms(objectGuid, scope);
                if (keyForms == null) {
                    return Optional.empty();
                }
                final Object interpolated =
                        core.handles().formKeyFormsInterpolatedForm().invoke(keyForms, frame, null);
                if (interpolated == null) {
                    return Optional.empty();
                }
                return Optional.of(readFormPoints(interpolated));
            });
        }

        @Override
        public Optional<AnimationFormState> interpolatedFormState(
                final String objectGuid, final AnimationFormScope scope, final int frame) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            Objects.requireNonNull(scope, "scope");
            return EditorHostThread.dispatch("Cubism form animation interpolated form state read", () -> {
                core.requireCurrent();
                final Object keyForms = findKeyForms(objectGuid, scope);
                if (keyForms == null) {
                    return Optional.empty();
                }
                final Object interpolated =
                        core.handles().formKeyFormsInterpolatedForm().invoke(keyForms, frame, null);
                return readFormState(interpolated);
            });
        }

        private Optional<AnimationFormState> readFormState(final Object form) {
            if (form == null) {
                return Optional.empty();
            }
            final List<AnimationFormPoint> points = readFormPoints(form);
            final boolean isDrawable = core.handles().drawableFormClass().isInstance(form);
            final boolean isDeformer = core.handles().deformerFormClass().isInstance(form);
            final boolean isRotation = core.handles().rotationFormClass().isInstance(form);
            final boolean isArtPath = core.handles().artPathFormClass().isInstance(form);

            final Optional<Integer> drawOrder = isDrawable
                    ? Optional.of(core.intValue(
                            core.handles().drawableFormDrawOrder().invoke(form), "Form animation drawOrder"))
                    : Optional.empty();

            final Optional<Float> opacity;
            final Optional<Color> multiplyColor;
            final Optional<Color> screenColor;
            if (isDrawable) {
                opacity = Optional.of(clampUnitIfNear(core.floatValue(
                        core.handles().drawableFormOpacity().invoke(form), "Form animation drawable opacity")));
                multiplyColor = readOptionalFloatColor(
                        core.handles().drawableFormMultiplyColor().invoke(form));
                screenColor = readOptionalFloatColor(
                        core.handles().drawableFormScreenColor().invoke(form));
            } else if (isDeformer) {
                opacity = Optional.of(clampUnitIfNear(core.floatValue(
                        core.handles().deformerFormOpacity().invoke(form), "Form animation deformer opacity")));
                multiplyColor = readOptionalFloatColor(
                        core.handles().deformerFormMultiplyColor().invoke(form));
                screenColor = readOptionalFloatColor(
                        core.handles().deformerFormScreenColor().invoke(form));
            } else {
                opacity = Optional.empty();
                multiplyColor = Optional.empty();
                screenColor = Optional.empty();
            }

            final Optional<RotationDeformerForm> rotation =
                    isRotation ? Optional.of(readRotationForm(form)) : Optional.empty();
            final Optional<List<ArtPathPoint>> artPathPoints =
                    isArtPath ? Optional.of(readArtPathPoints(form)) : Optional.empty();

            return Optional.of(new AnimationFormState(
                    points, drawOrder, opacity, multiplyColor, screenColor, rotation, artPathPoints));
        }

        private Optional<Color> readOptionalFloatColor(final Object nativeColor) {
            if (nativeColor == null) {
                return Optional.empty();
            }
            return Optional.of(readFloatColor(nativeColor));
        }

        private Color readFloatColor(final Object nativeColor) {
            final float red = clampUnitIfNear(
                    core.floatValue(core.handles().floatColorRed().invoke(nativeColor), "Form animation color red"));
            final float green = clampUnitIfNear(core.floatValue(
                    core.handles().floatColorGreen().invoke(nativeColor), "Form animation color green"));
            final float blue = clampUnitIfNear(
                    core.floatValue(core.handles().floatColorBlue().invoke(nativeColor), "Form animation color blue"));
            final float alpha = clampUnitIfNear(core.floatValue(
                    core.handles().floatColorAlpha().invoke(nativeColor), "Form animation color alpha"));
            return new Color(red, green, blue, alpha);
        }

        private RotationDeformerForm readRotationForm(final Object form) {
            final float angle =
                    core.floatValue(core.handles().rotationFormAngle().invoke(form), "Form animation rotation angle");
            final float originX = core.floatValue(
                    core.handles().rotationFormOriginX().invoke(form), "Form animation rotation originX");
            final float originY = core.floatValue(
                    core.handles().rotationFormOriginY().invoke(form), "Form animation rotation originY");
            final float scale =
                    core.floatValue(core.handles().rotationFormScale().invoke(form), "Form animation rotation scale");
            final boolean reflectedX =
                    Boolean.TRUE.equals(core.handles().rotationFormReflectX().invoke(form));
            final boolean reflectedY =
                    Boolean.TRUE.equals(core.handles().rotationFormReflectY().invoke(form));
            return new RotationDeformerForm(angle, originX, originY, scale, reflectedX, reflectedY);
        }

        private List<ArtPathPoint> readArtPathPoints(final Object form) {
            final List<?> nativePoints = core.list(
                    core.handles().artPathFormPositions().invoke(form), "Form animation ArtPath control points");
            final List<ArtPathPoint> result = new ArrayList<>(nativePoints.size());
            for (Object nativePoint : nativePoints) {
                core.requireInstance(
                        "cubism.editor-model.art-path-point.class",
                        nativePoint,
                        "Form animation ArtPath control point type is invalid.");
                final Object rawPointId = core.handles().artPathPointId().invoke(nativePoint);
                final Optional<String> pointId;
                if (rawPointId == null) {
                    pointId = Optional.empty();
                } else if (rawPointId instanceof String text) {
                    final String trimmed = text.trim();
                    pointId = trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
                } else {
                    final String extracted = core.guidValue(rawPointId, "Form animation ArtPath point id")
                            .trim();
                    pointId = extracted.isEmpty() ? Optional.empty() : Optional.of(extracted);
                }
                final Object curvePos =
                        core.handles().artPathPointCurvePosition().invoke(nativePoint);
                final Object vec = core.handles().splineCurvePointPoint().invoke(curvePos);
                final float x = core.floatValue(core.handles().vectorX().invoke(vec), "Form animation ArtPath point x");
                final float y = core.floatValue(core.handles().vectorY().invoke(vec), "Form animation ArtPath point y");
                final float width = Math.max(
                        0.0f,
                        core.floatValue(
                                core.handles().artPathPointWidth().invoke(nativePoint),
                                "Form animation ArtPath point width"));
                final float opacity = clampUnitIfNear(core.floatValue(
                        core.handles().artPathPointOpacity().invoke(nativePoint),
                        "Form animation ArtPath point opacity"));
                final Object nativeColor = core.handles().artPathPointColor().invoke(nativePoint);
                final Color color = readFloatColor(nativeColor);
                final boolean corner =
                        Boolean.TRUE.equals(core.handles().artPathPointCorner().invoke(nativePoint));
                result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
            }
            return List.copyOf(result);
        }

        private void writeFloatColor(final Object nativeColor, final Color color, final String label) {
            if (nativeColor == null) {
                throw new IllegalStateException("Cubism form " + label + " instance is null.");
            }
            core.handles().floatColorSetRed().invoke(nativeColor, color.red());
            core.handles().floatColorSetGreen().invoke(nativeColor, color.green());
            core.handles().floatColorSetBlue().invoke(nativeColor, color.blue());
            core.handles().floatColorSetAlpha().invoke(nativeColor, color.alpha());
        }

        private void writeRotationForm(final Object targetForm, final RotationDeformerForm rotation) {
            core.handles().rotationFormSetAngle().invoke(targetForm, rotation.angle());
            core.handles().rotationFormSetOriginX().invoke(targetForm, rotation.originX());
            core.handles().rotationFormSetOriginY().invoke(targetForm, rotation.originY());
            core.handles().rotationFormSetScale().invoke(targetForm, rotation.scale());
            core.handles().rotationFormSetReflectX().invoke(targetForm, rotation.reflectedX());
            core.handles().rotationFormSetReflectY().invoke(targetForm, rotation.reflectedY());
        }

        private void writeArtPathPoints(final List<?> nativePoints, final List<ArtPathPoint> artPathPoints) {
            for (int i = 0; i < artPathPoints.size(); i++) {
                final Object nativePoint = nativePoints.get(i);
                final ArtPathPoint point = artPathPoints.get(i);
                final Object curvePos =
                        core.handles().artPathPointCurvePosition().invoke(nativePoint);
                final Object vec = core.resolver.construct(
                        "cubism.editor-model.vector.create",
                        point.position().x(),
                        point.position().y());
                core.handles().splineCurvePointSetPoint().invoke(curvePos, vec);
                core.handles().artPathPointSetWidth().invoke(nativePoint, point.width());
                core.handles().artPathPointSetOpacity().invoke(nativePoint, point.opacity());
                final Object nativeColor = core.handles().artPathPointColor().invoke(nativePoint);
                writeFloatColor(nativeColor, point.color(), "artPathPoint.color");
                core.handles().artPathPointSetCorner().invoke(nativePoint, point.corner());
            }
        }

        private static void validatePatchCompatibility(
                final AnimationFormPatch patch,
                final boolean isDrawable,
                final boolean isDeformer,
                final boolean isRotation,
                final boolean isArtPath) {
            if (patch.drawOrder().isPresent() && !isDrawable) {
                throw new IllegalArgumentException(
                        "drawOrder is only supported on drawable Form Animation targets (ArtMesh/ArtPath).");
            }
            if (patch.opacity().isPresent() && !isDrawable && !isDeformer) {
                throw new IllegalArgumentException(
                        "opacity is only supported on drawable or deformer Form Animation targets.");
            }
            if (patch.multiplyColor().isPresent() && !isDrawable && !isDeformer) {
                throw new IllegalArgumentException(
                        "multiplyColor is only supported on drawable or deformer Form Animation targets.");
            }
            if (patch.screenColor().isPresent() && !isDrawable && !isDeformer) {
                throw new IllegalArgumentException(
                        "screenColor is only supported on drawable or deformer Form Animation targets.");
            }
            if (patch.rotation().isPresent() && !isRotation) {
                throw new IllegalArgumentException(
                        "rotation is only supported on RotationDeformer Form Animation targets.");
            }
            if (patch.artPathPoints().isPresent() && !isArtPath) {
                throw new IllegalArgumentException(
                        "artPathPoints is only supported on ArtPath Form Animation targets.");
            }
        }

        static final float UNIT_CLAMP_EPSILON = 1e-5f;
        static final float FLOAT_CHANNEL_TOLERANCE = 1e-4f;
        static final double POINT_COORDINATE_TOLERANCE = 1e-4;

        private AnimationFormKeyframe projectKeyframe(
                final int frame, final Object targetForm, final Object originalForm) {
            final Optional<AnimationFormState> targetState = readFormState(targetForm);
            final Optional<AnimationFormState> originalState = readFormState(originalForm);
            final List<AnimationFormPoint> points =
                    targetState.map(AnimationFormState::points).orElseGet(List::of);
            final List<AnimationFormPoint> originalPoints =
                    originalState.map(AnimationFormState::points).orElseGet(List::of);
            return new AnimationFormKeyframe(frame, points, originalPoints, targetState, originalState);
        }

        private static void validatePointsAndArtPathConsistency(
                final List<AnimationFormPoint> points, final List<ArtPathPoint> artPathPoints) {
            if (points.size() != artPathPoints.size()) {
                throw new IllegalArgumentException("points count (" + points.size()
                        + ") must match artPathPoints count (" + artPathPoints.size()
                        + ") when both are supplied.");
            }
            for (int i = 0; i < points.size(); i++) {
                final AnimationFormPoint point = points.get(i);
                final Point2 artPos = artPathPoints.get(i).position();
                if (Math.abs(point.x() - artPos.x()) > POINT_COORDINATE_TOLERANCE
                        || Math.abs(point.y() - artPos.y()) > POINT_COORDINATE_TOLERANCE) {
                    throw new IllegalArgumentException(
                            "points and artPathPoints positions must match when both are supplied (mismatch at index "
                                    + i + ").");
                }
            }
        }

        static float clampUnitIfNear(final float value) {
            if (value < 0.0f && value > -UNIT_CLAMP_EPSILON) {
                return 0.0f;
            }
            if (value > 1.0f && value < 1.0f + UNIT_CLAMP_EPSILON) {
                return 1.0f;
            }
            return value;
        }

        private boolean matchesFormPatch(final Object targetForm, final AnimationFormPatch patch) {
            final Optional<AnimationFormState> actualOpt = readFormState(targetForm);
            if (actualOpt.isEmpty()) {
                return false;
            }
            final AnimationFormState actual = actualOpt.orElseThrow();
            if (patch.points().isPresent()
                    && !pointsClose(actual.points(), patch.points().orElseThrow())) {
                return false;
            }
            if (patch.drawOrder().isPresent() && !actual.drawOrder().equals(patch.drawOrder())) {
                return false;
            }
            if (patch.opacity().isPresent()
                    && (actual.opacity().isEmpty()
                            || Math.abs(actual.opacity().orElseThrow()
                                            - patch.opacity().orElseThrow())
                                    > FLOAT_CHANNEL_TOLERANCE)) {
                return false;
            }
            if (patch.multiplyColor().isPresent()
                    && (actual.multiplyColor().isEmpty()
                            || !colorClose(
                                    actual.multiplyColor().orElseThrow(),
                                    patch.multiplyColor().orElseThrow()))) {
                return false;
            }
            if (patch.screenColor().isPresent()
                    && (actual.screenColor().isEmpty()
                            || !colorClose(
                                    actual.screenColor().orElseThrow(),
                                    patch.screenColor().orElseThrow()))) {
                return false;
            }
            if (patch.rotation().isPresent()
                    && (actual.rotation().isEmpty()
                            || !rotationClose(
                                    actual.rotation().orElseThrow(),
                                    patch.rotation().orElseThrow()))) {
                return false;
            }
            if (patch.artPathPoints().isPresent()
                    && (actual.artPathPoints().isEmpty()
                            || !artPathPointsClose(
                                    actual.artPathPoints().orElseThrow(),
                                    patch.artPathPoints().orElseThrow()))) {
                return false;
            }
            return true;
        }

        private boolean matchesFormState(final Object targetForm, final AnimationFormState expected) {
            final Optional<AnimationFormState> actualOpt = readFormState(targetForm);
            if (actualOpt.isEmpty()) {
                return false;
            }
            final AnimationFormState actual = actualOpt.orElseThrow();
            if (!pointsClose(actual.points(), expected.points())) {
                return false;
            }
            if (!actual.drawOrder().equals(expected.drawOrder())) {
                return false;
            }
            if (!optionalClose(
                    actual.opacity(), expected.opacity(), (a, b) -> Math.abs(a - b) <= FLOAT_CHANNEL_TOLERANCE)) {
                return false;
            }
            if (!optionalClose(actual.multiplyColor(), expected.multiplyColor(), ProjectedFormAnimation::colorClose)) {
                return false;
            }
            if (!optionalClose(actual.screenColor(), expected.screenColor(), ProjectedFormAnimation::colorClose)) {
                return false;
            }
            if (!optionalClose(actual.rotation(), expected.rotation(), ProjectedFormAnimation::rotationClose)) {
                return false;
            }
            if (!optionalClose(
                    actual.artPathPoints(), expected.artPathPoints(), ProjectedFormAnimation::artPathPointsClose)) {
                return false;
            }
            return true;
        }

        private static <T> boolean optionalClose(
                final Optional<T> actual, final Optional<T> expected, final java.util.function.BiPredicate<T, T> eq) {
            if (actual.isPresent() != expected.isPresent()) {
                return false;
            }
            return actual.isEmpty() || eq.test(actual.orElseThrow(), expected.orElseThrow());
        }

        private static boolean pointsClose(
                final List<AnimationFormPoint> actualPoints, final List<AnimationFormPoint> expectedPoints) {
            if (actualPoints.size() != expectedPoints.size()) {
                return false;
            }
            for (int i = 0; i < expectedPoints.size(); i++) {
                final AnimationFormPoint expected = expectedPoints.get(i);
                final AnimationFormPoint actual = actualPoints.get(i);
                if (Math.abs(actual.x() - expected.x()) > POINT_COORDINATE_TOLERANCE
                        || Math.abs(actual.y() - expected.y()) > POINT_COORDINATE_TOLERANCE) {
                    return false;
                }
            }
            return true;
        }

        private static boolean colorClose(final Color actual, final Color expected) {
            return Math.abs(actual.red() - expected.red()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.green() - expected.green()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.blue() - expected.blue()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.alpha() - expected.alpha()) <= FLOAT_CHANNEL_TOLERANCE;
        }

        private static boolean rotationClose(final RotationDeformerForm actual, final RotationDeformerForm expected) {
            return Math.abs(actual.angle() - expected.angle()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.originX() - expected.originX()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.originY() - expected.originY()) <= FLOAT_CHANNEL_TOLERANCE
                    && Math.abs(actual.scale() - expected.scale()) <= FLOAT_CHANNEL_TOLERANCE
                    && actual.reflectedX() == expected.reflectedX()
                    && actual.reflectedY() == expected.reflectedY();
        }

        private static boolean artPathPointsClose(
                final List<ArtPathPoint> actualPoints, final List<ArtPathPoint> expectedPoints) {
            if (actualPoints.size() != expectedPoints.size()) {
                return false;
            }
            for (int i = 0; i < expectedPoints.size(); i++) {
                final ArtPathPoint actual = actualPoints.get(i);
                final ArtPathPoint expected = expectedPoints.get(i);
                if (Math.abs(actual.position().x() - expected.position().x()) > FLOAT_CHANNEL_TOLERANCE
                        || Math.abs(actual.position().y() - expected.position().y()) > FLOAT_CHANNEL_TOLERANCE
                        || Math.abs(actual.width() - expected.width()) > FLOAT_CHANNEL_TOLERANCE
                        || Math.abs(actual.opacity() - expected.opacity()) > FLOAT_CHANNEL_TOLERANCE
                        || !colorClose(actual.color(), expected.color())
                        || actual.corner() != expected.corner()) {
                    return false;
                }
            }
            return true;
        }

        private Object findKeyForms(final String objectGuid, final AnimationFormScope scope) {
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object rawMap = core.handles().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
            if (!(rawMap instanceof Map<?, ?> map)) {
                return null;
            }
            for (Object keyForms : map.values()) {
                if (keyForms == null) {
                    continue;
                }
                final String candidateGuid = core.guidValue(
                        core.handles().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
                if (objectGuid.equals(candidateGuid)) {
                    return keyForms;
                }
            }
            return null;
        }

        private Object findKeyframeEntry(final String objectGuid, final AnimationFormScope scope, final int frame) {
            final Object keyForms = findKeyForms(objectGuid, scope);
            if (keyForms != null) {
                for (Object entry : core.list(
                        core.handles().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                    if (entry == null) {
                        continue;
                    }
                    final int entryFrame =
                            core.intValue(core.handles().formFramePos().invoke(entry), "Form animation keyframe pos");
                    if (entryFrame == frame) {
                        return entry;
                    }
                }
            }
            throw new IllegalArgumentException(
                    "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
        }

        private boolean hasFormKeyframe(final String objectGuid, final AnimationFormScope scope, final int frame) {
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object rawMap = core.handles().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
            if (!(rawMap instanceof Map<?, ?> map)) {
                return false;
            }
            for (Object keyForms : map.values()) {
                if (keyForms == null) {
                    continue;
                }
                final String candidateGuid = core.guidValue(
                        core.handles().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
                if (!objectGuid.equals(candidateGuid)) {
                    continue;
                }
                for (Object entry : core.list(
                        core.handles().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                    if (entry == null) {
                        continue;
                    }
                    final int entryFrame =
                            core.intValue(core.handles().formFramePos().invoke(entry), "Form animation keyframe pos");
                    if (entryFrame == frame) {
                        return core.handles().formFrameTargetForm().invoke(entry) != null;
                    }
                }
            }
            return false;
        }

        private Object findTargetForm(final String objectGuid, final AnimationFormScope scope, final int frame) {
            final boolean isLocal = scope == AnimationFormScope.LOCAL;
            final Object rawMap = core.handles().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
            if (!(rawMap instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException(
                        "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
            }
            for (Object keyForms : map.values()) {
                if (keyForms == null) {
                    continue;
                }
                final String candidateGuid = core.guidValue(
                        core.handles().formKeyFormsGuid().invoke(keyForms), "Form animation object guid");
                if (!objectGuid.equals(candidateGuid)) {
                    continue;
                }
                for (Object entry : core.list(
                        core.handles().formKeyFormsKeyframes().invoke(keyForms), "Form animation keyframes")) {
                    if (entry == null) {
                        continue;
                    }
                    final int entryFrame =
                            core.intValue(core.handles().formFramePos().invoke(entry), "Form animation keyframe pos");
                    if (entryFrame == frame) {
                        final Object targetForm =
                                core.handles().formFrameTargetForm().invoke(entry);
                        if (targetForm == null) {
                            throw core.unavailable("Form animation target form is unavailable.");
                        }
                        return targetForm;
                    }
                }
            }
            throw new IllegalArgumentException(
                    "Form animation keyframe not found for object " + objectGuid + " at frame " + frame);
        }

        private static UUID parseObjectGuid(final String objectGuid) {
            if (objectGuid == null || objectGuid.isBlank()) {
                throw new IllegalArgumentException("objectGuid must be non-blank");
            }
            try {
                return UUID.fromString(objectGuid);
            } catch (final IllegalArgumentException failure) {
                throw new IllegalArgumentException("objectGuid must be a valid UUID: " + objectGuid, failure);
            }
        }
    }

    /**
     * Rejects a nested scene reference that cannot be resolved inside the same animation document
     * and rejects a scene track that would reference its own containing scene.
     *
     * <p>Both failures would otherwise leave a dangling reference or a reference cycle that the
     * host cannot render or undo predictably.</p>
     */
    private static void requireBindableSceneReference(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding) {
        if (kind != AnimationTrackKind.SCENE || !(binding instanceof AnimationTrackAssetBinding.SceneReference ref)) {
            return;
        }
        final String targetSceneGuid = ref.sceneGuid();
        final String ownerSceneGuid =
                core.guidValue(core.handles().sceneSourceGuid().invoke(sceneSource), "Editor animation scene guid");
        if (targetSceneGuid.equals(ownerSceneGuid)) {
            throw new IllegalArgumentException(
                    "A nested scene track cannot reference its own scene: " + targetSceneGuid);
        }
        for (Object sceneDocument : core.list(
                core.handles().animationFileContentSceneDocs().invoke(fileContent),
                "Editor animation scene documents")) {
            if (!core.handles().sceneDocumentClass().isInstance(sceneDocument)) {
                continue;
            }
            final Object candidate = core.handles().sceneDocumentSceneSource().invoke(sceneDocument);
            if (candidate == null) {
                continue;
            }
            final String candidateGuid =
                    core.guidValue(core.handles().sceneSourceGuid().invoke(candidate), "Editor animation scene guid");
            if (targetSceneGuid.equals(candidateGuid)) {
                return;
            }
        }
        throw new IllegalArgumentException("Animation scene not found in this document: " + targetSceneGuid);
    }

    private static void validateTrackAssetBinding(
            final AnimationTrackKind kind, final AnimationTrackAssetBinding binding) {
        switch (kind) {
            case SOUND, IMAGE, GUIDE_IMAGE, LIVE2D_MODEL, MOC3 -> {
                if (!(binding instanceof AnimationTrackAssetBinding.FileAsset)) {
                    throw new IllegalArgumentException("Track kind " + kind + " requires a FileAsset binding.");
                }
            }
            case TEXT -> {
                if (!(binding instanceof AnimationTrackAssetBinding.TextAsset)) {
                    throw new IllegalArgumentException("Track kind TEXT requires a TextAsset binding.");
                }
            }
            case SCENE -> {
                if (!(binding instanceof AnimationTrackAssetBinding.SceneReference)) {
                    throw new IllegalArgumentException("Track kind SCENE requires a SceneReference binding.");
                }
            }
            case GROUP, OTHER ->
                throw new IllegalArgumentException("Track kind " + kind + " does not support asset binding.");
        }
    }

    private static File resolveBindingFile(final AnimationTrackAssetBinding binding) {
        if (binding instanceof AnimationTrackAssetBinding.FileAsset fileAsset) {
            final Path path = EditorTrackAssetGrantBridge.resolveReadFile(fileAsset.file());
            if (path == null) {
                throw new IllegalArgumentException(
                        "File grant is invalid, revoked, wrong mode, or not a readable regular file.");
            }
            return path.toFile();
        }
        return null;
    }

    private static void applyTrackAssetBinding(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final Object trackSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding,
            final File resolvedFile,
            final boolean isInitialBinding) {
        switch (kind) {
            case SOUND -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-sound.create", resolvedFile);
                final Object movieInfo = sceneMovieInfo(core, sceneSource);
                if (isInitialBinding || core.handles().trackSourceSoundEffect().invoke(trackSource) == null) {
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackSoundSetMovie().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackSoundReplaceResource().invoke(trackSource, resource);
                    final Object rawDuration =
                            core.handles().trackSoundResourceDuration().invoke(trackSource, movieInfo);
                    if (rawDuration instanceof Integer duration && duration > 0) {
                        core.handles().trackSourceSetDuration().invoke(trackSource, duration);
                    }
                }
            }
            case IMAGE -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-image.create", resolvedFile);
                if (isInitialBinding || core.handles().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackImageSetImage().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackImageReplaceResource().invoke(trackSource, resource);
                }
            }
            case GUIDE_IMAGE -> {
                final Object resource = core.resolver.construct(
                        "cubism.editor-model.resource-linked-guide-images.create", resolvedFile);
                if (isInitialBinding || core.handles().trackSourceVisualEffect().invoke(trackSource) == null) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackGuideImageSetGuideImages().invoke(trackSource, resource, movieInfo, center);
                } else {
                    core.handles().trackGuideImageReplaceResource().invoke(trackSource, resource);
                }
                ensureGuideImageEffect(core, trackSource);
            }
            case LIVE2D_MODEL -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-model.create", resolvedFile);
                core.handles().trackModelSetModel().invoke(trackSource, resource);
            }
            case MOC3 -> {
                final Object resource =
                        core.resolver.construct("cubism.editor-model.resource-linked-moc3.create", resolvedFile);
                core.handles().trackMoc3SetMoc3().invoke(trackSource, resource);
            }
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final String text = textAsset.text();
                final Object existingLayer = core.handles().trackTextTextLayer().invoke(trackSource);
                final boolean hasVisual =
                        core.handles().trackSourceVisualEffect().invoke(trackSource) != null;
                if (isInitialBinding || existingLayer == null || !hasVisual) {
                    final Object layer = core.handles().textLayerCreateSample().invokeStatic(text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(core, layer, textAsset.style().get());
                    }
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    core.handles().trackTextSetTextLayer().invoke(trackSource, layer);
                    core.handles().trackTextSetLayout().invoke(trackSource, movieInfo, center);
                } else {
                    core.handles().textLayerSetText().invoke(existingLayer, text);
                    if (textAsset.style().isPresent()) {
                        applyTextStyleToLayer(
                                core, existingLayer, textAsset.style().get());
                    } else {
                        core.handles().textLayerSetDirty().invoke(existingLayer);
                    }
                    core.handles().trackSourceSetDirty().invoke(trackSource);
                }
            }
            case SCENE -> {
                final AnimationTrackAssetBinding.SceneReference sceneReference =
                        (AnimationTrackAssetBinding.SceneReference) binding;
                final String targetSceneGuid = sceneReference.sceneGuid();
                final Object sceneGuid =
                        core.resolver.construct("cubism.editor-model.scene-guid.from-string", targetSceneGuid);
                core.handles().trackSceneReplaceScene().invoke(trackSource, sceneGuid, sceneReference.resetEffects());
            }
            case GROUP, OTHER ->
                throw new IllegalArgumentException("Track kind " + kind + " does not support asset binding.");
        }
    }

    private static boolean verifyTrackAssetBinding(
            final EditorTimelineAccessCore core,
            final Object trackSource,
            final AnimationTrackKind kind,
            final AnimationTrackAssetBinding binding) {
        return switch (kind) {
            case TEXT -> {
                final AnimationTrackAssetBinding.TextAsset textAsset = (AnimationTrackAssetBinding.TextAsset) binding;
                final Object textLayer = core.handles().trackTextTextLayer().invoke(trackSource);
                final Object visualEffect =
                        core.handles().trackSourceVisualEffect().invoke(trackSource);
                yield core.handles().trackTextClass().isInstance(trackSource)
                        && visualEffect != null
                        && textLayer != null
                        && textAsset
                                .text()
                                .equals(core.handles().textLayerText().invoke(textLayer))
                        && (textAsset.style().isEmpty()
                                || matchesTextStyle(
                                        core, textLayer, textAsset.style().get()));
            }
            case SCENE -> {
                final String expectedSceneGuid = ((AnimationTrackAssetBinding.SceneReference) binding).sceneGuid();
                final Object rawGuid =
                        core.handles().trackSceneResourceSceneGuid().invoke(trackSource);
                yield rawGuid != null
                        && expectedSceneGuid.equals(core.guidValue(rawGuid, "Editor animation track scene guid"));
            }
            case LIVE2D_MODEL ->
                core.handles().trackModelClass().isInstance(trackSource)
                        && core.handles().trackModelModel().invoke(trackSource) != null;
            case MOC3 ->
                core.handles().trackMoc3Class().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null;
            case SOUND ->
                core.handles().trackSoundClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceSoundEffect().invoke(trackSource) != null;
            case IMAGE ->
                core.handles().trackImageClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceVisualEffect().invoke(trackSource) != null;
            case GUIDE_IMAGE ->
                core.handles().trackGuideImageClass().isInstance(trackSource)
                        && core.handles().trackSourceGuid().invoke(trackSource) != null
                        && core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackGuideImageGuideImageEffect().invoke(trackSource) != null;
            case GROUP, OTHER -> false;
        };
    }

    private static boolean verifyTrackDefaultInvariants(
            final EditorTimelineAccessCore core, final Object trackSource, final AnimationTrackKind kind) {
        return switch (kind) {
            case IMAGE ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation image track duration")
                                > 0;
            case SOUND ->
                core.handles().trackSourceSoundEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation sound track duration")
                                > 0;
            case TEXT ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackTextTextLayer().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation text track duration")
                                > 0;
            case GUIDE_IMAGE ->
                core.handles().trackSourceVisualEffect().invoke(trackSource) != null
                        && core.handles().trackGuideImageGuideImageEffect().invoke(trackSource) != null
                        && core.intValue(
                                        core.handles().trackSourceDuration().invoke(trackSource),
                                        "Editor animation guide image track duration")
                                > 0;
            case GROUP, LIVE2D_MODEL, MOC3, SCENE -> true;
            case OTHER -> false;
        };
    }

    private static void applyTextStyleToLayer(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle style) {
        core.handles().textLayerSetFontSize().invoke(textLayer, style.fontSize());
        final Font font = new Font(style.fontName(), style.fontStyle(), Math.max(1, Math.round(style.fontSize())));
        core.handles().textLayerSetFont().invoke(textLayer, font);
        core.handles().textLayerSetFillColor().invoke(textLayer, createLdColor(core, style.fillColor()));
        core.handles().textLayerSetDrawColor().invoke(textLayer, createLdColor(core, style.strokeColor()));
        core.handles().textLayerSetStrokeWidth().invoke(textLayer, style.strokeWidth());
        core.handles().textLayerSetLineFeed().invoke(textLayer, style.lineFeed());
        core.handles().textLayerSetVerticalLine().invoke(textLayer, style.verticalLine());
        core.handles()
                .textLayerSetTextAlign()
                .invoke(textLayer, style.textAlign().hostCode());
        core.handles().textLayerSetCap().invoke(textLayer, style.cap());
        core.handles().textLayerSetJoin().invoke(textLayer, style.join());
        core.handles().textLayerSetMiterLimit().invoke(textLayer, style.miterLimit());
        core.handles().textLayerSetDirty().invoke(textLayer);
    }

    private static boolean matchesTextStyle(
            final EditorTimelineAccessCore core, final Object textLayer, final AnimationTextStyle expected) {
        final AnimationTextStyle actual = EditorAnimationTimelineAccess.readTextStyle(core, textLayer);
        return expected.fontName().equals(actual.fontName())
                && expected.fontStyle() == actual.fontStyle()
                && Float.compare(expected.fontSize(), actual.fontSize()) == 0
                && colorsMatchQuantized(expected.fillColor(), actual.fillColor())
                && colorsMatchQuantized(expected.strokeColor(), actual.strokeColor())
                && Float.compare(expected.strokeWidth(), actual.strokeWidth()) == 0
                && Float.compare(expected.lineFeed(), actual.lineFeed()) == 0
                && expected.verticalLine() == actual.verticalLine()
                && expected.textAlign() == actual.textAlign()
                && expected.cap() == actual.cap()
                && expected.join() == actual.join()
                && Float.compare(expected.miterLimit(), actual.miterLimit()) == 0;
    }

    private static Object createLdColor(final EditorTimelineAccessCore core, final Color color) {
        return core.resolver.construct(
                "cubism.editor-model.ld-color.create-rgba",
                quantizeChannel(color.red()),
                quantizeChannel(color.green()),
                quantizeChannel(color.blue()),
                quantizeChannel(color.alpha()));
    }

    private static boolean colorsMatchQuantized(final Color expected, final Color actual) {
        return quantizeChannel(expected.red()) == quantizeChannel(actual.red())
                && quantizeChannel(expected.green()) == quantizeChannel(actual.green())
                && quantizeChannel(expected.blue()) == quantizeChannel(actual.blue())
                && quantizeChannel(expected.alpha()) == quantizeChannel(actual.alpha());
    }

    private static int quantizeChannel(final float channel) {
        return Math.max(0, Math.min(255, Math.round(channel * 255.0f)));
    }

    private static Object sceneMovieInfo(final EditorTimelineAccessCore core, final Object sceneSource) {
        final Object info = core.handles().sceneSourceMovieInfo().invoke(sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", info, "Editor animation scene movie info is invalid.");
        return info;
    }

    private static Object sceneCenter(final EditorTimelineAccessCore core, final Object movieInfo) {
        final Object center = core.handles().movieInfoCenter().invoke(movieInfo);
        core.requireInstance("cubism.editor-model.vector2.class", center, "Editor animation scene center is invalid.");
        return center;
    }

    private static int defaultTrackDurationFrames(final EditorTimelineAccessCore core, final Object movieInfo) {
        final double fps =
                core.doubleValue(core.handles().movieInfoFps().invoke(movieInfo), "Editor animation scene fps");
        return Math.max(1, (int) Math.round(fps));
    }

    private static void setupDefaultVisualHandler(
            final EditorTimelineAccessCore core, final Object trackSource, final Object sceneSource) {
        final Object movieInfo = sceneMovieInfo(core, sceneSource);
        final Object center = sceneCenter(core, movieInfo);
        final Object zero = core.resolver.construct("cubism.editor-model.vector2.create", 0.0f, 0.0f);
        final Object one = core.resolver.construct("cubism.editor-model.vector2.create", 1.0f, 1.0f);
        core.handles().trackSourceSetupVisualHandler().invoke(trackSource, center, zero, one);
    }

    private static void ensureGuideImageEffect(final EditorTimelineAccessCore core, final Object trackSource) {
        final Object existing = core.handles().trackGuideImageGuideImageEffect().invoke(trackSource);
        if (existing != null) {
            return;
        }
        final Object effect =
                core.resolver.construct("cubism.editor-model.effect-guide-image-default.create", trackSource);
        core.handles().trackGuideImageSetGuideImageEffect().invoke(trackSource, effect);
        final Object effectManager = core.handles().trackSourceEffectManager().invoke(trackSource);
        if (effectManager != null) {
            core.handles().effectManagerAddEffect().invoke(effectManager, effect);
        }
    }

    private static boolean containsTrack(
            final EditorTimelineAccessCore core, final Object groupTrack, final Object targetTrack) {
        final String targetGuid =
                core.guidValue(core.handles().trackSourceGuid().invoke(targetTrack), "Editor animation track guid");
        return findDirectChildByGuid(core, groupTrack, targetGuid) != null;
    }

    private static Object createTrack(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final AnimationTrackKind kind,
            final String trackName,
            final boolean forBoundCreation) {
        return switch (kind) {
            case GROUP -> {
                final Object trackGuid = core.resolver.construct("cubism.editor-model.track-guid.create");
                yield core.resolver.construct(
                        "cubism.editor-model.track-group.create", sceneSource, trackName, trackGuid);
            }
            case LIVE2D_MODEL ->
                core.resolver.construct("cubism.editor-model.track-model.create", sceneSource, trackName);
            case MOC3 -> core.resolver.construct("cubism.editor-model.track-moc3.create", sceneSource, trackName);
            case SCENE -> initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-scene.create", trackName);
            case IMAGE -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    core.handles()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case GUIDE_IMAGE -> {
                final Object track = initializeSimpleTrack(
                        core, sceneSource, "cubism.editor-model.track-guide-image.create", trackName);
                if (!forBoundCreation) {
                    setupDefaultVisualHandler(core, track, sceneSource);
                    final Object emptyResource =
                            core.resolver.construct("cubism.editor-model.resource-linked-guide-images.create-empty");
                    core.handles().trackGuideImageReplaceResource().invoke(track, emptyResource);
                    ensureGuideImageEffect(core, track);
                    core.handles()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case TEXT -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-text.create", trackName);
                if (!forBoundCreation) {
                    final Object movieInfo = sceneMovieInfo(core, sceneSource);
                    final Object center = sceneCenter(core, movieInfo);
                    final Object textLayer =
                            core.handles().textLayerCreateSample().invokeStatic("");
                    core.handles().trackTextSetTextLayer().invoke(track, textLayer);
                    core.handles().trackTextSetLayout().invoke(track, movieInfo, center);
                }
                yield track;
            }
            case SOUND -> {
                final Object track =
                        initializeSimpleTrack(core, sceneSource, "cubism.editor-model.track-sound.create", trackName);
                if (!forBoundCreation) {
                    core.handles().trackSourceSetupSoundHandler().invoke(track);
                    core.handles()
                            .trackSourceSetDuration()
                            .invoke(track, defaultTrackDurationFrames(core, sceneMovieInfo(core, sceneSource)));
                }
                yield track;
            }
            case OTHER -> throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        };
    }

    private static Object initializeSimpleTrack(
            final EditorTimelineAccessCore core,
            final Object sceneSource,
            final String constructorAlias,
            final String trackName) {
        final Object track = core.resolver.construct(constructorAlias);
        final Object trackGuid = core.resolver.construct("cubism.editor-model.track-guid.create");
        core.handles().trackSourceSetGuid().invoke(track, trackGuid);
        core.handles().trackSourceSetName().invoke(track, trackName);
        core.handles().trackSourceSetup().invoke(track, sceneSource);
        return track;
    }

    private static Object findDirectChildByGuid(
            final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children")) {
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
        }
        return null;
    }

    private static Object findTrackByGuid(
            final EditorTimelineAccessCore core, final Object groupTrack, final String guid) {
        for (Object child : core.list(
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children")) {
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (guid.equals(childGuid)) {
                return child;
            }
            if (core.handles().trackGroupClass().isInstance(child)) {
                final Object nested = findTrackByGuid(core, child, guid);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static void reorderChildInGroup(
            final EditorTimelineAccessCore core,
            final Object sceneDocument,
            final Object groupTrack,
            final String childTrackGuid,
            final int targetIndex,
            final String label) {
        final List<?> children = core.list(
                core.handles().trackGroupChildren().invoke(groupTrack), "Editor animation group track children");
        Object target = null;
        int currentIndex = -1;
        for (int i = 0; i < children.size(); i++) {
            final Object child = children.get(i);
            final String childGuid =
                    core.guidValue(core.handles().trackSourceGuid().invoke(child), "Editor animation track guid");
            if (childTrackGuid.equals(childGuid)) {
                target = child;
                currentIndex = i;
                break;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("Animation track not found: " + childTrackGuid);
        }
        if (targetIndex >= children.size()) {
            throw new IllegalArgumentException("targetIndex out of bounds: " + targetIndex);
        }
        if (currentIndex == targetIndex) {
            return;
        }
        final Object movedTrack = target;
        core.write(
                sceneDocument,
                groupTrack,
                label,
                () -> {
                    core.handles().trackGroupRemoveChild().invoke(groupTrack, movedTrack, Boolean.TRUE);
                    core.handles().trackGroupAddChild().invoke(groupTrack, movedTrack, targetIndex, Boolean.TRUE);
                },
                () -> {
                    final List<?> updated = core.list(
                            core.handles().trackGroupChildren().invoke(groupTrack),
                            "Editor animation group track children");
                    return targetIndex < updated.size() && updated.get(targetIndex) == movedTrack;
                });
    }

    static final class ProjectedAttribute implements AnimationAttribute {

        private final EditorTimelineAccessCore core;
        private final Object attribute;
        private final Object trackSource;
        private final Object sceneSource;
        private final Object fileContent;
        private final String id;
        private final String name;
        private final String guid;
        private final String effectId;
        private final Optional<ParameterId> parameterId;
        private final Optional<PartId> partId;
        private final AnimationAttributeKind kind;
        private final boolean active;
        private final boolean editable;
        private final List<AnimationKeyframe> keyframes;
        private final boolean invalidateFormAnimationOnMutation;

        ProjectedAttribute(
                final EditorTimelineAccessCore core,
                final Object attribute,
                final Object trackSource,
                final Object sceneSource,
                final Object fileContent,
                final String id,
                final String name,
                final String guid,
                final String effectId,
                final Optional<ParameterId> parameterId,
                final Optional<PartId> partId,
                final AnimationAttributeKind kind,
                final boolean active,
                final boolean editable,
                final List<AnimationKeyframe> keyframes) {
            this(
                    core,
                    attribute,
                    trackSource,
                    sceneSource,
                    fileContent,
                    id,
                    name,
                    guid,
                    effectId,
                    parameterId,
                    partId,
                    kind,
                    active,
                    editable,
                    keyframes,
                    false);
        }

        ProjectedAttribute(
                final EditorTimelineAccessCore core,
                final Object attribute,
                final Object trackSource,
                final Object sceneSource,
                final Object fileContent,
                final String id,
                final String name,
                final String guid,
                final String effectId,
                final Optional<ParameterId> parameterId,
                final Optional<PartId> partId,
                final AnimationAttributeKind kind,
                final boolean active,
                final boolean editable,
                final List<AnimationKeyframe> keyframes,
                final boolean invalidateFormAnimationOnMutation) {
            this.core = core;
            this.attribute = attribute;
            this.trackSource = trackSource;
            this.sceneSource = sceneSource;
            this.fileContent = fileContent;
            this.id = id;
            this.name = name;
            this.guid = guid;
            this.effectId = effectId;
            this.parameterId = parameterId;
            this.partId = partId;
            this.kind = kind;
            this.active = active;
            this.editable = editable;
            this.keyframes = keyframes;
            this.invalidateFormAnimationOnMutation = invalidateFormAnimationOnMutation;
        }

        private Runnable attributeMutation(final Runnable mutation) {
            if (!invalidateFormAnimationOnMutation) {
                return mutation;
            }
            return () -> {
                mutation.run();
                AnimationBakingBridge.invalidateForFormAnimationMutation(trackSource);
            };
        }

        @Override
        public String id() {
            return id;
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
        public String effectId() {
            return effectId;
        }

        @Override
        public Optional<ParameterId> parameterId() {
            return parameterId;
        }

        @Override
        public Optional<PartId> partId() {
            return partId;
        }

        @Override
        public AnimationAttributeKind kind() {
            return kind;
        }

        @Override
        public boolean active() {
            return active;
        }

        @Override
        public void setActive(final boolean active) {
            core.requireWriteAuthorization();
            EditorHostThread.dispatch("Cubism animation attribute active write", () -> {
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        attribute,
                        "Turboism: Set Animation Attribute Active",
                        attributeMutation(() -> core.handles().attrSetActive().invoke(attribute, active)),
                        () -> core.flag(
                                        core.handles().attrActive().invoke(attribute),
                                        "Editor animation attribute active")
                                == active);
                return null;
            });
        }

        @Override
        public boolean editable() {
            return editable;
        }

        @Override
        public void setEditable(final boolean editable) {
            core.requireWriteAuthorization();
            EditorHostThread.dispatch("Cubism animation attribute editable write", () -> {
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                core.write(
                        sceneDocument,
                        attribute,
                        "Turboism: Set Animation Attribute Editable",
                        attributeMutation(
                                () -> core.handles().attrSetFreezeMode().invoke(attribute, !editable)),
                        () -> core.flag(
                                        core.handles().attrEditable().invoke(attribute),
                                        "Editor animation attribute editable")
                                == editable);
                return null;
            });
        }

        @Override
        public List<AnimationKeyframe> keyframes() {
            return keyframes;
        }

        @Override
        public void setKeyframe(final int frame, final double value) {
            EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
                setKeyframeOnEdt(frame, value);
                return null;
            });
        }

        private void setKeyframeOnEdt(final int frame, final double value) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("keyframe value must be finite");
            }
            validateScalarWritable();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Keyframe",
                    attributeMutation(() -> core.handles().attrSetValueAuto().invoke(attribute, frame, value)),
                    () -> matchesScalarKeyframe(frame, value));
        }

        @Override
        public int setKeyframes(final Map<Integer, Double> keyframesByFrame) {
            Objects.requireNonNull(keyframesByFrame, "keyframesByFrame");
            final Map<Integer, Double> validated = new LinkedHashMap<>(keyframesByFrame.size());
            for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
                final Integer frame = Objects.requireNonNull(entry.getKey(), "frame");
                final Double value = Objects.requireNonNull(entry.getValue(), "value");
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("keyframe value must be finite");
                }
                validated.put(frame, value);
            }
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe batch write", () -> setKeyframesOnEdt(validated));
        }

        private int setKeyframesOnEdt(final Map<Integer, Double> keyframesByFrame) {
            validateScalarWritable();
            if (keyframesByFrame.isEmpty()) {
                return 0;
            }
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Keyframes",
                    attributeMutation(() -> {
                        for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
                            core.handles().attrSetValueAuto().invoke(attribute, entry.getKey(), entry.getValue());
                        }
                    }),
                    () -> {
                        for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
                            if (!matchesScalarKeyframe(entry.getKey(), entry.getValue())) {
                                return false;
                            }
                        }
                        return true;
                    });
            return keyframesByFrame.size();
        }

        Object nativeAttribute() {
            return attribute;
        }

        Object trackSource() {
            return trackSource;
        }

        boolean invalidatesFormAnimation() {
            return invalidateFormAnimationOnMutation;
        }

        @Override
        public AnimationIntervalCapabilities intervalCapabilities() {
            final boolean mutable = kind == AnimationAttributeKind.FLOAT
                    && EditorHostThread.dispatch(
                            "Cubism animation attribute capability read",
                            () -> core.mutableSequence(attribute) != null);
            return AnimationIntervalCapabilities.evaluate(kind, active, editable, mutable);
        }

        @Override
        public AnimationIntervalCapabilities intervalCapabilities(final int startFrame, final int endFrame) {
            final boolean mutable = kind == AnimationAttributeKind.FLOAT
                    && EditorHostThread.dispatch(
                            "Cubism animation attribute capability read",
                            () -> core.mutableSequence(attribute) != null);
            return AnimationIntervalCapabilities.evaluateInterval(
                    kind, active, editable, mutable, startFrame, endFrame);
        }

        void validateScalarWritable() {
            if (kind == AnimationAttributeKind.POINT) {
                throw new IllegalArgumentException("point attributes require x/y keyframe values");
            }
            requireWritableAttribute();
        }

        @Override
        public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
            EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
                setKeyframeOnEdt(frame, value, curveType);
                return null;
            });
        }

        private void setKeyframeOnEdt(final int frame, final double value, final AnimationCurveType curveType) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("keyframe value must be finite");
            }
            Objects.requireNonNull(curveType, "curveType");
            if (kind != AnimationAttributeKind.FLOAT) {
                throw new IllegalArgumentException("curve types only apply to float attributes");
            }
            requireWritableAttribute();
            if (core.mutableSequence(attribute) == null) {
                throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
            }
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object curveConstant = core.curveTypeConstant(curveType);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Keyframe",
                    attributeMutation(() -> core.setFloatKeyframeWithCurveType(attribute, frame, value, curveConstant)),
                    () -> matchesScalarKeyframe(frame, value) && matchesCurveType(frame, curveConstant));
        }

        @Override
        public void setKeyframe(final int frame, final float x, final float y) {
            EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
                setKeyframeOnEdt(frame, x, y);
                return null;
            });
        }

        private void setKeyframeOnEdt(final int frame, final float x, final float y) {
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("keyframe coordinates must be finite");
            }
            if (kind != AnimationAttributeKind.POINT) {
                throw new IllegalArgumentException("x/y keyframes only apply to point attributes");
            }
            requireWritableAttribute();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Keyframe",
                    attributeMutation(() -> core.handles().attrPtSetValueAuto().invoke(attribute, frame, x, y)),
                    () -> matchesPointKeyframe(frame, x, y));
        }

        @Override
        public void removeKeyframe(final int frame) {
            EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
                removeKeyframeOnEdt(frame);
                return null;
            });
        }

        private void removeKeyframeOnEdt(final int frame) {
            if (!core.keyframeFrames(attribute).contains(frame)) {
                return;
            }
            requireWritableAttribute();
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Remove Animation Keyframe",
                    attributeMutation(() -> core.handles().attrRemoveValueAuto().invoke(attribute, frame)),
                    () -> !core.keyframeFrames(attribute).contains(frame));
        }

        @Override
        public int offsetKeyframes(final int frameDelta) {
            if (frameDelta == 0) {
                return keyframes.size();
            }
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write",
                    () -> transformKeyframes(
                            frame -> frame + frameDelta, KeyData::shiftedTo, "Turboism: Offset Animation Keyframes"));
        }

        @Override
        public int scaleKeyframeTimes(final double factor, final int originFrame) {
            if (!Double.isFinite(factor) || factor <= 0.0) {
                throw new IllegalArgumentException("scale factor must be positive and finite");
            }
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write",
                    () -> transformKeyframes(
                            frame -> originFrame + (int) Math.round((frame - originFrame) * factor),
                            (key, newFrame) -> key.scaledTo(newFrame, originFrame, factor),
                            "Turboism: Scale Animation Keyframe Times"));
        }

        @Override
        public int quantizeKeyframes(final int stepFrames) {
            if (stepFrames <= 0) {
                throw new IllegalArgumentException("step must be positive");
            }
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write",
                    () -> transformKeyframes(
                            frame -> (int) (Math.round(frame / (double) stepFrames) * stepFrames),
                            KeyData::shiftedTo,
                            "Turboism: Quantize Animation Keyframes"));
        }

        @Override
        public int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write", () -> copyKeyframesFromOnEdt(source, replace));
        }

        private int copyKeyframesFromOnEdt(final AnimationAttribute source, final boolean replace) {
            Objects.requireNonNull(source, "source");
            if (!(source instanceof ProjectedAttribute projected)) {
                throw new IllegalArgumentException("source attribute must come from an Editor animation timeline");
            }
            if (projected.kind != kind) {
                throw new IllegalArgumentException(
                        "source attribute kind " + projected.kind + " does not match " + kind);
            }
            requireWritableAttribute();
            final List<KeyData> sourceKeys = projected.captureKeys();
            if (sourceKeys.isEmpty() && !replace) {
                return 0;
            }
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Copy Animation Keyframes",
                    attributeMutation(() -> replaceKeys(sourceKeys, replace)),
                    () -> matchesKeyFrames(sourceKeys, replace));
            return sourceKeys.size();
        }

        @Override
        public int applyCurveType(final AnimationCurveType curveType) {
            Objects.requireNonNull(curveType, "curveType");
            return applyCurveType(curveType, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }

        @Override
        public int applyCurveType(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write", () -> applyCurveTypeOnEdt(curveType, fromFrame, toFrame));
        }

        private int applyCurveTypeOnEdt(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
            Objects.requireNonNull(curveType, "curveType");
            if (fromFrame > toFrame) {
                throw new IllegalArgumentException("fromFrame must be <= toFrame");
            }
            if (kind != AnimationAttributeKind.FLOAT) {
                throw new IllegalArgumentException("curve types only apply to float attributes");
            }
            requireWritableAttribute();
            final Object sequence = core.mutableSequence(attribute);
            if (sequence == null) {
                throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
            }
            final List<Integer> targets = new ArrayList<>();
            for (int frame : core.keyframeFrames(attribute)) {
                if (frame >= fromFrame && frame <= toFrame) {
                    targets.add(frame);
                }
            }
            if (targets.isEmpty()) {
                return 0;
            }
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object curveConstant = core.curveTypeConstant(curveType);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Apply Animation Curve Type",
                    attributeMutation(() -> {
                        for (int frame : targets) {
                            core.handles().mutableSequenceSetCurveType().invoke(sequence, frame, curveConstant);
                        }
                    }),
                    () -> {
                        for (int frame : targets) {
                            if (!matchesCurveType(sequence, frame, curveConstant)) {
                                return false;
                            }
                        }
                        return true;
                    });
            return targets.size();
        }

        @Override
        public void setBezierHandles(
                final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
            if (inHandle == null && outHandle == null) {
                throw new IllegalArgumentException("at least one of inHandle or outHandle must be non-null");
            }
            EditorHostThread.dispatch("Cubism animation bezier handle write", () -> {
                setBezierHandlesOnEdt(frame, inHandle, outHandle);
                return null;
            });
        }

        private void setBezierHandlesOnEdt(
                final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
            if (kind != AnimationAttributeKind.FLOAT) {
                throw new IllegalArgumentException("bezier handles only apply to float attributes");
            }
            requireWritableAttribute();
            final Object sequence = core.mutableSequence(attribute);
            if (sequence == null) {
                throw new IllegalStateException("Editor animation attribute sequence is not mutable.");
            }
            final Object existingPoint = core.handles().mutableSequencePoint().invoke(sequence, frame);
            if (existingPoint == null) {
                throw new IllegalArgumentException("No keyframe exists at frame " + frame);
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-point.class",
                    existingPoint,
                    "Editor animation bezier point is invalid.");
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Set Animation Bezier Handles",
                    attributeMutation(() -> {
                        final Object point =
                                core.handles().mutableSequencePoint().invoke(sequence, frame);
                        if (point == null) {
                            throw new IllegalStateException(
                                    "Keyframe disappeared before bezier handle write at frame " + frame);
                        }
                        core.requireInstance(
                                "cubism.editor-model.bezier-point.class",
                                point,
                                "Editor animation bezier point is invalid.");
                        if (inHandle != null) {
                            restoreHandle(
                                    core.handles().bezierPointPrev().invoke(point),
                                    new HandleData(inHandle.frame(), inHandle.value(), inHandle.corner()));
                        }
                        if (outHandle != null) {
                            restoreHandle(
                                    core.handles().bezierPointNext().invoke(point),
                                    new HandleData(outHandle.frame(), outHandle.value(), outHandle.corner()));
                        }
                        core.handles().mutableSequenceForceUpdate().invoke(sequence);
                    }),
                    () -> matchesBezierHandles(sequence, frame, inHandle, outHandle));
        }

        @Override
        public void recordKeyframe(final int frame, final AnimationCurveType curveType) {
            EditorHostThread.dispatch("Cubism animation keyframe write", () -> {
                recordKeyframeOnEdt(frame, curveType);
                return null;
            });
        }

        private void recordKeyframeOnEdt(final int frame, final AnimationCurveType curveType) {
            Objects.requireNonNull(curveType, "curveType");
            core.requireEvalAuthorization();
            requireWritableAttribute();
            final Object parameterSet = modelParameterSet();
            final double value = evaluatedParameterValue(parameterSet);
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object curveConstant = core.curveTypeConstant(curveType);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Record Animation Keyframe",
                    attributeMutation(() -> core.setFloatKeyframeWithCurveType(attribute, frame, value, curveConstant)),
                    () -> matchesScalarKeyframe(frame, value) && matchesCurveType(frame, curveConstant));
        }

        @Override
        public int bakeEvaluated(
                final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
            return EditorHostThread.dispatch(
                    "Cubism animation keyframe write",
                    () -> bakeEvaluatedOnEdt(fromFrame, toFrame, stepFrames, curveType));
        }

        private int bakeEvaluatedOnEdt(
                final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
            Objects.requireNonNull(curveType, "curveType");
            if (fromFrame > toFrame) {
                throw new IllegalArgumentException("fromFrame must be <= toFrame");
            }
            if (stepFrames <= 0) {
                throw new IllegalArgumentException("step must be positive");
            }
            core.requireEvalAuthorization();
            requireWritableAttribute();
            final Object sceneInstance = firstSceneInstance();
            final Object parameterSet = modelParameterSet(sceneInstance);
            final Object rootTrack = core.handles().sceneInstanceRootTrack().invoke(sceneInstance);
            final Object time = currentTime(sceneInstance);
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            final Object viewContext = viewContext(sceneDocument);
            final Object flags = core.resolver.construct("cubism.editor-model.eval-flags.create", Boolean.FALSE);
            final int originalFrame =
                    core.intValue(core.handles().sceneTimeFrame().invoke(time), "Editor animation scene time");
            final List<BakedSample> samples = new ArrayList<>();
            try {
                for (long frame = fromFrame; frame <= toFrame; frame += stepFrames) {
                    core.handles().sceneTimeSetFrame().invoke(time, (int) frame);
                    core.handles().trackInstanceUpdate().invoke(rootTrack, viewContext, time, flags);
                    samples.add(new BakedSample((int) frame, evaluatedParameterValue(parameterSet)));
                }
            } finally {
                core.handles().sceneTimeSetFrame().invoke(time, originalFrame);
            }
            final Object curveConstant = core.curveTypeConstant(curveType);
            core.write(
                    sceneDocument,
                    attribute,
                    "Turboism: Bake Evaluated Keyframes",
                    attributeMutation(() -> {
                        for (BakedSample sample : samples) {
                            core.setFloatKeyframeWithCurveType(
                                    attribute, sample.frame(), sample.value(), curveConstant);
                        }
                    }),
                    () -> {
                        for (BakedSample sample : samples) {
                            if (!matchesScalarKeyframe(sample.frame(), sample.value())) {
                                return false;
                            }
                        }
                        return true;
                    });
            return samples.size();
        }

        /** First live instance of the scene this attribute animates. */
        private Object firstSceneInstance() {
            final List<?> instances = core.list(
                    core.handles().sceneSourceSceneInstances().invoke(sceneSource), "Editor animation scene instances");
            for (Object instance : instances) {
                if (core.handles().sceneInstanceClass().isInstance(instance)) {
                    return instance;
                }
            }
            throw new IllegalStateException("Editor animation scene has no live instance.");
        }

        private Object currentTime(final Object instance) {
            final Object time = core.handles().sceneInstanceCurrentTime().invoke(instance);
            if (time == null) {
                throw core.unavailable("Editor animation scene time is invalid.");
            }
            return time;
        }

        /** Evaluated model parameter set on this attribute's track instance. */
        private Object modelParameterSet() {
            return modelParameterSet(firstSceneInstance());
        }

        private Object modelParameterSet(final Object sceneInstance) {
            if (parameterId.isEmpty()) {
                throw new IllegalStateException("Editor animation attribute " + id + " carries no model parameter.");
            }
            for (Object trackInstance : core.list(
                    core.handles().sceneInstanceAllTracks().invoke(sceneInstance),
                    "Editor animation track instances")) {
                if (!core.handles().trackModelInstanceClass().isInstance(trackInstance)) {
                    continue;
                }
                if (core.handles().trackInstanceSource().invoke(trackInstance) == trackSource) {
                    final Object modelInstance =
                            core.handles().trackModelInstanceModelInstance().invoke(trackInstance);
                    if (modelInstance == null) {
                        throw new IllegalStateException("Editor animation track has no live model instance.");
                    }
                    return core.handles().modelParameterSet().invoke(modelInstance);
                }
            }
            throw new IllegalStateException("Editor animation track has no live model instance.");
        }

        /** Current evaluated value of this attribute's bound parameter. */
        private double evaluatedParameterValue(final Object parameterSet) {
            final String wanted = parameterId.orElseThrow().value();
            for (Object parameter : core.list(
                    core.handles().parameterSetParameters().invoke(parameterSet),
                    "Editor animation evaluated parameters")) {
                final Object parameterIdValue = core.handles().parameterId().invoke(parameter);
                if (wanted.equals(core.text(
                        core.handles().idValue().invoke(parameterIdValue), "Editor animation parameter id"))) {
                    return core.doubleValue(
                            core.handles().parameterValue().invoke(parameter), "Editor animation parameter value");
                }
            }
            throw new IllegalStateException("Editor animation parameter " + wanted + " is not evaluated.");
        }

        private Object viewContext(final Object sceneDocument) {
            final List<?> contexts = core.list(
                    core.handles().sceneDocumentViewContexts().invoke(sceneDocument),
                    "Editor animation scene view contexts");
            if (contexts.isEmpty()) {
                throw new IllegalStateException("Editor animation scene has no open view context.");
            }
            return contexts.get(0);
        }

        /**
         * Re-keys every frame through {@code mapping} inside one undo step,
         * preserving values, curve types, and stored bezier handles. Handles are
         * remapped by {@code remap}: translations shift them by the keyframe
         * delta while scaling applies the same affine transform as keyframes.
         */
        private int transformKeyframes(
                final java.util.function.IntUnaryOperator mapping, final KeyframeRemap remap, final String label) {
            requireWritableAttribute();
            final List<KeyData> source = captureKeys();
            if (source.isEmpty()) {
                return 0;
            }
            final List<KeyData> mapped = new ArrayList<>(source.size());
            for (KeyData key : source) {
                mapped.add(remap.apply(key, mapping.applyAsInt(key.frame())));
            }
            mapped.sort(Comparator.comparingInt(KeyData::frame));
            final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
            core.write(
                    sceneDocument,
                    attribute,
                    label,
                    attributeMutation(() -> {
                        for (KeyData key : source) {
                            core.handles().attrRemoveValueAuto().invoke(attribute, key.frame());
                        }
                        insertKeys(mapped);
                    }),
                    () -> matchesKeyFrames(mapped, true));
            return mapped.size();
        }

        boolean matchesScalarKeyframe(final int frame, final double expectedValue) {
            if (!core.keyframeFrames(attribute).contains(frame)) {
                return false;
            }
            final double actual = core.scalarValue(attribute, frame);
            if (kind == AnimationAttributeKind.INTEGER) {
                return Math.round(actual) == Math.round(expectedValue);
            }
            return Math.abs(actual - expectedValue) <= 1e-4;
        }

        boolean matchesPointKeyframe(final int frame, final float expectedX, final float expectedY) {
            if (!core.keyframeFrames(attribute).contains(frame)) {
                return false;
            }
            final float[] actual = core.pointValueOf(attribute, frame);
            return Float.compare(actual[0], expectedX) == 0 && Float.compare(actual[1], expectedY) == 0;
        }

        boolean matchesCurveType(final int frame, final Object expectedCurveConstant) {
            final Object sequence = core.mutableSequence(attribute);
            return sequence != null && matchesCurveType(sequence, frame, expectedCurveConstant);
        }

        private boolean matchesCurveType(final Object sequence, final int frame, final Object expectedCurveConstant) {
            return core.handles().mutableSequenceCurveType().invoke(sequence, frame) == expectedCurveConstant;
        }

        private boolean matchesKeyFrames(final List<KeyData> expectedKeys, final boolean exactReplace) {
            final List<Integer> actualFrames = core.keyframeFrames(attribute);
            if (exactReplace) {
                final java.util.HashSet<Integer> expectedFrameSet = new java.util.HashSet<>();
                for (KeyData key : expectedKeys) {
                    expectedFrameSet.add(key.frame());
                }
                if (actualFrames.size() != expectedFrameSet.size()) {
                    return false;
                }
            }
            for (KeyData key : expectedKeys) {
                if (!actualFrames.contains(key.frame())) {
                    return false;
                }
            }
            return true;
        }

        private boolean matchesBezierHandles(
                final Object sequence,
                final int frame,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle) {
            final Object point = core.handles().mutableSequencePoint().invoke(sequence, frame);
            if (point == null) {
                return false;
            }
            if (inHandle != null) {
                final HandleData actualIn =
                        handleData(core, core.handles().bezierPointPrev().invoke(point));
                if (!matchesHandle(actualIn, inHandle)) {
                    return false;
                }
            }
            if (outHandle != null) {
                final HandleData actualOut =
                        handleData(core, core.handles().bezierPointNext().invoke(point));
                if (!matchesHandle(actualOut, outHandle)) {
                    return false;
                }
            }
            return true;
        }

        private static boolean matchesHandle(final HandleData actual, final AnimationBezierHandle expected) {
            return actual != null
                    && Float.compare(actual.frame(), expected.frame()) == 0
                    && Math.abs(actual.value() - expected.value()) <= 1e-4
                    && actual.corner() == expected.corner();
        }

        private void replaceKeys(final List<KeyData> keys, final boolean replace) {
            if (replace) {
                for (int frame : core.keyframeFrames(attribute)) {
                    core.handles().attrRemoveValueAuto().invoke(attribute, frame);
                }
            }
            insertKeys(keys);
        }

        private void insertKeys(final List<KeyData> keys) {
            final boolean handles =
                    kind == AnimationAttributeKind.FLOAT && keys.stream().anyMatch(KeyData::hasHandles);
            for (KeyData key : keys) {
                insertKey(key);
            }
            if (handles) {
                restoreHandles(keys);
                core.handles().mutableSequenceForceUpdate().invoke(core.mutableSequence(attribute));
            }
        }

        private void insertKey(final KeyData key) {
            switch (kind) {
                case FLOAT -> {
                    if (key.curveType() != null) {
                        core.setFloatKeyframeWithCurveType(
                                attribute, key.frame(), key.value(), core.curveTypeConstant(key.curveType()));
                    } else {
                        core.handles().attrSetValueAuto().invoke(attribute, key.frame(), key.value());
                    }
                }
                case INTEGER -> core.handles().attrISetValueAuto().invoke(attribute, key.frame(), key.value());
                case POINT ->
                    core.handles().attrPtSetValueAuto().invoke(attribute, key.frame(), key.pointX(), key.pointY());
                default ->
                    throw new IllegalStateException(
                            "Editor animation attribute kind " + kind + " does not carry keys.");
            }
        }

        /** Re-applies stored bezier handles onto the freshly inserted keys. */
        private void restoreHandles(final List<KeyData> keys) {
            final Object sequence = core.mutableSequence(attribute);
            if (sequence == null) {
                return;
            }
            for (KeyData key : keys) {
                if (!key.hasHandles()) {
                    continue;
                }
                final Object point = core.handles().mutableSequencePoint().invoke(sequence, key.frame());
                if (point == null) {
                    continue;
                }
                core.requireInstance(
                        "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
                restoreHandle(core.handles().bezierPointPrev().invoke(point), key.inHandle());
                restoreHandle(core.handles().bezierPointNext().invoke(point), key.outHandle());
            }
        }

        private void restoreHandle(final Object controlPoint, final HandleData handle) {
            if (controlPoint == null || handle == null) {
                return;
            }
            core.requireInstance(
                    "cubism.editor-model.bezier-ctrl-point.class",
                    controlPoint,
                    "Editor animation bezier control point is invalid.");
            core.handles().bezierCtrlPointSetPos().invoke(controlPoint, handle.frame());
            core.handles().bezierCtrlPointSetValue().invoke(controlPoint, handle.value());
            core.handles().bezierCtrlPointSetCorner().invoke(controlPoint, handle.corner());
        }

        /** Snapshots this attribute's live keys for move/copy transforms. */
        private List<KeyData> captureKeys() {
            final Object sequence = kind == AnimationAttributeKind.FLOAT ? core.mutableSequence(attribute) : null;
            final List<KeyData> keys = new ArrayList<>();
            for (int frame : core.keyframeFrames(attribute)) {
                final double value;
                final float[] point;
                if (kind == AnimationAttributeKind.POINT) {
                    value = Double.NaN;
                    point = core.pointValueOf(attribute, frame);
                } else {
                    value = core.scalarValue(attribute, frame);
                    point = null;
                }
                final AnimationCurveType curveType;
                final HandleData inHandle;
                final HandleData outHandle;
                if (sequence != null) {
                    curveType = core.curveType(
                            core.handles().mutableSequenceCurveType().invoke(sequence, frame));
                    final Object bezier = core.handles().mutableSequencePoint().invoke(sequence, frame);
                    if (bezier == null) {
                        inHandle = null;
                        outHandle = null;
                    } else {
                        core.requireInstance(
                                "cubism.editor-model.bezier-point.class",
                                bezier,
                                "Editor animation bezier point is invalid.");
                        inHandle = handleData(
                                core, core.handles().bezierPointPrev().invoke(bezier));
                        outHandle = handleData(
                                core, core.handles().bezierPointNext().invoke(bezier));
                    }
                } else {
                    curveType = null;
                    inHandle = null;
                    outHandle = null;
                }
                keys.add(new KeyData(
                        frame,
                        value,
                        point == null ? 0.0F : point[0],
                        point == null ? 0.0F : point[1],
                        curveType,
                        inHandle,
                        outHandle));
            }
            return keys;
        }

        @Override
        public OptionalInt fadeInMillis() {
            return readFadeOption("cubism.editor-model.attr.option-key-fade-in-msec");
        }

        @Override
        public OptionalInt fadeOutMillis() {
            return readFadeOption("cubism.editor-model.attr.option-key-fade-out-msec");
        }

        @Override
        public void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
            Objects.requireNonNull(fadeInMillis, "fadeInMillis");
            Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
            validateFadeMillis("fadeInMillis", fadeInMillis);
            validateFadeMillis("fadeOutMillis", fadeOutMillis);
            EditorHostThread.dispatch("Cubism animation attribute fade write", () -> {
                requireWritableAttribute();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final String inKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-in-msec");
                final String outKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-out-msec");
                core.write(
                        sceneDocument,
                        attribute,
                        "Turboism: Set Attribute Fade",
                        attributeMutation(() -> {
                            writeFadeOptionOnEdt(inKey, fadeInMillis);
                            writeFadeOptionOnEdt(outKey, fadeOutMillis);
                        }),
                        () -> fadeInMillis.equals(readFadeOptionOnEdt(inKey))
                                && fadeOutMillis.equals(readFadeOptionOnEdt(outKey)));
                return null;
            });
        }

        @Override
        public void setFadeInMillis(final OptionalInt fadeInMillis) {
            Objects.requireNonNull(fadeInMillis, "fadeInMillis");
            validateFadeMillis("fadeInMillis", fadeInMillis);
            EditorHostThread.dispatch("Cubism animation attribute fade-in write", () -> {
                requireWritableAttribute();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final String inKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-in-msec");
                core.write(
                        sceneDocument,
                        attribute,
                        "Turboism: Set Attribute Fade-In",
                        attributeMutation(() -> writeFadeOptionOnEdt(inKey, fadeInMillis)),
                        () -> fadeInMillis.equals(readFadeOptionOnEdt(inKey)));
                return null;
            });
        }

        @Override
        public void setFadeOutMillis(final OptionalInt fadeOutMillis) {
            Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
            validateFadeMillis("fadeOutMillis", fadeOutMillis);
            EditorHostThread.dispatch("Cubism animation attribute fade-out write", () -> {
                requireWritableAttribute();
                final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
                final String outKey = fadeOptionKey("cubism.editor-model.attr.option-key-fade-out-msec");
                core.write(
                        sceneDocument,
                        attribute,
                        "Turboism: Set Attribute Fade-Out",
                        attributeMutation(() -> writeFadeOptionOnEdt(outKey, fadeOutMillis)),
                        () -> fadeOutMillis.equals(readFadeOptionOnEdt(outKey)));
                return null;
            });
        }

        private OptionalInt readFadeOption(final String keyFieldAlias) {
            return EditorHostThread.dispatch("Cubism animation attribute fade read", () -> {
                core.requireCurrent();
                core.requireInstance(
                        "cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
                final String key = fadeOptionKey(keyFieldAlias);
                return readFadeOptionOnEdt(key);
            });
        }

        private OptionalInt readFadeOptionOnEdt(final String key) {
            final Object raw = core.handles().attrGetOptionParam().invoke(attribute, key);
            if (raw == null) {
                return OptionalInt.empty();
            }
            if (raw instanceof Number number) {
                return OptionalInt.of(number.intValue());
            }
            throw core.unavailable("Editor animation attribute fade option value is invalid.");
        }

        private String fadeOptionKey(final String keyFieldAlias) {
            return core.text(
                    core.handles().fadeOptionKeyHandle(keyFieldAlias).readStatic(),
                    "Editor animation attribute fade option key");
        }

        private void writeFadeOptionOnEdt(final String key, final OptionalInt millis) {
            if (millis.isPresent()) {
                core.handles().attrSetOptionParam().invoke(attribute, key, millis.getAsInt());
                return;
            }
            final Object optionMap = core.handles().attrOptionParam().read(attribute);
            if (optionMap instanceof Map<?, ?> map) {
                map.remove(key);
            }
        }

        private static void validateFadeMillis(final String name, final OptionalInt millis) {
            if (millis.isPresent() && millis.getAsInt() < 0) {
                throw new IllegalArgumentException(name + " must be >= 0, got: " + millis.getAsInt());
            }
        }

        private void requireWritableAttribute() {
            core.requireWriteAuthorization();
            core.requireCurrent();
            core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
            final Object attrTrack = core.handles().attrTrack().invoke(attribute);
            if (invalidateFormAnimationOnMutation) {
                if (attrTrack != null && attrTrack != trackSource) {
                    throw new IllegalStateException(
                            "Editor animation attribute reference is stale for the active scene.");
                }
            } else if (attrTrack != trackSource) {
                throw new IllegalStateException("Editor animation attribute reference is stale for the active scene.");
            }
            if (!core.flag(core.handles().attrEditable().invoke(attribute), "Editor animation attribute editability")) {
                throw new IllegalStateException("Editor animation attribute is not editable.");
            }
            if (kind == AnimationAttributeKind.FLOAT
                    && core.flag(
                            core.handles().attrFReadOnly().invoke(attribute),
                            "Editor animation attribute read-only flag")) {
                throw new IllegalStateException("Editor animation attribute is read-only.");
            }
        }
    }

    /** Re-keys one captured keyframe onto {@code newFrame}, remapping handles. */
    interface KeyframeRemap {
        KeyData apply(KeyData key, int newFrame);
    }

    /** Live keyframe snapshot used by move/copy transforms. */
    record KeyData(
            int frame,
            double value,
            float pointX,
            float pointY,
            AnimationCurveType curveType,
            HandleData inHandle,
            HandleData outHandle) {
        boolean hasHandles() {
            return inHandle != null || outHandle != null;
        }

        /** Translates the key and its handles by the same frame delta. */
        KeyData shiftedTo(final int newFrame) {
            final double delta = newFrame - (double) frame;
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.shifted(delta),
                    outHandle == null ? null : outHandle.shifted(delta));
        }

        /** Scales the key position and its handle times around the origin. */
        KeyData scaledTo(final int newFrame, final int originFrame, final double factor) {
            return new KeyData(
                    newFrame,
                    value,
                    pointX,
                    pointY,
                    curveType,
                    inHandle == null ? null : inHandle.scaled(originFrame, factor),
                    outHandle == null ? null : outHandle.scaled(originFrame, factor));
        }
    }

    /** Buffered sample captured during phase 1 of {@code bakeEvaluatedOnEdt}. */
    record BakedSample(int frame, double value) {}

    /** Stored bezier control point values used to rebuild handles. */
    record HandleData(float frame, double value, boolean corner) {
        HandleData shifted(final double delta) {
            return new HandleData((float) (frame + delta), value, corner);
        }

        HandleData scaled(final int originFrame, final double factor) {
            return new HandleData((float) (originFrame + ((double) frame - originFrame) * factor), value, corner);
        }
    }
}
