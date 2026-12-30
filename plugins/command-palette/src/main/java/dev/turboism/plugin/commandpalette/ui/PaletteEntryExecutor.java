package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.ModelEntityIndex;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * Checks service availability and executes matched {@link CommandMatcher.Entry} items
 * (Editor commands, plugin actions, recent projects, and model entities) for
 * {@link CommandPaletteDialog}, returning a localized error message on failure or
 * {@code null} on success.
 */
final class PaletteEntryExecutor {

    /**
     * Structured outcome of executing one palette entry.
     *
     * @param errorMessage localized error or status feedback to display in the banner, or {@code null} on success
     * @param recordRecent whether the entry should be recorded in {@link dev.turboism.plugin.commandpalette.domain.RecentCommandStore}
     * @param updatedWorkspaceStatus post-operation workspace snapshot when available, or {@code null}
     */
    record ExecutionOutcome(String errorMessage, boolean recordRecent, WorkspaceStatus updatedWorkspaceStatus) {
        static ExecutionOutcome success() {
            return new ExecutionOutcome(null, true, null);
        }

        static ExecutionOutcome failure(final String message) {
            return new ExecutionOutcome(message, false, null);
        }
    }

    private final PluginContext context;
    private final PluginLogger logger;
    private final ModelEntityIndex entityIndex;

