package dev.turboism.exportsettings.orchestration;

import java.io.File;
import java.util.List;

/**
 * Narrow host port for application controller, modeling document, undo state, and edit-mode
 * selection/bake operations during protected export.
 */
public interface ProtectedExportDocumentSessionPort {

    // ------------------------------------------------------------------
    // Session / application
    // ------------------------------------------------------------------

    /**
     * The {@code CEAppCtrl} singleton.
     *
     * @return the app controller
     */
    Object appController();

    /**
     * The active document, or {@code null} when none is open.
     *
     * @return the current document
     */
    Object currentDocument();

    /**
     * The active project, or {@code null}.
     *
     * @return the current project
     */
    Object currentProject();

    /**
     * Whether the project currently contains the given document.
     *
     * @param document the document
     * @return {@code true} if project contains succeeds
     */
    boolean projectContains(Object document);

    /**
     * Modeling documents currently in the active project. Used to find a bound copy
     * document that completed its native open after the bind wait already timed out.
     *
     * @return the project documents
     */
    List<?> projectDocuments();

    /**
     * The main frame used as export-dialog parent, or {@code null}.
     *
     * @return the main frame
     */
    Object mainFrame();

    /**
     * Opens a file through the native open path (non-interactive).
     *
     * @param file the file
     */
    void openFile(File file);

    /**
     * Closes a file content through the native close command.
     *
     * @param fileContent the file content
     */
    void closeFileContent(Object fileContent);

    // ------------------------------------------------------------------
    // Document
    // ------------------------------------------------------------------

    /**
     * Whether the document is a modeling document.
     *
     * @param document the document
     * @return {@code true} if is modeling document
     */
    boolean isModelingDocument(Object document);

    /**
     * The document's model source, or {@code null}.
     *
     * @param document the document
     * @return the document model source
     */
    Object documentModelSource(Object document);

    /**
     * The document's file content handle, or {@code null}.
     *
     * @param document the document
     * @return the document file content
     */
    Object documentFileContent(Object document);

    /**
     * The document's selector, or {@code null}.
     *
     * @param document the document
     * @return the document selector
     */
    Object documentSelector(Object document);

    /**
     * The document's current edit mode (any subtype), or {@code null}.
     *
     * @param document the document
     * @return the document current edit mode
     */
    Object documentCurrentEditMode(Object document);

    /**
     * The document's modeling-main edit mode, or {@code null}.
     *
     * @param document the document
     * @return the document main edit mode
     */
    Object documentMainEditMode(Object document);

    /**
     * The document's backing file, or {@code null}.
     *
     * @param document the document
     * @return the document file
     */
    File documentFile(Object document);

    /**
     * The document's undo manager, or {@code null}.
     *
     * @param document the document
     * @return the document undo manager
     */
    Object documentUndoManager(Object document);

    /**
     * Marks the (disposable) document saved so native close discards without prompting.
     *
     * @param document the document
     */
    void markDocumentSaved(Object document);

    // ------------------------------------------------------------------
    // File content / undo signatures
    // ------------------------------------------------------------------

    /**
     * The file-content handle's backing file, or {@code null} when virtual.
     *
     * @param fileContent the file content
     * @return the file content file
     */
    File fileContentFile(Object fileContent);

    /**
     * Whether the file content differs from its persisted on-disk state.
     *
     * @param fileContent the file content
     * @return {@code true} if file content modified succeeds
     */
    boolean fileContentModified(Object fileContent);

    /**
     * Current position in the undo manager's edit stack.
     *
     * @param undoManager the undo manager
     * @return the undo position
     */
    int undoPosition(Object undoManager);

    /**
     * Total number of edits recorded on the undo stack.
     *
     * @param undoManager the undo manager
     * @return the undo edit count
     */
    int undoEditCount(Object undoManager);

    /**
     * Whether the undo manager currently has an undoable edit.
     *
     * @param undoManager the undo manager
     * @return {@code true} if undo can undo succeeds
     */
    boolean undoCanUndo(Object undoManager);

    // ------------------------------------------------------------------
    // Selector / edit mode (deformer application)
    // ------------------------------------------------------------------

    /**
     * Whether the selector is the modeling main selector that deformer commands read.
     *
     * @param selector the selector
     * @return {@code true} if is main selector
     */
    boolean isMainSelector(Object selector);

    /**
     * Whether the edit mode is the modeling main edit mode owning the apply command.
     *
     * @param editMode the edit mode
     * @return {@code true} if is main edit mode
     */
    boolean isMainEditMode(Object editMode);

    /**
     * Clears every selection currently held by the selector.
     *
     * @param selector the selector
     */
    void clearSelection(Object selector);

    /**
     * Number of sources currently selected on the selector.
     *
     * @param selector the selector
     * @return the selected count
     */
    int selectedCount(Object selector);

    /**
     * Adds a parameter-controllable source directly to the modeling selector.
     *
     * @param selector the selector
     * @param source the source
     */
    void selectSource(Object selector, Object source);

    /**
     * Deformer sources currently selected on the modeling main selector.
     *
     * @param selector the selector
     * @return the selected deformers
     */
    List<?> selectedDeformers(Object selector);

    /**
     * Applies the selected deformer into its target parameters on the main edit mode.
     *
     * @param mainEditMode the main edit mode
     */
    void applyDeformerToParameters(Object mainEditMode);

    /**
     * Bakes a single deformer directly into its children at the model layer via
     * {@code ModelHandler.a(List, CModel, boolean)} without mutating editor UI selection.
     *
     * @param modelSource the model source
     * @param modelInstance the model instance
     * @param deformer the deformer
     */
    void bakeDeformer(Object modelSource, Object modelInstance, Object deformer);
}
