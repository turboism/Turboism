package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.internal.core.CorePluginManagement.RestrictedModeStatus;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates Restricted Mode status queries, non-destructive toggle/restore transitions, and
 * dependency-ordered topological load/unload sequencing.
 */
public final class RestrictedModeLifecycleCoordinator {
    private final RuntimeConfigRepository config;
    private final Supplier<List<PluginInfo>> runtimePlugins;
    private final Supplier<List<PluginInfo>> installedPlugins;
    private final Function<String, Optional<Path>> installedArchiveLookup;
    private final Function<Path, List<String>> dependencyIdsLookup;
    private final Supplier<PluginHotReloadPort> hotReloadSupplier;

    private volatile boolean sessionSafeMode;
    private volatile boolean sessionRestrictedReleased;
    private volatile Set<String> postExitRestartRequiredIds = Set.of();

    /**
     * Creates a Restricted Mode coordinator wired to a {@link PluginEnablementStore} and discovery callbacks.
     *
     * @param enablementStore persisted plugin enablement store
     * @param runtimePlugins supplier of plugins currently live in the runtime
     * @param installedPlugins supplier of plugins installed on disk
     * @param installedArchiveLookup lookup from plugin ID to its installed archive or directory
     * @param dependencyIdsLookup lookup returning declared dependency IDs for a plugin archive path
     * @param hotReloadSupplier supplier of the optional hot-reload coordinator
     */
    public RestrictedModeLifecycleCoordinator(
            final PluginEnablementStore enablementStore,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final Supplier<List<PluginInfo>> installedPlugins,
            final Function<String, Optional<Path>> installedArchiveLookup,
            final Function<Path, List<String>> dependencyIdsLookup,
            final Supplier<PluginHotReloadPort> hotReloadSupplier) {
        this(
                Objects.requireNonNull(enablementStore, "enablementStore").repository(),
                runtimePlugins,
                installedPlugins,
                installedArchiveLookup,
                dependencyIdsLookup,
                hotReloadSupplier);
    }

    /**
     * Creates a Restricted Mode coordinator wired to runtime configuration and plugin discovery callbacks.
     *
     * @param config runtime configuration repository storing persisted Safe Mode and disabled plugins
     * @param runtimePlugins supplier of plugins currently live in the runtime
     * @param installedPlugins supplier of plugins installed on disk
     * @param installedArchiveLookup lookup from plugin ID to its installed archive or directory
     * @param dependencyIdsLookup lookup returning declared dependency IDs for a plugin archive path
     * @param hotReloadSupplier supplier of the optional hot-reload coordinator
     */
    public RestrictedModeLifecycleCoordinator(
            final RuntimeConfigRepository config,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final Supplier<List<PluginInfo>> installedPlugins,
            final Function<String, Optional<Path>> installedArchiveLookup,
            final Function<Path, List<String>> dependencyIdsLookup,
            final Supplier<PluginHotReloadPort> hotReloadSupplier) {
        this.config = Objects.requireNonNull(config, "config");
        this.runtimePlugins = Objects.requireNonNull(runtimePlugins, "runtimePlugins");
        this.installedPlugins = Objects.requireNonNull(installedPlugins, "installedPlugins");
        this.installedArchiveLookup = Objects.requireNonNull(installedArchiveLookup, "installedArchiveLookup");
        this.dependencyIdsLookup = Objects.requireNonNull(dependencyIdsLookup, "dependencyIdsLookup");
        this.hotReloadSupplier = Objects.requireNonNull(hotReloadSupplier, "hotReloadSupplier");
    }

    /**
     * Records whether this launch started with a session-only Safe Mode override.
     *
     * @param active {@code true} when session-only Safe Mode is active
     */
    public void bindSessionSafeMode(final boolean active) {
        this.sessionSafeMode = active;
        this.sessionRestrictedReleased = false;
    }

