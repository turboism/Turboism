package dev.turboism.adapter.cubism.editor.timeline;

import static dev.turboism.adapter.cubism.editor.timeline.TimelineProjectionValues.*;
import static dev.turboism.adapter.cubism.editor.timeline.TimelineTrackBindingSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.AnimationTimelineLifecycleEvents;
import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;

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
                            core.handles().sceneMovie().sceneTimeSetFrame().invoke(scene.currentTime(instance), frame);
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
                        core.handles().sceneMovie().animationSetCurrentScene().invoke(animation, scene.sceneSource);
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
                                core.handles()
                                        .sceneMovie()
                                        .sceneSourceFreezeMode()
                                        .invoke(scene.sceneSource),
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
                                core.handles()
                                        .sceneMovie()
                                        .sceneSourceFreezePos()
                                        .invoke(scene.sceneSource),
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

    /**
     * Package-private document-level animation timeline write operations guarded by
     * {@link AnimationTimelineLifecycleEvents}.
     */
    static final class DocumentWriteSupport {

        private final EditorTimelineAccessCore core;
        private final BiFunction<Object, Object, AnimationScene> sceneProjector;

        DocumentWriteSupport(
                final EditorTimelineAccessCore core, final BiFunction<Object, Object, AnimationScene> sceneProjector) {
            this.core = core;
            this.sceneProjector = sceneProjector;
        }

        void setTargetVersion(
                final Object fileContent, final Object animation, final AnimationTargetVersion targetVersion) {
            Objects.requireNonNull(targetVersion, "targetVersion");
            EditorHostThread.dispatch("Cubism animation document target version write", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object hostSceneDoc = core.anySceneDocument(fileContent);
                final Object previous =
                        core.handles().sceneMovie().animationTargetVersion().invoke(animation);
                final Object next = core.hostAnimationTargetVersion(targetVersion);
                core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.SET_TARGET_VERSION,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                core.identity(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> core.writeWithLambdaUndo(
                                        hostSceneDoc,
                                        animation,
                                        "Turboism: Set Animation Target Version",
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetTargetVersion()
                                                .invoke(animation, previous),
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetTargetVersion()
                                                .invoke(animation, next),
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetTargetVersion()
                                                .invoke(animation, next),
                                        () -> targetVersion.equals(core.animationTargetVersion(core.handles()
                                                .sceneMovie()
                                                .animationTargetVersion()
                                                .invoke(animation)))));
                return null;
            });
        }

        void setSmoothCurveLegacyMode(
                final Object fileContent, final Object animation, final boolean smoothCurveLegacyMode) {
            EditorHostThread.dispatch("Cubism animation document smooth curve legacy mode write", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object hostSceneDoc = core.anySceneDocument(fileContent);
                final boolean previous = core.flag(
                        core.handles()
                                .trackCurve()
                                .animationSmoothCurveLegacyMode()
                                .invoke(animation),
                        "Editor animation smooth curve legacy mode");
                core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.SET_SMOOTH_CURVE_LEGACY_MODE,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                core.identity(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> core.writeWithLambdaUndo(
                                        hostSceneDoc,
                                        animation,
                                        "Turboism: Set Smooth Curve Legacy Mode",
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetSmoothCurveLegacyMode()
                                                .invoke(animation, previous),
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetSmoothCurveLegacyMode()
                                                .invoke(animation, smoothCurveLegacyMode),
                                        () -> core.handles()
                                                .sceneMovie()
                                                .animationSetSmoothCurveLegacyMode()
                                                .invoke(animation, smoothCurveLegacyMode),
                                        () -> core.flag(
                                                        core.handles()
                                                                .trackCurve()
                                                                .animationSmoothCurveLegacyMode()
                                                                .invoke(animation),
                                                        "Editor animation smooth curve legacy mode")
                                                == smoothCurveLegacyMode));
                return null;
            });
        }

        AnimationScene createScene(final Object fileContent, final Object animation, final String name) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("scene name must be non-blank");
            }
            return EditorHostThread.dispatch("Cubism animation scene creation", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object hostSceneDoc = core.anySceneDocument(fileContent);
                return core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.CREATE_SCENE,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                core.identity(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> {
                                    final Object newScene = core.handles()
                                            .animation()
                                            .newSceneSourceCreate()
                                            .construct(animation, name);
                                    core.writeWithLambdaUndo(
                                            hostSceneDoc,
                                            fileContent,
                                            "Turboism: Create Animation Scene",
                                            () -> {
                                                final Object createdDoc = core.sceneDocument(fileContent, newScene);
                                                core.handles()
                                                        .animation()
                                                        .animationFileContentDeleteScene()
                                                        .invoke(fileContent, createdDoc);
                                            },
                                            () -> core.handles()
                                                    .animation()
                                                    .animationFileContentAddScene()
                                                    .invoke(fileContent, newScene, Boolean.FALSE),
                                            () -> core.handles()
                                                    .animation()
                                                    .animationFileContentAddScene()
                                                    .invoke(fileContent, newScene, Boolean.FALSE),
                                            () -> hasSceneDocument(fileContent, newScene));
                                    return sceneProjector.apply(newScene, fileContent);
                                });
            });
        }

        AnimationScene duplicateScene(
                final Object fileContent, final Object animation, final String sceneGuid, final String newName) {
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            if (newName == null || newName.isBlank()) {
                throw new IllegalArgumentException("newName must be non-blank");
            }
            return EditorHostThread.dispatch("Cubism animation scene duplication", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object sourceScene = findSceneByGuid(animation, sceneGuid);
                final Object hostSceneDoc = core.sceneDocument(fileContent, sourceScene);
                return core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.DUPLICATE_SCENE,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                sceneGuid,
                                Optional.of(sceneGuid),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> {
                                    final Object copy = core.handles()
                                            .animation()
                                            .sceneSourceDeepCopy()
                                            .invoke(sourceScene, new Object[] {null});
                                    final Object freshGuid = core.handles()
                                            .animation()
                                            .newSceneGuidCreate()
                                            .construct();
                                    core.handles()
                                            .animation()
                                            .sceneSourceSetGuid()
                                            .invoke(copy, freshGuid);
                                    core.handles()
                                            .animation()
                                            .sceneSourceSetSceneName()
                                            .invoke(copy, newName);
                                    core.writeWithLambdaUndo(
                                            hostSceneDoc,
                                            fileContent,
                                            "Turboism: Duplicate Animation Scene",
                                            () -> {
                                                final Object createdDoc = core.sceneDocument(fileContent, copy);
                                                core.handles()
                                                        .animation()
                                                        .animationFileContentDeleteScene()
                                                        .invoke(fileContent, createdDoc);
                                            },
                                            () -> core.handles()
                                                    .animation()
                                                    .animationFileContentAddScene()
                                                    .invoke(fileContent, copy, Boolean.FALSE),
                                            () -> core.handles()
                                                    .animation()
                                                    .animationFileContentAddScene()
                                                    .invoke(fileContent, copy, Boolean.FALSE),
                                            () -> hasSceneDocument(fileContent, copy));
                                    return sceneProjector.apply(copy, fileContent);
                                });
            });
        }

        void reorderScene(
                final Object fileContent, final Object animation, final String sceneGuid, final int targetIndex) {
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            if (targetIndex < 0) {
                throw new IllegalArgumentException("targetIndex must be >= 0");
            }
            EditorHostThread.dispatch("Cubism animation scene reorder", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object sourceScene = findSceneByGuid(animation, sceneGuid);
                final Object sceneDoc = core.sceneDocument(fileContent, sourceScene);
                final List<Object> rawScenes = EditorAnimationTimelineAccess.rawMutableList(
                        core,
                        core.handles().animation().animationRawScenes().invoke(animation),
                        "Editor animation raw scenes");
                final List<Object> sceneDocs = EditorAnimationTimelineAccess.rawMutableList(
                        core,
                        core.handles()
                                .animation()
                                .animationFileContentSceneDocs()
                                .invoke(fileContent),
                        "Editor animation scene documents");
                final int oldIndex = rawScenes.indexOf(sourceScene);
                if (oldIndex < 0) {
                    throw new IllegalArgumentException("Animation scene not found: " + sceneGuid);
                }
                if (targetIndex >= rawScenes.size()) {
                    throw new IllegalArgumentException("targetIndex out of bounds: " + targetIndex);
                }
                if (oldIndex == targetIndex) {
                    return null;
                }
                final List<Object> beforeScenes = new ArrayList<>(rawScenes);
                final List<Object> beforeDocs = new ArrayList<>(sceneDocs);
                final List<Object> afterScenes = new ArrayList<>(rawScenes);
                afterScenes.remove(oldIndex);
                afterScenes.add(targetIndex, sourceScene);
                final List<Object> afterDocs = new ArrayList<>(sceneDocs);
                final int oldDocIndex = afterDocs.indexOf(sceneDoc);
                if (oldDocIndex >= 0 && targetIndex < afterDocs.size()) {
                    afterDocs.remove(oldDocIndex);
                    afterDocs.add(targetIndex, sceneDoc);
                }
                core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.REORDER_SCENE,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                sceneGuid,
                                Optional.of(sceneGuid),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> core.writeWithLambdaUndo(
                                        sceneDoc,
                                        animation,
                                        "Turboism: Reorder Animation Scene",
                                        () -> {
                                            rawScenes.clear();
                                            rawScenes.addAll(beforeScenes);
                                            sceneDocs.clear();
                                            sceneDocs.addAll(beforeDocs);
                                        },
                                        () -> {
                                            rawScenes.clear();
                                            rawScenes.addAll(afterScenes);
                                            sceneDocs.clear();
                                            sceneDocs.addAll(afterDocs);
                                        },
                                        () -> {
                                            rawScenes.clear();
                                            rawScenes.addAll(afterScenes);
                                            sceneDocs.clear();
                                            sceneDocs.addAll(afterDocs);
                                        },
                                        () -> core.list(
                                                                core.handles()
                                                                        .animation()
                                                                        .animationRawScenes()
                                                                        .invoke(animation),
                                                                "Editor animation raw scenes")
                                                        .equals(afterScenes)
                                                && core.list(
                                                                core.handles()
                                                                        .animation()
                                                                        .animationFileContentSceneDocs()
                                                                        .invoke(fileContent),
                                                                "Editor animation scene documents")
                                                        .equals(afterDocs)));
                return null;
            });
        }

        void deleteScene(final Object fileContent, final Object animation, final String sceneGuid) {
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            EditorHostThread.dispatch("Cubism animation scene deletion", () -> {
                core.requireSceneEditAuthorization();
                core.requireCurrent();
                final Object sourceScene = findSceneByGuid(animation, sceneGuid);
                final Object sceneDoc = core.sceneDocument(fileContent, sourceScene);
                final List<?> currentScenes = core.list(
                        core.handles().animation().animationScenes().invoke(animation), "Editor animation scenes");
                if (currentScenes.size() <= 1) {
                    throw new IllegalStateException("Cannot delete the last remaining animation scene.");
                }
                final Object hostEditDoc = pickSurvivingSceneDocument(fileContent, sceneDoc);
                core.timelineEvents()
                        .execute(
                                AnimationTimelineLifecycleEvent.Operation.DELETE_SCENE,
                                AnimationTimelineLifecycleEvent.Scope.DOCUMENT,
                                sceneGuid,
                                Optional.of(sceneGuid),
                                Optional.empty(),
                                Optional.empty(),
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                () -> core.writeWithLambdaUndo(
                                        hostEditDoc,
                                        fileContent,
                                        "Turboism: Delete Animation Scene",
                                        () -> core.handles()
                                                .animation()
                                                .animationFileContentAddScene()
                                                .invoke(fileContent, sourceScene, Boolean.FALSE),
                                        () -> {
                                            final Object docToRemove = core.sceneDocument(fileContent, sourceScene);
                                            core.handles()
                                                    .animation()
                                                    .animationFileContentDeleteScene()
                                                    .invoke(fileContent, docToRemove);
                                        },
                                        () -> core.handles()
                                                .animation()
                                                .animationFileContentDeleteScene()
                                                .invoke(fileContent, sceneDoc),
                                        () -> !hasSceneDocument(fileContent, sourceScene)));
                return null;
            });
        }

        private boolean hasSceneDocument(final Object fileContent, final Object sceneSource) {
            for (Object candidate : core.list(
                    core.handles().animation().animationFileContentSceneDocs().invoke(fileContent),
                    "Editor animation scene documents")) {
                if (core.handles().animation().sceneDocumentClass().isInstance(candidate)
                        && core.handles().animation().sceneDocumentSceneSource().invoke(candidate) == sceneSource) {
                    return true;
                }
            }
            return false;
        }

        private Object findSceneByGuid(final Object animation, final String sceneGuid) {
            for (Object candidate : core.list(
                    core.handles().animation().animationScenes().invoke(animation), "Editor animation scenes")) {
                final String candidateGuid = core.guidValue(
                        core.handles().animation().sceneSourceGuid().invoke(candidate), "Editor animation scene guid");
                if (sceneGuid.equals(candidateGuid)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Animation scene not found: " + sceneGuid);
        }

        private Object pickSurvivingSceneDocument(final Object fileContent, final Object deletedSceneDoc) {
            for (Object candidate : core.list(
                    core.handles().animation().animationFileContentSceneDocs().invoke(fileContent),
                    "Editor animation scene documents")) {
                if (candidate != deletedSceneDoc
                        && core.handles().animation().sceneDocumentClass().isInstance(candidate)) {
                    return candidate;
                }
            }
            return deletedSceneDoc;
        }
    }
}
