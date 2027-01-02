package dev.turboism.adapter.cubism.command.motion;

import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates three-phase off-EDT scene import from {@code .can3} animation files and provides
 * EDT dispatch, scene-list validation, deep-copy, refresh, and edit-cancellation helpers for
 * {@code IMPORT_SCENE_FROM_ANIMATION}.
 */
public final class SceneImportOrchestrator {

    /** Diagnostic label for the Phase 1 EDT pre-check dispatch. */
    public static final String PRECHECK_LABEL = "Cubism scene import pre-check";

    /** Diagnostic label for the Phase 3 EDT host commit dispatch. */
    public static final String COMMIT_LABEL = "Cubism scene import host commit";

    /**
     * Validated active scene target snapshot captured on the Swing EDT.
     *
     * @param earlyResult non-null when target validation failed and the command should return immediately
     * @param sceneDoc active native scene document
     * @param content active native animation content
     * @param targetResourceManager target animation resource manager
     * @param targetRootGroup target animation resource root group
     * @param editMode active scene document edit mode
     */
    public record TargetContext(
            EditorCommandResult earlyResult,
            Object sceneDoc,
            Object content,
            Object targetResourceManager,
            Object targetRootGroup,
            Object editMode) {

        /**
         * Creates a failed target-validation result.
         *
         * @param result early failure or invalid-state result
         * @return target context carrying {@code earlyResult}
         */
        public static TargetContext failure(final EditorCommandResult result) {
            return new TargetContext(result, null, null, null, null, null);
        }

        /**
         * Creates a validated target context.
         *
         * @param sceneDoc active native scene document
         * @param content active native animation content
         * @param targetResourceManager target animation resource manager
         * @param targetRootGroup target animation resource root group
         * @param editMode active scene document edit mode
         * @return ready target context with {@code earlyResult == null}
         */
        public static TargetContext ready(
                final Object sceneDoc,
                final Object content,
                final Object targetResourceManager,
                final Object targetRootGroup,
                final Object editMode) {
            return new TargetContext(null, sceneDoc, content, targetResourceManager, targetRootGroup, editMode);
        }
    }

    /**
     * Immutable host-thread snapshot captured in Phase 1 before releasing the Swing EDT.
     *
     * @param earlyResult non-null when pre-check failed and the command should return immediately
     * @param sceneDoc active native scene document captured on the EDT
     * @param content active native animation content captured on the EDT
     * @param importer native scene importer singleton
     * @param serializer native serializer singleton
     * @param newGuidMode native GUID copy mode singleton
     * @param undoFactory native animation undo factory singleton
     */
    public record Precheck(
            EditorCommandResult earlyResult,
            Object sceneDoc,
            Object content,
            Object importer,
            Object serializer,
            Object newGuidMode,
            Object undoFactory) {

        /**
         * Creates a failed pre-check carrying an immediate command result.
         *
         * @param result early failure or invalid-state result
         * @return pre-check wrapper with {@code earlyResult} populated
         */
        public static Precheck failure(final EditorCommandResult result) {
            return new Precheck(result, null, null, null, null, null, null);
        }

        /**
         * Creates a ready pre-check carrying the validated host references.
         *
         * @param sceneDoc active native scene document
         * @param content active native animation content
         * @param importer native scene importer singleton
         * @param serializer native serializer singleton
         * @param newGuidMode native GUID copy mode singleton
         * @param undoFactory native animation undo factory singleton
         * @return ready pre-check wrapper with {@code earlyResult == null}
         */
        public static Precheck ready(
                final Object sceneDoc,
                final Object content,
                final Object importer,
                final Object serializer,
                final Object newGuidMode,
                final Object undoFactory) {
            return new Precheck(null, sceneDoc, content, importer, serializer, newGuidMode, undoFactory);
        }
    }

    private SceneImportOrchestrator() {}

    /**
     * Executes Phase 1 pre-check on the Swing EDT via {@link EdtDispatch#call}.
     *
     * @param precheckOnEdt host-thread pre-check supplier
     * @return pre-check snapshot or early failure result
     */
    public static Precheck runPrecheckOnEdt(final Supplier<Precheck> precheckOnEdt) {
        return EdtDispatch.call(PRECHECK_LABEL, precheckOnEdt::get);
    }

