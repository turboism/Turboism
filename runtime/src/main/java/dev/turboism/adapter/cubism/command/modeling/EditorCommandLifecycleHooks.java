package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-owned lifecycle hooks for parameterized and no-argument editor commands, decoupling
 * {@code adapter.cubism.command} from {@code adapter.cubism.model},
 * {@code adapter.cubism.modeling}, {@code adapter.cubism.shapecopypaste}, and other domain
 * adapters.
 *
 * @param modelObject optional hook for model-object rename lifecycle interception
 * @param shapeCopyPaste optional hook for paste-blend settings lifecycle interception
 * @param modelingCommand optional hook for modeling-command lifecycle interception
 * @param noArgCommand optional hook for no-argument write command pre-dispatch lifecycle interception
 */
public record EditorCommandLifecycleHooks(
        ModelObjectLifecycle modelObject,
        ShapeCopyPasteLifecycle shapeCopyPaste,
        ModelingCommandLifecycle modelingCommand,
        NoArgCommandLifecycle noArgCommand) {

    /**
     * Creates a hooks bundle without a no-argument command interceptor.
     *
     * @param modelObject optional hook for model-object rename lifecycle interception
     * @param shapeCopyPaste optional hook for paste-blend settings lifecycle interception
     * @param modelingCommand optional hook for modeling-command lifecycle interception
     */
    public EditorCommandLifecycleHooks(
            final ModelObjectLifecycle modelObject,
            final ShapeCopyPasteLifecycle shapeCopyPaste,
            final ModelingCommandLifecycle modelingCommand) {
        this(modelObject, shapeCopyPaste, modelingCommand, null);
    }

    /**
     * Executes a no-argument {@link EditorCommand} through the bound pre-dispatch lifecycle hook
     * when the command requires pre-dispatch routing, leaving clipboard ({@code COPY}/{@code CUT}/
     * {@code PASTE}) and native-bridged ({@code UNDO}/{@code REDO}/{@code SAVE}/{@code NEW_MODEL})
     * commands to their existing coordinators without duplicate emission.
     *
     * @param hooks optional session-owned lifecycle hooks bundle
     * @param command the no-argument editor command
     * @param action the underlying host menu invocation
     * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
     */
    public static EditorCommandResult executeNoArgCommand(
            final EditorCommandLifecycleHooks hooks,
            final EditorCommand command,
            final Supplier<EditorCommandResult> action) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(action, "action");
        if (hooks != null && hooks.noArgCommand() != null) {
            return hooks.noArgCommand().execute(command, action);
        }
        return action.get();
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
     * Lifecycle interceptor for pre-dispatch veto routing of no-argument write {@link EditorCommand}
     * invocations.
     */
    @FunctionalInterface
    public interface NoArgCommandLifecycle {

        /**
         * Executes {@code action} within the routed domain or generic editor-command lifecycle for
         * {@code command}.
         *
         * @param command the no-argument write editor command
         * @param action the underlying host menu invocation
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(EditorCommand command, Supplier<EditorCommandResult> action);
    }
}
