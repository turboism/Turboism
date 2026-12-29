package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.AnimationTextStyle;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.ui.UserFileHandle;
import java.awt.Font;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/**
 * Verified projection of animation scene timelines: track trees, effect
 * attributes, keyframe curves, and undo-wrapped writes.
 *
 * <p>Every member read goes through the verified resolver; the caller decides
 * read admission through {@code authorizesFeature} with the timeline read
 * contract and degrades to a shallow document when the exact evidence is
 * absent. Writes additionally require the timeline edit capability and run
 * inside the native {@code ACEditMode} undo envelope: {@code beginEdit} →
 * {@code SimpleUndo} snapshot → {@code GroupUndo.addEdit} → mutation →
 * {@code endEdit}.</p>
 *
 * <p>This class resolves the scene/track/attribute tree and hands it to the projections in
 * {@link EditorTimelineProjections}; the host plumbing those projections write through lives in
 * {@link EditorTimelineAccessCore}.</p>
 */
public final class EditorAnimationTimelineAccess implements AutoCloseable {

    private static final int MAX_TRACK_DEPTH = 64;
    private static final String PARAMETER_ATTRIBUTE_PREFIX = "live2dParam_";
    private static final String PART_OPACITY_ATTRIBUTE_PREFIX = "live2DPartsOpacity_";

    private final VerifiedMemberResolver resolver;
    private final EditorTimelineAccessCore core;
    private final EditorAnimationResourceAccess resourceAccess;
    private final AnimationParameterGroupLifecycleEvents parameterGroupLifecycleEvents;

