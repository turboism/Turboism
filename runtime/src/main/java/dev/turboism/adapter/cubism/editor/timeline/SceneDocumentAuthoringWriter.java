package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import java.util.Objects;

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

    private final EditorTimelineAccessCore core;
    private final Object fileContent;
    private final Object sceneSource;

    SceneDocumentAuthoringWriter(
            final EditorTimelineAccessCore core, final Object fileContent, final Object sceneSource) {
        this.core = Objects.requireNonNull(core, "core");
        this.fileContent = Objects.requireNonNull(fileContent, "fileContent");
        this.sceneSource = Objects.requireNonNull(sceneSource, "sceneSource");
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
