package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.EditorCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-owned lifecycle hooks for parameterized and no-argument editor commands, decoupling
 * {@code adapter.cubism.command} from domain adapter packages.
 *
 * @param modelObject optional hook for model-object lifecycle interception
 * @param shapeCopyPaste optional hook for shape copy/paste lifecycle interception
 * @param modelingCommand optional hook for modeling-command lifecycle interception
 * @param modelingTempSnapshot optional hook for temporary snapshot lifecycle interception
 * @param workspace optional hook for workspace layout lifecycle interception
 * @param textureAtlas optional hook for texture-atlas lifecycle interception
 * @param projectFile optional hook for project-file reload lifecycle interception
 * @param editorCommand optional hook for generic no-argument editor-command lifecycle interception
 */
public record EditorCommandLifecycleHooks(
        ModelObjectLifecycle modelObject,
        ShapeCopyPasteLifecycle shapeCopyPaste,
        ModelingCommandLifecycle modelingCommand,
        ModelingTempSnapshotLifecycle modelingTempSnapshot,
        WorkspaceLifecycle workspace,
        TextureAtlasLifecycle textureAtlas,
        ProjectFileLifecycle projectFile,
        EditorCommandLifecycle editorCommand) {

    /**
     * Convenience constructor binding only the parameterized-command hooks.
     *
     * @param modelObject optional hook for model-object rename lifecycle interception
     * @param shapeCopyPaste optional hook for paste-blend settings lifecycle interception
     * @param modelingCommand optional hook for modeling-command lifecycle interception
     */
    public EditorCommandLifecycleHooks(
            final ModelObjectLifecycle modelObject,
            final ShapeCopyPasteLifecycle shapeCopyPaste,
            final ModelingCommandLifecycle modelingCommand) {
        this(modelObject, shapeCopyPaste, modelingCommand, null, null, null, null, null);
    }

    /**
     * Executes {@code action} within the modeling-command lifecycle when {@code lifecycle} is bound,
     * otherwise entering any deferred semantic lifecycle scope directly.
     *
     * @param lifecycle optional modeling-command lifecycle hook
     * @param operation the modeling-command operation
     * @param detail optional operation detail
     * @param commandId the command identifier used when returning a rejected result
     * @param action the underlying command execution
     * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
     */
    public static EditorCommandResult executeWithModelingLifecycle(
            final ModelingCommandLifecycle lifecycle,
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (lifecycle != null) {
            return lifecycle.execute(operation, detail, commandId, action);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(action, result -> result != null && result.executed());
    }

    /**
     * Lifecycle hook for model-object rename operations invoked by parameterized commands.
     */
    public interface ModelObjectLifecycle {

        /**
         * Returns whether a model-object lifecycle is already active on the current thread.
         *
         * @return {@code true} if active on the current thread
         */
        boolean isActiveOnCurrentThread();

        /**
         * Evaluates rename veto listeners for the given object kind.
         *
         * @param kind the model-object kind being renamed
         * @param detail optional rename detail
         * @return the veto reason, or empty when admitted
         */
        Optional<String> vetoRename(ModelObjectKind kind, Optional<String> detail);

        /**
         * Publishes the synchronous {@code Before} rename phase.
         *
         * @param kind the model-object kind being renamed
         * @param detail optional rename detail
         */
        void beforeRename(ModelObjectKind kind, Optional<String> detail);

        /**
         * Runs {@code action} within an active model-object lifecycle scope.
         *
         * @param action the write action to run
         * @param <T> the result type
         * @return the result of {@code action}
         */
        <T> T runWithinActiveScope(Supplier<T> action);

        /**
         * Publishes the {@code On} rename phase after a successful write.
         *
         * @param kind the model-object kind renamed
         * @param detail optional rename detail
         */
        void onRename(ModelObjectKind kind, Optional<String> detail);

        /**
         * Publishes the {@code After} rename phase.
         *
         * @param kind the model-object kind renamed
         * @param succeeded whether the write succeeded
         * @param detail optional rename detail
         */
        void afterRename(ModelObjectKind kind, boolean succeeded, Optional<String> detail);

        /**
         * Executes {@code action} within a full model-object lifecycle ({@code BeforeVeto} ->
         * {@code Before} -> action -> {@code On} -> {@code After}) for a no-argument command.
         *
         * @param operation the model-object operation
         * @param kind the affected model-object kind
         * @param detail optional operation detail
         * @param commandId command identifier used when returning {@code REJECTED}
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        default EditorCommandResult execute(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<String> detail,
                final String commandId,
                final Supplier<EditorCommandResult> action) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, result -> result != null && result.executed());
        }
    }

    /**
     * Lifecycle hook for parameter-structure operations invoked by aggregated ID conversion.
     */
    public interface ParameterStructureLifecycle {

        /**
         * Evaluates parameter-structure veto listeners.
         *
         * @param operation the parameter-structure operation
         * @param modelIdentity optional canonical model identity
         * @param parameterIds affected parameter identifiers
         * @param detail optional group or operation detail
         * @return the veto reason, or empty when admitted
         */
        Optional<String> veto(
                ParameterStructureLifecycleEvent.Operation operation,
                String modelIdentity,
                List<ParameterId> parameterIds,
                Optional<String> detail);

        /**
         * Publishes the synchronous {@code Before} parameter-structure phase.
         *
         * @param operation the parameter-structure operation
         * @param modelIdentity optional canonical model identity
         * @param parameterIds affected parameter identifiers
         * @param detail optional group or operation detail
         */
        void before(
                ParameterStructureLifecycleEvent.Operation operation,
                String modelIdentity,
                List<ParameterId> parameterIds,
                Optional<String> detail);

        /**
         * Publishes the {@code On} parameter-structure phase.
         *
         * @param operation the parameter-structure operation
         * @param modelIdentity optional canonical model identity
         * @param parameterIds affected parameter identifiers
         * @param detail optional group or operation detail
         */
        void on(
                ParameterStructureLifecycleEvent.Operation operation,
                String modelIdentity,
                List<ParameterId> parameterIds,
                Optional<String> detail);

        /**
         * Publishes the {@code After} parameter-structure phase.
         *
         * @param operation the parameter-structure operation
         * @param modelIdentity optional canonical model identity
         * @param parameterIds affected parameter identifiers
         * @param detail optional group or operation detail
         * @param succeeded whether the write succeeded
         */
        void after(
                ParameterStructureLifecycleEvent.Operation operation,
                String modelIdentity,
                List<ParameterId> parameterIds,
                Optional<String> detail,
                boolean succeeded);
    }

    /**
     * Lifecycle interceptor for parameterized shape copy/paste commands.
     */
    @FunctionalInterface
    public interface ShapeCopyPasteLifecycle {

        /**
         * Executes {@code action} within the shape copy/paste lifecycle for {@code operation}.
         *
         * @param operation the shape copy/paste lifecycle operation
         * @param detail optional operation detail
         * @param commandId the command identifier used when returning a rejected result
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                ShapeCopyPasteLifecycleEvent.Operation operation,
                Optional<String> detail,
                String commandId,
                Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for parameterized modeling, batch keyform, and settings write commands.
     */
    @FunctionalInterface
    public interface ModelingCommandLifecycle {

        /**
         * Executes {@code action} within the modeling-command lifecycle for {@code operation}.
         *
         * @param operation the modeling-command lifecycle operation
         * @param detail optional operation detail
         * @param commandId the command identifier used when returning a rejected result
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                ModelingCommandLifecycleEvent.Operation operation,
                Optional<String> detail,
                String commandId,
                Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for no-argument temporary snapshot commands.
     */
    @FunctionalInterface
    public interface ModelingTempSnapshotLifecycle {

        /**
         * Executes {@code action} within the temporary snapshot lifecycle.
         *
         * @param operation the temporary snapshot operation
         * @param slotIndex zero-based slot index ({@code 0..3}) or {@code -1}
         * @param detail optional operation detail
         * @param commandId command identifier used when returning {@code REJECTED}
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                ModelingTempSnapshotLifecycleEvent.Operation operation,
                int slotIndex,
                Optional<String> detail,
                String commandId,
                Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for no-argument workspace layout commands.
     */
    @FunctionalInterface
    public interface WorkspaceLifecycle {

        /**
         * Executes {@code action} within the workspace lifecycle.
         *
         * @param operation the workspace operation
         * @param commandId command identifier used when returning {@code REJECTED}
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                WorkspaceLifecycleEvent.Operation operation, String commandId, Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for no-argument texture-atlas commands.
     */
    @FunctionalInterface
    public interface TextureAtlasLifecycle {

        /**
         * Executes {@code action} within the texture-atlas lifecycle.
         *
         * @param operation the texture-atlas operation
         * @param algorithmId optional algorithm identifier
         * @param commandId command identifier used when returning {@code REJECTED}
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                TextureAtlasLifecycleEvent.Operation operation,
                Optional<String> algorithmId,
                String commandId,
                Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for no-argument project-file reload commands.
     */
    @FunctionalInterface
    public interface ProjectFileLifecycle {

        /**
         * Executes {@code action} within the project-file lifecycle for {@code RELOAD_MODEL}.
         *
         * @param commandId command identifier used when returning {@code REJECTED}
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult executeReloadModel(String commandId, Supplier<EditorCommandResult> action);
    }

    /**
     * Lifecycle interceptor for remaining no-argument write editor commands.
     */
    @FunctionalInterface
    public interface EditorCommandLifecycle {

        /**
         * Executes {@code action} within the generic {@link EditorCommandLifecycleEvent} lifecycle.
         *
         * @param command the editor command
         * @param category the command category
         * @param detail optional operation detail
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                EditorCommand command,
                EditorCommandLifecycleEvent.Category category,
                Optional<String> detail,
                Supplier<EditorCommandResult> action);
    }
}
