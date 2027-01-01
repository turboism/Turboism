package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * {@link EditorAuthoringWriter} scoped to a target animation {@code CSceneDocument}.
 *
 * <p>Resolves the live {@code CSceneDocument} for {@code (fileContent, sceneSource)} on the EDT,
 * rejects active ambient transactions before opening {@code CSceneEditMode}, wraps the write in
 * {@code edit-mode-base.begin}/{@code edit-mode-base.end}, registers a group Undo/Redo replay
 * listener on the native {@code GroupUndo}, rolls back with {@code undo.group-undo} and
 * {@code abort=true} on failure, and refreshes {@code completePack} and marks only the target
 * {@code CSceneDocument} modified on commit.</p>
 */
final class SceneDocumentAuthoringWriter implements EditorAuthoringWriter {

    private static final String ALIAS_ANIMATION_FILE_CONTENT_CLASS = "cubism.editor-model.animation-file-content.class";
    private static final String ALIAS_ANIMATION_FILE_CONTENT_SCENE_DOCS =
            "cubism.editor-model.animation-file-content.scene-docs";
    private static final String ALIAS_SCENE_DOCUMENT_CLASS = "cubism.editor-model.scene-document.class";
    private static final String ALIAS_SCENE_DOCUMENT_SCENE_SOURCE = "cubism.editor-model.scene-document.scene-source";
    private static final String ALIAS_SCENE_DOCUMENT_WIDTH = "cubism.editor-model.scene-document.width";
    private static final String ALIAS_SCENE_DOCUMENT_HEIGHT = "cubism.editor-model.scene-document.height";
    private static final String ALIAS_SCENE_DOCUMENT_SET_WIDTH = "cubism.editor-model.scene-document.set-width";
    private static final String ALIAS_SCENE_DOCUMENT_SET_HEIGHT = "cubism.editor-model.scene-document.set-height";

    private final EditorTimelineAccessCore core;
    private final Object fileContent;
    private final Object sceneSource;

    SceneDocumentAuthoringWriter(
            final EditorTimelineAccessCore core, final Object fileContent, final Object sceneSource) {
        this.core = Objects.requireNonNull(core, "core");
        this.fileContent = Objects.requireNonNull(fileContent, "fileContent");
        this.sceneSource = Objects.requireNonNull(sceneSource, "sceneSource");
    }

