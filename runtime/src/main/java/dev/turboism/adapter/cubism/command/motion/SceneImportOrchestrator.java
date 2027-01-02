package dev.turboism.adapter.cubism.command.motion;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorSceneImportOptions;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates three-phase off-EDT scene import from {@code .can3} animation files and provides
 * pure scene-filtering, tag-suffix, and rollback helpers for {@code IMPORT_SCENE_FROM_ANIMATION}.
 */
public final class SceneImportOrchestrator {

    /** Diagnostic label for the Phase 1 EDT pre-check dispatch. */
    public static final String PRECHECK_LABEL = "Cubism scene import pre-check";

    /** Diagnostic label for the Phase 3 EDT host commit dispatch. */
    public static final String COMMIT_LABEL = "Cubism scene import host commit";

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
     * Filters deserialized source scenes according to {@link EditorSceneImportOptions#sceneNames()}
     * and {@link EditorSceneImportOptions#sceneGuids()}.
     *
     * @param sourceScenes deserialized source scenes
     * @param options import filter options
     * @param sceneNameReader extracts the scene name from a native scene object
     * @param sceneGuidReader extracts the scene GUID string from a native scene object
     * @return immutable list of matching scenes, or {@code null} if any requested filter did not match
     */
    public static List<Object> filterScenesForImport(
            final List<Object> sourceScenes,
            final EditorSceneImportOptions options,
            final Function<Object, Object> sceneNameReader,
            final Function<Object, String> sceneGuidReader) {
        final Set<String> requestedNames = new LinkedHashSet<>(options.sceneNames());
        final Set<String> requestedGuids = new LinkedHashSet<>(options.sceneGuids());
        if (requestedNames.isEmpty() && requestedGuids.isEmpty()) {
            return sourceScenes;
        }
        final Set<String> matchedNames = new LinkedHashSet<>();
        final Set<String> matchedGuids = new LinkedHashSet<>();
        final List<Object> selected = new ArrayList<>();
        for (final Object scene : sourceScenes) {
            boolean matched = false;
            if (!requestedNames.isEmpty()) {
                final Object rawName = sceneNameReader.apply(scene);
                if (rawName instanceof String name && requestedNames.contains(name)) {
                    matchedNames.add(name);
                    matched = true;
                }
            }
            if (!requestedGuids.isEmpty()) {
                final String guid = sceneGuidReader.apply(scene);
                if (guid != null && requestedGuids.contains(guid)) {
                    matchedGuids.add(guid);
                    matched = true;
                }
            }
            if (matched) {
                selected.add(scene);
            }
        }
        if (selected.isEmpty()
                || !matchedNames.containsAll(requestedNames)
                || !matchedGuids.containsAll(requestedGuids)) {
            return null;
        }
        return List.copyOf(selected);
    }

    /**
     * Appends an optional tag suffix to a copied scene when present.
     *
     * @param copiedScene copied native scene object
     * @param tagSuffix optional suffix to append
     * @param tagReader reads the existing tag object from {@code copiedScene}
     * @param tagWriter writes the updated tag string to {@code copiedScene}
     */
    public static void applySceneTagSuffixIfPresent(
            final Object copiedScene,
            final Optional<String> tagSuffix,
            final Function<Object, Object> tagReader,
            final BiConsumer<Object, String> tagWriter) {
        if (tagSuffix.isEmpty()) {
            return;
        }
        final String suffix = tagSuffix.get();
        final Object rawTag = tagReader.apply(copiedScene);
        final String existingTag = rawTag instanceof String tag ? tag : "";
        final String updatedTag = existingTag.isBlank() ? suffix : existingTag + " " + suffix;
        tagWriter.accept(copiedScene, updatedTag);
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

    /**
     * Collects scene documents added to the animation content relative to {@code existingSceneDocs}.
     *
     * @param sceneDocsSupplier supplies the current native scene document list
     * @param existingSceneDocs identity snapshot captured before adding scenes
     * @return list of newly added scene documents in list order
     */
    public static List<Object> collectAddedSceneDocs(
            final Supplier<Object> sceneDocsSupplier, final Set<Object> existingSceneDocs) {
        final Object rawDocs = sceneDocsSupplier.get();
        if (!(rawDocs instanceof List<?> currentDocs)) {
            return List.of();
        }
        final List<Object> addedDocs = new ArrayList<>();
        for (final Object doc : currentDocs) {
            if (doc != null && !existingSceneDocs.contains(doc)) {
                addedDocs.add(doc);
            }
        }
        return addedDocs;
    }

    /**
     * Captures an identity set of the current scene documents on the animation content.
     *
     * @param sceneDocsSupplier supplies the current native scene document list
     * @return identity-keyed snapshot of existing scene documents
     */
    public static Set<Object> snapshotSceneDocs(final Supplier<Object> sceneDocsSupplier) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = sceneDocsSupplier.get();
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    /**
     * Best-effort rollback of scene documents added since {@code existingSceneDocs}.
     *
     * @param sceneDocsSupplier supplies the current native scene document list
     * @param existingSceneDocs identity snapshot captured before adding scenes
     * @param deleteScene deletes a single added scene document from the animation content
     */
    public static void rollbackAddedSceneDocs(
            final Supplier<Object> sceneDocsSupplier,
            final Set<Object> existingSceneDocs,
            final Consumer<Object> deleteScene) {
        try {
            final List<Object> addedDocs = collectAddedSceneDocs(sceneDocsSupplier, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                deleteScene.accept(addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }
}
