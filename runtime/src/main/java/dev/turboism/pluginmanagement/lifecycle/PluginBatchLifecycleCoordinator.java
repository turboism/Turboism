package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates batch enable/disable, disable-all, and batch uninstall operations under the
 * owning service's mutation lock.
 */
public final class PluginBatchLifecycleCoordinator {
    private final RuntimeConfigRepository config;
    private final Supplier<List<PluginInfo>> runtimePlugins;
    private final Supplier<List<PluginInfo>> installedPlugins;
    private final Function<String, Optional<Path>> installedArchiveLookup;
    private final Supplier<PluginHotReloadPort> hotReloadSupplier;

    /**
     * Creates a batch lifecycle coordinator wired to a {@link PluginEnablementStore} and discovery callbacks.
     *
     * @param enablementStore persisted plugin enablement store
     * @param runtimePlugins supplier of plugins currently live in the runtime
     * @param installedPlugins supplier of plugins installed on disk
     * @param installedArchiveLookup lookup from plugin ID to its installed archive path
     * @param hotReloadSupplier supplier of the optional hot-reload coordinator
     */
    public PluginBatchLifecycleCoordinator(
            final PluginEnablementStore enablementStore,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final Supplier<List<PluginInfo>> installedPlugins,
            final Function<String, Optional<Path>> installedArchiveLookup,
            final Supplier<PluginHotReloadPort> hotReloadSupplier) {
        this(
                Objects.requireNonNull(enablementStore, "enablementStore").repository(),
                runtimePlugins,
                installedPlugins,
                installedArchiveLookup,
                hotReloadSupplier);
    }

    /**
     * Creates a batch lifecycle coordinator wired to runtime config and discovery callbacks.
     *
     * @param config runtime configuration repository
     * @param runtimePlugins supplier of plugins currently live in the runtime
     * @param installedPlugins supplier of plugins installed on disk
     * @param installedArchiveLookup lookup from plugin ID to its installed archive path
     * @param hotReloadSupplier supplier of the optional hot-reload coordinator
     */
    public PluginBatchLifecycleCoordinator(
            final RuntimeConfigRepository config,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final Supplier<List<PluginInfo>> installedPlugins,
            final Function<String, Optional<Path>> installedArchiveLookup,
            final Supplier<PluginHotReloadPort> hotReloadSupplier) {
        this.config = Objects.requireNonNull(config, "config");
        this.runtimePlugins = Objects.requireNonNull(runtimePlugins, "runtimePlugins");
        this.installedPlugins = Objects.requireNonNull(installedPlugins, "installedPlugins");
        this.installedArchiveLookup = Objects.requireNonNull(installedArchiveLookup, "installedArchiveLookup");
        this.hotReloadSupplier = Objects.requireNonNull(hotReloadSupplier, "hotReloadSupplier");
    }

