package dev.turboism.adapter.cubism.command.fade;

/**
 * Host bridge isolating {@link VerifiedFadeCommandExecutor} from package-private command-support
 * internals in {@code dev.turboism.adapter.cubism.command}.
 */
public interface FadeCommandHost {

    /**
     * Snapshot of an open animation scene document and its editing handles.
     *
     * @param sceneDoc animation scene document instance
     * @param editMode scene edit mode instance
     * @param sceneSource scene source instance
     * @param movieInfo scene movie info instance
     */
    record SceneContext(Object sceneDoc, Object editMode, Object sceneSource, Object movieInfo) {}

    /** Verifies that all common animation scene and undo selectors are resolvable. */
    void requireCommonAnimationSelectors();

    /**
     * Verifies that the given animation selector aliases are resolvable.
     *
     * @param aliases animation selector aliases to verify
     */
    void requireAnimationSelectors(String... aliases);

    /**
     * Opens the currently active animation scene context.
     *
     * @return active {@link SceneContext}, or {@code null} if unavailable
     */
    SceneContext openSceneContext();

    /**
     * Opens the scene context for the given animation scene document.
     *
     * @param sceneDoc animation scene document instance
     * @return {@link SceneContext}, or {@code null} if unavailable
     */
    SceneContext openSceneContext(Object sceneDoc);

    /**
     * Returns whether the given scene edit mode is currently inside an active edit session.
     *
     * @param editMode scene edit mode instance
     * @return {@code true} if currently editing
     */
    boolean isEditing(Object editMode);

    /**
     * Reads the current undo stack position for the given edit mode.
     *
     * @param editMode scene edit mode instance
     * @return current undo stack position
     */
    int undoPosition(Object editMode);

    /**
     * Registers a native {@code ACUndoable} entry on the active {@code GroupUndo}.
     *
     * @param groupUndo active {@code GroupUndo} collector
     * @param label undo step label
     * @param sceneDoc target scene document
     * @param redoAction redo callback
     * @param undoAction undo callback
     */
    void registerSimpleUndo(Object groupUndo, String label, Object sceneDoc, Runnable redoAction, Runnable undoAction);

    /**
     * Marks the scene document dirty and repaints the timeline view.
     *
     * @param sceneDoc target scene document
     */
    void markSceneDirtyAndRepaint(Object sceneDoc);

    /**
     * Rolls back an in-progress edit transaction and merges any rollback error with {@code failure}.
     *
     * @param editMode scene edit mode instance
     * @param undoPosBefore undo position recorded before the edit began
     * @param failure triggering failure
     */
    void rollbackOrThrow(Object editMode, int undoPosBefore, Throwable failure);

    /**
     * Rolls back an in-progress edit transaction and verifies readback.
     *
     * @param editMode scene edit mode instance
     * @param undoPosBefore undo position recorded before the edit began
     */
    void rollbackEdit(Object editMode, int undoPosBefore);

    /**
     * Undoes a previously committed scene edit transaction and verifies readback.
     *
     * @param editMode scene edit mode instance
     * @param undoPosBefore undo position recorded before the edit began
     */
    void rollbackCommittedScene(Object editMode, int undoPosBefore);

    /**
     * Returns the prebound fade command call sites for the animation command resolver.
     *
     * @return {@link GeneratedFadeCommandCallSites}
     */
    GeneratedFadeCommandCallSites fadeCallSites();
}
