package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.event.AnimationTimelineLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;

/**
 * Package-private document-level animation timeline write operations guarded by
 * {@link AnimationTimelineLifecycleEvents}.
 */
final class EditorAnimationDocumentWriteSupport {

    private final EditorTimelineAccessCore core;
    private final BiFunction<Object, Object, AnimationScene> sceneProjector;

    EditorAnimationDocumentWriteSupport(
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
                    core.handles().trackCurve().animationSmoothCurveLegacyMode().invoke(animation),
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
                                final Object freshGuid =
                                        core.handles().animation().newSceneGuidCreate().construct();
                                core.handles().animation().sceneSourceSetGuid().invoke(copy, freshGuid);
                                core.handles().animation().sceneSourceSetSceneName().invoke(copy, newName);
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

    void reorderScene(final Object fileContent, final Object animation, final String sceneGuid, final int targetIndex) {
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
            final List<Object> rawScenes = rawMutableList(
                    core.handles().animation().animationRawScenes().invoke(animation), "Editor animation raw scenes");
            final List<Object> sceneDocs = rawMutableList(
                    core.handles().animation().animationFileContentSceneDocs().invoke(fileContent),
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
        for (Object candidate :
                core.list(core.handles().animation().animationScenes().invoke(animation), "Editor animation scenes")) {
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
            if (candidate != deletedSceneDoc && core.handles().animation().sceneDocumentClass().isInstance(candidate)) {
                return candidate;
            }
        }
        return deletedSceneDoc;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> rawMutableList(final Object raw, final String label) {
        if (raw instanceof List<?> list) {
            return (List<Object>) list;
        }
        throw new IllegalStateException(label + " did not return a List: " + raw);
    }
}
