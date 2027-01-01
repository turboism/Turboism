package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.event.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.io.File;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Lifecycle-guarded track-list, freeze, and dimension write helpers extracted from
 * {@link ProjectedScene}.
 */
final class ProjectedSceneWriteSupport {

    private ProjectedSceneWriteSupport() {}

    static void rename(final ProjectedScene scene, final String newName) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            Objects.requireNonNull(newName, "name");
            if (newName.isBlank()) {
                throw new IllegalArgumentException("scene name must be non-blank");
            }
            final EditorTimelineAccessCore core = scene.core;
            core.requireWriteAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_NAME,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        core.writeWithSceneBasicDataUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Rename Animation Scene",
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetSceneName()
                                        .invoke(scene.sceneSource, newName),
                                () -> newName.equals(core.handles()
                                        .sceneMovie()
                                        .sceneSourceSceneName()
                                        .invoke(scene.sceneSource)));
                        return null;
                    });
        });
    }

    static void seekTo(final ProjectedScene scene, final int frame) {
        EditorHostThread.dispatch("Cubism animation playback", () -> {
            final EditorTimelineAccessCore core = scene.core;
            core.requirePlaybackAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_PLAYBACK_FRAME,
                    Optional.empty(),
                    OptionalInt.of(frame),
                    OptionalInt.of(frame),
                    () -> {
                        for (Object instance : scene.sceneInstances()) {
                            core.handles()
                                    .sceneMovie()
                                    .sceneTimeSetFrame()
                                    .invoke(scene.currentTime(instance), frame);
                        }
                        scene.repaint(core.sceneDocument(scene.fileContent, scene.sceneSource));
                        return null;
                    });
        });
    }

    static void activate(final ProjectedScene scene) {
        EditorHostThread.dispatch("Cubism animation scene activation", () -> {
            final EditorTimelineAccessCore core = scene.core;
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_PLAYBACK_FRAME,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        core.handles()
                                .sceneMovie()
                                .animationFileContentSetCurrentSceneDoc()
                                .invoke(scene.fileContent, sceneDocument);
                        final Object animation = core.handles()
                                .sceneMovie()
                                .sceneDocumentAnimation()
                                .invoke(sceneDocument);
                        core.handles()
                                .sceneMovie()
                                .animationSetCurrentScene()
                                .invoke(animation, scene.sceneSource);
                        scene.repaint(sceneDocument);
                        return null;
                    });
        });
    }

    static void setDefaultCurveType(
            final ProjectedScene scene, final dev.turboism.sdk.cubism.model.AnimationCurveType curveType) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            Objects.requireNonNull(curveType, "curveType");
            final EditorTimelineAccessCore core = scene.core;
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_KEY_CURVE_TYPE,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        final Object curveConstant = core.curveTypeConstant(curveType);
                        core.writeWithSceneBasicDataUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Set Default Curve Type",
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetDefaultCurveType()
                                        .invoke(scene.sceneSource, curveConstant),
                                () -> core.handles()
                                                .sceneMovie()
                                                .sceneSourceDefaultCurveType()
                                                .invoke(scene.sceneSource)
                                        == curveConstant);
                        return null;
                    });
        });
    }

    static void setFreezeMode(final ProjectedScene scene, final boolean freezeMode) {
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_DURATION_LOCKED,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        final boolean previous = core.flag(
                                core.handles().sceneMovie().sceneSourceFreezeMode().invoke(scene.sceneSource),
                                "Editor animation scene freeze mode");
                        core.writeWithLambdaUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Set Scene Freeze Mode",
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezeMode()
                                        .invoke(scene.sceneSource, previous),
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezeMode()
                                        .invoke(scene.sceneSource, freezeMode),
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezeMode()
                                        .invoke(scene.sceneSource, freezeMode),
                                () -> core.flag(
                                                core.handles()
                                                        .sceneMovie()
                                                        .sceneSourceFreezeMode()
                                                        .invoke(scene.sceneSource),
                                                "Editor animation scene freeze mode")
                                        == freezeMode);
                        return null;
                    });
        });
    }

    static void setFreezePos(final ProjectedScene scene, final int freezePos) {
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_GUIDE_FRAMES,
                    Optional.empty(),
                    OptionalInt.of(freezePos),
                    OptionalInt.of(freezePos),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        final int previous = core.intValue(
                                core.handles().sceneMovie().sceneSourceFreezePos().invoke(scene.sceneSource),
                                "Editor animation scene freeze position");
                        core.writeWithLambdaUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Set Scene Freeze Position",
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezePos()
                                        .invoke(scene.sceneSource, previous),
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezePos()
                                        .invoke(scene.sceneSource, freezePos),
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetFreezePos()
                                        .invoke(scene.sceneSource, freezePos),
                                () -> core.intValue(
                                                core.handles()
                                                        .sceneMovie()
                                                        .sceneSourceFreezePos()
                                                        .invoke(scene.sceneSource),
                                                "Editor animation scene freeze position")
                                        == freezePos);
                        return null;
                    });
        });
    }

    static void setLoopMotionEditAssist(final ProjectedScene scene, final boolean loopMotionEditAssist) {
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireLoopMotionEditAssistAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_LOOP_MOTION_EDIT_ASSIST,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        core.writeWithSceneBasicDataUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Set Scene Loop Motion Edit Assist",
                                () -> core.handles()
                                        .sceneMovie()
                                        .sceneSourceSetLoopMotionEditAssist()
                                        .invoke(scene.sceneSource, loopMotionEditAssist),
                                () -> core.flag(
                                                core.handles()
                                                        .sceneMovie()
                                                        .sceneSourceLoopMotionEditAssist()
                                                        .invoke(scene.sceneSource),
                                                "Editor animation scene loop motion edit assist")
                                        == loopMotionEditAssist);
                        return null;
                    });
        });
    }

    static void setDurationLock(final ProjectedScene scene, final boolean durationLock) {
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireDurationLockAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.SET_SCENE_DURATION_LOCKED,
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        core.writeWithSceneBasicDataUndo(
                                sceneDocument,
                                scene.sceneSource,
                                "Turboism: Set Scene Duration Lock",
                                () -> core.handles()
                                        .sceneMovie()
                                        .movieInfoSetDurationLock()
                                        .invoke(scene.movieInfo(), durationLock),
                                () -> core.flag(
                                                core.handles()
                                                        .sceneMovie()
                                                        .movieInfoDurationLock()
                                                        .invoke(scene.movieInfo()),
                                                "Editor animation scene duration lock")
                                        == durationLock);
                        return null;
                    });
        });
    }

    static AnimationTrack addTrack(final ProjectedScene scene, final AnimationTrackKind kind, final String trackName) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (trackName == null || trackName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    ProjectedTrackWriteSupport.createTrackOperation(kind),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        final Object rootTrack = scene.rootTrack();
                        final Object created = createTrack(core, scene.sceneSource, kind, trackName, false);
                        final int insertIndex = core.list(
                                        core.handles()
                                                .trackCurve()
                                                .trackGroupChildren()
                                                .invoke(rootTrack),
                                        "Editor animation root track children")
                                .size();
                        core.write(
                                sceneDocument,
                                rootTrack,
                                kind == AnimationTrackKind.GROUP
                                        ? "Turboism: Add Group Track"
                                        : "Turboism: Add Animation Track",
                                () -> core.handles()
                                        .trackCurve()
                                        .trackGroupAddChild()
                                        .invoke(rootTrack, created, insertIndex, Boolean.TRUE),
                                () -> containsTrack(core, rootTrack, created)
                                        && verifyTrackDefaultInvariants(core, created, kind));
                        return scene.projector.track(created, scene.sceneSource, scene.fileContent, 1);
                    });
        });
    }

    static AnimationTrack addTrack(
            final ProjectedScene scene,
            final AnimationTrackKind kind,
            final String trackName,
            final AnimationTrackAssetBinding binding) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (trackName == null || trackName.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        Objects.requireNonNull(binding, "binding");
        validateTrackAssetBinding(kind, binding);
        final File resolvedFile = resolveBindingFile(binding);
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation track creation", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    ProjectedTrackWriteSupport.createTrackOperation(kind),
                    Optional.empty(),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object created = addBoundTrackToScene(
                                core,
                                scene.fileContent,
                                scene.sceneSource,
                                scene.rootTrack(),
                                kind,
                                trackName,
                                binding,
                                resolvedFile);
                        return scene.projector.track(created, scene.sceneSource, scene.fileContent, 1);
                    });
        });
    }

    static void removeTrack(final ProjectedScene scene, final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation track removal", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.DELETE_TRACK,
                    Optional.of(trackGuid),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        removeTrackFromScene(core, scene.fileContent, scene.sceneSource, scene.rootTrack(), trackGuid);
                        return null;
                    });
        });
    }

    static void reorderTrack(final ProjectedScene scene, final String trackGuid, final int targetIndex) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        final EditorTimelineAccessCore core = scene.core;
        EditorHostThread.dispatch("Cubism animation track reorder", () -> {
            core.requireWriteAuthorization();
            core.requireCurrent();
            return scene.runSceneWrite(
                    AnimationTimelineLifecycleEvent.Operation.REORDER_TRACK,
                    Optional.of(trackGuid),
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    () -> {
                        final Object sceneDocument = core.sceneDocument(scene.fileContent, scene.sceneSource);
                        reorderChildInGroup(
                                core,
                                sceneDocument,
                                scene.rootTrack(),
                                trackGuid,
                                targetIndex,
                                "Turboism: Reorder Track");
                        return null;
                    });
        });
    }
}
