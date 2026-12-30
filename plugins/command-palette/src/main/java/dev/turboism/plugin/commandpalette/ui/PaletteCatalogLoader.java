package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandCatalog;
import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.ModelEntityIndex;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Loads base palette entries and coordinates non-blocking {@link ModelEntityIndex} and workspace
 * refreshes for {@link CommandPaletteDialog}, falling back to synchronous snapshots only when no
 * task scheduler is available.
 */
final class PaletteCatalogLoader {

    private final PluginContext context;
    private final ModelEntityIndex entityIndex;
    private List<CommandMatcher.Entry> baseEntries = List.of();
    private List<CommandMatcher.Entry> workspaceEntries = List.of();
    private long workspaceRefreshGeneration;

    PaletteCatalogLoader(final PluginContext context, final ModelEntityIndex entityIndex) {
        this.context = Objects.requireNonNull(context, "context");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
    }

    List<CommandMatcher.Entry> loadInitialEntries() {
        baseEntries = CommandCatalog.baseEntries(context, workspaceEntries);
        if (!entityIndex.isDirty()) {
            return CommandCatalog.mergeEntries(
                    baseEntries, entityIndex.cachedSnapshot().entries());
        }
        final PluginTaskScheduler scheduler = context.tasks();
        if (scheduler == null || !scheduler.isAvailable()) {
            return CommandCatalog.mergeEntries(
                    baseEntries, entityIndex.snapshot(context).entries());
        }
        return CommandCatalog.mergeEntries(
                baseEntries, entityIndex.cachedSnapshot().entries());
    }

    void updateWorkspaceEntries(final WorkspaceStatus status) {
        workspaceEntries = CommandCatalog.workspaceEntries(status, context.localization());
    }

    void refreshWorkspacesAsync(final BooleanSupplier isAlive, final Runnable onEntriesChanged) {
        final long generation = ++workspaceRefreshGeneration;
        CommandCatalog.workspacesAsync(context).whenComplete((loaded, failure) -> {
            final List<CommandMatcher.Entry> resolved =
                    failure == null && loaded != null ? List.copyOf(loaded) : List.of();
            PaletteDialogWidgets.runOnEdt(() -> {
                if (!isAlive.getAsBoolean() || generation != workspaceRefreshGeneration) {
                    return;
                }
                if (workspaceEntries.equals(resolved)) {
                    return;
                }
                workspaceEntries = resolved;
                onEntriesChanged.run();
            });
        });
    }

    void scheduleRefreshIfDirty(final BooleanSupplier isActive, final Consumer<List<CommandMatcher.Entry>> onUpdated) {
        if (!isActive.getAsBoolean() || !entityIndex.isDirty()) {
            return;
        }
        final PluginTaskScheduler scheduler = context.tasks();
        if (scheduler == null || !scheduler.isAvailable()) {
            return;
        }
        final long requestedGeneration = entityIndex.generation();
        entityIndex.refreshAsync(
                context,
                () -> context.uiScheduler().runOnUiThread(() -> {
                    if (!isActive.getAsBoolean() || entityIndex.generation() != requestedGeneration) {
                        return;
                    }
                    final List<CommandMatcher.Entry> merged = CommandCatalog.mergeEntries(
                            baseEntries, entityIndex.cachedSnapshot().entries());
                    onUpdated.accept(merged);
                }));
    }
}