    /**
     * Executes Phase 3 host commit on the Swing EDT via {@link EdtDispatch#call}.
     *
     * @param commitOnEdt host-thread commit supplier
     * @return final command result
     */
    public static EditorCommandResult runCommitOnEdt(final Supplier<EditorCommandResult> commitOnEdt) {
        return EdtDispatch.call(COMMIT_LABEL, commitOnEdt::get);
    }

    /**
     * Validates a raw deserialized scene list, rejecting null entries while distinguishing an
     * empty/non-list result ({@code List.of()}) from a corrupted list containing nulls ({@code null}).
     *
     * @param rawScenes raw object returned by {@code CAnimation.getScenes()}
     * @return non-empty immutable list of scenes, {@code List.of()} if empty/non-list, or {@code null} on null element
     */
    public static List<Object> validateSourceScenes(final Object rawScenes) {
        if (!(rawScenes instanceof List<?> sceneList) || sceneList.isEmpty()) {
            return List.of();
        }
        final List<Object> validated = new ArrayList<>(sceneList.size());
        for (final Object scene : sceneList) {
            if (scene == null) {
                return null;
            }
            validated.add(scene);
        }
        return List.copyOf(validated);
    }

    /**
     * Rebinds resources and deep-copies each selected source scene inside an open animation edit.
     *
     * @param selectedScenes filtered source scenes to import
     * @param importer native scene importer singleton
     * @param content target animation content
     * @param newGuidMode native GUID copy mode singleton
     * @param tagSuffix optional tag suffix to append to copied scenes
     * @param rebindResourcesMethod call site for {@code importSceneRebindResources}
     * @param copyParamCreate constructor call site for {@code CopyParam}
     * @param copyParamDrive call site for driving deep copy with {@code CopyParam}
     * @param deepCopyCallbackFactory creates the functional callback proxy invoking deep copy for a scene and param
     * @param sceneSourceDeepCopy call site for {@code sceneSource.deepCopy(copyParam)}
     * @param sceneTagMethod call site for reading scene tag
     * @param sceneSetTagMethod call site for writing scene tag
     * @return immutable list of copied scenes
     */
    public static List<Object> rebindAndDeepCopyScenes(
            final List<Object> selectedScenes,
            final Object importer,
            final Object content,
            final Object newGuidMode,
            final Optional<String> tagSuffix,
            final VerifiedMethodCallSite rebindResourcesMethod,
            final VerifiedConstructorCallSite copyParamCreate,
            final VerifiedMethodCallSite copyParamDrive,
            final Function<Supplier<Object>, Object> deepCopyCallbackFactory,
            final VerifiedMethodCallSite sceneSourceDeepCopy,
            final VerifiedMethodCallSite sceneTagMethod,
            final VerifiedMethodCallSite sceneSetTagMethod) {
        final List<Object> copiedScenes = new ArrayList<>(selectedScenes.size());
        for (final Object sourceScene : selectedScenes) {
            rebindResourcesMethod.invoke(importer, sourceScene, content);
            final Object copyParam = copyParamCreate.construct(newGuidMode, Boolean.FALSE);
            if (copyParam == null) {
                throw new IllegalStateException("Copy parameter constructor returned null");
            }
            final Object copyCallback =
                    deepCopyCallbackFactory.apply(() -> sceneSourceDeepCopy.invoke(sourceScene, copyParam));
            final Object copiedScene = copyParamDrive.invoke(copyParam, copyCallback);
            if (copiedScene == null) {
                throw new IllegalStateException("Scene deep copy returned null");
            }
            if (tagSuffix.isPresent()) {
                final String suffix = tagSuffix.get();
                final Object rawTag = sceneTagMethod.invoke(copiedScene);
                final String existingTag = rawTag instanceof String tag ? tag : "";
                final String updatedTag = existingTag.isBlank() ? suffix : existingTag + " " + suffix;
                sceneSetTagMethod.invoke(copiedScene, updatedTag);
            }
            copiedScenes.add(copiedScene);
        }
        return List.copyOf(copiedScenes);
    }

