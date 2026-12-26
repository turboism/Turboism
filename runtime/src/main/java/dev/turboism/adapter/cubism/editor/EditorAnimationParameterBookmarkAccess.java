package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationParameterBookmarkSelectorContract;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Verified runtime implementation of {@link AnimationParameterBookmarkService}.
 *
 * <p>Every host class and member lookup runs through {@link VerifiedMemberResolver} against
 * {@link EditorAnimationParameterBookmarkSelectorContract}. All writes execute on
 * {@link EditorHostThread#dispatch} inside a single native {@code ACEditMode} / {@code GroupUndo}
 * envelope with {@code SimpleUndo} snapshots of the scene's
 * {@code ParameterBookmarkLabelCarrierTrackSet} and every modified track's
 * {@code ParameterBookmarkLabelSet}, followed by event-driven host view refresh via
 * {@code CustomParameterBookmarkLabelController#update()}.</p>
 */
public final class EditorAnimationParameterBookmarkAccess implements AnimationParameterBookmarkService {

    private static final int MAX_TRACK_DEPTH = 64;
    private static final String TRACK_KIND_LIVE2D_MODEL = "LIVE2D_MODEL";
    private static final String TRACK_KIND_MOC3 = "MOC3";
    private static final Method LIST_ADD_METHOD = resolveListAddMethod();

    private static Method resolveListAddMethod() {
        try {
            return List.class.getMethod("add", Object.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final VerifiedMemberResolver resolver;
    private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
            authoringCoordinator;

    /**
     * Creates a verified parameter bookmark access bound to the given resolver.
     *
     * @param resolver verified member resolver for the active Cubism host
     */
    public EditorAnimationParameterBookmarkAccess(final VerifiedMemberResolver resolver) {
        this(resolver, null);
    }

    /**
     * Creates a verified parameter bookmark access with an optional ambient transaction guard.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param authoringCoordinator optional ambient authoring transaction coordinator
     */
    public EditorAnimationParameterBookmarkAccess(
            final VerifiedMemberResolver resolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.authoringCoordinator = authoringCoordinator;
    }

    @Override
    public List<SceneBookmarksSnapshot> listScenes() {
        requireReadAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark listScenes", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final List<SceneBookmarksSnapshot> result =
                    new ArrayList<>(ctx.scenes().size());
            for (final Object sceneSource : ctx.scenes()) {
                result.add(projectScene(sceneSource));
            }
            return List.copyOf(result);
        });
    }

    @Override
    public SceneBookmarksSnapshot inspectScene(final String sceneGuid) {
        requireReadAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark inspectScene", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, sceneGuid);
            return projectScene(sceneSource);
        });
    }

    @Override
    public TrackBookmarksSnapshot inspectTrack(final String sceneGuid, final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank.");
        }
        requireReadAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark inspectTrack", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, sceneGuid);
            final Object track = resolveBookmarkHolderTrack(sceneSource, trackGuid);
            return projectTrack(track);
        });
    }

    @Override
    public BookmarkLabelSnapshot createLabel(final CreateBookmarkLabelRequest request) {
        Objects.requireNonNull(request, "request");
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark createLabel", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, request.sceneGuid());
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, request.trackGuid());
            final Object labelSet = requireTrackLabelSet(track);
            final Object trackGuidObj = requireTrackGuidObject(track);

            final Object keyObj = resolver.construct("cubism.editor-model.bookmark-key-object.create");
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-title", keyObj, request.title());
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-owner-track-guid", keyObj, trackGuidObj);
            replaceParamIdList(keyObj, request.parameterIds());
            applyPositions(
                    keyObj,
                    request.trackPosition(),
                    request.canvasPosition(),
                    request.viewPosition(),
                    request.lastWindowPosition());

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet, labelSet),
                    "Turboism: Create Parameter Bookmark Label",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.add-key-object", carrierTrackSet, keyObj),
                    () -> Boolean.TRUE.equals(resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.contains", carrierTrackSet, keyObj)));

            final List<?> labels = trackLabelsList(labelSet);
            final int index = labels.indexOf(keyObj);
            return projectLabel(keyObj, index >= 0 ? index : Math.max(0, labels.size() - 1));
        });
    }

    @Override
    public BookmarkLabelSnapshot updateLabel(final UpdateBookmarkLabelRequest request) {
        Objects.requireNonNull(request, "request");
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark updateLabel", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, request.sceneGuid());
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, request.trackGuid());
            final Object labelSet = requireTrackLabelSet(track);
            final List<?> labels = trackLabelsList(labelSet);
            final Object keyObj = requireLabelAtIndex(labels, request.labelIndex(), request.trackGuid());

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet, labelSet),
                    "Turboism: Update Parameter Bookmark Label",
                    () -> {
                        if (request.title() != null) {
                            resolver.invoke(
                                    "cubism.editor-model.bookmark-key-object.set-title", keyObj, request.title());
                        }
                        if (request.parameterIds() != null) {
                            replaceParamIdList(keyObj, request.parameterIds());
                        }
                        applyPositions(
                                keyObj,
                                request.trackPosition(),
                                request.canvasPosition(),
                                request.viewPosition(),
                                request.lastWindowPosition());
                    },
                    () -> request.title() == null
                            || request.title()
                                    .equals(resolver.invoke("cubism.editor-model.bookmark-key-object.title", keyObj)));

            return projectLabel(keyObj, request.labelIndex());
        });
    }

    @Override
    public SceneBookmarksSnapshot deleteLabel(final DeleteBookmarkLabelRequest request) {
        Objects.requireNonNull(request, "request");
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark deleteLabel", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, request.sceneGuid());
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, request.trackGuid());
            final Object labelSet = requireTrackLabelSet(track);
            final List<?> labels = trackLabelsList(labelSet);
            final Object keyObj = requireLabelAtIndex(labels, request.labelIndex(), request.trackGuid());

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet, labelSet),
                    "Turboism: Delete Parameter Bookmark Label",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.remove-key-object",
                            carrierTrackSet,
                            keyObj),
                    () -> !Boolean.TRUE.equals(resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.contains", carrierTrackSet, keyObj)));

            return projectScene(sceneSource);
        });
    }

    @Override
    public SceneBookmarksSnapshot addCarrierTrack(
            final String sceneGuid, final String trackGuid, final Integer insertIndex) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank.");
        }
        if (insertIndex != null && insertIndex < 0) {
            throw new IllegalArgumentException("insertIndex must be >= 0 when provided.");
        }
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark addCarrierTrack", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, sceneGuid);
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, trackGuid);
            final Object trackGuidObj = requireTrackGuidObject(track);
            final int effectiveIndex = insertIndex == null ? -1 : insertIndex;

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet),
                    "Turboism: Add Parameter Bookmark Carrier Track",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.add-track",
                            carrierTrackSet,
                            trackGuidObj,
                            effectiveIndex),
                    () -> true);

            return projectScene(sceneSource);
        });
    }

    @Override
    public SceneBookmarksSnapshot removeCarrierTrack(final String sceneGuid, final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank.");
        }
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark removeCarrierTrack", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, sceneGuid);
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, trackGuid);
            final Object labelSet = requireTrackLabelSet(track);
            final Object trackGuidObj = requireTrackGuidObject(track);

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet, labelSet),
                    "Turboism: Remove Parameter Bookmark Carrier Track",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.remove-track",
                            carrierTrackSet,
                            trackGuidObj),
                    () -> trackLabelsList(labelSet).isEmpty());

            return projectScene(sceneSource);
        });
    }

    @Override
    public SceneBookmarksSnapshot reorderCarrierTrack(
            final String sceneGuid, final String trackGuid, final String beforeTrackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank.");
        }
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark reorderCarrierTrack", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, sceneGuid);
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object moveTrack = resolveBookmarkHolderTrack(sceneSource, trackGuid);
            final Object moveGuidObj = requireTrackGuidObject(moveTrack);
            final Object beforeGuidObj;
            if (beforeTrackGuid == null || beforeTrackGuid.isBlank()) {
                beforeGuidObj = null;
            } else {
                final Object beforeTrack = resolveBookmarkHolderTrack(sceneSource, beforeTrackGuid);
                beforeGuidObj = requireTrackGuidObject(beforeTrack);
            }

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet),
                    "Turboism: Reorder Parameter Bookmark Carrier Track",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.track-change-order",
                            carrierTrackSet,
                            moveGuidObj,
                            beforeGuidObj),
                    () -> true);

            return projectScene(sceneSource);
        });
    }

    @Override
    public TrackBookmarksSnapshot reorderLabel(final ReorderBookmarkLabelRequest request) {
        Objects.requireNonNull(request, "request");
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark reorderLabel", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, request.sceneGuid());
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object track = resolveBookmarkHolderTrack(sceneSource, request.trackGuid());
            final Object labelSet = requireTrackLabelSet(track);
            final List<?> labels = trackLabelsList(labelSet);
            final Object moveObj = requireLabelAtIndex(labels, request.labelIndex(), request.trackGuid());
            final Object beforeObj = request.beforeLabelIndex() == null
                    ? null
                    : requireLabelAtIndex(labels, request.beforeLabelIndex(), request.trackGuid());

            writeWithUndo(
                    sceneDoc,
                    List.of(carrierTrackSet, labelSet),
                    "Turboism: Reorder Parameter Bookmark Label",
                    () -> resolver.invoke(
                            "cubism.editor-model.bookmark-carrier-track-set.key-object-change-order",
                            carrierTrackSet,
                            moveObj,
                            beforeObj),
                    () -> true);

            return projectTrack(track);
        });
    }

    @Override
    public CopyBookmarkLabelsResult copyLabels(final CopyBookmarkLabelsRequest request) {
        Objects.requireNonNull(request, "request");
        requireWriteAuthorization();
        return EditorHostThread.dispatch("Cubism animation parameter bookmark copyLabels", () -> {
            final ActiveAnimationContext ctx = resolveActiveAnimationContext();
            final Object sceneSource = resolveScene(ctx, request.sceneGuid());
            final Object sceneDoc = resolveSceneDocument(ctx, sceneSource);
            final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);
            final Object sourceTrack = resolveBookmarkHolderTrack(sceneSource, request.sourceTrackGuid());
            final Object sourceLabelSet = requireTrackLabelSet(sourceTrack);
            final List<?> sourceAllLabels = trackLabelsList(sourceLabelSet);

            // Validate and deduplicate target tracks
            final Set<String> seenTargets = new LinkedHashSet<>();
            final List<Object> targetTracks =
                    new ArrayList<>(request.targetTrackGuids().size());
            final List<Object> undoTargets = new ArrayList<>();
            undoTargets.add(carrierTrackSet);
            for (final String targetGuid : request.targetTrackGuids()) {
                if (request.sourceTrackGuid().equals(targetGuid)) {
                    throw new IllegalArgumentException(
                            "targetTrackGuids must not contain sourceTrackGuid: " + targetGuid);
                }
                if (!seenTargets.add(targetGuid)) {
                    throw new IllegalArgumentException("Duplicate targetTrackGuid: " + targetGuid);
                }
                final Object targetTrack = resolveBookmarkHolderTrack(sceneSource, targetGuid);
                targetTracks.add(targetTrack);
                undoTargets.add(requireTrackLabelSet(targetTrack));
            }

            // Select source labels
            final List<Object> selectedSourceLabels = selectSourceLabels(sourceAllLabels, request);
            if (selectedSourceLabels.isEmpty()) {
                final List<TrackCopyDiagnostic> emptyDiagnostics = new ArrayList<>(targetTracks.size());
                for (final String targetGuid : request.targetTrackGuids()) {
                    emptyDiagnostics.add(new TrackCopyDiagnostic(targetGuid, 0, 0, 0, List.of(), List.of()));
                }
                return new CopyBookmarkLabelsResult(
                        sceneGuidOf(sceneSource),
                        request.sourceTrackGuid(),
                        emptyDiagnostics,
                        projectScene(sceneSource));
            }

            // Pre-compute missing parameter diagnostics per target so FAIL_ON_MISSING aborts cleanly before mutation
            final Map<String, Set<ParameterId>> missingByTarget = new LinkedHashMap<>();
            for (final Object targetTrack : targetTracks) {
                final String targetGuid = trackGuidOf(targetTrack);
                final Object paramSourceSet = parameterSourceSetOf(targetTrack);
                final Set<ParameterId> missing = new LinkedHashSet<>();
                for (final Object srcLabel : selectedSourceLabels) {
                    for (final ParameterId paramId : parameterIdsOf(srcLabel)) {
                        if (!targetHasParameter(paramSourceSet, paramId)) {
                            missing.add(paramId);
                        }
                    }
                }
                if (request.missingParameterPolicy() == MissingParameterPolicy.FAIL_ON_MISSING && !missing.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Target track " + targetGuid + " is missing parameter(s): " + missing);
                }
                missingByTarget.put(targetGuid, missing);
            }

            final List<TrackCopyDiagnostic> diagnostics = new ArrayList<>(targetTracks.size());
            writeWithUndo(
                    sceneDoc,
                    undoTargets,
                    "Turboism: Copy Parameter Bookmark Labels",
                    () -> {
                        for (final Object targetTrack : targetTracks) {
                            final String targetGuid = trackGuidOf(targetTrack);
                            final Object targetGuidObj = requireTrackGuidObject(targetTrack);
                            final Object targetLabelSet = requireTrackLabelSet(targetTrack);
                            final Set<ParameterId> missingParams = missingByTarget.getOrDefault(targetGuid, Set.of());

                            int copiedCount = 0;
                            int skippedCount = 0;
                            int overwrittenCount = 0;
                            final List<BookmarkLabelSnapshot> writtenLabels = new ArrayList<>();

                            for (final Object srcLabel : selectedSourceLabels) {
                                final Object copyCtx = resolver.construct("cubism.editor-model.copy-context.create");
                                final Object cloned = resolver.invoke(
                                        "cubism.editor-model.bookmark-key-object.deep-copy", srcLabel, copyCtx);
                                resolver.invoke(
                                        "cubism.editor-model.bookmark-key-object.set-owner-track-guid",
                                        cloned,
                                        targetGuidObj);

                                if (request.missingParameterPolicy() == MissingParameterPolicy.FILTER_MISSING
                                        && !missingParams.isEmpty()) {
                                    final List<ParameterId> filtered = new ArrayList<>();
                                    for (final ParameterId pid : parameterIdsOf(cloned)) {
                                        if (!missingParams.contains(pid)) {
                                            filtered.add(pid);
                                        }
                                    }
                                    replaceParamIdList(cloned, filtered);
                                }

                                final List<?> existingTargetLabels = new ArrayList<>(trackLabelsList(targetLabelSet));
                                final CopyConflictPolicy policy = request.conflictPolicy();
                                if (policy == CopyConflictPolicy.SKIP_DUPLICATE_PARAMS) {
                                    boolean duplicate = false;
                                    for (final Object existing : existingTargetLabels) {
                                        if (Boolean.TRUE.equals(resolver.invoke(
                                                "cubism.editor-model.bookmark-key-object.is-same-param-list",
                                                existing,
                                                cloned))) {
                                            duplicate = true;
                                            break;
                                        }
                                    }
                                    if (duplicate) {
                                        skippedCount++;
                                        continue;
                                    }
                                    resolver.invoke(
                                            "cubism.editor-model.bookmark-carrier-track-set.add-key-object",
                                            carrierTrackSet,
                                            cloned);
                                    copiedCount++;
                                    final List<?> updatedLabels = trackLabelsList(targetLabelSet);
                                    writtenLabels.add(projectLabel(cloned, Math.max(0, updatedLabels.indexOf(cloned))));
                                } else if (policy == CopyConflictPolicy.OVERWRITE_SAME_TITLE) {
                                    final String clonedTitle = labelTitleOf(cloned);
                                    Object matchedExisting = null;
                                    for (final Object existing : existingTargetLabels) {
                                        if (clonedTitle.equals(labelTitleOf(existing))) {
                                            matchedExisting = existing;
                                            break;
                                        }
                                    }
                                    if (matchedExisting != null) {
                                        resolver.invoke(
                                                "cubism.editor-model.bookmark-carrier-track-set.remove-key-object",
                                                carrierTrackSet,
                                                matchedExisting);
                                        overwrittenCount++;
                                    } else {
                                        copiedCount++;
                                    }
                                    resolver.invoke(
                                            "cubism.editor-model.bookmark-carrier-track-set.add-key-object",
                                            carrierTrackSet,
                                            cloned);
                                    final List<?> updatedLabels = trackLabelsList(targetLabelSet);
                                    writtenLabels.add(projectLabel(cloned, Math.max(0, updatedLabels.indexOf(cloned))));
                                } else {
                                    resolver.invoke(
                                            "cubism.editor-model.bookmark-carrier-track-set.add-key-object",
                                            carrierTrackSet,
                                            cloned);
                                    copiedCount++;
                                    final List<?> updatedLabels = trackLabelsList(targetLabelSet);
                                    writtenLabels.add(projectLabel(cloned, Math.max(0, updatedLabels.indexOf(cloned))));
                                }
                            }

                            diagnostics.add(new TrackCopyDiagnostic(
                                    targetGuid,
                                    copiedCount,
                                    skippedCount,
                                    overwrittenCount,
                                    List.copyOf(missingParams),
                                    writtenLabels));
                        }
                    },
                    () -> true);

            return new CopyBookmarkLabelsResult(
                    sceneGuidOf(sceneSource), request.sourceTrackGuid(), diagnostics, projectScene(sceneSource));
        });
    }

    // ------------------------------------------------------------------
    // Authorization
    // ------------------------------------------------------------------

    private void requireReadAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationParameterBookmarkSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationParameterBookmarkSelectorContract.READ_CAPABILITY_ID,
                EditorAnimationParameterBookmarkSelectorContract.READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation parameter bookmark reading is unavailable without exact verified host evidence.");
        }
    }

    private void requireWriteAuthorization() {
        if (!resolver.authorizesFeature(
                EditorAnimationParameterBookmarkSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationParameterBookmarkSelectorContract.WRITE_CAPABILITY_ID,
                EditorAnimationParameterBookmarkSelectorContract.WRITE_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Animation parameter bookmark writing is unavailable without exact verified host evidence.");
        }
    }

    // ------------------------------------------------------------------
    // Active animation & scene resolution
    // ------------------------------------------------------------------

    private record ActiveAnimationContext(
            Object fileContent, Object activeSceneSource, Object activeSceneDoc, List<Object> scenes) {}

    private ActiveAnimationContext resolveActiveAnimationContext() {
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        if (app == null) {
            throw new IllegalStateException("Cubism application controller is unavailable.");
        }
        final Object currentDoc = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (currentDoc == null) {
            throw new IllegalStateException("No active animation document is open.");
        }

        if (resolver.isInstance("cubism.editor-model.animation-file-content.class", currentDoc)) {
            final Object animation =
                    resolver.invoke("cubism.editor-model.animation-file-content.animation", currentDoc);
            if (animation == null || !resolver.isInstance("cubism.editor-model.animation.class", animation)) {
                throw new IllegalStateException("Active animation file content has no animation model.");
            }
            final List<Object> scenes = copyList(resolver.invoke("cubism.editor-model.animation.scenes", animation));
            final Object currentScene = resolver.invoke("cubism.editor-model.animation.current-scene", animation);
            final Object currentSceneDoc =
                    resolver.invoke("cubism.editor-model.animation-file-content.current-scene-doc", currentDoc);
            return new ActiveAnimationContext(currentDoc, currentScene, currentSceneDoc, scenes);
        }

        if (resolver.isInstance("cubism.editor-model.scene-document.class", currentDoc)) {
            final Object activeScene = resolver.invoke("cubism.editor-model.scene-document.scene-source", currentDoc);
            if (activeScene == null) {
                throw new IllegalStateException("Active animation scene document has no scene source.");
            }
            final Object project = resolver.invoke("cubism.editor-model.app-controller.current-project", app);
            if (project != null && resolver.isInstance("cubism.editor-model.project.class", project)) {
                for (final Object child : copyList(resolver.invoke("cubism.editor-model.project.children", project))) {
                    if (!resolver.isInstance("cubism.editor-model.animation-file-content.class", child)) {
                        continue;
                    }
                    final Object animation =
                            resolver.invoke("cubism.editor-model.animation-file-content.animation", child);
                    if (animation == null) {
                        continue;
                    }
                    final List<Object> scenes =
                            copyList(resolver.invoke("cubism.editor-model.animation.scenes", animation));
                    if (scenes.contains(activeScene)) {
                        return new ActiveAnimationContext(child, activeScene, currentDoc, scenes);
                    }
                }
            }
            return new ActiveAnimationContext(null, activeScene, currentDoc, List.of(activeScene));
        }

        throw new IllegalStateException("No active animation document is open.");
    }

    private Object resolveScene(final ActiveAnimationContext ctx, final String sceneGuid) {
        if (sceneGuid == null || sceneGuid.isBlank()) {
            if (ctx.activeSceneSource() != null) {
                return ctx.activeSceneSource();
            }
            if (!ctx.scenes().isEmpty()) {
                return ctx.scenes().get(0);
            }
            throw new IllegalStateException("Active animation document has no scenes.");
        }
        for (final Object candidate : ctx.scenes()) {
            if (sceneGuid.equals(sceneGuidOf(candidate))) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Animation scene not found: " + sceneGuid);
    }

    private Object resolveSceneDocument(final ActiveAnimationContext ctx, final Object sceneSource) {
        if (ctx.activeSceneDoc() != null
                && resolver.isInstance("cubism.editor-model.scene-document.class", ctx.activeSceneDoc())
                && resolver.invoke("cubism.editor-model.scene-document.scene-source", ctx.activeSceneDoc())
                        == sceneSource) {
            return ctx.activeSceneDoc();
        }
        if (ctx.fileContent() != null
                && resolver.isInstance("cubism.editor-model.animation-file-content.class", ctx.fileContent())) {
            for (final Object candidate : copyList(
                    resolver.invoke("cubism.editor-model.animation-file-content.scene-docs", ctx.fileContent()))) {
                if (resolver.isInstance("cubism.editor-model.scene-document.class", candidate)
                        && resolver.invoke("cubism.editor-model.scene-document.scene-source", candidate)
                                == sceneSource) {
                    return candidate;
                }
            }
        }
        throw new IllegalStateException(
                "Animation scene document is unavailable for scene: " + sceneGuidOf(sceneSource));
    }

    // ------------------------------------------------------------------
    // Track resolution & validation
    // ------------------------------------------------------------------

    private List<Object> collectAllTracks(final Object sceneSource) {
        final Object rootTrack = resolver.invoke("cubism.editor-model.scene-source.root-track", sceneSource);
        final List<Object> result = new ArrayList<>();
        if (rootTrack != null) {
            collectTracksRecursive(rootTrack, 0, result);
        }
        return result;
    }

    private void collectTracksRecursive(final Object track, final int depth, final List<Object> out) {
        if (depth > MAX_TRACK_DEPTH) {
            return;
        }
        out.add(track);
        if (resolver.isInstance("cubism.editor-model.track-group.class", track)) {
            for (final Object child : copyList(resolver.invoke("cubism.editor-model.track-group.children", track))) {
                if (child != null) {
                    collectTracksRecursive(child, depth + 1, out);
                }
            }
        }
    }

    private Object resolveBookmarkHolderTrack(final Object sceneSource, final String trackGuid) {
        for (final Object track : collectAllTracks(sceneSource)) {
            if (trackGuid.equals(trackGuidOf(track))) {
                if (!isBookmarkHolderTrack(track)) {
                    throw new UnsupportedOperationException(
                            "Track does not support parameter bookmarks (non-model track): " + trackGuid);
                }
                return track;
            }
        }
        throw new IllegalArgumentException("Track not found in scene: " + trackGuid);
    }

    private boolean isBookmarkHolderTrack(final Object track) {
        return resolver.isInstance("cubism.editor-model.bookmark-holder.class", track)
                || resolver.isInstance("cubism.editor-model.track-model.class", track)
                || resolver.isInstance("cubism.editor-model.track-moc3.class", track);
    }

    private Object requireCarrierTrackSet(final Object sceneSource) {
        final Object carrier =
                resolver.invoke("cubism.editor-model.scene-source.bookmark-carrier-track-set", sceneSource);
        if (carrier == null) {
            throw new IllegalStateException(
                    "ParameterBookmarkLabelCarrierTrackSet is unavailable on scene: " + sceneGuidOf(sceneSource));
        }
        return carrier;
    }

    private Object requireTrackLabelSet(final Object track) {
        final Object labelSet;
        if (resolver.isInstance("cubism.editor-model.track-model.class", track)) {
            labelSet = resolver.invoke("cubism.editor-model.track-model.bookmark-label-set", track);
        } else if (resolver.isInstance("cubism.editor-model.track-moc3.class", track)) {
            labelSet = resolver.invoke("cubism.editor-model.track-moc3.bookmark-label-set", track);
        } else {
            labelSet = resolver.invoke("cubism.editor-model.bookmark-holder.label-set", track);
        }
        if (labelSet == null) {
            throw new IllegalStateException("ParameterBookmarkLabelSet is unavailable on track: " + trackGuidOf(track));
        }
        return labelSet;
    }

    private Object parameterSourceSetOf(final Object track) {
        final Object modelSource;
        if (resolver.isInstance("cubism.editor-model.track-model.class", track)) {
            modelSource = resolver.invoke("cubism.editor-model.track-model.model-source", track);
        } else if (resolver.isInstance("cubism.editor-model.track-moc3.class", track)) {
            modelSource = resolver.invoke("cubism.editor-model.track-moc3.model-source", track);
        } else {
            return null;
        }
        return modelSource == null
                ? null
                : resolver.invoke("cubism.editor-model.model-source.parameter-source-set", modelSource);
    }

    private boolean targetHasParameter(final Object paramSourceSet, final ParameterId paramId) {
        if (paramSourceSet == null) {
            return false;
        }
        final Object hostParamId = resolver.construct("cubism.editor-model.parameter-id.create", paramId.value());
        final Object found =
                resolver.invoke("cubism.editor-model.parameter-source-set.get-by-id", paramSourceSet, hostParamId);
        return found != null;
    }

    private Object requireTrackGuidObject(final Object track) {
        final Object guid = resolver.isInstance("cubism.editor-model.bookmark-holder.class", track)
                ? resolver.invoke("cubism.editor-model.bookmark-holder.track-guid", track)
                : resolver.invoke("cubism.editor-model.track-source.guid", track);
        if (guid == null) {
            throw new IllegalStateException("Track GUID is null.");
        }
        return guid;
    }

    private List<?> trackLabelsList(final Object labelSet) {
        final Object raw = resolver.invoke("cubism.editor-model.bookmark-label-set.labels", labelSet);
        if (raw instanceof List<?> list) {
            return list;
        }
        throw new IllegalStateException("ParameterBookmarkLabelSet#getLabels() did not return a List.");
    }

    private static Object requireLabelAtIndex(final List<?> labels, final int index, final String trackGuid) {
        if (index < 0 || index >= labels.size()) {
            throw new IllegalArgumentException("Bookmark label index " + index + " out of bounds for track " + trackGuid
                    + " (size=" + labels.size() + ").");
        }
        return labels.get(index);
    }

    private List<Object> selectSourceLabels(final List<?> sourceAllLabels, final CopyBookmarkLabelsRequest request) {
        final boolean hasIndices = !request.labelIndices().isEmpty();
        final boolean hasTitles = !request.labelTitles().isEmpty();
        if (!hasIndices && !hasTitles) {
            return new ArrayList<>(sourceAllLabels);
        }
        final List<Object> selected = new ArrayList<>();
        final Set<Object> seen = new LinkedHashSet<>();
        if (hasIndices) {
            for (final int idx : request.labelIndices()) {
                final Object label = requireLabelAtIndex(sourceAllLabels, idx, request.sourceTrackGuid());
                if (seen.add(label)) {
                    selected.add(label);
                }
            }
        }
        if (hasTitles) {
            final Set<String> wantedTitles = new LinkedHashSet<>(request.labelTitles());
            for (final Object label : sourceAllLabels) {
                if (wantedTitles.contains(labelTitleOf(label)) && seen.add(label)) {
                    selected.add(label);
                }
            }
        }
        return selected;
    }

    // ------------------------------------------------------------------
    // Projection helpers
    // ------------------------------------------------------------------

    private SceneBookmarksSnapshot projectScene(final Object sceneSource) {
        final String sceneGuid = sceneGuidOf(sceneSource);
        final String sceneName = sceneNameOf(sceneSource);
        final Object carrierTrackSet = requireCarrierTrackSet(sceneSource);

        final List<String> sortedCarrierTrackGuids = new ArrayList<>();
        for (final Object guidObj : copyList(
                resolver.invoke("cubism.editor-model.bookmark-carrier-track-set.sorted-track", carrierTrackSet))) {
            if (guidObj != null) {
                sortedCarrierTrackGuids.add(guidText(guidObj));
            }
        }

        final List<TrackBookmarksSnapshot> tracks = new ArrayList<>();
        for (final Object track : collectAllTracks(sceneSource)) {
            if (isBookmarkHolderTrack(track)) {
                tracks.add(projectTrack(track));
            }
        }

        final List<BookmarkLabelSnapshot> allLabels = new ArrayList<>();
        final List<?> rawAll = copyList(
                resolver.invoke("cubism.editor-model.bookmark-carrier-track-set.all-key-object-list", carrierTrackSet));
        for (int i = 0; i < rawAll.size(); i++) {
            final Object keyObj = rawAll.get(i);
            if (keyObj != null) {
                allLabels.add(projectLabel(keyObj, i));
            }
        }

        return new SceneBookmarksSnapshot(sceneGuid, sceneName, sortedCarrierTrackGuids, tracks, allLabels);
    }

    private TrackBookmarksSnapshot projectTrack(final Object track) {
        final String trackGuid = trackGuidOf(track);
        final String trackName = trackNameOf(track);
        final String trackKind = resolver.isInstance("cubism.editor-model.track-moc3.class", track)
                ? TRACK_KIND_MOC3
                : TRACK_KIND_LIVE2D_MODEL;
        final Object labelSet = requireTrackLabelSet(track);
        final List<?> rawLabels = trackLabelsList(labelSet);
        final List<BookmarkLabelSnapshot> labels = new ArrayList<>(rawLabels.size());
        for (int i = 0; i < rawLabels.size(); i++) {
            final Object keyObj = rawLabels.get(i);
            if (keyObj != null) {
                labels.add(projectLabel(keyObj, i));
            }
        }
        return new TrackBookmarksSnapshot(trackGuid, trackName, trackKind, labels);
    }

    private BookmarkLabelSnapshot projectLabel(final Object keyObj, final int index) {
        final String title = labelTitleOf(keyObj);
        final Object ownerGuidObj = resolver.invoke("cubism.editor-model.bookmark-key-object.owner-track-guid", keyObj);
        final String ownerGuid = ownerGuidObj == null ? "" : guidText(ownerGuidObj);
        final List<ParameterId> paramIds = parameterIdsOf(keyObj);
        final BookmarkPosition trackPos =
                projectPosition(resolver.invoke("cubism.editor-model.bookmark-key-object.track-position", keyObj));
        final BookmarkPosition canvasPos =
                projectPosition(resolver.invoke("cubism.editor-model.bookmark-key-object.canvas-position", keyObj));
        final BookmarkPosition viewPos =
                projectPosition(resolver.invoke("cubism.editor-model.bookmark-key-object.view-position", keyObj));
        final BookmarkWindowPosition windowPos = projectWindowPosition(
                resolver.invoke("cubism.editor-model.bookmark-key-object.last-window-pos", keyObj));
        return new BookmarkLabelSnapshot(index, title, ownerGuid, paramIds, trackPos, canvasPos, viewPos, windowPos);
    }

    private BookmarkPosition projectPosition(final Object vec) {
        if (vec == null) {
            return null;
        }
        final float x = ((Number) resolver.invoke("cubism.editor-model.vector.x", vec)).floatValue();
        final float y = ((Number) resolver.invoke("cubism.editor-model.vector.y", vec)).floatValue();
        return new BookmarkPosition(x, y);
    }

    private BookmarkWindowPosition projectWindowPosition(final Object cpoint) {
        if (cpoint == null) {
            return null;
        }
        final int x = ((Number) resolver.invoke("cubism.editor-model.cpoint.x", cpoint)).intValue();
        final int y = ((Number) resolver.invoke("cubism.editor-model.cpoint.y", cpoint)).intValue();
        return new BookmarkWindowPosition(x, y);
    }

    private List<ParameterId> parameterIdsOf(final Object keyObj) {
        final Object rawList = resolver.invoke("cubism.editor-model.bookmark-key-object.param-id-list", keyObj);
        final List<?> items = copyList(rawList);
        final List<ParameterId> result = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (item != null) {
                final String rawId = item.toString();
                if (rawId != null && !rawId.isBlank()) {
                    result.add(new ParameterId(rawId));
                }
            }
        }
        return result;
    }

    private void replaceParamIdList(final Object keyObj, final List<ParameterId> parameterIds) {
        final Object rawList = resolver.invoke("cubism.editor-model.bookmark-key-object.param-id-list", keyObj);
        if (!(rawList instanceof List<?> rawMutable)) {
            throw new IllegalStateException("CustomListKeyObject#getParamIdList() did not return a mutable List.");
        }
        rawMutable.clear();
        for (final ParameterId pid : parameterIds) {
            final Object hostParamId = resolver.construct("cubism.editor-model.parameter-id.create", pid.value());
            try {
                LIST_ADD_METHOD.invoke(rawMutable, hostParamId);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to append ParameterId to CustomListKeyObject paramIdList.", e);
            }
        }
    }

    private void applyPositions(
            final Object keyObj,
            final BookmarkPosition trackPosition,
            final BookmarkPosition canvasPosition,
            final BookmarkPosition viewPosition,
            final BookmarkWindowPosition lastWindowPosition) {
        if (trackPosition != null) {
            final Object vec =
                    resolver.construct("cubism.editor-model.vector.create", trackPosition.x(), trackPosition.y());
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-track-position", keyObj, vec);
        }
        if (canvasPosition != null) {
            final Object vec =
                    resolver.construct("cubism.editor-model.vector.create", canvasPosition.x(), canvasPosition.y());
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-canvas-position", keyObj, vec);
        }
        if (viewPosition != null) {
            final Object vec =
                    resolver.construct("cubism.editor-model.vector.create", viewPosition.x(), viewPosition.y());
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-view-position", keyObj, vec);
        }
        if (lastWindowPosition != null) {
            final Object cpoint = resolver.construct(
                    "cubism.editor-model.cpoint.create", lastWindowPosition.x(), lastWindowPosition.y());
            resolver.invoke("cubism.editor-model.bookmark-key-object.set-last-window-pos", keyObj, cpoint);
        }
    }

    // ------------------------------------------------------------------
    // Native ACEditMode / GroupUndo write envelope & event-driven refresh
    // ------------------------------------------------------------------

    private void writeWithUndo(
            final Object sceneDocument,
            final List<?> undoTargets,
            final String label,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism animation parameter bookmark write");
        if (authoringCoordinator != null) {
            authoringCoordinator.requireNoAmbientTransaction("Animation parameter bookmark write: " + label);
        }
        final Object editMode = resolver.invoke("cubism.editor-model.scene-document.current-edit-mode", sceneDocument);
        if (editMode == null) {
            throw new IllegalStateException("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack = resolver.invoke("cubism.editor-model.scene-document.complete-pack", sceneDocument);
        final Object edit = resolver.invoke("cubism.editor-model.edit-mode-base.begin", editMode, label);
        boolean undoAdmitted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            final Object listener =
                    resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                        refreshHostViews(sceneDocument, completePack);
                        return null;
                    });
            final Object listenerAccepted = resolver.invoke("cubism.editor-model.undo.add-listener", edit, listener);
            if (!(listenerAccepted instanceof Boolean listenerValue) || !listenerValue) {
                throw new IllegalStateException("Cubism rejected the parameter bookmark group Undo listener.");
            }
            for (final Object undoTarget : undoTargets) {
                final Object undo =
                        resolver.construct("cubism.editor-model.simple-undo.create", label, undoTarget, null);
                final Object accepted = resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE);
                if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
                    throw new IllegalStateException("Cubism rejected the parameter bookmark Undo entry.");
                }
                undoAdmitted = true;
            }
            mutation.run();
            if (!verifyApplied.getAsBoolean()) {
                throw new IllegalStateException("Animation parameter bookmark postcondition failed: " + label);
            }
            refreshHostViews(sceneDocument, completePack);
            resolver.invoke("cubism.editor-model.scene-document.update-modified", sceneDocument);
            completed = true;
        } catch (Throwable failure) {
            // @containment-exempt: edit-mode cleanup and rollback must run in finally before rethrowing
            primaryFailure = failure;
            throw failure;
        } finally {
            finishEdit(editMode, edit, completed, undoAdmitted, primaryFailure);
        }
    }

    private void refreshHostViews(final Object sceneDocument, final Object completePack) {
        if (completePack != null) {
            resolver.invoke("cubism.editor-model.complete-pack.update-project", completePack);
            resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
        }
        final Object rawViewContexts =
                resolver.invoke("cubism.editor-model.scene-document.view-contexts", sceneDocument);
        for (final Object viewContext : copyList(rawViewContexts)) {
            if (viewContext != null
                    && resolver.isInstance("cubism.editor-model.scene-view-context.class", viewContext)) {
                final Object controller =
                        resolver.invoke("cubism.editor-model.scene-view-context.bookmark-controller", viewContext);
                if (controller != null
                        && resolver.isInstance("cubism.editor-model.bookmark-controller.class", controller)) {
                    resolver.invoke("cubism.editor-model.bookmark-controller.update", controller);
                }
            }
        }
    }

    private void finishEdit(
            final Object editMode,
            final Object edit,
            final boolean completed,
            final boolean undoAdmitted,
            final Throwable primaryFailure) {
        Throwable cleanupFailure = null;
        if (!completed && undoAdmitted) {
            try {
                resolver.invoke("cubism.editor-model.undo.group-undo", edit);
            } catch (Throwable rollbackFailure) {
                // @containment-exempt: edit-mode end must run before rethrowing with fatal error prioritized
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, rollbackFailure);
            }
        }
        try {
            resolver.invoke("cubism.editor-model.edit-mode-base.end", editMode, Boolean.valueOf(!completed), null);
        } catch (Throwable endFailure) {
            // @containment-exempt: cleanup failure merged with fatal error prioritized before rethrow
            cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, endFailure);
        }
        if (cleanupFailure != null) {
            if (primaryFailure != null) {
                final Throwable merged = FatalErrors.mergeForCleanup(primaryFailure, cleanupFailure);
                if (merged == primaryFailure) {
                    return;
                }
                rethrowUnchecked(merged);
            }
            rethrowUnchecked(cleanupFailure);
        }
    }

    private static void rethrowUnchecked(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new IllegalStateException("Animation parameter bookmark write cleanup failed.", failure);
    }

    // ------------------------------------------------------------------
    // Small value helpers
    // ------------------------------------------------------------------

    private String sceneGuidOf(final Object sceneSource) {
        final Object guid = resolver.invoke("cubism.editor-model.scene-source.guid", sceneSource);
        return guid == null ? "" : guidText(guid);
    }

    private String sceneNameOf(final Object sceneSource) {
        final Object name = resolver.invoke("cubism.editor-model.scene-source.scene-name", sceneSource);
        return name == null ? "" : name.toString();
    }

    private String trackGuidOf(final Object track) {
        final Object guid = resolver.invoke("cubism.editor-model.track-source.guid", track);
        return guid == null ? "" : guidText(guid);
    }

    private String trackNameOf(final Object track) {
        final Object name = resolver.invoke("cubism.editor-model.track-source.name", track);
        return name == null ? "" : name.toString();
    }

    private String labelTitleOf(final Object keyObj) {
        final Object title = resolver.invoke("cubism.editor-model.bookmark-key-object.title", keyObj);
        return title == null ? "" : title.toString();
    }

    private String guidText(final Object guid) {
        final Object value = resolver.invoke("cubism.editor-model.guid.value", guid);
        return value == null ? "" : value.toString();
    }

    private static List<Object> copyList(final Object raw) {
        if (raw instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        return List.of();
    }
}