    /**
     * Creates a new editor animation timeline access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model) {
        this(resolver, modelGuard, identity, model, null);
    }

    /**
     * Creates a new editor animation timeline access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @param authoringCoordinator authoring coordinator
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, null, null, null);
    }

    EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final Supplier<EditorTimelineCallSites> sharedHandles) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, null, null, sharedHandles);
    }

    /**
     * Creates a new editor animation timeline access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @param authoringCoordinator authoring coordinator
     * @param physicsAuthoringRuntime physics authoring runtime
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime physicsAuthoringRuntime) {
        this(resolver, modelGuard, identity, model, authoringCoordinator, physicsAuthoringRuntime, null, null);
    }

    /**
     * Creates a new editor animation timeline access instance with resource lifecycle event hooks.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @param authoringCoordinator authoring coordinator
     * @param physicsAuthoringRuntime physics authoring runtime
     * @param animationResourceLifecycleEvents animation resource lifecycle events
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime physicsAuthoringRuntime,
            final AnimationResourceLifecycleEvents animationResourceLifecycleEvents) {
        this(
                resolver,
                modelGuard,
                identity,
                model,
                authoringCoordinator,
                physicsAuthoringRuntime,
                animationResourceLifecycleEvents,
                null);
    }

    /**
     * Creates a new editor animation timeline access instance with resource lifecycle event hooks
     * and shared prebound timeline handles.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @param authoringCoordinator authoring coordinator
     * @param physicsAuthoringRuntime physics authoring runtime
     * @param animationResourceLifecycleEvents animation resource lifecycle events
     * @param sharedHandles supplier of shared prebound timeline call sites, or {@code null}
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime physicsAuthoringRuntime,
            final AnimationResourceLifecycleEvents animationResourceLifecycleEvents,
            final Supplier<EditorTimelineCallSites> sharedHandles) {
        this(
                resolver,
                modelGuard,
                identity,
                model,
                authoringCoordinator,
                physicsAuthoringRuntime,
                animationResourceLifecycleEvents,
                null,
                sharedHandles);
    }

    /**
     * Creates a new editor animation timeline access instance with resource and parameter-group
     * lifecycle event hooks and shared prebound timeline handles.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @param authoringCoordinator authoring coordinator
     * @param physicsAuthoringRuntime physics authoring runtime
     * @param animationResourceLifecycleEvents animation resource lifecycle events
     * @param animationParameterGroupLifecycleEvents animation parameter group lifecycle events
     * @param sharedHandles supplier of shared prebound timeline call sites, or {@code null}
     */
    public EditorAnimationTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime physicsAuthoringRuntime,
            final AnimationResourceLifecycleEvents animationResourceLifecycleEvents,
            final AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents,
            final Supplier<EditorTimelineCallSites> sharedHandles) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.core = new EditorTimelineAccessCore(
                resolver, modelGuard, identity, model, authoringCoordinator, physicsAuthoringRuntime, sharedHandles);
        this.resourceAccess = new EditorAnimationResourceAccess(this.core, animationResourceLifecycleEvents);
        this.parameterGroupLifecycleEvents = animationParameterGroupLifecycleEvents;
    }

    AnimationParameterGroupLifecycleEvents parameterGroupLifecycleEvents() {
        return parameterGroupLifecycleEvents;
    }

    @Override
    public void close() {
        core.close();
    }

    /**
     * Performs resources on the active editor adapter.
     *
     * @param animation animation
     * @return resources result
     */
    public AnimationResourceTree resources(final Object animation) {
        return resourceAccess.resources(animation);
    }

    /**
     * Performs rename resource on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param resourceGuid resource guid
     * @param newName new name
     * @return rename resource result
     */
    public AnimationResourceEntry renameResource(
            final Object fileContent, final Object animation, final String resourceGuid, final String newName) {
        return resourceAccess.renameResource(fileContent, animation, resourceGuid, newName);
    }

    /**
     * Performs relink resource on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param resourceGuid resource guid
     * @param file file
     * @return relink resource result
     */
    public AnimationResourceEntry relinkResource(
            final Object fileContent, final Object animation, final String resourceGuid, final UserFileHandle file) {
        return resourceAccess.relinkResource(fileContent, animation, resourceGuid, file);
    }

    /**
     * Performs create resource group on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param parentGroupGuid parent group guid
     * @param name name
     * @param index index
     * @return create resource group result
     */
    public AnimationResourceGroup createResourceGroup(
            final Object fileContent,
            final Object animation,
            final String parentGroupGuid,
            final String name,
            final int index) {
        return resourceAccess.createResourceGroup(fileContent, animation, parentGroupGuid, name, index);
    }

    /**
     * Performs rename resource group on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param groupGuid group guid
     * @param newName new name
     * @return rename resource group result
     */
    public AnimationResourceGroup renameResourceGroup(
            final Object fileContent, final Object animation, final String groupGuid, final String newName) {
        return resourceAccess.renameResourceGroup(fileContent, animation, groupGuid, newName);
    }

    /**
     * Performs move resource entry on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param entryGuid entry guid
     * @param targetGroupGuid target group guid
     * @param index index
     */
    public void moveResourceEntry(
            final Object fileContent,
            final Object animation,
            final String entryGuid,
            final String targetGroupGuid,
            final int index) {
        resourceAccess.moveResourceEntry(fileContent, animation, entryGuid, targetGroupGuid, index);
    }

    /**
     * Performs remove resource group on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param groupGuid group guid
     */
    public void removeResourceGroup(final Object fileContent, final Object animation, final String groupGuid) {
        resourceAccess.removeResourceGroup(fileContent, animation, groupGuid);
    }

    /**
     * Reads the document-level animation target version.
     *
     * @param animation host animation object
     * @return animation target version
     */
    public AnimationTargetVersion targetVersion(final Object animation) {
        return EditorHostThread.dispatch("Cubism animation document read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.animationTargetVersion(
                    core.handles().sceneMovie().animationTargetVersion().invoke(animation));
        });
    }

    /**
     * Sets the document-level animation target version inside an undoable edit envelope.
     *
     * @param fileContent host animation file content
     * @param animation host animation object
     * @param targetVersion new target version
     */
    public void setTargetVersion(
            final Object fileContent, final Object animation, final AnimationTargetVersion targetVersion) {
        Objects.requireNonNull(targetVersion, "targetVersion");
        EditorHostThread.dispatch("Cubism animation document target version write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final Object previous =
                    core.handles().sceneMovie().animationTargetVersion().invoke(animation);
            final Object next = core.hostAnimationTargetVersion(targetVersion);
            core.writeWithLambdaUndo(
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
                    () -> targetVersion.equals(core.animationTargetVersion(
                            core.handles().sceneMovie().animationTargetVersion().invoke(animation))));
            return null;
        });
    }

    /**
     * Reads whether the document uses Cubism 4.x legacy smooth-curve interpolation.
     *
     * @param animation host animation object
     * @return {@code true} if legacy smooth-curve mode is enabled
     */
    public boolean smoothCurveLegacyMode(final Object animation) {
        return EditorHostThread.dispatch("Cubism animation document read", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            return core.flag(
                    core.handles().trackCurve().animationSmoothCurveLegacyMode().invoke(animation),
                    "Editor animation smooth curve legacy mode");
        });
    }

    /**
     * Sets whether the document uses Cubism 4.x legacy smooth-curve interpolation inside an undoable
     * edit envelope.
     *
     * @param fileContent host animation file content
     * @param animation host animation object
     * @param smoothCurveLegacyMode whether to enable legacy smooth-curve mode
     */
    public void setSmoothCurveLegacyMode(
            final Object fileContent, final Object animation, final boolean smoothCurveLegacyMode) {
        EditorHostThread.dispatch("Cubism animation document smooth curve legacy mode write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final boolean previous = core.flag(
                    core.handles().trackCurve().animationSmoothCurveLegacyMode().invoke(animation),
                    "Editor animation smooth curve legacy mode");
            core.writeWithLambdaUndo(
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
                            == smoothCurveLegacyMode);
            return null;
        });
    }

    /**
     * Performs scenes on the active editor adapter.
     *
     * @param sceneSources scene sources
     * @param fileContent file content
     * @return scenes result
     */
    public List<AnimationScene> scenes(final List<?> sceneSources, final Object fileContent) {
        final List<AnimationScene> scenes = new ArrayList<>(sceneSources.size());
        for (Object sceneSource : sceneSources) {
            scenes.add(scene(sceneSource, fileContent));
        }
        return List.copyOf(scenes);
    }

    // ------------------------------------------------------------------
    // document-level scene lifecycle mutations
    // ------------------------------------------------------------------

    /**
     * Performs create scene on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param name name
     * @return create scene result
     */
    public AnimationScene createScene(final Object fileContent, final Object animation, final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("scene name must be non-blank");
        }
        return EditorHostThread.dispatch("Cubism animation scene creation", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object hostSceneDoc = core.anySceneDocument(fileContent);
            final Object newScene =
                    core.handles().construct("cubism.editor-model.scene-source.create", animation, name);
            core.writeWithLambdaUndo(
                    hostSceneDoc,
                    fileContent,
                    "Turboism: Create Animation Scene",
                    () -> {
                        final Object createdDoc = core.sceneDocument(fileContent, newScene);
                        core.handles()
                                .invoke(
                                        "cubism.editor-model.animation-file-content.delete-scene",
                                        fileContent,
                                        createdDoc);
                    },
                    () -> core.handles()
                            .invoke(
                                    "cubism.editor-model.animation-file-content.add-scene",
                                    fileContent,
                                    newScene,
                                    Boolean.FALSE),
                    () -> core.handles()
                            .invoke(
                                    "cubism.editor-model.animation-file-content.add-scene",
                                    fileContent,
                                    newScene,
                                    Boolean.FALSE),
                    () -> hasSceneDocument(fileContent, newScene));
            return scene(newScene, fileContent);
        });
    }

    /**
     * Performs duplicate scene on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param sceneGuid scene guid
     * @param newName new name
     * @return duplicate scene result
     */
    public AnimationScene duplicateScene(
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
            final Object copy = core.handles()
                    .invoke("cubism.editor-model.scene-source.deep-copy", sourceScene, new Object[] {null});
            final Object freshGuid = core.handles().construct("cubism.editor-model.scene-guid.create");
            core.handles().invoke("cubism.editor-model.scene-source.set-guid", copy, freshGuid);
            core.handles().invoke("cubism.editor-model.scene-source.set-scene-name", copy, newName);
            core.writeWithLambdaUndo(
                    hostSceneDoc,
                    fileContent,
                    "Turboism: Duplicate Animation Scene",
                    () -> {
                        final Object createdDoc = core.sceneDocument(fileContent, copy);
                        core.handles()
                                .invoke(
                                        "cubism.editor-model.animation-file-content.delete-scene",
                                        fileContent,
                                        createdDoc);
                    },
                    () -> core.handles()
                            .invoke(
                                    "cubism.editor-model.animation-file-content.add-scene",
                                    fileContent,
                                    copy,
                                    Boolean.FALSE),
                    () -> core.handles()
                            .invoke(
                                    "cubism.editor-model.animation-file-content.add-scene",
                                    fileContent,
                                    copy,
                                    Boolean.FALSE),
                    () -> hasSceneDocument(fileContent, copy));
            return scene(copy, fileContent);
        });
    }

    /**
     * Performs reorder scene on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param sceneGuid scene guid
     * @param targetIndex target index
     */
    public void reorderScene(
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
            final List<Object> rawScenes = rawMutableList(
                    core.handles().invoke("cubism.editor-model.animation.raw-scenes", animation),
                    "Editor animation raw scenes");
            final List<Object> sceneDocs = rawMutableList(
                    core.handles().invoke("cubism.editor-model.animation-file-content.scene-docs", fileContent),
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
            core.writeWithLambdaUndo(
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
                                                    .invoke("cubism.editor-model.animation.raw-scenes", animation),
                                            "Editor animation raw scenes")
                                    .equals(afterScenes)
                            && core.list(
                                            core.handles()
                                                    .invoke(
                                                            "cubism.editor-model.animation-file-content.scene-docs",
                                                            fileContent),
                                            "Editor animation scene documents")
                                    .equals(afterDocs));
            return null;
        });
    }

    /**
     * Performs delete scene on the active editor adapter.
     *
     * @param fileContent file content
     * @param animation animation
     * @param sceneGuid scene guid
     */
    public void deleteScene(final Object fileContent, final Object animation, final String sceneGuid) {
        if (sceneGuid == null || sceneGuid.isBlank()) {
            throw new IllegalArgumentException("sceneGuid must be non-blank");
        }
        EditorHostThread.dispatch("Cubism animation scene deletion", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object sourceScene = findSceneByGuid(animation, sceneGuid);
            final Object sceneDoc = core.sceneDocument(fileContent, sourceScene);
            final List<?> currentScenes = core.list(
                    core.handles().invoke("cubism.editor-model.animation.scenes", animation),
                    "Editor animation scenes");
            if (currentScenes.size() <= 1) {
                throw new IllegalStateException("Cannot delete the last remaining animation scene.");
            }
            final Object hostEditDoc = pickSurvivingSceneDocument(fileContent, sceneDoc);
            core.writeWithLambdaUndo(
                    hostEditDoc,
                    fileContent,
                    "Turboism: Delete Animation Scene",
                    () -> core.handles()
                            .invoke(
                                    "cubism.editor-model.animation-file-content.add-scene",
                                    fileContent,
                                    sourceScene,
                                    Boolean.FALSE),
                    () -> {
                        final Object docToRemove = core.sceneDocument(fileContent, sourceScene);
                        core.handles()
                                .invoke(
                                        "cubism.editor-model.animation-file-content.delete-scene",
                                        fileContent,
                                        docToRemove);
                    },
                    () -> core.handles()
                            .invoke("cubism.editor-model.animation-file-content.delete-scene", fileContent, sceneDoc),
                    () -> !hasSceneDocument(fileContent, sourceScene));
            return null;
        });
    }

    private boolean hasSceneDocument(final Object fileContent, final Object sceneSource) {
        for (Object candidate : core.list(
                core.handles().invoke("cubism.editor-model.animation-file-content.scene-docs", fileContent),
                "Editor animation scene documents")) {
            if (core.handles().isInstance("cubism.editor-model.scene-document.class", candidate)
                    && core.handles().invoke("cubism.editor-model.scene-document.scene-source", candidate)
                            == sceneSource) {
                return true;
            }
        }
        return false;
    }

    private Object findSceneByGuid(final Object animation, final String sceneGuid) {
        for (Object candidate : core.list(
                core.handles().invoke("cubism.editor-model.animation.scenes", animation), "Editor animation scenes")) {
            final String candidateGuid = core.guidValue(
                    core.handles().invoke("cubism.editor-model.scene-source.guid", candidate),
                    "Editor animation scene guid");
            if (sceneGuid.equals(candidateGuid)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Animation scene not found: " + sceneGuid);
    }

    private Object pickSurvivingSceneDocument(final Object fileContent, final Object deletedSceneDoc) {
        for (Object candidate : core.list(
                core.handles().invoke("cubism.editor-model.animation-file-content.scene-docs", fileContent),
                "Editor animation scene documents")) {
            if (candidate != deletedSceneDoc
                    && core.handles().isInstance("cubism.editor-model.scene-document.class", candidate)) {
                return candidate;
            }
        }
        return deletedSceneDoc;
    }

    private List<Object> rawMutableList(final Object raw, final String label) {
        return rawMutableList(core, raw, label);
    }

    // instanceof List<?> verifies the host timeline collection before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    static List<Object> rawMutableList(final EditorTimelineAccessCore core, final Object raw, final String label) {
        if (!(raw instanceof List<?> list)) {
            throw core.unavailable(label + " is unavailable.");
        }
        return (List<Object>) list;
    }

    // ------------------------------------------------------------------
    // scene projection
    // ------------------------------------------------------------------

    AnimationScene scene(final Object sceneSource, final Object fileContent) {
        core.requireInstance(
                "cubism.editor-model.scene-source.class", sceneSource, "Editor animation scene is invalid.");
        final String name = core.text(
                core.handles().invoke("cubism.editor-model.scene-source.scene-name", sceneSource),
                "Editor animation scene name");
        final String guid = core.guidValue(
                core.handles().invoke("cubism.editor-model.scene-source.guid", sceneSource),
                "Editor animation scene guid");
        final Object rawTag = core.handles().invoke("cubism.editor-model.scene-source.tag", sceneSource);
        if (rawTag != null && !(rawTag instanceof String)) {
            throw core.unavailable("Editor animation scene tag is invalid.");
        }
        final Optional<String> tag =
                rawTag instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        final Object rawMarkers = core.handles().invoke("cubism.editor-model.scene-source.marker", sceneSource);
        final Object movieInfo = core.handles().invoke("cubism.editor-model.scene-source.movie-info", sceneSource);
        core.requireInstance(
                "cubism.editor-model.movie-info.class", movieInfo, "Editor animation scene movie info is invalid.");
        final int startFrame = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.start-frame", movieInfo),
                "Editor animation scene start frame");
        final int durationFrames = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.duration", movieInfo),
                "Editor animation scene duration");
        final double framesPerSecond = core.doubleValue(
                core.handles().invoke("cubism.editor-model.movie-info.fps", movieInfo), "Editor animation scene fps");
        final int width = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.width", movieInfo),
                "Editor animation scene width");
        final int height = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.height", movieInfo),
                "Editor animation scene height");
        final boolean loopMotion = core.flag(
                core.handles().invoke("cubism.editor-model.movie-info.loop-motion", movieInfo),
                "Editor animation scene loop flag");
        final int workspaceStart = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.workspace-start", movieInfo),
                "Editor animation scene work-area start");
        final int workspaceEnd = core.intValue(
                core.handles().invoke("cubism.editor-model.movie-info.workspace-end", movieInfo),
                "Editor animation scene work-area end");
        final Object rootTrack = core.handles().invoke("cubism.editor-model.scene-source.root-track", sceneSource);
        final Map<Integer, String> markers = markers(rawMarkers);
        final List<AnimationTrack> tracks = tracks(rootTrack, sceneSource, fileContent);
        return new ProjectedScene(
                core,
                this,
                sceneSource,
                fileContent,
                name,
                guid,
                tag,
                markers,
                startFrame,
                durationFrames,
                framesPerSecond,
                width,
                height,
                loopMotion,
                workspaceStart,
                workspaceEnd,
                tracks);
    }

    private Map<Integer, String> markers(final Object rawMarkers) {
        if (rawMarkers == null) {
            return Map.of();
        }
        if (!(rawMarkers instanceof Map<?, ?> map)) {
            throw core.unavailable("Editor animation scene markers are invalid.");
        }
        final Map<Integer, String> markers = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof Integer frame) || !(entry.getValue() instanceof String label)) {
                throw core.unavailable("Editor animation scene marker is invalid.");
            }
            markers.put(frame, label);
        }
        return Map.copyOf(markers);
    }

    // ------------------------------------------------------------------
    // track projection
    // ------------------------------------------------------------------

    private List<AnimationTrack> tracks(final Object rootTrack, final Object sceneSource, final Object fileContent) {
        core.requireInstance(
                "cubism.editor-model.track-group.class", rootTrack, "Editor animation root track is invalid.");
        final List<AnimationTrack> tracks = new ArrayList<>();
        for (Object child : core.list(
                core.handles().invoke("cubism.editor-model.track-group.children", rootTrack),
                "Editor animation root track children")) {
            tracks.add(track(child, sceneSource, fileContent, 1));
        }
        return List.copyOf(tracks);
    }

    AnimationTrack track(
            final Object trackSource, final Object sceneSource, final Object fileContent, final int depth) {
        if (depth > MAX_TRACK_DEPTH) {
            throw core.unavailable("Editor animation track tree exceeds the supported depth.");
        }
        core.requireInstance(
                "cubism.editor-model.track-source.class", trackSource, "Editor animation track is invalid.");
        final String guid = core.guidValue(
                core.handles().invoke("cubism.editor-model.track-source.guid", trackSource),
                "Editor animation track guid");
        final String name = core.text(
                core.handles().invoke("cubism.editor-model.track-source.name", trackSource),
                "Editor animation track name");
        final int startFrame = core.intValue(
                core.handles().invoke("cubism.editor-model.track-source.start", trackSource),
                "Editor animation track start");
        final int durationFrames = core.intValue(
                core.handles().invoke("cubism.editor-model.track-source.duration", trackSource),
                "Editor animation track duration");
        final boolean visible = core.flag(
                core.handles().invoke("cubism.editor-model.track-source.visible", trackSource),
                "Editor animation track visibility");
        final boolean editable = core.flag(
                core.handles().invoke("cubism.editor-model.track-source.editable", trackSource),
                "Editor animation track editability");
        final boolean muted = core.flag(
                core.handles().invoke("cubism.editor-model.track-source.mute", trackSource),
                "Editor animation track mute");
        final boolean repeat = core.flag(
                core.handles().invoke("cubism.editor-model.track-source.repeat", trackSource),
                "Editor animation track repeat");
        final boolean guide = core.flag(
                core.handles().trackCurve().trackSourceGuide().invoke(trackSource), "Editor animation track guide");
        final List<Integer> keyframeFrames = core.intArray(
                core.handles().invoke("cubism.editor-model.track-source.key-frames", trackSource),
                "Editor animation track keyframes");
        final Map<Integer, String> userDataEvents =
                markers(core.handles().invoke("cubism.editor-model.track-source.user-data", trackSource));
        final AnimationTrackKind kind = trackKind(trackSource);
        final List<AnimationTrack> children;
        if (kind == AnimationTrackKind.GROUP) {
            final List<AnimationTrack> nested = new ArrayList<>();
            for (Object child : core.list(
                    core.handles().invoke("cubism.editor-model.track-group.children", trackSource),
                    "Editor animation track children")) {
                nested.add(track(child, sceneSource, fileContent, depth + 1));
            }
            children = List.copyOf(nested);
        } else {
            children = List.of();
        }
        final List<AnimationAttribute> attributes = attributes(trackSource, sceneSource, fileContent);
        final Optional<String> linkedModelGuid = linkedGuid(
                trackSource,
                "cubism.editor-model.track-model.class",
                "cubism.editor-model.track-model.model",
                "cubism.editor-model.model-source.guid",
                "Editor animation linked model guid");
        final Optional<String> linkedSceneGuid = linkedGuid(
                trackSource,
                "cubism.editor-model.track-scene.class",
                "cubism.editor-model.track-scene.resource-scene-guid",
                null,
                "Editor animation linked scene guid");
        final Optional<String> textContent = textContent(trackSource);
        return new ProjectedTrack(
                core,
                this,
                trackSource,
                sceneSource,
                fileContent,
                guid,
                name,
                kind,
                startFrame,
                durationFrames,
                keyframeFrames,
                visible,
                editable,
                muted,
                repeat,
                guide,
                children,
                attributes,
                linkedModelGuid,
                linkedSceneGuid,
                textContent,
                userDataEvents);
    }

    /**
     * Projects the nested scene track configuration of one {@code CMvTrack_Scene_Source}.
     *
     * <p>The time remapping curve is an ordinary effect attribute, so {@link #attributes} already
     * feeds it to the standard {@code CMvAttrF} keyframe path; this projection additionally names
     * that attribute so callers can address it without hardcoding a host attribute id.</p>
     */
    Optional<AnimationSceneTrackSettings> sceneTrackSettings(final Object trackSource) {
        if (!core.handles().isInstance("cubism.editor-model.track-scene.class", trackSource)) {
            return Optional.empty();
        }
        final boolean workAreaReferenced = core.flag(
                core.handles().invoke("cubism.editor-model.track-scene.work-area-referenced", trackSource),
                "Editor animation scene track work-area reference flag");
        final boolean timeRemapped = core.flag(
                core.handles().invoke("cubism.editor-model.track-scene.time-remapped", trackSource),
                "Editor animation scene track time remapping flag");
        final int resourceSceneStartFrame = core.intValue(
                core.handles().invoke("cubism.editor-model.track-scene.resource-scene-start-frame", trackSource),
                "Editor animation scene track resource scene start frame");
        final int resourceSceneEndFrame = core.intValue(
                core.handles().invoke("cubism.editor-model.track-scene.resource-scene-end-frame", trackSource),
                "Editor animation scene track resource scene end frame");
        final int resourceSceneDuration = core.intValue(
                core.handles().invoke("cubism.editor-model.track-scene.resource-scene-duration", trackSource),
                "Editor animation scene track resource scene duration");
        final double timeRemapRangeMin = core.doubleValue(
                core.handles().invoke("cubism.editor-model.track-scene.time-remap-range-min", trackSource),
                "Editor animation scene track time remapping range minimum");
        final double timeRemapRangeMax = core.doubleValue(
                core.handles().invoke("cubism.editor-model.track-scene.time-remap-range-max", trackSource),
                "Editor animation scene track time remapping range maximum");
        final Object rawSize =
                core.handles().invoke("cubism.editor-model.track-scene.resource-scene-size", trackSource);
        final AnimationSceneTrackSettings.SceneSize resourceSceneSize = rawSize == null
                ? new AnimationSceneTrackSettings.SceneSize(0, 0)
                : new AnimationSceneTrackSettings.SceneSize(
                        core.intValue(
                                core.handles().invoke("cubism.editor-model.csize.width", rawSize),
                                "Editor animation scene track resource scene width"),
                        core.intValue(
                                core.handles().invoke("cubism.editor-model.csize.height", rawSize),
                                "Editor animation scene track resource scene height"));
        return Optional.of(new AnimationSceneTrackSettings(
                workAreaReferenced,
                timeRemapped,
                resourceSceneStartFrame,
                resourceSceneEndFrame,
                resourceSceneDuration,
                timeRemapRangeMin,
                timeRemapRangeMax,
                resourceSceneSize,
                timeRemapAttributeId(trackSource)));
    }

    private Optional<String> timeRemapAttributeId(final Object trackSource) {
        final Object effect = core.handles().invoke("cubism.editor-model.track-scene.scene-track-effect", trackSource);
        if (effect == null) {
            return Optional.empty();
        }
        core.requireInstance(
                "cubism.editor-model.effect-scene-track.class",
                effect,
                "Editor animation scene track time remapping effect is invalid.");
        final Object attribute = core.handles().invoke("cubism.editor-model.effect-scene-track.attr-frame-no", effect);
        if (attribute == null) {
            return Optional.empty();
        }
        return Optional.of(core.text(
                core.handles()
                        .invoke(
                                "cubism.editor-model.id.value",
                                core.handles().invoke("cubism.editor-model.attr.id", attribute)),
                "Editor animation scene track time remapping attribute id"));
    }

    private Optional<String> textContent(final Object trackSource) {
        if (!core.handles().isInstance("cubism.editor-model.track-text.class", trackSource)) {
            return Optional.empty();
        }
        final Object textLayer = core.handles().invoke("cubism.editor-model.track-text.text-layer", trackSource);
        if (textLayer == null) {
            return Optional.empty();
        }
        final Object rawText = core.handles().invoke("cubism.editor-model.text-layer.text", textLayer);
        return rawText instanceof String text ? Optional.of(text) : Optional.empty();
    }

    Optional<AnimationTextStyle> textStyle(final Object trackSource) {
        if (!core.handles().isInstance("cubism.editor-model.track-text.class", trackSource)) {
            return Optional.empty();
        }
        final Object textLayer = core.handles().invoke("cubism.editor-model.track-text.text-layer", trackSource);
        if (textLayer == null) {
            return Optional.empty();
        }
        return Optional.of(readTextStyle(core, textLayer));
    }

    static AnimationTextStyle readTextStyle(final EditorTimelineAccessCore core, final Object textLayer) {
        final Object rawFont = core.handles().invoke("cubism.editor-model.text-layer.font", textLayer);
        if (!(rawFont instanceof Font font)) {
            throw core.unavailable("Editor animation text layer font is invalid.");
        }
        final String fontName = font.getName() != null && !font.getName().isBlank()
                ? font.getName()
                : (font.getFamily() != null && !font.getFamily().isBlank() ? font.getFamily() : Font.SANS_SERIF);
        final int fontStyle = font.getStyle();
        final float fontSize = core.floatValue(
                core.handles().invoke("cubism.editor-model.text-layer.font-size", textLayer),
                "Editor animation text layer font size");
        final Color fillColor = readLdColor(
                core,
                core.handles().invoke("cubism.editor-model.text-layer.fill-color", textLayer),
                "Editor animation text layer fill color");
        final Color strokeColor = readLdColor(
                core,
                core.handles().invoke("cubism.editor-model.text-layer.draw-color", textLayer),
                "Editor animation text layer stroke color");
        final float strokeWidth = core.floatValue(
                core.handles().invoke("cubism.editor-model.text-layer.stroke-width", textLayer),
                "Editor animation text layer stroke width");
        final float lineFeed = core.floatValue(
                core.handles().invoke("cubism.editor-model.text-layer.line-feed", textLayer),
                "Editor animation text layer line feed");
        final boolean verticalLine = core.flag(
                core.handles().invoke("cubism.editor-model.text-layer.vertical-line", textLayer),
                "Editor animation text layer vertical line");
        final int alignCode = core.intValue(
                core.handles().invoke("cubism.editor-model.text-layer.text-align", textLayer),
                "Editor animation text layer text align");
        final AnimationTextStyle.TextAlignment textAlign = AnimationTextStyle.TextAlignment.fromHostCode(alignCode);
        final int cap = core.intValue(
                core.handles().invoke("cubism.editor-model.text-layer.cap", textLayer),
                "Editor animation text layer stroke cap");
        final int join = core.intValue(
                core.handles().invoke("cubism.editor-model.text-layer.join", textLayer),
                "Editor animation text layer stroke join");
        final float miterLimit = core.floatValue(
                core.handles().invoke("cubism.editor-model.text-layer.miter-limit", textLayer),
                "Editor animation text layer miter limit");
        return new AnimationTextStyle(
                fontName,
                fontStyle,
                fontSize,
                fillColor,
                strokeColor,
                strokeWidth,
                lineFeed,
                verticalLine,
                textAlign,
                cap,
                join,
                miterLimit);
    }

    private static Color readLdColor(final EditorTimelineAccessCore core, final Object rawColor, final String label) {
        core.requireInstance("cubism.editor-model.ld-color.class", rawColor, label + " is invalid.");
        final float r = clampUnit(
                core.floatValue(core.handles().invoke("cubism.editor-model.ld-color.red01", rawColor), label + " red"));
        final float g = clampUnit(core.floatValue(
                core.handles().invoke("cubism.editor-model.ld-color.green01", rawColor), label + " green"));
        final float b = clampUnit(core.floatValue(
                core.handles().invoke("cubism.editor-model.ld-color.blue01", rawColor), label + " blue"));
        final float a = clampUnit(core.floatValue(
                core.handles().invoke("cubism.editor-model.ld-color.alpha01", rawColor), label + " alpha"));
        return new Color(r, g, b, a);
    }

    private static float clampUnit(final float value) {
        if (value <= 0.0f) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }

    private AnimationTrackKind trackKind(final Object trackSource) {
        if (core.handles().isInstance("cubism.editor-model.track-group.class", trackSource)) {
            return AnimationTrackKind.GROUP;
        }
        if (core.handles().isInstance("cubism.editor-model.track-model.class", trackSource)) {
            return AnimationTrackKind.LIVE2D_MODEL;
        }
        if (core.handles().isInstance("cubism.editor-model.track-scene.class", trackSource)) {
            return AnimationTrackKind.SCENE;
        }
        if (core.handles().isInstance("cubism.editor-model.track-image.class", trackSource)) {
            return AnimationTrackKind.IMAGE;
        }
        if (core.handles().isInstance("cubism.editor-model.track-guide-image.class", trackSource)) {
            return AnimationTrackKind.GUIDE_IMAGE;
        }
        if (core.handles().isInstance("cubism.editor-model.track-text.class", trackSource)) {
            return AnimationTrackKind.TEXT;
        }
        if (core.handles().isInstance("cubism.editor-model.track-moc3.class", trackSource)) {
            return AnimationTrackKind.MOC3;
        }
        if (core.handles().isInstance("cubism.editor-model.track-sound.class", trackSource)) {
            return AnimationTrackKind.SOUND;
        }
        return AnimationTrackKind.OTHER;
    }

    private Optional<String> linkedGuid(
            final Object trackSource,
            final String trackClassAlias,
            final String linkAlias,
            final String linkedGuidAlias,
            final String label) {
        if (!core.handles().isInstance(trackClassAlias, trackSource)) {
            return Optional.empty();
        }
        final Object linked = core.handles().invoke(linkAlias, trackSource);
        if (linked == null) {
            return Optional.empty();
        }
        final Object rawGuid = linkedGuidAlias == null ? linked : core.handles().invoke(linkedGuidAlias, linked);
        return Optional.of(core.guidValue(rawGuid, label));
    }

    // ------------------------------------------------------------------
    // attribute projection
    // ------------------------------------------------------------------

    private List<AnimationAttribute> attributes(
            final Object trackSource, final Object sceneSource, final Object fileContent) {
        final Object effectManager =
                core.handles().invoke("cubism.editor-model.track-source.effect-manager", trackSource);
        if (effectManager == null) {
            return List.of();
        }
        core.requireInstance(
                "cubism.editor-model.effect-manager.class",
                effectManager,
                "Editor animation effect manager is invalid.");
        final List<AnimationAttribute> attributes = new ArrayList<>();
        for (Object effect : core.objectArray(
                core.handles().invoke("cubism.editor-model.effect-manager.effects", effectManager),
                "Editor animation effects")) {
            core.requireInstance("cubism.editor-model.effect.class", effect, "Editor animation effect is invalid.");
            final boolean parameterEffect =
                    core.handles().isInstance("cubism.editor-model.effect-parameter.class", effect);
            final boolean partOpacityEffect =
                    core.handles().isInstance("cubism.editor-model.effect-parts-visible.class", effect);
            final String effectId = core.text(
                    core.handles()
                            .invoke(
                                    "cubism.editor-model.id.value",
                                    core.handles().invoke("cubism.editor-model.effect.id", effect)),
                    "Editor animation effect id");
            for (Object attribute : core.objectArray(
                    core.handles().invoke("cubism.editor-model.effect.attrs", effect),
                    "Editor animation effect attributes")) {
                attributes.add(attribute(
                        attribute,
                        effectId,
                        parameterEffect,
                        partOpacityEffect,
                        trackSource,
                        sceneSource,
                        fileContent));
            }
        }
        return List.copyOf(attributes);
    }

    private AnimationAttribute attribute(
            final Object attribute,
            final String effectId,
            final boolean parameterEffect,
            final boolean partOpacityEffect,
            final Object trackSource,
            final Object sceneSource,
            final Object fileContent) {
        return projectAttribute(
                core,
                attribute,
                effectId,
                parameterEffect,
                partOpacityEffect,
                trackSource,
                sceneSource,
                fileContent,
                false);
    }

    static AnimationAttribute projectAttribute(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final String effectId,
            final boolean parameterEffect,
            final boolean partOpacityEffect,
            final Object trackSource,
            final Object sceneSource,
            final Object fileContent,
            final boolean invalidateFormAnimationOnMutation) {
        core.requireInstance("cubism.editor-model.attr.class", attribute, "Editor animation attribute is invalid.");
        final String id = core.text(
                core.handles()
                        .invoke(
                                "cubism.editor-model.id.value",
                                core.handles().invoke("cubism.editor-model.attr.id", attribute)),
                "Editor animation attribute id");
        final String name = core.text(
                core.handles().invoke("cubism.editor-model.attr.name", attribute), "Editor animation attribute name");
        final String guid = core.guidValue(
                core.handles().invoke("cubism.editor-model.attr.guid", attribute), "Editor animation attribute guid");
        final boolean active = core.flag(
                core.handles().invoke("cubism.editor-model.attr.active", attribute),
                "Editor animation attribute active flag");
        final boolean editable = core.flag(
                core.handles().invoke("cubism.editor-model.attr.editable", attribute),
                "Editor animation attribute editability");
        final AnimationAttributeKind kind = attributeKind(core, attribute);
        final Optional<ParameterId> parameterId = parameterEffect
                        && id.startsWith(PARAMETER_ATTRIBUTE_PREFIX)
                        && id.length() > PARAMETER_ATTRIBUTE_PREFIX.length()
                ? Optional.of(new ParameterId(id.substring(PARAMETER_ATTRIBUTE_PREFIX.length())))
                : Optional.empty();
        final Optional<PartId> partId = partOpacityEffect
                        && id.startsWith(PART_OPACITY_ATTRIBUTE_PREFIX)
                        && id.length() > PART_OPACITY_ATTRIBUTE_PREFIX.length()
                ? Optional.of(new PartId(id.substring(PART_OPACITY_ATTRIBUTE_PREFIX.length())))
                : Optional.empty();
        final List<AnimationKeyframe> projected = List.copyOf(keyframes(core, attribute, kind));
        return new ProjectedAttribute(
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
                projected,
                invalidateFormAnimationOnMutation);
    }

    private static List<AnimationKeyframe> keyframes(
            final EditorTimelineAccessCore core, final Object attribute, final AnimationAttributeKind kind) {
        final int[] keyFrames = core.rawIntArray(
                core.handles().invoke("cubism.editor-model.attr.key-frames", attribute),
                "Editor animation attribute keyframes");
        final Object sequence = kind == AnimationAttributeKind.FLOAT
                ? core.handles().invoke("cubism.editor-model.attr-f.value-data", attribute)
                : null;
        final boolean mutableSequence =
                sequence != null && core.handles().isInstance("cubism.editor-model.mutable-sequence.class", sequence);
        final List<AnimationKeyframe> keyframes = new ArrayList<>(keyFrames.length);
        for (int frame : keyFrames) {
            keyframes.add(keyframe(core, attribute, sequence, mutableSequence, kind, frame));
        }
        return keyframes;
    }

    private static AnimationAttributeKind attributeKind(final EditorTimelineAccessCore core, final Object attribute) {
        if (core.handles().isInstance("cubism.editor-model.attr-f.class", attribute)) {
            return AnimationAttributeKind.FLOAT;
        }
        if (core.handles().isInstance("cubism.editor-model.attr-i.class", attribute)) {
            return AnimationAttributeKind.INTEGER;
        }
        if (core.handles().isInstance("cubism.editor-model.attr-pt.class", attribute)) {
            return AnimationAttributeKind.POINT;
        }
        return AnimationAttributeKind.OTHER;
    }

    private static AnimationKeyframe keyframe(
            final EditorTimelineAccessCore core,
            final Object attribute,
            final Object sequence,
            final boolean mutableSequence,
            final AnimationAttributeKind kind,
            final int frame) {
        final Object rawValue = core.handles().invoke("cubism.editor-model.attr.value", attribute, frame);
        final OptionalDouble value;
        final Optional<Point2> pointValue;
        if (kind == AnimationAttributeKind.POINT
                && core.handles().isInstance("cubism.editor-model.vector2.class", rawValue)) {
            value = OptionalDouble.empty();
            pointValue = Optional.of(new Point2(
                    core.floatValue(core.handles().invoke("cubism.editor-model.vector2.x", rawValue), "Editor point X"),
                    core.floatValue(
                            core.handles().invoke("cubism.editor-model.vector2.y", rawValue), "Editor point Y")));
        } else if (rawValue instanceof Number number) {
            value = OptionalDouble.of(number.doubleValue());
            pointValue = Optional.empty();
        } else {
            value = OptionalDouble.empty();
            pointValue = Optional.empty();
        }
        final Optional<AnimationCurveType> curveType;
        final Optional<AnimationBezierHandle> inHandle;
        final Optional<AnimationBezierHandle> outHandle;
        final Optional<Boolean> forceFixSmoothHandle;
        if (mutableSequence) {
            curveType = Optional.of(core.curveType(
                    core.handles().invoke("cubism.editor-model.mutable-sequence.curve-type", sequence, frame)));
            final Object point = core.handles().invoke("cubism.editor-model.mutable-sequence.point", sequence, frame);
            if (point == null) {
                inHandle = Optional.empty();
                outHandle = Optional.empty();
                forceFixSmoothHandle = Optional.empty();
            } else {
                core.requireInstance(
                        "cubism.editor-model.bezier-point.class", point, "Editor animation bezier point is invalid.");
                inHandle = EditorTimelineProjections.bezierHandle(
                        core, core.handles().invoke("cubism.editor-model.bezier-point.prev", point));
                outHandle = EditorTimelineProjections.bezierHandle(
                        core, core.handles().invoke("cubism.editor-model.bezier-point.next", point));
                forceFixSmoothHandle = Optional.of(core.flag(
                        core.handles()
                                .trackCurve()
                                .bezierPointForceFixSmoothHandle()
                                .invoke(point),
                        "Editor animation bezier force-fix smooth handle"));
            }
        } else {
            curveType = Optional.empty();
            inHandle = Optional.empty();
            outHandle = Optional.empty();
            forceFixSmoothHandle = Optional.empty();
        }
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return value;
            }

            @Override
            public Optional<Point2> pointValue() {
                return pointValue;
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return curveType;
            }

            @Override
            public Optional<AnimationBezierHandle> inHandle() {
                return inHandle;
            }

            @Override
            public Optional<AnimationBezierHandle> outHandle() {
                return outHandle;
            }

            @Override
            public Optional<Boolean> forceFixSmoothHandle() {
                return forceFixSmoothHandle;
            }
        };
    }
}
