package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.plugin.commandpalette.domain.CommandCatalog;
import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.ModelEntityIndex;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskScheduler;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Loads base palette entries and coordinates non-blocking {@link ModelEntityIndex} refreshes for
 * {@link CommandPaletteDialog}, falling back to synchronous snapshots only when no task scheduler
 * is available.
 */
final class PaletteCatalogLoader {

    private final PluginContext context;
    private final ModelEntityIndex entityIndex;
    private List<CommandMatcher.Entry> baseEntries = List.of();

    PaletteCatalogLoader(final PluginContext context, final ModelEntityIndex entityIndex) {
        this.context = Objects.requireNonNull(context, "context");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex");
    }

    List<CommandMatcher.Entry> loadInitialEntries(final List<CommandMatcher.Entry> workspaceEntries) {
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
