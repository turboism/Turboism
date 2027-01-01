package dev.turboism.adapter.cubism.command.multikey;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import java.util.List;

/**
 * Host bridge isolating {@link VerifiedModelingMultiKeyCommandExecutor} from package-private
 * command-support internals in {@code dev.turboism.adapter.cubism.command}.
 */
public interface MultiKeyCommandHost {

    /**
     * Snapshot of the active Cubism modeling context required by multi-key commands.
     *
     * @param model active runtime {@code CModel} instance, or {@code null} if unavailable
     * @param modelSource active {@code CModelSource} instance
     * @param editMode active {@code CModelingEditMode} instance
     * @param rawContext opaque host-owned modeling context token passed back to transactions
     */
    record ModelingContext(Object model, Object modelSource, Object editMode, Object rawContext) {}

    /**
     * Transactional edit callback invoked inside an active Cubism modeling edit transaction.
     */
    @FunctionalInterface
    interface ModelingEditAction {

        /**
         * Executes mutations within the transaction and reports whether any state changed.
         *
         * @param context active modeling context
         * @param targets filtered target objects admitted into the transaction
         * @param groupUndo active {@code GroupUndo} collector
         * @return {@code true} if at least one mutation succeeded
         */
        boolean execute(ModelingContext context, List<?> targets, Object groupUndo);
    }

    /**
     * Returns the base command support resolver used for canvas/undo selectors.
     *
     * @return base {@link VerifiedMemberResolver}
     */
    VerifiedMemberResolver supportResolver();

    /**
     * Verifies that all common and extra modeling selectors are resolvable.
     *
     * @param modelingCommandResolver modeling command selector resolver
     * @param extraModelingAliases additional selector aliases required by the command
     */
    void requireCommonModelingSelectors(VerifiedMemberResolver modelingCommandResolver, String... extraModelingAliases);

    /**
     * Verifies that simple-undo selectors are resolvable on the host.
     */
    void requireSimpleUndoSelectors();

    /**
     * Verifies that the given base-support selector aliases are resolvable.
     *
     * @param aliases base-support selector aliases
     */
    void requireResolvable(String... aliases);

    /**
     * Opens the active modeling context.
     *
     * @return current {@link ModelingContext}
     */
    ModelingContext openModelingContext();

    /**
     * Returns whether the host modeling edit mode is currently inside an active edit session.
     *
     * @param modelingCommandResolver modeling command selector resolver
     * @param editMode active edit mode object
     * @return {@code true} if already editing
     */
    boolean isModelingEditing(VerifiedMemberResolver modelingCommandResolver, Object editMode);

    /**
     * Returns the currently selected modeling objects.
     *
     * @param modelingCommandResolver modeling command selector resolver
     * @param editMode active edit mode object
     * @return selected objects list
     */
    List<?> selectedObjects(VerifiedMemberResolver modelingCommandResolver, Object editMode);

    /**
     * Admits a copyable target into the active {@code GroupUndo} via simple undo.
     *
     * @param groupUndo active {@code GroupUndo}
     * @param undoLabel undo label
     * @param copyableTarget copyable form or object
     */
    void admitSimpleUndo(Object groupUndo, String undoLabel, Object copyableTarget);

    /**
     * Adds a host-constructed undo entry into the active {@code GroupUndo}.
     *
     * @param groupUndo active {@code GroupUndo}
     * @param undoEntry undo entry to register
     */
    void addToCanvasGroupUndo(Object groupUndo, Object undoEntry);

    /**
     * Executes a modeling edit action inside an atomic transaction with rollback on failure.
     *
     * @param modelingCommandResolver modeling command selector resolver
     * @param context active modeling context
     * @param targets target objects
     * @param commandId command identifier for result reporting
     * @param undoLabel undo label
     * @param action transactional edit callback
     * @return command execution result
     */
    EditorCommandResult executeModelingEditTransaction(
            VerifiedMemberResolver modelingCommandResolver,
            ModelingContext context,
            List<?> targets,
            String commandId,
            String undoLabel,
            ModelingEditAction action);
}
