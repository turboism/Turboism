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
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.text.MessageFormat;
import java.util.Objects;

/**
 * Checks service availability and executes matched {@link CommandMatcher.Entry} items
 * (Editor commands, plugin actions, recent projects, and model entities) for
 * {@link CommandPaletteDialog}, returning a localized error message on failure or
 * {@code null} on success.
 */
final class PaletteEntryExecutor {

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
        };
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

    private ModelSelectionService availableModelSelectionService() {
        return context.services()
                .find(ModelSelectionService.class)
                .filter(ModelSelectionService::isAvailable)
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