    PaletteEntryExecutor(final PluginContext context, final ModelEntityIndex entityIndex) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
    }

    /**
     * Verifies that the service required by {@code entry} is currently available.
     *
     * @return a localized error message if unavailable, or {@code null} if available
     */
    String checkAvailability(final CommandMatcher.Entry entry) {
        return switch (entry.kind()) {
            case COMMAND -> {
                if (availableCommandService() == null) {
                    logger.warn("Command Palette cannot run " + entry.id() + ": Editor commands unavailable");
                    yield format(
                            "palette.error.command-service-unavailable",
                            "Could not run {0}: Editor command service is unavailable.",
                            entry.name());
                }
                yield null;
            }
            case ACTION -> {
                if (availableActionCatalog() == null) {
                    logger.warn("Command Palette cannot run action " + entry.id() + ": action catalog unavailable");
                    yield format(
                            "palette.error.action-service-unavailable",
                            "Could not run {0}: action catalog service is unavailable.",
                            entry.name());
                }
                yield null;
            }
            case MODEL_ENTITY -> {
                if (availableModelSelectionService() == null) {
                    logger.warn("Command Palette cannot select entity " + entry.id()
                            + ": model selection service unavailable");
                    yield format(
                            "palette.error.selection-service-unavailable",
                            "Could not select {0}: model selection service is unavailable.",
                            entry.name());
                }
                yield null;
            }
            case PROJECT -> {
                if (availableRecentFileService() == null) {
                    logger.warn(
                            "Command Palette cannot open project " + entry.id() + ": recent file service unavailable");
                    yield format(
                            "palette.error.project-service-unavailable",
                            "Could not open {0}: recent file service is unavailable.",
                            entry.name());
                }
                yield null;
            }
            case WORKSPACE -> {
                if (availableWorkspaceService() == null) {
                    logger.warn("Command Palette cannot run workspace action " + entry.id()
                            + ": workspace service unavailable");
                    yield format(
                            "palette.error.workspace-service-unavailable",
                            "Could not run {0}: workspace service is unavailable.",
                            entry.name());
                }
                yield null;
            }
        };
    }

    /**
     * Executes {@code entry} against its backing host or plugin service.
     *
     * @return {@code null} on success, or a localized error message on failure
     */
    String execute(final CommandMatcher.Entry entry) {
        return switch (entry.kind()) {
            case COMMAND -> executeCommand(entry);
            case ACTION -> invokeAction(entry);
            case PROJECT -> openProject(entry);
            case MODEL_ENTITY -> selectModelEntity(entry);
            case WORKSPACE ->
                throw new IllegalStateException("Workspace entries must be executed asynchronously via executeAsync");
        };
    }

    /**
     * Executes {@code entry} asynchronously without blocking the caller thread. Synchronous entry
     * kinds complete immediately; {@link CommandMatcher.Kind#WORKSPACE} entries chain onto
     * {@link WorkspaceService}'s {@link CompletionStage}.
     */
    CompletionStage<ExecutionOutcome> executeAsync(final CommandMatcher.Entry entry) {
        if (entry.kind() == CommandMatcher.Kind.WORKSPACE) {
            return executeWorkspaceAsync(entry);
        }
        final String error = execute(entry);
        return CompletableFuture.completedFuture(
                error == null ? ExecutionOutcome.success() : ExecutionOutcome.failure(error));
    }

    /** Formats a generic localized failure message for an unexpected asynchronous execution error. */
    String formatUnexpectedFailure(final CommandMatcher.Entry entry) {
        if (entry.kind() == CommandMatcher.Kind.WORKSPACE) {
            return format(
                    "palette.error.workspace-failed",
                    "Could not run {0}: the workspace operation failed.",
                    entry.name());
        }
        return format(
                "palette.error.command-failed",
                "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                entry.name());
    }

    private String executeCommand(final CommandMatcher.Entry entry) {
        final EditorCommand command = entry.command();
        final EditorCommandService service = availableCommandService();
        if (service == null) {
            logger.warn("Command Palette cannot run " + command.id() + ": Editor commands unavailable");
            return format(
                    "palette.error.command-service-unavailable",
                    "Could not run {0}: Editor command service is unavailable.",
                    entry.name());
        }
        final EditorCommandResult result;
        try {
            result = service.execute(command);
        } catch (RuntimeException failure) {
            logger.warn("Command Palette command " + command.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.command-failed",
                    "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                    entry.name());
        }
        if (result == null) {
            logger.warn("Command Palette command " + command.id() + " returned null result");
            return format(
                    "palette.error.command-failed",
                    "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                    entry.name());
        }
        if (result.executed()) {
            return null;
        }
        logger.warn("Command Palette command " + command.id() + " was not executed: " + result.status());
        return formatCommandError(entry.name(), result.status());
    }

    private String invokeAction(final CommandMatcher.Entry entry) {
        final ActionCatalogService catalog = availableActionCatalog();
        if (catalog == null) {
            logger.warn("Command Palette cannot run action " + entry.id() + ": action catalog unavailable");
            return format(
                    "palette.error.action-service-unavailable",
                    "Could not run {0}: action catalog service is unavailable.",
                    entry.name());
        }
        try {
            catalog.invoke(entry.pluginId(), entry.id());
            return null;
        } catch (RuntimeException failure) {
            final String detail = failure.getMessage();
            logger.warn("Command Palette action " + entry.id() + " was not invoked: " + detail);
            if (detail == null || detail.isBlank()) {
                return format(
                        "palette.error.action-failed-generic",
                        "Could not run {0}: the action failed unexpectedly.",
                        entry.name());
            }
            return format("palette.error.action-failed", "Could not run {0}: {1}", entry.name(), detail);
        }
    }

    private String openProject(final CommandMatcher.Entry entry) {
        final RecentFileService service = availableRecentFileService();
        if (service == null) {
            logger.warn("Command Palette cannot open project " + entry.id() + ": recent file service unavailable");
            return format(
                    "palette.error.project-service-unavailable",
                    "Could not open {0}: recent file service is unavailable.",
                    entry.name());
        }
        try {
            if (service.open(entry.recentFileId())) {
                return null;
            }
            logger.warn("Command Palette could not open recent project " + entry.id());
            return format(
                    "palette.error.project-open-failed",
                    "Could not open {0}: the project is no longer available.",
                    entry.name());
        } catch (RuntimeException failure) {
            logger.warn("Command Palette open project " + entry.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.project-open-failed",
                    "Could not open {0}: the project is no longer available.",
                    entry.name());
        }
    }

    private String selectModelEntity(final CommandMatcher.Entry entry) {
        final ModelSelectionService service = availableModelSelectionService();
        if (service == null) {
            logger.warn("Command Palette cannot select entity " + entry.id() + ": model selection service unavailable");
            return format(
                    "palette.error.selection-service-unavailable",
                    "Could not select {0}: model selection service is unavailable.",
                    entry.name());
        }
        ModelSelectionResult result;
        try {
            if (entry.entityKind() == CommandMatcher.EntityKind.PARAMETER) {
                result = service.selectParameter(entry.parameterId());
            } else {
                result = service.selectObject(entry.objectReference(), true);
                if (result != null
                        && result.status() == ModelSelectionResult.SelectionStatus.NOT_FOUND
                        && entry.entityKind() == CommandMatcher.EntityKind.WARP_DEFORMER) {
                    final ModelSelectionResult rotationFallback = service.selectObject(
                            new dev.turboism.sdk.cubism.model.ModelObjectReference(
                                    dev.turboism.sdk.cubism.model.ModelObjectKind.ROTATION_DEFORMER,
                                    entry.objectReference().id()),
                            true);
                    if (rotationFallback != null && rotationFallback.isSuccess()) {
                        result = rotationFallback;
                    }
                }
            }
        } catch (RuntimeException failure) {
            logger.warn("Command Palette select entity " + entry.id() + " threw: " + failure.getMessage());
            return format(
                    "palette.error.entity-unavailable",
                    "Could not select {0}: selection is currently unavailable.",
                    entry.name());
        }
        if (result == null || result.status() == null) {
            logger.warn("Command Palette select entity " + entry.id() + " returned null result");
            return format(
                    "palette.error.entity-unavailable",
                    "Could not select {0}: selection is currently unavailable.",
                    entry.name());
        }
        return switch (result.status()) {
            case SELECTED, SELECTED_AND_FOCUSED, DEGRADED_PALETTE_SHOWN -> null;
            case NOT_FOUND -> {
                entityIndex.invalidate();
                logger.warn("Command Palette entity not found: " + entry.id());
                yield format(
                        "palette.error.entity-not-found",
                        "Could not select {0}: the entity no longer exists in the active model.",
                        entry.name());
            }
            case DENIED -> {
                logger.warn("Command Palette entity selection denied: " + entry.id());
                yield format(
                        "palette.error.entity-permission-denied",
                        "Could not select {0}: permission was denied.",
                        entry.name());
            }
            case UNAVAILABLE -> {
                logger.warn("Command Palette entity selection unavailable: " + entry.id());
                yield format(
                        "palette.error.entity-unavailable",
                        "Could not select {0}: selection is currently unavailable.",
                        entry.name());
            }
        };
    }

    private String formatCommandError(final String name, final EditorCommandResult.Status status) {
        return switch (status) {
            case UNAVAILABLE ->
                format(
                        "palette.error.command-unavailable",
                        "Could not run {0}: the command is currently unavailable.",
                        name);
            case INVALID_STATE ->
                format(
                        "palette.error.command-invalid-state",
                        "Could not run {0}: the current editor state does not allow this command.",
                        name);
            case UNSUPPORTED_VERSION ->
                format(
                        "palette.error.command-unsupported-version",
                        "Could not run {0}: not supported by this Cubism Editor version.",
                        name);
            case PERMISSION_DENIED ->
                format("palette.error.command-permission-denied", "Could not run {0}: permission was denied.", name);
            case REJECTED ->
                format("palette.error.command-rejected", "Could not run {0}: the command request was rejected.", name);
            case FAILED, EXECUTED ->
                format(
                        "palette.error.command-failed",
                        "Command {0} failed. Partial changes may have occurred; check your document before retrying.",
                        name);
        };
    }

    private EditorCommandService availableCommandService() {
        return context.services()
                .find(EditorCommandService.class)
                .filter(EditorCommandService::isAvailable)
                .orElse(null);
    }

    private ActionCatalogService availableActionCatalog() {
        return context.services()
                .find(ActionCatalogService.class)
                .filter(ActionCatalogService::isAvailable)
                .orElse(null);
    }

    private RecentFileService availableRecentFileService() {
        return context.services()
                .find(RecentFileService.class)
                .filter(RecentFileService::isAvailable)
                .orElse(null);
    }

    private CompletionStage<ExecutionOutcome> executeWorkspaceAsync(final CommandMatcher.Entry entry) {
        final WorkspaceService service = availableWorkspaceService();
        if (service == null) {
            logger.warn(
                    "Command Palette cannot run workspace action " + entry.id() + ": workspace service unavailable");
            return CompletableFuture.completedFuture(ExecutionOutcome.failure(format(
                    "palette.error.workspace-service-unavailable",
                    "Could not run {0}: workspace service is unavailable.",
                    entry.name())));
        }
        final CompletionStage<WorkspaceOperationResult> stage;
        try {
            stage = switch (entry.workspaceActionKind()) {
                case SWITCH -> service.switchTo(entry.workspaceId());
                case UPDATE_DEFAULT -> service.updateDefault();
                case RESET_DEFAULT -> service.resetToDefault();
            };
        } catch (CubismPermissionException denied) {
            logger.warn("Command Palette workspace action " + entry.id() + " denied: " + denied.getMessage());
            return CompletableFuture.completedFuture(ExecutionOutcome.failure(format(
                    "palette.error.workspace-permission-denied",
                    "Could not run {0}: workspace permission was denied.",
                    entry.name())));
        } catch (RuntimeException failure) {
            logger.warn("Command Palette workspace action " + entry.id() + " threw: " + failure.getMessage());
            return CompletableFuture.completedFuture(ExecutionOutcome.failure(format(
                    "palette.error.workspace-failed",
                    "Could not run {0}: the workspace operation failed.",
                    entry.name())));
        }
        if (stage == null) {
            logger.warn("Command Palette workspace action " + entry.id() + " returned null stage");
            return CompletableFuture.completedFuture(ExecutionOutcome.failure(format(
                    "palette.error.workspace-failed",
                    "Could not run {0}: the workspace operation failed.",
                    entry.name())));
        }
        return stage.handle((result, throwable) -> mapWorkspaceOutcome(entry, result, throwable));
    }

    private ExecutionOutcome mapWorkspaceOutcome(
            final CommandMatcher.Entry entry, final WorkspaceOperationResult result, final Throwable throwable) {
        if (throwable != null) {
            final Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                    ? throwable.getCause()
                    : throwable;
            if (cause instanceof CubismPermissionException) {
                logger.warn("Command Palette workspace action " + entry.id() + " denied: " + cause.getMessage());
                return ExecutionOutcome.failure(format(
                        "palette.error.workspace-permission-denied",
                        "Could not run {0}: workspace permission was denied.",
                        entry.name()));
            }
            logger.warn("Command Palette workspace action " + entry.id() + " failed: " + cause.getMessage());
            return ExecutionOutcome.failure(format(
                    "palette.error.workspace-failed",
                    "Could not run {0}: the workspace operation failed.",
                    entry.name()));
        }
        if (result == null || result.outcome() == null) {
            logger.warn("Command Palette workspace action " + entry.id() + " returned null result");
            return ExecutionOutcome.failure(format(
                    "palette.error.workspace-failed",
                    "Could not run {0}: the workspace operation failed.",
                    entry.name()));
        }
        final WorkspaceStatus updatedStatus = result.status();
        return switch (result.outcome()) {
            case CHANGED -> new ExecutionOutcome(null, true, updatedStatus);
            case NO_CHANGE -> {
                final String message =
                        switch (entry.workspaceActionKind()) {
                            case SWITCH ->
                                format(
                                        "palette.error.workspace-no-change-switch",
                                        "{0} is already the active workspace.",
                                        entry.name());
                            case UPDATE_DEFAULT ->
                                format(
                                        "palette.error.workspace-no-change-update",
                                        "Default workspace layout was not changed.");
                            case RESET_DEFAULT ->
                                format(
                                        "palette.error.workspace-no-change-reset",
                                        "Workspace layout is already at its default.");
                        };
                yield new ExecutionOutcome(message, false, updatedStatus);
            }
            case NOT_FOUND -> {
                logger.warn("Command Palette workspace not found: " + entry.id());
                yield new ExecutionOutcome(
                        format(
                                "palette.error.workspace-not-found",
                                "Could not switch to {0}: the workspace no longer exists.",
                                entry.name()),
                        false,
                        updatedStatus);
            }
            case UNAVAILABLE -> {
                logger.warn("Command Palette workspace control unavailable: " + entry.id());
                yield new ExecutionOutcome(
                        format(
                                "palette.error.workspace-unavailable",
                                "Could not run {0}: workspace control is currently unavailable.",
                                entry.name()),
                        false,
                        updatedStatus);
            }
            case FAILED -> {
                logger.warn("Command Palette workspace action failed: " + entry.id()
                        + result.diagnosticCode().map(code -> " (" + code + ")").orElse(""));
                final String message = entry.workspaceActionKind() == CommandMatcher.WorkspaceActionKind.UPDATE_DEFAULT
                        ? format(
                                "palette.error.workspace-update-failed",
                                "Could not save default layout: preset workspaces cannot overwrite their default layout.")
                        : format(
                                "palette.error.workspace-failed",
                                "Could not run {0}: the workspace operation failed.",
                                entry.name());
                yield new ExecutionOutcome(message, false, updatedStatus);
            }
            case VETOED -> {
                logger.warn("Command Palette workspace action vetoed: " + entry.id()
                        + result.diagnosticCode().map(code -> " (" + code + ")").orElse(""));
                yield new ExecutionOutcome(
                        format(
                                "palette.error.workspace-vetoed",
                                "Could not run {0}: the workspace operation was blocked by a plugin.",
                                entry.name()),
                        false,
                        updatedStatus);
            }
        };
    }

    private ModelSelectionService availableModelSelectionService() {
        return context.services()
                .find(ModelSelectionService.class)
                .filter(ModelSelectionService::isAvailable)
                .orElse(null);
    }

    private WorkspaceService availableWorkspaceService() {
        return context.services()
                .find(WorkspaceService.class)
                .filter(WorkspaceService::isAvailable)
                .orElse(null);
    }

    private String format(final String key, final String fallbackPattern, final Object... arguments) {
        final PluginLocalization loc = context.localization();
        if (loc.isAvailable() && loc.contains(key)) {
            try {
                return loc.format(key, arguments);
            } catch (RuntimeException ignored) {
                // Fall back to MessageFormat with the English pattern.
            }
        }
        return MessageFormat.format(fallbackPattern, arguments);
    }
}