    /**
     * Computes the current Restricted Mode status snapshot.
     *
     * @return current restricted mode status
     */
    public RestrictedModeStatus status() {
        final boolean persistedSafeMode;
        final Set<String> disabled;
        try {
            persistedSafeMode = config.safeMode();
            disabled = config.disabledPlugins();
        } catch (RuntimeException invalidConfig) {
            return new RestrictedModeStatus(true, sessionSafeMode && !sessionRestrictedReleased, true, 0, 0);
        }
        final boolean sessionOverrideActive = sessionSafeMode && !sessionRestrictedReleased;
        final boolean restrictedActive = persistedSafeMode || sessionOverrideActive;
        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final LinkedHashSet<String> installedThirdParty = new LinkedHashSet<>();
        for (final PluginInfo plugin : installedPlugins.get()) {
            if (!CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id())) {
                installedThirdParty.add(plugin.id());
            }
        }
        final LinkedHashSet<String> loadedThirdParty = new LinkedHashSet<>();
        for (final String id : installedThirdParty) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedThirdParty.add(id);
            }
        }
        for (final String id : runtimeLoaded) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedThirdParty.add(id);
            }
        }
        if (restrictedActive) {
            int pausedCount = 0;
            for (final String id : installedThirdParty) {
                if (!disabled.contains(id) && !loadedThirdParty.contains(id)) {
                    pausedCount++;
                }
            }
            return new RestrictedModeStatus(
                    persistedSafeMode, sessionOverrideActive, true, pausedCount, loadedThirdParty.size());
        }
        int restartRequired = 0;
        for (final String id : postExitRestartRequiredIds) {
            if (installedThirdParty.contains(id) && !disabled.contains(id) && !loadedThirdParty.contains(id)) {
                restartRequired++;
            }
        }
        return new RestrictedModeStatus(false, false, false, 0, restartRequired);
    }

    /**
     * Enables Restricted Mode (caller must hold the service mutation lock).
     *
     * @return operation result
     */
    public OperationResult enableLocked() {
        try {
            config.setSafeMode(true);
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Restricted mode state was not changed.");
        }
        sessionRestrictedReleased = false;
        postExitRestartRequiredIds = Set.of();

        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final LinkedHashMap<String, Path> loadedTargets = new LinkedHashMap<>();
        for (final PluginInfo plugin : installedPlugins.get()) {
            final String id = plugin.id();
            if (!CorePluginManagement.CORE_PLUGIN_ID.equals(id) && isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedTargets.put(id, installedArchiveLookup.apply(id).orElse(null));
            }
        }
        for (final String id : runtimeLoaded) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedTargets.putIfAbsent(id, installedArchiveLookup.apply(id).orElse(null));
            }
        }
        if (loadedTargets.isEmpty()) {
            return OperationResult.accepted(
                    "PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED",
                    "Restricted mode enabled; no active third-party plugins needed unloading.");
        }
        final List<String> unloadOrder = topologicalUnloadOrder(loadedTargets);
        final PluginHotReloadPort coordinator = hotReloadSupplier.get();
        int appliedCount = 0;
        int pendingCount = 0;
        for (final String pluginId : unloadOrder) {
            if (coordinator == null) {
                pendingCount++;
                continue;
            }
            try {
                if (!coordinator.isLoaded(pluginId)) {
                    appliedCount++;
                } else if (coordinator.hotUnload(pluginId).succeeded()) {
                    appliedCount++;
                } else {
                    pendingCount++;
                }
            } catch (RuntimeException ignored) {
                pendingCount++;
            }
        }
        final String summary = BatchTargets.formatBatchSummary("Restricted mode enable", appliedCount, pendingCount, 0);
        if (pendingCount == 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED", summary);
        }
        if (appliedCount > 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_PARTIAL", summary);
        }
        return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_PENDING", summary);
    }

    /**
     * Disables Restricted Mode and attempts to hot-load paused plugins in dependency order
     * (caller must hold the service mutation lock).
     *
     * @return operation result
     */
    public OperationResult disableLocked() {
        final boolean persistedSafeMode;
        final Set<String> disabled;
        try {
            persistedSafeMode = config.safeMode();
            if (persistedSafeMode) {
                config.setSafeMode(false);
            }
            disabled = config.disabledPlugins();
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Restricted mode state was not changed.");
        }
        sessionRestrictedReleased = true;

        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final LinkedHashMap<String, Path> loadTargets = new LinkedHashMap<>();
        for (final PluginInfo plugin : installedPlugins.get()) {
            final String id = plugin.id();
            if (CorePluginManagement.CORE_PLUGIN_ID.equals(id)
                    || disabled.contains(id)
                    || isCurrentlyLoaded(id, runtimeLoaded)) {
                continue;
            }
            installedArchiveLookup.apply(id).ifPresent(path -> loadTargets.put(id, path));
        }
        if (loadTargets.isEmpty()) {
            postExitRestartRequiredIds = Set.of();
            return OperationResult.accepted(
                    "PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED",
                    "Restricted mode disabled; enabled third-party plugins are active.");
        }
        final List<String> loadOrder = topologicalLoadOrder(loadTargets);
        final PluginHotReloadPort coordinator = hotReloadSupplier.get();
        int appliedCount = 0;
        final LinkedHashSet<String> pendingIds = new LinkedHashSet<>();
        for (final String pluginId : loadOrder) {
            final Path archive = loadTargets.get(pluginId);
            if (coordinator == null || archive == null) {
                pendingIds.add(pluginId);
                continue;
            }
            try {
                if (coordinator.isLoaded(pluginId)) {
                    appliedCount++;
                } else if (coordinator.hotLoad(archive).succeeded()) {
                    appliedCount++;
                } else {
                    pendingIds.add(pluginId);
                }
            } catch (RuntimeException ignored) {
                pendingIds.add(pluginId);
            }
        }
        postExitRestartRequiredIds = Set.copyOf(pendingIds);
        final String summary =
                BatchTargets.formatBatchSummary("Restricted mode exit", appliedCount, pendingIds.size(), 0);
        if (pendingIds.isEmpty()) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", summary);
        }
        if (appliedCount > 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_PARTIAL", summary);
        }
        return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_PENDING", summary);
    }

    private Set<String> collectRuntimeLoadedThirdPartyIds() {
        final LinkedHashSet<String> loadedIds = new LinkedHashSet<>();
        for (final PluginInfo plugin : runtimePlugins.get()) {
            if (!plugin.core()
                    && !CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id())
                    && ("ENABLED".equals(plugin.effectiveState()) || "LOADED".equals(plugin.effectiveState()))) {
                loadedIds.add(plugin.id());
            }
        }
        return loadedIds;
    }

    private boolean isCurrentlyLoaded(final String pluginId, final Set<String> runtimeLoaded) {
        final PluginHotReloadPort coordinator = hotReloadSupplier.get();
        if (coordinator != null) {
            return coordinator.isLoaded(pluginId);
        }
        return runtimeLoaded.contains(pluginId);
    }

    private List<String> topologicalUnloadOrder(final Map<String, Path> targets) {
        final List<String> reversed = new ArrayList<>(topologicalLoadOrder(targets));
        Collections.reverse(reversed);
        return reversed;
    }

    private List<String> topologicalLoadOrder(final Map<String, Path> targets) {
        if (targets.size() <= 1) {
            return List.copyOf(targets.keySet());
        }
        final Map<String, Set<String>> dependentsByDependency = new HashMap<>();
        final Map<String, Integer> inDegree = new HashMap<>();
        for (final String id : targets.keySet()) {
            dependentsByDependency.put(id, new LinkedHashSet<>());
            inDegree.put(id, 0);
        }
        for (final var entry : targets.entrySet()) {
            final String pluginId = entry.getKey();
            final Path archive = entry.getValue();
            if (archive == null) {
                continue;
            }
            for (final String depId : dependencyIdsLookup.apply(archive)) {
                if (targets.containsKey(depId) && !pluginId.equals(depId)) {
                    if (dependentsByDependency.get(depId).add(pluginId)) {
                        inDegree.put(pluginId, inDegree.get(pluginId) + 1);
                    }
                }
            }
        }
        final PriorityQueue<String> ready = new PriorityQueue<>();
        for (final var entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        final List<String> ordered = new ArrayList<>(targets.size());
        while (!ready.isEmpty()) {
            final String next = ready.poll();
            ordered.add(next);
            for (final String dependent : dependentsByDependency.get(next)) {
                final int remaining = inDegree.get(dependent) - 1;
                inDegree.put(dependent, remaining);
                if (remaining == 0) {
                    ready.add(dependent);
                }
            }
        }
        if (ordered.size() < targets.size()) {
            targets.keySet().stream()
                    .filter(id -> !ordered.contains(id))
                    .sorted()
                    .forEach(ordered::add);
        }
        return ordered;
    }
}
