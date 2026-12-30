package dev.turboism.plugin.recentprojectboard.ui;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.function.Consumer;

/**
 * Registers the Recent Project Board's global commands and panel-internal widget callbacks on
 * {@link PluginContext#actions()}.
 */
public final class RecentProjectBoardActions {

    public static final String OPEN_ACTION_ID = "recent-project-board.open";
    public static final String CREATE_ACTION_ID = "recent-project-board.create";
    public static final String CREATE_ANIMATION_ACTION_ID = "recent-project-board.create-animation";
    public static final String LAYOUT_ACTION_ID = "recent-project-board.layout";
    public static final String DELETE_ACTION_ID = "recent-project-board.delete";
    public static final String PIN_ACTION_ID = "recent-project-board.pin";
    public static final String SEARCH_ACTION_ID = "recent-project-board.search";
    public static final String TYPE_FILTER_ACTION_ID = "recent-project-board.type-filter";
    public static final String CLEAR_FILTER_ACTION_ID = "recent-project-board.clear-filter";
    public static final String PRUNE_PINS_ACTION_ID = "recent-project-board.prune-pins";

    public record Handlers(
            Consumer<String> open,
            Runnable createNewProject,
            Runnable createAnimationProject,
            Runnable cycleLayout,
            Consumer<String> deletePreview,
            Consumer<String> togglePin,
            Consumer<UiActionEvent> handleSearchEvent,
            Consumer<UiActionEvent> handleTypeFilterEvent,
            Runnable clearFilters,
            Runnable pruneMissingPins) {}

    private RecentProjectBoardActions() {}

    public static void registerAll(
            final PluginContext context,
            final PluginLocalization localization,
            final PluginLogger logger,
            final Handlers handlers) {
        registerInternalWidget(
                context,
                logger,
                OPEN_ACTION_ID,
                localization.text("board.open.label", "Open"),
                actionContext -> actionContext
                        .uiEvent()
                        .ifPresent(event -> handlers.open().accept(event.sourceId())));
        registerGlobal(
                context,
                logger,
                CREATE_ACTION_ID,
                localization.text("board.create", "Create New Project"),
                ignored -> handlers.createNewProject().run());
        registerGlobal(
                context,
                logger,
                CREATE_ANIMATION_ACTION_ID,
                localization.text("board.createAnimation", "Create New Animation Project"),
                ignored -> handlers.createAnimationProject().run());
        registerGlobal(
                context,
                logger,
                LAYOUT_ACTION_ID,
                localization.text("board.layout.action", "Change layout"),
                ignored -> handlers.cycleLayout().run());
        registerInternalWidget(
                context,
                logger,
                DELETE_ACTION_ID,
                localization.text("board.delete.action", "Delete preview"),
                actionContext -> actionContext
                        .uiEvent()
                        .ifPresent(event -> handlers.deletePreview().accept(event.sourceId())));
        registerInternalWidget(
                context,
                logger,
                PIN_ACTION_ID,
                localization.text("board.pin.action", "Pin project"),
                actionContext -> actionContext
                        .uiEvent()
                        .ifPresent(event -> handlers.togglePin().accept(event.sourceId())));
        registerInternalWidget(
                context,
                logger,
                SEARCH_ACTION_ID,
                localization.text("board.filter.search.label", "Search"),
                actionContext -> actionContext.uiEvent().ifPresent(handlers.handleSearchEvent()));
        registerInternalWidget(
                context,
                logger,
                TYPE_FILTER_ACTION_ID,
                localization.text("board.filter.type.label", "Type"),
                actionContext -> actionContext.uiEvent().ifPresent(handlers.handleTypeFilterEvent()));
        registerGlobal(
                context,
                logger,
                CLEAR_FILTER_ACTION_ID,
                localization.text("board.filter.clear", "Clear Filters"),
                ignored -> handlers.clearFilters().run());
        registerGlobal(
                context,
                logger,
                PRUNE_PINS_ACTION_ID,
                localization.text("board.pinned.prune", "Clean up unavailable pins"),
                ignored -> handlers.pruneMissingPins().run());
    }

    private static void registerGlobal(
            final PluginContext context,
            final PluginLogger logger,
            final String actionId,
            final String label,
            final Consumer<ActionRegistry.ActionContext> handler) {
        register(context, logger, actionId, ActionRegistry.Action.of(actionId, label, handler));
    }

    private static void registerInternalWidget(
            final PluginContext context,
            final PluginLogger logger,
            final String actionId,
            final String label,
            final Consumer<ActionRegistry.ActionContext> handler) {
        register(context, logger, actionId, ActionRegistry.Action.internalWidget(actionId, label, handler));
    }

    private static void register(
            final PluginContext context,
            final PluginLogger logger,
            final String actionId,
            final ActionRegistry.Action action) {
        try {
            context.disposableScope().register(context.actions().register(actionId, action));
        } catch (RuntimeException failure) {
            logger.warn("Recent project board action registration failed: "
                    + failure.getClass().getSimpleName());
        }
    }
}