    /**
     * Registers a composite animation undoable on {@code groupUndo} and commits {@code editMode}.
     *
     * @param editMode active native scene edit mode
     * @param groupUndo open animation undo group
     * @param undoFactory native animation undo factory singleton
     * @param undoLabel undo group label
     * @param redoAction redo callback
     * @param undoAction undo callback
     * @param refreshAction post-undo/redo refresh callback
     * @param proxyFactory creates functional argument proxies by parameter index
     * @param undoFactoryCreate call site for {@code undoFactory.create(...)}
     * @param groupUndoAddEdit call site for {@code groupUndo.addEdit(...)}
     * @param sceneEditModeEndEdit call site for {@code editMode.endEdit(...)}
     * @param requireUndoAccepted validates that {@code addEdit} accepted the undoable
     */
    public static void commitUndoGroup(
            final Object editMode,
            final Object groupUndo,
            final Object undoFactory,
            final String undoLabel,
            final Runnable redoAction,
            final Runnable undoAction,
            final Runnable refreshAction,
            final BiFunction<Integer, Runnable, Object> proxyFactory,
            final VerifiedMethodCallSite undoFactoryCreate,
            final VerifiedMethodCallSite groupUndoAddEdit,
            final VerifiedMethodCallSite sceneEditModeEndEdit,
            final Consumer<Object> requireUndoAccepted) {
        final Object redoProxy = proxyFactory.apply(2, redoAction);
        final Object undoProxy = proxyFactory.apply(3, undoAction);
        final Object updatedProxy = proxyFactory.apply(4, refreshAction);
        final Object undoable =
                undoFactoryCreate.invoke(undoFactory, undoLabel, Boolean.FALSE, redoProxy, undoProxy, updatedProxy);
        if (undoable == null) {
            throw new IllegalStateException("Animation undo factory returned null undoable");
        }
        final Object accepted = groupUndoAddEdit.invoke(groupUndo, undoable, Boolean.TRUE);
        requireUndoAccepted.accept(accepted);
        final Object ended = sceneEditModeEndEdit.invoke(editMode, Boolean.FALSE, null);
        if (!Boolean.TRUE.equals(ended)) {
            throw new IllegalStateException("Animation endEdit did not commit undo group");
        }
    }

    /**
     * Adds each copied scene to {@code content} with the requested open-tab flag.
     *
     * @param addSceneMethod call site for {@code CAnimationContent.addScene(...)}
     * @param content target animation content
     * @param copiedScenes copied scenes to add
     * @param openImportedScenes whether newly added scenes should be opened
     */
    public static void addScenes(
            final VerifiedMethodCallSite addSceneMethod,
            final Object content,
            final List<Object> copiedScenes,
            final boolean openImportedScenes) {
        final Boolean openFlag = Boolean.valueOf(openImportedScenes);
        for (final Object copiedScene : copiedScenes) {
            addSceneMethod.invoke(content, copiedScene, openFlag);
        }
    }

    /**
     * Refreshes the host animation scene list and marks animation documents dirty.
     *
     * @param completePackMethod call site for {@code animationContentCompletePack}
     * @param updateManagerMethod call site for {@code completePackUpdateManager}
     * @param updateSceneMethod call site for {@code updateManagerUpdateScene}
     * @param updateLastModifiedMethod call site for {@code animationContentUpdateLastModified}
     * @param content target animation content
     */
    public static void refreshAnimationScenesAndDirty(
            final VerifiedMethodCallSite completePackMethod,
            final VerifiedMethodCallSite updateManagerMethod,
            final VerifiedMethodCallSite updateSceneMethod,
            final VerifiedMethodCallSite updateLastModifiedMethod,
            final Object content) {
        final Object completePack = completePackMethod.invoke(content);
        if (completePack != null) {
            final Object updateManager = updateManagerMethod.invoke(completePack);
            if (updateManager != null) {
                updateSceneMethod.invoke(updateManager, content);
            }
        }
        updateLastModifiedMethod.invoke(content);
    }

    /**
     * Best-effort cancellation of an open animation edit group before reporting failure.
     *
     * @param isEditing returns whether the edit mode is currently editing
     * @param cancelEdit invokes cancellation on the edit mode
     */
    public static void cancelOpenAnimationEdit(final BooleanSupplier isEditing, final Runnable cancelEdit) {
        try {
            if (isEditing.getAsBoolean()) {
                cancelEdit.run();
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup before reporting FAILED.
        }
    }
}