    /**
     * Disables all installed or live third-party plugins (caller must hold mutationLock).
     *
     * @return operation result
     */
    public OperationResult disableAllLocked() {
        final LinkedHashSet<String> targetIds = new LinkedHashSet<>();
        for (final PluginInfo plugin : installedPlugins.get()) {
            if (!CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id())) {
                targetIds.add(plugin.id());
            }
        }
        for (final PluginInfo plugin : runtimePlugins.get()) {
            if (!CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id())) {
                targetIds.add(plugin.id());
            }
        }
        if (targetIds.isEmpty()) {
            return OperationResult.accepted("PLUGIN_DISABLE_ALL_NONE", "No third-party plugins are installed.");
        }
        final Set<String> alreadyDisabled = config.disabledPlugins();
        final PluginHotReloadPort coordinator = hotReloadSupplier.get();
        final List<String> toDisable = targetIds.stream()
                .filter(id -> !alreadyDisabled.contains(id) || (coordinator != null && coordinator.isLoaded(id)))
                .toList();
        if (toDisable.isEmpty()) {
            return OperationResult.accepted("PLUGIN_DISABLE_ALL_NONE", "All third-party plugins are already disabled.");
        }
        try {
            config.disablePlugins(toDisable);
            boolean pendingRestart = false;
            if (coordinator != null) {
                for (final String pluginId : toDisable) {
                    if (coordinator.isLoaded(pluginId)) {
                        final var unloadResult = coordinator.hotUnload(pluginId);
                        if (!unloadResult.succeeded()) {
                            pendingRestart = true;
                        }
                    }
                }
            }
            if (!pendingRestart) {
                return OperationResult.accepted("PLUGIN_DISABLE_ALL_APPLIED", "All third-party plugins were disabled.");
            }
            return OperationResult.accepted(
                    "PLUGIN_DISABLE_ALL_PENDING",
                    "All third-party plugins were disabled; restart Cubism to apply remaining changes.");
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Plugin state was not changed.");
        }
    }

    /**
     * Applies a batch enable or disable mutation (caller must hold mutationLock).
     *
     * @param targets validated non-core batch targets
     * @param enabled desired enabled state
     * @return operation result
     */
    public OperationResult setEnabledBatchLocked(final BatchTargets targets, final boolean enabled) {
        final LinkedHashMap<String, Path> installedTargets = new LinkedHashMap<>();
        int failedCount = 0;
        for (final String pluginId : targets.ids()) {
            final Optional<Path> archive = installedArchiveLookup.apply(pluginId);
            if (archive.isPresent()) {
                installedTargets.put(pluginId, archive.get());
            } else {
                failedCount++;
            }
        }
        if (installedTargets.isEmpty()) {
            return OperationResult.rejected("PLUGIN_NOT_INSTALLED", "No selected plugins are installed.");
        }
        try {
            config.setPluginsEnabled(installedTargets.keySet(), enabled);
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Plugin state was not changed.");
        }
        final PluginHotReloadPort coordinator = hotReloadSupplier.get();
        int appliedCount = 0;
        int pendingCount = 0;
        for (final var entry : installedTargets.entrySet()) {
            final String pluginId = entry.getKey();
            final Path archive = entry.getValue();
            if (coordinator != null) {
                try {
                    if (!enabled) {
                        if (!coordinator.isLoaded(pluginId)) {
                            appliedCount++;
                        } else if (coordinator.hotUnload(pluginId).succeeded()) {
                            appliedCount++;
                        } else {
                            pendingCount++;
                        }
                    } else {
                        if (coordinator.isLoaded(pluginId)) {
                            appliedCount++;
                        } else if (coordinator.hotLoad(archive).succeeded()) {
                            appliedCount++;
                        } else {
                            pendingCount++;
                        }
                    }
                } catch (RuntimeException ignored) {
                    // Config change already succeeded; fall back to pending restart for this plugin.
                    pendingCount++;
                }
            } else {
                pendingCount++;
            }
        }
        final String summary = BatchTargets.formatBatchSummary(
                enabled ? "Enable" : "Disable", appliedCount, pendingCount, failedCount);
        if (failedCount > 0) {
            return OperationResult.accepted(
                    enabled ? "PLUGIN_BATCH_ENABLE_PARTIAL" : "PLUGIN_BATCH_DISABLE_PARTIAL", summary);
        }
        if (pendingCount == 0) {
            return OperationResult.accepted(
                    enabled ? "PLUGIN_BATCH_ENABLE_APPLIED" : "PLUGIN_BATCH_DISABLE_APPLIED", summary);
        }
        return OperationResult.accepted(
                enabled ? "PLUGIN_BATCH_ENABLE_PENDING" : "PLUGIN_BATCH_DISABLE_PENDING", summary);
    }

    /**
     * Executes batch uninstall over {@code targets} using the provided single-plugin uninstall callback
     * (caller must hold rootLock and mutationLock).
     *
     * @param targets validated non-core batch targets
     * @param uninstallSingle callback uninstalling one plugin while locks are held
     * @return aggregated batch operation result
     */
    public OperationResult uninstallBatchLocked(
            final BatchTargets targets, final Function<String, OperationResult> uninstallSingle) {
        int appliedCount = 0;
        int pendingCount = 0;
        int failedCount = 0;
        for (final String pluginId : targets.ids()) {
            final OperationResult item = uninstallSingle.apply(pluginId);
            if (!item.accepted()) {
                if ("PLUGIN_PENDING_RECOVERY_REQUIRED".equals(item.code())) {
                    return item;
                }
                failedCount++;
            } else if ("PLUGIN_HOT_APPLIED".equals(item.code())) {
                appliedCount++;
            } else {
                pendingCount++;
            }
        }
        final String summary = BatchTargets.formatBatchSummary("Uninstall", appliedCount, pendingCount, failedCount);
        if (appliedCount == 0 && pendingCount == 0) {
            return OperationResult.rejected("PLUGIN_BATCH_UNINSTALL_FAILED", summary);
        }
        if (failedCount > 0) {
            return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_PARTIAL", summary);
        }
        if (pendingCount == 0) {
            return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_APPLIED", summary);
        }
        return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_PENDING", summary);
    }
}