    static Object findSceneDocument(
            final EditorTimelineAccessCore core, final Object fileContent, final Object sceneSource) {
        if (fileContent == null
                || sceneSource == null
                || !core.resolver.hasAlias(ALIAS_ANIMATION_FILE_CONTENT_CLASS)
                || !core.resolver.hasAlias(ALIAS_ANIMATION_FILE_CONTENT_SCENE_DOCS)
                || !core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_CLASS)
                || !core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_SCENE_SOURCE)) {
            return null;
        }
        final GeneratedTimelineSceneMovieCallSites sceneMovie = core.handles().sceneMovie();
        if (!sceneMovie.animationFileContentClass().isInstance(fileContent)) {
            return null;
        }
        final Object rawDocs = sceneMovie.animationFileContentSceneDocs().invoke(fileContent);
        if (!(rawDocs instanceof List<?> docs)) {
            return null;
        }
        for (final Object candidate : docs) {
            if (sceneMovie.sceneDocumentClass().isInstance(candidate)
                    && sceneMovie.sceneDocumentSceneSource().invoke(candidate) == sceneSource) {
                return candidate;
            }
        }
        return null;
    }

    static int resolveSceneWidth(
            final EditorTimelineAccessCore core, final Object sceneDocument, final Object movieInfo) {
        if (sceneDocument != null && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_WIDTH)) {
            return core.intValue(
                    core.handles().sceneMovie().sceneDocumentWidth().invoke(sceneDocument),
                    "Editor animation scene width");
        }
        return core.intValue(
                core.handles().animation().movieInfoWidth().invoke(movieInfo), "Editor animation scene width");
    }

    static int resolveSceneHeight(
            final EditorTimelineAccessCore core, final Object sceneDocument, final Object movieInfo) {
        if (sceneDocument != null && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_HEIGHT)) {
            return core.intValue(
                    core.handles().sceneMovie().sceneDocumentHeight().invoke(sceneDocument),
                    "Editor animation scene height");
        }
        return core.intValue(
                core.handles().animation().movieInfoHeight().invoke(movieInfo), "Editor animation scene height");
    }

    static void setSceneWidth(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final Supplier<Object> movieInfoSupplier,
            final int newWidth) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object targetSceneDocument = findSceneDocument(core, fileContent, sceneSource);
            final Object undoSceneDocument =
                    targetSceneDocument != null ? targetSceneDocument : core.anySceneDocument(fileContent);
            final boolean useSceneDocument = targetSceneDocument != null
                    && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_SET_WIDTH)
                    && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_WIDTH);
            core.writeWithSceneBasicDataUndo(
                    undoSceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Width",
                    () -> {
                        if (useSceneDocument) {
                            core.handles().sceneMovie().sceneDocumentSetWidth().invoke(targetSceneDocument, newWidth);
                        } else {
                            core.handles().sceneMovie().movieInfoSetWidth().invoke(movieInfoSupplier.get(), newWidth);
                        }
                    },
                    () -> useSceneDocument
                            ? core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .sceneDocumentWidth()
                                                    .invoke(targetSceneDocument),
                                            "Editor animation scene width")
                                    == newWidth
                            : core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .movieInfoWidth()
                                                    .invoke(movieInfoSupplier.get()),
                                            "Editor animation scene width")
                                    == newWidth);
            return null;
        });
    }

    static void setSceneHeight(
            final EditorTimelineAccessCore core,
            final Object fileContent,
            final Object sceneSource,
            final Supplier<Object> movieInfoSupplier,
            final int newHeight) {
        EditorHostThread.dispatch("Cubism animation scene write", () -> {
            core.requireSceneEditAuthorization();
            core.requireCurrent();
            final Object targetSceneDocument = findSceneDocument(core, fileContent, sceneSource);
            final Object undoSceneDocument =
                    targetSceneDocument != null ? targetSceneDocument : core.anySceneDocument(fileContent);
            final boolean useSceneDocument = targetSceneDocument != null
                    && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_SET_HEIGHT)
                    && core.resolver.hasAlias(ALIAS_SCENE_DOCUMENT_HEIGHT);
            core.writeWithSceneBasicDataUndo(
                    undoSceneDocument,
                    sceneSource,
                    "Turboism: Set Scene Height",
                    () -> {
                        if (useSceneDocument) {
                            core.handles().sceneMovie().sceneDocumentSetHeight().invoke(targetSceneDocument, newHeight);
                        } else {
                            core.handles().sceneMovie().movieInfoSetHeight().invoke(movieInfoSupplier.get(), newHeight);
                        }
                    },
                    () -> useSceneDocument
                            ? core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .sceneDocumentHeight()
                                                    .invoke(targetSceneDocument),
                                            "Editor animation scene height")
                                    == newHeight
                            : core.intValue(
                                            core.handles()
                                                    .sceneMovie()
                                                    .movieInfoHeight()
                                                    .invoke(movieInfoSupplier.get()),
                                            "Editor animation scene height")
                                    == newHeight);
            return null;
        });
    }

    @Override
    public void apply(final EditorAuthoringWrite write) {
        final EditorAuthoringWrite checked = Objects.requireNonNull(write, "write");
        EditorHostThread.dispatch("Cubism animation scene authoring write " + checked.operationId(), () -> {
            applyOnHostThread(checked);
            return null;
        });
    }

    @Override
    public EditorAuthoringTransactionCoordinator coordinator() {
        return core.authoringCoordinator();
    }

    private void applyOnHostThread(final EditorAuthoringWrite write) {
        EditorHostThread.requireHostThread("Cubism animation scene authoring write " + write.operationId());
        final EditorAuthoringTransactionCoordinator coordinator = core.authoringCoordinator();
        if (coordinator != null) {
            coordinator.requireNoAmbientTransaction(write.refusalLabel());
        }
        final Object sceneDocument = core.sceneDocument(fileContent, sceneSource);
        final Object editMode =
                core.handles().editLifecycle().sceneDocumentCurrentEditMode().invoke(sceneDocument);
        if (editMode == null) {
            throw core.unavailable("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack =
                core.handles().editLifecycle().sceneDocumentCompletePack().invoke(sceneDocument);
        final String label = write.label();
        final boolean[] groupUndoApplied = {false};
        final EditorUndoContribution contribution = write.contribution(() -> groupUndoApplied[0]);
        final Object edit = core.handles().editLifecycle().editModeBaseBegin().invoke(editMode, label);
        if (edit == null) {
            throw new IllegalStateException("Editor animation scene edit did not begin: " + label);
        }
        boolean admitAttempted = false;
        boolean completed = false;
        Throwable primaryFailure = null;
        try {
            final Object listener =
                    core.resolver.createFunctionalProxy(EditorTimelineAccessCore.UNDO_LISTENER_CLASS, ignored -> {
                        core.refreshCompletePack(completePack);
                        return null;
                    });
            final Object listenerAccepted =
                    core.handles().editLifecycle().undoAddListener().invoke(edit, listener);
            if (!(listenerAccepted instanceof Boolean listenerValue) || !listenerValue) {
                throw new IllegalStateException("Cubism rejected the animation scene group Undo listener.");
            }
            admitAttempted = true;
            contribution.undoAdmission().admit(edit, contribution.standaloneLabel());
            contribution.mutation().run();
            if (!contribution.applied().getAsBoolean()) {
                throw new IllegalStateException("Animation scene authoring postcondition failed: " + label);
            }
            core.refreshAndMarkSceneDocumentModified(sceneDocument, completePack);
            completed = true;
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            core.finishEdit(
                    editMode,
                    edit,
                    label,
                    completed,
                    admitAttempted,
                    primaryFailure,
                    () -> groupUndoApplied[0] = true,
                    contribution::verifyRestoredOrCompensate);
        }
        contribution.runAfterCommitSafely();
    }
}
